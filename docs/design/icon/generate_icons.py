"""
SprintLab launcher icon generator.

Method (referenced from GeFeiSites brand_set approach): author one square SVG master with a
simple, bold monogram on brand color background, then derive all platform PNG sizes locally
via headless Chrome (SVG -> 512px PNG) + Pillow LANCZOS downsampling. No new packages needed.

Usage (from repo root):
    python docs/design/icon/generate_icons.py

Outputs:
- Master SVGs saved beside this script (legacy + adaptive foreground)
- app/src/main/res/mipmap-*/ic_launcher.png, ic_launcher_round.png, ic_launcher_foreground.png
- app/src/main/res/drawable/ic_launcher_monochrome.xml
- app/src/main/res/values/ic_launcher_background.xml
- docs/design/icon/play-store-512.png and preview sheet
"""
import math
import os
import re
import subprocess
from pathlib import Path

from PIL import Image

ROOT = Path(__file__).resolve().parents[3]
RES_DIR = ROOT / 'app' / 'src' / 'main' / 'res'
OUT_DIR = Path(__file__).resolve().parent
CHROME_CANDIDATES = [
    r'C:\Program Files\Google\Chrome\Application\chrome.exe',
    r'C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe',
]

PRIMARY_HEX = '#E34432'
MONO_PATH_RAW = (
    "M 49 16 L 46 26 C 43 23.5 39 22 34.5 22 C 30 22 27.5 23.6 27.5 26 "
    "C 27.5 28.8 30.5 30.2 36 31.8 C 43 34 47.5 37 47 42.5 "
    "C 46.4 48.8 40.5 52.5 32.5 52.5 C 25 52.5 19 50 15.5 45.5 L 20 37.5 "
    "C 23.5 41 27.5 42.8 32.5 42.8 C 37 42.8 39.5 41.4 39.5 38.8 "
    "C 39.5 36 36.5 34.6 31 32.8 C 24 30.4 20 27.2 20.5 21.8 "
    "C 21.2 15.8 26.8 12 34.5 12 C 41 12 46 13.8 49 16 Z"
)


def find_chrome() -> str:
    for candidate in CHROME_CANDIDATES:
        if os.path.isfile(candidate):
            return candidate
    raise RuntimeError('Chrome or Edge executable not found for SVG rasterization')


def transform_adaptive_point(x: float, y: float) -> tuple[float, float]:
    skew_k = math.tan(math.radians(-11))
    x1 = (x - 32.0) + skew_k * (y - 32.0) + 32.0
    y1 = y
    s = 1.24
    return 54.0 + s * (x1 - 32.0), 54.0 + s * (y1 - 32.0)


def legacy_point(x: float, y: float) -> tuple[float, float]:
    skew_k = math.tan(math.radians(-11))
    x1 = (x - 32.0) + skew_k * (y - 32.0) + 32.0
    y1 = y
    s = 1.06
    return 32.0 + s * (x1 - 32.0), 32.0 + s * (y1 - 32.0)


