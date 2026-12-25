"""Package the captured inventory PNGs from a DiscordSync jar or capture ZIP into a standalone icon pack.

With --id, --name and --revision the pack also carries discordsync-pack.json, which is how DiscordSync knows which
pack and revision is installed (a pack without it counts as revision 1 of an unknown pack). Raise --revision for each new
upload of the same pack, then add the entry this script prints to packs/inventory-icons.json once the ZIP is published.

A SLIM pack leaves out the pictures that DiscordSync can draw at run time (--omit lists them, scripts/compare-icon-renders.py
writes that list) and may carry the recipes for the ones that need more than the item's own data (--recipes). Such a pack
says which format it needs: the newest this script knows (3) unless --format says otherwise, because what may be left
out is worked out against the current renderer. An older DiscordSync would show blank icons for what it leaves out, so
  * the pack says its "format" in discordsync-pack.json and in the list entry this script prints,
  * the pack always carries assets/discordsync/recipes/inventory.tsv (a comment-only file when no --recipes is given),
    which those versions refuse to install, and
  * the list entry belongs in the "packs2" array of packs/inventory-icons.json, never in "packs", the only array those
    versions read.

The recipes file is checked with the rules of DiscordSync's own parser (InventoryRecipes): a line it would skip, a file
over 4 MiB or more than 100,000 recipes is an error, and "Recipes: N stored / M skipped" says what it will really keep.
--allow-skipped-recipes packs a file with skipped lines anyway (they are listed, the first 20).

The pack is written to a temporary file next to OUTPUT and moved onto it only when every picture was read and the new ZIP
checks out, so a damaged source never replaces a good pack.
"""

import argparse
import base64
import collections
import hashlib
import json
import os
import re
import sys
import tempfile
import zlib
from pathlib import Path
from zipfile import BadZipFile, ZIP_DEFLATED, ZipFile, ZipInfo


PREFIX = "assets/discordsync/textures/inventory/"
METADATA = "discordsync-pack.json"
RECIPES_ENTRY = "assets/discordsync/recipes/inventory.tsv"
SAFE_ID = re.compile(r"[A-Za-z0-9._-]{1,64}")
# The newest pack format this script knows how to write; DiscordSync's InventoryIconPack.SUPPORTED_FORMAT must match.
MAX_FORMAT = 3
RECIPE_KEY = re.compile(r"[A-Za-z0-9_-]*")
PLACEHOLDER_RECIPES = (
    "# DiscordSync icon recipes: registry<TAB>meta<TAB>nbtKey<TAB>spec (spec starts with cube;, sprite; or box;)\n"
    "# This pack has no recipes. The file is here because only DiscordSync versions that know slim packs may install it.\n"
)

# What DiscordSync reads of a recipes file (InventoryRecipes in core): a bigger file or more recipes is refused there.
RECIPES_MAX_BYTES = 4 * 1024 * 1024
RECIPES_MAX_COUNT = 100000
RECIPE_MAX_LINE = 8192      # UTF-16 characters of a line, as InventoryRecipes.MAX_LINE_LENGTH
RECIPE_MAX_LAYERS = 8       # per face
RECIPE_BOX_LIMIT = 4.0      # |corner| of a box
RECIPES_LISTED = 20         # how many skipped lines are named, as InventoryRecipes.MAX_REPORTED


class PackError(ValueError):
    """Something in the inputs is wrong; the message says what and where."""


def encode_registry(registry):
    """The directory name of a registry name inside the pack: base64url without padding."""
    return base64.urlsafe_b64encode(registry.encode("utf-8")).decode("ascii").rstrip("=")


def decode_registry(directory):
    """The registry name of a pack directory name, or the name itself when it is not base64url."""
    try:
        padded = directory + "=" * (-len(directory) % 4)
        return base64.urlsafe_b64decode(padded.encode("ascii")).decode("utf-8")
    except (ValueError, UnicodeError):
        return directory


def icon_path(registry, meta, nbt_key=""):
    """The pack path of the picture of one item variant."""
    name = str(meta) + ("-" + nbt_key if nbt_key else "")
    return PREFIX + encode_registry(registry) + "/" + name + ".png"


