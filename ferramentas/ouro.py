#!/usr/bin/env python3
"""Desenha o ouro da BIGorna: os veios do fundo dos ecrãs e o ícone da app.

Corre-se à mão quando se quer mudar o desenho (precisa de numpy e Pillow); o resultado fica guardado no repositório:
  static/estilo.css          os veios, como máscara, entre as marcas «veios» (telemóvel e computador)
  static/icone.svg e .png    ícone do site
  android/app/src/main/res   ícone (fundo, bigorna e arranque) e veios (drawable/veios.xml)
O desenho é sempre o mesmo: os números ao acaso partem de sementes fixas.
"""
import math
import random
import re
from pathlib import Path
from urllib.parse import quote

import numpy as np
from PIL import Image, ImageChops, ImageDraw, ImageFilter

RAIZ = Path(__file__).resolve().parent.parent
RES = RAIZ / "android/app/src/main/res"
SIMBOLO = re.search(r'CAMINHO_BIGORNA =\s*"([^"]+)"', (RAIZ / "android/app/src/main/java/pt/bigorna/app/ui/comp/Icones.kt").read_text()).group(1)
FUNDO = (18, 17, 16)

# ---------- veios ----------


def quebrar(a, b, rugoso, rnd, minimo):
    """Linha partida de a até b, como uma fenda na pedra: cada meio desvia-se ao acaso."""
    d = math.dist(a, b)
    if d < minimo:
        return [a]
    k = rnd.gauss(0, rugoso)
    t = rnd.uniform(.38, .62)
    m = (a[0] + (b[0] - a[0]) * t - (b[1] - a[1]) * k, a[1] + (b[1] - a[1]) * t + (b[0] - a[0]) * k)
    return quebrar(a, m, rugoso * .93, rnd, minimo) + quebrar(m, b, rugoso * .93, rnd, minimo)


def fita(linha, grosso, rnd, pontas=(.3, 0.)):
    """Contorno de um veio: grosso ao meio, com altos e baixos, fino nas pontas."""
    n, larg = len(linha), []
    v = .8
    for i in range(n):
        v = min(1.35, max(.3, v + rnd.gauss(0, .16)))
        t = i / max(1, n - 1)
        larg.append(grosso / 2 * v * (pontas[0] + (1 - pontas[0]) * min(1, t * 5)) * (pontas[1] + (1 - pontas[1]) * min(1, (1 - t) * 3)))
    um, dois = [], []
    for i, (x, y) in enumerate(linha):
        (ax, ay), (bx, by) = linha[max(0, i - 1)], linha[min(n - 1, i + 1)]
        c = math.hypot(bx - ax, by - ay) or 1
        nx, ny = -(by - ay) / c * larg[i], (bx - ax) / c * larg[i]
        um.append((x + nx, y + ny))
        dois.append((x - nx, y - ny))
    return um + dois[::-1]


def veio(pontos, grosso, semente, ramos=0, minimo=7., rugoso=.11, compr=.3):
    """Um veio que passa pelos [pontos], com [ramos] mais finos a sair dele. Devolve polígonos."""
    rnd = random.Random(semente)
    linha = []
    for a, b in zip(pontos, pontos[1:]):
        linha += quebrar(a, b, rugoso, rnd, minimo)
    linha.append(pontos[-1])
    formas = [fita(linha, grosso, rnd)]
    total = math.dist(pontos[0], pontos[-1])
    for r in range(ramos):
        i = int(len(linha) * (r + rnd.uniform(.25, .75)) / ramos)
        i = min(max(i, 1), len(linha) - 4)
        (ax, ay), (bx, by) = linha[i], linha[min(len(linha) - 1, i + 3)]
        ang = math.atan2(by - ay, bx - ax) + rnd.choice((-1, 1)) * rnd.uniform(.35, .75)
        c = total * compr * rnd.uniform(.5, 1.1)
        fim = (ax + math.cos(ang) * c, ay + math.sin(ang) * c)
        formas.append(fita(quebrar((ax, ay), fim, rugoso, rnd, minimo) + [fim], grosso * .55, rnd, (1., 0.)))
    return formas


