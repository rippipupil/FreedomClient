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
// Una pieza blanca enorme, de marfil con detalles de oro, sobre un tablero oscuro con un foco detrás: peón, caballo,
// alfil, torre, reina y rey. Cada una se queda un momento (con un destello que salta por su brillo) y luego una línea
// dorada sube desde la base convirtiéndola en la siguiente, soltando chispas. Alrededor, un marco real: terciopelo
// morado entre filetes de oro, piececitas de oro con joyas entre ellas, medallones en las esquinas y una corona arriba.
// Las piezas son de revolución (se sombrean como un cilindro con la luz arriba a la izquierda, con sombra bajo cada
// anillo y luz reflejada en el borde) menos el caballo, una silueta de perfil sombreada fila a fila.
const ORDER = ['pawn', 'knight', 'bishop', 'rook', 'queen', 'king'];
const HOLD = 3, MORPH = 4, PER = HOLD + MORPH;
const CX = 40, BASE = 110, FRAME = 9;
/** Perfil de cada pieza: [y, medio ancho] de arriba abajo (se une en línea recta); la base es la misma en todas. */
const FOOT = [[92, 13], [95, 14], [96, 17], [100, 17], [101, 19], [104, 19], [105, 21], [109, 21]];
const PROFILES = {
	pawn: [[42, 0], [43, 5], [45, 8], [49, 10], [54, 10], [58, 8], [60, 6], [61, 10], [64, 10], [65, 6], [70, 6], [78, 8], [86, 11], [91, 13], ...FOOT],
	bishop: [[27, 0], [28, 2], [30, 3], [32, 2], [33, 4], [37, 8], [42, 10], [48, 10], [53, 8], [57, 5], [58, 10], [61, 10], [62, 5], [74, 6], [84, 9], [91, 13], ...FOOT],
	rook: [[38, 15], [45, 15], [46, 12], [49, 11], [51, 9], [72, 9], [80, 11], [87, 13], [91, 14], ...FOOT],
	queen: [[39, 14], [41, 14], [45, 13], [49, 10], [51, 8], [53, 11], [56, 11], [57, 6], [74, 7], [84, 10], [91, 13], ...FOOT],
	king: [[36, 3], [38, 9], [42, 12], [47, 11], [50, 8], [52, 11], [55, 11], [56, 6], [74, 7], [84, 10], [91, 13], ...FOOT],
};
/** Filas de oro de cada pieza: la franja de la base y lo suyo (anillo del cuello, corona, cruz...). */
const GOLD_ROWS = {
	pawn: [[61, 64]], bishop: [[58, 61], [27, 29]], rook: [[46, 47]], queen: [[41, 44], [53, 56]], king: [[52, 55], [20, 35]], knight: [[86, 91]],
};
/** El caballo: silueta de perfil (mirando a la izquierda) por puntos, de la oreja a la base y vuelta por el hocico. */
const KNIGHT = [[47, 25], [50, 31], [54, 36], [58, 46], [59, 58], [57, 72], [56, 82], [55, 91], [25, 91], [26, 84], [29, 76], [35, 67], [39, 61],
	[31, 61], [25, 59], [21, 55], [21, 51], [24, 48], [31, 40], [37, 33], [42, 30]];
const IVORY = [[118, 108, 128], [158, 150, 170], [192, 186, 202], [220, 215, 228], [238, 235, 244], [250, 249, 253], [255, 255, 255]];
const GOLD = [[92, 60, 18], [146, 102, 34], [196, 150, 56], [232, 192, 92], [252, 228, 150]];
const OUTLINE = [44, 38, 56];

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
/** Dentro de la pieza (sin contorno). */
function inPiece(name, px, py) {
	const dx = px + .5 - CX;
	if (name === 'knight') return (py >= 91 && halfWidth(FOOT, py) >= Math.abs(dx)) || insidePolygon(KNIGHT, px + .5, py + .5);
	if (name === 'king' && py >= 20 && py < 36) return Math.abs(dx) <= 1.6 || (py >= 24 && py < 28 && Math.abs(dx) <= 5.6);
	if (name === 'queen') {
		// Corona: cinco puntas que se ensanchan hacia abajo hasta la banda, cada una con su bola.
		if ([-12, -6, 0, 6, 12].some(c => Math.hypot(dx - c, py + .5 - (c === 0 ? 30 : 32)) < (c === 0 ? 2.3 : 1.9))) return true;
		if (py >= 32 && py < 39) return Math.abs(dx) <= 14 && [-12, -6, 0, 6, 12].some(c => Math.abs(dx - c) <= (py - 32) * .55 + .6);
	}
	const hw = halfWidth(PROFILES[name], py);
	if (hw < 0) return false;
	if (name === 'rook' && py >= 38 && py < 42 && Math.abs(dx) > 3 && Math.abs(dx) < 8.5) return false;
	return Math.abs(dx) <= hw;
}
/** Dónde acaba el caballo por la izquierda y por la derecha en esa fila (para sombrearlo como algo redondo). */
const KNIGHT_ROWS = [];
for (let y = 0; y < H; y++) {
	let lo = -1, hi = -1;
	for (let x = 0; x < W; x++) if (inPiece('knight', x, y)) { if (lo < 0) lo = x; hi = x; }
	KNIGHT_ROWS.push([lo, hi]);
}
/**
 * Color del píxel de la pieza, o null si no hay pieza. Marfil de 7 tonos con tramado; oro en sus filas; el contorno
 * oscuro alrededor.
 */
