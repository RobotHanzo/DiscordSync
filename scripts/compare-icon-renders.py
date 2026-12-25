"""Compare the CAPTURED inventory icons of a pack with RUNTIME renders of the same items, to find the captured
pictures that DiscordSync can draw well enough by itself and that a slimmer pack can therefore leave out.

  compare-icon-renders.py <captured pack ZIP or directory> <runtime render directory> --out <result directory>

Both sides use the pack's layout, <base64url registry>/<meta>[-<nbt key>].png at 64x64 RGBA, below
assets/discordsync/textures/inventory/ when that exists (a pack ZIP, or a directory that holds the whole pack tree) or
directly in the directory. A captured entry with no runtime render means "the runtime cannot draw it": it is kept.

For every captured entry that has a runtime render these are computed:
  err  the alpha-weighted mean absolute RGB error (0..255). A pixel counts as much as the smaller of the two alphas, so
       edges and see-through parts weigh little and only colour where both pictures draw something is compared.
  iou  the silhouette overlap, the pixels with alpha > 0 in both pictures over those in either (1 = same outline).
A render that sits one pixel off is tolerated: the runtime picture is also tried shifted by one pixel in each of the
8 directions, and the shift with the best score is the one reported (dx, dy: where the runtime picture sits relative to
the captured one). A third number, bad_px, counts the pixels that both pictures draw clearly (alpha >= 128) and whose
colours differ a lot (mean absolute RGB difference above 40): a small part that is wrong, such as another glyph on a
machine, hardly moves err. An entry is accepted for omission when err <= --max-error, iou >= --min-iou and
bad_px <= --max-bad-pixels and alpha_err <= --max-alpha-error; --override changes the limits for one registry.
  alpha_err  the mean absolute alpha difference over the pixels either picture draws. err weighs a pixel by the smaller
       of the two alphas, so a solid picture against a faint one has err 0 and iou 1: alpha_err is what tells them apart.
       The default limit, 14, sits between the edges of the same silhouette drawn with and without antialiasing (up to
       12.6 in every real comparison of the pack) and the first real translucency mismatches (15.9 and more).

The GTNH capture drew onto a clear background, which left the colour of a see-through pixel times its alpha where the
item's renderer blended, and as it is where it did not (blocks drawn in the first render pass). With
--premultiplied-capture the render is compared both ways and the closer one counts. A darkened picture is darker than
the game shows it, so drawing it at run time also puts it right.

A runtime directory that is really the captured pack (a typo) would make every entry byte-identical and so "perfect":
when more than --max-identical-share (5 %) of the compared entries are byte-identical to their captured picture the run
prints a warning, writes no omit.txt and exits with 1, unless --allow-identical is given.

Written to --out:
  metrics.csv        every captured entry, its status and all metrics
  omit.txt           the accepted entries as pack paths, for package-inventory-icons.py --omit
  summary.csv        per registry: entries, compared, accepted, missing, bytes that omitting them saves
  worst-NN.png       contact sheets (captured left, runtime right) of the worst --worst matches
  borderline-NN.png  ... of the --borderline accepted entries that came closest to the thresholds
  accepted-sample-NN.png  ... of a random --sample of the accepted entries
Needs Pillow and numpy.
"""

import argparse
import base64
import csv
import heapq
import io
import multiprocessing
import os
import random
import re
import sys
import zipfile
from pathlib import Path

try:
    import numpy as np
    from PIL import Image, ImageDraw, ImageFont
except ImportError as e:  # pragma: no cover - only without the dependencies
    sys.exit("compare-icon-renders.py needs Pillow and numpy (pip install pillow numpy): %s" % e)


PREFIX = "assets/discordsync/textures/inventory/"
ENTRY_NAME = re.compile(r"(\d+)(?:-(.+))?\.png")