def parse_omit(lines, source="the omit list"):
    """The pack paths a list of omit lines names. A line is a pack path (with or without the leading
    assets/discordsync/textures/inventory/), or 'registry<TAB>meta<TAB>nbtKey' (nbtKey may be empty or absent).
    Blank lines and lines starting with # are ignored."""
    omitted = set()
    for number, raw in enumerate(lines, 1):
        line = raw.rstrip("\r\n")
        if not line.strip() or line.lstrip().startswith("#"):
            continue
        where = "%s, line %d" % (source, number)
        if "\t" in line:
            parts = line.split("\t")
            if len(parts) > 3 or not parts[0].strip():
                raise PackError("%s: expected registry<TAB>meta<TAB>nbtKey, got %r" % (where, line))
            registry, meta = parts[0].strip(), parts[1].strip()
            nbt_key = parts[2].strip() if len(parts) == 3 else ""
            # str.isdigit() accepts superscripts and int() then fails on them: only the digits 0-9 are a number here
            if not re.fullmatch(r"[0-9]+", meta):
                raise PackError("%s: the meta %r is not a number" % (where, meta))
            if nbt_key and not RECIPE_KEY.fullmatch(nbt_key):
                raise PackError("%s: the nbtKey %r has characters a picture name cannot have" % (where, nbt_key))
            omitted.add(icon_path(registry, int(meta), nbt_key))
        else:
            path = line.strip().replace("\\", "/")
            if not path.startswith("assets/"):
                path = PREFIX + path
            if not path.startswith(PREFIX) or not path.endswith(".png") or ".." in path.split("/"):
                raise PackError("%s: %r is not the path of a picture in the pack" % (where, line))
            omitted.add(path)
    return omitted


# ------------------------------------------------------------------------------------------------------------- recipes
#
# What follows mirrors InventoryRecipes.parse / parseSpec of the core module (core/.../item/InventoryRecipes.java) rule by
# rule, because DiscordSync quietly skips a line that does not follow them: a recipe counted here is a recipe drawn there.
# scripts/tests/test_icon_tools.py runs both parsers over the same tricky lines and fails when they disagree. Where this is
# knowingly stricter than the Java: a file that is not valid UTF-8 is refused (Java decodes it with replacement
# characters), and a trailing U+180E is not whitespace here (it is on Java 8 only).


class RecipeLineError(ValueError):
    """A recipe line that DiscordSync would skip; the message says why."""


# stored: the recipes DiscordSync keeps; skipped: how many lines it would skip; listed: (line number, reason) of the
# first RECIPES_LISTED of those.
RecipeScan = collections.namedtuple("RecipeScan", "stored skipped listed")

# Java's String.trim() removes everything up to U+0020; the end of a line is stripped with Character.isWhitespace(),
# which is narrower than str.isspace(): the separators U+001C-U+001F and U+2028/U+2029 count, no-break spaces and
# U+0085 do not.
_TRIM = "".join(chr(code) for code in range(0x21))
_WHITESPACE = frozenset(
    [chr(code) for code in (0x09, 0x0A, 0x0B, 0x0C, 0x0D, 0x1C, 0x1D, 0x1E, 0x1F, 0x20, 0x1680, 0x2028, 0x2029, 0x205F,
                            0x3000)]
    + [chr(code) for code in range(0x2000, 0x200B) if code != 0x2007])
_REGISTRY = re.compile(r"[^ \t\n\x0b\f\r]+")  # Java's [^\s]+: \s is only these six characters there
_INTEGER = re.compile(r"[+-]?\d+")            # Integer.parseInt: \d is every Unicode decimal digit, like Character.digit
_TEXTURE = re.compile(r"(?:[A-Za-z0-9_.-]+:)?[A-Za-z0-9_.-]+(?:/[A-Za-z0-9_.-]+)*")
_TINT = re.compile(r"[0-9A-Fa-f]{6}")
# Double.parseDouble: a decimal or a hexadecimal floating point literal with an optional f/F/d/D suffix
_DECIMAL = re.compile(r"[+-]?(?:[0-9]+\.?[0-9]*|\.[0-9]+)(?:[eE][+-]?[0-9]+)?[fFdD]?")
_HEXADECIMAL = re.compile(r"[+-]?0[xX](?:[0-9a-fA-F]+\.?|[0-9a-fA-F]*\.[0-9a-fA-F]+)[pP][+-]?[0-9]+[fFdD]?")
_INVENTORY_TEXTURES = "discordsync:inventory/"


def _strip_end(line):
    end = len(line)
    while end > 0 and line[end - 1] in _WHITESPACE:
        end -= 1
    return line[:end]


