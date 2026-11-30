// Dibujo de los efectos de encantamiento animados (Visuals → Glint color), en el estilo de píxeles del juego: cada
// fotograma es un cuadro de PX × PX píxeles que se repite sin cortes, con pocos colores y tramado en vez de
// degradados. En la armadura cada píxel del cuadro cae justo en un píxel de la armadura (ver GlintStyles.java).
// Lo usa render.js para guardar los fotogramas en assets/freedomclient/textures/glint/<efecto>/.
// prep() prepara lo fijo del efecto (posiciones, ruido) y gen(p, k, N, d) dibuja el fotograma k de N en los píxeles p.
const PX = 64;
const TAU = Math.PI * 2;

// ---------------------------------------------------------------- utilidades
const clamp = (v, a = 0, b = 1) => v < a ? a : v > b ? b : v;
const fract = v => v - Math.floor(v);
const pdist = (a, b) => { const d = Math.abs(fract(a - b)); return Math.min(d, 1 - d); };
const gauss = v => Math.exp(-v * v);
const wrap = v => ((v % PX) + PX) % PX;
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

/** Tramado ordenado de 4 × 4: los tonos intermedios se hacen con píxeles sueltos de los dos colores vecinos. */
const BAYER = [0, 8, 2, 10, 12, 4, 14, 6, 3, 11, 1, 9, 15, 7, 13, 5].map(v => (v + .5) / 16);
/** Escoge uno de los colores de la paleta (de oscuro a claro) para la intensidad v en el píxel (x, y). */
function tone(palette, v, x, y) {
	const level = Math.floor(clamp(v) * (palette.length - 1) + BAYER[(y & 3) * 4 + (x & 3)]);
	return palette[Math.min(palette.length - 1, level)];
}

/** Los píxeles de un fotograma: se pintan con coordenadas enteras que dan la vuelta por los bordes. */
class Pixels {
	constructor() { this.d = new Uint8ClampedArray(PX * PX * 4); }
	set(x, y, c) { const k = (wrap(y) * PX + wrap(x)) * 4; this.d[k] = c[0]; this.d[k + 1] = c[1]; this.d[k + 2] = c[2]; this.d[k + 3] = 255; }
	/** Mezcla el color con lo que hay (a de 0 a 1). */
	mix(x, y, c, a) {
		const k = (wrap(y) * PX + wrap(x)) * 4, d = this.d;
		d[k] += (c[0] - d[k]) * a; d[k + 1] += (c[1] - d[k + 1]) * a; d[k + 2] += (c[2] - d[k + 2]) * a;
	}
	/** Rellena cada píxel con f(x, y), con x e y enteros. */
	fill(f) { for (let y = 0; y < PX; y++) for (let x = 0; x < PX; x++) this.set(x, y, f(x, y)); }
	/** Un dibujo de píxeles: filas de caracteres centradas en (x, y); cada carácter es un color de colors, "." nada. */
	sprite(rows, x, y, colors) {
		const h = rows.length, w = rows[0].length;
		for (let j = 0; j < h; j++) for (let i = 0; i < w; i++) {
			const c = colors[rows[j][i]];
			if (c) this.set(x + i - (w >> 1), y + j - (h >> 1), c);
		}
	}
}

// ---------------------------------------------------------------- Blossom: flores que brotan, se abren y se deshacen
const BLOSSOM_GROUND = [[110, 34, 80], [158, 58, 116], [210, 90, 158], [246, 132, 192], [255, 178, 220]];
const PETAL = [255, 150, 205], PETAL_LIGHT = [255, 208, 232], PISTIL = [255, 238, 160], PETAL_DIM = [214, 104, 166];
// Flor de cerezo de cinco pétalos, el botón a medio abrir y el capullo.
const SAKURA = ['..P..', 'PPpPP', '.pcp.', '.PpP.', 'P...P'];
const HALF = ['.P.', 'PcP', '.P.'];
const BUD = ['p', 'P'];
/** Puntas de los cinco pétalos, para que salgan volando al deshacerse (dirección de cada una). */
const TIPS = [[0, -2, 0, -1], [-2, -1, -1, 0], [2, -1, 1, 0], [-2, 2, -1, 1], [2, 2, 1, 1]];

