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
const HOLD = 2, FADE = 6, PER = HOLD + FADE;
const CX = 40, BASE = 110, FRAME = 9;

// Perfiles de revolución al estilo Staunton (el ajedrez de torneo de siempre): cada pieza es una lista de partes
// (esferas, discos, tramos rectos o curvos) y su medio ancho en una fila es el mayor de las partes que la cubren.
const sphere = (cy, r) => y => Math.abs(y + .5 - cy) <= r ? Math.sqrt(r * r - Math.pow(y + .5 - cy, 2)) : -1;
const disc = (y0, y1, w, round = 1) => y => {
	if (y < y0 || y > y1) return -1;
	const edge = Math.min(y - y0, y1 - y);
	return w - (edge < round ? (round - edge) * .9 : 0);
};
/** Tramo de y0 a y1 que pasa de w0 a w1 con una curva (k > 1 se abre al final, k < 1 al principio). */
const flare = (y0, y1, w0, w1, k = 1) => y => y < y0 || y > y1 ? -1 : w0 + (w1 - w0) * Math.pow((y - y0) / Math.max(1, y1 - y0), k);
const egg = (y0, y1, w) => y => {
	if (y < y0 || y > y1) return -1;
	const t = (y + .5 - y0) / (y1 - y0);
	return w * Math.sqrt(Math.max(0, 1 - Math.pow(2 * Math.pow(t, .8) - 1, 2)));
};
const BASE_PARTS = [flare(84, 92, 9.5, 13, 1.6), disc(92, 95, 14.5), flare(95, 99, 15, 17.5), disc(99, 103, 19, 1.5), disc(103, 109, 21, 1.4)];
const PARTS = {
	pawn: [sphere(51, 9.5), disc(61, 64, 11.5, 1.2), flare(64, 70, 5.5, 6), flare(70, 86, 6, 10, 1.7), ...BASE_PARTS],
	bishop: [sphere(23, 2.6), flare(25, 27, 1.5, 3), egg(26, 52, 10.5), disc(52, 55, 11.5, 1.2), disc(56, 58, 9, 1), flare(58, 62, 5, 5.5), flare(62, 86, 5.5, 10, 1.8), ...BASE_PARTS],
	rook: [disc(32, 46, 15, 1), flare(46, 50, 13, 10, .6), flare(50, 80, 10, 11, 1), flare(80, 86, 11, 10.5), ...BASE_PARTS],
	queen: [flare(30, 41, 14.5, 9, .7), disc(41, 44, 12, 1.2), flare(44, 50, 7, 6), disc(50, 53, 10.5, 1.2), flare(53, 58, 6, 6), flare(58, 86, 6, 10, 1.8), ...BASE_PARTS],
	king: [flare(28, 40, 12.5, 8.5, .8), disc(26, 28, 11, .8), disc(40, 43, 11.5, 1.2), flare(43, 50, 7, 6.2), disc(50, 53, 10.5, 1.2), flare(53, 58, 6.2, 6.2), flare(58, 86, 6.2, 10, 1.8), ...BASE_PARTS],
};
/** Filas de oro de cada pieza: la franja de la base y lo suyo (collar, corona, cruz...). */
const GOLD_ROWS = {
	pawn: [[61, 64]], bishop: [[52, 55], [20, 26]], rook: [[46, 48]], queen: [[41, 44], [50, 53]], king: [[40, 43], [10, 27]], knight: [[84, 87]],
};
/** El caballo: silueta de perfil (mirando a la izquierda) por puntos, de la oreja a la crin, el cuello y el hocico. */
const KNIGHT = [[45, 21], [48, 23], [51, 29], [56, 35], [60, 43], [62, 53], [62, 63], [60, 73], [58, 81], [56, 86], [24, 86], [25, 80], [28, 74],
	[32, 69], [36, 66], [38, 63], [33, 62], [27, 61], [22, 59], [19, 56], [18, 52], [19, 48], [23, 44], [29, 38], [35, 31], [40, 27], [43, 25]];
const IVORY = [[112, 102, 124], [150, 142, 164], [184, 178, 196], [212, 207, 222], [232, 229, 240], [246, 245, 251], [255, 255, 255]];
const GOLD = [[92, 60, 18], [146, 102, 34], [196, 150, 56], [232, 192, 92], [252, 228, 150]];
const OUTLINE = [40, 34, 52];

