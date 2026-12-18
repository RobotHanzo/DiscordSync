#!/usr/bin/env python
"""Compares run time recipe renders with the captured pictures, by machine family, and measures the light of each face.

Run scripts/render-icon-recipes.java first (it writes the renders in the pack's layout, <base64url registry>/<meta>.png),
once for the recipes and once more for the same recipes with every texture replaced by a white one ("--white", it
writes <out>-white, drawn with the plain lighting), which tells which face each pixel belongs to. The renders have the
lighting InventoryRecipes applies (GregTech's); render with "--lighting 1,1,1" for the plain view of IsometricCube, which is
how the lighting factors of InventoryRecipes were measured: the "measured gain" column is then the factor that would make
the render match the capture (about 1.000 for each face when the factors are right, 0.796 / 0.727 for left / right with
the plain view).

  python scripts/recipe-render-report.py <captured pack zip> <render dir> <white render dir> <recipes.tsv>
         [--faces FACES.tsv] [--gains TOP,LEFT,RIGHT]

Reported, for the recipes of the file:
  * the alpha weighted mean absolute RGB error of compare-icon-renders.py (err) and the 128 alpha silhouette overlap;
  * the same error after multiplying each face of the render by a gain (--gains, default none): the gains that make the
    render best match the capture are measured per face (the median of captured/rendered brightness over the pixels that
    both pictures draw opaque, ignoring dark and saturated texels) and printed per family;
  * a family is the machine class of the --faces file (meta<TAB>class name<TAB>anything else, one line per meta; a dump
    from the capture session, it is not part of this repository) grouped by origin and kind of class name; without it
    everything is one family.
Needs Pillow and numpy.
"""
import argparse
import base64
import collections
import io
import statistics
import zipfile

import numpy as np
from PIL import Image


def family(cls):
    low = cls.lower()
    if low.startswith("gtplusplus") or ".gtpp" in low:
        origin = "gt++"
    elif low.startswith("tectech"):
        origin = "tectech"
    elif low.startswith("bartworks") or low.startswith("com.github.bartimaeusnek"):
        origin = "bartworks"
    elif low.startswith("goodgenerator"):
        origin = "goodgenerator"
    elif low.startswith("gregtech"):
        origin = "gt"
    else:
        origin = "other"
    simple = cls.split(".")[-1]
    if "Hull" in simple:
        kind = "hull"
    elif "Frame" in simple:
        kind = "frame"
    elif "Cable" in simple:
        kind = "cable"
    elif "Pipe" in simple:
        kind = "pipe"
    elif "Hatch" in simple or "Dynamo" in simple or "Muffler" in simple or "Bus" in simple:
        kind = "hatch/bus"
    elif "Basic" in simple:
        kind = "basic machine"
    elif "Tank" in simple or "Chest" in simple or "Buffer" in simple or "Locker" in simple or "Digital" in simple:
        kind = "storage/buffer"
    elif "Transformer" in simple or "Charger" in simple or "Generator" in simple or "Boiler" in simple \
            or "Turbine" in simple or "Engine" in simple:
        kind = "power"
    elif "Multi" in simple or "Controller" in simple or "Large" in simple or "Reactor" in simple \
            or "Furnace" in simple or "Factory" in simple:
        kind = "multiblock"
    else:
        kind = "other"
    return origin + " " + kind


def err_of(c, r):
    w = np.minimum(c[..., 3], r[..., 3]) / 255.0
    d = np.abs(c[..., :3] - r[..., :3]).mean(axis=2)
    total = w.sum()
    return float((d * w).sum() / total) if total > 0 else 0.0


def iou(c, r, level):
    a = c[..., 3] >= level
    b = r[..., 3] >= level
    union = (a | b).sum()
    return float((a & b).sum() / union) if union else 1.0


