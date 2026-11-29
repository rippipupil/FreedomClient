"""Genera los efectos de encantamiento con estilo (mod Visuals): Blossom, Night, Aurora, Frost, Ember y Storm.

Uso: python3 tools/make_glint_styles.py [carpeta-de-vista-previa]   (requiere Pillow)

Estilo "barrido brillante" de los packs de PvP: una banda de luz suave, de un solo color muy saturado, con un núcleo
más claro, que pasa por la armadura y el arma dejando huecos oscuros entre pasada y pasada. Encima, en algunos efectos,
un detalle propio (flores de cerezo, estrellas, escarcha, chispas, un rayo) que solo se ve donde pasa la luz.

Cada efecto es un paquete en src/main/resources/resourcepacks/glint_<nombre> que reemplaza enchanted_glint_item.png y
enchanted_glint_armor.png. El brillo de Minecraft se SUMA a la imagen del objeto: el negro no se ve y los colores
claros brillan. Las texturas se repiten sin cortes. Hacia dónde se mueve cada una está en GlintStyles.java: las bandas
se dibujan horizontales y el movimiento las hace subir, bajar o cruzar.
"""
import json
import math
import random
import sys
from pathlib import Path
from PIL import Image, ImageChops, ImageDraw, ImageFilter

BASE = Path(__file__).resolve().parent.parent / "src/main/resources/resourcepacks"
SIZE = 128
SS = 4
BIG = SIZE * SS


def periodic_distance(a, b):
    d = abs(a - b) % 1.0
    return min(d, 1.0 - d)


AMBIENT = 0.2


def sweep(color, core, bands, wave=0.0, wave_freq=1, hue_shift=None, ambient=AMBIENT):
    """Bandas de luz horizontales. bands = [(centro 0..1, ancho, fuerza)]. wave ondula la banda a lo ancho.

    ambient: un tinte suave del color en toda la textura, para que entre pasada y pasada el objeto siga viéndose
    encantado de su color (como en los packs de PvP).
    """
    img = Image.new("RGB", (SIZE, SIZE))
    px = img.load()
    for y in range(SIZE):
        for x in range(SIZE):
            u, v = x / SIZE, y / SIZE
            r, g, b = (c * ambient for c in color)
            for center, width, strength in bands:
                c = center + wave * math.sin(2 * math.pi * (u * wave_freq + center))
                d = periodic_distance(v, c)
                body = math.exp(-(d / width) ** 2) * strength
                peak = math.exp(-(d / (width * 0.28)) ** 2) * strength
                base = color if hue_shift is None else hue_shift(u, (v - c) / width)
                for i, (bc, cc) in enumerate(zip(base, core)):
                    value = bc * body + (cc - bc) * peak * 0.85
                    if i == 0:
                        r += value
                    elif i == 1:
                        g += value
                    else:
                        b += value
            px[x, y] = (min(255, int(r)), min(255, int(g)), min(255, int(b)))
    return img


def light_mask(bands, wave=0.0, wave_freq=1):
    """0..1: cuánta luz de las bandas hay en cada punto (para que los detalles solo se vean al pasar la luz)."""
    def at(u, v):
        best = 0.0
        for center, width, strength in bands:
            c = center + wave * math.sin(2 * math.pi * (u * wave_freq + center))
            d = periodic_distance(v, c)
            best = max(best, math.exp(-(d / (width * 1.3)) ** 2) * min(1.0, strength))
        return best
    return at


def wrapped(draw_fn, x, y, r):
    for dx in (-BIG, 0, BIG):
        for dy in (-BIG, 0, BIG):
            if -r <= x + dx <= BIG + r and -r <= y + dy <= BIG + r:
                draw_fn(x + dx, y + dy)


def shrink(image):
    return image.resize((SIZE, SIZE), Image.LANCZOS)


def masked(details, mask_fn, floor=0.0):
    """Atenúa los detalles fuera de la luz de las bandas."""
    m = Image.new("L", (SIZE, SIZE))
    mp = m.load()
    for y in range(SIZE):
        for x in range(SIZE):
            mp[x, y] = int(255 * (floor + (1 - floor) * mask_fn(x / SIZE, y / SIZE)))
    m = m.resize(details.size, Image.BICUBIC)
    black = Image.new("RGB", details.size)
    return Image.composite(details, black, m)


def petal_polygon(cx, cy, angle, length, width, notch=True, steps=28):
    """Pétalo de flor de cerezo: óvalo alargado hacia fuera con una muesca en la punta."""
    shape = []
    ca, sa = math.cos(angle), math.sin(angle)
    for i in range(steps + 1):
        t = i / steps * 2 * math.pi
        along = length * (0.5 - 0.5 * math.cos(t))
        across = width * 0.5 * math.sin(t)
        if notch and abs(t - math.pi) < 0.35:
            along -= length * 0.16 * (1 - abs(t - math.pi) / 0.35)
        shape.append((cx + along * ca - across * sa, cy + along * sa + across * ca))
    return shape