function pieceColor(name, x, y) {
	const on = inPiece(name, x, y);
	if (!on) return inPiece(name, x - 1, y) || inPiece(name, x + 1, y) || inPiece(name, x, y - 1) || inPiece(name, x, y + 1) ? OUTLINE : null;
	let n;
	if (name === 'knight') {
		const [lo, hi] = KNIGHT_ROWS[y];
		n = hi > lo ? (x - lo) / (hi - lo) * 2 - 1 : 0;
	} else {
		const hw = halfWidth(PROFILES[name], y);
		// Lo que va por encima del perfil (puntas y bolas de la corona, la cruz) se sombrea como la parte de arriba.
		n = hw > 0 ? clamp((x + .5 - CX) / (hw + .5), -1, 1) : clamp((x + .5 - CX) / 14, -1, 1);
	}
	// Luz arriba a la izquierda: difusa, un brillo, luz reflejada en el borde de la sombra.
	let v = .6 - .45 * n + .3 * Math.exp(-Math.pow((n + .42) / .16, 2)) + (n > .8 ? .1 : 0);
	v += (60 - y) * .002;
	if (name !== 'knight') {
		const here = halfWidth(PROFILES[name], y);
		// Debajo de un anillo más ancho queda en sombra; la cara de arriba de un anillo, a la luz.
		if (halfWidth(PROFILES[name], y - 1) > here + 1 || halfWidth(PROFILES[name], y - 2) > here + 1) v -= .3;
		if (halfWidth(PROFILES[name], y - 1) >= 0 && halfWidth(PROFILES[name], y - 1) + 1 < here) v += .22;
	}
	if (!inPiece(name, x, y + 1)) v -= .2;
	// Detalles: la raja de la mitra del alfil; el ojo, el ollar, la boca, la oreja y la crin del caballo.
	if (name === 'bishop' && y >= 36 && y < 47 && Math.abs((x - CX) - (y - 36) * .5 + 1) < .8) return IVORY[0];
	if (name === 'knight') {
		if (Math.hypot(x - 34.5, y - 42.5) < 1.6) return x === 34 && y === 42 ? [255, 255, 255] : [30, 26, 40];
		if ((x === 23 && y === 53) || (x === 24 && y === 53)) return IVORY[1];
		if (y === 58 && x >= 23 && x <= 29) v -= .25;
		if (x >= 44 && x <= 47 && y >= 28 && y <= 33 && x - 44 < (y - 28)) v -= .25;
		const back = KNIGHT_ROWS[y][1];
		if (y > 34 && y < 84 && back - x <= 6) v = (x + Math.floor(y / 2)) % 3 === 0 ? v - .32 : v - .1 + ((x + y) % 3 === 1 ? .12 : 0);
	}
	for (const [a, b] of GOLD_ROWS[name]) if (y >= a && y <= b) return tone(GOLD, v * .9, x, y);
	if (y >= 101 && y <= 103) return tone(GOLD, v * .9, x, y);
	// Joyas en la corona de la reina y en la base de la cruz del rey.
	if (name === 'queen' && y === 42 && (x - CX) % 6 === 0) return [196, 40, 92];
	if (name === 'king' && y === 53 && x === CX) return [196, 40, 92];
	return tone(IVORY, v, x, y);
}

