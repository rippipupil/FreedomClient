// Capas animadas de FreedomClient (Cosmetics → Capes): Chess y Tokyo (Stars sale de una imagen, ver
// stars_from_image.py). Diseños propios en píxeles: cada
// fotograma es la cara de la capa (W × H, la de una capa de Minecraft de 10 × 16 multiplicada por 8) y se repite sin
// cortes. Lo usa render.js para guardar los fotogramas en assets/freedomclient/textures/cosmetic/ con la distribución
// de una capa de Minecraft (cara de fuera y de dentro, cantos y élitros); y la vista previa usa este mismo código.
// Cada capa: frames (cuántos), ms (cuánto dura cada uno), prep() lo fijo y draw(p, k, N, d) el fotograma k de N.
const W = 80, H = 128, S = 8;
const TAU = Math.PI * 2;

// ---------------------------------------------------------------- utilidades
const clamp = (v, a = 0, b = 1) => v < a ? a : v > b ? b : v;
const fract = v => v - Math.floor(v);
const lerp = (a, b, t) => a + (b - a) * t;
const mixc = (a, b, t) => [lerp(a[0], b[0], t), lerp(a[1], b[1], t), lerp(a[2], b[2], t)];
function rng(seed) { let s = (seed % 2147483646) + 1; return () => (s = s * 16807 % 2147483647) / 2147483647; }
/** Tramado ordenado de 4 × 4 para pasar de un tono a otro de píxel en píxel. */
const BAYER = [0, 8, 2, 10, 12, 4, 14, 6, 3, 11, 1, 9, 15, 7, 13, 5].map(v => (v + .5) / 16);
const dither = (x, y) => BAYER[(y & 3) * 4 + (x & 3)];
/** Tono de una paleta (de oscuro a claro) para la intensidad v, con tramado. */
function tone(palette, v, x, y) {
	const level = Math.floor(clamp(v) * (palette.length - 1) + dither(x, y));
	return palette[Math.min(palette.length - 1, level)];
}

/** Los píxeles de la cara de la capa (lo de fuera del borde no se pinta). */
class Face {
	constructor(w = W, h = H) { this.w = w; this.h = h; this.d = new Uint8ClampedArray(w * h * 4); }
	inside(x, y) { return x >= 0 && y >= 0 && x < this.w && y < this.h; }
	set(x, y, c) {
		x = Math.round(x); y = Math.round(y);
		if (!this.inside(x, y)) return;
		const k = (y * this.w + x) * 4; this.d[k] = c[0]; this.d[k + 1] = c[1]; this.d[k + 2] = c[2]; this.d[k + 3] = 255;
	}
	get(x, y) { const k = (y * this.w + x) * 4; return [this.d[k], this.d[k + 1], this.d[k + 2]]; }
	/** Mezcla el color con lo que hay (a de 0 a 1). */
	mix(x, y, c, a) {
		x = Math.round(x); y = Math.round(y);
		if (!this.inside(x, y) || a <= 0) return;
		const k = (y * this.w + x) * 4, d = this.d; a = clamp(a);
		d[k] += (c[0] - d[k]) * a; d[k + 1] += (c[1] - d[k + 1]) * a; d[k + 2] += (c[2] - d[k + 2]) * a; d[k + 3] = 255;
	}
	fill(f) { for (let y = 0; y < this.h; y++) for (let x = 0; x < this.w; x++) this.set(x, y, f(x, y)); }
	rect(x, y, w, h, c) { for (let j = 0; j < h; j++) for (let i = 0; i < w; i++) this.set(x + i, y + j, c); }
	/** Dibujo de píxeles: filas de caracteres con la esquina de arriba a la izquierda en (x, y); "." es nada. */
	sprite(rows, x, y, colors, flip = false) {
		const h = rows.length, w = rows[0].length;
		for (let j = 0; j < h; j++) for (let i = 0; i < w; i++) {
			const c = colors[rows[j][flip ? w - 1 - i : i]];
			if (c) this.set(x + i, y + j, c);
		}
	}
	/** Contorno de 1 píxel alrededor de lo que haya dibujado un sprite (para que destaque). */
	outline(rows, x, y, c, flip = false) {
		const h = rows.length, w = rows[0].length;
		const on = (i, j) => i >= 0 && j >= 0 && i < w && j < h && rows[j][flip ? w - 1 - i : i] !== '.';
		for (let j = -1; j <= h; j++) for (let i = -1; i <= w; i++) {
			if (on(i, j)) continue;
			if (on(i - 1, j) || on(i + 1, j) || on(i, j - 1) || on(i, j + 1)) this.set(x + i, y + j, c);
		}
	}
}

