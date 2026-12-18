#!/usr/bin/env python3
"""Check every key in a preset exists as an option in the Bliss zip, and that
slider values are in the option's allowed list.   usage: validate_preset.py <bliss.zip> <preset.properties>"""
import re, sys, zipfile

zpath, ppath = sys.argv[1], sys.argv[2]
z = zipfile.ZipFile(zpath)
text = ""
for n in z.namelist():
    if n.endswith((".glsl", ".fsh", ".vsh", ".csh")):
        text += z.read(n).decode("utf8", "ignore").replace("\r", "") + "\n"

def parse_options(src):
    opts = {}
    # #define NAME value // [a b c]   (also commented-out toggles: // #define NAME)
    for m in re.finditer(r"^[ \t]*(//)?[ \t]*#define[ \t]+(\w+)([^\n]*)", src, re.M):
        name, rest = m.group(2), m.group(3)
        allowed = re.search(r"//\s*\[([^\]]*)\]", rest)
        opts.setdefault(name, set())
        if allowed:
            opts[name] |= set(allowed.group(1).split())
    # const float/int NAME = v; // [a b c]
    for m in re.finditer(r"const\s+\w+\s+(\w+)\s*=[^;]*;\s*//\s*\[([^\]]*)\]", src):
        opts.setdefault(m.group(1), set()).update(m.group(2).split())
    return opts

opts = parse_options(text)
bad = 0
for line in open(ppath, encoding="utf8"):
    line = line.strip()
    if not line or line.startswith("#"):
        continue
    k, v = [s.strip() for s in line.split("=", 1)]
    if k not in opts:
        print(f"MISSING  {k}  (not found in this Bliss version)"); bad += 1; continue
    allowed = opts[k]
    if allowed and v not in ("true", "false") and v not in allowed:
        print(f"BADVALUE {k}={v}  allowed sample: {sorted(allowed)[:12]}..."); bad += 1
print("OK" if not bad else f"{bad} problem(s)")
sys.exit(1 if bad else 0)