// ---------------------------------------------------------------- el marco real
const MINI = {
	king: ['..#..', '.###.', '..#..', '.###.', '#####'],
	queen: ['#.#.#', '#####', '.###.', '.###.', '#####'],
	rook: ['#.#.#', '#####', '.###.', '.###.', '#####'],
	bishop: ['..#..', '.##..', '.###.', '..#..', '#####'],
	knight: ['.##..', '####.', '..##.', '.###.', '#####'],
	pawn: ['.....', '..#..', '.###.', '..#..', '.###.'],
};
const CROWN = [
	'#.....#.....#',
	'##...###...##',
	'###.#####.###',
	'#############',
	'#*##*###*##*#',
	'#############',
];
const VELVET = [[34, 12, 46], [46, 16, 60], [58, 22, 74]];
function royalFrame(p, k, sparkle) {
	// Terciopelo entre filetes de oro: borde de fuera de 2 (con luz arriba a la izquierda), banda de 5 y filete de 1.
	for (let y = 0; y < H; y++) for (let x = 0; x < W; x++) {
		const d = Math.min(x, y, W - 1 - x, H - 1 - y);
		if (d >= FRAME) continue;
		const lit = x + y < W + H - x - y ? .25 : -.25;
		if (d < 2) p.set(x, y, tone(GOLD, (d === 0 ? .35 : .75) + lit * .5, x, y));
		else if (d < 7) p.set(x, y, tone(VELVET, .45 + .25 * Math.sin((x * .9 + y * 1.3) * .5) + (d === 2 ? -.3 : 0), x, y));
		else if (d === 7) p.set(x, y, tone(GOLD, .7 + lit * .4, x, y));
		else p.set(x, y, [16, 10, 22]);
	}
	// Piececitas de oro en la banda, con un rombo de joya entre una y otra.
	const names = ['king', 'queen', 'rook', 'bishop', 'knight', 'pawn'];
	const icon = (rows, x, y) => {
		for (let j = 0; j < 5; j++) for (let i = 0; i < 5; i++) {
			if (rows[j][i] !== '#') continue;
			p.set(x + i, y + j, tone(GOLD, .55 + (i + j < 4 ? .35 : -.15), x + i, y + j));
		}
	};
	const jewel = (x, y, on) => {
		p.set(x, y, on ? [255, 255, 255] : [150, 120, 230]);
		for (const [dx, dy] of [[1, 0], [-1, 0], [0, 1], [0, -1]]) p.set(x + dx, y + dy, on ? [214, 190, 255] : [92, 64, 170]);
	};
	let n = 0;
	// Lados: de arriba abajo, piezas cada 12 píxeles con una joya entre medias.
	for (let y = 14; y + 5 < H - 12; y += 12, n++) {
		icon(MINI[names[n % 6]], 2, y);
		icon(MINI[names[(n + 3) % 6]], W - 7, y);
		jewel(4, y + 8, sparkle(n * 2));
		jewel(W - 5, y + 8, sparkle(n * 2 + 1));
	}
	// Abajo: piezas en fila.
	for (let x = 14, i = 0; x + 5 < W - 12; x += 10, i++) icon(MINI[names[i % 6]], x, H - 7);
	// Esquinas: medallón de oro con un rubí.
	for (const [cx, cy] of [[4, 4], [W - 5, 4], [4, H - 5], [W - 5, H - 5]]) {
		for (let j = -4; j <= 4; j++) for (let i = -4; i <= 4; i++) {
			const r = Math.abs(i) + Math.abs(j);
			if (r > 5) continue;
			p.set(cx + i, cy + j, r >= 4 ? GOLD[1] : tone(GOLD, .9 - r * .12 - (i + j) * .04, cx + i, cy + j));
		}
		p.set(cx, cy, [214, 46, 96]); p.set(cx - 1, cy, [150, 24, 64]); p.set(cx + 1, cy, [150, 24, 64]); p.set(cx, cy - 1, [255, 140, 170]); p.set(cx, cy + 1, [150, 24, 64]);
	}
	// La corona de arriba, encima del borde, con sus joyas.
	const ox = CX - 6, oy = 1;
	p.outline(CROWN.map(r => r.replace(/\*/g, '#')), ox, oy, [30, 12, 36]);
	for (let j = 0; j < CROWN.length; j++) for (let i = 0; i < CROWN[j].length; i++) {
		const c = CROWN[j][i];
		if (c === '#') p.set(ox + i, oy + j, tone(GOLD, .55 + (j < 3 ? .3 : 0) - i * .015, ox + i, oy + j));
		else if (c === '*') p.set(ox + i, oy + j, i === 6 ? [214, 46, 96] : [150, 120, 230]);
	}
	if (sparkle(99)) { p.set(ox + 6, oy - 1, [255, 255, 255]); p.mix(ox + 5, oy - 1, [255, 240, 200], .6); p.mix(ox + 7, oy - 1, [255, 240, 200], .6); }
}