# ---------------------------------------------------------------- Blossom

BLOSSOM_BANDS = [(0.25, 0.16, 1.0), (0.75, 0.11, 0.7)]


def blossom():
    """Barrido rosa claro que sube y, donde pasa la luz, flores de cerezo que brotan."""
    image = sweep((255, 120, 190), (255, 225, 240), BLOSSOM_BANDS, wave=0.03)
    rnd = random.Random(11)
    flowers = Image.new("RGB", (BIG, BIG))
    d = ImageDraw.Draw(flowers)
    petal, inner, center = (255, 120, 190), (255, 185, 220), (255, 230, 170)
    for k in range(9):
        x = (k + 0.5) * BIG / 9 + rnd.uniform(-4, 4) * SS
        # Las flores van dentro de las bandas: aparecen cuando pasa la luz.
        band = BLOSSOM_BANDS[k % 2]
        y = (band[0] + rnd.uniform(-0.6, 0.6) * band[1]) * BIG
        size = rnd.uniform(7, 10) * SS if k % 2 == 0 else rnd.uniform(5, 7) * SS
        rot = rnd.uniform(0, math.pi)

        def draw(px, py, size=size, rot=rot):
            for i in range(5):
                d.polygon(petal_polygon(px, py, rot + i * 2 * math.pi / 5, size, size * 0.62), fill=petal)
            for i in range(5):
                d.polygon(petal_polygon(px, py, rot + i * 2 * math.pi / 5, size * 0.42, size * 0.3, False), fill=inner)
            cr = size * 0.14
            d.ellipse([px - cr, py - cr, px + cr, py + cr], fill=center)
        wrapped(draw, x, y % BIG, size)
    for _ in range(14):
        x, y = rnd.uniform(0, BIG), rnd.uniform(0, BIG)
        a = rnd.uniform(0, 2 * math.pi)
        length = rnd.uniform(2.5, 4) * SS
        wrapped(lambda px, py: d.polygon(petal_polygon(px, py, a, length, length * 0.6), fill=(255, 170, 215)), x, y, length)
    flowers = masked(flowers, light_mask(BLOSSOM_BANDS, 0.03), floor=0.15)
    return ImageChops.add(image, shrink(flowers))


# ---------------------------------------------------------------- Night

NIGHT_BANDS = [(0.3, 0.18, 1.0), (0.8, 0.11, 0.7)]


def night():
    """Barrido violeta oscuro y limpio, con el borde lila y alguna estrella pequeña."""
    image = sweep((115, 70, 240), (205, 180, 255), NIGHT_BANDS, ambient=0.3)
    rnd = random.Random(23)
    stars = Image.new("RGB", (BIG, BIG))
    d = ImageDraw.Draw(stars)
    for i in range(16):
        x, y = rnd.uniform(0, BIG), rnd.uniform(0, BIG)
        r = (1.2 if i < 5 else rnd.uniform(0.6, 0.9)) * SS
        big = i < 5

        def star(px, py, r=r, big=big):
            d.ellipse([px - r, py - r, px + r, py + r], fill=(240, 235, 255))
            if big:
                for ax, ay in ((1, 0), (0, 1)):
                    d.polygon([(px - ax * r * 4, py - ay * r * 4), (px + ay * r * 0.45, py + ax * r * 0.45),
                               (px + ax * r * 4, py + ay * r * 4), (px - ay * r * 0.45, py - ax * r * 0.45)], fill=(240, 235, 255))
        wrapped(star, x, y, r * 5)
    stars = masked(stars, light_mask(NIGHT_BANDS), floor=0.35)
    return ImageChops.add(image, shrink(stars))


# ---------------------------------------------------------------- Aurora

def aurora():
    """Barrido que cambia de verde a cian y violeta a lo ancho de la banda, ondulado."""
    def hue(u, t):
        # t: posición dentro de la banda (-1..1): verde abajo, cian en medio, violeta arriba.
        if t < 0:
            k = min(1.0, -t)
            return tuple(a * (1 - k) + b * k for a, b in zip((60, 210, 255), (60, 255, 160)))
        k = min(1.0, t)
        return tuple(a * (1 - k) + b * k for a, b in zip((60, 210, 255), (170, 100, 255)))
    return sweep((60, 210, 255), (200, 255, 240), [(0.3, 0.19, 1.0), (0.78, 0.12, 0.7)], wave=0.05, wave_freq=2, hue_shift=hue)


# ---------------------------------------------------------------- Frost

FROST_BANDS = [(0.28, 0.15, 1.0), (0.72, 0.10, 0.7)]