function prepBlossom() {
	const r = rng(11), flowers = [];
	for (let i = 0; i < 3; i++) for (let j = 0; j < 3; j++) flowers.push({ x: Math.floor((i + .2 + .6 * r()) * PX / 3), y: Math.floor((j + .2 + .6 * r()) * PX / 3), o: r() });
	return { n: fbm(3, 4, 4, 2), flowers };
}
function genBlossom(p, k, N, d) {
	const ph = k / N;
	// Fondo rosa con una franja de luz que sube despacio (una vez por vuelta).
	p.fill((x, y) => {
		const u = (x + .5) / PX, v = (y + .5) / PX;
		const band = gauss(pdist(v, 1 - ph) / .15);
		return tone(BLOSSOM_GROUND, .1 + .8 * band + .12 * (d.n(u, v) - .5), x, y);
	});
	const colors = { P: PETAL, p: PETAL_LIGHT, c: PISTIL };
	for (const f of d.flowers) {
		const t = fract(ph * 2 + f.o);
		if (t < .12) continue;
		if (t < .3) p.sprite(t < .2 ? ['P'] : BUD, f.x, f.y, colors);
		else if (t < .42) p.sprite(HALF, f.x, f.y, colors);
		else if (t < .78) {
			p.sprite(SAKURA, f.x, f.y, colors);
			// Un brillo alrededor cuando está del todo abierta.
			if (t > .5 && t < .7) for (const [dx, dy] of [[-3, 0], [3, 0], [0, -3], [0, 3], [-2, -2], [2, -2], [-2, 3], [2, 3]]) p.mix(f.x + dx, f.y + dy, PETAL, .45);
		} else {
			// Se deshace: cada pétalo sale volando hacia fuera y hacia arriba, y se apaga.
			const q = (t - .78) / .22, step = Math.floor(q * 6);
			for (const [tx, ty, dx, dy] of TIPS) p.set(f.x + tx + dx * step, f.y + ty + dy * step - step, q < .5 ? PETAL : PETAL_DIM);
		}
	}
}

// ---------------------------------------------------------------- Night: nebulosa, estrellas que titilan y una fugaz
const NIGHT_SKY = [[40, 20, 98], [60, 33, 140], [86, 50, 186], [118, 74, 228], [150, 104, 250]];
const NEBULA_PINK = [150, 64, 200];
const STAR = [255, 250, 255], STAR_LILAC = [212, 192, 255], STAR_DIM = [150, 128, 232];

function prepNight() {
	const r = rng(23), stars = [];
	for (let i = 0; i < 28; i++) stars.push({ x: Math.floor(r() * PX), y: Math.floor(r() * PX), o: r(), rate: 1 + Math.floor(r() * 3), size: i < 3 ? 2 : i < 10 ? 1 : 0 });
	return { n: fbm(5, 3, 3, 3), m: fbm(9, 2, 2, 2), stars };
}
function genNight(p, k, N, d) {
	const ph = k / N;
	p.fill((x, y) => {
		const u = (x + .5) / PX, v = (y + .5) / PX;
		const neb = clamp((d.n(u, v) - .3) * 1.9), c = tone(NIGHT_SKY, .12 + .8 * neb, x, y);
		return d.m(u, v) > .62 && neb > .45 ? [(c[0] + NEBULA_PINK[0]) / 2, (c[1] + NEBULA_PINK[1]) / 2, (c[2] + NEBULA_PINK[2]) / 2] : c;
	});
	// Estrellas: de un píxel, en cruz pequeña y en cruz grande, cada una titilando a su ritmo.
	for (const s of d.stars) {
		const tw = .5 + .5 * Math.sin(TAU * (ph * s.rate + s.o));
		if (s.size === 0) { p.set(s.x, s.y, tw > .66 ? STAR : tw > .33 ? STAR_LILAC : STAR_DIM); continue; }
		p.set(s.x, s.y, tw > .4 ? STAR : STAR_LILAC);
		if (tw > .55) for (const [dx, dy] of [[1, 0], [-1, 0], [0, 1], [0, -1]]) p.set(s.x + dx, s.y + dy, STAR_LILAC);
		if (s.size === 2 && tw > .8) for (const [dx, dy] of [[2, 0], [-2, 0], [0, 2], [0, -2]]) p.set(s.x + dx, s.y + dy, STAR_DIM);
	}
	// Estrella fugaz al principio de cada vuelta: dos píxeles a la derecha por cada uno abajo, con la cola que se apaga.
	if (ph < .25) {
		const q = ph / .25, hx = 4 + Math.round(q * 48), hy = 8 + Math.round(q * 24);
		const tail = [STAR, STAR, STAR_LILAC, STAR_LILAC, STAR_LILAC, STAR_DIM, STAR_DIM, STAR_DIM];
		tail.forEach((c, i) => {
			if (q > .8 && i < Math.round((q - .8) / .2 * tail.length)) return;
			p.set(hx - 2 * i, hy - i, c);
			p.set(hx - 2 * i - 1, hy - i, c);
		});
	}
}

// Efectos que se guardan: fotogramas y lo que hay que llamar para dibujarlos (la velocidad y el movimiento están en
// GlintStyles.java).
const STYLES = {
	blossom: { frames: 48, prep: prepBlossom, gen: genBlossom },
	night: { frames: 32, prep: prepNight, gen: genNight },
};
