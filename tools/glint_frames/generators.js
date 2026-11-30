// Dibujo de los efectos de encantamiento animados (Visuals → Glint color): cada uno es una serie de fotogramas de
// 128 × 128 que se repiten sin cortes. Es el mismo código que la vista previa en 3D de las ideas, para que en el juego
// se vean igual. Lo usa render.js para guardar los fotogramas en assets/freedomclient/textures/glint/<efecto>/.
// prep() prepara lo fijo del efecto (posiciones, ruido) y gen(c, k, N, d) dibuja el fotograma k de N en el lienzo c.
const TW = 128;
const TAU = Math.PI * 2;

// ---------------------------------------------------------------- utilidades
const clamp = (v, a = 0, b = 1) => v < a ? a : v > b ? b : v;
const fract = v => v - Math.floor(v);
const smooth = (a, b, v) => { const t = clamp((v - a) / (b - a)); return t * t * (3 - 2 * t); };
const pdist = (a, b) => { const d = Math.abs(fract(a - b)); return Math.min(d, 1 - d); };
const gauss = v => Math.exp(-v * v);
function rng(seed) { let s = (seed % 2147483646) + 1; return () => (s = s * 16807 % 2147483647) / 2147483647; }
function lattice(seed, px, py) { const r = rng(seed), g = new Float32Array(px * py); for (let i = 0; i < g.length; i++) g[i] = r(); return g; }
function vnoise(g, px, py, x, y) {
	const xi = Math.floor(x), yi = Math.floor(y), fx = x - xi, fy = y - yi;
	const x0 = ((xi % px) + px) % px, y0 = ((yi % py) + py) % py, x1 = (x0 + 1) % px, y1 = (y0 + 1) % py;
	const u = fx * fx * (3 - 2 * fx), v = fy * fy * (3 - 2 * fy);
	const a = g[y0 * px + x0], b = g[y0 * px + x1], c = g[y1 * px + x0], d = g[y1 * px + x1];
	return a + (b - a) * u + (c - a) * v + (a - b - c + d) * u * v;
}
/** Ruido que se repite sin cortes en el cuadro [0,1)²: periodos px × py en la primera octava. */
function fbm(seed, px, py, oct) {
	const L = [];
	for (let o = 0; o < oct; o++) L.push([lattice(seed + o * 131, px << o, py << o), px << o, py << o]);
	return (x, y) => { let s = 0, amp = .5, n = 0; for (const [g, a, b] of L) { s += amp * vnoise(g, a, b, x * a, y * b); n += amp; amp *= .5; } return s / n; };
}
/** Pinta píxel a píxel: f(x, y, out) con x, y en [0,1) y out = [r, g, b] (0..255). */
function pix(c, f) {
	const img = c.createImageData(TW, TW), a = img.data, o = [0, 0, 0];
	for (let j = 0; j < TW; j++) for (let i = 0; i < TW; i++) {
		o[0] = o[1] = o[2] = 0; f((i + .5) / TW, (j + .5) / TW, o);
		const k = (j * TW + i) * 4; a[k] = o[0]; a[k + 1] = o[1]; a[k + 2] = o[2]; a[k + 3] = 255;
	}
	c.putImageData(img, 0, 0);
}
/** Dibuja algo en (x, y) del cuadro y en sus copias de alrededor, para que la textura se repita sin cortes. */
function around(x, y, r, fn) {
	for (const ox of [-1, 0, 1]) for (const oy of [-1, 0, 1]) {
		const cx = x + ox, cy = y + oy;
		if (cx + r < 0 || cx - r > 1 || cy + r < 0 || cy - r > 1) continue;
		fn(cx * TW, cy * TW);
	}
}
const rgba = (r, g, b, a) => `rgba(${r | 0},${g | 0},${b | 0},${clamp(a).toFixed(3)})`;