// ---------------------------------------------------------------- Chess: las piezas en grande, una tras otra
// Una pieza blanca enorme sobre un tablero oscuro, con un foco detrás: peón, caballo, alfil, torre, reina y rey. Cada
// una se queda un momento mientras un brillo la recorre en diagonal, y luego una línea dorada sube desde la base
// convirtiéndola en la siguiente, soltando chispas. Las piezas son de revolución (se sombrean como un cilindro con la
// luz por la izquierda) menos el caballo, que es una silueta de perfil.
const ORDER = ['pawn', 'knight', 'bishop', 'rook', 'queen', 'king'];
const HOLD = 3, MORPH = 4, PER = HOLD + MORPH;
const CX = 40, BASE = 112;
/** Perfil de cada pieza: [y, medio ancho] de arriba abajo (se une en línea recta); la base es la misma en todas. */
const FOOT = [[96, 15], [99, 15], [100, 18], [104, 18], [105, 21], [111, 21]];
const PROFILES = {
	pawn: [[44, 0], [45, 6], [48, 9], [53, 10], [58, 9], [61, 7], [63, 9], [66, 9], [67, 6], [72, 7], [80, 9], [88, 12], [93, 14], ...FOOT],
	bishop: [[30, 0], [31, 2], [33, 3], [35, 2], [36, 4], [40, 8], [46, 11], [52, 11], [57, 9], [61, 6], [63, 9], [66, 9], [67, 6], [76, 7], [86, 10], [93, 14], ...FOOT],
	rook: [[40, 15], [47, 15], [48, 13], [51, 12], [53, 10], [76, 10], [84, 12], [90, 14], [93, 15], ...FOOT],
	queen: [[37, 13], [42, 14], [45, 13], [50, 10], [53, 8], [56, 10], [58, 10], [60, 7], [76, 8], [86, 11], [93, 14], ...FOOT],
	king: [[36, 2], [38, 3], [40, 9], [44, 12], [48, 11], [52, 9], [55, 11], [57, 11], [59, 8], [76, 8], [86, 11], [93, 14], ...FOOT],
};
/** El caballo: silueta de perfil (mirando a la izquierda) por puntos, de la oreja a la base y vuelta por el hocico. */
const KNIGHT = [[46, 27], [50, 33], [54, 38], [58, 50], [58, 64], [56, 78], [55, 88], [54, 93], [26, 93], [28, 86], [30, 78], [36, 68], [40, 62],
	[30, 62], [23, 58], [21, 54], [24, 49], [32, 40], [38, 34], [42, 31]];
const WHITE = [[64, 58, 74], [150, 142, 160], [190, 183, 198], [222, 217, 228], [242, 239, 246], [255, 255, 255]];