const CHESS = {
	frames: ORDER.length * PER,
	// Cada pieza se queda 1,2 s (tres fotogramas) y se convierte en la siguiente en 0,36 s (cuatro).
	durations: ORDER.flatMap(() => [400, 400, 400, 90, 90, 90, 90]),
	ms: 100,
	prep() {
		const r = rng(77), sparks = [], twinkle = [];
		for (let i = 0; i < 60; i++) sparks.push([r(), r(), r()]);
		for (let i = 0; i < 128; i++) twinkle.push(r());
		return { sparks, twinkle };
	},
	draw(p, k, N, d) {
		const index = Math.floor(k / PER), step = k % PER;
		const piece = ORDER[index], next = ORDER[(index + 1) % ORDER.length];
		// Fondo: tablero oscuro con un foco detrás de la pieza y las esquinas apagadas.
		const tiles = [[[26, 22, 38], [32, 28, 46], [40, 36, 56]], [[40, 36, 56], [50, 46, 68], [62, 58, 82]]];
		p.fill((x, y) => {
			const dark = (Math.floor((x - FRAME) / 10) + Math.floor((y - FRAME) / 10)) % 2;
			const spot = clamp(1 - Math.hypot((x - CX) / 40, (y - 62) / 58));
			return tone(tiles[dark ? 0 : 1], spot * .95 + .05, x, y);
		});
		// Sombra en el suelo.
		for (let y = BASE - 2; y <= BASE + 4; y++) for (let x = CX - 27; x <= CX + 27; x++) {
			const e = Math.hypot((x - CX) / 27, (y - BASE - 1) / 4);
			if (e < 1) p.mix(x, y, [10, 8, 16], .6 * (1 - e));
		}
		const morph = step >= HOLD ? (step - HOLD + 1) / (MORPH + 1) : 0;
		const lineY = Math.round(lerp(BASE + 1, 18, morph));
		for (let y = 16; y <= BASE; y++) for (let x = FRAME; x < W - FRAME; x++) {
			const c = pieceColor(morph > 0 && y >= lineY ? next : piece, x, y);
			if (c) p.set(x, y, c);
		}
		if (morph === 0) {
			// Destello en cruz que salta por el brillo de la pieza en cada fotograma quieto.
			const spots = [[0, 34], [-2, 70], [1, 52]];
			const [sx, sy] = spots[(step + index) % spots.length];
			let x = CX - 6 + sx, y = sy;
			if (pieceColor(piece, x, y) && pieceColor(piece, x, y) !== OUTLINE) {
				p.set(x, y, [255, 255, 255]);
				for (const [dx, dy] of [[1, 0], [-1, 0], [0, 1], [0, -1]]) p.mix(x + dx, y + dy, [255, 255, 255], .8);
				for (const [dx, dy] of [[2, 0], [-2, 0], [0, 2], [0, -2]]) p.mix(x + dx, y + dy, [255, 250, 230], .4);
			}
		} else {
			// La línea dorada que la va convirtiendo, con su resplandor y chispas.
			for (let x = FRAME; x < W - FRAME; x++) {
				const onPiece = !!(pieceColor(next, x, lineY) || pieceColor(piece, x, lineY));
				p.mix(x, lineY, [255, 214, 92], onPiece ? 1 : .3);
				p.mix(x, lineY - 1, [255, 236, 170], onPiece ? .6 : .12);
				p.mix(x, lineY + 1, [255, 190, 70], onPiece ? .45 : .08);
			}
			for (const [a, b, c] of d.sparks) {
				const sx = FRAME + a * (W - 2 * FRAME), sy = lineY - 2 - b * 14 * morph - c * 4;
				if (c < .5 && !pieceColor(piece, Math.round(sx), lineY - 1) && !pieceColor(next, Math.round(sx), lineY)) continue;
				p.mix(sx, sy, b > .6 ? [255, 255, 255] : [255, 214, 92], .9 - b * .5);
			}
		}
		royalFrame(p, k, i => d.twinkle[(i * 7 + k * 13) % d.twinkle.length] < .22);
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
