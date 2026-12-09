// Capas animadas de FreedomClient (Cosmetics → Capes): Chess, Tokyo y Stars. Diseños propios en píxeles: cada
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

// ---------------------------------------------------------------- Chess: el tablero blanco en plena partida
// Tablero de marfil y piedra gris con su veta, piezas de píxeles con luz de arriba, y una partida en bucle: el
// caballo blanco salta en L por cuatro casillas (en el aire, con su sombra), la torre negra barre su fila de ida y
// vuelta, la casilla donde cae cada pieza se ilumina en dorado y un brillo recorre la franja dorada de los bordes.
const PIECES = {
	pawn: [
		'...aa...',
		'..abba..',
		'..abba..',
		'...ab...',
		'..abbb..',
		'..abbb..',
		'.abbbbc.',
		'acccccc.',
	],
	rook: [
		'.a.aa.a.',
		'.abbbbc.',
		'..abbc..',
		'..abbc..',
		'..abbc..',
		'..abbc..',
		'.abbbbc.',
		'acccccc.',
	],
	knight: [
		'...aa...',
		'..abba..',
		'.abbbba.',
		'abbcabb.',
		'....abc.',
		'...abbc.',
		'.abbbbc.',
		'acccccc.',
	],
	bishop: [
		'...a....',
		'..aba...',
		'..abba..',
		'..abca..',
		'...ab...',
		'..abbc..',
		'.abbbbc.',
		'acccccc.',
	],
	queen: [
		'a..a..a.',
		'ab.ab.b.',
		'abbbbbc.',
		'.abbbc..',
		'..abc...',
		'..abbc..',
		'.abbbbc.',
		'acccccc.',
	],
	king: [
		'...ab...',
		'.aabbcc.',
		'...ab...',
		'..abbc..',
		'..abbc..',
		'...bc...',
		'.abbbbc.',
		'acccccc.',
	],
};
const WHITE_PIECE = { a: [255, 252, 244], b: [232, 226, 212], c: [176, 166, 150] };
const BLACK_PIECE = { a: [96, 92, 104], b: [52, 48, 60], c: [26, 24, 32] };
const TILE = 10, BOARD_Y = 4;

