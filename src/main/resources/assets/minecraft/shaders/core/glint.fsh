#version 330

#moj_import <minecraft:fog.glsl>
#moj_import <minecraft:globals.glsl>
#moj_import <minecraft:dynamictransforms.glsl>

// Brillo de encantamiento de Minecraft con los efectos de FreedomClient. glintData.x es el modo:
//   0: el brillo de siempre (la textura del brillo, que FreedomClient cambia por la del color o efecto elegido).
//   1: Storm en un objeto. Sampler0 es entonces el mapa del contorno de los objetos (GlintItemMap.java), del tamaño del
//      atlas de objetos: rojo 1 en el contorno y 0,5 en el interior; verde, por dónde va el contorno o lo hondo que está
//      el píxel; azul, un número de cada objeto. Dos nubes dan vueltas por el contorno y sueltan rayos que lo
//      recorren de una a otra; el interior es azul eléctrico y con cada rayo se vuelve amarillo en una onda suave.
//   2: Storm en un objeto 3D (escudo, tridente), que no está en el atlas: solo el interior.
//   3: Storm en la armadura (coordenadas de su textura de 64 × 32 en un cuadro de 64 píxeles): azul suave y plano y,
//      cada 7 a 10 s y a la vez en todas las piezas, un destello amarillo, dos rayos de píxeles y una onda que baja
//      por cada pieza. Va por su cuenta, sin coincidir con los rayos de los objetos.
//   4: Blossom en un objeto (coordenadas del atlas, y su tamaño en glintData.zw) y 5: en la armadura y en los objetos
//      3D (cuadro de 64 píxeles). Rosa suave de base con un brillo de franjas al estilo anime, y flores de cerezo de
//      píxeles cayendo.
//   6: Frost en un objeto y 7: en la armadura y en los objetos 3D (igual que Blossom). Brillo de encantamiento helado
//      con escarcha que titila y avalanchas suaves que bajan por cada pieza, y nieve menuda cayendo como lluvia.
//   8 y 9: Night (igual). Cielo nocturno con estrellas que titilan y alguna estrella fugaz con su estela.
//   10: Void en un objeto (con el mapa del contorno, como Storm), 11: en los objetos 3D (cuadros de 16 píxeles) y 12: en
//       la armadura (cada cara de su textura). Morado con brazos en espiral y el borde girando; cada poco el morado se
//       retira hacia el centro dejando lo demás negro, como tragado por un agujero negro, y vuelve.
//   13 y 14: Toxic (como Blossom). Cada pieza llena de líquido radiactivo verde con olas, burbujas que suben y revientan
//       en la superficie y vapores por encima.
// glintData.y es el tiempo en segundos. El brillo se suma elevado al cuadrado (la mezcla de Minecraft), así que los
// efectos devuelven la raíz del color que quieren sumar.

uniform sampler2D Sampler0;

in float sphericalVertexDistance;
in float cylindricalVertexDistance;
in vec2 texCoord0;
flat in vec4 glintData;

out vec4 fragColor;

const vec3 STORM_BLUE = vec3(0.10, 0.36, 1.0);
// El brillo de siempre de Storm: un azul suave por todo el objeto o la pieza, con las franjas de luz del brillo de
// encantamiento (stormBase) pasando despacio en tonos de azul eléctrico.
const vec3 STORM_BASE = vec3(0.07, 0.18, 0.48);
const vec3 STORM_YELLOW = vec3(1.0, 0.84, 0.30);
const vec3 BOLT = vec3(1.0, 0.92, 0.36);
const vec3 BOLT_HEAD = vec3(1.0, 1.0, 0.85);

// Número al azar de 0 a 1 que sale igual en todas las tarjetas gráficas (sin usar sin(), que cambia de una a otra).
float hash(float n) {
    n = fract(n * 0.1031);
    n *= n + 33.33;
    n *= n + n;
    return fract(n);
}