function halfWidth(profile, y) {
	if (y < profile[0][0] || y > profile[profile.length - 1][0]) return -1;
	for (let i = 0; i < profile.length - 1; i++) {
		const [y0, w0] = profile[i], [y1, w1] = profile[i + 1];
		if (y >= y0 && y <= y1) return y1 === y0 ? Math.max(w0, w1) : Math.round(lerp(w0, w1, (y - y0) / (y1 - y0)));
	}
	return -1;
}
function insidePolygon(points, x, y) {
	let inside = false;
	for (let i = 0, j = points.length - 1; i < points.length; j = i++) {
		const [xi, yi] = points[i], [xj, yj] = points[j];
		if ((yi > y) !== (yj > y) && x < (xj - xi) * (y - yi) / (yj - yi) + xi) inside = !inside;
	}
	return inside;
}
/** Máscara de una pieza: 0 nada, si no la intensidad de su luz (0 a 1). Con su contorno aparte (-1). */
function pieceShade(name, x, y) {
	const inPiece = (px, py) => {
		const dx = px + .5 - CX;
		if (name === 'knight') return (py >= 93 && halfWidth(FOOT, py) >= Math.abs(dx)) || insidePolygon(KNIGHT, px + .5, py + .5);
		// La cruz del rey, encima de su cabeza.
		if (name === 'king' && py >= 22 && py < 36) return Math.abs(dx) <= 2 || (py >= 26 && py < 30 && Math.abs(dx) <= 6);
		const hw = halfWidth(PROFILES[name], py);
		if (hw < 0) return false;
		// Almenas de la torre: dos huecos a cada lado en lo alto.
		if (name === 'rook' && py >= 40 && py < 45 && Math.abs(dx) > 3 && Math.abs(dx) < 8) return false;
		// Corona de la reina: cinco puntas que se afinan hacia arriba.
		if (name === 'queen' && py < 41) return Math.abs(dx) <= hw && [-12, -6, 0, 6, 12].some(c => Math.abs(dx - c) <= (py - 37) * .9 + .6);
		return Math.abs(dx) <= hw;
	};
	// Las bolas de las puntas de la corona.
	const extra = (px, py) => name === 'queen' && [-12, -6, 0, 6, 12].some(c => Math.hypot(px + .5 - CX - c, py + .5 - (c === 0 ? 33 : 35)) < (c === 0 ? 2.4 : 2));
	const on = (px, py) => inPiece(px, py) || extra(px, py);
	if (!on(x, y)) return on(x - 1, y) || on(x + 1, y) || on(x, y - 1) || on(x, y + 1) ? -1 : 0;
	// Sombreado de cilindro: luz por la izquierda, sombra a la derecha, un brillo vertical y el borde de abajo de
	// cada anillo más oscuro.
	let n;
	if (name === 'knight') n = clamp((x - 30) / 28) * 2 - 1;
	else {
		const hw = Math.max(1, halfWidth(PROFILES[name], y) || 2);
		n = clamp((x + .5 - CX) / hw, -1, 1);
	}
	let v = .62 - .42 * n;
	if (Math.abs(n + .45) < .14) v += .3;
	if (!on(x, y + 1) || (name !== 'knight' && halfWidth(PROFILES[name], y + 1) > halfWidth(PROFILES[name], y) + 1)) v -= .28;
	if (name === 'bishop' && y >= 36 && y < 46 && Math.abs((x - CX) - (y - 36) * .5 + 1) < 1) v = .15;
	// El caballo: ojo, ollar y las mechas de la crin.
	if (name === 'knight' && Math.hypot(x - 35.5, y - 44.5) < 1.6) v = 0.02;
	if (name === 'knight' && x === 24 && y === 55) v = .1;
	if (name === 'knight' && x >= 50 && insidePolygon(KNIGHT, x + 2.5, y + .5) === false && y > 38 && y < 80) v -= .18;
	if (name === 'knight' && x >= 47 && x <= 56 && (x - y) % 5 === 0 && y > 38 && y < 76) v -= .22;
	return clamp(v, .02, 1);
}

