#!/usr/bin/env bash
# Muestra las firmas (javap) de clases de Minecraft con los nombres de Mojang, para la versión del proyecto.
# Uso: ./scripts/api-probe/probe.sh [fichero-con-clases]   (requiere haber ejecutado ./gradlew build antes)
set -euo pipefail

CLASSES_FILE="${1:-scripts/api-probe/classes.txt}"

jar=""
while IFS= read -r candidate; do
	if unzip -l "$candidate" 2>/dev/null | grep -q 'net/minecraft/client/Minecraft.class'; then
		jar="$candidate"
		break
	fi
done < <(find "$HOME/.gradle" .gradle build -name '*.jar' -path '*minecraft*' 2>/dev/null | grep -v -- '-sources' | grep -- "${PROBE_JAR_FILTER:-}" | sort)

if [ -z "$jar" ]; then
	echo "No se encontró el jar de Minecraft mapeado" >&2
	exit 1
fi
echo "Jar: $jar"

classpath="$jar"
while IFS= read -r lib; do classpath="$classpath:$lib"; done < <(find "$HOME/.gradle/caches/modules-2" -name '*.jar' 2>/dev/null)

# Una línea "?texto" lista las clases del jar que lo contienen; "Clase" muestra sus firmas; "Clase#metodo" muestra el bytecode de ese método (útil para mixins); "Clase =~ texto" el bytecode alrededor de ese texto.
grep -v '^\s*\(#\|$\)' "$CLASSES_FILE" | while IFS= read -r line; do
	echo
	echo "==================== $line"
	if [[ "$line" == \&* ]]; then
		# "&regex": qué clases de los mods de dependencias (ya remapeados con nombres de Mojang) contienen el texto.
		pattern="${line#&}"
		find .gradle "$HOME/.gradle/caches/modules-2" -name '*.jar' 2>/dev/null | grep -E 'remapped|modrinth' | grep -v -- '-sources' | sort -u | while IFS= read -r dep; do
			dir=$(mktemp -d)
			unzip -q -o "$dep" -d "$dir" 2>/dev/null || true
			hits=$(cd "$dir" && grep -r -a -o -E -- "$pattern" . 2>/dev/null | sort -u | head -60 || true)
			if [ -n "$hits" ]; then
				echo "-- $dep"
				echo "$hits"
			fi
			rm -rf "$dir"
		done || true
	elif [[ "$line" == %* ]]; then
		# "%nombre:texto": clases que contienen "texto" en los jars de dependencias cuyo nombre contiene "nombre".
		spec="${line#%}"
		name="${spec%%:*}"
		pattern="${spec#*:}"
		find "$HOME/.gradle/caches/modules-2" -name "*${name}*.jar" 2>/dev/null | grep -v -- '-sources' | head -3 | while IFS= read -r dep; do
			echo "-- $dep"
			unzip -l "$dep" | grep -i -- "$pattern" | awk '{print $4}' | head -40 || true
		done || true
	elif [[ "$line" == \!* ]]; then
		# "!texto": como "?texto" pero sin límite de líneas.
		unzip -l "$jar" | grep -i -- "${line#!}" | awk '{print $4}' || true
	elif [[ "$line" == \?* ]]; then
		unzip -l "$jar" | grep -i -- "${line#?}" | head -20 || true
	elif [[ "$line" == @* ]]; then
		unzip -p "$jar" "${line#@}" 2>&1 | head -40
	elif [[ "$line" == *" =~ "* ]]; then
		# "Clase =~ regex": las líneas del bytecode de toda la clase alrededor de donde aparece el texto.
		class="${line%% =~ *}"
		pattern="${line#* =~ }"
		javap -c -p -cp "$classpath" "$class" 2>&1 | grep -n -E -B10 -A6 -- "$pattern" | head -160 || true
	elif [[ "$line" == *" ~ "* ]]; then
		# "Clase ~ regex": solo las firmas de la clase que encajan con la expresión.
		class="${line%% ~ *}"
		pattern="${line#* ~ }"
		javap -p -cp "$classpath" "$class" 2>&1 | grep -E -- "$pattern|^Compiled|class |interface |Error" | grep -v -E 'lambda\$|access\$|\$\$' || true
	elif [[ "$line" == *"#"* ]]; then
		class="${line%%#*}"
		method="${line##*#}"
		javap -c -p -cp "$classpath" "$class" 2>&1 | awk -v m=" $method(" 'index($0, m) && /\(/ {p=1} p {print} p && /^$/ {p=0}' || true
	else
		javap -p -cp "$classpath" "$line" 2>&1 | grep -v -E 'lambda\$|access\$|\$\$' || true
	fi
done