// ---------------------------------------------------------------- Blossom: flores que brotan, se abren y se deshacen
function prepBlossom() {
	const r = rng(11), flowers = [];
	for (let i = 0; i < 3; i++) for (let j = 0; j < 3; j++) flowers.push({ x: (i + .2 + .6 * r()) / 3, y: (j + .2 + .6 * r()) / 3, o: r(), a: r() * TAU, s: .8 + .4 * r() });
	return { n: fbm(3, 4, 4, 3), flowers };
}
function genBlossom(c, k, N, d) {
	const ph = k / N;
	pix(c, (x, y, o) => {
		const band = gauss(pdist(y, 1 - ph) / .17), n = d.n(x, y);
		const v = .5 + .5 * band + .1 * (n - .5);
		o[0] = 255 * Math.min(1, v * 1.05); o[1] = 105 * v + 70 * band; o[2] = 175 * v + 45 * band;
	});
	c.globalCompositeOperation = 'lighter';
	for (const f of d.flowers) {
		const p = fract(ph + f.o), s = f.s;
		around(f.x, f.y, .14, (cx, cy) => {
			if (p < .28) {
				const q = p / .28, rr = (.012 + .022 * q) * s * TW;
				c.fillStyle = rgba(255, 175, 215, .25 + .6 * q);
				c.beginPath(); c.ellipse(cx, cy, rr * .75, rr * 1.15, 0, 0, TAU); c.fill();
				return;
			}
			const open = p < .55 ? smooth(.28, .55, p) : 1, gone = p > .8 ? (p - .8) / .2 : 0;
			const R = (.022 + .045 * open) * s * TW, pr = (.013 + .02 * open) * s * TW;
			if (p > .5 && p < .85) {
				const glow = c.createRadialGradient(cx, cy, 0, cx, cy, R * 2.2);
				glow.addColorStop(0, rgba(255, 140, 205, .55 * (1 - gone))); glow.addColorStop(1, rgba(255, 140, 205, 0));
				c.fillStyle = glow; c.beginPath(); c.arc(cx, cy, R * 2.2, 0, TAU); c.fill();
			}
			for (let i = 0; i < 5; i++) {
				const ang = f.a + i * TAU / 5 + gone * 1.4, dist = R * (1 + gone * 1.6);
				const px = cx + Math.cos(ang) * dist * .62, py = cy + Math.sin(ang) * dist * .62 - gone * .09 * TW;
				c.fillStyle = rgba(255, 185 + 40 * open, 225, (.8 - .2 * open) * (1 - gone));
				c.beginPath(); c.ellipse(px, py, pr * 1.05, pr * .68, ang, 0, TAU); c.fill();
			}
			if (gone < 1) { c.fillStyle = rgba(255, 245, 200, .9 * (1 - gone)); c.beginPath(); c.arc(cx, cy, pr * .45, 0, TAU); c.fill(); }
		});
	}
	c.globalCompositeOperation = 'source-over';
}

// ---------------------------------------------------------------- Night: nebulosa, estrellas que titilan y una fugaz
function prepNight() {
	const r = rng(23), stars = [];
	for (let i = 0; i < 46; i++) stars.push({ x: r(), y: r(), o: r(), rate: 1 + (r() * 3 | 0), big: r() > .82 });
	return { n: fbm(5, 3, 3, 4), m: fbm(9, 2, 2, 3), stars };
}
function genNight(c, k, N, d) {
	const ph = k / N;
	pix(c, (x, y, o) => {
		const n = d.n(x, y), m = d.m(x, y), neb = clamp((n - .32) * 1.9), pink = clamp((m - .55) * 2.5);
		const v = .46 + .5 * neb;
		o[0] = 105 * v + 90 * pink * neb; o[1] = 58 * v; o[2] = 235 * v + 10 * pink;
	});
	c.globalCompositeOperation = 'lighter';
	for (const s of d.stars) {
		const tw = .3 + .7 * Math.max(0, Math.sin(TAU * (ph * s.rate + s.o)));
		around(s.x, s.y, .03, (cx, cy) => {
			c.fillStyle = rgba(255, 250, 255, tw); c.fillRect(cx - 1, cy - 1, 2, 2);
			if (s.big) { c.fillStyle = rgba(220, 200, 255, .55 * tw); c.fillRect(cx - 3, cy - .5, 6, 1); c.fillRect(cx - .5, cy - 3, 1, 6); }
		});
	}
	if (ph < .24) {
		const q = ph / .24, a = Math.sin(Math.PI * q), hx = .06 + .86 * q, hy = .14 + .42 * q;
		around(hx, hy, .3, (cx, cy) => {
			const tx = cx - .27 * TW * .9, ty = cy - .27 * TW * .44;
			const g = c.createLinearGradient(cx, cy, tx, ty);
			g.addColorStop(0, rgba(255, 255, 255, a)); g.addColorStop(1, rgba(170, 130, 255, 0));
			c.strokeStyle = g; c.lineWidth = 2.2; c.beginPath(); c.moveTo(cx, cy); c.lineTo(tx, ty); c.stroke();
			c.fillStyle = rgba(255, 255, 255, a); c.beginPath(); c.arc(cx, cy, 2, 0, TAU); c.fill();
		});
	}
	c.globalCompositeOperation = 'source-over';
}

// Efectos que se guardan: fotogramas y lo que hay que llamar para dibujarlos (la velocidad y el movimiento están en
// GlintStyles.java).
const STYLES = {
	blossom: { frames: 24, prep: prepBlossom, gen: genBlossom },
	night: { frames: 32, prep: prepNight, gen: genNight },
};