function insidePolygon(points, x, y) {
	let inside = false;
	for (let i = 0, j = points.length - 1; i < points.length; j = i++) {
		const [xi, yi] = points[i], [xj, yj] = points[j];
		if ((yi > y) !== (yj > y) && x < (xj - xi) * (y - yi) / (yj - yi) + xi) inside = !inside;
	}
	return inside;
}
/** Medio ancho de una pieza de revolución en la fila y (-1 si ahí no hay nada). */
function width(name, y) {
	const parts = name === 'knight' ? BASE_PARTS : PARTS[name];
	let best = -1;
	for (const part of parts) best = Math.max(best, part(y));
	return best;
}
const WIDTHS = {};
for (const name of ORDER) WIDTHS[name] = Array.from({ length: H + 2 }, (_, y) => width(name, y - 1));
const widthAt = (name, y) => y < -1 || y > H ? -1 : WIDTHS[name][y + 1];

/** Dentro de la pieza (sin contorno). */
function inPiece(name, px, py) {
	const dx = px + .5 - CX;
	if (name === 'knight') return (py >= 84 && widthAt(name, py) >= Math.abs(dx)) || insidePolygon(KNIGHT, px + .5, py + .5);
	// Cruz del rey (patada: más ancha en las puntas) encima de la corona.
	if (name === 'king' && py >= 9 && py < 26) {
		const arm = py >= 13 && py < 18;
		return Math.abs(dx) <= (arm ? 1.6 + Math.abs(dx) * .12 : 1.7 + (py < 11 ? .8 : 0)) || (arm && Math.abs(dx) <= 6);
	}
	if (name === 'queen') {
		// Corona: puntas que suben de la copa, cada una con su bola (la del centro más grande).
		if ([-12, -6, 0, 6, 12].some(c => Math.hypot(dx - c, py + .5 - (c === 0 ? 24 : Math.abs(c) === 6 ? 25.5 : 27.5)) < (c === 0 ? 2.6 : 1.9))) return true;
		if (py >= 26 && py < 33) return [-12, -6, 0, 6, 12].some(c => Math.abs(dx - c) <= (py - (Math.abs(c) === 12 ? 29 : 26)) * .5 + .7) && Math.abs(dx) <= 14.5;
	}
	if (name === 'rook' && py >= 32 && py < 37 && Math.abs(dx) > 3 && Math.abs(dx) < 8.5) return false;
	return Math.abs(dx) <= widthAt(name, py);
}
const KNIGHT_ROWS = [];
for (let y = 0; y < H; y++) {
	let lo = -1, hi = -1;
	for (let x = 0; x < W; x++) if (inPiece('knight', x, y)) { if (lo < 0) lo = x; hi = x; }
	KNIGHT_ROWS.push([lo, hi]);
}
/**
 * Color del píxel de la pieza, o null si no hay. La luz viene de arriba a la izquierda: lo que mira a la izquierda
 * y hacia arriba (las caras de arriba de bolas y anillos) se aclara; con un brillo, luz reflejada en el borde de la
 * sombra y el contorno oscuro alrededor.
 */
