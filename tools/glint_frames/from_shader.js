// Saca los fotogramas de un efecto de encantamiento directamente del shader del brillo
// (src/main/resources/assets/minecraft/shaders/core/glint.fsh), para los efectos que dibuja el shader y no tienen
// dibujo propio en generators.js (Void, Toxic). Los fotogramas se usan cuando el shader no está (con Iris) y en el
// cuadro de la página de efectos cuando no hay mundo.
// Uso: node tools/glint_frames/from_shader.js   (requiere Node y Playwright con Chromium)
// Escribe assets/freedomclient/textures/glint/<efecto>/frame_00.png ... de 64 × 64: el modo de la armadura o de los
// objetos 3D del efecto, a 10 fotogramas por segundo (GlintStyles los pone a ese ritmo).
const fs = require('fs');
const path = require('path');
const { chromium } = require('playwright');

const ROOT = path.resolve(__dirname, '..', '..');
const OUT = path.join(ROOT, 'src/main/resources/assets/freedomclient/textures/glint');
const SHADERS = path.join(ROOT, 'src/main/resources/assets/minecraft/shaders/core');
/** Efecto: modo del shader y fotogramas (a 10 por segundo; Void vuelve a empezar justo cada 4,2 s). */
const EFFECTS = { void: { mode: 11, frames: 42 }, toxic: { mode: 14, frames: 40 } };
const SIZE = 64;

// Lo que el shader trae de Minecraft con #moj_import, en uniforms sueltos (WebGL no tiene los bloques de Minecraft).
const INCLUDES = {
	fog: `uniform vec4 FogColor; uniform float FogEnvironmentalStart; uniform float FogEnvironmentalEnd;
uniform float FogRenderDistanceStart; uniform float FogRenderDistanceEnd; uniform float FogSkyEnd; uniform float FogCloudsEnd;
float linear_fog_value(float d, float s, float e) { return d <= s ? 0.0 : d >= e ? 1.0 : (d - s) / (e - s); }
float total_fog_value(float a, float b, float es, float ee, float rs, float re) { return max(linear_fog_value(a, es, ee), linear_fog_value(b, rs, re)); }
float fog_spherical_distance(vec3 p) { return length(p); }
float fog_cylindrical_distance(vec3 p) { return max(length(p.xz), abs(p.y)); }`,
	globals: 'uniform float GlintAlpha; uniform float GameTime;',
	dynamictransforms: 'uniform mat4 ModelViewMat; uniform vec4 ColorModulator; uniform vec3 ModelOffset; uniform mat4 TextureMat;',
	projection: 'uniform mat4 ProjMat;',
};
const prepare = source => source
	.replace('#version 330', '#version 300 es\nprecision highp float;\nprecision highp int;\nprecision highp sampler2D;')
	.replace(/#moj_import <minecraft:(\w+)\.glsl>/g, (_, name) => INCLUDES[name]);

(async () => {
	const vs = prepare(fs.readFileSync(path.join(SHADERS, 'glint.vsh'), 'utf8'));
	const fsh = prepare(fs.readFileSync(path.join(SHADERS, 'glint.fsh'), 'utf8'));
	const browser = await chromium.launch();
	const page = await browser.newPage();
	for (const [name, effect] of Object.entries(EFFECTS)) {
		const frames = await page.evaluate(([vs, fsh, mode, count, size]) => {
			const canvas = document.createElement('canvas');
			canvas.width = canvas.height = size;
			const gl = canvas.getContext('webgl2', { preserveDrawingBuffer: true, premultipliedAlpha: false });
			const shader = (type, source) => {
				const s = gl.createShader(type);
				gl.shaderSource(s, source);
				gl.compileShader(s);
				if (!gl.getShaderParameter(s, gl.COMPILE_STATUS)) throw new Error(gl.getShaderInfoLog(s));
				return s;
			};
			const program = gl.createProgram();
			gl.attachShader(program, shader(gl.VERTEX_SHADER, vs));
			gl.attachShader(program, shader(gl.FRAGMENT_SHADER, fsh));
			gl.linkProgram(program);
			if (!gl.getProgramParameter(program, gl.LINK_STATUS)) throw new Error(gl.getProgramInfoLog(program));
			gl.useProgram(program);
			// Un cuadrado que llena la imagen, con coordenadas de 0 a 1.
			gl.bindBuffer(gl.ARRAY_BUFFER, gl.createBuffer());
			gl.bufferData(gl.ARRAY_BUFFER, new Float32Array([-1, -1, 0, 0, 0, 1, -1, 0, 1, 0, -1, 1, 0, 0, 1, 1, 1, 0, 1, 1]), gl.STATIC_DRAW);
			for (const [attribute, components, offset] of [['Position', 3, 0], ['UV0', 2, 12]]) {
				const location = gl.getAttribLocation(program, attribute);
				if (location < 0) continue;
				gl.enableVertexAttribArray(location);
				gl.vertexAttribPointer(location, components, gl.FLOAT, false, 20, offset);
			}
			const uniform = n => gl.getUniformLocation(program, n);
			const identity = [1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1];
			gl.uniformMatrix4fv(uniform('ModelViewMat'), false, identity);
			gl.uniformMatrix4fv(uniform('ProjMat'), false, identity);
			gl.uniform4f(uniform('ColorModulator'), 1, 1, 1, 1);
			gl.uniform1f(uniform('GlintAlpha'), 1);
			for (const fog of ['FogEnvironmentalStart', 'FogRenderDistanceStart']) gl.uniform1f(uniform(fog), 1e6);
			for (const fog of ['FogEnvironmentalEnd', 'FogRenderDistanceEnd']) gl.uniform1f(uniform(fog), 2e6);
			const out = [];
			for (let k = 0; k < count; k++) {
				// Columna 3 de la matriz: modo y tiempo (como GlintStyles.matrix).
				const matrix = identity.slice();
				matrix[8] = mode;
				matrix[9] = 100 + k / 10;
				gl.uniformMatrix4fv(uniform('TextureMat'), false, matrix);
				gl.viewport(0, 0, size, size);
				gl.clearColor(0, 0, 0, 1);
				gl.clear(gl.COLOR_BUFFER_BIT);
				gl.drawArrays(gl.TRIANGLE_STRIP, 0, 4);
				// Lo que sale del shader es la raíz del color que se suma (el brillo suma color × color), igual que lo que
				// tiene que tener la textura de un fotograma. readPixels empieza por abajo, que es donde está la fila 0 de
				// la textura (coordenada 0), así que va tal cual.
				const pixels = new Uint8Array(size * size * 4);
				gl.readPixels(0, 0, size, size, gl.RGBA, gl.UNSIGNED_BYTE, pixels);
				const flat = document.createElement('canvas');
				flat.width = flat.height = size;
				const g = flat.getContext('2d');
				const image = g.createImageData(size, size);
				image.data.set(pixels);
				g.putImageData(image, 0, 0);
				out.push(flat.toDataURL('image/png'));
			}
			return out;
		}, [vs, fsh, effect.mode, effect.frames, SIZE]);
		const dir = path.join(OUT, name);
		fs.mkdirSync(dir, { recursive: true });
		for (const file of fs.readdirSync(dir)) if (file.startsWith('frame_')) fs.unlinkSync(path.join(dir, file));
		frames.forEach((url, k) => fs.writeFileSync(path.join(dir, `frame_${String(k).padStart(2, '0')}.png`), Buffer.from(url.split(',')[1], 'base64')));
		console.log(`${name}: ${frames.length} frames`);
	}
	await browser.close();
})();