# Calibrated on the GTNH inventory pack r4 (the same picture, shifted by a pixel, scores err 0 and iou >= 0.957;
# +-4 of noise on every channel err 2.2; a 3% darker render err 2.7). Of 10,780 pairs of different icons with the same
# outline, 2 had err <= 2.0 (two nearly identical GregTech machines); the closest different facades and microblocks
# were at err 8.8, the closest tool parts at 2.3. Where a registry holds near-twins (GregTech machines), use --override.
DEFAULT_MAX_ERROR = 2.0
DEFAULT_MIN_IOU = 0.97
DEFAULT_MAX_BAD_PIXELS = 16
# alpha_err (the mean absolute alpha difference over the pixels either picture draws) has to be bounded too, because err
# and bad_px weigh a pixel by the smaller of the two alphas: a faint capture (alpha 40) against a solid render of the same
# colours scores err 0, iou 1, alpha_err 215. The limit comes from the real comparisons of the GTNH pack r4 with the
# renderers of DiscordSync (facades, microblocks, GregTech recipes: 2,372 entries that passed err, iou and bad_px).
# Same picture, only the silhouette edges differ (the capture is hard edged, the renderer antialiased): alpha_err is 0 for
# sprites and tools, 7.1 to 7.8 for cubes and microblocks, up to 12.3 for facades, 12.3 for a translucent base block and
# up to 12.6 for GregTech machines. The three translucent blocks among them whose translucency is really off (glass where
# the render shows through and the capture is nearly solid, 15 to 36 levels of alpha apart where both draw) have 15.9,
# 25.2 and 38.0. 14 splits the two groups, a little closer to the legitimate edges: keeping a picture that could have been
# omitted costs a kilobyte, omitting a wrong one is a visible defect. A registry whose icons are mostly edges can get its
# own limit with --override.
DEFAULT_MAX_ALPHA_ERROR = 14.0
# More than this share of the compared entries being byte-identical to the captured ones means the runtime directory is
# not a render at all.
DEFAULT_MAX_IDENTICAL_SHARE = 0.05
BAD_PIXEL_ERROR = 40
BAD_PIXEL_ALPHA = 128

# How the shifts are ranked against each other (only used to choose which shift to report; the thresholds decide).
COST_ERR_SCALE = 3.0
COST_IOU_SCALE = 0.03

# the unshifted comparison first, so that a tie is never explained by a shift
SHIFTS = [(0, 0)] + [(dy, dx) for dy in (-1, 0, 1) for dx in (-1, 0, 1) if (dy, dx) != (0, 0)]


# ---------------------------------------------------------------------------------------------------------------- names


def decode_registry(directory):
    try:
        return base64.urlsafe_b64decode((directory + "=" * (-len(directory) % 4)).encode("ascii")).decode("utf-8")
    except (ValueError, UnicodeError):
        return directory


def split_entry(rel):
    """(registry, meta, nbt key) of '<base64url registry>/<meta>[-<nbt key>].png'; meta is '' when unreadable."""
    directory, _, file_name = rel.partition("/")
    found = ENTRY_NAME.fullmatch(file_name)
    if not found:
        return decode_registry(directory), "", ""
    return decode_registry(directory), found.group(1), found.group(2) or ""


def zip_overhead(rel):
    """What an entry costs in a ZIP besides its data: the local header and the central directory record, both with the name."""
    return 30 + 46 + 2 * len(PREFIX + rel)


# ---------------------------------------------------------------------------------------------------------------- sources


class Source(object):
    """The PNGs of a pack ZIP or of a directory, addressed by '<registry>/<file>.png'."""

    def __init__(self, path):
        self.path = Path(path)
        self._zip = None
        self._root = None
        self._members = {}  # rel -> zip member name
        if self.path.is_dir():
            nested = self.path.joinpath(*PREFIX.strip("/").split("/"))
            self._root = nested if nested.is_dir() else self.path
        elif self.path.is_file():
            self._zip = zipfile.ZipFile(self.path)
        else:
            raise FileNotFoundError(str(self.path))

    def close(self):
        if self._zip is not None:
            self._zip.close()

    def entries(self):
        """{rel: size in bytes} of every picture."""
        found = {}
        if self._zip is not None:
            infos = [i for i in self._zip.infolist() if i.filename.lower().endswith(".png") and not i.is_dir()]
            prefixed = [i for i in infos if i.filename.startswith(PREFIX)]
            for info in prefixed if prefixed else infos:
                rel = info.filename[len(PREFIX):] if prefixed else info.filename
                if rel.count("/") == 1:
                    found[rel] = info.file_size
                    self._members[rel] = info.filename
        else:
            for directory in sorted(self._root.iterdir()):
                if directory.is_dir():
                    for file in directory.iterdir():
                        if file.is_file() and file.suffix.lower() == ".png":
                            found[directory.name + "/" + file.name] = file.stat().st_size
        return found

    def read(self, rel):
        if self._zip is not None:
            return self._zip.read(self._members[rel])
        return (self._root / rel.split("/")[0] / rel.split("/")[1]).read_bytes()