function pieceColor(name, x, y) {
	if (!inPiece(name, x, y)) return inPiece(name, x - 1, y) || inPiece(name, x + 1, y) || inPiece(name, x, y - 1) || inPiece(name, x, y + 1) ? OUTLINE : null;
	let n, up = 0;
	const hw = widthAt(name, y);
	if (name === 'knight' && y < 84) {
		const [lo, hi] = KNIGHT_ROWS[y];
		n = hi > lo ? (x - lo) / (hi - lo) * 2 - 1 : 0;
		up = !inPiece(name, x, y - 2) ? .5 : 0;
	} else if (hw > 0 && Math.abs(x + .5 - CX) <= hw + .5) {
		n = clamp((x + .5 - CX) / (hw + .5), -1, 1);
		// La pendiente del perfil dice si la superficie mira hacia arriba (se ensancha al bajar) o hacia abajo.
		const below = widthAt(name, y + 1), above = widthAt(name, y - 1);
		up = clamp(((below < 0 ? 0 : below) - (above < 0 ? 0 : above)) / 2.2, -1, 1) * Math.sqrt(Math.max(0, 1 - n * n));
	} else {
		n = clamp((x + .5 - CX) / 13, -1, 1);
	}
	let v = .56 - .42 * n + .34 * up + .32 * Math.exp(-Math.pow((n + .45) / .15, 2)) * (up >= -.2 ? 1 : .4) + (n > .82 ? .1 : 0);
	v += (60 - y) * .0015;
	// Detalles: la raja de la mitra del alfil; ojo, ollar, boca, oreja y crin del caballo.
	if (name === 'bishop' && y >= 33 && y < 45 && Math.abs((x + .5 - CX) - (y - 33) * .55 + 2) < .7) return IVORY[0];
	if (name === 'knight' && y < 84) {
		if (Math.hypot(x - 32.5, y - 40.5) < 1.7) return x === 32 && y === 40 ? [255, 255, 255] : [28, 24, 38];
		if (Math.hypot(x - 32.5, y - 40.5) < 2.6 && y < 40) v -= .25;
		if ((x === 21 || x === 22) && y === 51) return IVORY[1];
		if (y === 57 && x >= 20 && x <= 26) v -= .3;
		if (y > 44 && y < 60 && Math.abs(x - (22 + (y - 44) * .9)) < .6) v -= .14;
		if (x >= 44 && x <= 48 && y >= 24 && y <= 31 && x - 44 < (y - 24) * .7) v -= .3;
		const back = KNIGHT_ROWS[y][1];
		if (y > 30 && y < 82 && back - x <= 7) {
			const strand = (x + Math.floor(y * .7)) % 4;
			v += strand === 0 ? -.34 : strand === 1 ? .14 : -.06;
		}
	}
	for (const [a, b] of GOLD_ROWS[name]) if (y >= a && y <= b) return tone(GOLD, v * .92, x, y);
	if (y >= 99 && y <= 102) return tone(GOLD, v * .92, x, y);
	// Joyas en la corona de la reina y la del rey.
	if (name === 'queen' && y === 42 && Math.abs(x + .5 - CX) < 9 && (x - CX) % 4 === 0) return [196, 40, 92];
	if (name === 'king' && y === 41 && x === CX) return [196, 40, 92];
	if (name === 'king' && y === 15 && x === CX) return [196, 40, 92];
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
	// Cada pieza se queda 1,2 s (dos fotogramas) y se funde con la siguiente en 0,48 s (seis).
	durations: ORDER.flatMap(() => [600, 600, 80, 80, 80, 80, 80, 80]),
	ms: 100,
	prep() {
		const r = rng(77), twinkle = [];
		for (let i = 0; i < 128; i++) twinkle.push(r());
		return { twinkle };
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
		for (let y = BASE - 2; y <= BASE + 4; y++) for (let x = CX - 27; x <= CX + 27; x++) {
			const e = Math.hypot((x - CX) / 27, (y - BASE - 1) / 4);
			if (e < 1) p.mix(x, y, [10, 8, 16], .6 * (1 - e));
		}
		// Fundido: la pieza se va y la siguiente aparece a la vez, con un resplandor dorado suave alrededor a mitad.
		const f = step >= HOLD ? (step - HOLD + 1) / (FADE + 1) : 0;
		const a = f * f * (3 - 2 * f);
		const aura = Math.sin(Math.PI * f);
		for (let y = 6; y <= BASE; y++) for (let x = FRAME; x < W - FRAME; x++) {
			const bg = p.get(x, y);
			const from = pieceColor(piece, x, y) || bg;
			const to = f > 0 ? pieceColor(next, x, y) || bg : from;
			let c = f > 0 ? mixc(from, to, a) : from;
			if (aura > 0 && from === bg && to === bg) {
				let near = 0;
				for (const [dx, dy] of [[2, 0], [-2, 0], [0, 2], [0, -2], [1, 1], [-1, 1], [1, -1], [-1, -1]]) {
					if (inPiece(piece, x + dx, y + dy) || inPiece(next, x + dx, y + dy)) near++;
				}
				if (near) c = mixc(c, [255, 214, 120], Math.min(.45, near * .09) * aura);
			}
			p.set(x, y, c);
		}
		if (f === 0) {
			// Destello en cruz que salta por el brillo de la pieza en cada fotograma quieto.
			const spots = [[-5, 46], [-4, 74], [-2, 36]];
			const [sx, sy] = spots[(step * 2 + index) % spots.length];
			const x = CX + sx, y = sy;
			const c = pieceColor(piece, x, y);
			if (c && c !== OUTLINE) {
				p.set(x, y, [255, 255, 255]);
				for (const [dx, dy] of [[1, 0], [-1, 0], [0, 1], [0, -1]]) p.mix(x + dx, y + dy, [255, 255, 255], .8);
				for (const [dx, dy] of [[2, 0], [-2, 0], [0, 2], [0, -2]]) p.mix(x + dx, y + dy, [255, 250, 230], .4);
			}
		}
		royalFrame(p, k, i => d.twinkle[(i * 7 + k * 13) % d.twinkle.length] < .22);
	},
};