def map_path(transform_fn) -> str:
    tokens = re.findall(r'[MLCZ]|-?\d+(?:\.\d+)?', MONO_PATH_RAW)
    out = []
    i = 0
    while i < len(tokens):
        cmd = tokens[i]
        out.append(cmd)
        i += 1
        if cmd == 'Z':
            continue
        count = 2 if cmd in ('M', 'L') else 6
        for _ in range(count // 2):
            x, y = float(tokens[i]), float(tokens[i + 1])
            tx, ty = transform_fn(x, y)
            out.append(f'{tx:.2f} {ty:.2f}')
            i += 2
    return ' '.join(out)


def adaptive_path_data() -> str:
    return map_path(transform_adaptive_point)


def render_svg_png(svg_inner: str, view_size: int, px_size: int, work_dir: Path, name: str) -> Image.Image:
    chrome = find_chrome()
    svg = (
        f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {view_size} {view_size}" '
        f'width="{px_size}" height="{px_size}">{svg_inner}</svg>'
    )
    html_path = work_dir / f'{name}.html'
    png_path = work_dir / f'{name}.png'
    html_path.write_text(
        f'<!doctype html><html><body style="margin:0;padding:0;width:{px_size}px;height:{px_size}px;'
        f'overflow:hidden;background:transparent">{svg}</body></html>',
        encoding='utf-8',
    )
    profile_dir = work_dir / f'profile_{name}'
    subprocess.run(
        [
            chrome, '--headless', '--disable-gpu', '--no-sandbox', '--hide-scrollbars',
            f'--user-data-dir={profile_dir.as_posix()}',
            '--default-background-color=00000000', '--virtual-time-budget=1500',
            f'--window-size={px_size},{px_size}',
            f'--screenshot={png_path.as_posix()}', 'file:///' + html_path.as_posix(),
        ],
        capture_output=True, timeout=40, check=True,
    )
    im = Image.open(png_path).convert('RGBA')
    im.load()
    return im


def main() -> None:
    import shutil
    tmp_dir = OUT_DIR / '_tmp_render'
    tmp_dir.mkdir(parents=True, exist_ok=True)

    legacy_inner = (
        f'<rect width="64" height="64" rx="13" fill="{PRIMARY_HEX}"/>'
        f'<path d="{map_path(legacy_point)}" fill="#FFFFFF"/>'
    )
    adaptive_d = adaptive_path_data()
    fg_inner = f'<path d="{adaptive_d}" fill="#FFFFFF"/>'

    legacy_master_svg = (
        f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 64 64" width="512" height="512">{legacy_inner}</svg>\n'
    )
    fg_master_svg = (
        f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 108 108" width="432" height="432">{fg_inner}</svg>\n'
    )
    (OUT_DIR / 'icon-master-legacy.svg').write_text(legacy_master_svg, encoding='utf-8')
    (OUT_DIR / 'icon-master-adaptive-foreground.svg').write_text(fg_master_svg, encoding='utf-8')

    legacy_512 = render_svg_png(legacy_inner, 64, 512, tmp_dir, 'legacy_512')
    fg_432 = render_svg_png(fg_inner, 108, 432, tmp_dir, 'fg_432')
    if fg_432.getpixel((0, 0))[3] != 0:
        raise RuntimeError('Adaptive foreground background is not transparent')
    legacy_512.save(OUT_DIR / 'play-store-512.png')

    density_specs = [
        ('mdpi', 48, 108),
        ('hdpi', 72, 162),
        ('xhdpi', 96, 216),
        ('xxhdpi', 144, 324),
        ('xxxhdpi', 192, 432),
    ]
    for density, legacy_px, fg_px in density_specs:
        mdir = RES_DIR / f'mipmap-{density}'
        mdir.mkdir(parents=True, exist_ok=True)
        leg = legacy_512.resize((legacy_px, legacy_px), Image.LANCZOS)
        leg.save(mdir / 'ic_launcher.png')
        leg.save(mdir / 'ic_launcher_round.png')
        fg = fg_432.resize((fg_px, fg_px), Image.LANCZOS)
        fg.save(mdir / 'ic_launcher_foreground.png')

    drawable_dir = RES_DIR / 'drawable'
    drawable_dir.mkdir(parents=True, exist_ok=True)
    mono_xml = (
        '<?xml version="1.0" encoding="utf-8"?>\n'
        '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
        '    android:width="108dp"\n'
        '    android:height="108dp"\n'
        '    android:viewportWidth="108"\n'
        '    android:viewportHeight="108">\n'
        '    <path\n'
        '        android:fillColor="#FF000000"\n'
        f'        android:pathData="{adaptive_d}" />\n'
        '</vector>\n'
    )
    (drawable_dir / 'ic_launcher_monochrome.xml').write_text(mono_xml, encoding='utf-8')

    values_dir = RES_DIR / 'values'
    values_dir.mkdir(parents=True, exist_ok=True)
    (values_dir / 'ic_launcher_background.xml').write_text(
        '<?xml version="1.0" encoding="utf-8"?>\n'
        '<resources>\n'
        f'    <color name="ic_launcher_background">{PRIMARY_HEX}</color>\n'
        '</resources>\n',
        encoding='utf-8',
    )

    adaptive_xml = (
        '<?xml version="1.0" encoding="utf-8"?>\n'
        '<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">\n'
        '    <background android:drawable="@color/ic_launcher_background" />\n'
        '    <foreground android:drawable="@mipmap/ic_launcher_foreground" />\n'
        '    <monochrome android:drawable="@drawable/ic_launcher_monochrome" />\n'
        '</adaptive-icon>\n'
    )
    anydpi = RES_DIR / 'mipmap-anydpi-v26'
    anydpi.mkdir(parents=True, exist_ok=True)
    (anydpi / 'ic_launcher.xml').write_text(adaptive_xml, encoding='utf-8')
    (anydpi / 'ic_launcher_round.xml').write_text(adaptive_xml, encoding='utf-8')

    # Preview sheet: legacy icon, adaptive in squircle and circle masks to verify safe zone
    from PIL import ImageDraw
    sheet = Image.new('RGBA', (820, 300), (240, 239, 236, 255))
    leg192 = legacy_512.resize((192, 192), Image.LANCZOS)
    sheet.paste(leg192, (20, 40), leg192)

    bg_full = Image.new('RGBA', (192, 192), (227, 68, 50, 255))
    fg192 = fg_432.resize((192, 192), Image.LANCZOS)
    comp = bg_full.copy()
    comp.alpha_composite(fg192)

    for idx, shape in enumerate(('circle', 'squircle')):
        mask = Image.new('L', (192, 192), 0)
        draw = ImageDraw.Draw(mask)
        if shape == 'circle':
            draw.ellipse((0, 0, 192, 192), fill=255)
        else:
            draw.rounded_rectangle((0, 0, 192, 192), radius=44, fill=255)
        icon = Image.new('RGBA', (192, 192), (0, 0, 0, 0))
        icon.paste(comp, (0, 0), mask)
        sheet.paste(icon, (260 + idx * 260, 40), icon)

    sheet.save(OUT_DIR / 'icon-preview-sheet.png')
    shutil.rmtree(tmp_dir, ignore_errors=True)
    print('Generated launcher icons and preview sheet OK')


if __name__ == '__main__':
    main()