const CHESS = {
	frames: ORDER.length * PER,
	// Cada pieza se queda 1,2 s (tres fotogramas con el brillo moviéndose) y se convierte en la siguiente en 0,36 s.
	durations: ORDER.flatMap(() => [400, 400, 400, 90, 90, 90, 90]),
	ms: 100,
	prep() {
		const r = rng(77), sparks = [];
		for (let i = 0; i < 60; i++) sparks.push([r(), r(), r()]);
		return { sparks };
	},
	draw(p, k, N, d) {
		const index = Math.floor(k / PER), step = k % PER;
		const piece = ORDER[index], next = ORDER[(index + 1) % ORDER.length];
		// Fondo: tablero oscuro con un foco detrás de la pieza y las esquinas apagadas.
		const tiles = [[[30, 28, 40], [36, 34, 48], [44, 42, 58]], [[44, 42, 58], [54, 52, 70], [64, 62, 82]]];
		p.fill((x, y) => {
			const dark = (Math.floor(x / 10) + Math.floor((y + 4) / 10)) % 2;
			const spot = clamp(1 - Math.hypot((x - CX) / 46, (y - 64) / 62));
			return tone(tiles[dark ? 0 : 1], spot * .95 + .05, x, y);
		});
		// Sombra en el suelo.
		for (let y = BASE - 2; y <= BASE + 4; y++) for (let x = CX - 28; x <= CX + 28; x++) {
			const e = Math.hypot((x - CX) / 28, (y - BASE - 1) / 4);
			if (e < 1) p.mix(x, y, [12, 10, 18], .55 * (1 - e));
		}
		const morph = step >= HOLD ? (step - HOLD + 1) / (MORPH + 1) : 0;
		const lineY = Math.round(lerp(BASE + 1, 20, morph));
		const shine = step < HOLD ? lerp(-30, 130, (step + .5) / HOLD) : -999;
		for (let y = 18; y <= BASE; y++) for (let x = 6; x < W - 6; x++) {
			const name = morph > 0 && y >= lineY ? next : piece;
			const v = pieceShade(name, x, y);
			if (v === 0) continue;
			if (v < 0) { p.set(x, y, WHITE[0]); continue; }
			let lit = v;
			// Brillo diagonal que recorre la pieza mientras está quieta.
			if (Math.abs(x + y * .6 - shine) < 4) lit = Math.min(1, lit + .28);
			p.set(x, y, tone(WHITE.slice(1), lit, x, y));
		}
		if (morph > 0) {
			// La línea dorada que la va convirtiendo, con su resplandor y chispas.
			for (let x = 4; x < W - 4; x++) {
				const onPiece = pieceShade(next, x, lineY) !== 0 || pieceShade(piece, x, lineY) !== 0;
				p.mix(x, lineY, [255, 214, 92], onPiece ? 1 : .35);
				p.mix(x, lineY - 1, [255, 236, 170], onPiece ? .6 : .15);
				p.mix(x, lineY + 1, [255, 190, 70], onPiece ? .45 : .1);
			}
			for (const [a, b, c] of d.sparks) {
				const sx = 8 + a * (W - 16), sy = lineY - 2 - b * 14 * morph - c * 4;
				if (c < .5 && pieceShade(piece, Math.round(sx), Math.round(lineY - 1)) === 0 && pieceShade(next, Math.round(sx), Math.round(lineY)) === 0) continue;
				p.mix(sx, sy, b > .6 ? [255, 255, 255] : [255, 214, 92], .9 - b * .5);
			}
		}
		// Marco dorado fino.
		const gold = [[132, 96, 34], [184, 140, 58], [226, 186, 92]];
		for (let x = 0; x < W; x++) for (const y of [0, 1, H - 2, H - 1]) p.set(x, y, tone(gold, y === 0 || y === H - 1 ? .2 : .8, x, y));
		for (let y = 0; y < H; y++) for (const x of [0, 1, W - 2, W - 1]) p.set(x, y, tone(gold, x === 0 || x === W - 1 ? .2 : .8, x, y));
	},
};