def caminho(formas, casas=1):
    def n(v):
        return f"{v:.{casas}f}".rstrip("0").rstrip(".") if casas else str(round(v))
    return "".join("M" + "L".join(f"{n(x)} {n(y)}" for x, y in f) + "Z" for f in formas)


# telemóvel (400 × 860) e computador (1440 × 900)
# No telemóvel descem pela margem direita e só atravessam o ecrã em baixo, para não passarem por trás dos títulos.
ALTO = (400, 860, [
    *veio([(404, 78), (378, 300), (322, 470), (196, 640), (70, 864)], 2., 5, ramos=4, minimo=9, compr=.2, rugoso=.08),
    *veio([(404, 640), (300, 708), (226, 864)], 1.3, 21, ramos=2, minimo=9, compr=.3, rugoso=.09),
    *veio([(-4, 520), (52, 610), (18, 760), (-4, 800)], 1.1, 8, ramos=1, minimo=9, compr=.3, rugoso=.09),
])
LARGO = (1440, 900, [
    *veio([(1444, 60), (1270, 300), (1010, 520), (700, 700), (520, 904)], 2.6, 5, ramos=5, minimo=14, compr=.18, rugoso=.09),
    *veio([(1444, 640), (1240, 740), (1080, 904)], 1.7, 21, ramos=2, minimo=14, compr=.3, rugoso=.09),
    *veio([(260, 420), (330, 610), (290, 760), (360, 904)], 1.7, 8, ramos=2, minimo=14, compr=.3, rugoso=.09),
])


def css_veios():
    def url(d):
        w, h, formas = d
        svg = f"<svg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 {w} {h}' preserveAspectRatio='xMidYMid slice'><path d='{caminho(formas)}'/></svg>"
        return 'url("data:image/svg+xml,' + quote(svg, safe=" ='/:-.") + '")'
    f = RAIZ / "static/estilo.css"
    s = f.read_text()
    novo = f"/* veios (ferramentas/ouro.py) */\n:root{{--veios:{url(ALTO)}}}\n@media(min-width:900px){{:root{{--veios:{url(LARGO)}}}}}\n/* fim dos veios */"
    s, n = re.subn(r"/\* veios \(ferramentas/ouro\.py\) \*/.*?/\* fim dos veios \*/", lambda _: novo, s, flags=re.S)
    assert n == 1, "faltam as marcas dos veios em static/estilo.css"
    f.write_text(s)


PARAGENS = ((0., "8A6400"), (.22, "D9A834"), (.36, "FFE9A8"), (.5, "C98A00"), (.68, "F3CF6B"), (.84, "9A6A08"), (1., "E4B441"))


def android_veios():
    w, h, formas = ALTO
    paragens = "\n".join(f'                <item android:offset="{o:g}" android:color="#{c}" />' for o, c in PARAGENS)
    (RES / "drawable/veios.xml").write_text(f'''<?xml version="1.0" encoding="utf-8"?>
<!-- Veios de ouro do fundo dos ecrãs. Gerado por ferramentas/ouro.py (o mesmo desenho do site). -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:aapt="http://schemas.android.com/aapt"
    android:width="{w}dp"
    android:height="{h}dp"
    android:viewportWidth="{w}"
    android:viewportHeight="{h}">
    <path android:pathData="{caminho(formas)}">
        <aapt:attr name="android:fillColor">
            <gradient android:type="linear" android:startX="0" android:startY="0" android:endX="{w}" android:endY="{h}">
{paragens}
            </gradient>
        </aapt:attr>
    </path>
</vector>
''')


# ---------- ícone ----------

def poligonos(d):
    return [[tuple(map(float, p.split())) for p in re.split(r"\s*L\s*", m.strip(" MZ"))] for m in re.findall(r"M[^Z]+Z", d)]


