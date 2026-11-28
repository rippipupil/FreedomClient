import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

import java.util.regex.Matcher
import java.util.regex.Pattern

/**
 * Copia el código compartido (src/main/java de la raíz) adaptado a esta versión de Minecraft:
 *
 * 1. Bloques condicionales, que en la compilación de 1.21.11 son solo comentarios:
 *    <pre>
 *    //#if MC >= 26.2
 *    //$$ codigoDe262();
 *    //#else
 *    codigoDe12111();
 *    //#endif
 *    </pre>
 *    Aquí se quita el "//$$ " de las líneas de la rama que vale y se comentan las de la otra, sin cambiar el número de
 *    líneas (los errores de compilación señalan la misma línea que en el fichero original).
 * 2. Cambios de nombre de renames.txt: "expresión => sustitución" (Java regex) para todos los ficheros, o
 *    "Fichero.java | expresión => sustitución" solo para los ficheros cuya ruta termina así.
 *
 * Los ficheros que existen en versions/26.2/src/main/java no se copian (se usa el de esta versión).
 */
abstract class Preprocess extends DefaultTask {
	@InputDirectory
	@PathSensitive(PathSensitivity.RELATIVE)
	File source

	@Internal
	File overrides

	@InputFile
	@PathSensitive(PathSensitivity.NONE)
	File rules

	@Input
	String minecraftVersion

	@OutputDirectory
	abstract DirectoryProperty getOutput()

	@Input
	List<String> getOverriddenFiles() {
		if (overrides == null || !overrides.exists()) return []
		def list = []
		overrides.eachFileRecurse(groovy.io.FileType.FILES) { list << overrides.toPath().relativize(it.toPath()).toString().replace('\\', '/') }
		return list.sort()
	}

	@TaskAction
	void run() {
		def out = output.get().asFile
		out.deleteDir()
		out.mkdirs()
		def parsed = parseRules(rules.readLines('UTF-8'))
		def skip = overriddenFiles as Set
		source.eachFileRecurse(groovy.io.FileType.FILES) { File file ->
			def rel = source.toPath().relativize(file.toPath()).toString().replace('\\', '/')
			if (skip.contains(rel)) return
			def target = new File(out, rel)
			target.parentFile.mkdirs()
			if (!rel.endsWith('.java')) {
				target.bytes = file.bytes
				return
			}
			def text = conditionals(file.getText('UTF-8'), rel)
			parsed.each { rule ->
				if (rule.file == null || rel.endsWith(rule.file)) text = rule.pattern.matcher(text).replaceAll(rule.replacement)
			}
			target.setText(text, 'UTF-8')
		}
	}

	private static List<Map> parseRules(List<String> lines) {
		def result = []
		lines.eachWithIndex { String line, int i ->
			def trimmed = line.trim()
			if (trimmed.isEmpty() || trimmed.startsWith('#')) return
			String file = null
			def body = trimmed
			def bar = trimmed.indexOf(' | ')
			if (bar > 0 && !trimmed.substring(0, bar).contains(' => ')) {
				file = trimmed.substring(0, bar).trim()
				body = trimmed.substring(bar + 3)
			}
			def arrow = body.indexOf(' => ')
			if (arrow < 0) throw new IllegalArgumentException("renames.txt:${i + 1}: falta ' => '")
			def replacement = body.substring(arrow + 4)
			if (replacement == '""') replacement = ''
			result << [file: file, pattern: Pattern.compile(body.substring(0, arrow), Pattern.MULTILINE), replacement: replacement]
		}
		return result
	}

	private String conditionals(String text, String name) {
		def lines = text.split('\n', -1)
		// Pila de estados: 'on' (rama que vale), 'off' (rama que no), 'done' (ya valió una rama anterior).
		def stack = []
		def directive = Pattern.compile(/^\s*\/\/#(if|elif|else|endif)\b\s*(.*)$/)
		for (int i = 0; i < lines.length; i++) {
			def line = lines[i]
			Matcher m = directive.matcher(line)
			if (m.find()) {
				def kind = m.group(1)
				def cond = m.group(2).trim()
				switch (kind) {
					case 'if':
						def parentOn = stack.every { it == 'on' }
						stack << (parentOn && evaluate(cond, name, i) ? 'on' : (parentOn ? 'off' : 'skip'))
						break
					case 'elif':
						check(stack, name, i)
						def top = stack.size() - 1
						if (stack[top] == 'off' && evaluate(cond, name, i)) stack[top] = 'on'
						else if (stack[top] == 'on') stack[top] = 'done'
						break
					case 'else':
						check(stack, name, i)
						def last = stack.size() - 1
						stack[last] = stack[last] == 'off' ? 'on' : (stack[last] == 'skip' ? 'skip' : 'done')
						break
					case 'endif':
						check(stack, name, i)
						stack.remove(stack.size() - 1)
						break
				}
				continue
			}
			if (stack.isEmpty()) continue
			if (stack.every { it == 'on' }) {
				lines[i] = line.replaceFirst(/^(\s*)\/\/\$\$ ?/, '$1')
			} else if (!line.trim().startsWith('//')) {
				lines[i] = line.replaceFirst(/^(\s*)/, '$1// ')
			}
		}
		if (!stack.isEmpty()) throw new IllegalStateException("${name}: falta //#endif")
		return lines.join('\n')
	}

	private static void check(List stack, String name, int i) {
		if (stack.isEmpty()) throw new IllegalStateException("${name}:${i + 1}: directiva sin //#if")
	}

	/** "MC >= 26.2", "MC < 26.2", etc. */
	private boolean evaluate(String cond, String name, int i) {
		def m = cond =~ /^MC\s*(>=|<=|>|<|==|!=)\s*([0-9.]+)$/
		if (!m.matches()) throw new IllegalArgumentException("${name}:${i + 1}: condición no válida: ${cond}")
		int cmp = compare(minecraftVersion, m.group(2))
		switch (m.group(1)) {
			case '>=': return cmp >= 0
			case '<=': return cmp <= 0
			case '>': return cmp > 0
			case '<': return cmp < 0
			case '==': return cmp == 0
			default: return cmp != 0
		}
	}

	private static int compare(String a, String b) {
		def pa = a.tokenize('.').collect { it as int }
		def pb = b.tokenize('.').collect { it as int }
		for (int i = 0; i < Math.max(pa.size(), pb.size()); i++) {
			int x = i < pa.size() ? pa[i] : 0
			int y = i < pb.size() ? pb[i] : 0
			if (x != y) return x <=> y
		}
		return 0
	}
}
