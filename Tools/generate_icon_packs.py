#!/usr/bin/env python3
"""Generate standalone UI icons and built-in Remix & Solar icon packs directly
from the official upstream open-source repositories:

  - Remix Icon:     https://github.com/Remix-Design/RemixIcon     (Apache-2.0)
  - Solar Icon Set: https://github.com/480-Design/Solar-Icon-Set  (CC-BY-4.0)

Reads declarative mappings from Tools/icon_packs_manifest.json and writes
Android VectorDrawable XML files into TMessagesProj/src/main/res/drawable/.
"""

import argparse
import json
import os
import sys
import xml.etree.ElementTree as ET
from xml.sax.saxutils import escape


def fmt_num(val: float) -> str:
    if abs(val - round(val)) < 1e-6:
        return str(int(round(val)))
    return f"{val:.4f}".rstrip("0").rstrip(".")


def shape_to_path_data(el: ET.Element) -> tuple[str, bool]:
    tag = el.tag.split("}")[-1]
    even_odd = el.attrib.get("fill-rule", "").lower() == "evenodd"
    if tag == "path":
        return el.attrib.get("d", "").strip(), even_odd
    if tag == "circle":
        cx = float(el.attrib.get("cx", "0"))
        cy = float(el.attrib.get("cy", "0"))
        r = float(el.attrib["r"])
        d = (
            f"M{fmt_num(cx - r)},{fmt_num(cy)}"
            f"A{fmt_num(r)},{fmt_num(r)} 0 1,0 {fmt_num(cx + r)},{fmt_num(cy)}"
            f"A{fmt_num(r)},{fmt_num(r)} 0 1,0 {fmt_num(cx - r)},{fmt_num(cy)}Z"
        )
        return d, even_odd
    if tag == "ellipse":
        cx = float(el.attrib.get("cx", "0"))
        cy = float(el.attrib.get("cy", "0"))
        rx = float(el.attrib["rx"])
        ry = float(el.attrib["ry"])
        d = (
            f"M{fmt_num(cx - rx)},{fmt_num(cy)}"
            f"A{fmt_num(rx)},{fmt_num(ry)} 0 1,0 {fmt_num(cx + rx)},{fmt_num(cy)}"
            f"A{fmt_num(rx)},{fmt_num(ry)} 0 1,0 {fmt_num(cx - rx)},{fmt_num(cy)}Z"
        )
        return d, even_odd
    raise ValueError(f"Unsupported SVG element <{tag}>")


def svg_to_vector_xml(svg_path: str, w: int, h: int, comment: str) -> str:
    tree = ET.parse(svg_path)
    root = tree.getroot()
    vb = root.attrib.get("viewBox", "0 0 24 24").split()
    if len(vb) != 4:
        raise ValueError(f"Unexpected viewBox in {svg_path}: {vb}")
    src_w, src_h = float(vb[2]), float(vb[3])

    paths: list[tuple[str, bool]] = []
    for el in root.iter():
        tag = el.tag.split("}")[-1]
        if tag in ("svg", "title", "desc"):
            continue
        d, even_odd = shape_to_path_data(el)
        if d:
            paths.append((d, even_odd))

    if not paths:
        raise ValueError(f"No drawable paths found in {svg_path}")

    min_dim = min(w, h)
    vw = src_w * w / min_dim
    vh = src_h * h / min_dim
    tx = (vw - src_w) / 2.0
    ty = (vh - src_h) / 2.0
    need_group = abs(tx) > 1e-4 or abs(ty) > 1e-4

    lines = [
        '<?xml version="1.0" encoding="utf-8"?>',
        f"<!-- {comment} -->",
        '<vector xmlns:android="http://schemas.android.com/apk/res/android"',
        f'    android:width="{w}dp"',
        f'    android:height="{h}dp"',
        f'    android:viewportWidth="{fmt_num(vw)}"',
        f'    android:viewportHeight="{fmt_num(vh)}">',
    ]

    indent = "    "
    if need_group:
        attrs = []
        if abs(tx) > 1e-4:
            attrs.append(f'android:translateX="{fmt_num(tx)}"')
        if abs(ty) > 1e-4:
            attrs.append(f'android:translateY="{fmt_num(ty)}"')
        lines.append(f"    <group {' '.join(attrs)}>")
        indent = "        "

    for d, even_odd in paths:
        lines.append(f"{indent}<path")
        lines.append(f'{indent}    android:fillColor="#FFFFFFFF"')
        if even_odd:
            lines.append(f'{indent}    android:fillType="evenOdd"')
        lines.append(f'{indent}    android:pathData="{escape(d)}" />')

    if need_group:
        lines.append("    </group>")
    lines.append("</vector>")
    return "\n".join(lines) + "\n"


