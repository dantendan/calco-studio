#!/usr/bin/env python3
"""Genera el icono de Calco Studio con Punto delante de un folio iluminado.

Salida:
  app/src/main/res/mipmap-*/ic_launcher_foreground.png  (capa delantera, 108 dp)
  app/src/main/res/mipmap-*/ic_launcher_background.png  (capa de fondo, 108 dp)
  app/src/main/res/mipmap-*/ic_launcher.png             (icono clásico, 48 dp)
  docs/img/icono.png                                    (512 px para la web)
Uso: python3 herramientas/icono.py
"""
from pathlib import Path
import math
from PIL import Image, ImageDraw, ImageFilter

RAIZ = Path(__file__).resolve().parent.parent
PUNTO = RAIZ / "arte" / "punto" / "idle.png"
RES = RAIZ / "app" / "src" / "main" / "res"
S = 1024  # lienzo de trabajo = 108 dp

NOCHE = (20, 26, 46)
NOCHE2 = (31, 40, 67)
TURQUESA = (46, 196, 182)
CREMA = (244, 236, 220)
NARANJA = (255, 138, 61)


def fondo():
    im = Image.new("RGBA", (S, S), NOCHE + (255,))
    # Resplandor de mesa de luz en el centro.
    glow = Image.new("L", (S, S), 0)
    d = ImageDraw.Draw(glow)
    for i in range(60, 0, -1):
        r = int(S * 0.52 * i / 60)
        d.ellipse([S / 2 - r, S / 2 - r, S / 2 + r, S / 2 + r], fill=int(150 * (1 - i / 60) ** 1.4))
    glow = glow.filter(ImageFilter.GaussianBlur(30))
    capa = Image.new("RGBA", (S, S), TURQUESA + (255,))
    im = Image.composite(capa, im, glow)
    # Viñeta suave en los bordes.
    vin = Image.new("L", (S, S), 0)
    ImageDraw.Draw(vin).ellipse([-S * 0.2, -S * 0.2, S * 1.2, S * 1.2], fill=255)
    vin = vin.filter(ImageFilter.GaussianBlur(80))
    oscuro = Image.new("RGBA", (S, S), NOCHE2 + (255,))
    return Image.composite(im, oscuro, vin)


def folio():
    """Folio claro, algo girado, con un dibujo calcado a trazos."""
    w, h = int(S * 0.38), int(S * 0.48)
    hoja = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    d = ImageDraw.Draw(hoja)
    d.rounded_rectangle([0, 0, w - 1, h - 1], radius=int(S * 0.025), fill=CREMA + (255,))
    # Estrella dibujada a lápiz: medio trazo continuo y medio a trazos (por calcar).
    cx, cy, R, r = w * 0.40, h * 0.42, w * 0.30, w * 0.125
    pts = []
    for k in range(11):
        a = -math.pi / 2 + k * math.pi / 5
        rad = R if k % 2 == 0 else r
        pts.append((cx + rad * math.cos(a), cy + rad * math.sin(a)))
    grosor = int(S * 0.020)
    for i in range(10):
        p, q = pts[i], pts[i + 1]
        if i < 5:
            d.line([p, q], fill=NOCHE + (255,), width=grosor, joint="curve")
        else:
            n = 4
            for j in range(n):
                t0, t1 = j / n, (j + 0.55) / n
                d.line([(p[0] + (q[0] - p[0]) * t0, p[1] + (q[1] - p[1]) * t0),
                        (p[0] + (q[0] - p[0]) * t1, p[1] + (q[1] - p[1]) * t1)],
                       fill=TURQUESA + (255,), width=grosor)
    for p in pts[:6]:
        d.ellipse([p[0] - grosor / 2, p[1] - grosor / 2, p[0] + grosor / 2, p[1] + grosor / 2], fill=NOCHE + (255,))
    # Renglón inferior.
    d.line([w * 0.18, h * 0.86, w * 0.82, h * 0.86], fill=(200, 190, 172, 255), width=int(S * 0.008))
    hoja = hoja.rotate(-9, resample=Image.BICUBIC, expand=True)
    sombra = Image.new("RGBA", hoja.size, (0, 0, 0, 0))
    sombra.putalpha(hoja.getchannel("A").point(lambda v: int(v * 0.45)))
    sombra = sombra.filter(ImageFilter.GaussianBlur(16))
    return hoja, sombra


