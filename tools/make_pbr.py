#!/usr/bin/env python3
"""
make_pbr.py - derive labPBR 1.3 textures (_n normal+AO+height, _s specular) from plain albedo PNGs.

Vanilla Minecraft has NO PBR textures, so POM / specular / SSS in Bliss would do nothing.
This script fakes them from the colour texture: good enough to give blocks depth + sheen.
For real quality, use a proper labPBR resource pack instead.

usage:
  python3 make_pbr.py <textures_in_dir> <out_resourcepack_dir> [--strength 3.0] [--pack-format N]

  <textures_in_dir>  e.g. extracted  assets/minecraft/textures/block  (from the vanilla client .jar)
Output:  <out>/pack.mcmeta  and  <out>/assets/minecraft/textures/block/<name>_n.png / _s.png

labPBR 1.3 summary
  _n.png : R,G = normal x,y  | B = ambient occlusion (255 = none) | A = height (255 = flat top, 0 = deepest)
  _s.png : R = perceptual smoothness | G = F0 (0-229 dielectric, 230-255 metal) | B = porosity(0-64)/SSS(65-255) | A = emissive (255 = none)
"""
import argparse, json, sys
from pathlib import Path

import numpy as np
from PIL import Image

# keyword -> (smoothness, F0, porosity/sss byte, emissive byte). First match wins.
MATERIALS = [
    (("iron_block", "raw_iron"),                   (170, 230, 0, 255)),
    (("gold_block", "raw_gold"),                   (180, 231, 0, 255)),
    (("copper_block", "cut_copper", "copper_grate"), (160, 232, 0, 255)),
    (("netherite_block", "ancient_debris"),        (150, 233, 0, 255)),
    (("diamond_block", "emerald_block"),           (200, 40, 0, 255)),
    (("glass", "ice"),                             (235, 25, 0, 255)),
    (("sea_lantern", "glowstone", "shroomlight", "lava", "magma"), (120, 20, 0, 230)),
    (("leaves", "grass", "fern", "vine", "moss"),  (40, 10, 120, 255)),   # SSS
    (("wool", "carpet"),                           (10, 5, 90, 255)),
    (("water",),                                   (240, 20, 0, 255)),
    (("polished", "smooth", "quartz", "concrete", "terracotta_glazed"), (120, 15, 0, 255)),
    (("sand", "dirt", "gravel", "mud", "clay"),    (30, 5, 40, 255)),
    (("planks", "log", "wood", "stem"),            (70, 8, 15, 255)),
    (("stone", "cobble", "deepslate", "brick", "tuff", "andesite", "diorite", "granite", "basalt"), (60, 8, 10, 255)),
]
DEFAULT = (55, 8, 10, 255)


def box_blur(a, r=1):
    """Tile-wrapping box blur (Minecraft textures tile)."""
    out = np.zeros_like(a, dtype=np.float32)
    n = 0
    for dy in range(-r, r + 1):
        for dx in range(-r, r + 1):
            out += np.roll(np.roll(a, dy, 0), dx, 1)
            n += 1
    return out / n


def material_for(name):
    for keys, vals in MATERIALS:
        if any(k in name for k in keys):
            return vals
    return DEFAULT