# ---------------------------------------------------------------------------------------------------------------- metrics


def load_rgba(data):
    """A picture as a (height, width, 4) uint8 array."""
    with Image.open(io.BytesIO(data)) as image:
        return np.asarray(image.convert("RGBA"), dtype=np.uint8)


def compare_arrays(captured, runtime, max_shift=1):
    """The metrics of a captured picture against a runtime render, both (h, w, 4) uint8 arrays of the same size.

    Returns a dict: err, iou, dx, dy (the best shift), err0, iou0 (without shifting), alpha_err (the mean absolute
    alpha difference over the pixels either picture draws, at the best shift), bad_px (the pixels both pictures draw
    clearly whose colours differ a lot, at the best shift) and cost (what ranked the shifts).
    """
    height, width = captured.shape[:2]
    shifts = SHIFTS if max_shift > 0 else SHIFTS[:1]
    padded = np.zeros((height + 2, width + 2, 4), dtype=np.int16)
    padded[1:-1, 1:-1] = runtime
    stack = np.stack([padded[1 + dy:1 + dy + height, 1 + dx:1 + dx + width] for dy, dx in shifts])  # (n, h, w, 4)
    cap = captured.astype(np.int16)

    cap_alpha = cap[..., 3]
    run_alpha = stack[..., 3]
    weight = np.minimum(cap_alpha, run_alpha).astype(np.float32)
    diff = np.abs(cap[..., :3] - stack[..., :3]).mean(axis=-1, dtype=np.float32)
    weight_sum = weight.sum(axis=(1, 2))
    weighted = (weight * diff).sum(axis=(1, 2))
    cap_mask = cap_alpha > 0
    run_mask = run_alpha > 0
    inter = (cap_mask & run_mask).sum(axis=(1, 2)).astype(np.float64)
    union = (cap_mask | run_mask).sum(axis=(1, 2)).astype(np.float64)

    iou = np.where(union > 0, inter / np.maximum(union, 1), 1.0)
    # nothing both pictures draw: there is no colour to compare unless both are empty
    err = np.where(weight_sum > 0, weighted / np.maximum(weight_sum, 1e-9), np.where(union > 0, 255.0, 0.0))
    cost = err / COST_ERR_SCALE + (1.0 - iou) / COST_IOU_SCALE
    best = int(np.argmin(cost))
    alpha_diff = np.abs(cap_alpha - run_alpha)[best]
    drawn = (cap_mask | run_mask)[best]
    dy, dx = shifts[best]
    clear = np.minimum(cap_alpha, run_alpha[best]) >= BAD_PIXEL_ALPHA
    return {
        "err": float(err[best]), "iou": float(iou[best]), "dx": dx, "dy": dy,
        "err0": float(err[0]), "iou0": float(iou[0]),
        "alpha_err": float(alpha_diff[drawn].mean()) if drawn.any() else 0.0,
        "bad_px": int(((diff[best] > BAD_PIXEL_ERROR) & clear).sum()),
        "cost": float(cost[best]),
    }


def premultiply(picture):
    """The colours of a picture times its alpha, as a capture of the client keeps them: it draws onto a clear
    background, so a see through pixel comes out darkened by its own alpha."""
    colours = (picture[..., :3].astype(np.uint16) * picture[..., 3:] + 127) // 255
    return np.concatenate([colours.astype(np.uint8), picture[..., 3:]], axis=-1)


def evaluate_pair(captured_bytes, runtime_bytes, max_shift=1, premultiplied=False):
    """compare_arrays for two PNG files; adds 'status': ok, error (a PNG that cannot be read) or size (not the same size),
    and 'identical': whether the two files are the same bytes (such a pair is not looked at, see compare())."""
    if captured_bytes == runtime_bytes:
        # the same file is the same picture, whatever it holds
        return {"status": "ok", "err": 0.0, "iou": 1.0, "dx": 0, "dy": 0, "err0": 0.0, "iou0": 1.0,
                "alpha_err": 0.0, "bad_px": 0, "cost": 0.0, "identical": True}
    try:
        captured = load_rgba(captured_bytes)
        runtime = load_rgba(runtime_bytes)
    except Exception:  # noqa: BLE001 - any decoder problem means the render cannot be trusted
        return {"status": "error"}
    if captured.shape != runtime.shape:
        return {"status": "size"}
    result = compare_arrays(captured, runtime, max_shift)
    if premultiplied:
        darkened = compare_arrays(captured, premultiply(runtime), max_shift)
        if darkened["cost"] < result["cost"]:
            result = darkened
    result["status"] = "ok"
    result["identical"] = False
    return result