def lapiz():
    w, h = int(S * 0.06), int(S * 0.30)
    im = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    punta = int(h * 0.2)
    d.rectangle([0, punta, w - 1, h - int(h * 0.12)], fill=NARANJA + (255,))
    d.rectangle([w * 0.33, punta, w * 0.66, h - int(h * 0.12)], fill=(240, 120, 45, 255))
    d.rectangle([0, h - int(h * 0.12), w - 1, h - 1], fill=(230, 120, 140, 255))
    d.rectangle([0, h - int(h * 0.15), w - 1, h - int(h * 0.12)], fill=(200, 200, 210, 255))
    d.polygon([(0, punta), (w - 1, punta), (w / 2, 0)], fill=(238, 205, 160, 255))
    d.polygon([(w * 0.36, punta * 0.28), (w * 0.64, punta * 0.28), (w / 2, 0)], fill=NOCHE + (255,))
    return im.rotate(-35, resample=Image.BICUBIC, expand=True)


def delantera():
    im = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    hoja, sombra = folio()
    ox, oy = int(S * 0.19), int(S * 0.23)
    im.alpha_composite(sombra, (ox + 10, oy + 18))
    im.alpha_composite(hoja, (ox, oy))
    lz = lapiz()
    im.alpha_composite(lz, (int(S * 0.20), int(S * 0.50)))
    # Punto delante, a la derecha, dentro de la zona segura (círculo de 66/108).
    p = Image.open(PUNTO).convert("RGBA")
    alto = int(S * 0.58)
    p = p.resize((int(p.width * alto / p.height), alto), Image.LANCZOS)
    halo = Image.new("RGBA", p.size, (0, 0, 0, 0))
    halo.putalpha(p.getchannel("A").point(lambda v: int(v * 0.55)))
    halo = Image.composite(Image.new("RGBA", p.size, CREMA + (255,)), halo, halo.getchannel("A"))
    halo = halo.filter(ImageFilter.GaussianBlur(14))
    px, py = int(S * 0.40), int(S * 0.20)
    im.alpha_composite(halo, (px, py))
    im.alpha_composite(p, (px, py))
    return im


def guardar(img, ruta, lado):
    ruta.parent.mkdir(parents=True, exist_ok=True)
    img.resize((lado, lado), Image.LANCZOS).save(ruta, optimize=True)


def main():
    fon, dela = fondo(), delantera()
    completo = fon.copy()
    completo.alpha_composite(dela)
    densidades = {"mdpi": 1, "hdpi": 1.5, "xhdpi": 2, "xxhdpi": 3, "xxxhdpi": 4}
    for nombre, f in densidades.items():
        carpeta = RES / f"mipmap-{nombre}"
        guardar(dela, carpeta / "ic_launcher_foreground.png", int(108 * f))
        guardar(fon, carpeta / "ic_launcher_background.png", int(108 * f))
        # Icono clásico: el centro (72 dp de 108) con esquinas redondeadas.
        m = int(S * 18 / 108)
        rec = completo.crop((m, m, S - m, S - m))
        mask = Image.new("L", rec.size, 0)
        ImageDraw.Draw(mask).rounded_rectangle([0, 0, rec.width - 1, rec.height - 1], radius=int(rec.width * 0.22), fill=255)
        rec.putalpha(mask)
        guardar(rec, carpeta / "ic_launcher.png", int(48 * f))
    # Para la web: zona visible típica (máscara circular-cuadrada).
    m = int(S * 12 / 108)
    web = completo.crop((m, m, S - m, S - m))
    mask = Image.new("L", web.size, 0)
    ImageDraw.Draw(mask).rounded_rectangle([0, 0, web.width - 1, web.height - 1], radius=int(web.width * 0.24), fill=255)
    web.putalpha(mask)
    guardar(web, RAIZ / "docs" / "img" / "icono.png", 512)
    print("Icono generado.")


if __name__ == "__main__":
    main()