def mascara(formas, lado, transf, extra=4):
    """Máscara (L) das formas, com as de dentro a furar as de fora."""
    k = lado * extra
    im = Image.new("1", (k, k))
    for f in formas:
        uma = Image.new("1", (k, k))
        ImageDraw.Draw(uma).polygon([tuple(v * k for v in transf(x, y)) for x, y in f], fill=1)
        im = ImageChops.logical_xor(im, uma)
    return im.convert("L").resize((lado, lado), Image.LANCZOS)


def mascara_soma(formas, lado, transf, extra=4):
    k = lado * extra
    im = Image.new("L", (k, k))
    d = ImageDraw.Draw(im)
    for f in formas:
        d.polygon([tuple(v * k for v in transf(x, y)) for x, y in f], fill=255)
    return im.resize((lado, lado), Image.LANCZOS)


def num(im):
    return np.asarray(im, dtype=np.float32) / 255


def rampa(t):
    """Ouro: t (0 a 1) → cor, pelas PARAGENS."""
    o = [p for p, _ in PARAGENS]
    cs = np.array([[int(c[i:i + 2], 16) for i in (0, 2, 4)] for _, c in PARAGENS], dtype=np.float32)
    return np.stack([np.interp(t, o, cs[:, i]) for i in range(3)], -1)


def nuvens(lado, celulas, semente):
    g = np.random.default_rng(semente).random((celulas, celulas), dtype=np.float32)
    return num(Image.fromarray((g * 255).astype(np.uint8)).resize((lado, lado), Image.BICUBIC))


VEIOS_ICONE = [
    *veio([(1.02, .02), (.84, .24), (.5, .66), (.2, 1.02)], .0085, 12, ramos=3, minimo=.02, compr=.3, rugoso=.085),
    *veio([(1.02, .7), (.74, .82), (.56, 1.02)], .0062, 33, ramos=1, minimo=.02, compr=.35, rugoso=.085),
    *veio([(.4, -.02), (.2, .15), (-.02, .24)], .0062, 17, ramos=1, minimo=.02, compr=.4, rugoso=.085),
]


def fundo_icone(lado):
    """Pedra preta com o grão da app, um pouco de luz e os veios."""
    y, x = np.mgrid[0:lado, 0:lado].astype(np.float32) / lado
    luz = np.exp(-((x - .86) ** 2 + (y - .2) ** 2) / .1) * 34
    manchas = (nuvens(lado, 7, 3) * .6 + nuvens(lado, 17, 4) * .4 - .5) * 20
    grao = (np.random.default_rng(9).random((lado, lado), dtype=np.float32) - .3) * 11
    im = np.array(FUNDO, dtype=np.float32) + (luz + manchas + grao)[..., None]
    m = mascara_soma(VEIOS_ICONE, lado, lambda a, b: (a, b))
    halo = num(m.filter(ImageFilter.GaussianBlur(lado / 45)))
    im = im + halo[..., None] * np.array([120, 84, 26], dtype=np.float32) * .3
    t = (np.sin((x * 2.3 - y * 3.1 + nuvens(lado, 9, 6) * .9) * 4.2) + 1) / 2
    a = num(m)[..., None]
    return Image.fromarray(np.clip(im * (1 - a) + rampa(t) * a, 0, 255).astype(np.uint8))


def bigorna(lado, escala):
    """A bigorna em ouro, com relevo. [escala]: parte do lado ocupada pela caixa de 64 do símbolo."""
    m = mascara(poligonos(SIMBOLO), lado, lambda a, b: ((a - 32) / 64 * escala + .5, (b - 24.55) / 64 * escala + .5))
    a = num(m)
    y, x = np.mgrid[0:lado, 0:lado].astype(np.float32) / lado
    u = (x - .5) / escala + .5
    v = (y - .5) / escala * 1.35 + .5
    t = np.clip(v * .8 + u * .2 + (nuvens(lado, 5, 2) - .5) * .05, 0, 1)
    cor = np.stack([np.interp(t, (0, .2, .4, .52, .68, .85, 1), c) for c in zip((255, 240, 190), (247, 210, 110), (222, 166, 46), (255, 232, 158), (226, 172, 56), (176, 118, 16), (122, 82, 6))], -1)
    # relevo: luz de cima e da esquerda nas bordas
    alto = num(m.filter(ImageFilter.GaussianBlur(lado * escala / 95)))
    gy, gx = np.gradient(alto)
    rel = np.clip((gy * .8 + gx * .6) * lado * escala / 60, -1, 1)[..., None]
    cor = np.where(rel > 0, cor + (255 - cor) * rel * .75, cor * (1 + rel * .62))
    return Image.fromarray(np.dstack([np.clip(cor, 0, 255), a * 255]).astype(np.uint8), "RGBA")


