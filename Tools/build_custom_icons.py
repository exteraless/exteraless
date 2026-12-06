#!/usr/bin/env python3
import argparse
import math
import os
import xml.etree.ElementTree as ET

import pathops
from fontTools.pens.svgPathPen import SVGPathPen
from fontTools.svgLib.path import parse_path

STROKE = 1.5
SLASH_GAP = 1.25
SLASH = ((3.25, 3.25), (20.75, 20.75))
BADGE_GAP = 1.25
ROUNDING = 0.6
MIN_FRAGMENT = 5.5
RING_DASHES = 12
RING_DASH = 2.0

FRAME = "M6.5 2 L17.5 2 A4.5 4.5 0 0 1 22 6.5 L22 17.5 A4.5 4.5 0 0 1 17.5 22 L6.5 22 A4.5 4.5 0 0 1 2 17.5 L2 6.5 A4.5 4.5 0 0 1 6.5 2 Z"

GLYPHS = {
    "1": (1.75, ["M0 10.35 L1.75 9 L1.75 15"]),
    "2": (3.6, ["M0 10.6 C0 9.65 0.8 9 1.75 9 C2.7 9 3.5 9.6 3.5 10.55 C3.5 11.55 2.7 12.25 1.6 13.15 L0 15 L3.6 15"]),
    "D": (3.75, ["M0 9 L0 15 L1.2 15 C2.9 15 3.75 13.8 3.75 12 C3.75 10.2 2.9 9 1.2 9 Z"]),
    "W": (4.75, ["M0 9 L1.1 15 L2.375 10.6 L3.65 15 L4.75 9"]),
    "M": (4.6, ["M0 15 L0 9 L2.3 12.6 L4.6 9 L4.6 15"]),
    "H": (3.5, ["M0 9 L0 15", "M3.5 9 L3.5 15", "M0 12 L3.5 12"]),
    "G": (3.75, ["M3.75 10.1 C3.4 9.45 2.7 9 1.9 9 C0.75 9 0 10.25 0 12 C0 13.75 0.75 15 1.9 15 C3 15 3.75 14.25 3.75 13.1 L3.75 12.25 L2.2 12.25"]),
    "I": (0, ["M0 9 L0 15"]),
    "F": (3.0, ["M0 15 L0 9 L3 9", "M0 12 L2.6 12"]),
    "S": (3.4, ["M3.25 10 C3 9.42 2.45 9.1 1.75 9.1 C0.85 9.1 0.2 9.62 0.2 10.38 C0.2 12.2 3.4 11.5 3.4 13.55 C3.4 14.38 2.7 14.9 1.75 14.9 C0.97 14.9 0.3 14.52 0 13.9"]),
}

MEGAPHONE_HORN = "M7.5 9.25 L15.6 5.35 C17.1 4.65 18.25 5.25 18.25 6.9 L18.25 17.1 C18.25 18.75 17.1 19.35 15.6 18.65 L7.5 14.75 Z"
MEGAPHONE_BACK = "M7.5 9.25 L5.75 9.25 C4.508 9.25 3.5 10.258 3.5 11.5 L3.5 12.5 C3.5 13.742 4.508 14.75 5.75 14.75 L7.5 14.75 Z"
MEGAPHONE_HANDLE = "M5.75 14.75 L6.7 18.6 C6.86 19.25 7.38 19.6 7.95 19.6 C8.68 19.6 9.18 18.98 9.02 18.3 L8.25 15.05"
MEGAPHONE_WAVE = "M21 10.25 L21 13.75"


def load_svg(path):
    result = pathops.Path()
    for el in ET.parse(path).getroot().iter():
        if el.tag.split("}")[-1] != "path":
            continue
        part = pathops.Path()
        parse_path(el.attrib["d"], part.getPen())
        if el.attrib.get("fill-rule", "").lower() == "evenodd":
            part.fillType = pathops.FillType.EVEN_ODD
        part.simplify(fix_winding=True)
        result = pathops.op(result, part, pathops.PathOp.UNION)
    return result


def svg_path(d):
    path = pathops.Path()
    parse_path(d, path.getPen())
    return path


def stroked(path, width=STROKE, dashes=None):
    out = pathops.Path(path)
    out.stroke(width, pathops.LineCap.ROUND_CAP, pathops.LineJoin.ROUND_JOIN, 4, dash_array=dashes)
    out.convertConicsToQuads(0.05)
    out.simplify(fix_winding=True)
    return out


def filled(d):
    path = svg_path(d) if isinstance(d, str) else pathops.Path(d)
    path.simplify(fix_winding=True)
    return path