def accepted(metrics, max_error, min_iou, max_bad_pixels=DEFAULT_MAX_BAD_PIXELS,
             max_alpha_error=DEFAULT_MAX_ALPHA_ERROR):
    return (metrics["status"] == "ok" and metrics["err"] <= max_error and metrics["iou"] >= min_iou
            and metrics["bad_px"] <= max_bad_pixels and metrics["alpha_err"] <= max_alpha_error)


def parse_override(text, defaults=None):
    """'registry=ERR[,IOU[,BAD[,ALPHA]]]' -> (registry, (max_error, min_iou, max_bad_pixels, max_alpha_error)); what is
    left out takes its value from defaults (the limits of the run; the built in ones when not given)."""
    registry, separator, values = text.rpartition("=")
    if not separator or not registry:
        raise ValueError("expected REGISTRY=MAX_ERROR[,MIN_IOU[,MAX_BAD_PIXELS[,MAX_ALPHA_ERROR]]], got %r" % text)
    parts = values.split(",")
    if len(parts) > 4:
        raise ValueError("too many values in %r" % text)
    limits = list(defaults or (DEFAULT_MAX_ERROR, DEFAULT_MIN_IOU, DEFAULT_MAX_BAD_PIXELS, DEFAULT_MAX_ALPHA_ERROR))
    try:
        for index, part in enumerate(parts):
            if part.strip():
                limits[index] = (int if index == 2 else float)(part)
    except ValueError:
        raise ValueError("%r holds a value that is not a number" % text)
    return registry, tuple(limits)


# ---------------------------------------------------------------------------------------------------------------- workers

_worker = {}


def _init_worker(captured, runtime, max_shift, premultiplied):
    _worker["captured"] = Source(captured)
    _worker["runtime"] = Source(runtime)
    _worker["captured"].entries()
    _worker["runtime"].entries()
    _worker["shift"] = max_shift
    _worker["premultiplied"] = premultiplied


def _work(rel):
    try:
        return rel, evaluate_pair(_worker["captured"].read(rel), _worker["runtime"].read(rel), _worker["shift"],
                                  _worker["premultiplied"])
    except Exception:  # noqa: BLE001
        return rel, {"status": "error"}


# ---------------------------------------------------------------------------------------------------------------- contact sheets

CELL_PICTURE = 128  # the 64x64 pictures are shown at this size
CELL_PAD = 6
CELL_TEXT = 26
SHEET_BACKGROUND = (58, 58, 64, 255)


def _scaled(data, scale):
    with Image.open(io.BytesIO(data)) as image:
        picture = image.convert("RGBA")
    return picture.resize((picture.width * scale, picture.height * scale), Image.NEAREST)


