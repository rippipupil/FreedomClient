"""Genera los efectos de encantamiento con estilo (mod Visuals): Blossom, Night, Aurora, Frost, Ember y Storm.

Uso: python3 tools/make_glint_styles.py [carpeta-de-vista-previa]   (requiere Pillow)

Cada efecto es un paquete en src/main/resources/resourcepacks/glint_<nombre> que reemplaza
enchanted_glint_item.png y enchanted_glint_armor.png. El brillo de Minecraft se SUMA a la imagen del objeto, así que el
negro no se ve y los colores claros brillan: los fondos son casi negros y el dibujo va en colores vivos.
Las texturas se repiten sin cortes (se dibuja todo "dando la vuelta" por los bordes) y se dibujan a 4x para que los
bordes queden suaves. El movimiento de cada efecto (hacia dónde va y a qué velocidad) está en GlintStyles.java.
"""
import json
import math
import random
import sys
from pathlib import Path
from PIL import Image, ImageDraw, ImageFilter

BASE = Path(__file__).resolve().parent.parent / "src/main/resources/resourcepacks"
SIZE = 128
SS = 4  # supermuestreo
BIG = SIZE * SS


def canvas():
    return Image.new("RGB", (BIG, BIG), (0, 0, 0))


def wrapped(draw_fn, x, y, r):
    """Dibuja en (x, y) y en las copias del otro lado de los bordes para que la textura se repita sin cortes."""
    for dx in (-BIG, 0, BIG):
        for dy in (-BIG, 0, BIG):
            if -r <= x + dx <= BIG + r and -r <= y + dy <= BIG + r:
                draw_fn(x + dx, y + dy)


def add(a, b):
    """Suma de colores (como hace el brillo), sin pasarse de 255."""
    from PIL import ImageChops
    return ImageChops.add(a, b)


def glow(layer, radius, strength=1.0):
    blurred = layer.filter(ImageFilter.GaussianBlur(radius * SS))
    if strength != 1.0:
        blurred = blurred.point(lambda v: min(255, int(v * strength)))
    return blurred


def shrink(image):
    return image.resize((SIZE, SIZE), Image.LANCZOS)


def field(fn):
    """Imagen de BIG x BIG a partir de fn(u, v) -> (r, g, b) con u, v en 0..1 (fn debe ser periódica)."""
    img = Image.new("RGB", (SIZE, SIZE))
    px = img.load()
    for y in range(SIZE):
        for x in range(SIZE):
            r, g, b = fn(x / SIZE, y / SIZE)
            px[x, y] = (max(0, min(255, int(r))), max(0, min(255, int(g))), max(0, min(255, int(b))))
    return img.resize((BIG, BIG), Image.BICUBIC)


# ---------------------------------------------------------------- Blossom