def _java_length(line):
    """The length of a line in UTF-16 characters, what Java counts."""
    if len(line) * 2 <= RECIPE_MAX_LINE:  # at most two characters per character: no need to count exactly
        return len(line)
    return len(line.encode("utf-16-le", "surrogatepass")) // 2


def _java_int(text):
    if not _INTEGER.fullmatch(text):
        raise RecipeLineError("the meta value %r is not an integer" % text)
    value = int(text)
    if not -2 ** 31 <= value < 2 ** 31:
        raise RecipeLineError("the meta value %r is not an integer" % text)
    return value


def _java_double(text, what):
    """The number of a decimal or hexadecimal literal as Double.parseDouble reads it; NaN and infinity are errors."""
    try:
        if _DECIMAL.fullmatch(text):
            value = float(text.rstrip("fFdD"))
        elif _HEXADECIMAL.fullmatch(text):
            value = float.fromhex(text.rstrip("fFdD"))
        else:
            raise ValueError(text)
    except (ValueError, OverflowError):
        raise RecipeLineError("%s %r is not a number" % (what, text))
    if value != value or value in (float("inf"), float("-inf")):
        raise RecipeLineError("%s %r is not a number" % (what, text))
    return value


def _check_texture(name):
    if not _TEXTURE.fullmatch(name):
        raise RecipeLineError("%r is not a texture name (domain:path, made of letters, digits and _ . : / -)" % name)
    if any(segment in (".", "..") for segment in name[name.find(":") + 1:].split("/")):
        raise RecipeLineError("%r is not a texture name (. and .. are not allowed)" % name)
    if name.lower().startswith(_INVENTORY_TEXTURES):  # a recipe may only name real textures, never a captured picture
        raise RecipeLineError("%r names a captured inventory picture, not a texture" % name)


def _check_layer(token):
    names = token
    hash_at = token.find("#")
    if hash_at >= 0:
        names = token[:hash_at]
        color = token[hash_at + 1:]
        if not _TINT.fullmatch(color):
            raise RecipeLineError("the tint %r of layer %r is not #RRGGBB" % ("#" + color, token))
    if not names:
        raise RecipeLineError("a layer has no texture name")
    for candidate in names.split("|"):
        _check_texture(candidate)


def _check_face(text):
    tokens = text.split(",")
    if len(tokens) > RECIPE_MAX_LAYERS:
        raise RecipeLineError("a face has %d layers, at most %d are allowed" % (len(tokens), RECIPE_MAX_LAYERS))
    for token in tokens:
        _check_layer(token.strip(_TRIM))


def _check_spec(spec):
    parts = spec.split(";")
    kind = parts[0].strip(_TRIM)
    forms = {"cube": (5, "cube;<height>;<top>;<left>;<right>"), "sprite": (2, "sprite;<layers>"),
             "box": (5, "box;<x0>,<y0>,<z0>,<x1>,<y1>,<z1>;<top>;<left>;<right>")}
    if kind not in forms:
        raise RecipeLineError("the spec must start with cube;, sprite; or box; but starts with %r"
                              % (kind[:12] + "..." if len(kind) > 12 else kind))
    count, form = forms[kind]
    if len(parts) != count:
        raise RecipeLineError("a %s spec is %s but has %d parts" % (kind, form, len(parts)))
    if kind == "cube":
        height = _java_double(parts[1].strip(_TRIM), "the cube height")
        if not 0.0 < height <= 1.0:
            raise RecipeLineError("the cube height %s is not in (0, 1]" % parts[1].strip(_TRIM))
    elif kind == "box":
        corners = parts[1].split(",")
        if len(corners) != 6:
            raise RecipeLineError("a box needs 6 comma separated numbers x0,y0,z0,x1,y1,z1")
        for corner in corners:
            if abs(_java_double(corner.strip(_TRIM), "a box corner")) > RECIPE_BOX_LIMIT:
                raise RecipeLineError("the box corner %s is outside -%g..%g"
                                      % (corner.strip(_TRIM), RECIPE_BOX_LIMIT, RECIPE_BOX_LIMIT))
    for face in parts[(1 if kind == "sprite" else 2):]:
        _check_face(face)