def frost():
    """Barrido azul hielo con el borde casi blanco y destellos de escarcha."""
    image = sweep((90, 190, 255), (230, 250, 255), FROST_BANDS)
    rnd = random.Random(5)
    ice = Image.new("RGB", (BIG, BIG))
    d = ImageDraw.Draw(ice)
    for _ in range(10):
        x, y = rnd.uniform(0, BIG), rnd.uniform(0, BIG)
        size = rnd.uniform(3, 6) * SS

        def sparkle(px, py, size=size):
            for a in (0, math.pi / 2, math.pi / 4, -math.pi / 4):
                k = 1.0 if a in (0, math.pi / 2) else 0.55
                dx, dy = math.cos(a) * size * k, math.sin(a) * size * k
                d.line([px - dx, py - dy, px + dx, py + dy], fill=(235, 250, 255), width=max(1, int(0.6 * SS)))
        wrapped(sparkle, x, y, size)
    ice = masked(ice, light_mask(FROST_BANDS), floor=0.2)
    return ImageChops.add(image, shrink(ice))


# ---------------------------------------------------------------- Ember

EMBER_BANDS = [(0.3, 0.16, 1.0), (0.75, 0.10, 0.7)]


def ember():
    """Barrido naranja que sube con el borde ondulado como una llama, núcleo amarillo y chispas."""
    image = sweep((255, 95, 25), (255, 225, 120), EMBER_BANDS, wave=0.05, wave_freq=3)
    rnd = random.Random(31)
    sparks = Image.new("RGB", (BIG, BIG))
    d = ImageDraw.Draw(sparks)
    for _ in range(22):
        x, y = rnd.uniform(0, BIG), rnd.uniform(0, BIG)
        length, width = rnd.uniform(2, 4) * SS, rnd.uniform(0.6, 1.0) * SS
        color = rnd.choice([(255, 210, 110), (255, 150, 60), (255, 240, 170)])
        wrapped(lambda px, py: d.ellipse([px - width, py - length, px + width, py + length * 0.4], fill=color), x, y, length)
    sparks = masked(sparks, light_mask(EMBER_BANDS, 0.05, 3), floor=0.25)
    return ImageChops.add(image, shrink(sparks))


# ---------------------------------------------------------------- Storm

STORM_BANDS = [(0.3, 0.15, 1.0), (0.78, 0.09, 0.65)]


def storm():
    """Barrido cian eléctrico con un rayo fino dentro de la luz."""
    image = sweep((40, 170, 255), (190, 240, 255), STORM_BANDS)
    rnd = random.Random(42)
    bolts = Image.new("RGB", (BIG, BIG))
    d = ImageDraw.Draw(bolts)
    for band in STORM_BANDS:
        x = rnd.uniform(0, BIG)
        y = band[0] * BIG
        points = [(x, y)]
        for _ in range(12):
            x += rnd.uniform(8, 13) * SS
            y = band[0] * BIG + rnd.uniform(-1, 1) * band[1] * BIG * 0.8
            points.append((x, y))
        for dx in (-BIG, 0, BIG):
            shifted = [(px + dx, py) for px, py in points]
            d.line(shifted, fill=(210, 245, 255), width=int(0.9 * SS), joint="curve")
    bolts = bolts.filter(ImageFilter.GaussianBlur(0.4 * SS))
    return ImageChops.add(image, shrink(bolts))


STYLES = {"blossom": blossom, "night": night, "aurora": aurora, "frost": frost, "ember": ember, "storm": storm}


def main():
    preview = Path(sys.argv[1]) if len(sys.argv) > 1 else None
    for name, make in STYLES.items():
        image = make().convert("RGBA")
        root = BASE / f"glint_{name}"
        textures = root / "assets/minecraft/textures/misc"
        textures.mkdir(parents=True, exist_ok=True)
        image.save(textures / "enchanted_glint_item.png")
        image.save(textures / "enchanted_glint_armor.png")
        meta = {"pack": {"description": f"FreedomClient enchantment effect: {name}", "pack_format": 75, "min_format": 75, "max_format": 75}}
        (root / "pack.mcmeta").write_text(json.dumps(meta, indent="\t") + "\n")
        # Suavizado como el brillo de Minecraft: el barrido se ve liso sobre la armadura.
        smooth = json.dumps({"texture": {"blur": True}}, indent="\t") + "\n"
        (textures / "enchanted_glint_item.png.mcmeta").write_text(smooth)
        (textures / "enchanted_glint_armor.png.mcmeta").write_text(smooth)
        if preview:
            preview.mkdir(parents=True, exist_ok=True)
            tile = Image.new("RGB", (SIZE * 2, SIZE * 2))
            for tx in range(2):
                for ty in range(2):
                    tile.paste(image.convert("RGB"), (tx * SIZE, ty * SIZE))
            tile.save(preview / f"{name}.png")
    print(f"{len(STYLES)} glint styles written to {BASE}")


if __name__ == "__main__":
    main()
