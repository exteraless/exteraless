import os
import re
from PIL import Image

def patch_file(path, fn):
    if os.path.exists(path):
        with open(path, 'r', encoding='utf-8') as f:
            txt = f.read()
        new_txt = fn(txt)
        if new_txt != txt:
            with open(path, 'w', encoding='utf-8') as f:
                f.write(new_txt)

def apply():
    icons_dir = "TMessagesProj/src/main/assets/zg_icons"
    res_dir = "TMessagesProj/src/main/res"
    nodpi_dir = os.path.join(res_dir, "drawable-nodpi")
    os.makedirs(nodpi_dir, exist_ok=True)
    ns_android = "http://schemas." + "android" + ".com/apk/res/android"

    icon_files = [
        ("ic_launcher",    "exteraless", "1.png"),
        ("blueprint_icon", "blueprint",  "2.png"),
        ("red_icon",       "red",        "3.png"),
        ("nya_icon",       "nya",        "4.png"),
        ("ayu_icon",       "ayu",        "5.png"),
        ("quack_icon",     "quack",      "6.png"),
        ("go_icon",        "go",         "7.png"),
        ("hand_icon",      "hand",       "8.png"),
        ("mono_icon",      "mono",       "9.png"),
        ("nothing_icon",   "nothing",    "10.png"),
        ("plus_icon",      "plus",       "11.png"),
    ]

    for alias_name, key_tag, fname in icon_files:
        src = os.path.join(icons_dir, fname)
        if not os.path.exists(src):
            print("MISSING ICON:", src)
            continue

        raw_im = Image.open(src).convert("RGB").resize((512, 512), Image.LANCZOS)
        bg_rgb = raw_im.getpixel((2, 2))
        bg_hex = "#{:02X}{:02X}{:02X}".format(*bg_rgb)
        padded_im = Image.new("RGB", (512, 512), bg_rgb)
        padded_im.paste(raw_im.resize((275, 275), Image.LANCZOS), (118, 118))

        bg_name, fg_name = f"zg_bg_{key_tag}", f"zg_fg_{key_tag}"
        padded_im.save(os.path.join(nodpi_dir, fg_name + ".png"))
        with open(os.path.join(nodpi_dir, bg_name + ".xml"), "w", encoding="utf-8") as f:
            f.write(f'<shape xmlns:android="{ns_android}"><solid android:color="{bg_hex}"/></shape>\n')

        adaptive_xml = (
            '<?xml version="1.0" encoding="utf-8"?>\n'
            f'<adaptive-icon xmlns:android="{ns_android}">\n'
            f'    <background android:drawable="@drawable/{bg_name}"/>\n'
            f'    <foreground android:drawable="@drawable/{fg_name}"/>\n'
            '</adaptive-icon>\n'
        )
        for d in os.listdir(res_dir):
            d_path = os.path.join(res_dir, d)
            if not os.path.isdir(d_path):
                continue
            if "anydpi" in d:
                for fn in os.listdir(d_path):
                    fl = fn.lower()
                    if any(s in fl for s in ("telegram", "classic", "ocean", "premium", "turbo", "night")):
                        continue
                    if key_tag in fl or (key_tag == "exteraless" and "ic_launcher" in fl):
                        with open(os.path.join(d_path, fn), "w", encoding="utf-8") as f:
                            f.write(adaptive_xml)
            elif d.startswith(("drawable", "mipmap")):
                for fn in os.listdir(d_path):
                    fl = fn.lower()
                    if any(s in fl for s in ("telegram", "classic", "ocean", "premium", "turbo", "night")):
                        continue
                    if key_tag in fl or (key_tag == "exteraless" and "ic_launcher" in fl):
                        fp = os.path.join(d_path, fn)
                        if fl.endswith(".png"):
                            sz = Image.open(fp).size
                            (padded_im if ("foreground" in fl or "background" in fl) else raw_im).resize(sz, Image.LANCZOS).save(fp)
                        elif fl.endswith(".xml") and ("foreground" in fl or "background" in fl):
                            with open(fp, "w", encoding="utf-8") as f:
                                f.write(f'<vector xmlns:android="{ns_android}" android:width="108dp" android:height="108dp" android:viewportWidth="108" android:viewportHeight="108"/>\n')                            if "foreground" in fl or "background" in fl:
                                with open(fp, "w", encoding="utf-8") as f:
                                    f.write(f'<vector xmlns:android="{ns_android}" android:width="108dp" android:height="108dp" android:viewportWidth="108" android:viewportHeight="108"/>\n')
                            else:
                                with open(fp, "w", encoding="utf-8") as f:
                                    f.write(adaptive_xml)

    icon_names = {
        "Exteraless": "ZetraGram", "Blueprint": "Neon Rose", "Red": "Nothing",
        "Nya": "Deep Cobalt", "Ayu": "Cyber Violet", "Quack": "Sunset",
        "Go": "Plasma", "Hand": "Emerald", "Mono": "Azure",
        "Nothing": "Mint Pulse", "Plus": "Light",
    }
    for root, _, files in os.walk("TMessagesProj/src/main/res"):
        for fn in files:
            if fn.startswith("strings") and fn.endswith(".xml"):
                p = os.path.join(root, fn)
                for old_n, new_n in icon_names.items():
                    patch_file(p, lambda s, o=old_n, n=new_n: re.sub(rf'(name="AppIcon{o}"[^>]*>)[^<]+<', rf'\g<1>{n}<', s))