def union(*paths):
    result = pathops.Path()
    for p in paths:
        result = pathops.op(result, p, pathops.PathOp.UNION)
    return result


def difference(a, b):
    return pathops.op(a, b, pathops.PathOp.DIFFERENCE)


def intersection(a, b):
    return pathops.op(a, b, pathops.PathOp.INTERSECTION)


def moved(path, dx, dy):
    return path.transform(1, 0, 0, 1, dx, dy)


def scaled(path, factor, cx, cy):
    return path.transform(factor, 0, 0, factor, cx - 12 * factor, cy - 12 * factor)


def mirrored(path):
    return path.transform(-1, 0, 0, 1, 24, 0)


def rotated_half(path):
    return path.transform(-1, 0, 0, -1, 24, 24)


def circle_path(cx, cy, r):
    return svg_path(f"M{cx + r} {cy} A{r} {r} 0 1 1 {cx - r} {cy} A{r} {r} 0 1 1 {cx + r} {cy} Z")


def disk(cx, cy, r):
    return filled(circle_path(cx, cy, r))


def band(path, width):
    return stroked(path, width)


def rounded(path, r=ROUNDING):
    eroded = difference(path, band(path, r * 2))
    return union(eroded, band(eroded, r * 2))


def outer_fill(path):
    contours = list(path.contours)
    if not contours:
        return pathops.Path()
    orientation = max(contours, key=lambda c: abs(c.area)).clockwise
    result = pathops.Path()
    for contour in contours:
        if contour.clockwise == orientation:
            result = union(result, filled(contour))
    return result


def reach(path, cx, cy):
    best = 0.0
    for _, points in path.segments:
        for point in points:
            if point is not None:
                best = max(best, math.hypot(point[0] - cx, point[1] - cy))
    return best


def drop_fragments(path, zone):
    contours = list(path.contours)
    if not contours:
        return path
    orientation = max(contours, key=lambda c: abs(c.area)).clockwise
    kept = pathops.Path()
    for contour in contours:
        small = contour.clockwise == orientation and abs(contour.area) < MIN_FRAGMENT
        if small and list(intersection(filled(contour), zone).contours):
            continue
        kept.addPath(contour)
    kept.simplify(fix_winding=True)
    return kept


def knockout(base, shape, mark, cx, cy):
    radius = reach(shape, cx, cy)
    trimmed = difference(base, shape)
    near = intersection(trimmed, disk(cx, cy, radius + 3))
    far = difference(trimmed, disk(cx, cy, radius + 2))
    near = intersection(rounded(near), disk(cx, cy, radius + 2))
    cleaned = drop_fragments(union(far, near), disk(cx, cy, radius + 3))
    return union(cleaned, mark)


def with_badge(base, badge, cx=None, cy=None):
    x0, y0, x1, y1 = badge.bounds
    if cx is None:
        cx, cy = (x0 + x1) / 2, (y0 + y1) / 2
    shape = union(outer_fill(badge), band(badge, BADGE_GAP * 2))
    return knockout(base, shape, badge, cx, cy)


def slash_line():
    (x1, y1), (x2, y2) = SLASH
    line = pathops.Path()
    line.moveTo(x1, y1)
    line.lineTo(x2, y2)
    return line


def slashed(base):
    line = slash_line()
    cut = difference(base, stroked(line, STROKE + SLASH_GAP * 2))
    cleaned = drop_fragments(cut, stroked(line, STROKE + SLASH_GAP * 2 + 2.5))
    return union(cleaned, stroked(line))


def megaphone(bold):
    shapes = [svg_path(MEGAPHONE_HORN), svg_path(MEGAPHONE_BACK)]
    outline = union(*(stroked(s) for s in shapes), stroked(svg_path(MEGAPHONE_HANDLE)), stroked(svg_path(MEGAPHONE_WAVE)))
    if not bold:
        return outline
    return union(outline, filled(MEGAPHONE_HORN), filled(MEGAPHONE_BACK))


def quote_mark(x):
    r = 2.75
    cy = 9.0
    head = f"M{x + r} {cy} A{r} {r} 0 1 1 {x - r} {cy} A{r} {r} 0 1 1 {x + r} {cy} Z"
    tail = f"M{x + r} {cy} C{x + r} {cy + 4.1} {x + 0.8} {cy + 7.1} {x - 2.4} {cy + 8.4}"
    return union(stroked(svg_path(head)), stroked(svg_path(tail)), filled(head))


def quote():
    return moved(union(quote_mark(7.0), quote_mark(17.0)), 0, 0.4)


