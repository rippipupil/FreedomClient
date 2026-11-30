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
// glintData.y es el tiempo en segundos. El brillo se suma elevado al cuadrado (la mezcla de Minecraft), así que los
// efectos devuelven la raíz del color que quieren sumar.

uniform sampler2D Sampler0;

in float sphericalVertexDistance;
in float cylindricalVertexDistance;
in vec2 texCoord0;
flat in vec4 glintData;

out vec4 fragColor;

const vec3 STORM_BLUE = vec3(0.10, 0.36, 1.0);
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

// La última descarga: segundos desde que empezó y su número. Una cada 2,8 s, movida hasta 0,9 s al azar.
vec2 lastStrike(float t, float seed) {
    float period = 2.8;
    float k = floor(t / period + seed);
    float start = (k - seed) * period + hash(k * 7.13 + seed * 31.0) * 0.9;
    if (t < start) {
        k -= 1.0;
        start = (k - seed) * period + hash(k * 7.13 + seed * 31.0) * 0.9;
    }
    return vec2(t - start, k);
}

// Interior: azul eléctrico que respira. Con cada rayo, un destello amarillo y luego una franja amarilla que recorre
// el objeto del borde hacia dentro, y su eco, mientras el azul se apaga un poco y vuelve. Tres tonos limpios (azul,
// ámbar y amarillo) en vez de mezclar azul con amarillo, que pasaría por gris.
vec3 stormInside(float depth, float t, float age) {
    vec3 blue = STORM_BLUE * (0.34 + 0.16 * (1.0 - depth) + 0.06 * sin(t * 2.2 + depth * 4.0));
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
    vec3 color = vec3(0.0);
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
    if (mode == 2) {
        vec3 color = stormEntity(texCoord0, glintData.y) * ColorModulator.rgb;
        fragColor = vec4(sqrt(color * fade), 1.0);
        return;
    }

    vec4 color = texture(Sampler0, texCoord0) * ColorModulator;
    if (color.a < 0.1) {
        discard;
    }
    fragColor = vec4(color.rgb * fade, color.a);
}
