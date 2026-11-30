// Guarda los fotogramas de los efectos de encantamiento animados (ver generators.js) como PNG.
// Uso: node tools/glint_frames/render.js   (requiere Node y Playwright con Chromium)
// Escribe assets/freedomclient/textures/glint/<efecto>/frame_00.png ... Cada píxel del dibujo se guarda como un
// bloque de SCALE × SCALE píxeles iguales, para que siga nítido aunque el juego suavice la textura al dibujarla.
const fs = require('fs');
const path = require('path');
const { chromium } = require('playwright');

const ROOT = path.resolve(__dirname, '..', '..');
const OUT = path.join(ROOT, 'src/main/resources/assets/freedomclient/textures/glint');
const CODE = fs.readFileSync(path.join(__dirname, 'generators.js'), 'utf8');
const SCALE = 1;

(async () => {
	const browser = await chromium.launch();
	const page = await browser.newPage();
	await page.setContent('<!doctype html><canvas id="c"></canvas>');
	await page.addScriptTag({ content: CODE + '\nwindow.STYLES = STYLES; window.Pixels = Pixels; window.PX = PX;' });
	const names = await page.evaluate(() => Object.keys(window.STYLES));
	for (const name of names) {
		const frames = await page.evaluate(([n, scale]) => {
			const style = window.STYLES[n], data = style.prep(), size = window.PX;
			const c = document.getElementById('c');
			c.width = c.height = size * scale;
			const g = c.getContext('2d'), out = [];
			for (let k = 0; k < style.frames; k++) {
				const p = new window.Pixels();
				style.gen(p, k, style.frames, data);
				const img = g.createImageData(size * scale, size * scale);
				for (let y = 0; y < size * scale; y++) for (let x = 0; x < size * scale; x++) {
					const from = (Math.floor(y / scale) * size + Math.floor(x / scale)) * 4, to = (y * size * scale + x) * 4;
					for (let i = 0; i < 4; i++) img.data[to + i] = p.d[from + i];
				}
				g.putImageData(img, 0, 0);
				out.push(c.toDataURL('image/png'));
			}
			return out;
		}, [name, SCALE]);
		const dir = path.join(OUT, name);
		fs.mkdirSync(dir, { recursive: true });
		for (const file of fs.readdirSync(dir)) if (/^frame_\d+\.png(\.mcmeta)?$/.test(file)) fs.unlinkSync(path.join(dir, file));
		frames.forEach((url, k) => {
			fs.writeFileSync(path.join(dir, `frame_${String(k).padStart(2, '0')}.png`), Buffer.from(url.split(',')[1], 'base64'));
		});
		console.log(`${name}: ${frames.length} frames`);
	}
	await browser.close();
})();
