#!/usr/bin/env python3
"""Regenerates the launcher icons, the TV banner and the pixel icon set.

Usage: gen_resources.py <pixelarticons package dir>
Get the icons with: npm pack pixelarticons@2.4.2 && tar xzf pixelarticons-2.4.2.tgz
"""
import re
import sys
from pathlib import Path

from fontTools.pens.recordingPen import RecordingPen
from fontTools.svgLib.path import parse_path
from PIL import Image, ImageDraw, ImageFilter, ImageFont

ROOT = Path(__file__).resolve().parent.parent
RES = ROOT / "android/app/src/main/res"
LOGO = ROOT / "branding/logo.png"
FONT = RES / "font/vt323.ttf"
DENSITIES = {"mdpi": 1, "hdpi": 1.5, "xhdpi": 2, "xxhdpi": 3, "xxxhdpi": 4}

# app drawable -> pixelarticons name
ICONS = {
    "ic_about_24dp": "info-box", "ic_action_done": "check", "ic_add_24dp": "plus",
    "ic_arrow_back_24dp": "arrow-left", "ic_backup_24dp": "upload", "ic_check_update_24dp": "refresh",
    "ic_cloud_download_24dp": "download", "ic_copy": "copy", "ic_delete_24dp": "trash",
    "ic_description_24dp": "file-text", "ic_edit_24dp": "pencil", "ic_expand_more_24dp": "chevron-down",
    "ic_fab_check": "check", "ic_feedback_24dp": "message", "ic_file_24dp": "file",
    "ic_flash_off_24dp": "zap-off", "ic_flash_on_24dp": "zap", "ic_github_24dp": "github",
    "ic_image_24dp": "image", "ic_lock_24dp": "lock", "ic_logcat_24dp": "article",
    "ic_menu_24dp": "menu", "ic_more_vert_24dp": "more-vertical", "ic_outline_filter_alt_24": "filter",
    "ic_per_apps_24dp": "grid-2x2-2", "ic_play_24dp": "play", "ic_privacy_24dp": "shield",
    "ic_refresh_24dp": "reload", "ic_restore_24dp": "archive", "ic_routing_24dp": "git-branch",
    "ic_save_24dp": "save", "ic_scan_24dp": "scan-barcode", "ic_search_24dp": "search",
    "ic_select_all_24dp": "checkbox-on", "ic_settings_24dp": "settings-cog", "ic_share_24dp": "share",
    "ic_source_code_24dp": "code", "ic_stop_24dp": "stop", "ic_stopwatch_24dp": "speed-fast",
    "ic_subscriptions_24dp": "rss", "ic_telegram_24dp": "send", "ic_translate_24dp": "languages",
    "license_24px": "script", "ic_sound_on_24dp": "volume-3",
    "ic_globe_24dp": "globe", "ic_wifi_24dp": "wifi", "ic_link_24dp": "link",
    "ic_calendar_24dp": "calendar", "ic_database_24dp": "database", "ic_battery_24dp": "battery-full",
}
SHORTCUT_ICONS = {
    "ic_qu_scan_24dp": "scan-barcode", "ic_qu_start_24dp": "play",
    "ic_qu_stop_24dp": "stop", "ic_qu_switch_24dp": "power",
}
CAT = {
    "ic_stat_name": """
..X..........X..
..XX........XX..
..XXX......XXX..
..XXXXXXXXXXXX..
.XXXXXXXXXXXXXX.
.XXXXXXXXXXXXXX.
.XXX.XXXXXX.XXX.
.XX.X.XXXX.X.XX.
.XXXXXXXXXXXXXX.
.XXXXX.XX.XXXXX.
.XXXXXX..XXXXXX.
..XXXXXXXXXXXX..
...XXXXXXXXXX...
""",
    "ic_stat_proxy": """
..X..........X..
..XX........XX..
..XXX......XXX..
..XXXXXXXXXXXX..
.XXXXXXXXXXXXXX.
.XXX..XXXX..XXX.
.XXX..XXXX..XXX.
.XXX..XXXX..XXX.
.XXXXXXXXXXXXXX.
.XXXXX.XX.XXXXX.
.XXXXXX..XXXXXX.
..XXXXXXXXXXXX..
...XXXXXXXXXX...
""",
    "ic_stat_direct": """
..X..........X..
..XX........XX..
..X.X......X.X..
..X..XXXXXX..X..
.X............X.
.X..XX....XX..X.
.X..XX....XX..X.
.X..XX....XX..X.
.X............X.
.X....X..X....X.
.X.....XX.....X.
..X..........X..
...XXXXXXXXXX...
""",
}


def vector(paths, viewport=24, size=24, fill="#FF000000", extra=""):
    body = "".join(
        f'    <path\n        android:fillColor="{color or fill}"\n'
        + ('        android:fillType="evenOdd"\n' if odd else "")
        + f'        android:pathData="{d}" />\n'
        for d, color, odd in paths
    )
    return (
        '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
        f'    android:width="{size}dp"\n    android:height="{size}dp"\n'
        f'    android:viewportWidth="{viewport}"\n    android:viewportHeight="{viewport}">\n{extra}{body}</vector>\n'
    )