// ---------------------------------------------------------------- Tokyo: las escaleras del templo bajo la luna rosa
// Vista desde abajo, de cerca: unas escaleras de piedra suben en perspectiva bajo un gran torii hasta un templo de
// tejados curvados, a contraluz de una luna rosa enorme, entre dos cerezos grandes. Solo alumbra la luna: sus rayos
// bajan entre la neblina, los bordes que la miran se encienden y lo de lejos se ve más rosado; abajo todo se hunde
// en la oscuridad, donde brilla en rosa 東京の夜 ("noche de Tokio"), con un destello que lo recorre despacio. Las
// nubes cruzan la luna, la neblina respira, un banco de niebla pasa por la escalera y suben pétalos despacio.
const MOON = [40, 30, 24];
const TOP = 66;
/** Bordes de la escalera en la fila y: estrecha arriba, ancha (más que la capa) abajo. */
const stairEdges = y => {
	const t = clamp((y - TOP) / (H - 1 - TOP));
	return [lerp(30, -14, Math.pow(t, .9)), lerp(50, 94, Math.pow(t, .9))];
};
/** Número fijo de 0 a 1 para un píxel. */
const hashXY = (x, y) => (((Math.imul(x | 0, 73856093) ^ Math.imul(y | 0, 19349663)) >>> 0) % 1000) / 1000;
/** 東京の夜 ("noche de Tokio") en píxeles, sacado de Unifont (fuente de píxeles libre, 16 px). */
const KANJI = [
	'........#...............#...............................#.......',
	'........#...............#...............................#.......',
	'.###############..#############..................###############',
	'........#..............................####...........#...#.....',
	'...###########......#########........##.#..##........#....#.....',
	'...#....#....#......#.......#.......#...#....#.......#...######.',
	'...###########......#.......#......#....#....#......#....#....#.',
	'...#....#....#......#.......#......#....#.....#....##...###...#.',
	'...#....#....#......#########.....#....#......#...#.#..##..#.#..',
	'...###########..........#.........#....#......#..#..#.#..#..##..',
	'......#.#.#.............#.........#...#......#......#.....#.#...',
	'.....#..#..#........#...#...#......#..#......#......#......#....',
	'...##...#...##.....#....#....#......##.....##.......#.....#.#...',
	'.##.....#.....##..#.....#.....#..........##.........#...##...#..',
	'........#.............###...........................#.##......##',
];
const TOKYO = {
	frames: 32,
	ms: 100,
	prep() {
		const r = rng(2024);
		const petals = [];
		for (let i = 0; i < 16; i++) petals.push({ x: r() * W, y: r() * H, drift: r(), sway: 2 + r() * 3, near: r() < .3 });
		const stars = [];
		for (let i = 0; i < 18; i++) stars.push({ x: Math.floor(r() * W), y: Math.floor(r() * 30) + 2, phase: r(), freq: 1 + Math.floor(r() * 3) });
		// Dos cerezos: la copa es un montón de bolas de flores; el tronco sube desde la esquina de abajo.
		const trees = [-1, 1].map(side => {
			const blobs = [];
			for (let i = 0; i < 8; i++) {
				const a = r(), b = r();
				blobs.push({ x: side < 0 ? -6 + a * 17 : W + 5 - a * 17, y: -4 + b * 34 + a * 4, r: 6 + r() * 6 });
			}
			return { side, blobs };
		});
		return { petals, stars, trees };
	},
	draw(p, k, N, d) {
		const t = k / N;
		const [mx, my, mr] = MOON;
		const rim = [244, 150, 196];
		// Cielo: noche morada que se vuelve rosa alrededor de la luna.
		const sky = [[12, 5, 24], [24, 8, 40], [44, 14, 62], [78, 24, 90], [128, 42, 118], [188, 78, 146], [232, 128, 176]];
		p.fill((x, y) => tone(sky, clamp(1 - Math.hypot(x - mx, (y - my) * 1.05) / 64) * .97, x, y));
		for (const s of d.stars) {
			const v = .5 + .5 * Math.sin(TAU * (t * s.freq + s.phase));
			if (Math.hypot(s.x - mx, s.y - my) > mr + 10 && v > .35) p.set(s.x, s.y, v > .8 ? [255, 230, 246] : [180, 130, 196]);
		}
		// Halo y la luna: cráteres suaves y luz algo más fuerte por arriba a la izquierda.
		for (let y = 0; y <= my + mr + 16; y++) for (let x = 0; x < W; x++) {
			const dist = Math.hypot(x - mx, y - my);
			if (dist > mr && dist < mr + 16) {
				const a = Math.pow(1 - (dist - mr) / 16, 1.6) * (.7 + .08 * Math.sin(TAU * t));
				if (a > dither(x, y) * .9) p.mix(x, y, [255, 168, 210], .32);
			}
		}
		const moon = [[214, 98, 150], [232, 128, 174], [246, 160, 198], [252, 194, 220], [255, 224, 238]];
		for (let y = my - mr; y <= my + mr; y++) for (let x = mx - mr; x <= mx + mr; x++) {
			const dx = x - mx, dy = y - my;
			if (dx * dx + dy * dy > mr * mr) continue;
			let v = .78 - (dx + dy) / (mr * 4) - Math.pow(Math.hypot(dx, dy) / mr, 3) * .18;
			for (const [cx, cy, cr] of [[-9, -8, 4.5], [8, 5, 6], [-4, 12, 3], [12, -10, 3], [-13, 5, 2.5], [2, -14, 2.5]]) {
				const c = Math.hypot(dx - cx, dy - cy);
				if (c < cr) v -= .16 + (c > cr - 1 ? .08 : 0);
			}
			v += (hashXY(x, y) - .5) * .06;
			p.set(x, y, tone(moon, v, x, y));
		}
		// Nubes finas a contraluz que cruzan la luna.
		for (const [cy, len, dir, off] of [[18, 40, 1, 0], [38, 30, -1, .45], [28, 22, 1, .72]]) {
			const cx = fract(off + dir * t) * (W + len) - len;
			for (let i = 0; i < len; i++) {
				const thick = Math.round(1 + Math.sin(Math.PI * i / len) * 2);
				for (let j = 0; j < thick; j++) p.mix(cx + i, cy + j, [58, 20, 70], .72);
				p.mix(cx + i, cy - 1, [222, 130, 180], .42);
			}
		}
		// El templo, a contraluz: casi negro con un poco de neblina rosa, y los bordes de arriba encendidos.
		const hall = [34, 12, 44], under = [14, 5, 20];
		const roof = (top, bottom, ridge, eave, lift) => {
			for (let x = Math.floor(mx - eave - 3); x <= Math.ceil(mx + eave + 3); x++) {
				const dx = Math.abs(x + .5 - mx);
				if (dx > eave + 2.5) continue;
				const slope = dx <= ridge ? top : top + (bottom - top) * Math.pow((dx - ridge) / (eave - ridge), .72);
				const curl = Math.pow(Math.min(1, dx / eave), 4) * lift + (dx > eave ? (dx - eave) * 1.6 : 0);
				const yTop = Math.round(Math.min(slope, bottom) - curl), yBottom = Math.round(bottom - curl * .9);
				for (let y = yTop; y <= yBottom; y++) {
					// Tejas: líneas verticales tenues en el faldón.
					const tile = (x % 3 === 0 && y > yTop + 1 && y < yBottom - 1) ? -6 : 0;
					p.set(x, y, y === yTop ? rim : y === yBottom ? under : y === yTop + 1 ? [120, 50, 112] : [hall[0] + tile, hall[1], hall[2] + tile]);
				}
			}
		};
		p.set(mx, 21, rim); p.rect(mx - 1, 22, 3, 3, hall);
		p.rect(mx - 10, 33, 21, 7, hall);
		roof(24, 34, 4, 19, 3);
		for (let x = mx - 7; x <= mx + 7; x++) p.set(x, 39, [120, 50, 104]);
		p.rect(mx - 22, 48, 45, 18, hall);
		roof(36, 49, 6, 31, 5);
		// La puerta en sombra (con un poco de luna en el suelo) y las celosías de las ventanas, y los pilares delante.
		for (let y = 52; y < 66; y++) for (let x = mx - 7; x <= mx + 7; x++) p.set(x, y, mixc([10, 4, 16], [60, 24, 66], (y - 52) / 14 * .6));
		for (const wx of [mx - 17, mx + 12]) for (let y = 53; y < 59; y++) for (let x = wx; x < wx + 6; x++) p.set(x, y, (x + y) % 2 ? [56, 22, 60] : [26, 10, 32]);
		for (const x of [mx - 20, mx - 9, mx + 9, mx + 20]) for (let y = 49; y < 66; y++) { p.set(x, y, [22, 8, 30]); p.set(x + 1, y, [26, 10, 34]); }
		// Neblina rosa a los pies del templo, que respira.
		for (let y = 58; y < 78; y++) for (let x = 0; x < W; x++) {
			const a = (1 - Math.abs(y - 67) / 10) * (.32 + .1 * Math.sin(TAU * t + x * .07 + y * .1));
			if (a > 0) p.mix(x, y, [230, 136, 182], a * .55);
		}
		// La escalera: peldaños de piedra en perspectiva, más juntos arriba; el canto de cada uno, tocado por la luna.
		const steps = 13;
		for (let i = 0; i < steps; i++) {
			const t0 = Math.pow(i / steps, 1.8), t1 = Math.pow((i + 1) / steps, 1.8);
			const y0 = Math.round(lerp(TOP, H, t0)), y1 = Math.round(lerp(TOP, H, t1));
			for (let y = y0; y < y1; y++) {
				const [l, r] = stairEdges(y);
				for (let x = Math.max(0, Math.ceil(l)); x <= Math.min(W - 1, Math.floor(r)); x++) {
					const across = (x - (l + r) / 2) / ((r - l) / 2);
					const moonLight = clamp(1 - Math.abs(across) * .8) * (1 - t0 * .75);
					const grain = (hashXY(x, y) - .5) * .18 + (hashXY(x >> 1, y0) - .5) * .1;
					let c;
					if (y === y0) c = tone([[44, 22, 56], [96, 48, 104], [176, 96, 150]], moonLight * .9 + .1 + grain, x, y);
					else if (y === y0 + 1 && y1 - y0 > 3) c = [20, 9, 28];
					else c = tone([[10, 5, 16], [18, 9, 26], [28, 15, 40], [40, 22, 54]], moonLight * .7 + grain + (y - y0) / Math.max(1, y1 - y0) * .1, x, y);
					p.set(x, y, c);
				}
			}
		}
		// El torii grande, a contraluz: pilares que bajan hasta la escalera y las dos vigas, la de arriba con las puntas
		// levantadas; el borde de arriba y el lado de dentro, encendidos por la luna.
		const ty = 62, red = [70, 14, 26], redDark = [40, 8, 18], redRim = [232, 104, 132];
		for (const sx of [-1, 1]) for (let y = ty; y < 104; y++) {
			const x = Math.round(40 + sx * (23 + (y - ty) * .28));
			for (let i = -1; i <= 2; i++) p.set(x + i * sx, y, i === -1 ? redRim : i === 2 ? redDark : red);
		}
		for (let x = 2; x <= W - 3; x++) {
			const e = Math.abs(x - 40) / 38, up = Math.round(Math.pow(e, 4) * 4);
			p.set(x, ty - 8 - up, redRim); p.set(x, ty - 7 - up, red); p.set(x, ty - 6 - up, red); p.set(x, ty - 5 - up, redDark);
		}
		for (let x = 12; x <= W - 13; x++) { p.set(x, ty - 1, redRim); p.set(x, ty, red); p.set(x, ty + 1, redDark); }
		for (let y = ty - 5; y < ty - 1; y++) { p.set(39, y, red); p.set(40, y, red); p.set(41, y, redDark); }
		// Un banco de niebla que pasa despacio por la escalera.
		for (let y = 70; y < 92; y++) for (let x = 0; x < W; x++) {
			const band = 1 - Math.abs(y - 80) / 11;
			const n = Math.sin((x + t * W) * .16 + y * .3) * .5 + Math.sin((x - t * W * 2) * .07 - y * .2) * .5;
			const a = band * (.18 + .12 * n);
			if (a > 0) p.mix(x, y, [170, 96, 150], a);
		}
		// Rayos de luna que bajan en diagonal entre la neblina, temblando un poco.
		for (let y = 20; y < 96; y++) for (let x = 0; x < W; x++) {
			const ray = Math.sin((x - mx) * .55 - (y - my) * .12) * Math.sin((x - mx) * .21 + 1.3);
			const fall = clamp(1 - (y - 40) / 56) * clamp((y - 20) / 20);
			const a = Math.max(0, ray) * fall * (.07 + .03 * Math.sin(TAU * t + x * .1));
			if (a > .01) p.mix(x, y, [255, 190, 220], a);
		}
		// Oscuridad de abajo: lo cercano se hunde en la sombra, casi negro al final.
		for (let y = 76; y < H; y++) for (let x = 0; x < W; x++) {
			const a = clamp(Math.pow((y - 76) / 30, 1.15)) * .94;
			p.mix(x, y, [3, 1, 6], a);
		}
		// 東京の夜 en rosa, con un resplandor tenue alrededor y un destello que lo recorre despacio.
		const kx = Math.round((W - KANJI[0].length) / 2), ky = 106;
		const lit = (i, j) => j >= 0 && j < KANJI.length && i >= 0 && i < KANJI[0].length && KANJI[j][i] === '#';
		for (let j = -2; j < KANJI.length + 2; j++) for (let i = -2; i < KANJI[0].length + 2; i++) {
			if (lit(i, j)) continue;
			let near = 0;
			for (let dj = -2; dj <= 2; dj++) for (let di = -2; di <= 2; di++) if (lit(i + di, j + dj)) near += 1 / (1 + Math.abs(di) + Math.abs(dj));
			if (near) p.mix(kx + i, ky + j, [200, 80, 150], Math.min(.4, near * .1) * (.8 + .2 * Math.sin(TAU * t)));
		}
		const sweep = fract(t) * (KANJI[0].length + 30) - 15;
		for (let j = 0; j < KANJI.length; j++) for (let i = 0; i < KANJI[0].length; i++) {
			if (!lit(i, j)) continue;
			const shine = Math.exp(-Math.pow((i + j * .5 - sweep) / 4, 2));
			p.set(kx + i, ky + j, mixc(mixc([255, 196, 224], [210, 104, 160], j / KANJI.length), [255, 240, 248], shine * .8));
		}
		// Los dos cerezos: tronco grueso desde abajo y la copa de flores, con la luz de la luna en el lado de dentro.
		const petalsTone = [[40, 10, 34], [78, 22, 62], [126, 44, 96], [184, 82, 138], [232, 136, 182], [255, 198, 226]];
		for (const tree of d.trees) {
			const s = tree.side;
			for (let y = 30; y < H; y++) {
				const cx = s < 0 ? 1 + Math.pow((H - y) / 98, 1.6) * 7 : W - 2 - Math.pow((H - y) / 98, 1.6) * 7;
				const half = 1.5 + (y - 30) / 26;
				for (let x = Math.floor(cx - half); x <= Math.ceil(cx + half); x++) {
					const inner = s < 0 ? x > cx + half - 1.2 : x < cx - half + 1.2;
					p.set(x, y, inner && y < 80 ? [92, 40, 90] : hashXY(x, y >> 1) < .2 ? [22, 9, 26] : [14, 6, 18]);
				}
			}
			for (let y = 0; y < 70; y++) for (let x = 0; x < W; x++) {
				let best = 99, which = null;
				for (const b of tree.blobs) {
					const dist = Math.hypot(x - b.x, (y - b.y) * 1.15) / b.r + (hashXY(x >> 1, y >> 1) - .5) * .16;
					if (dist < best) { best = dist; which = b; }
				}
				if (best > 1) continue;
				// Sombreado de cada bola: luz desde la luna (hacia el centro) y por arriba.
				const towardMoon = clamp(((mx - which.x) * (x - which.x) + (my - which.y) * (y - which.y)) / (which.r * 30) + .5);
				const v = .2 + towardMoon * .55 + (1 - best) * .15 + (hashXY(x + 7, y) - .5) * .08 - y / 70 * .15;
				p.set(x, y, tone(petalsTone, v, x, y));
			}
		}
		// Pétalos que suben despacio meciéndose de lado (una vuelta por ciclo; los cercanos, más grandes, dos).
		for (const pt of d.petals) {
			const speed = pt.near ? 2 : 1;
			const y = fract(pt.y / H - t * speed) * H;
			const x = ((pt.x + Math.sin(TAU * (t * speed + pt.drift)) * pt.sway) % W + W) % W;
			p.set(x, y, [255, 200, 226]);
			if (pt.near) { p.set(x + 1, y, [246, 150, 196]); p.set(x, y + 1, [230, 120, 176]); }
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
