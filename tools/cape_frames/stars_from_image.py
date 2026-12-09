"""Stars: la capa animada sale de una imagen (stars_source.png, estrellas moradas de trama sobre humo oscuro).

Uso: python3 tools/cape_frames/stars_from_image.py <carpeta>   (requiere Pillow y numpy)
Escribe en la carpeta los fotogramas de la cara de la capa (stars_00.png...), de W x H. Cada estrella se encuentra
sola (zonas de trama: claras y con mucho contraste entre puntos) y parpadea muy despacio a su ritmo, con un tono de
morado un poco más claro y un leve resplandor; la imagen entera se mueve un poco en círculo (un píxel como mucho),
y el bucle no tiene cortes.
"""
import math
import random
import sys
from pathlib import Path

import numpy as np
from PIL import Image, ImageFilter

HERE = Path(__file__).resolve().parent
SOURCE = HERE / "stars_source.png"
W, H = 80, 128
FRAMES = 32
#: Cuánto dura cada fotograma en el juego (StarsCapeCosmetic usa lo mismo).
FRAME_MS = 140
#: Cuánto se mueve la imagen (en píxeles de la imagen original; unos 0,7 de la capa).
DRIFT = 6.0


def star_mask(image):
    """Máscara suave (0 a 1) de las estrellas de trama y el número de estrella de cada píxel (0 si ninguna)."""
    lum = np.asarray(image).astype(np.float32).mean(axis=2)
    mean = np.asarray(Image.fromarray(lum.astype(np.uint8)).filter(ImageFilter.BoxBlur(3))).astype(np.float32)
    square = np.asarray(Image.fromarray(np.clip(lum ** 2 / 64, 0, 255).astype(np.uint8)).filter(ImageFilter.BoxBlur(3))).astype(np.float32) * 64
    contrast = np.sqrt(np.maximum(0, square - mean ** 2))
    hard = Image.fromarray(((contrast > 14) & (mean > 25)).astype(np.uint8) * 255).filter(ImageFilter.MaxFilter(5))
    soft = np.asarray(hard.filter(ImageFilter.GaussianBlur(3))).astype(np.float32) / 255
    # Cada estrella (o grupo de estrellas que se tocan) por separado, en un mapa a 1/4 para ir rápido.
    small = np.asarray(hard.resize((image.width // 4, image.height // 4), Image.BILINEAR)) > 128
    labels = np.zeros(small.shape, np.int32)
    count = 0
    sh, sw = small.shape
    for y in range(sh):
        for x in range(sw):
            if not small[y, x] or labels[y, x]:
                continue
            count += 1
            stack = [(y, x)]
            labels[y, x] = count
            while stack:
                cy, cx = stack.pop()
                for ny, nx in ((cy + 1, cx), (cy - 1, cx), (cy, cx + 1), (cy, cx - 1)):
                    if 0 <= ny < sh and 0 <= nx < sw and small[ny, nx] and not labels[ny, nx]:
                        labels[ny, nx] = count
                        stack.append((ny, nx))
    big = np.asarray(Image.fromarray(labels.astype(np.int32)).resize((image.width, image.height), Image.NEAREST))
    # Los bordes suaves fuera de la máscara pequeña también son de la estrella más cercana: se extiende un poco.
    spread = np.asarray(Image.fromarray(big.astype(np.int32)).filter(ImageFilter.MaxFilter(9)))
    return soft, spread, count


def frames():
    image = Image.open(SOURCE).convert("RGB")
    base = np.asarray(image).astype(np.float32)
    soft, labels, count = star_mask(image)
    glow_spread = np.asarray(Image.fromarray((soft * 255).astype(np.uint8)).filter(ImageFilter.GaussianBlur(9))).astype(np.float32) / 255
    # Cada estrella: cuándo brilla (fase), cuántas veces por vuelta (1 o 2, casi siempre 1) y cuánto.
    r = random.Random(7)
    phase = np.array([0.0] + [r.random() for _ in range(count)], np.float32)
    cycles = np.array([1] + [1 if r.random() < 0.7 else 2 for _ in range(count)], np.float32)
    amount = np.array([0.0] + [0.55 + 0.45 * r.random() for _ in range(count)], np.float32)
    # El trozo de imagen que se usa: de la forma de la cara de la capa, con margen para moverse.
    crop_w = image.width - 2 * DRIFT - 4
    crop_h = crop_w * H / W
    cx, cy = image.width / 2, image.height / 2
    out = []
    for k in range(FRAMES):
        t = k / FRAMES
        wave = 0.5 - 0.5 * np.cos(2 * math.pi * (cycles * t + phase))
        glow = (amount * wave ** 1.6)[labels] * soft
        lit = base * (1 + 0.5 * glow[..., None]) + np.array([14, 6, 26], np.float32) * glow[..., None]
        # Resplandor tenue alrededor de las que más brillan.
        halo = np.asarray(Image.fromarray((np.clip(glow, 0, 1) * 255).astype(np.uint8)).filter(ImageFilter.GaussianBlur(6))).astype(np.float32) / 255
        lit += np.array([30, 14, 52], np.float32) * (halo * (1 - soft) * 0.55)[..., None] * (glow_spread[..., None] > 0.02)
        frame = Image.fromarray(np.clip(lit, 0, 255).astype(np.uint8))
        dx = DRIFT * math.cos(2 * math.pi * t)
        dy = DRIFT * math.sin(2 * math.pi * t)
        box = (cx - crop_w / 2 + dx, cy - crop_h / 2 + dy, cx + crop_w / 2 + dx, cy + crop_h / 2 + dy)
        out.append(frame.resize((W, H), Image.LANCZOS, box=box))
    return out


def main():
    folder = Path(sys.argv[1]) if len(sys.argv) > 1 else HERE / "out"
    folder.mkdir(parents=True, exist_ok=True)
    for i, frame in enumerate(frames()):
        frame.save(folder / f"stars_{i:02d}.png")
    print(f"{FRAMES} frames written to {folder}")


if __name__ == "__main__":
    main()
