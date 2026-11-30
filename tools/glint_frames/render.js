// Guarda los fotogramas de los efectos de encantamiento animados (ver generators.js) como PNG, dibujados por un
// navegador para que salgan igual que en la vista previa.
// Uso: node tools/glint_frames/render.js   (requiere Node y Playwright con Chromium)
// Escribe assets/freedomclient/textures/glint/<efecto>/frame_00.png ... y su .mcmeta (suavizado, como el brillo de
// Minecraft).
const fs = require('fs');
const path = require('path');
const { chromium } = require('playwright');

const ROOT = path.resolve(__dirname, '..', '..');
const OUT = path.join(ROOT, 'src/main/resources/assets/freedomclient/textures/glint');
const CODE = fs.readFileSync(path.join(__dirname, 'generators.js'), 'utf8');

(async () => {
	const browser = await chromium.launch();
	const page = await browser.newPage();
	await page.setContent('<!doctype html><canvas id="c" width="128" height="128"></canvas>');
	await page.addScriptTag({ content: CODE + '\nwindow.STYLES = STYLES;' });
	const names = await page.evaluate(() => Object.keys(window.STYLES));
	for (const name of names) {
		const frames = await page.evaluate(n => {
			const style = window.STYLES[n], data = style.prep(), c = document.getElementById('c'), g = c.getContext('2d'), out = [];
			for (let k = 0; k < style.frames; k++) {
				g.globalCompositeOperation = 'source-over';
				g.clearRect(0, 0, 128, 128);
				style.gen(g, k, style.frames, data);
				out.push(c.toDataURL('image/png'));
			}
			return out;
		}, name);
		const dir = path.join(OUT, name);
		fs.mkdirSync(dir, { recursive: true });
		for (const file of fs.readdirSync(dir)) if (/^frame_\d+\.png(\.mcmeta)?$/.test(file)) fs.unlinkSync(path.join(dir, file));
		frames.forEach((url, k) => {
			const file = path.join(dir, `frame_${String(k).padStart(2, '0')}.png`);
			fs.writeFileSync(file, Buffer.from(url.split(',')[1], 'base64'));
			fs.writeFileSync(file + '.mcmeta', '{\n\t"texture": {\n\t\t"blur": true\n\t}\n}\n');
		});
		console.log(`${name}: ${frames.length} frames`);
	}
	await browser.close();
})();
