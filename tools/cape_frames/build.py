"""Genera las texturas de las capas animadas Chess, Tokyo y Stars (Cosmetics → Capes).

Uso: python3 tools/cape_frames/build.py   (requiere Node, Pillow y numpy)
Chess y Tokyo se dibujan en capes.js (faces.js las saca) y Stars sale de su imagen (stars_from_image.py). Cada
fotograma se guarda con la distribución de una capa de Minecraft multiplicada por 8 (512 x 256), como las demás
capas animadas del cliente: la cara por fuera y por dentro, los cantos del color del borde y los élitros con la misma
cara estirada. Escribe assets/freedomclient/textures/cosmetic/cape_<capa>_<n>.png.
"""
import subprocess
import sys
import tempfile
from pathlib import Path

from PIL import Image

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import stars_from_image  # noqa: E402

OUT = HERE.parent.parent / "src/main/resources/assets/freedomclient/textures/cosmetic"
W, H, S = 80, 128, 8
#: Color de los cantos de cada capa (el mismo que en capes.js).
EDGES = {"chess": (184, 140, 58), "tokyo": (40, 14, 58), "stars": (22, 10, 38)}


def js_faces(name):
    with tempfile.TemporaryDirectory() as folder:
        raw = Path(folder) / f"{name}.raw"
        subprocess.run(["node", str(HERE / "faces.js"), name, str(raw)], check=True)
        data = raw.read_bytes()
    size = W * H * 4
    return [Image.frombytes("RGBA", (W, H), data[i:i + size]) for i in range(0, len(data), size)]


def texture(face, edge):
    """La textura de la capa entera con esa cara."""
    out = Image.new("RGBA", (64 * S, 32 * S), (0, 0, 0, 0))
    edge_fill = Image.new("RGBA", (46 * S, 22 * S), edge + (255,))
    out.paste(edge_fill, (0, 0))
    out.paste(Image.new("RGBA", (22 * S, 5 * S), (0, 0, 0, 0)), (0, 17 * S))
    face = face.convert("RGBA")
    for fx in (1, 12):
        out.paste(face, (fx * S, S))
    wing = face.resize((10 * S, 20 * S), Image.NEAREST)
    for fx in (24, 36):
        out.paste(wing, (fx * S, 2 * S))
    return out


def main():
    OUT.mkdir(parents=True, exist_ok=True)
    capes = {"chess": js_faces("chess"), "tokyo": js_faces("tokyo"), "stars": stars_from_image.frames()}
    for name, faces in capes.items():
        for old in OUT.glob(f"cape_{name}_*.png"):
            old.unlink()
        for i, face in enumerate(faces):
            texture(face, EDGES[name]).save(OUT / f"cape_{name}_{i}.png", optimize=True)
        print(f"cape_{name}: {len(faces)} textures")


if __name__ == "__main__":
    main()