// ---------------------------------------------------------------- Tokyo: noche de luna rosa sobre la ciudad
// Cielo de noche que pasa de morado a rosa, una luna rosa enorme con cráteres y su halo, nubes finas que la cruzan,
// la torre roja y blanca con su luz parpadeando, rascacielos con ventanas que se encienden y apagan, letreros de neón
// que tiemblan, el tren que cruza por el puente elevado y pétalos que caen.
const TOKYO = {
	frames: 32,
	ms: 100,
	prep() {
		const r = rng(2024);
		const back = [], front = [];
		for (let x = -2; x < W;) { const w = 6 + Math.floor(r() * 8); back.push({ x, w, h: 34 + Math.floor(r() * 26) }); x += w + 1; }
		for (let x = -3; x < W;) { const w = 8 + Math.floor(r() * 9); front.push({ x, w, h: 18 + Math.floor(r() * 22), sign: r() < .45, hue: r() < .5 ? 0 : 1, seed: r() }); x += w + Math.floor(r() * 3); }
		const windows = [];
		for (const b of front) for (let y = H - 20 - b.h + 3; y < H - 22; y += 3) for (let x = b.x + 2; x < b.x + b.w - 1; x += 2) {
			if (r() < .45) windows.push({ x, y, on: r(), freq: 1 + Math.floor(r() * 2), phase: r(), warm: r() < .7 });
		}
		const stars = [];
		for (let i = 0; i < 26; i++) stars.push({ x: Math.floor(r() * W), y: Math.floor(r() * 40) + 4, phase: r(), freq: 1 + Math.floor(r() * 3) });
		const petals = [];
		for (let i = 0; i < 9; i++) petals.push({ x: r() * W, y: r() * H, speed: 1 + Math.floor(r() * 2), drift: r() });
		return { back, front, windows, stars, petals };
	},
	draw(p, k, N, d) {
		const t = k / N;
		// Cielo con franjas tramadas.
		const sky = [[16, 6, 34], [34, 10, 58], [64, 18, 84], [104, 28, 104], [156, 44, 120], [214, 84, 140], [246, 140, 168]];
		p.fill((x, y) => tone(sky, Math.pow(y / (H - 26), 1.6), x, y));
		for (const s of d.stars) {
			const v = .5 + .5 * Math.sin(TAU * (t * s.freq + s.phase));
			if (v > .25) p.set(s.x, s.y, v > .75 ? [255, 236, 250] : [200, 150, 210]);
		}
		// La luna rosa: halo tramado, disco con luz de un lado y cráteres.
		const mx = 52, my = 30, mr = 15;
		for (let y = my - mr - 10; y <= my + mr + 10; y++) for (let x = mx - mr - 10; x <= mx + mr + 10; x++) {
			const dist = Math.hypot(x - mx, y - my);
			if (dist > mr && dist < mr + 10) {
				const a = (1 - (dist - mr) / 10) * (.55 + .08 * Math.sin(TAU * t));
				if (a > dither(x, y) * .9) p.mix(x, y, [255, 150, 196], .35);
			}
		}
		const moon = [[214, 96, 150], [236, 130, 176], [250, 176, 208], [255, 214, 232]];
		for (let y = my - mr; y <= my + mr; y++) for (let x = mx - mr; x <= mx + mr; x++) {
			const dx = x - mx, dy = y - my;
			if (dx * dx + dy * dy > mr * mr) continue;
			let v = .78 - (dx + dy) / (mr * 3.2);
			for (const [cx, cy, cr] of [[-5, -4, 3], [4, 3, 4], [-2, 7, 2], [7, -6, 2]]) {
				if (Math.hypot(dx - cx, dy - cy) < cr) v -= .32;
			}
			p.set(x, y, tone(moon, v, x, y));
		}
		// Nubes finas que cruzan la luna (dan la vuelta entera en un ciclo).
		for (const [cy, len, speed, off] of [[24, 30, 1, 0], [36, 22, -1, .5], [44, 36, 1, .25]]) {
			const cx = fract(off + speed * t) * (W + len) - len;
			for (let i = 0; i < len; i++) {
				const thick = Math.round(1 + Math.sin(Math.PI * i / len) * 1.6);
				for (let j = 0; j < thick; j++) p.mix(cx + i, cy + j, [60, 22, 74], .78);
				p.mix(cx + i, cy - 1, [140, 70, 140], .4);
			}
		}
		const ground = H - 20;
		// Edificios del fondo (morado oscuro) con alguna luz quieta.
		for (const b of d.back) for (let y = ground - b.h; y < ground; y++) for (let x = b.x; x < b.x + b.w; x++) {
			p.set(x, y, x === b.x ? [52, 18, 70] : [40, 14, 58]);
		}
		// La torre: celosía roja con franjas blancas, más ancha abajo, y su luz de arriba parpadeando.
		const tx = 14, top = 34;
		for (let y = top; y < ground; y++) {
			const half = Math.round(1 + (y - top) / (ground - top) * 7);
			for (let x = tx - half; x <= tx + half; x++) {
				const edge = x === tx - half || x === tx + half;
				const lattice = (x + y) % 3 === 0;
				const band = (y - top) % 22 < 3;
				if (edge || lattice || band) p.set(x, y, band ? [244, 236, 236] : edge ? [236, 72, 52] : [196, 48, 44]);
			}
		}
		for (const y of [top + 18, top + 34]) for (let x = tx - 5; x <= tx + 5; x++) p.set(x, y, [255, 226, 160]);
		for (let y = top - 8; y < top; y++) p.set(tx, y, [236, 72, 52]);
		if (fract(t * 4) < .5) { p.set(tx, top - 9, [255, 90, 90]); p.mix(tx - 1, top - 9, [255, 90, 90], .5); p.mix(tx + 1, top - 9, [255, 90, 90], .5); }
		// Edificios de delante, negros, con ventanas que cambian y letreros de neón.
		for (const b of d.front) for (let y = ground - b.h; y < ground; y++) for (let x = b.x; x < b.x + b.w; x++) {
			p.set(x, y, y === ground - b.h ? [44, 20, 52] : [14, 8, 22]);
		}
		for (const w of d.windows) {
			const lit = fract(w.on + t * w.freq) < .78;
			if (!lit) continue;
			p.set(w.x, w.y, w.warm ? [255, 206, 120] : [140, 230, 255]);
		}
		for (const b of d.front) {
			if (!b.sign || b.w < 9) continue;
			const sx = b.x + Math.floor(b.w / 2) - 2, sy = ground - b.h + 4, sh = Math.min(16, b.h - 7);
			const neon = b.hue ? [90, 236, 255] : [255, 90, 196];
			// Tiembla: se apaga un instante en su fotograma.
			const flick = fract(t * 2 + b.seed) > .08;
			for (let y = sy; y < sy + sh; y++) {
				for (let x = sx; x < sx + 5; x++) {
					const edge = x === sx || x === sx + 4 || y === sy || y === sy + sh - 1;
					const glyph = !edge && ((y - sy) % 4 === 1 || (x === sx + 2 && (y - sy) % 4 !== 3));
					if (edge) p.set(x, y, flick ? mixc(neon, [255, 255, 255], .1) : [60, 30, 60]);
					else p.set(x, y, glyph && flick ? [255, 255, 255] : [20, 10, 28]);
				}
				if (flick) { p.mix(sx - 1, y, neon, .45); p.mix(sx + 5, y, neon, .45); }
			}
		}
		// Puente elevado y el tren que lo cruza una vez por ciclo.
		const rail = ground + 2;
		for (let x = 0; x < W; x++) {
			p.set(x, rail, [70, 40, 80]); p.set(x, rail + 1, [30, 16, 40]);
			if (x % 12 === 3) for (let y = rail + 2; y < H - 4; y++) p.set(x, y, [36, 18, 46]);
		}
		const len = 44, trainX = Math.round(fract(t) * (W + len + 8)) - len - 4;
		for (let x = trainX; x < trainX + len; x++) {
			for (let y = rail - 6; y < rail; y++) {
				const nose = x === trainX + len - 1 || x === trainX;
				const stripe = y === rail - 2;
				const win = y === rail - 4 && (x - trainX) % 4 !== 0 && !nose;
				p.set(x, y, win ? [255, 236, 170] : stripe ? [70, 200, 120] : nose && y < rail - 4 ? [180, 176, 190] : [228, 224, 236]);
			}
			p.mix(x, rail - 7, [255, 236, 170], .12);
		}
		// Suelo: el resplandor de la calle.
		for (let y = rail + 2; y < H; y++) for (let x = 0; x < W; x++) {
			if (x % 12 === 3 && y < H - 4) continue;
			p.set(x, y, tone([[14, 8, 22], [40, 14, 46], [96, 30, 82]], (y - rail) / (H - rail) * .9, x, y));
		}
		// Pétalos que caen en diagonal (cada uno da vueltas enteras en un ciclo).
		for (const pt of d.petals) {
			const y = fract(pt.y / H + t * pt.speed) * H;
			const x = ((pt.x + t * pt.speed * 24 + Math.sin(TAU * (t * pt.speed + pt.drift)) * 2) % W + W) % W;
			p.set(x, y, [255, 196, 222]); p.mix(x + 1, y, [255, 150, 196], .7);
		}
	},
};