def petal_polygon(cx, cy, angle, length, width, notch=True, steps=24):
    """Pétalo de flor de cerezo: un óvalo alargado hacia fuera con una muesca en la punta."""
    points = []
    for i in range(steps + 1):
        t = math.pi * i / steps
        # Del centro (t=0) a la punta y de vuelta: forma de gota.
        r = length * math.sin(t / 2) ** 0.8
        w = width * math.sin(t) * (0.6 + 0.4 * math.sin(t / 2))
        along, across = r, (w if i <= steps // 2 else -w) * 0.5
        points.append((along, across * (1 if i <= steps // 2 else 1)))
    shape = []
    for i in range(steps + 1):
        t = i / steps * 2 * math.pi
        along = length * (0.5 - 0.5 * math.cos(t)) * 0.5 + length * 0.5 * (0.5 - 0.5 * math.cos(t))
        across = width * 0.5 * math.sin(t)
        if notch and abs(t - math.pi) < 0.35:
            along -= length * 0.16 * (1 - abs(t - math.pi) / 0.35)
        ca, sa = math.cos(angle), math.sin(angle)
        shape.append((cx + along * ca - across * sa, cy + along * sa + across * ca))
    return shape


def blossom():
    rnd = random.Random(11)
    # Brillo rosa claro que sube: bandas suaves que la animación mueve hacia arriba.
    base = field(lambda u, v: [c * (0.09 + 0.07 * math.sin(2 * math.pi * (v * 2 + 0.3 * math.sin(2 * math.pi * u)))) for c in (255, 175, 220)])
    flowers = canvas()
    d = ImageDraw.Draw(flowers)

    def flower(cx, cy, size, stage, rot):
        petal = (240, 95, 165)
        inner = (255, 150, 200)
        center = (255, 214, 140)

        def draw(x, y):
            if stage == 0:  # capullo cerrado que brota, con su cáliz verde
                d.polygon(petal_polygon(x, y + size * 0.35, -math.pi / 2, size * 0.9, size * 0.55, False), fill=petal)
                d.polygon(petal_polygon(x, y + size * 0.35, -math.pi / 2, size * 0.55, size * 0.25, False), fill=inner)
                for a in (-0.7, 0.7):
                    d.polygon(petal_polygon(x, y + size * 0.4, -math.pi / 2 + a, size * 0.35, size * 0.2, False), fill=(90, 170, 90))
                return
            spread = 0.7 if stage == 1 else 1.0
            for i in range(5):
                a = rot + i * 2 * math.pi / 5
                d.polygon(petal_polygon(x, y, a, size * spread, size * 0.62 * spread), fill=petal)
            for i in range(5):
                a = rot + i * 2 * math.pi / 5
                d.polygon(petal_polygon(x, y, a, size * 0.42 * spread, size * 0.3 * spread, False), fill=inner)
            cr = size * 0.13
            d.ellipse([x - cr, y - cr, x + cr, y + cr], fill=center)
            for i in range(5):  # estambres
                a = rot + math.pi / 5 + i * 2 * math.pi / 5
                sx, sy = x + math.cos(a) * size * 0.24, y + math.sin(a) * size * 0.24
                sr = size * 0.045
                d.ellipse([sx - sr, sy - sr, sx + sr, sy + sr], fill=center)
        wrapped(draw, cx, cy, size)

    # Columnas de flores que suben: capullos, flores a medio abrir y flores abiertas.
    columns = 4
    for c in range(columns):
        x0 = (c + 0.5) * BIG / columns + rnd.uniform(-6, 6) * SS
        for k in range(3):
            y = BIG - (k + 0.5) * BIG / 3 + rnd.uniform(-5, 5) * SS + (c % 2) * BIG / 6
            x = x0 + math.sin(k * 1.7 + c) * 5 * SS
            stage = (k + c) % 3
            size = (9 if stage == 0 else 11 if stage == 1 else 14) * SS
            flower(x % BIG, y % BIG, size, stage, rnd.uniform(0, math.pi))
    # Pétalos sueltos que suben.
    for _ in range(20):
        x, y = rnd.uniform(0, BIG), rnd.uniform(0, BIG)
        a = rnd.uniform(0, math.pi * 2)
        length = rnd.uniform(3, 4.5) * SS
        wrapped(lambda px, py: d.polygon(petal_polygon(px, py, a, length, length * 0.6), fill=(255, 150, 205)), x, y, length)
    image = add(base, glow(flowers, 2.2, 0.32))
    image = add(image, flowers.point(lambda v: int(v * 0.88)))
    return shrink(image)


# ---------------------------------------------------------------- Night

def night():
    rnd = random.Random(23)
    # Brillo oscuro y limpio: índigo y violeta muy suaves, en ondas diagonales.
    def sky(u, v):
        w = 0.5 + 0.5 * math.sin(2 * math.pi * (u + v) + 1.3 * math.sin(2 * math.pi * v))
        w2 = 0.5 + 0.5 * math.sin(2 * math.pi * (2 * u - v))
        k = 0.30 + 0.42 * w * w + 0.14 * w2
        return (70 * k + 12, 42 * k + 6, 170 * k + 20)
    base = field(sky)
    stars = canvas()
    d = ImageDraw.Draw(stars)
    for i in range(56):
        x, y = rnd.uniform(0, BIG), rnd.uniform(0, BIG)
        big = i < 9
        r = (rnd.uniform(0.7, 1.2) if not big else 1.5) * SS
        color = (235, 225, 255) if rnd.random() < 0.7 else (190, 200, 255)
        def star(px, py, r=r, big=big, color=color):
            d.ellipse([px - r, py - r, px + r, py + r], fill=color)
            if big:  # estrella de cuatro puntas
                for ax, ay in ((1, 0), (0, 1)):
                    d.polygon([(px - ax * r * 5, py - ay * r * 5), (px + ay * r * 0.5, py + ax * r * 0.5),
                               (px + ax * r * 5, py + ay * r * 5), (px - ay * r * 0.5, py - ax * r * 0.5)], fill=color)
        wrapped(star, x, y, r * 6)
    image = add(base, glow(stars, 1.8, 0.7))
    image = add(image, stars)
    return shrink(image)


# ---------------------------------------------------------------- Aurora

def aurora():
    def bands(u, v):
        col = (0, 0, 0)
        out = [0.0, 0.0, 0.0]
        for i, (c, off) in enumerate((((60, 255, 170), 0.0), ((70, 200, 255), 0.33), ((180, 110, 255), 0.66))):
            center = (off + 0.06 * math.sin(2 * math.pi * (u * 2 + i * 0.4)) + 0.04 * math.sin(2 * math.pi * (u + 0.2 * i))) % 1.0
            dv = min(abs(v - center), 1 - abs(v - center))
            k = math.exp(-(dv / 0.07) ** 2) * (0.75 + 0.25 * math.sin(2 * math.pi * (u * 3 + i)))
            for j in range(3):
                out[j] += c[j] * k * 0.8
        return out
    return shrink(field(bands))


# ---------------------------------------------------------------- Frost

def frost():
    rnd = random.Random(5)
    base = field(lambda u, v: [c * (0.06 + 0.06 * (0.5 + 0.5 * math.sin(2 * math.pi * (u - v) * 2))) for c in (170, 220, 255)])
    ice = canvas()
    d = ImageDraw.Draw(ice)
    for _ in range(14):
        x, y = rnd.uniform(0, BIG), rnd.uniform(0, BIG)
        size = rnd.uniform(5, 11) * SS
        color = (200, 240, 255)
        def crystal(px, py, size=size, color=color):
            for k in range(3):
                a = k * math.pi / 3
                dx, dy = math.cos(a) * size, math.sin(a) * size
                d.line([px - dx, py - dy, px + dx, py + dy], fill=color, width=max(1, int(0.7 * SS)))
                for s in (-1, 1):
                    bx, by = px + s * dx * 0.55, py + s * dy * 0.55
                    for t in (-1, 1):
                        b2 = a + t * math.pi / 4
                        d.line([bx, by, bx + s * math.cos(b2) * size * 0.3, by + s * math.sin(b2) * size * 0.3], fill=color, width=max(1, int(0.5 * SS)))
        wrapped(crystal, x, y, size)
    for _ in range(26):
        x, y = rnd.uniform(0, BIG), rnd.uniform(0, BIG)
        r = 0.7 * SS
        wrapped(lambda px, py: d.ellipse([px - r, py - r, px + r, py + r], fill=(235, 250, 255)), x, y, r)
    image = add(base, glow(ice, 1.5, 0.6))
    image = add(image, ice.point(lambda v: int(v * 0.8)))
    return shrink(image)


# ---------------------------------------------------------------- Ember

def ember():
    rnd = random.Random(31)
    base = field(lambda u, v: [c * (0.07 + 0.07 * (0.5 + 0.5 * math.sin(2 * math.pi * (v * 2 + 0.25 * math.sin(2 * math.pi * u * 2))))) for c in (255, 110, 40)])
    sparks = canvas()
    d = ImageDraw.Draw(sparks)
    for _ in range(40):
        x, y = rnd.uniform(0, BIG), rnd.uniform(0, BIG)
        length = rnd.uniform(2.5, 6) * SS
        width = rnd.uniform(0.7, 1.4) * SS
        color = rnd.choice([(255, 200, 90), (255, 140, 50), (255, 90, 40), (255, 230, 150)])
        def spark(px, py, length=length, width=width, color=color):
            d.ellipse([px - width, py - length, px + width, py + length * 0.4], fill=color)
        wrapped(spark, x, y, length)
    image = add(base, glow(sparks, 2.0, 0.8))
    image = add(image, sparks)
    return shrink(image)


# ---------------------------------------------------------------- Storm

def storm():
    rnd = random.Random(42)
    base = field(lambda u, v: [c * (0.05 + 0.05 * (0.5 + 0.5 * math.sin(2 * math.pi * (u + v)))) for c in (80, 160, 255)])
    bolts = canvas()
    d = ImageDraw.Draw(bolts)
    for b in range(5):
        x, y = rnd.uniform(0, BIG), rnd.uniform(0, BIG)
        points = [(x, y)]
        for _ in range(7):
            x += rnd.uniform(5, 10) * SS
            y += rnd.uniform(-7, 7) * SS
            points.append((x, y))
        for dx in (-BIG, 0, BIG):
            for dy in (-BIG, 0, BIG):
                shifted = [(px + dx, py + dy) for px, py in points]
                d.line(shifted, fill=(170, 235, 255), width=int(1.1 * SS), joint="curve")
                # Rama corta.
                mx, my = shifted[3]
                d.line([(mx, my), (mx + 6 * SS, my + 7 * SS)], fill=(130, 200, 255), width=int(0.7 * SS))
    image = add(base, glow(bolts, 2.2, 0.9))
    image = add(image, bolts)
    return shrink(image)


STYLES = {"blossom": blossom, "night": night, "aurora": aurora, "frost": frost, "ember": ember, "storm": storm}


def main():
    preview = Path(sys.argv[1]) if len(sys.argv) > 1 else None
    for name, make in STYLES.items():
        image = make().convert("RGBA")
        root = BASE / f"glint_{name}"
        textures = root / "assets/minecraft/textures/misc"
        textures.mkdir(parents=True, exist_ok=True)
        image.save(textures / "enchanted_glint_item.png")
        # En la armadura el brillo se ve muy grande: un poco más suave para que no tape la armadura.
        image.point(lambda v: int(v * 0.85)).save(textures / "enchanted_glint_armor.png")
        meta = {"pack": {"description": f"FreedomClient enchantment effect: {name}", "pack_format": 75, "min_format": 75, "max_format": 75}}
        (root / "pack.mcmeta").write_text(json.dumps(meta, indent="\t") + "\n")
        # Sin suavizar (el brillo de Minecraft sí se suaviza): las flores, estrellas y rayos se ven nítidos.
        crisp = json.dumps({"texture": {"blur": False}}, indent="\t") + "\n"
        (textures / "enchanted_glint_item.png.mcmeta").write_text(crisp)
        (textures / "enchanted_glint_armor.png.mcmeta").write_text(crisp)
        if preview:
            preview.mkdir(parents=True, exist_ok=True)
            image.resize((SIZE * 3, SIZE * 3), Image.NEAREST).save(preview / f"{name}.png")
    print(f"{len(STYLES)} glint styles written to {BASE}")


if __name__ == "__main__":
    main()