def sombra(simb, lado, raio=.018, forca=.8):
    a = simb.getchannel("A").filter(ImageFilter.GaussianBlur(lado * raio)).point(lambda v: int(min(255, v * 1.25) * forca))
    im = Image.new("RGBA", simb.size, (0, 0, 0, 0))
    im.putalpha(ImageChops.offset(a, 0, round(lado * .008)))
    return Image.alpha_composite(im, simb)


def icone(lado, escala):
    im = fundo_icone(lado).convert("RGBA")
    return Image.alpha_composite(im, sombra(bigorna(lado, escala), lado)).convert("RGB")


def svg_icone():
    def paragens(cs):
        return "".join(f'<stop offset="{o:g}" stop-color="#{c}"/>' for o, c in cs)
    veios = caminho([[(x * 64, y * 64) for x, y in f] for f in VEIOS_ICONE], 2)
    ouro = ((0, "FFF0BE"), (.2, "F7D26E"), (.4, "DEA62E"), (.52, "FFE89E"), (.68, "E2AC38"), (.85, "B07610"), (1, "7A5206"))
    (RAIZ / "static/icone.svg").write_text(
        '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 64 64"><defs>'
        f'<linearGradient id="o" x1=".35" y1="0" x2=".5" y2="1">{paragens(ouro)}</linearGradient>'
        f'<linearGradient id="v" x1="0" y1="0" x2="1" y2="1">{paragens(PARAGENS)}</linearGradient>'
        '<clipPath id="c"><rect width="64" height="64" rx="14"/></clipPath></defs>'
        '<g clip-path="url(#c)"><rect width="64" height="64" fill="#121110"/>'
        f'<path fill="url(#v)" d="{veios}"/></g>'
        f'<path transform="translate(32 32) scale(.8) translate(-32 -24.55)" fill="url(#o)" stroke="#121110" stroke-width="1.6" paint-order="stroke" fill-rule="evenodd" d="{SIMBOLO}"/></svg>\n')


def gravar_icones():
    grande = icone(1024, .8)
    for n in (180, 192, 512):
        grande.resize((n, n), Image.LANCZOS).save(RAIZ / f"static/icone-{n}.png", optimize=True)
    svg_icone()
    # Ícone adaptativo: 108 dp por camada; a bigorna cabe na zona segura de 66 dp (64 × 0,9 = 57,6 dp de largura).
    fundo, simb = fundo_icone(1296), sombra(bigorna(1296, .9 * 64 / 108), 1296, .012)
    for dens, n in (("xhdpi", 216), ("xxhdpi", 324), ("xxxhdpi", 432)):
        pasta = RES / f"mipmap-{dens}"
        pasta.mkdir(exist_ok=True)
        fundo.resize((n, n), Image.LANCZOS).save(pasta / "ic_launcher_background.webp", quality=92, method=6)
        simb.resize((n, n), Image.LANCZOS).save(pasta / "ic_launcher_foreground.webp", quality=92, method=6)
    # Ecrã de arranque: a mesma bigorna, maior (288 dp).
    pasta = RES / "drawable-xxhdpi"
    pasta.mkdir(exist_ok=True)
    bigorna(864, .9 * 64 / 108).save(pasta / "arranque.webp", quality=92, method=6)


if __name__ == "__main__":
    css_veios()
    android_veios()
    gravar_icones()