def _check_line(line):
    """The key (registry, meta, nbtKey) of a line DiscordSync accepts; raises RecipeLineError for one it skips."""
    if _java_length(line) > RECIPE_MAX_LINE:
        raise RecipeLineError("the line is longer than %d characters" % RECIPE_MAX_LINE)
    columns = line.split("\t")
    if len(columns) != 4:
        raise RecipeLineError("expected 4 tab separated columns (registry, meta, nbtKey, spec) but found %d"
                              % len(columns))
    registry = columns[0].strip(_TRIM)
    if not _REGISTRY.fullmatch(registry):
        raise RecipeLineError("the registry name %r is not valid" % registry)
    meta = _java_int(columns[1].strip(_TRIM))
    nbt_key = columns[2].strip(_TRIM)
    if not RECIPE_KEY.fullmatch(nbt_key):
        raise RecipeLineError("the nbt key %r has characters other than letters, digits, _ and -" % nbt_key)
    _check_spec(columns[3].strip(_TRIM))
    return registry, meta, nbt_key


def scan_recipes(text):
    """Reads the text of a recipes file the way InventoryRecipes.parse does: split at \\n only (a \\r, U+2028 or U+0085 is no
    line break), one leading byte order mark dropped, the end of every line stripped, blank lines and # comments ignored.
    Returns a RecipeScan; a line that is not a valid recipe, or the second one for the same (registry, meta, nbtKey), is
    counted as skipped."""
    if text.startswith("\ufeff"):
        text = text[1:]
    seen = set()
    skipped = 0
    listed = []
    for number, raw in enumerate(text.split("\n"), 1):
        line = _strip_end(raw)
        if not line or line.strip(_TRIM).startswith("#"):
            continue
        try:
            key = _check_line(line)
            if key in seen:
                raise RecipeLineError("there is a recipe for %s meta %d%s already"
                                      % (key[0], key[1], " nbt " + key[2] if key[2] else ""))
            seen.add(key)
        except RecipeLineError as e:
            skipped += 1
            if len(listed) < RECIPES_LISTED:
                listed.append((number, str(e)))
    return RecipeScan(len(seen), skipped, listed)


def describe_skipped(scan, source):
    """The skipped lines of a RecipeScan, one per line of text, as 'source, line N: reason'."""
    lines = ["%s, line %d: %s" % (source, number, reason) for number, reason in scan.listed]
    if scan.skipped > len(scan.listed):
        lines.append("... and %d more" % (scan.skipped - len(scan.listed)))
    return "\n".join("  " + line for line in lines)


def check_recipes(data, source="the recipes", allow_skipped=False):
    """Checks a recipes file (its bytes, or its text) against what DiscordSync accepts and returns the RecipeScan.
    A PackError says what is wrong: the file is bigger than RECIPES_MAX_BYTES, is not UTF-8, has more than
    RECIPES_MAX_COUNT recipe lines, or lines that DiscordSync would skip (the first RECIPES_LISTED are named) unless
    allow_skipped is set."""
    if isinstance(data, str):
        text = data
        size = len(data.encode("utf-8", "surrogatepass"))
    else:
        size = len(data)
    if size > RECIPES_MAX_BYTES:
        raise PackError("%s is %s bytes, more than the %s DiscordSync reads" % (
            source, "{:,}".format(size), "{:,}".format(RECIPES_MAX_BYTES)))
    if not isinstance(data, str):
        try:
            text = data.decode("utf-8")
        except UnicodeDecodeError as e:
            raise PackError("%s is not UTF-8 text: %s" % (source, e))
    scan = scan_recipes(text)
    if scan.stored + scan.skipped > RECIPES_MAX_COUNT:
        raise PackError("%s has %s recipe lines, more than the %s DiscordSync reads" % (
            source, "{:,}".format(scan.stored + scan.skipped), "{:,}".format(RECIPES_MAX_COUNT)))
    if scan.skipped and not allow_skipped:
        raise PackError("%s: %s of %s recipe lines would be skipped by DiscordSync (the first %d are listed; "
                        "--allow-skipped-recipes packs the file anyway):\n%s"
                        % (source, "{:,}".format(scan.skipped), "{:,}".format(scan.stored + scan.skipped),
                           len(scan.listed), describe_skipped(scan, source)))
    return scan


def validate_recipes(data, source="the recipes", allow_skipped=False):
    """check_recipes, returning the number of recipes DiscordSync will keep."""
    return check_recipes(data, source, allow_skipped).stored


def format_size(count):
    return "%.1f MB" % (count / (1024.0 * 1024.0))