def outlines(cells, cell=1.0, dx=0.0, dy=0.0):
    """One path per edge-connected block of cells, drawn as its outline.

    Squares that share edges or corners within one path lose parts on some Android versions when the
    icon is scaled by a fraction, so blocks that only touch at a corner get paths of their own.
    """
    left, paths = set(cells), []
    while left:
        start = min(left, key=lambda c: (c[1], c[0]))
        block, todo = {start}, [start]
        left.discard(start)
        while todo:
            x, y = todo.pop()
            for n in ((x + 1, y), (x - 1, y), (x, y + 1), (x, y - 1)):
                if n in left:
                    left.discard(n)
                    block.add(n)
                    todo.append(n)
        # Directed border edges with the block on the right; holes come out the other way around.
        edges = {}
        for x, y in block:
            for outside, a, b in (
                ((x, y - 1), (x, y), (x + 1, y)),
                ((x + 1, y), (x + 1, y), (x + 1, y + 1)),
                ((x, y + 1), (x + 1, y + 1), (x, y + 1)),
                ((x - 1, y), (x, y + 1), (x, y)),
            ):
                if outside not in block:
                    edges.setdefault(a, []).append(b)
        d = ""
        while edges:
            first = at = min(edges)
            loop, heading = [], None
            while True:
                options = edges[at]
                # Where two corners meet, turn right, so that each loop stays around its own area.
                right = heading and (at[0] - heading[1], at[1] + heading[0])
                to = right if right in options else options[0]
                options.remove(to)
                if not options:
                    del edges[at]
                step = (to[0] - at[0], to[1] - at[1])
                if step != heading:
                    loop.append(at)
                at, heading = to, step
                if at == first:
                    break
            d += "M" + "L".join(f"{dx + x * cell:g},{dy + y * cell:g}" for x, y in loop) + "z"
        paths.append(d)
    return paths


def svg_cells(package, name, grid=24):
    """The filled cells of a pixel icon, whose shapes all lie on the unit grid."""
    cells = set()
    for d, _, odd in svg_paths(package, name):
        pen = RecordingPen()
        parse_path(d, pen)
        loops = []
        for op, args in pen.value:
            if op == "moveTo":
                loops.append([args[0]])
            elif op == "lineTo":
                loops[-1].append(args[0])
            elif op not in ("closePath", "endPath"):
                raise SystemExit(f"{name}.svg has curves")
        for point in (p for loop in loops for p in loop):
            if any(abs(v - round(v)) > 1e-6 for v in point):
                raise SystemExit(f"{name}.svg is off the grid at {point}")
        for y in range(grid):
            for x in range(grid):
                winding = 0
                for loop in loops:
                    for (x1, y1), (x2, y2) in zip(loop, loop[1:] + loop[:1]):
                        if x1 != x2 and y1 != y2:
                            raise SystemExit(f"{name}.svg has slanted lines")
                        if x1 > x and min(y1, y2) <= y < max(y1, y2):
                            winding += 1 if y2 > y1 else -1
                if winding % 2 if odd else winding:
                    cells.add((x, y))
    return cells


def svg_paths(package, name):
    svg = (package / f"svg/{name}.svg").read_text()
    unknown = set(re.findall(r"<(\w+)", svg)) - {"svg", "path", "g"}
    if unknown or "transform" in svg:
        raise SystemExit(f"{name}.svg uses unsupported features: {unknown}")
    return [
        (re.search(r'\sd="([^"]+)"', tag).group(1), None, "evenodd" in tag)
        for tag in re.findall(r"<path[^>]*>", svg)
    ]


def cat_cells(rows):
    return {(x, y) for y, row in enumerate(rows.strip().split("\n")) for x, c in enumerate(row) if c == "X"}


def muted_speaker(package):
    """The volume icon with a cross; the package's own one is off the grid."""
    cells = {(x - 4, y) for x, y in svg_cells(package, "volume")}
    for i in range(4):
        for x in (14 + 2 * i, 20 - 2 * i):
            cells |= {(x + dx, 8 + 2 * i + dy) for dx in (0, 1) for dy in (0, 1)}
    return cells