def derive(frame_rgba, name, strength):
    rgb = frame_rgba[..., :3].astype(np.float32) / 255.0
    alpha = frame_rgba[..., 3].astype(np.float32) / 255.0
    lum = rgb @ np.array([0.299, 0.587, 0.114], dtype=np.float32)

    # height: smoothed luminance, normalised, darker = deeper (cracks/mortar sink in)
    h = box_blur(lum, 1)
    lo, hi = np.percentile(h, 2), np.percentile(h, 98)
    h = np.clip((h - lo) / max(hi - lo, 1e-4), 0, 1)
    h = 0.25 + 0.75 * h                      # never fully 0: keeps texture edges stable in POM
    h = np.where(alpha < 0.5, 1.0, h)       # transparent texels stay at top

    # normals from height (Sobel, wrapping)
    gx = (np.roll(h, -1, 1) - np.roll(h, 1, 1)) * 0.5
    gy = (np.roll(h, -1, 0) - np.roll(h, 1, 0)) * 0.5
    nx, ny, nz = -gx * strength, -gy * strength, np.ones_like(h)
    inv = 1.0 / np.sqrt(nx * nx + ny * ny + nz * nz)
    nx, ny = nx * inv, ny * inv

    # AO: cavities (height lower than neighbourhood) get darker
    cavity = np.clip(box_blur(h, 2) - h, 0, 1)
    ao = 1.0 - np.clip(cavity * 2.5, 0, 0.6)

    n = np.zeros(frame_rgba.shape, dtype=np.uint8)
    n[..., 0] = np.round((nx * 0.5 + 0.5) * 255)
    n[..., 1] = np.round((ny * 0.5 + 0.5) * 255)
    n[..., 2] = np.round(ao * 255)
    n[..., 3] = np.round(h * 255)

    smooth, f0, por, emis = material_for(name)
    # a little per-texel variation so surfaces don't look uniformly plastic
    var = (lum - lum.mean()) * 30.0
    s = np.zeros(frame_rgba.shape, dtype=np.uint8)
    s[..., 0] = np.clip(smooth + var, 0, 255)
    s[..., 1] = f0
    s[..., 2] = por
    s[..., 3] = emis
    return Image.fromarray(n, "RGBA"), Image.fromarray(s, "RGBA")


def process(path, out_dir, strength):
    name = path.stem.lower()
    if name.endswith(("_n", "_s", "_e")):
        return "skip(already pbr)"
    img = Image.open(path).convert("RGBA")
    w, h = img.size
    if h % w != 0:
        return "skip(not square/animated strip)"
    arr = np.array(img)
    frames = h // w
    ns, ss = [], []
    for f in range(frames):
        n, s = derive(arr[f * w:(f + 1) * w], name, strength)
        ns.append(np.array(n)); ss.append(np.array(s))
    Image.fromarray(np.concatenate(ns, 0), "RGBA").save(out_dir / f"{path.stem}_n.png")
    Image.fromarray(np.concatenate(ss, 0), "RGBA").save(out_dir / f"{path.stem}_s.png")
    # animated textures need the same mcmeta next to the PBR maps
    meta = path.with_name(path.name + ".mcmeta")
    if meta.exists():
        for suf in ("_n", "_s"):
            (out_dir / f"{path.stem}{suf}.png.mcmeta").write_bytes(meta.read_bytes())
    return f"ok({frames} frame{'s' if frames > 1 else ''})"


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("src"); ap.add_argument("out")
    ap.add_argument("--strength", type=float, default=3.0, help="normal strength (default 3.0)")
    ap.add_argument("--pack-format", type=int, default=None, help="pack_format for pack.mcmeta (check your MC version!)")
    a = ap.parse_args()

    src, out = Path(a.src), Path(a.out)
    dst = out / "assets" / "minecraft" / "textures" / "block"
    dst.mkdir(parents=True, exist_ok=True)
    ok = skipped = 0
    for p in sorted(src.glob("*.png")):
        r = process(p, dst, a.strength)
        if r.startswith("ok"): ok += 1
        else: skipped += 1
    pf = a.pack_format if a.pack_format is not None else 46
    if a.pack_format is None:
        print("NOTE: --pack-format not given, wrote 46. Newer Minecraft needs a different number: edit pack.mcmeta.", file=sys.stderr)
    (out / "pack.mcmeta").write_text(json.dumps(
        {"pack": {"pack_format": pf, "description": "RealisticX generated labPBR (derived from albedo)"}}, indent=2))
    print(f"generated PBR for {ok} textures, skipped {skipped} -> {out}")


if __name__ == "__main__":
    main()