def build_parser():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("source", type=Path, help="jar or ZIP containing captured inventory PNGs")
    parser.add_argument("output", type=Path, help="path for the standalone ZIP")
    parser.add_argument("--id", help="the pack's id, for example gtnh-2.9.2 (letters, digits, . _ -)")
    parser.add_argument("--name", help="the pack's display name, for example 'GT New Horizons 2.9.2'")
    parser.add_argument("--revision", type=int, help="1 for the first upload of the pack, raised for each new one")
    parser.add_argument("--minecraft", default="", help="the Minecraft version the pack is for, for the manifest entry")
    parser.add_argument("--url", default="", help="where the ZIP will be published, for the manifest entry")
    parser.add_argument("--notes", default="", help="what changed in this revision, for the manifest entry")
    parser.add_argument("--omit", type=Path, help="a file listing the pictures to leave out, one per line: a pack path "
                        "or registry<TAB>meta<TAB>nbtKey (# comments allowed)")
    parser.add_argument("--recipes", type=Path, help="a TSV of icon recipes (registry, meta, nbtKey, spec), stored as "
                        + RECIPES_ENTRY)
    parser.add_argument("--allow-skipped-recipes", action="store_true",
                        help="pack the --recipes file even when it has lines DiscordSync would skip (they are listed "
                        "as a warning); without this such a file is an error")
    parser.add_argument("--format", type=int, help="the pack format: 1 captured PNGs only (every DiscordSync), 2 slim "
                        "(needs DiscordSync with run time drawing), 3 slim with the chest, round microblock and other newer models "
                        "left out too. Default %d with --omit or --recipes, else 1" % MAX_FORMAT)
    return parser


def write_pack(output, write):
    """Calls write(temporary path) for a new file next to output, checks that the ZIP it wrote is sound and only then
    moves it onto output, so that output is never a half written pack: whatever goes wrong, the old output (if any) is
    left as it was and the temporary file is removed."""
    handle, temporary = tempfile.mkstemp(prefix=output.name + ".", suffix=".part", dir=str(output.parent))
    os.close(handle)
    try:
        write(temporary)
        with ZipFile(temporary) as written:
            damaged = written.testzip()
        if damaged is not None:
            raise PackError("the new ZIP is damaged at %s" % damaged)
        os.replace(temporary, output)
    except BaseException:
        try:
            os.unlink(temporary)
        except OSError:
            pass
        raise