def face_ids(white):
    """1 top, 2 left, 3 right: the white render is 255, 204 and 153 on the three faces of the view."""
    ids = np.zeros(white.shape[:2], dtype=int)
    opaque = white[..., 3] == 255
    for face, value in ((1, 255), (2, 204), (3, 153)):
        ids[opaque & (np.abs(white[..., 0] - value) < 1.5)] = face
    return ids


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("captured")
    parser.add_argument("renders")
    parser.add_argument("white")
    parser.add_argument("recipes")
    parser.add_argument("--faces", metavar="FILE",
                        help="a TSV of meta<TAB>machine class name<TAB>..., to group the report by machine family "
                        "(optional; without it everything is one family)")
    parser.add_argument("--gains", default="1,1,1", help="top,left,right multipliers applied to the render")
    args = parser.parse_args()
    gains = [float(x) for x in args.gains.split(",")]

    pack = zipfile.ZipFile(args.captured)
    classes = {}
    if args.faces:
        for line in open(args.faces, encoding="utf8"):
            cols = line.rstrip("\n").split("\t")
            if len(cols) > 2 and cols[0].isdigit():
                classes[int(cols[0])] = cols[1]

    def captured(registry, meta):
        reg = base64.urlsafe_b64encode(registry.encode()).decode().rstrip("=")
        name = "assets/discordsync/textures/inventory/%s/%d.png" % (reg, meta)
        return np.array(Image.open(io.BytesIO(pack.read(name))).convert("RGBA")).astype(float), reg

    def load(directory, reg, meta):
        return np.array(Image.open("%s/%s/%d.png" % (directory, reg, meta)).convert("RGBA")).astype(float)

    families = collections.defaultdict(list)
    for line in open(args.recipes, encoding="utf8"):
        if line.startswith("#") or not line.strip():
            continue
        cols = line.rstrip("\n").split("\t")
        registry, meta = cols[0], int(cols[1])
        try:
            cap, reg = captured(registry, meta)
            render = load(args.renders, reg, meta)
            ids = face_ids(load(args.white, reg, meta))
        except (KeyError, FileNotFoundError):
            continue
        fixed = render.copy()
        for face, gain in zip((1, 2, 3), gains):
            fixed[..., :3][ids == face] = np.clip(render[..., :3][ids == face] * gain, 0, 255)
        light = {}
        cs = cap[..., :3].sum(axis=2)
        rs = render[..., :3].sum(axis=2)
        for face, name in ((1, "top"), (2, "left"), (3, "right")):
            sel = (ids == face) & (cap[..., 3] == 255) & (render[..., 3] == 255) & (rs > 150) & (cs < 700)
            light[name] = float(np.median(cs[sel] / rs[sel])) if sel.sum() >= 20 else None
        families[family(classes.get(meta, "?")) if classes else "all"].append(
            (meta, err_of(cap, render), err_of(cap, fixed), iou(cap, render, 128), light))

    def q(values, p):
        values = sorted(values)
        return values[int(p * (len(values) - 1))]

    print("gains applied for the 'fixed' columns (top,left,right): %s" % gains)
    print("%-24s %5s | %7s %7s | %7s %7s | %6s | measured gain top/left/right (median)" % (
        "family", "n", "err p50", "err p90", "fix p50", "fix p90", "iou128"))
    everything = []
    for name in sorted(families, key=lambda k: -len(families[k])):
        rows = families[name]
        everything += rows
        lights = []
        for face in ("top", "left", "right"):
            v = [r[4][face] for r in rows if r[4][face]]
            lights.append("%.3f" % statistics.median(v) if v else "  -  ")
        print("%-24s %5d | %7.2f %7.2f | %7.2f %7.2f | %6.3f | %s" % (
            name, len(rows), q([r[1] for r in rows], .5), q([r[1] for r in rows], .9), q([r[2] for r in rows], .5),
            q([r[2] for r in rows], .9), statistics.median(r[3] for r in rows), " / ".join(lights)))
    if everything:
        print("%-24s %5d | %7.2f %7.2f | %7.2f %7.2f | %6.3f | max err %.1f, max fixed %.1f" % (
            "ALL", len(everything), q([r[1] for r in everything], .5), q([r[1] for r in everything], .9),
            q([r[2] for r in everything], .5), q([r[2] for r in everything], .9),
            statistics.median(r[3] for r in everything), max(r[1] for r in everything),
            max(r[2] for r in everything)))
        worst = sorted(everything, key=lambda r: -r[2])[:10]
        print("worst after the gains: " + ", ".join(
            "%d (%.1f%s)" % (r[0], r[2], " " + classes[r[0]].split(".")[-1] if r[0] in classes else "") for r in worst))


if __name__ == "__main__":
    main()