def write_icons(package):
    icons = {target: svg_cells(package, source) for target, source in ICONS.items()}
    icons["ic_sound_off_24dp"] = muted_speaker(package)
    for target, cells in icons.items():
        paths = [(d, None, False) for d in outlines(cells)]
        (RES / f"drawable/{target}.xml").write_text(vector(paths))
        night = RES / f"drawable-night/{target}.xml"
        if night.exists():
            night.write_text(vector(paths, fill="#FFFFFFFF"))
    (RES / "drawable/ic_tv_arrow_back_24dp.xml").write_text(vector([(d, None, False) for d in outlines(svg_cells(package, "arrow-left"))]))
    for target, source in SHORTCUT_ICONS.items():
        shifted = "".join(
            f'    <group\n        android:translateX="12"\n        android:translateY="12">\n'
            f'        <path\n            android:fillColor="#FF3B2A4A"\n            android:pathData="{d}" />\n    </group>\n'
            for d in outlines(svg_cells(package, source))
        )
        plate = vector([("M8,0h32v4h4v4h4v32h-4v4h-4v4h-32v-4h-4v-4h-4v-32h4v-4h4z", "#FFFFD34D", False)], 48, 48)
        (RES / f"drawable/{target}.xml").write_text(plate.replace("</vector>", shifted + "</vector>"))
    for target, rows in CAT.items():
        for old in RES.glob(f"drawable-*dpi/{target}.png"):
            old.unlink()
        for old in RES.glob("drawable-*dpi/ic_stat_name_black.png"):
            old.unlink()
        path = [(d, None, False) for d in outlines(cat_cells(rows), 1.375, 1, 3)]
        (RES / f"drawable/{target}.xml").write_text(vector(path, fill="#FFFFFFFF"))
    mono = [(d, None, False) for d in outlines(cat_cells(CAT["ic_stat_name"]), 3.6, 25.2, 30.6)]
    (RES / "drawable/ic_launcher_monochrome.xml").write_text(vector(mono, 108, 108))


def adaptive_layers(logo, size=432, art=316):
    """Full-bleed icon: the logo in the visible area, its own blurred colours around it."""
    back = logo.resize((size, size), Image.LANCZOS).filter(ImageFilter.GaussianBlur(size / 9))
    small = logo.resize((art, art), Image.LANCZOS)
    mask = Image.new("L", (art, art), 0)
    edge = 14
    ImageDraw.Draw(mask).rectangle((edge, edge, art - edge, art - edge), fill=255)
    mask = mask.filter(ImageFilter.GaussianBlur(edge / 2))
    front = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    at = (size - art) // 2
    small.putalpha(mask)
    front.paste(small, (at, at))
    return back.convert("RGB"), front


def rounded(image, size, circle=False):
    big = image.resize((size * 4, size * 4), Image.LANCZOS).convert("RGBA")
    mask = Image.new("L", big.size, 0)
    draw = ImageDraw.Draw(mask)
    box = (0, 0, size * 4 - 1, size * 4 - 1)
    draw.ellipse(box, fill=255) if circle else draw.rounded_rectangle(box, size * 4 // 5, fill=255)
    big.putalpha(mask)
    return big.resize((size, size), Image.LANCZOS)


def write_launcher():
    logo = Image.open(LOGO).convert("RGB")
    back, front = adaptive_layers(logo)
    composed = back.convert("RGBA")
    composed.alpha_composite(front)
    visible = composed.crop((72, 72, 360, 360))
    for name, scale in DENSITIES.items():
        folder = RES / f"mipmap-{name}"
        for old in folder.glob("ic_launcher*.png"):
            old.unlink()
        layer = int(108 * scale)
        back.resize((layer, layer), Image.LANCZOS).save(folder / "ic_launcher_background.webp", quality=90)
        front.resize((layer, layer), Image.LANCZOS).save(folder / "ic_launcher_foreground.webp", quality=92)
        rounded(visible, int(48 * scale)).save(folder / "ic_launcher.webp", quality=95)
        rounded(visible, int(48 * scale), circle=True).save(folder / "ic_launcher_round.webp", quality=95)
    out = RES / "drawable-nodpi"
    out.mkdir(exist_ok=True)
    logo.resize((512, 512), Image.LANCZOS).save(out / "neko_logo.webp", quality=90)

    # Android TV banner, 320x180 at xhdpi
    banner = Image.new("RGB", (640, 360), "#1E2558")
    banner.paste(logo.resize((280, 280), Image.LANCZOS), (30, 40))
    draw = ImageDraw.Draw(banner)
    draw.rectangle((30, 40, 309, 319), outline="#FFD34D", width=8)
    big = ImageFont.truetype(str(FONT), 104)
    for text, y, color in (("NEKO", 78, "#FFD34D"), ("V2RAY", 172, "#FFF7E3")):
        draw.text((347, y + 6), text, font=big, fill="#12163A")
        draw.text((341, y), text, font=big, fill=color)
    draw.rectangle((0, 0, 639, 359), outline="#FFD34D", width=8)
    for old in RES.glob("mipmap-xhdpi/ic_banner*.png"):
        old.unlink()
    banner.save(RES / "mipmap-xhdpi/ic_banner.png")


if __name__ == "__main__":
    if len(sys.argv) != 2:
        raise SystemExit(__doc__)
    write_icons(Path(sys.argv[1]))
    write_launcher()
