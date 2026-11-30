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
//   6: Frost en un objeto y 7: en la armadura y en los objetos 3D (igual que Blossom). Azul cian con avalanchas suaves
//      que bajan por cada pieza, y copos de nieve de píxeles cayendo.
// glintData.y es el tiempo en segundos. El brillo se suma elevado al cuadrado (la mezcla de Minecraft), así que los
// efectos devuelven la raíz del color que quieren sumar.

uniform sampler2D Sampler0;

in float sphericalVertexDistance;
in float cylindricalVertexDistance;
in vec2 texCoord0;
flat in vec4 glintData;

out vec4 fragColor;

const vec3 STORM_BLUE = vec3(0.10, 0.36, 1.0);
// El brillo de siempre de Storm: un azul suave y plano por todo el objeto o la pieza.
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
float around(float a, float b) {
    float d = abs(fract(a - b));
    return min(d, 1.0 - d);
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

// Interior: azul eléctrico que respira. Con cada rayo, un destello amarillo y luego una franja amarilla que recorre
// el objeto del borde hacia dentro, y su eco, mientras el azul se apaga un poco y vuelve. Tres tonos limpios (azul,
// ámbar y amarillo) en vez de mezclar azul con amarillo, que pasaría por gris.
vec3 stormInside(float depth, float t, float age) {
    vec3 blue = STORM_BASE * (1.0 + 0.05 * sin(t * 1.6));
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

vec3 stormItem(vec4 map, float t) {
    float s = map.g;
    float seed = map.b;
    vec2 strike = lastStrike(t, seed);
    float age = strike.x;
    if (map.r < 0.75) return stormInside(s, t, age);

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
    vec3 color = STORM_BASE * (0.93 + 0.07 * hash(px.x * 3.1 + px.y * 17.3));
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
// Azul cian de base; cada 4,5 s, a la vez en todas las piezas, una avalancha suave: un cian más claro que baja por cada
// pieza (franjas de 16 píxeles) con el frente irregular y una estela que se apaga. Encima, copos de nieve de píxeles
// (blancos con la sombra cian abajo a la derecha) cayendo despacio, con un borde cian oscuro para que destaquen.
const vec3 FROST_BASE = vec3(0.09, 0.32, 0.45);
const vec3 SLIDE = vec3(0.26, 0.58, 0.74);
const vec3 SLIDE_SOFT = vec3(0.17, 0.45, 0.60);
const vec3 FLAKE_EDGE = vec3(0.03, 0.13, 0.20);

// Copo grande de ocho puntas, copo pequeño y punto: 1 blanco, 2 claro, 3 cian, 4 el centro.
const int FLAKE[25] = int[25](
    1, 0, 1, 0, 2,
    0, 1, 1, 2, 0,
    1, 1, 4, 2, 3,
    0, 2, 2, 3, 0,
    2, 0, 3, 0, 3);
const int FLAKE_SMALL[25] = int[25](
    0, 0, 0, 0, 0,
    0, 0, 1, 0, 0,
    0, 1, 4, 2, 0,
    0, 0, 2, 0, 0,
    0, 0, 0, 0, 0);
const int FLAKE_DOT[25] = int[25](
    0, 0, 0, 0, 0,
    0, 0, 0, 0, 0,
    0, 0, 4, 0, 0,
    0, 0, 0, 0, 0,
    0, 0, 0, 0, 0);

vec3 snowColor(int shade) {
    if (shade == 2) return vec3(0.80, 0.95, 1.0);
    if (shade == 3) return vec3(0.45, 0.78, 0.95);
    return vec3(1.0);
}

int flakeShade(float row, float col, float kind) {
    if (row < 0.0 || row > 4.0 || col < 0.0 || col > 4.0) return 0;
    int cell = int(row) * 5 + int(col);
    return kind < 0.5 ? FLAKE[cell] : kind < 0.8 ? FLAKE_SMALL[cell] : FLAKE_DOT[cell];
}

vec3 frostAvalanche(vec2 px, float t) {
    float period = 4.5;
    float age = mod(t, period);
    if (age > 2.6) return FROST_BASE;
    float y16 = mod(px.y, 16.0) / 16.0;
    float ragged = 0.2 * hash(floor(px.x / 2.0) * 3.7 + floor(t / period) * 1.3);
    float behind = age / 1.8 * 1.35 - ragged - y16;
    if (behind < 0.0) return FROST_BASE;
    float k = exp(-behind / 0.32) * (1.0 - smoothstep(1.8, 2.6, age));
    float dither = mod(px.x + 2.0 * px.y, 4.0) / 4.0;
    if (k > 0.62) return SLIDE;
    if (k > 0.22 + 0.2 * dither) return SLIDE_SOFT;
    return FROST_BASE;
}

vec3 frost(vec2 px, float t, float lane, float gap, float spread, float presence) {
    vec3 color = frostAvalanche(px, t);
    vec4 f = falling(px, t, lane, gap, spread, presence, 1.8, 1.6, 0.9);
    if (f.w < 0.5) return color;
    int shade = flakeShade(f.x, f.y, f.z);
    if (shade != 0) return snowColor(shade);
    // Borde oscuro: los píxeles de al lado de un copo.
    if (flakeShade(f.x - 1.0, f.y, f.z) != 0 || flakeShade(f.x + 1.0, f.y, f.z) != 0
            || flakeShade(f.x, f.y - 1.0, f.z) != 0 || flakeShade(f.x, f.y + 1.0, f.z) != 0) return FLAKE_EDGE;
    return color;
}

vec3 stormEntity(vec2 uv, float t) {
    vec2 px = floor(fract(uv) * 64.0);
    vec2 strike = lastStrike(t, 0.0);
    return stormInside(0.4 + 0.2 * hash(px.x * 13.0 + px.y * 71.0), t, strike.x);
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
        vec3 color = stormItem(map, glintData.y) * ColorModulator.rgb;
        fragColor = vec4(sqrt(color * fade), 1.0);
        return;
    }
    if (mode >= 2 && mode <= 7) {
        vec3 color;
        if (mode == 2) color = stormEntity(texCoord0, glintData.y);
        else if (mode == 3) color = stormArmor(texCoord0, glintData.y);
        // En los objetos, más juntas: son pequeños y las flores solo se ven donde el objeto tiene píxeles.
        else if (mode == 4) color = blossom(floor(texCoord0 * glintData.zw), glintData.y, 8.0, 13.0, 9.0, 0.75, 12.0, 32.0);
        else if (mode == 5) color = blossom(floor(fract(texCoord0) * 64.0), glintData.y, 12.0, 20.0, 14.0, 0.6, 14.0, 40.0);
        else if (mode == 6) color = frost(floor(texCoord0 * glintData.zw), glintData.y, 8.0, 12.0, 8.0, 0.75);
        else color = frost(floor(fract(texCoord0) * 64.0), glintData.y, 11.0, 16.0, 12.0, 0.65);
        fragColor = vec4(sqrt(color * ColorModulator.rgb * fade), 1.0);
        return;
    }

    vec4 color = texture(Sampler0, texCoord0) * ColorModulator;
    if (color.a < 0.1) {
        discard;
    }
    fragColor = vec4(color.rgb * fade, color.a);
}