// Stars no se dibuja aquí: sale de una imagen (stars_from_image.py).
const CAPES = { chess: CHESS, tokyo: TOKYO };

/**
 * La textura entera de la capa (64 × 32 por S): la cara por fuera y por dentro, los cantos del color del borde y los
 * élitros con la misma cara estirada, como las otras capas animadas del cliente.
 */
function capeTexture(face, edge) {
	const out = new Face(64 * S, 32 * S);
	for (let y = 0; y < 22 * S; y++) for (let x = 0; x < 46 * S; x++) {
		if (x < 22 * S && y >= 17 * S) continue;
		out.set(x, y, edge);
	}
	for (const fx of [1, 12]) for (let y = 0; y < H; y++) for (let x = 0; x < W; x++) out.set(fx * S + x, S + y, face.get(x, y));
	for (const fx of [24, 36]) for (let y = 0; y < 20 * S; y++) for (let x = 0; x < 10 * S; x++) {
		out.set(fx * S + x, 2 * S + y, face.get(x, Math.min(H - 1, Math.floor(y * H / (20 * S)))));
	}
	return out;
}
const EDGES = { chess: [184, 140, 58], tokyo: [40, 14, 58], stars: [22, 10, 38] };

if (typeof module !== 'undefined') module.exports = { CAPES, EDGES, Face, capeTexture, W, H, S };
