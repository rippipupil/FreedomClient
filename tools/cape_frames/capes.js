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
// Vista desde abajo: unas escaleras de piedra oscuras que suben en perspectiva hasta un templo de tejados curvados,
// recortado contra una luna rosa enorme. A media subida un torii; a los lados linternas de piedra con su luz cálida
// que tiembla y cerezos en flor. Las nubes cruzan la luna, caen pétalos, la neblina rosa respira a los pies del templo
// y unas luciérnagas flotan junto a las linternas.
const VP = [40, 60];
/** Bordes de la escalera en la fila y (de abajo, ancha, a arriba, estrecha). */
const stairEdges = y => {
	const t = clamp((y - VP[1]) / (H - 1 - VP[1]));
	return [lerp(34, 4, t), lerp(46, 76, t)];
};
const TOKYO = {
	frames: 32,
	ms: 100,
	prep() {
		const r = rng(2024);
		const petals = [];
		for (let i = 0; i < 14; i++) petals.push({ x: r() * W, y: r() * H, speed: 1 + Math.floor(r() * 2), drift: r(), size: r() < .35 ? 2 : 1 });
		const flies = [];
		for (let i = 0; i < 7; i++) flies.push({ x: 8 + r() * 64, y: 72 + r() * 46, phase: r(), freq: 1 + Math.floor(r() * 2), r: 2 + r() * 3 });
		const stars = [];
		for (let i = 0; i < 22; i++) stars.push({ x: Math.floor(r() * W), y: Math.floor(r() * 34) + 2, phase: r(), freq: 1 + Math.floor(r() * 3) });
		const blossoms = [];
		for (let i = 0; i < 70; i++) {
			const left = i % 2 === 0;
			const a = r() * Math.PI * .9, rad = 4 + r() * 14;
			blossoms.push({ x: (left ? 2 : W - 3) + (left ? 1 : -1) * Math.cos(a) * rad * 1.3, y: 6 + Math.sin(a) * rad, tone: r() });
		}
		return { petals, flies, stars, blossoms };
	},
	draw(p, k, N, d) {
		const t = k / N;
		// Cielo: noche morada que se vuelve rosa alrededor de la luna.
		const sky = [[14, 6, 28], [28, 10, 46], [52, 16, 70], [90, 26, 96], [150, 48, 124], [214, 96, 150]];
		const mx = 40, my = 34, mr = 19;
		p.fill((x, y) => {
			const glow = clamp(1 - Math.hypot(x - mx, (y - my) * 1.1) / 58);
			return tone(sky, glow * .95 + y / H * .1, x, y);
		});
		for (const s of d.stars) {
			const v = .5 + .5 * Math.sin(TAU * (t * s.freq + s.phase));
			if (Math.hypot(s.x - mx, s.y - my) > mr + 8 && v > .3) p.set(s.x, s.y, v > .75 ? [255, 230, 246] : [190, 140, 200]);
		}
		// Halo y luna rosa con cráteres suaves.
		for (let y = my - mr - 12; y <= my + mr + 12; y++) for (let x = 0; x < W; x++) {
			const dist = Math.hypot(x - mx, y - my);
			if (dist > mr && dist < mr + 12) {
				const a = (1 - (dist - mr) / 12) * (.62 + .1 * Math.sin(TAU * t));
				if (a > dither(x, y) * .95) p.mix(x, y, [255, 160, 204], .38);
			}
		}
		const moon = [[222, 104, 158], [240, 140, 184], [252, 182, 212], [255, 220, 236]];
		for (let y = my - mr; y <= my + mr; y++) for (let x = mx - mr; x <= mx + mr; x++) {
			const dx = x - mx, dy = y - my;
			if (dx * dx + dy * dy > mr * mr) continue;
			let v = .8 - (dx + dy) / (mr * 3.4);
			for (const [cx, cy, cr] of [[-7, -6, 3.5], [6, 4, 4.5], [-3, 9, 2.5], [9, -8, 2.5], [-10, 4, 2]]) if (Math.hypot(dx - cx, dy - cy) < cr) v -= .28;
			p.set(x, y, tone(moon, v, x, y));
		}
		// Nubes finas que cruzan la luna.
		for (const [cy, len, dir, off] of [[22, 34, 1, 0], [40, 26, -1, .45], [30, 20, 1, .7]]) {
			const cx = fract(off + dir * t) * (W + len) - len;
			for (let i = 0; i < len; i++) {
				const thick = Math.round(1 + Math.sin(Math.PI * i / len) * 1.7);
				for (let j = 0; j < thick; j++) p.mix(cx + i, cy + j, [70, 24, 80], .75);
				p.mix(cx + i, cy - 1, [200, 110, 170], .35);
			}
		}
		// El templo: dos tejados con los aleros levantados, recortados contra la luna y con su borde rosa de luz.
		const shadow = [20, 8, 30], rim = [236, 140, 186], under = [12, 4, 18];
		/** Tejado: cumbrera recta arriba, faldones que caen hasta los aleros y las puntas levantadas. */
		const roof = (top, bottom, ridge, eave, lift) => {
			for (let x = Math.floor(mx - eave - 2); x <= Math.ceil(mx + eave + 2); x++) {
				const dx = Math.abs(x + .5 - mx);
				if (dx > eave + 2) continue;
				const slope = dx <= ridge ? top : top + (bottom - top) * Math.pow((dx - ridge) / (eave - ridge), .75);
				const curl = Math.pow(Math.min(1, dx / eave), 4) * lift + (dx > eave ? (dx - eave) * 1.5 : 0);
				const yTop = Math.round(Math.min(slope, bottom) - curl), yBottom = Math.round(bottom - curl * .9);
				for (let y = yTop; y <= yBottom; y++) p.set(x, y, y === yTop ? rim : y === yBottom ? under : y === yTop + 1 ? [96, 40, 96] : shadow);
			}
		};
		// Remate, tejado de arriba, cuerpo de arriba, tejado grande y el cuerpo de abajo con la puerta iluminada.
		p.set(mx, 29, rim); p.rect(mx - 1, 30, 3, 2, shadow);
		p.rect(mx - 7, 40, 15, 6, shadow);
		roof(32, 39, 3, 14, 3);
		p.rect(mx - 11, 51, 23, 10, shadow);
		roof(43, 51, 4, 21, 4);
		const door = .75 + .25 * Math.sin(TAU * t * 2);
		for (let y = 53; y < 61; y++) for (let x = mx - 3; x <= mx + 3; x++) p.set(x, y, mixc([170, 70, 40], [255, 196, 110], door * (1 - (y - 53) / 10)));
		for (const x of [mx - 9, mx - 6, mx + 6, mx + 9]) for (let y = 52; y < 61; y++) p.set(x, y, [36, 14, 44]);
		for (let x = mx - 5; x <= mx + 5; x++) p.set(x, 46, [255, 190, 120]);
		// Árboles oscuros a los lados del templo, con flores de cerezo.
		for (const side of [-1, 1]) for (let y = 40; y < 66; y++) for (let x = 0; x < 26; x++) {
			const px = side < 0 ? x : W - 1 - x;
			const crown = Math.hypot((x - 6) / 16, (y - 52) / 12) + Math.sin(x * 1.3 + y * .7) * .08;
			if (crown < 1) p.set(px, y, crown > .9 ? [44, 18, 52] : [20, 8, 28]);
			// Flores sueltas al azar (un número fijo por píxel), más juntas por arriba de la copa.
			const h = (Math.imul(px, 73856093) ^ Math.imul(y, 19349663)) >>> 0;
			if (crown < .92 && h % 100 < 22 - (y - 40) * .4) p.set(px, y, h % 3 ? [236, 120, 172] : [255, 190, 222]);
		}
		// Neblina rosa a los pies del templo, que respira.
		for (let y = 56; y < 70; y++) for (let x = 0; x < W; x++) {
			const a = (1 - Math.abs(y - 62) / 8) * (.35 + .12 * Math.sin(TAU * t + x * .08));
			if (a > 0) p.mix(x, y, [236, 140, 186], a * .55);
		}
		// Los lados: muros de piedra y arbustos oscuros que suben con la escalera.
		for (let y = VP[1]; y < H; y++) {
			const [l, r] = stairEdges(y);
			for (let x = 0; x < W; x++) {
				if (x >= l - .5 && x <= r + .5) continue;
				const bush = Math.sin(x * .7 + y * .3) * .5 + Math.sin(x * .23 - y * .41) * .5;
				p.set(x, y, bush > .35 ? [24, 12, 34] : [16, 8, 24]);
			}
		}
		// La escalera: peldaños en perspectiva (más juntos arriba), con el canto de cada uno tocado por la luna.
		const steps = 15;
		for (let i = 0; i < steps; i++) {
			const t0 = Math.pow(i / steps, 1.7), t1 = Math.pow((i + 1) / steps, 1.7);
			const y0 = Math.round(lerp(VP[1], H - 1, t0)), y1 = Math.round(lerp(VP[1], H - 1, t1));
			for (let y = y0; y <= y1; y++) {
				const [l, r] = stairEdges(y);
				for (let x = Math.ceil(l); x <= Math.floor(r); x++) {
					const light = clamp(1 - Math.abs(x - 40) / (r - l + 1) * 1.4) * (1 - t0 * .6);
					let c;
					if (y === y0) c = mixc([70, 34, 80], rim, .25 + light * .35);
					else if (y === y0 + 1 && y1 - y0 > 2) c = [44, 22, 54];
					else c = tone([[18, 10, 26], [26, 14, 36], [36, 20, 48]], light * .8 + (y - y0) / Math.max(1, y1 - y0) * .2, x, y);
					p.set(x, y, c);
				}
			}
		}
		// El torii a media subida: dos pilares y las vigas, la de arriba con las puntas levantadas.
		const ty = 72, tw = 15;
		const red = [96, 22, 36], redRim = [220, 90, 120];
		for (const sx of [-1, 1]) for (let y = ty - 2; y < ty + 22; y++) {
			const x = Math.round(40 + sx * (tw - 3 + (y - ty) * .12));
			p.set(x, y, red); p.set(x + 1, y, red); p.set(x - sx, y, sx < 0 ? redRim : red);
		}
		for (let x = 40 - tw - 4; x <= 40 + tw + 4; x++) {
			const e = Math.abs(x - 40) / (tw + 4), up = Math.round(Math.pow(e, 4) * 3);
			p.set(x, ty - 6 - up, redRim); p.set(x, ty - 5 - up, red); p.set(x, ty - 4 - up, [60, 14, 26]);
		}
		for (let x = 40 - tw; x <= 40 + tw; x++) { p.set(x, ty + 1, red); p.set(x, ty, [130, 40, 60]); }
		p.set(40, ty - 3, red); p.set(40, ty - 2, red); p.set(40, ty - 1, red);
		// Linternas de piedra a los lados (más grandes cuanto más cerca), con su luz que tiembla.
		for (const [fy, size, seed] of [[78, 1, .1], [96, 1.5, .5], [118, 2, .8]]) {
			for (const side of [-1, 1]) {
				const [l, r] = stairEdges(fy);
				const lx = side < 0 ? l - 3 * size : r + 3 * size;
				const flick = .7 + .3 * Math.sin(TAU * (t * 3 + seed + (side > 0 ? .37 : 0))) * Math.sin(TAU * (t * 5 + seed));
				const s = Math.round(size * 2);
				for (let j = -s * 3; j <= s * 3; j++) for (let i = -s * 3; i <= s * 3; i++) {
					const dist = Math.hypot(i, j) / (s * 3);
					if (dist < 1) p.mix(lx + i, fy - s + j, [255, 170, 90], (1 - dist) * .35 * flick);
				}
				p.rect(lx - s - 1, fy - 3 * s - 1, 2 * s + 3, s + 1, [40, 26, 44]);
				p.rect(lx - s, fy - 2 * s, 2 * s + 1, 2 * s, mixc([200, 90, 40], [255, 210, 130], flick));
				p.rect(lx - Math.max(1, s - 1), fy, 2 * Math.max(1, s - 1) + 1, 3 * s, [34, 22, 40]);
			}
		}
		// Ramas de cerezo en las esquinas de arriba.
		for (const b of d.blossoms) p.set(b.x, b.y, b.tone < .5 ? [255, 176, 214] : b.tone < .8 ? [236, 120, 172] : [255, 226, 240]);
		for (let i = 0; i < 18; i++) { p.set(i, 3 + i * .3, [40, 16, 30]); p.set(W - 1 - i, 4 + i * .35, [40, 16, 30]); }
		// Luciérnagas que flotan junto a las linternas.
		for (const f of d.flies) {
			const a = TAU * (t * f.freq + f.phase);
			const x = f.x + Math.cos(a) * f.r, y = f.y + Math.sin(a * 2) * f.r * .5;
			const on = .5 + .5 * Math.sin(a * 3);
			if (on > .3) { p.set(x, y, [230, 255, 150]); p.mix(x + 1, y, [200, 240, 120], on * .5); }
		}
		// Pétalos que caen en diagonal.
		for (const pt of d.petals) {
			const y = fract(pt.y / H + t * pt.speed) * H;
			const x = ((pt.x + t * pt.speed * 22 + Math.sin(TAU * (t * pt.speed + pt.drift)) * 2) % W + W) % W;
			p.set(x, y, [255, 196, 222]);
			if (pt.size > 1) p.mix(x + 1, y, [255, 150, 196], .8);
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