def main(argv=None):
    parser = build_parser()
    args = parser.parse_args(argv)
    if args.source.resolve() == args.output.resolve():
        parser.error("the source and output must be different files")
    described = [args.id, args.name, args.revision]
    if any(value is not None for value in described) and any(value is None for value in described):
        parser.error("--id, --name and --revision go together")
    if args.id is not None:
        if not SAFE_ID.fullmatch(args.id):
            parser.error("--id may only hold letters, digits, '.', '_' and '-' (64 at most)")
        if args.revision < 1:
            parser.error("--revision must be 1 or more")

    slim = args.omit is not None or args.recipes is not None
    pack_format = args.format if args.format is not None else (MAX_FORMAT if slim else 1)
    if not 1 <= pack_format <= MAX_FORMAT:
        parser.error("--format must be between 1 and %d" % MAX_FORMAT)
    if slim and pack_format < 2:
        parser.error("--omit and --recipes make a slim pack, which needs --format 2 or newer: a format 1 pack goes to every "
                     "DiscordSync version, and the old ones cannot draw what it leaves out")
    if pack_format > 1 and args.id is None:
        parser.error("a pack of format %d must say which pack it is: give --id, --name and --revision" % pack_format)

    try:
        omitted = set()
        if args.omit is not None:
            omitted = parse_omit(args.omit.read_text(encoding="utf-8").splitlines(), str(args.omit))
        recipes_data = None
        recipe_scan = None
        if args.recipes is not None:
            # the bytes, not read_text: that would turn a lone \r into a line break, which DiscordSync does not
            if args.recipes.stat().st_size > RECIPES_MAX_BYTES:
                raise PackError("%s is bigger than the %s bytes DiscordSync reads" % (
                    args.recipes, "{:,}".format(RECIPES_MAX_BYTES)))
            recipes_data = args.recipes.read_bytes()
            recipe_scan = check_recipes(recipes_data, str(args.recipes), args.allow_skipped_recipes)
        elif pack_format > 1:
            recipes_data = PLACEHOLDER_RECIPES.encode("utf-8")
    except (OSError, UnicodeDecodeError, PackError) as e:
        parser.error(str(e))

    try:
        source_zip = ZipFile(args.source)
    except (OSError, BadZipFile) as e:
        parser.error("cannot read %s as a ZIP: %s" % (args.source, e))
    with source_zip as source:
        listed = [info for info in source.infolist()
                  if info.filename.startswith(PREFIX) and info.filename.endswith(".png")]
        infos = {info.filename: info for info in listed}
        names = sorted(infos)
        if not names or len(names) != len(listed):
            parser.error("the source must contain inventory PNGs with unique paths")
        unknown = sorted(omitted.difference(infos))
        kept = [name for name in names if name not in omitted]
        if not kept:
            parser.error("--omit leaves no pictures in the pack")
        before_bytes = sum(infos[name].file_size for name in names)
        after_bytes = sum(infos[name].file_size for name in kept)
        args.output.parent.mkdir(parents=True, exist_ok=True)

        def write(path):
            with ZipFile(path, "w") as output:
                if args.id is not None:
                    metadata = {"id": args.id, "name": args.name, "revision": args.revision}
                    if pack_format > 1:
                        metadata["format"] = pack_format
                    output.writestr(ZipInfo(METADATA), json.dumps(metadata, indent=2) + "\n")
                if recipes_data is not None:
                    recipes_info = ZipInfo(RECIPES_ENTRY)
                    recipes_info.compress_type = ZIP_DEFLATED
                    output.writestr(recipes_info, recipes_data)
                for name in kept:  # every picture is read (and its CRC checked) exactly once, here
                    try:
                        data = source.read(name)
                    except (BadZipFile, zlib.error, EOFError, RuntimeError, NotImplementedError) as e:
                        raise PackError("cannot read %s from %s: %s" % (name, args.source, e))
                    output.writestr(ZipInfo(name), data)

        try:
            write_pack(args.output, write)
        except (OSError, BadZipFile, PackError) as e:
            parser.error("%s was not written (a pack that already exists there is untouched): %s" % (args.output, e))
        before_zip = args.source.stat().st_size
    after_zip = args.output.stat().st_size

    print("Wrote {:,} icons to {}".format(len(kept), args.output))
    print("Before: %s icons, %s of PNG data (source ZIP %s)"
          % ("{:,}".format(len(names)), format_size(before_bytes), format_size(before_zip)))
    print("After:  %s icons, %s of PNG data (this ZIP %s)"
          % ("{:,}".format(len(kept)), format_size(after_bytes), format_size(after_zip)))
    if args.omit is not None:
        print("Omitted %s icons (%s of PNG data, %.1f%%)"
              % ("{:,}".format(len(names) - len(kept)), format_size(before_bytes - after_bytes),
                 100.0 * (before_bytes - after_bytes) / max(1, before_bytes)))
    if recipe_scan is not None:
        print("Recipes: %s stored / %s skipped" % ("{:,}".format(recipe_scan.stored), "{:,}".format(recipe_scan.skipped)))
        if recipe_scan.skipped:
            print("WARNING: DiscordSync skips %s lines of %s (--allow-skipped-recipes):\n%s"
                  % ("{:,}".format(recipe_scan.skipped), args.recipes, describe_skipped(recipe_scan, args.recipes)),
                  file=sys.stderr)
    if unknown:
        print("WARNING: %s omitted entries are not in the source (first: %s)"
              % ("{:,}".format(len(unknown)), ", ".join(unknown[:3])), file=sys.stderr)

    if args.id is not None:
        data = args.output.read_bytes()
        entry = {
            "id": args.id,
            "name": args.name,
            "minecraft": args.minecraft,
            "revision": args.revision,
            "url": args.url,
            "sha256": hashlib.sha256(data).hexdigest(),
            "size": len(data),
            "notes": args.notes,
        }
        if pack_format > 1:
            entry["format"] = pack_format
        array = "packs2" if pack_format > 1 else "packs"
        print('Entry for the "%s" array of packs/inventory-icons.json:' % array)
        print(json.dumps(entry, indent=2))
        if pack_format > 1:
            print('Put it in "packs2", NOT "packs": DiscordSync 0.4.5 and older read only "packs", take the highest '
                  "revision of the installed pack's id and ignore fields they do not know, so they would install this "
                  "pack and show blank icons. Continue the revision numbers of the pack it slims down.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