// Distancia entre dos puntos de una vuelta (de 0 a 0,5).
// Número al azar de 0 a 1 para un píxel (sin rayas: mezcla bien las dos coordenadas).
float hash2(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

float around(float a, float b) {
    float d = abs(fract(a - b));
    return min(d, 1.0 - d);
}

// ---------------------------------------------------------------- Brillo de encantamiento en píxeles
// Un valor de 0 a 1 que cambia suave a lo largo de u (ruido de una dimensión).
float bands(float u) {
    float i = floor(u);
    float f = u - i;
    return mix(hash(i * 1.31 + 0.7), hash((i + 1.0) * 1.31 + 0.7), f * f * (3.0 - 2.0 * f));
}

// El brillo de encantamiento de Minecraft hecho en píxeles: franjas finas de luz en diagonal que se deslizan, que se
// juntan en ráfagas (una capa ancha que va a otra velocidad las enciende y las apaga) y se cortan a trozos, como la
// textura del brillo de Minecraft moviéndose. Sale el tono de 0 (oscuro, entre franjas: casi siempre) a 3 (lo más
// brillante, pocas veces), con un tramado en los bordes para que los saltos sean de píxel en píxel.
float glintLevel(vec2 px, float t, float speed) {
    float s = px.x + px.y;
    float fine = bands(s / 2.3 - t * speed / 2.3);
    float burst = bands(s / 14.0 - t * speed * 0.45 / 14.0 + 3.0);
    float broken = bands((px.x - px.y) / 7.0 + 11.0 + t * 0.2);
    float v = fine * (0.3 + 0.7 * burst) * (0.65 + 0.35 * broken);
    v += (mod(px.x + 2.0 * px.y, 4.0) / 4.0 - 0.375) * 0.05;
    return v < 0.24 ? 0.0 : v < 0.36 ? 1.0 : v < 0.5 ? 2.0 : 3.0;
}

// La última descarga: segundos desde que empezó y su número. Una cada period segundos, movida hasta jitter al azar.
vec2 strikeEvery(float t, float seed, float period, float jitter) {
    float k = floor(t / period + seed);
    float start = (k - seed) * period + hash(k * 7.13 + seed * 31.0) * jitter;
    if (t < start) {
        k -= 1.0;
        start = (k - seed) * period + hash(k * 7.13 + seed * 31.0) * jitter;
    }
    return vec2(t - start, k);
}

// En los objetos: una cada 2,8 s, movida hasta 0,9 s, y cada objeto a su ritmo.
vec2 lastStrike(float t, float seed) {
    return strikeEvery(t, seed, 2.8, 0.9);
}

vec3 stormBase(vec2 px, float t) {
    float level = glintLevel(px, t, 6.0);
    return level < 0.5 ? STORM_BASE * 0.72 : level < 1.5 ? STORM_BASE : level < 2.5 ? vec3(0.12, 0.30, 0.75) : vec3(0.30, 0.55, 1.0);
}

// Interior: azul eléctrico que respira. Con cada rayo, un destello amarillo y luego una franja amarilla que recorre
// el objeto del borde hacia dentro, y su eco, mientras el azul se apaga un poco y vuelve. Tres tonos limpios (azul,
// ámbar y amarillo) en vez de mezclar azul con amarillo, que pasaría por gris.
vec3 stormInside(float depth, float t, float age, vec2 px) {
    vec3 blue = stormBase(px, t);
    if (age >= 1.8) return blue;
    float glow = 1.0 - smoothstep(0.2, 1.4, age);
    float flash = age < 0.15 ? 1.0 : 0.0;
    float p = age / 0.5;
    float wave = max(exp(-pow((depth - p) / 0.2, 2.0)), 0.55 * exp(-pow((depth - (p - 0.5)) / 0.2, 2.0)));
    float y = max(flash, wave * glow * 1.25);
    if (y > 0.6) return STORM_YELLOW * 0.95;
    if (y > 0.28) return STORM_YELLOW * vec3(0.52, 0.40, 0.22);
    return blue * (1.0 - 0.5 * glow);
}

vec3 stormItem(vec4 map, float t, vec2 px) {
    float s = map.g;
    float seed = map.b;
    vec2 strike = lastStrike(t, seed);
    float age = strike.x;
    if (map.r < 0.75) return stormInside(s, t, age, px);

    // Contorno: dos nubes grises, una enfrente de la otra, dando la vuelta despacio.
    float c1 = fract(seed + t * 0.11);
    float c2 = fract(c1 + 0.5);
    float cloud = 1.0 - smoothstep(0.0, 0.1, min(around(s, c1), around(s, c2)));
    // Bordes irregulares, como bolas de humo.
    cloud += (hash(floor(s * 255.0) * 1.7 + floor(t * 3.0)) - 0.5) * 0.3;
    vec3 color = STORM_BASE * 0.8;
    if (cloud > 0.7) color = vec3(0.62, 0.63, 0.68);
    else if (cloud > 0.4) color = vec3(0.40, 0.41, 0.45);
    else if (cloud > 0.15) color = vec3(0.22, 0.22, 0.25);

    // Rayo: sale de una nube y recorre el contorno hasta la otra (cada vez en un sentido), y se apaga en ella.
    float travel = 0.24;
    float life = 0.6;
    if (age < life) {
        float dir = mod(strike.y, 2.0) < 1.0 ? 1.0 : -1.0;
        float along = fract((s - c1) * dir);
        float head = clamp(age / travel, 0.0, 1.0) * 0.5;
        float tail = clamp((age - travel) / (life - travel), 0.0, 1.0) * 0.5;
        if (along >= tail && along <= head) {
            float flicker = fract(age * 23.0) < 0.5 ? 1.0 : 0.7;
            color = (head - along < 0.03 ? BOLT_HEAD : BOLT) * flicker;
        }
    }
    return color;
}

// Columna del rayo i de la descarga k en la fila y de la armadura: un zigzag de píxeles de arriba abajo.
float boltX(float y, float k, float i) {
    return floor(hash(k * 3.7 + i * 11.0) * 64.0) + floor(2.5 * sin(y * 0.7 + k + i) + 1.5 * sin(y * 1.9 + i * 2.0) + 0.5);
}

// Armadura: azul plano con un grano muy suave y, con cada descarga (las mismas en todas las piezas), un destello,
// dos rayos de píxeles de arriba abajo y una onda amarilla que baja por cada pieza (franjas de 16 píxeles, que en la
// textura de la armadura son la cabeza y el cuerpo, brazos y piernas), y su eco.
vec3 stormArmor(vec2 uv, float t) {
    vec2 px = floor(fract(uv) * 64.0);
    vec3 color = stormBase(px, t);
    vec2 strike = strikeEvery(t, 0.37, 7.0, 3.0);
    float age = strike.x;
    if (age >= 1.6) return color;
    if (age < 0.12) return vec3(1.0, 0.94, 0.62);
    if (age < 0.42) {
        for (int i = 0; i < 2; i++) {
            float fi = float(i);
            // El rayo en esta fila y en la de encima; se pinta todo lo que hay entre los dos para que no tenga huecos.
            float x = boltX(px.y, strike.y, fi);
            float above = boltX(px.y - 1.0, strike.y, fi);
            float d = max(0.0, max(min(x, above) - px.x, px.x - max(x, above)));
            if (d < 0.5) return (fract(age * 23.0) < 0.5 ? BOLT_HEAD : BOLT);
            if (d < 1.5) return STORM_YELLOW * vec3(0.52, 0.40, 0.22);
        }
    }
    float y16 = mod(px.y, 16.0) / 16.0;
    float p = age / 0.6;
    float wave = max(exp(-pow((y16 - p) / 0.12, 2.0)), 0.5 * exp(-pow((y16 - (p - 0.5)) / 0.12, 2.0)));
    float y = wave * (1.0 - smoothstep(0.2, 1.5, age)) * 1.3;
    if (y > 0.6) return STORM_YELLOW * 0.95;
    if (y > 0.28) return STORM_YELLOW * vec3(0.52, 0.40, 0.22);
    return color;
}

// ---------------------------------------------------------------- Blossom
const vec3 BLOSSOM_BASE = vec3(0.36, 0.13, 0.26);

// Flor de cerezo de 5 × 5 con luz de arriba a la izquierda: 1 pétalo claro, 2 claro de dentro, 3 medio, 4 medio de
// dentro, 5 sombra, 6 el centro amarillo. Un capullo de flor cerrada y un pétalo suelto, también de 5 × 5.
const int SAKURA[25] = int[25](
    0, 0, 1, 0, 0,
    1, 1, 2, 3, 3,
    0, 2, 6, 4, 0,
    0, 3, 4, 5, 0,
    3, 0, 0, 0, 5);
const int BUD[25] = int[25](
    0, 0, 0, 0, 0,
    0, 0, 1, 0, 0,
    0, 1, 6, 3, 0,
    0, 0, 3, 5, 0,
    0, 0, 0, 0, 0);
const int PETAL[25] = int[25](
    0, 0, 0, 0, 0,
    0, 0, 0, 0, 0,
    0, 0, 1, 3, 0,
    0, 0, 0, 5, 0,
    0, 0, 0, 0, 0);

vec3 petalColor(int shade) {
    if (shade == 1) return vec3(1.0, 0.76, 0.88);
    if (shade == 2) return vec3(1.0, 0.86, 0.93);
    if (shade == 3) return vec3(0.95, 0.50, 0.72);
    if (shade == 4) return vec3(0.98, 0.62, 0.80);
    if (shade == 5) return vec3(0.68, 0.28, 0.48);
    return vec3(1.0, 0.92, 0.56);
}

// El brillo de encantamiento de Blossom, al estilo anime y en píxeles: el rosa suave de base y, cruzándolo en
// diagonal cada period / speed segundos, dos franjas de bordes duros (una ancha con su borde de un tono más oscuro y
// una fina detrás), sin degradados. Donde pasa la ancha, a veces se enciende un destello en cruz.
const vec3 SHEEN = vec3(1.0, 0.72, 0.87);
const vec3 SHEEN_EDGE = vec3(0.72, 0.36, 0.56);

vec3 blossomSheen(vec2 px, float t, float speed, float period) {
    vec3 color = BLOSSOM_BASE * (1.0 + 0.06 * sin(t * 1.1 + (px.x + px.y) * 0.08));
    float step = floor(t * speed);
    float s = mod(px.x + px.y - step, period);
    if (s >= 1.0 && s < 4.0) color = SHEEN;
    else if (s < 1.0 || (s >= 4.0 && s < 5.0)) color = SHEEN_EDGE;
    else if (s >= 6.0 && s < 7.0) color = SHEEN;
    // Destellos: en cada cuadro de 16 píxeles, un punto (en algunos cuadros) que brilla cuando la franja pasa por él.
    vec2 cell = floor(px / 16.0);
    float lucky = hash(cell.x * 7.3 + cell.y * 19.1 + 0.4);
    if (lucky < 0.35) {
        vec2 star = cell * 16.0 + 3.0 + floor(vec2(hash(cell.x * 3.1 + cell.y * 5.7), hash(cell.x * 11.9 + cell.y * 2.3)) * 10.0);
        float at = mod(star.x + star.y - step, period);
        if (at < 5.0) {
            vec2 d = abs(px - star);
            if (d.x + d.y < 0.5) return vec3(1.0, 0.98, 0.95);
            if (d.x + d.y < 1.5 && min(d.x, d.y) < 0.5) return SHEEN;
            if (at >= 1.0 && at < 4.0 && d.x + d.y < 2.5 && min(d.x, d.y) < 0.5) return SHEEN_EDGE;
        }
    }
    return color;
}

// Lo que cae (flores, copos): en columnas de lane píxeles, cada una a su velocidad (de slow a slow + range píxeles
// por segundo), con sus dibujos de 5 × 5 separados entre gap y gap + spread píxeles y alguno que falta (solo hay
// presence de cada 1), moviéndose un píxel de lado a lado. Devuelve la fila y la columna dentro del dibujo, un número
// de 0 a 1 de ese dibujo y 2 si el píxel está dentro del dibujo, 1 en su borde de alrededor o 0 si no hay nada.
vec4 falling(vec2 px, float t, float lane, float gap, float spread, float presence, float slow, float range, float swaySpeed) {
    float column = floor(px.x / lane);
    float speed = slow + range * hash(column * 1.7 + 3.1);
    float period = floor(gap + spread * hash(column * 5.3 + 1.9));
    float fall = floor(t * speed + hash(column * 9.1) * period);
    float row = mod(px.y - fall + 3.0, period) - 1.0;
    float index = floor((px.y - fall + 3.0) / period);
    float id = hash(column * 13.7 + index * 3.1 + 0.5);
    if (id >= presence || row < -1.0 || row > 5.0) return vec4(0.0);
    float sway = floor(1.5 * sin(t * swaySpeed + index * 2.1 + column) + 0.5);
    float center = column * lane + 3.0 + floor(hash(column * 7.7 + index * 1.3) * (lane - 6.0)) + sway;
    float col = px.x - center + 2.0;
    if (col < -1.0 || col > 5.0) return vec4(0.0);
    bool inside = row >= 0.0 && row <= 4.0 && col >= 0.0 && col <= 4.0;
    return vec4(row, col, id / presence, inside ? 2.0 : 1.0);
}

// Encima del brillo, flores cayendo (de 3 a 5,5 píxeles por segundo) que se dan la vuelta de vez en cuando, como al
// caer. Alrededor de cada flor, lo de debajo brilla un poco.
vec3 blossom(vec2 px, float t, float lane, float gap, float spread, float presence, float speedSheen, float periodSheen) {
    vec3 color = blossomSheen(px, t, speedSheen, periodSheen);
    vec4 f = falling(px, t, lane, gap, spread, presence, 3.0, 2.5, 1.3);
    if (f.w < 0.5) return color;
    if (f.w < 1.5) return color * 1.15;
    float col = mod(floor(t * 1.4 + f.z * 7.0), 2.0) > 0.5 ? 4.0 - f.y : f.y;
    int cell = int(f.x) * 5 + int(col);
    int shade = f.z < 0.58 ? SAKURA[cell] : f.z < 0.83 ? BUD[cell] : PETAL[cell];
    return shade == 0 ? color * 1.15 : petalColor(shade);
}

// ---------------------------------------------------------------- Frost: nieve
// Brillo de encantamiento helado (las franjas de luz de Minecraft en tonos de hielo, de un azul hondo a casi blanco)
// con destellos de escarcha que titilan donde pasa la luz. Cada 4,5 s, a la vez en todas las piezas, una avalancha
// suave baja por cada pieza (franjas de 16 píxeles) subiendo un tono lo que toca. Encima, nieve menuda cayendo como
// lluvia: copos de un píxel lejanos y lentos, y más cerca copos rápidos de un píxel con su estela y su sombra.
const vec3 ICE_DEEP = vec3(0.015, 0.07, 0.14);
const vec3 ICE_MID = vec3(0.05, 0.22, 0.36);
const vec3 ICE_BRIGHT = vec3(0.16, 0.48, 0.70);
const vec3 ICE_SHINE = vec3(0.45, 0.80, 1.0);
const vec3 SNOW_SHADOW = vec3(0.04, 0.17, 0.28);
const vec3 SNOW_FAR = vec3(0.58, 0.82, 0.96);

vec3 icePalette(float level) {
    return level < 0.5 ? ICE_DEEP : level < 1.5 ? ICE_MID : level < 2.5 ? ICE_BRIGHT : ICE_SHINE;
}

// Cuánto sube de tono la avalancha en ese píxel (0, 1 o 2).
float frostAvalanche(vec2 px, float t) {
    float period = 4.5;
    float age = mod(t, period);
    if (age > 2.6) return 0.0;
    float y16 = mod(px.y, 16.0) / 16.0;
    float ragged = 0.2 * hash(floor(px.x / 2.0) * 3.7 + floor(t / period) * 1.3);
    float behind = age / 1.8 * 1.35 - ragged - y16;
    if (behind < 0.0) return 0.0;
    float k = exp(-behind / 0.32) * (1.0 - smoothstep(1.8, 2.6, age));
    float dither = mod(px.x + 2.0 * px.y, 4.0) / 4.0;
    return k > 0.62 ? 2.0 : k > 0.22 + 0.2 * dither ? 1.0 : 0.0;
}

// Copo que cae en su columna de lane píxeles: cada columna a su velocidad (slow a slow + range píxeles por segundo)
// y con sus copos separados entre gap y gap + spread píxeles (falta alguno: hay presence de cada 1). Devuelve dónde
// está el píxel respecto al centro del copo más cercano de su columna (x, y), si hay copo (z = 1) y un número de 0 a 1
// de ese copo (w).
vec4 snowAt(vec2 px, float t, float lane, float gap, float spread, float presence, float slow, float range, float seed) {
    float column = floor(px.x / lane);
    float speed = slow + range * hash(column * 1.7 + seed);
    float period = floor(gap + spread * hash(column * 5.3 + seed * 3.0));
    float fall = floor(t * speed + hash(column * 9.1 + seed) * period);
    float row = mod(px.y - fall, period);
    float index = floor((px.y - fall) / period);
    float id = hash(column * 13.7 + index * 3.1 + seed * 7.0);
    if (id >= presence) return vec4(0.0);
    float center = column * lane + 1.0 + floor(hash(column * 7.7 + index * 1.3 + seed) * (lane - 2.0));
    return vec4(px.x - center, row - 2.0, 1.0, id / presence);
}

// near y far: ancho de las columnas de los copos cercanos y lejanos (más ancho, menos copos); plus: de cada 1, cuántos
// copos cercanos son una crucecita de 3 × 3 en vez de un punto (en los objetos ninguno, que son pequeños).
vec3 frost(vec2 px, float t, float near, float far, float plus) {
    float level = min(glintLevel(px, t, 9.0) + min(frostAvalanche(px, t), 1.0), 3.0);
    vec3 color = icePalette(level);
    // Escarcha: algunos píxeles que titilan en blanco cuando les pasa la luz por encima.
    float h = hash2(px + 0.5);
    if (h < 0.03 && level >= 2.0 && sin(t * 5.0 + h * 900.0) > 0.4) color = vec3(1.0);
    // Copos cercanos, rápidos: un punto blanco con una estela tenue encima (cae deprisa, como la lluvia) y su sombra
    // abajo a la derecha; algunos, una crucecita con el brazo de abajo cian.
    vec4 c = snowAt(px, t, near, 9.0, 10.0, 0.6, 10.0, 6.0, 0.3);
    if (c.z > 0.5) {
        vec2 d = c.xy;
        if (c.w < plus) {
            if (d.x == 0.0 && d.y == 0.0) return vec3(1.0);
            if (d.x == 0.0 && d.y == 1.0) return vec3(0.62, 0.86, 1.0);
            if (abs(d.x) + abs(d.y) == 1.0) return vec3(0.86, 0.96, 1.0);
            if ((d.x == 1.0 && d.y == 1.0) || (d.x == 0.0 && d.y == 2.0)) return SNOW_SHADOW;
        } else {
            if (d.x == 0.0 && d.y == 0.0) return vec3(1.0);
            if (d.x == 0.0 && d.y == -1.0) return SNOW_FAR;
            if (d.x == 0.0 && d.y == -2.0) return mix(color, SNOW_FAR, 0.45);
            if (d.x == 1.0 && d.y == 1.0) return SNOW_SHADOW;
        }
    }
    // Copos lejanos: un píxel, más tenues y más lentos.
    vec4 f = snowAt(px, t, far, 7.0, 9.0, 0.45, 5.0, 3.0, 5.1);
    if (f.z > 0.5 && f.x == 0.0 && f.y == 0.0) return SNOW_FAR;
    return color;
}

// ---------------------------------------------------------------- Night
const vec3 NIGHT_BASE = vec3(0.015, 0.028, 0.13);
const vec3 STAR_DIM = vec3(0.30, 0.30, 0.55);
const vec3 STAR_MID = vec3(0.68, 0.66, 0.95);
const vec3 TRAIL = vec3(0.62, 0.55, 0.95);

// Brillo de la estrella del píxel (0 si no hay): titila a su ritmo. big: si es de las grandes, con cruz al brillar.
// density: qué parte de los píxeles son estrellas (las grandes son siempre pocas: una de cada 300 píxeles).
float starAt(vec2 px, float t, float density, out bool big) {
    float h = hash2(px + 0.5);
    big = h < 0.0033;
    if (h >= density) return 0.0;
    return 0.5 + 0.5 * sin(t * (1.4 + 3.0 * fract(h * 97.0)) + h * 400.0);
}

// Cielo nocturno: azul de noche oscuro con neblina que pasa, estrellas de un píxel que titilan (las grandes con una cruz cuando más brillan)
// y, en cada cuadro de cell píxeles (en los objetos, cada objeto), cada pocos segundos una estrella fugaz en diagonal
// que deja una estela suave.
vec3 night(vec2 px, float t, float cell, float density, float period) {
    // De fondo, el brillo de encantamiento muy tenue: franjas de azul de noche que pasan despacio, como neblina.
    float level = glintLevel(px, t, 4.0);
    vec3 color = level < 0.5 ? NIGHT_BASE : level < 1.5 ? NIGHT_BASE * 1.6 : level < 2.5 ? vec3(0.05, 0.08, 0.30) : vec3(0.10, 0.14, 0.42);
    bool big;
    float star = starAt(px, t, density, big);
    if (star > 0.0) color = star > 0.75 ? vec3(1.0) : star > 0.4 ? STAR_MID : STAR_DIM;
    for (int i = 0; i < 4; i++) {
        vec2 n = px + vec2(i == 0 ? 1.0 : i == 1 ? -1.0 : 0.0, i == 2 ? 1.0 : i == 3 ? -1.0 : 0.0);
        bool nBig;
        if (starAt(n, t, density, nBig) > 0.82 && nBig) color = max(color, STAR_MID);
    }
    // Estrella fugaz: cabeza blanca que baja en diagonal (14 píxeles, o 12 en un objeto) en 0,55 s con una estela de 8
    // que se va apagando detrás (y un píxel más suave al lado); al llegar se consume y la estela se recoge hacia donde
    // se apagó. Siempre dentro de su cuadro, para que en los objetos cruce el objeto entero.
    vec2 c = floor(px / cell);
    float seed = hash(c.x * 5.7 + c.y * 13.1 + 0.3);
    vec2 shot = strikeEvery(t, seed, period, period * 0.6);
    float age = shot.x;
    if (age < 0.9) {
        float k = shot.y;
        float len = min(14.0, cell - 4.0);
        float dir = hash(k * 2.7 + seed * 5.0) < 0.5 ? 1.0 : -1.0;
        vec2 start = c * cell + floor(vec2(hash(k * 3.1 + seed * 7.0), hash(k * 5.3 + seed * 11.0)) * (cell - len));
        if (dir < 0.0) start.x += len - 1.0;
        float head = floor(age / 0.55 * len);
        vec2 d = px - start;
        float n = d.y;
        float back = head - n;
        if (n >= 0.0 && n <= min(head, len) && back < 8.0) {
            float b = 1.0 - back / 8.0;
            if (abs(d.x - dir * n) < 0.5) {
                if (back < 0.5) return vec3(1.0);
                if (b > 0.7) return mix(TRAIL, vec3(1.0), 0.45);
                if (b > 0.45) return TRAIL;
                if (b > 0.2) return mix(color, TRAIL, 0.6);
                return mix(color, TRAIL, 0.3);
            }
            if (abs(d.x - dir * (n + 1.0)) < 0.5 && b > 0.45) return mix(color, TRAIL, 0.4);
        }
    }
    return color;
}

// ---------------------------------------------------------------- Void
const vec3 VOID_BASE = vec3(0.24, 0.05, 0.42);
const vec3 VOID_ARM = vec3(0.36, 0.10, 0.58);
const vec3 VOID_RIM = vec3(0.80, 0.42, 1.0);
const vec3 VOID_RIM_SOFT = vec3(0.52, 0.20, 0.80);

// Cuánto se ha retirado el morado hacia el centro, de 0 a 1: nada durante 2,2 s, luego se lo traga en 0,7 s, se queda
// así un momento y vuelve despacio. Ciclo de 4,2 s.
float voidPull(float t) {
    float c = mod(t, 4.2);
    if (c < 2.2) return 0.0;
    if (c < 2.9) return smoothstep(2.2, 2.9, c);
    if (c < 3.3) return 1.0;
    return 1.0 - smoothstep(3.3, 4.2, c);
}

// Agujero negro de píxeles. d: a cuántos píxeles está del borde de la pieza (0 en el borde); a: el ángulo alrededor
// del centro; around: por dónde va en el borde, de 0 a 1 (para que los arcos den la vuelta); most: lo más que se
// retira, en píxeles; keep: hasta dónde puede llegar como mucho (lo más hondo de la pieza, para que no se lo trague
// entero y quede al menos el centro). Lo que se ha tragado queda negro (sin brillo); el nuevo borde es un anillo morado claro con
// arcos que giran, y dentro el morado tiene brazos en espiral que giran despacio y se aprietan al tragar.
vec3 voidHole(float d, float a, float around, float t, float most, float keep) {
    float pull = voidPull(t);
    float edge = min(floor(pull * most + 0.5), keep);
    if (d < edge) return vec3(0.0);
    if (d < edge + 0.5) {
        float spin = d < 0.5 ? around : a / 6.2831853;
        return fract(spin * 3.0 - t * 0.45) < 0.34 ? VOID_RIM : VOID_RIM_SOFT;
    }
    vec3 color = cos(2.0 * a - 1.3 * (d - edge) + t * 2.6) > 0.3 ? VOID_ARM : VOID_BASE;
    return color * (1.0 + 0.35 * pull);
}

// En un rectángulo (x, y, ancho, alto) de la textura: lo lejos que está del borde y el ángulo desde su centro.
vec3 voidRect(vec2 px, vec4 rect, float t, float most) {
    vec2 c = (px + 0.5 - rect.xy - rect.zw * 0.5) / (rect.zw * 0.5);
    vec2 far = rect.xy + rect.zw - 1.0 - px;
    float d = min(min(px.x - rect.x, px.y - rect.y), min(far.x, far.y));
    float a = atan(c.y, c.x);
    return voidHole(d, a, a / 6.2831853 + 0.5, t, most, floor((min(rect.z, rect.w) - 1.0) * 0.5));
}

// Cara de la textura de la armadura (64 × 32, la de Minecraft) en la que está el píxel: (x, y, ancho, alto), o ancho
// 0 si no está en ninguna. Cajas de cabeza, cuerpo, brazo y pierna con sus seis caras.
vec4 armorFace(vec2 px) {
    for (int b = 0; b < 4; b++) {
        vec2 uv = b == 0 ? vec2(0.0, 0.0) : b == 1 ? vec2(16.0, 16.0) : b == 2 ? vec2(40.0, 16.0) : vec2(0.0, 16.0);
        vec3 s = b == 0 ? vec3(8.0, 8.0, 8.0) : b == 1 ? vec3(8.0, 12.0, 4.0) : vec3(4.0, 12.0, 4.0);
        float w = s.x, h = s.y, d = s.z;
        vec4 faces[6] = vec4[6](
            vec4(uv.x + d, uv.y, w, d), vec4(uv.x + d + w, uv.y, w, d),
            vec4(uv.x, uv.y + d, d, h), vec4(uv.x + d, uv.y + d, w, h),
            vec4(uv.x + d + w, uv.y + d, d, h), vec4(uv.x + 2.0 * d + w, uv.y + d, w, h));
        for (int f = 0; f < 6; f++) {
            vec4 r = faces[f];
            if (px.x >= r.x && px.y >= r.y && px.x < r.x + r.z && px.y < r.y + r.w) return r;
        }
    }
    return vec4(0.0);
}

// En un objeto, con su mapa: el rojo dice a cuántos píxeles está del contorno, el verde por dónde va en el contorno
// (o, dentro, lo hondo que está comparado con lo más hondo del objeto, y de ahí sale lo más hondo) y el alfa el ángulo.
vec3 voidItem(vec4 map, float t) {
    if (map.r > 0.75) return voidHole(0.0, map.a * 6.2831853, map.g, t, 2.0, 2.0);
    float d = floor((map.r * 255.0 - 64.0) / 16.0 + 0.5);
    return voidHole(d, map.a * 6.2831853, 0.0, t, 2.0, floor(d / max(map.g, 0.01) + 0.5));
}

// ---------------------------------------------------------------- Toxic
const vec3 TOXIC_AIR = vec3(0.03, 0.11, 0.02);
const vec3 TOXIC_FUME = vec3(0.09, 0.26, 0.04);
const vec3 ACID = vec3(0.42, 0.95, 0.10);
const vec3 ACID_LIGHT = vec3(0.82, 1.0, 0.48);
const vec3 ACID_MID = vec3(0.21, 0.58, 0.05);
const vec3 ACID_DARK = vec3(0.10, 0.35, 0.02);

// Altura del líquido en la columna x de la franja: sube y baja despacio (cada franja a su ritmo, como si se
// balanceara) y tiene olas de píxeles que corren por la superficie.
float toxicLevel(float x, float strip, float t, float band) {
    float slosh = sin(t * 0.9 + strip * 1.7) * 0.5 + sin(t * 0.37 + strip * 0.6) * 0.5;
    return floor(band * 0.45 + band * 0.16 * slosh + 1.1 * sin(x * 0.55 + t * 2.6) + 0.7 * sin(x * 0.21 - t * 1.5) + 0.5);
}

// Piezas llenas de líquido radiactivo (en franjas de band píxeles: un objeto de 16 o una fila de la armadura): la
// superficie con olas y espuma clara, el líquido más oscuro cuanto más hondo (con un tramado de píxeles entre los dos
// tonos), burbujas que suben de abajo y revientan en la superficie con una salpicadura, y vapores tóxicos que se
// escapan por encima. De vez en cuando todo el líquido da un destello, como un contador Geiger.
vec3 toxic(vec2 px, float t, float band) {
    float strip = floor(px.y / band);
    float y = px.y - strip * band;
    float level = toxicLevel(px.x, strip, t, band);
    float geiger = strikeEvery(t, 0.61, 1.6, 1.2).x < 0.07 ? 1.3 : 1.0;
    // Burbujas: una por cada columna de 3 píxeles, que sube 7 píxeles por segundo desde el fondo.
    float lane = floor(px.x / 3.0);
    float lx = px.x - lane * 3.0;
    float seed = hash(lane * 7.3 + strip * 3.1 + 0.4);
    vec2 rise = strikeEvery(t, seed, 2.2 + seed * 1.6, 1.4);
    float bubbleX = lane * 3.0 + 1.0;
    float surface = toxicLevel(bubbleX, strip, t, band);
    float bubbleY = band - 1.0 - floor(rise.x * 7.0);
    if (y < level) {
        // Salpicadura donde revienta la burbuja: dos píxeles que saltan un momento por encima de la superficie.
        if (bubbleY <= surface && bubbleY > surface - 3.0) {
            float pop = surface - bubbleY;
            if (pop < 1.5 && y == level - 1.0 && abs(px.x - bubbleX) == 1.0) return ACID_LIGHT * geiger;
            if (pop >= 1.5 && y == level - 2.0 && lx == 1.0) return ACID * geiger;
        }
        // Vapores que suben del líquido y se apagan.
        float fume = hash(lane * 3.7 + strip * 9.1 + 2.0);
        vec2 puff = strikeEvery(t, fume, 3.0, 2.0);
        float fy = level - 1.0 - floor(puff.x * 4.0);
        if (lx == 1.0 && puff.x < 1.2 && y == fy) return mix(TOXIC_AIR, TOXIC_FUME, 1.0 - puff.x / 1.2) * 1.3;
        return TOXIC_AIR;
    }
    float deep = y - level;
    vec3 color;
    if (deep < 0.5) color = mod(px.x + floor(t * 5.0), 5.0) < 3.0 ? ACID_LIGHT : ACID;
    else if (deep < 1.5) color = ACID;
    else if (deep < 3.5) color = ACID_MID;
    else if (deep < 5.5) color = mod(px.x + px.y, 2.0) < 1.0 ? ACID_MID : ACID_DARK;
    else color = ACID_DARK;
    // La burbuja: un píxel claro con su sombra debajo y a un lado, como una bolita.
    if (bubbleY > surface) {
        if (lx == 1.0 && y == bubbleY) color = ACID_LIGHT;
        else if ((lx == 1.0 && y == bubbleY + 1.0) || (lx == 2.0 && y == bubbleY)) color = ACID * 0.8;
    }
    return color * geiger;
}

vec3 stormEntity(vec2 uv, float t) {
    vec2 px = floor(fract(uv) * 64.0);
    vec2 strike = lastStrike(t, 0.0);
    return stormInside(0.4 + 0.2 * hash(px.x * 13.0 + px.y * 71.0), t, strike.x, px);
}

void main() {
    float fade = (1.0f - total_fog_value(sphericalVertexDistance, cylindricalVertexDistance, FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd)) * GlintAlpha;
    int mode = int(glintData.x + 0.5);
    if (mode == 1) {
        ivec2 size = textureSize(Sampler0, 0);
        ivec2 texel = clamp(ivec2(floor(texCoord0 * vec2(size))), ivec2(0), size - 1);
        vec4 map = texelFetch(Sampler0, texel, 0);
        if (map.r < 0.25) {
            discard;
        }
        vec3 color = stormItem(map, glintData.y, vec2(texel)) * ColorModulator.rgb;
        fragColor = vec4(sqrt(color * fade), 1.0);
        return;
    }
    if (mode == 10) {
        ivec2 size = textureSize(Sampler0, 0);
        ivec2 texel = clamp(ivec2(floor(texCoord0 * vec2(size))), ivec2(0), size - 1);
        vec4 map = texelFetch(Sampler0, texel, 0);
        if (map.r < 0.25) {
            discard;
        }
        fragColor = vec4(sqrt(voidItem(map, glintData.y) * ColorModulator.rgb * fade), 1.0);
        return;
    }
    if (mode >= 2 && mode <= 14) {
        vec3 color;
        if (mode == 2) color = stormEntity(texCoord0, glintData.y);
        else if (mode == 3) color = stormArmor(texCoord0, glintData.y);
        // En los objetos, más juntas: son pequeños y las flores solo se ven donde el objeto tiene píxeles.
        else if (mode == 4) color = blossom(floor(texCoord0 * glintData.zw), glintData.y, 8.0, 13.0, 9.0, 0.75, 12.0, 32.0);
        else if (mode == 5) color = blossom(floor(fract(texCoord0) * 64.0), glintData.y, 12.0, 20.0, 14.0, 0.6, 14.0, 40.0);
        else if (mode == 6) color = frost(floor(texCoord0 * glintData.zw), glintData.y, 4.0, 4.0, 0.0);
        else if (mode == 7) color = frost(floor(fract(texCoord0) * 64.0), glintData.y, 6.0, 5.0, 0.25);
        else if (mode == 8) color = night(floor(texCoord0 * glintData.zw), glintData.y, 16.0, 0.06, 4.5);
        else if (mode == 9) color = night(floor(fract(texCoord0) * 64.0), glintData.y, 32.0, 0.035, 5.0);
        else if (mode == 11) {
            vec2 px = floor(fract(texCoord0) * 64.0);
            color = voidRect(px, vec4(floor(px / 16.0) * 16.0, 16.0, 16.0), glintData.y, 3.0);
        } else if (mode == 12) {
            vec2 px = floor(fract(texCoord0) * 64.0);
            vec4 face = armorFace(px);
            color = face.z > 0.0 ? voidRect(px, face, glintData.y, 2.0) : vec3(0.0);
        } else if (mode == 13) color = toxic(floor(texCoord0 * glintData.zw), glintData.y, 16.0);
        else color = toxic(floor(fract(texCoord0) * 64.0), glintData.y, 16.0);
        fragColor = vec4(sqrt(color * ColorModulator.rgb * fade), 1.0);
        return;
    }

    vec4 color = texture(Sampler0, texCoord0) * ColorModulator;
    if (color.a < 0.1) {
        discard;
    }
    fragColor = vec4(color.rgb * fade, color.a);
}