def text(label, cx, cy=12.0, scale=1.0, gap=2.3, width=STROKE):
    widths = [GLYPHS[c][0] for c in label]
    total = sum(widths) + gap * (len(label) - 1)
    x = 0.0
    parts = []
    for c, w in zip(label, widths):
        for d in GLYPHS[c][1]:
            centerline = moved(svg_path(d), x, 0).transform(scale, 0, 0, scale, cx - scale * total / 2, cy - 12 * scale)
            parts.append(stroked(centerline, width))
        x += w + gap
    return union(*parts)


def frame():
    return stroked(svg_path(FRAME))


def frame_label(label, dy=0.0, scale=1.25, gap=2.2):
    return union(frame(), text(label, 12.0, 12.0 + dy, scale, gap))


def dashed_ring(cx=12.0, cy=12.0, r=9.25):
    period = 2 * math.pi * r / RING_DASHES
    return stroked(circle_path(cx, cy, r), dashes=[RING_DASH, period - RING_DASH])


def story(inner):
    return union(dashed_ring(), inner)


def timer_label(label):
    return union(dashed_ring(), text(label, 12.0))


def alarm_label(alarm, label):
    return union(difference(alarm, disk(12, 13, 6.4)), text(label, 12.0, 13.0))


def badge_plus(cx=18.5, cy=18.5, a=2.6):
    return union(stroked(svg_path(f"M{cx} {cy - a} L{cx} {cy + a}")), stroked(svg_path(f"M{cx - a} {cy} L{cx + a} {cy}")))


def badge_minus(cx=18.5, cy=18.5, a=2.75):
    return stroked(svg_path(f"M{cx - a} {cy} L{cx + a} {cy}"))


def badge_clock(cx=18.0, cy=18.0, r=3.5):
    hands = svg_path(f"M{cx} {cy - r * 0.45} L{cx} {cy} L{cx + r * 0.36} {cy + r * 0.28}")
    return union(stroked(circle_path(cx, cy, r)), stroked(hands, 1.2))


def badge_search(cx=18.25, cy=18.25):
    return union(stroked(circle_path(cx - 0.75, cy - 0.75, 2.5)), stroked(svg_path(f"M{cx + 1.1} {cy + 1.1} L{cx + 2.75} {cy + 2.75}")))


def badge_filter(cx=18.25, cy=18.25):
    d = f"M{cx - 3.1} {cy - 2.6} L{cx + 3.1} {cy - 2.6} L{cx + 0.75} {cy + 0.35} L{cx + 0.75} {cy + 2.85} L{cx - 0.75} {cy + 2.1} L{cx - 0.75} {cy + 0.35} Z"
    return union(filled(d), stroked(svg_path(d)))


def badge_letter_a(cx, cy):
    legs = svg_path(f"M{cx - 2.3} {cy + 2.7} L{cx} {cy - 2.7} L{cx + 2.3} {cy + 2.7}")
    bar = svg_path(f"M{cx - 1.6} {cy + 1.15} L{cx + 1.6} {cy + 1.15}")
    return union(stroked(legs, 1.35), stroked(bar, 1.35))


def arrow_in(dx=0.0, dy=0.0):
    parts = [stroked(svg_path(d)) for d in ("M8.25 12 L15.5 12", "M12.75 9.25 L15.5 12 L12.75 14.75")]
    return moved(union(*parts), dx, dy)


def reply_arrow():
    parts = [stroked(svg_path(d)) for d in ("M10 8.75 L7.25 11.5 L10 14.25", "M7.25 11.5 L13 11.5 C15.1 11.5 16.75 13.15 16.75 15.25 L16.75 15.75")]
    return union(*parts)


def translate():
    strokes = [
        "M7.25 2.75 L7.25 4.75",
        "M2.75 5.25 L11.75 5.25",
        "M10 5.25 C9.3 9 6.8 11.9 3 13.4",
        "M5.2 7.6 C6.3 10.1 8.6 12.1 11.75 13.2",
        "M12.75 21 L16.75 11 L20.75 21",
        "M14.1 17.75 L19.4 17.75",
    ]
    return union(*(stroked(svg_path(d)) for d in strokes))


def write(path_obj, out_path):
    pen = SVGPathPen(None)
    path_obj.draw(pen)
    d = pen.getCommands()
    with open(out_path, "w", encoding="utf-8") as f:
        f.write('<svg width="24" height="24" viewBox="0 0 24 24" fill="none" xmlns="http://www.w3.org/2000/svg">\n')
        f.write(f'<path d="{d}" fill="black"/>\n</svg>\n')