const CHESS = {
	frames: 32,
	ms: 100,
	prep() {
		const r = rng(77), grain = new Float32Array(W * H);
		for (let i = 0; i < grain.length; i++) grain[i] = r();
		return { grain };
	},
	draw(p, k, N, d) {
		const t = k / N;
		const light = [[226, 220, 206], [236, 231, 219], [244, 240, 231]];
		const dark = [[150, 141, 130], [164, 155, 144], [178, 170, 159]];
		// Tablero de 8 × 12 con veta de mármol.
		p.fill((x, y) => {
			if (y < BOARD_Y || y >= BOARD_Y + 12 * TILE) return [0, 0, 0];
			const cx = Math.floor(x / TILE), cy = Math.floor((y - BOARD_Y) / TILE);
			const vein = .5 + .35 * Math.sin((x * .7 + y * .35) * .55 + cx * 2.1 + cy * 1.3) + (d.grain[y * W + x] - .5) * .5;
			return tone((cx + cy) % 2 ? dark : light, vein, x, y);
		});
		// Franjas doradas arriba y abajo, con un brillo que las recorre.
		const gold = [[132, 96, 34], [184, 140, 58], [226, 186, 92], [252, 226, 150]];
		for (const y0 of [0, H - 4]) {
			for (let y = y0; y < y0 + 4; y++) for (let x = 0; x < W; x++) {
				const edge = y === y0 || y === y0 + 3 ? .15 : .55;
				const shine = Math.exp(-Math.pow((x - fract(t) * (W + 40) + 20) / 8, 2));
				p.set(x, y, tone(gold, edge + shine * .5, x, y));
			}
			for (let x = 2; x < W; x += 6) p.set(x, y0 + (y0 ? 1 : 2), [110, 78, 26]);
		}
		const tileAt = (cx, cy) => [cx * TILE, BOARD_Y + cy * TILE];
		const glow = (cx, cy, a) => {
			const [x0, y0] = tileAt(cx, cy);
			for (let y = 0; y < TILE; y++) for (let x = 0; x < TILE; x++) {
				const rim = x === 0 || y === 0 || x === TILE - 1 || y === TILE - 1;
				p.mix(x0 + x, y0 + y, [255, 214, 92], a * (rim ? .85 : .32));
			}
		};
		const piece = (name, colors, x, y, shadow = 0) => {
			const rows = PIECES[name];
			if (shadow > 0) for (let i = 1; i < 8; i++) p.mix(x + i, y + 9, [40, 34, 30], .25 * shadow);
			p.outline(rows, x, y, colors === WHITE_PIECE ? [84, 76, 70] : [236, 232, 222]);
			p.sprite(rows, x, y, colors);
		};
		const at = (name, colors, cx, cy) => { const [x, y] = tileAt(cx, cy); piece(name, colors, x + 1, y + 1, 1); };

		// Piezas quietas (las de fondo de la partida).
		at('king', BLACK_PIECE, 4, 0); at('queen', BLACK_PIECE, 3, 0); at('bishop', BLACK_PIECE, 2, 1);
		at('pawn', BLACK_PIECE, 1, 2); at('pawn', BLACK_PIECE, 5, 2); at('pawn', BLACK_PIECE, 6, 3);
		at('pawn', WHITE_PIECE, 1, 9); at('pawn', WHITE_PIECE, 6, 9); at('bishop', WHITE_PIECE, 5, 10);
		at('queen', WHITE_PIECE, 3, 11); at('king', WHITE_PIECE, 4, 11);

		// El caballo blanco: cuatro saltos en L que vuelven al principio (8 fotogramas cada uno: 5 en el aire y 3 quieto).
		const tour = [[2, 5], [3, 7], [5, 6], [4, 4]];
		const per = N / tour.length, step = Math.floor(k / per), f = (k % per) / per;
		const from = tour[step], to = tour[(step + 1) % tour.length];
		const air = clamp(f / .62), ease = air * air * (3 - 2 * air);
		// La casilla de la que sale y la de destino, en dorado (la de destino se enciende al caer).
		glow(from[0], from[1], .35 * (1 - air));
		glow(to[0], to[1], air >= 1 ? .9 - (f - .62) * 1.4 : .18 * air);
		const [fx, fy] = tileAt(from[0], from[1]), [tx, ty] = tileAt(to[0], to[1]);
		const x = lerp(fx, tx, ease) + 1, y = lerp(fy, ty, ease) + 1, lift = Math.sin(Math.PI * ease) * 7;
		if (lift > .5) for (let i = 1; i < 8; i++) p.mix(x + i, y + 9, [40, 34, 30], .32);
		piece('knight', WHITE_PIECE, x, y - lift, lift > .5 ? 0 : 1);

		// La torre negra barre la fila 8 de ida y vuelta en una vuelta entera.
		const rookT = .5 - .5 * Math.cos(TAU * t);
		const rx = lerp(0, 7, rookT) * TILE + 1, [, ry] = tileAt(0, 8);
		piece('rook', BLACK_PIECE, rx, ry + 1, 1);
		// Una estela suave por donde pasa.
		for (let i = 1; i <= 3; i++) {
			const back = rx - Math.sign(Math.sin(TAU * t)) * i * 3;
			for (let j = 2; j < 8; j++) p.mix(back, ry + 1 + j, [60, 56, 70], .12 / i);
		}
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

// ---------------------------------------------------------------- Stars: el cielo profundo
// Azul de noche que se oscurece hacia arriba, una nebulosa morada y azul que respira, cientos de estrellas que titilan
// a su ritmo, algunas grandes en cruz con sus rayos, una constelación que se enciende estrella a estrella y una
// estrella fugaz con su estela.
const STARS = {
	frames: 40,
	ms: 90,
	prep() {
		const r = rng(31415);
		const small = [], big = [];
		for (let i = 0; i < 150; i++) small.push({ x: Math.floor(r() * W), y: Math.floor(r() * H), phase: r(), freq: 1 + Math.floor(r() * 3), base: r() });
		for (const [x, y] of [[18, 22], [60, 14], [44, 58], [14, 92], [66, 104], [36, 116]]) big.push({ x, y, phase: r() });
		const lattice = new Float32Array(32 * 32);
		for (let i = 0; i < lattice.length; i++) lattice[i] = r();
		return { small, big, lattice, constellation: [[24, 40], [32, 34], [42, 38], [50, 30], [56, 42], [48, 50]] };
	},
	draw(p, k, N, d) {
		const t = k / N;
		const noise = (x, y) => {
			const xi = Math.floor(x), yi = Math.floor(y), fx = x - xi, fy = y - yi;
			const g = (i, j) => d.lattice[(((j % 32) + 32) % 32) * 32 + (((i % 32) + 32) % 32)];
			const u = fx * fx * (3 - 2 * fx), v = fy * fy * (3 - 2 * fy);
			return lerp(lerp(g(xi, yi), g(xi + 1, yi), u), lerp(g(xi, yi + 1), g(xi + 1, yi + 1), u), v);
		};
		const deep = [[4, 4, 16], [8, 8, 28], [14, 12, 44], [22, 18, 62]];
		const nebula = [[26, 16, 64], [44, 24, 96], [58, 46, 132], [86, 92, 184]];
		const breathe = .5 + .5 * Math.sin(TAU * t);
		p.fill((x, y) => {
			const base = tone(deep, .2 + y / H * .6, x, y);
			const n = noise(x / 14 + 3, y / 14) * .65 + noise(x / 6, y / 6 + 9) * .35;
			const band = Math.exp(-Math.pow((x - 40 - (y - 64) * .45) / 13, 2));
			const v = (n - .45) * 1.7 * band * (.8 + .3 * breathe);
			return v > .16 ? tone(nebula, v, x, y) : base;
		});
		for (const s of d.small) {
			const tw = .5 + .5 * Math.sin(TAU * (t * s.freq + s.phase));
			const v = s.base * .6 + tw * .4;
			if (v < .3) continue;
			p.set(s.x, s.y, v > .8 ? [255, 255, 255] : v > .55 ? [196, 206, 255] : [120, 126, 190]);
		}
		// Constelación: sus estrellas y las líneas que las unen se encienden una a una y luego se apagan juntas.
		const lines = d.constellation;
		const lit = clamp(t * 1.6) * lines.length;
		for (let i = 0; i < lines.length - 1; i++) {
			const a = clamp(lit - i - 1) * (1 - clamp((t - .78) / .2));
			if (a <= 0) continue;
			const [x0, y0] = lines[i], [x1, y1] = lines[i + 1], steps = Math.ceil(Math.hypot(x1 - x0, y1 - y0));
			for (let sIdx = 1; sIdx < steps; sIdx += 2) p.mix(lerp(x0, x1, sIdx / steps), lerp(y0, y1, sIdx / steps), [150, 170, 255], a * .7);
		}
		lines.forEach(([x, y], i) => {
			const on = clamp(lit - i) * (1 - clamp((t - .78) / .2));
			p.set(x, y, on > .5 ? [255, 255, 255] : [150, 160, 220]);
			if (on > .5) { p.mix(x - 1, y, [190, 200, 255], .6); p.mix(x + 1, y, [190, 200, 255], .6); p.mix(x, y - 1, [190, 200, 255], .6); p.mix(x, y + 1, [190, 200, 255], .6); }
		});
		// Estrellas grandes en cruz: los rayos crecen y menguan.
		for (const b of d.big) {
			const v = .5 + .5 * Math.sin(TAU * (t * 2 + b.phase));
			const ray = 1 + Math.round(v * 4);
			p.set(b.x, b.y, [255, 255, 255]);
			for (let i = 1; i <= ray; i++) {
				const a = 1 - i / (ray + 1);
				for (const [dx, dy] of [[1, 0], [-1, 0], [0, 1], [0, -1]]) p.mix(b.x + dx * i, b.y + dy * i, i === 1 ? [255, 255, 255] : [170, 190, 255], a);
			}
			if (v > .6) for (const [dx, dy] of [[1, 1], [-1, 1], [1, -1], [-1, -1]]) p.mix(b.x + dx, b.y + dy, [170, 190, 255], .5);
		}
		// Estrella fugaz: baja en diagonal durante la primera mitad del ciclo con una estela de 14 píxeles.
		const st = t / .45;
		if (st < 1) {
			const hx = lerp(84, 6, st), hy = lerp(8, 70, st);
			for (let i = 0; i < 16; i++) {
				const a = (1 - i / 16) * (st < .85 ? 1 : (1 - st) / .15);
				p.mix(hx + i * 1.25, hy - i, i < 2 ? [255, 255, 255] : [180, 200, 255], a);
			}
		}
		// Borde fino plateado.
		for (let x = 0; x < W; x++) { p.set(x, 0, [120, 130, 190]); p.set(x, H - 1, [120, 130, 190]); }
		for (let y = 0; y < H; y++) { p.set(0, y, [120, 130, 190]); p.set(W - 1, y, [120, 130, 190]); }
	},
};

const CAPES = { chess: CHESS, tokyo: TOKYO, stars: STARS };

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
const EDGES = { chess: [184, 140, 58], tokyo: [40, 14, 58], stars: [14, 12, 44] };

if (typeof module !== 'undefined') module.exports = { CAPES, EDGES, Face, capeTexture, W, H, S };