def main() -> int:
    repo_root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--manifest",
        default=os.path.join(repo_root, "Tools", "icon_packs_manifest.json"),
        help="Path to icon_packs_manifest.json",
    )
    parser.add_argument(
        "--remix-repo",
        required=True,
        help="Local clone of https://github.com/Remix-Design/RemixIcon",
    )
    parser.add_argument(
        "--solar-repo",
        required=True,
        help="Local clone of https://github.com/480-Design/Solar-Icon-Set",
    )
    parser.add_argument(
        "--drawable-dir",
        default=os.path.join(repo_root, "TMessagesProj", "src", "main", "res", "drawable"),
        help="Destination Android drawable directory",
    )
    args = parser.parse_args()

    with open(args.manifest, "r", encoding="utf-8") as f:
        manifest = json.load(f)

    remix_icons_dir = os.path.join(args.remix_repo, "icons")
    solar_svg_dir = os.path.join(args.solar_repo, "icons", "SVG")
    if not os.path.isdir(remix_icons_dir):
        print(f"ERROR: RemixIcon icons dir not found: {remix_icons_dir}", file=sys.stderr)
        return 1
    if not os.path.isdir(solar_svg_dir):
        print(f"ERROR: Solar-Icon-Set SVG dir not found: {solar_svg_dir}", file=sys.stderr)
        return 1

    # Remove all previous *_remix.xml and *_solar*.xml so no stale assets remain
    removed = 0
    for fn in os.listdir(args.drawable_dir):
        if fn.endswith("_remix.xml") or "_solar" in fn:
            os.remove(os.path.join(args.drawable_dir, fn))
            removed += 1
    print(f"Removed {removed} previous *_remix.xml / *_solar* files")

    def emit(res_name: str, svg_root: str, rel_svg: str, w: int, h: int, comment: str) -> None:
        svg_path = os.path.join(svg_root, rel_svg)
        if not os.path.isfile(svg_path):
            raise FileNotFoundError(f"Missing SVG for {res_name}: {svg_path}")
        xml_text = svg_to_vector_xml(svg_path, w, h, comment)
        # Sanity parse generated XML
        ET.fromstring(xml_text)
        out_path = os.path.join(args.drawable_dir, f"{res_name}.xml")
        with open(out_path, "w", encoding="utf-8") as out:
            out.write(xml_text)

    counts = {"standalone": 0, "remix": 0, "solar": 0}

    for res_name, spec in sorted(manifest["standalone"].items()):
        rel = spec["svg"]
        if spec["source"] == "remix":
            comment = f"Remix Icon ({rel}), Remix-Design, Apache License 2.0"
            emit(res_name, remix_icons_dir, rel, spec["w"], spec["h"], comment)
        elif spec["source"] == "solar":
            comment = f"Solar Icon Set ({rel}), 480 Design, CC BY 4.0"
            emit(res_name, solar_svg_dir, rel, spec["w"], spec["h"], comment)
        else:
            raise ValueError(f"Unknown source: {spec['source']}")
        counts["standalone"] += 1

    for res_name, spec in sorted(manifest["remix"].items()):
        rel = spec["svg"]
        comment = f"Remix Icon ({rel}), Remix-Design, Apache License 2.0"
        emit(res_name, remix_icons_dir, rel, spec["w"], spec["h"], comment)
        counts["remix"] += 1

    custom_svg_dir = os.path.join(repo_root, "Tools", "icons_custom")
    for res_name, spec in sorted(manifest["solar"].items()):
        rel = spec["svg"]
        if rel.startswith("custom/"):
            rel = rel[len("custom/"):]
            comment = f"exteraless icon ({rel}) in Solar style, based on Solar Icon Set by 480 Design, CC BY 4.0"
            emit(res_name, custom_svg_dir, rel, spec["w"], spec["h"], comment)
        else:
            comment = f"Solar Icon Set ({rel}), 480 Design, CC BY 4.0"
            emit(res_name, solar_svg_dir, rel, spec["w"], spec["h"], comment)
        counts["solar"] += 1

    print(
        f"Generated {sum(counts.values())} VectorDrawables: "
        f"standalone={counts['standalone']}, remix={counts['remix']}, solar={counts['solar']}"
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