def contact_sheets(prefix, title, rows, captured, runtime, columns=6, per_page=48, scale=2):
    """Writes <prefix>-NN.png sheets of (rel, metrics) rows: the captured picture left, the runtime one right.
    Returns the paths written."""
    if not rows:
        return []
    font = ImageFont.load_default()
    cell_w = 2 * 64 * scale + 3 * CELL_PAD
    cell_h = 64 * scale + CELL_TEXT + 2 * CELL_PAD
    written = []
    for page, start in enumerate(range(0, len(rows), per_page), 1):
        chunk = rows[start:start + per_page]
        sheet_rows = (len(chunk) + columns - 1) // columns
        sheet = Image.new("RGBA", (columns * cell_w, sheet_rows * cell_h + 18), SHEET_BACKGROUND)
        draw = ImageDraw.Draw(sheet)
        draw.text((CELL_PAD, 3), "%s (captured left, runtime right) - page %d, entries %d-%d"
                  % (title, page, start + 1, start + len(chunk)), fill=(255, 255, 255, 255), font=font)
        for index, (rel, metrics) in enumerate(chunk):
            x = (index % columns) * cell_w
            y = 18 + (index // columns) * cell_h
            for side, source in enumerate((captured, runtime)):
                picture = _scaled(source.read(rel), scale)
                sheet.alpha_composite(picture, (x + CELL_PAD + side * (64 * scale + CELL_PAD), y + CELL_PAD))
            registry, meta, nbt = split_entry(rel)
            label = "%s:%s%s" % (registry, meta, "-" + nbt[:6] if nbt else "")
            if len(label) > 44:
                label = label[:20] + ".." + label[-22:]
            detail = "err %.2f  iou %.3f  shift %+d,%+d" % (metrics["err"], metrics["iou"], metrics["dx"], metrics["dy"]) \
                if "err" in metrics else metrics["status"]
            draw.text((x + CELL_PAD, y + 64 * scale + CELL_PAD + 3), label, fill=(230, 230, 230, 255), font=font)
            draw.text((x + CELL_PAD, y + 64 * scale + CELL_PAD + 14), detail, fill=(150, 200, 255, 255), font=font)
        path = Path("%s-%02d.png" % (prefix, page))
        sheet.convert("RGB").save(path)
        written.append(path)
    return written


# ---------------------------------------------------------------------------------------------------------------- the run

CSV_COLUMNS = ["path", "registry", "meta", "nbt_key", "status", "bytes", "err", "iou", "dx", "dy", "err_unshifted",
               "iou_unshifted", "alpha_err", "bad_px", "cost", "decision"]


def _decision(metrics, limits):
    if metrics["status"] == "missing":
        return "no-runtime"
    if metrics["status"] != "ok":
        return "unreadable"
    return "omit" if accepted(metrics, *limits) else "keep"


def compare(captured, runtime, out_dir, max_error=DEFAULT_MAX_ERROR, min_iou=DEFAULT_MIN_IOU, max_shift=1, worst=96,
            borderline=48, sample=96, seed=1, jobs=1, limit=None, progress=None,
            max_bad_pixels=DEFAULT_MAX_BAD_PIXELS, overrides=None, max_alpha_error=DEFAULT_MAX_ALPHA_ERROR,
            max_identical_share=None, premultiplied=False):
    """Runs the comparison and writes the results; returns a dict of totals (for the tests and the console).
    overrides: {decoded registry name: (max_error, min_iou, max_bad_pixels[, max_alpha_error])}; a value left out is the
    one of this run.
    max_identical_share: when more than this share of the compared entries is byte-identical to its captured picture
    (they are accepted without a look at the pixels, so a runtime directory that is really the captured pack would omit
    everything) totals["identical_alert"] is set and no omit.txt is written (an old one is removed); None checks nothing.
    premultiplied: the captured pictures' colours are times their alpha (see premultiply), so the render's are compared
    likewise. The render has the right colours of the two, so leaving such a picture out also puts it right."""
    defaults = (max_error, min_iou, max_bad_pixels, max_alpha_error)
    overrides = {registry: tuple(limits) + defaults[len(limits):] for registry, limits in (overrides or {}).items()}
    out_dir = Path(out_dir)
    out_dir.mkdir(parents=True, exist_ok=True)
    captured_source = Source(captured)
    runtime_source = Source(runtime)
    try:
        captured_entries = captured_source.entries()
        runtime_entries = runtime_source.entries()
        names = sorted(captured_entries)
        if limit:
            names = names[:limit]
        to_compare = [rel for rel in names if rel in runtime_entries]

        if jobs > 1 and len(to_compare) > 256:
            pool = multiprocessing.Pool(jobs, _init_worker, (str(captured), str(runtime), max_shift, premultiplied))
            results = pool.imap(_work, to_compare, chunksize=64)
        else:
            pool = None
            results = (( rel, evaluate_pair(captured_source.read(rel), runtime_source.read(rel), max_shift,
                                             premultiplied))
                       for rel in to_compare)

        rng = random.Random(seed)
        worst_heap, border_heap, reservoir = [], [], []
        seen_accepted = 0
        per_registry = {}
        totals = {"entries": len(names), "compared": 0, "omit": 0, "keep": 0, "no-runtime": 0, "unreadable": 0,
                  "bytes": 0, "bytes_saved": 0, "zip_bytes_saved": 0, "identical": 0, "identical_alert": False,
                  "runtime_only": len(set(runtime_entries) - set(captured_entries))}
        omitted = []

        with open(out_dir / "metrics.csv", "w", newline="", encoding="utf-8") as handle:
            writer = csv.writer(handle)
            writer.writerow(CSV_COLUMNS)
            computed = iter(results)
            done = 0
            for rel in names:
                size = captured_entries[rel]
                if rel in runtime_entries:
                    got_rel, metrics = next(computed)
                    assert got_rel == rel
                else:
                    metrics = {"status": "missing"}
                registry, meta, nbt = split_entry(rel)
                decision = _decision(metrics, overrides.get(registry, defaults))
                row = per_registry.setdefault(registry, {"entries": 0, "compared": 0, "omit": 0, "keep": 0,
                                                         "no-runtime": 0, "unreadable": 0, "bytes": 0,
                                                         "bytes_saved": 0, "zip_bytes_saved": 0})
                row["entries"] += 1
                row["bytes"] += size
                row[decision] += 1
                totals[decision] += 1
                totals["bytes"] += size
                if decision in ("omit", "keep"):
                    row["compared"] += 1
                    totals["compared"] += 1
                    totals["identical"] += 1 if metrics.get("identical") else 0
                if decision == "omit":
                    saved = size
                    row["bytes_saved"] += saved
                    row["zip_bytes_saved"] += saved + zip_overhead(rel)
                    totals["bytes_saved"] += saved
                    totals["zip_bytes_saved"] += saved + zip_overhead(rel)
                    omitted.append(rel)
                    seen_accepted += 1
                    if len(reservoir) < sample:
                        reservoir.append((rel, metrics))
                    else:
                        slot = rng.randrange(seen_accepted)
                        if slot < sample:
                            reservoir[slot] = (rel, metrics)
                    if borderline:
                        item = (metrics["cost"], rel, metrics)
                        if len(border_heap) < borderline:
                            heapq.heappush(border_heap, item)
                        else:
                            heapq.heappushpop(border_heap, item)
                if decision in ("omit", "keep") and worst:
                    item = (metrics["cost"], rel, metrics)
                    if len(worst_heap) < worst:
                        heapq.heappush(worst_heap, item)
                    else:
                        heapq.heappushpop(worst_heap, item)
                if "err" in metrics:
                    writer.writerow([PREFIX + rel, registry, meta, nbt, metrics["status"], size,
                                     "%.4f" % metrics["err"], "%.4f" % metrics["iou"], metrics["dx"], metrics["dy"],
                                     "%.4f" % metrics["err0"], "%.4f" % metrics["iou0"],
                                     "%.4f" % metrics["alpha_err"], metrics["bad_px"], "%.4f" % metrics["cost"],
                                     decision])
                else:
                    writer.writerow([PREFIX + rel, registry, meta, nbt, metrics["status"], size, "", "", "", "", "", "",
                                     "", "", "", decision])
                done += 1
                if progress and done % 5000 == 0:
                    progress("%d of %d entries" % (done, len(names)))
        if pool is not None:
            pool.close()
            pool.join()

        if max_identical_share is not None and totals["compared"] \
                and totals["identical"] > max_identical_share * totals["compared"]:
            totals["identical_alert"] = True
            if (out_dir / "omit.txt").exists():
                (out_dir / "omit.txt").unlink()
        else:
            with open(out_dir / "omit.txt", "w", encoding="utf-8", newline="\n") as handle:
                handle.write("# Entries whose runtime render is within err <= %s, iou >= %s, bad_px <= %s and alpha_err <= %s "
                             "of the captured picture (shift tolerance %d px).\n# For package-inventory-icons.py --omit. "
                             "%d entries.\n" % (max_error, min_iou, max_bad_pixels, max_alpha_error, max_shift, len(omitted)))
                for registry, limits in sorted(overrides.items()):
                    handle.write("# override for %s: err <= %s, iou >= %s, bad_px <= %s, alpha_err <= %s\n"
                                 % ((registry,) + tuple(limits)))
                for rel in omitted:
                    handle.write(PREFIX + rel + "\n")

        with open(out_dir / "summary.csv", "w", newline="", encoding="utf-8") as handle:
            writer = csv.writer(handle)
            writer.writerow(["registry", "entries", "compared", "omit", "keep", "no_runtime_render", "unreadable",
                             "png_bytes", "png_bytes_saved", "zip_bytes_saved"])
            for registry, row in sorted(per_registry.items(), key=lambda kv: (-kv[1]["zip_bytes_saved"], kv[0])):
                writer.writerow([registry, row["entries"], row["compared"], row["omit"], row["keep"],
                                 row["no-runtime"], row["unreadable"], row["bytes"], row["bytes_saved"],
                                 row["zip_bytes_saved"]])

        sheets = []
        sheets += contact_sheets(str(out_dir / "worst"), "Worst matches",
                                 [(rel, m) for _, rel, m in sorted(worst_heap, key=lambda i: (-i[0], i[1]))],
                                 captured_source, runtime_source)
        sheets += contact_sheets(str(out_dir / "borderline"), "Accepted entries closest to the thresholds",
                                 [(rel, m) for _, rel, m in sorted(border_heap, key=lambda i: (-i[0], i[1]))],
                                 captured_source, runtime_source)
        sheets += contact_sheets(str(out_dir / "accepted-sample"), "Random sample of accepted entries",
                                 sorted(reservoir, key=lambda i: i[0]), captured_source, runtime_source)
    finally:
        captured_source.close()
        runtime_source.close()
    totals["per_registry"] = per_registry
    totals["sheets"] = sheets
    totals["omitted"] = omitted
    return totals


def print_report(totals, max_error, min_iou, out_dir, stream=None, top=15, max_bad_pixels=DEFAULT_MAX_BAD_PIXELS,
                 max_alpha_error=DEFAULT_MAX_ALPHA_ERROR):
    stream = stream or sys.stdout
    megabytes = lambda n: "%.1f MB" % (n / (1024.0 * 1024.0))  # noqa: E731
    print("Compared %d of %d captured entries against the runtime renders (err <= %s, iou >= %s, bad_px <= %s, "
          "alpha_err <= %s)" % (totals["compared"], totals["entries"], max_error, min_iou, max_bad_pixels,
                                max_alpha_error), file=stream)
    print("  would omit %d (%s of PNG data, about %s in the ZIP), keep %d compared, %d have no runtime render, "
          "%d unreadable; %d runtime renders have no captured entry"
          % (totals["omit"], megabytes(totals["bytes_saved"]), megabytes(totals["zip_bytes_saved"]), totals["keep"],
             totals["no-runtime"], totals["unreadable"], totals["runtime_only"]), file=stream)
    print("  captured PNG data in total: %s; %d of the compared entries are byte-identical to the captured picture"
          % (megabytes(totals["bytes"]), totals["identical"]), file=stream)
    print("%-44s %7s %7s %7s %7s %9s" % ("registry", "entries", "omit", "keep", "no-rt", "saved"), file=stream)
    rows = sorted(totals["per_registry"].items(), key=lambda kv: (-kv[1]["zip_bytes_saved"], kv[0]))
    for registry, row in rows[:top]:
        print("%-44s %7d %7d %7d %7d %9s" % (registry[:44], row["entries"], row["omit"], row["keep"], row["no-runtime"],
                                              megabytes(row["zip_bytes_saved"])), file=stream)
    if len(rows) > top:
        print("  ... %d more registries in summary.csv" % (len(rows) - top), file=stream)
    print("Results in %s (metrics.csv, %ssummary.csv, %d contact sheets)"
          % (out_dir, "" if totals["identical_alert"] else "omit.txt, ", len(totals["sheets"])), file=stream)


def build_parser():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("captured", type=Path, help="the captured pack: a ZIP, or a directory (the pack tree or its "
                                                    "inventory folder)")
    parser.add_argument("runtime", type=Path, help="the runtime renders, in the same layout")
    parser.add_argument("--out", type=Path, required=True, help="directory for the results (created)")
    parser.add_argument("--max-error", type=float, default=DEFAULT_MAX_ERROR,
                        help="largest alpha-weighted mean absolute RGB error to accept (0..255, default %(default)s)")
    parser.add_argument("--min-iou", type=float, default=DEFAULT_MIN_IOU,
                        help="smallest silhouette overlap to accept (0..1, default %(default)s)")
    parser.add_argument("--max-bad-pixels", type=int, default=DEFAULT_MAX_BAD_PIXELS,
                        help="most pixels both pictures draw clearly that differ a lot (default %(default)s)")
    parser.add_argument("--max-alpha-error", type=float, default=DEFAULT_MAX_ALPHA_ERROR,
                        help="largest mean absolute alpha difference over the pixels either picture draws (0..255) to "
                        "accept; it is what rejects a solid render of a translucent capture (default %(default)s)")
    parser.add_argument("--override", action="append", default=[], metavar="REGISTRY=ERR[,IOU[,BAD[,ALPHA]]]",
                        help="other limits for one registry, e.g. gregtech:gt.blockmachines=0.5; a value left out is "
                        "the one of the run (repeatable)")
    parser.add_argument("--premultiplied-capture", action="store_true",
                        help="some captured pictures have their colours times their alpha, as the client keeps a see "
                        "through pixel it blends onto a clear background: compare each render both ways")
    parser.add_argument("--allow-identical", action="store_true",
                        help="do not stop when many compared entries are byte-identical to the captured ones (they are "
                        "taken as perfect matches without looking at the pixels; that is the sign of a runtime directory "
                        "that is really the captured pack)")
    parser.add_argument("--max-identical-share", type=float, default=DEFAULT_MAX_IDENTICAL_SHARE,
                        help="the share of the compared entries (0..1) that may be byte-identical before the run is "
                        "stopped, unless --allow-identical (default %(default)s)")
    parser.add_argument("--max-shift", type=int, default=1, choices=(0, 1),
                        help="1 also tries the runtime render shifted by one pixel (default), 0 compares as it is")
    parser.add_argument("--worst", type=int, default=96, help="how many of the worst matches to show (default %(default)s)")
    parser.add_argument("--borderline", type=int, default=48,
                        help="how many accepted entries closest to the thresholds to show (default %(default)s)")
    parser.add_argument("--sample", type=int, default=96,
                        help="how many random accepted entries to show (default %(default)s)")
    parser.add_argument("--seed", type=int, default=1, help="seed of the random sample (default %(default)s)")
    parser.add_argument("--jobs", type=int, default=0, help="worker processes (default: the CPUs, at most 8)")
    parser.add_argument("--limit", type=int, help="only the first N entries (to try things out)")
    return parser


def main(argv=None):
    parser = build_parser()
    args = parser.parse_args(argv)
    if args.max_error < 0 or not 0 <= args.min_iou <= 1:
        parser.error("--max-error must be 0 or more and --min-iou between 0 and 1")
    if args.max_alpha_error < 0 or not 0 <= args.max_identical_share <= 1:
        parser.error("--max-alpha-error must be 0 or more and --max-identical-share between 0 and 1")
    jobs = args.jobs if args.jobs > 0 else min(8, os.cpu_count() or 1)
    overrides = {}
    for text in args.override:
        try:
            registry, limits = parse_override(text, (args.max_error, args.min_iou, args.max_bad_pixels,
                                                     args.max_alpha_error))
        except ValueError as e:
            parser.error("--override: %s" % e)
        overrides[registry] = limits

    def progress(text):
        print(text, file=sys.stderr, flush=True)

    try:
        totals = compare(args.captured, args.runtime, args.out, args.max_error, args.min_iou, args.max_shift,
                         args.worst, args.borderline, args.sample, args.seed, jobs, args.limit, progress,
                         args.max_bad_pixels, overrides, args.max_alpha_error,
                         None if args.allow_identical else args.max_identical_share, args.premultiplied_capture)
    except FileNotFoundError as e:
        parser.error("not found: %s" % e)
    print_report(totals, args.max_error, args.min_iou, args.out, max_bad_pixels=args.max_bad_pixels,
                 max_alpha_error=args.max_alpha_error)
    if totals["identical_alert"]:
        print("WARNING: %d of the %d compared entries (%.0f%%, more than %.0f%%) are byte-identical to the captured "
              "pictures. A real render is never the same file as a capture: is %s the captured pack by mistake? "
              "No omit.txt was written. Pass --allow-identical if this is what you meant (for example to compare a pack "
              "with an older revision of itself)." % (totals["identical"], totals["compared"],
                                                       100.0 * totals["identical"] / totals["compared"],
                                                       100.0 * args.max_identical_share, args.runtime), file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    multiprocessing.freeze_support()
    sys.exit(main())