def main():
    repo_root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
    parser = argparse.ArgumentParser()
    parser.add_argument("--solar-repo", required=True)
    parser.add_argument("--out", default=os.path.join(repo_root, "Tools", "icons_custom"))
    args = parser.parse_args()
    solar = os.path.join(args.solar_repo, "icons", "SVG")

    def base(rel):
        return load_svg(os.path.join(solar, rel))

    chat = base("Outline/Messages, Conversation/Chat Round.svg")
    tag = base("Outline/Money/Tag.svg")
    user = base("Outline/Users/User Rounded.svg")
    alarm = base("Outline/Time/Alarm Sleep.svg")

    icons = {
        "Star Slash": slashed(base("Outline/Like/Star.svg")),
        "Pin Slash": slashed(base("Outline/Essentional, UI/Pin.svg")),
        "Bolt Slash": slashed(base("Outline/Essentional, UI/Bolt.svg")),
        "Forward Slash": slashed(moved(base("Outline/Arrows Action/Forward.svg"), 0, 1.0)),
        "Microphone Slash": slashed(base("Outline/Video, Audio, Sound/Microphone.svg")),
        "Screencast Slash": slashed(base("Outline/Network, IT, Programming/Screencast.svg")),
        "Bookmark Slash": slashed(base("Outline/School/Bookmark.svg")),
        "Videocamera Slash": slashed(base("Outline/Video, Audio, Sound/Videocamera.svg")),
        "Soundwave Slash": slashed(base("Outline/Video, Audio, Sound/Soundwave.svg")),
        "Tag Slash": slashed(mirrored(tag)),
        "Quote Slash": slashed(quote()),
        "Megaphone": megaphone(False),
        "Megaphone Bold": megaphone(True),
        "Quote": quote(),
        "Translate": translate(),
        "Standard Definition": frame_label("SD"),
        "GIF": frame_label("GIF"),
        "GIF Add": with_badge(union(frame(), text("GIF", 11.25, 11.0, 1.15, 2.2)), badge_plus(19.0, 19.0)),
        "Command Slash": union(frame(), stroked(svg_path("M14.6 7.25 L9.4 16.75"))),
        "Timer 1D": timer_label("1D"),
        "Timer 1W": timer_label("1W"),
        "Timer 1M": timer_label("1M"),
        "Alarm 1H": alarm_label(alarm, "1H"),
        "Alarm 2D": alarm_label(alarm, "2D"),
        "Chat Round Add": with_badge(chat, badge_plus()),
        "Chat Round Remove": with_badge(chat, badge_minus()),
        "Chat Round Line Add": with_badge(base("Outline/Messages, Conversation/Chat Round Line.svg"), badge_plus()),
        "Chat Round Arrow": union(chat, arrow_in(0.25, 0.0)),
        "Chat Round Arrow Bold": difference(base("Bold/Messages, Conversation/Chat Round.svg"), arrow_in(0.25, 0.0)),
        "Tag Add": with_badge(tag, badge_plus()),
        "Tag Filter": with_badge(tag, badge_filter()),
        "Shield Star Add": with_badge(base("Outline/Security/Shield Star.svg"), badge_plus()),
        "Info Circle Add": with_badge(base("Outline/Essentional, UI/Info Circle.svg"), badge_plus()),
        "User Search": with_badge(user, badge_search()),
        "User Online": with_badge(user, disk(18.0, 18.0, 2.75)),
        "Trash Bin Timer": with_badge(scaled(base("Outline/Essentional, UI/Trash Bin Minimalistic.svg"), 0.9, 10.75, 11.0), badge_clock()),
        "Reply Quote": with_badge(base("Bold/Arrows Action/Reply.svg"), scaled(quote(), 0.44, 18.0, 6.0)),
        "Forward Quote": union(moved(base("Outline/Arrows Action/Forward.svg"), 0.5, 1.5), scaled(rotated_half(quote()), 0.44, 6.25, 6.0)),
        "Bolt Auto": with_badge(scaled(base("Outline/Essentional, UI/Bolt.svg"), 0.92, 10.5, 13.0), badge_letter_a(18.5, 5.25)),
        "Eye Bolt": with_badge(base("Outline/Security/Eye.svg"), scaled(base("Bold/Essentional, UI/Bolt.svg"), 0.43, 18.5, 5.75)),
        "Story Add": story(badge_plus(12.0, 12.0, 3.25)),
        "Story Archive": story(stroked(svg_path("M12 8 L12 12 L14.75 13.75"))),
        "Story Saved": story(scaled(base("Bold/Like/Heart.svg"), 0.46, 12.0, 12.2)),
        "Story Reply": story(reply_arrow()),
    }
    os.makedirs(args.out, exist_ok=True)
    for name, path_obj in icons.items():
        write(path_obj, os.path.join(args.out, f"{name}.svg"))
    print(f"Wrote {len(icons)} icons to {args.out}")


if __name__ == "__main__":
    main()
