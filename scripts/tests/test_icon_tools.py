"""Tests of scripts/package-inventory-icons.py and scripts/compare-icon-renders.py.

Run from the repository root:  python -m unittest discover -s scripts/tests
(needs Pillow and numpy; nothing here touches the network or the real icon packs). JavaParserAgreementTest also runs the
real recipes parser of the core module when a JDK 11+ and core/build/classes/java/main (./gradlew :core:compileJava)
exist, and says so when it is skipped.
"""

import contextlib
import csv
import importlib.util
import io
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
import unittest
import zipfile
from pathlib import Path

import numpy as np
from PIL import Image

SCRIPTS = Path(__file__).resolve().parent.parent


def load_script(module_name, file_name):
    spec = importlib.util.spec_from_file_location(module_name, SCRIPTS / file_name)
    module = importlib.util.module_from_spec(spec)
    sys.modules[module_name] = module
    spec.loader.exec_module(module)
    return module


pack = load_script("package_inventory_icons", "package-inventory-icons.py")
cmp = load_script("compare_icon_renders", "compare-icon-renders.py")

PREFIX = pack.PREFIX


# ---------------------------------------------------------------------------------------------------- helpers


def png(array):
    buffer = io.BytesIO()
    Image.fromarray(array, "RGBA").save(buffer, "PNG")
    return buffer.getvalue()


def textured(seed, box=(8, 8, 56, 56)):
    """A 64x64 picture: an opaque box of random colours (so that any move or change shows) on transparency."""
    random = np.random.RandomState(seed)
    array = np.zeros((64, 64, 4), dtype=np.uint8)
    y0, x0, y1, x1 = box
    array[y0:y1, x0:x1, :3] = random.randint(30, 226, (y1 - y0, x1 - x0, 3))
    array[y0:y1, x0:x1, 3] = 255
    return array


def shifted(array, dy, dx):
    """The picture moved by (dy, dx) pixels, what moves out of the frame lost and transparency moved in."""
    out = np.zeros_like(array)
    height, width = array.shape[:2]
    out[max(dy, 0):height + min(dy, 0), max(dx, 0):width + min(dx, 0)] = \
        array[max(-dy, 0):height + min(-dy, 0), max(-dx, 0):width + min(-dx, 0)]
    return out


def write_zip(path, files):
    with zipfile.ZipFile(path, "w") as out:
        for name, data in files.items():
            out.writestr(name, data)


def entry(registry, name):
    return PREFIX + pack.encode_registry(registry) + "/" + name


def printed_entry(stdout):
    """The list entry the packaging script printed (advice may follow it)."""
    return json.JSONDecoder().raw_decode(stdout[stdout.index("{"):])[0]


def run_main(module, argv):
    out, err = io.StringIO(), io.StringIO()
    with contextlib.redirect_stdout(out), contextlib.redirect_stderr(err):
        try:
            code = module.main(argv)
        except SystemExit as e:
            code = e.code
    return code, out.getvalue(), err.getvalue()


class TempDirTestCase(unittest.TestCase):
    def setUp(self):
        self._temp = tempfile.TemporaryDirectory()
        self.addCleanup(self._temp.cleanup)
        self.dir = Path(self._temp.name)


# ---------------------------------------------------------------------------------------------------- omit lists


class OmitListTest(unittest.TestCase):
    def test_a_pack_path_names_itself_with_or_without_the_inventory_prefix(self):
        full = PREFIX + "YQ/0.png"
        omitted = pack.parse_omit([full + "\n", "YQ/1.png\n", "YQ\\2-" + "a" * 64 + ".png\r\n"])
        self.assertEqual(omitted, {full, PREFIX + "YQ/1.png", PREFIX + "YQ/2-" + "a" * 64 + ".png"})

    def test_a_tab_separated_entry_names_the_registry_unencoded(self):
        key = "0123456789abcdef" * 4
        omitted = pack.parse_omit(["gregtech:gt.blockmachines\t5\t\n", "BuildCraft|Transport:pipeFacade\t0\t" + key + "\n",
                                   "ExtraUtilities:microblocks\t3\n"])
        self.assertEqual(omitted, {
            entry("gregtech:gt.blockmachines", "5.png"),
            entry("BuildCraft|Transport:pipeFacade", "0-" + key + ".png"),
            entry("ExtraUtilities:microblocks", "3.png"),
        })

    def test_blank_lines_and_comments_are_ignored(self):
        self.assertEqual(pack.parse_omit(["# a comment\n", "\n", "   \n", "  # indented\n", "YQ/0.png\n"]),
                         {PREFIX + "YQ/0.png"})

    def test_a_line_that_is_nothing_usable_says_which_line(self):
        for bad in ["mod:a\tseven\t", "mod:a\t1\t2\t3", "\t1\t", "YQ/0.txt", "../YQ/0.png", "assets/other/YQ/0.png",
                    "mod:a\t1\thas space"]:
            with self.subTest(bad=bad):
                with self.assertRaises(pack.PackError) as caught:
                    pack.parse_omit(["# ok\n", bad + "\n"], "omit.txt")
                self.assertIn("omit.txt, line 2", str(caught.exception))

    def test_a_meta_is_ascii_digits_only_and_anything_else_is_a_pack_error_not_a_crash(self):
        # str.isdigit() is true for a superscript two, and int() then raises a bare ValueError
        for meta in ["\u00b2", "1\u00b2", "\u0663", "\uff11", "-1", "1.5", "+1", "0x1", "1_0", " ", "\u2460"]:
            with self.subTest(meta=meta):
                with self.assertRaises(pack.PackError) as caught:
                    pack.parse_omit(["# ok\n", "mod:a\t%s\t\n" % meta], "omit.txt")
                self.assertIn("omit.txt, line 2", str(caught.exception))
        self.assertEqual(pack.parse_omit(["mod:a\t007\t\n"]), {entry("mod:a", "7.png")})

    def test_the_encoding_round_trips_registries_with_special_characters(self):
        for registry in ["minecraft:stone", "BuildCraft|Transport:pipeFacade", "mod:ü-name", "a" * 70]:
            self.assertEqual(pack.decode_registry(pack.encode_registry(registry)), registry)
        self.assertNotIn("=", pack.encode_registry("x"))


# ---------------------------------------------------------------------------------------------------- recipes


VALID_SPEC = "sprite;mod:items/x"


def recipe(registry="a:b", meta="1", nbt="", spec=VALID_SPEC):
    return "%s\t%s\t%s\t%s" % (registry, meta, nbt, spec)


class RecipesTest(unittest.TestCase):
    GOOD = ("# registry\tmeta\tnbtKey\tspec\n"
            "\n"
            "gregtech:gt.blockmachines\t1000\t\tcube;1;mod:blocks/top;mod:blocks/side;mod:blocks/bottom\n"
            "ExtraUtilities:microblocks\t3\t" + "ab" * 32 + "\tsprite;mod:items/thing\n"
            "BuildCraft|Transport:pipeFacade\t0\t\tcube;0.5;minecraft:blocks/stone;minecraft:blocks/stone;"
            "minecraft:blocks/stone\n")

    def skipped(self, text):
        scan = pack.scan_recipes(text)
        return scan.stored, scan.skipped

    def test_a_good_file_counts_its_recipes(self):
        self.assertEqual(pack.validate_recipes(self.GOOD), 3)
        self.assertEqual(pack.scan_recipes(self.GOOD), pack.RecipeScan(3, 0, []))

    def test_crlf_line_endings_are_fine(self):
        self.assertEqual(pack.validate_recipes(self.GOOD.replace("\n", "\r\n")), 3)

    def test_an_empty_or_comment_only_file_has_no_recipes(self):
        self.assertEqual(pack.validate_recipes(""), 0)
        self.assertEqual(pack.validate_recipes(pack.PLACEHOLDER_RECIPES), 0)

    def test_every_line_needs_four_columns(self):
        for line in ["a:b\t1\tcube;x", "a:b\t1\t\tcube;x\textra", "just text"]:
            with self.subTest(line=line):
                with self.assertRaises(pack.PackError) as caught:
                    pack.validate_recipes("# c\n" + line + "\n", "r.tsv")
                self.assertIn("r.tsv, line 2", str(caught.exception))
                self.assertIn("4", str(caught.exception))

    def test_box_recipes_are_accepted(self):
        self.assertEqual(pack.validate_recipes(
            "a:b\t1\t\tbox;0.0,0.4375,0.4375,1.0,0.5625,0.5625;mod:t#5050FA;mod:t#5050FA;mod:t#5050FA\n"), 1)

    def test_the_spec_starts_with_cube_sprite_or_box_and_has_the_parts_of_its_kind(self):
        for spec in ["plane;x", "cube", "cube;", "cube;   ", "Cube;x", "", "sprite", "box", "box;", "Box;x",
                     "sprite;", "sprite;a:b;c:d", "cube;1;a:b;c:d", "cube;1;a:b;c:d;e:f;g:h", "box;0,0,0,1,1,1;a:b;c:d",
                     "cube;1;a:b;c:d;"]:
            with self.subTest(spec=spec):
                with self.assertRaises(pack.PackError):
                    pack.validate_recipes(recipe(spec=spec) + "\n")

    def test_the_meta_is_an_integer_and_the_key_a_plain_token(self):
        for meta, key in [("x", ""), ("", ""), ("1.5", ""), ("1", "sl/ash"), ("1", "caf\u00e9"),
                          ("2147483648", ""), ("-2147483649", "")]:
            with self.subTest(meta=meta, key=key):
                with self.assertRaises(pack.PackError):
                    pack.validate_recipes(recipe(meta=meta, nbt=key) + "\n")
        # DiscordSync reads Integer.parseInt: a negative or signed meta is fine there
        for meta in ["-1", "+7", "007", "2147483647", "-2147483648"]:
            with self.subTest(meta=meta):
                self.assertEqual(pack.validate_recipes(recipe(meta=meta) + "\n"), 1)

    def test_the_registry_has_no_whitespace_inside_and_is_trimmed(self):
        for registry in ["", "\x01\x02", "a b:c", "a:b c"]:
            with self.subTest(registry=repr(registry)):
                with self.assertRaises(pack.PackError):
                    pack.validate_recipes(recipe(registry=registry) + "\n")
        # padding is trimmed (so the padded and the plain name are the same recipe)
        self.assertEqual(pack.validate_recipes(recipe(registry=" a:b ") + "\n"), 1)
        with self.assertRaises(pack.PackError):
            pack.validate_recipes(recipe(registry=" a:b ") + "\n" + recipe(registry="a:b") + "\n")

    def test_one_variant_does_not_get_two_recipes(self):
        with self.assertRaises(pack.PackError) as caught:
            pack.validate_recipes(recipe(meta="1") + "\n" + recipe(meta="1", spec="cube;1;a:b;c:d;e:f") + "\n")
        self.assertIn("line 2", str(caught.exception))
        # other variants are fine
        pack.validate_recipes(recipe(meta="1") + "\n" + recipe(meta="2") + "\n" + recipe(meta="1", nbt="k") + "\n")
        # the same number written two ways is the same variant
        for other in ["01", "+1"]:
            with self.assertRaises(pack.PackError):
                pack.validate_recipes(recipe(meta="1") + "\n" + recipe(meta=other) + "\n")

    # --- what the review found the validator accepted and DiscordSync skips

    def test_a_bad_tint_is_not_a_recipe(self):
        for layer in ["x:y#GGGGGG", "x:y#FFF", "x:y#12345678", "x:y##ffffff", "#ffffff", "x:y#"]:
            with self.subTest(layer=layer):
                self.assertEqual(self.skipped(recipe(spec="sprite;" + layer) + "\n"), (0, 1))
        self.assertEqual(self.skipped(recipe(spec="sprite;x:y#ffAA00") + "\n"), (1, 0))

    def test_the_review_example_of_the_wrong_arity_is_not_a_recipe(self):
        # the grammar the old tests used for their samples; the runtime wants cube;<height>;<top>;<left>;<right>
        self.assertEqual(self.skipped(recipe(spec="cube;top=a;side=b;bottom=c") + "\n"), (0, 1))
        self.assertEqual(self.skipped(recipe(spec="cube;1;a:b;c:d;e:f") + "\n"), (1, 0))

    def test_a_space_in_the_registry_is_not_a_recipe(self):
        self.assertEqual(self.skipped(recipe(registry="a b:c") + "\n"), (0, 1))

    def test_only_a_line_feed_ends_a_line(self):
        # str.splitlines() would make two recipes of each of these; the runtime reads one line of seven columns
        for separator in ["\r", "\u2028", "\u2029", "\u0085", "\x0b", "\x0c", "\x1c"]:
            with self.subTest(separator=repr(separator)):
                text = recipe(meta="1") + separator + recipe(meta="2") + "\n"
                self.assertEqual(self.skipped(text), (0, 1))
                with self.assertRaises(pack.PackError):
                    pack.validate_recipes(text)
        self.assertEqual(self.skipped(recipe(meta="1") + "\n" + recipe(meta="2") + "\r\n"), (2, 0))

    def test_a_trailing_carriage_return_a_byte_order_mark_and_trailing_space_are_dropped_like_the_runtime(self):
        self.assertEqual(self.skipped("\ufeff" + recipe() + "\r\n"), (1, 0))
        # a second mark is no whitespace: it becomes part of the registry name, which is allowed
        self.assertEqual(pack.scan_recipes("\ufeff\ufeff" + recipe() + "\n" + recipe() + "\n"), pack.RecipeScan(2, 0, []))
        self.assertEqual(self.skipped(recipe() + " \t \u2028 \x1f\n"), (1, 0))
        self.assertEqual(self.skipped(recipe() + "\u00a0\n"), (0, 1), "a no-break space is no whitespace to Java")
        self.assertEqual(self.skipped(recipe(spec=" " + VALID_SPEC + "  ") + "\n"), (1, 0))

    def test_comments_are_lines_whose_first_character_above_a_space_is_a_number_sign(self):
        self.assertEqual(self.skipped("# c\n  # c\n\t#c\n\x01# c\n" + recipe() + "\n"), (1, 0))
        self.assertEqual(self.skipped("\u00a0# not a comment\n"), (0, 1))

    def test_the_limits_of_a_line_a_face_and_a_box_are_those_of_the_runtime(self):
        head = recipe(spec="sprite;x:")
        self.assertEqual(self.skipped(head + "y" * (pack.RECIPE_MAX_LINE - len(head)) + "\n"), (1, 0))
        self.assertEqual(self.skipped(head + "y" * (pack.RECIPE_MAX_LINE - len(head) + 1) + "\n"), (0, 1))
        # the runtime counts UTF-16 characters: 4,097 emoji are 8,194 of them
        self.assertEqual(self.skipped(recipe(registry="\U0001f600" * 4097) + "\n"), (0, 1))
        self.assertEqual(self.skipped(recipe(registry="\U0001f600" * 4000) + "\n"), (1, 0))
        layers = lambda n: ",".join("a:b%d" % i for i in range(n))  # noqa: E731
        self.assertEqual(self.skipped(recipe(spec="sprite;" + layers(8)) + "\n"), (1, 0))
        self.assertEqual(self.skipped(recipe(spec="sprite;" + layers(9)) + "\n"), (0, 1))
        self.assertEqual(self.skipped(recipe(spec="cube;1;%s;a:b;a:b" % layers(9)) + "\n"), (0, 1))
        box = lambda corners: recipe(spec="box;%s;a:b;a:b;a:b" % corners) + "\n"  # noqa: E731
        self.assertEqual(self.skipped(box("-4,0,0,4,4,4")), (1, 0))
        self.assertEqual(self.skipped(box("-4.001,0,0,1,1,1")), (0, 1))
        self.assertEqual(self.skipped(box("0,0,0,1,1")), (0, 1))
        self.assertEqual(self.skipped(box("0,0,0,1,1,1,1")), (0, 1))
        self.assertEqual(self.skipped(box("0,0,0,1,1,NaN")), (0, 1))
        for height, ok in [("1", 1), ("0.0625", 1), ("1.0000001", 0), ("0", 0), ("-0.5", 0), ("NaN", 0), ("Infinity", 0),
                           ("1e999", 0), ("", 0), ("1_0", 0), ("1d", 1), ("0x1p0", 1)]:
            with self.subTest(height=height):
                self.assertEqual(self.skipped(recipe(spec="cube;%s;a:b;a:b;a:b" % height) + "\n"), (ok, 1 - ok))

    def test_texture_names_follow_the_runtime_rules(self):
        for name, ok in [("a:b", 1), ("a:b/c.d-e_f", 1), ("plain", 1), ("..:x", 1), ("a:b|c:d", 1), ("a:b/./c", 0),
                         ("a:b/../c", 0), ("a:b:c", 0), ("a:b|", 0), ("|a:b", 0), ("a:b/", 0), ("a:/b", 0),
                         ("a b:c", 0), ("\u00e9:b", 0), ("discordsync:inventory/x", 0), ("DiscordSync:Inventory/x", 0),
                         ("discordsync:inventoryx", 1)]:
            with self.subTest(name=name):
                self.assertEqual(self.skipped(recipe(spec="sprite;" + name) + "\n"), (ok, 1 - ok))

    # --- the file as a whole

    def test_skipped_lines_are_counted_and_the_first_twenty_named(self):
        text = "".join(recipe(meta=str(i)) + "\n" for i in range(5)) + "".join(
            recipe(registry="bad name %d" % i) + "\n" for i in range(25))
        scan = pack.scan_recipes(text)
        self.assertEqual((scan.stored, scan.skipped, len(scan.listed)), (5, 25, 20))
        self.assertEqual(scan.listed[0][0], 6)
        self.assertEqual(scan.listed[-1][0], 25)
        with self.assertRaises(pack.PackError) as caught:
            pack.validate_recipes(text, "r.tsv")
        message = str(caught.exception)
        self.assertIn("25 of 30 recipe lines would be skipped", message)
        self.assertIn("r.tsv, line 6:", message)
        self.assertIn("r.tsv, line 25:", message)
        self.assertNotIn("r.tsv, line 26:", message)
        self.assertIn("and 5 more", message)
        self.assertIn("--allow-skipped-recipes", message)
        self.assertEqual(pack.validate_recipes(text, "r.tsv", allow_skipped=True), 5)

    def test_the_file_may_not_be_bigger_than_the_runtime_reads(self):
        edge = pack.RECIPES_MAX_BYTES
        self.assertEqual(pack.RECIPES_MAX_BYTES, 4 * 1024 * 1024)
        padding = b"#" + b"x" * 1000 + b"\n"
        data = padding * (edge // len(padding))
        data += b"#" * (edge - len(data))
        self.assertEqual(len(data), edge)
        self.assertEqual(pack.validate_recipes(data), 0)
        with self.assertRaises(pack.PackError) as caught:
            pack.validate_recipes(data + b"#", "big.tsv")
        self.assertIn("big.tsv", str(caught.exception))
        with self.assertRaises(pack.PackError):
            pack.validate_recipes(data.decode("ascii") + "#")  # text counts in bytes too
        # multi-byte characters count as bytes, not characters
        with self.assertRaises(pack.PackError):
            pack.validate_recipes(("#" + "\u00e9" * 1000 + "\n").encode("utf-8") * (edge // 1000))

    def test_the_file_may_not_have_more_recipes_than_the_runtime_reads(self):
        self.assertEqual(pack.RECIPES_MAX_COUNT, 100000)
        text = "".join("a:b\t%d\t\tsprite;x:y\n" % i for i in range(pack.RECIPES_MAX_COUNT))
        self.assertEqual(pack.validate_recipes(text), 100000)
        with self.assertRaises(pack.PackError) as caught:
            pack.validate_recipes(text + "a:b\t100000\t\tsprite;x:y\n", "many.tsv")
        self.assertIn("100,001", str(caught.exception))
        self.assertIn("many.tsv", str(caught.exception))

    def test_a_file_that_is_not_utf8_is_refused(self):
        with self.assertRaises(pack.PackError) as caught:
            pack.validate_recipes(b"# caf\xe9\n", "latin.tsv")
        self.assertIn("UTF-8", str(caught.exception))


# ---------------------------------------------------------------------------------------------------- packaging


class PackagingTest(TempDirTestCase):
    def make_source(self):
        files = {
            entry("mod:a", "0.png"): png(textured(1)),
            entry("mod:a", "1.png"): png(textured(2)),
            entry("mod:b", "0.png"): png(textured(3)),
            entry("mod:b", "0-" + "c" * 64 + ".png"): png(textured(4)),
            entry("mod:c", "7.png"): png(textured(5)),
            "assets/minecraft/other.txt": b"ignored",
        }
        source = self.dir / "capture.zip"
        write_zip(source, files)
        return source, files

    def names(self, path):
        with zipfile.ZipFile(path) as z:
            return sorted(z.namelist())

    def test_the_old_invocation_still_writes_the_same_kind_of_pack(self):
        source, files = self.make_source()
        out = self.dir / "pack.zip"

        code, stdout, _ = run_main(pack, [str(source), str(out), "--id", "p", "--name", "P", "--revision", "3",
                                          "--minecraft", "1.7.10", "--url", "https://x.test/p.zip", "--notes", "n"])

        self.assertEqual(code, 0)
        self.assertEqual(self.names(out), sorted(["discordsync-pack.json"] + [n for n in files if n.startswith(PREFIX)]))
        with zipfile.ZipFile(out) as z:
            self.assertEqual(json.loads(z.read("discordsync-pack.json")), {"id": "p", "name": "P", "revision": 3})
            self.assertEqual(z.read(entry("mod:a", "0.png")), files[entry("mod:a", "0.png")])
        listed = printed_entry(stdout)
        self.assertEqual(listed["id"], "p")
        self.assertEqual(listed["revision"], 3)
        self.assertEqual(listed["size"], out.stat().st_size)
        self.assertNotIn("format", listed)
        self.assertIn('"packs"', stdout)
        self.assertNotIn("packs2", stdout)

    def test_a_pack_without_an_id_is_still_possible_when_it_is_not_slim(self):
        source, files = self.make_source()
        out = self.dir / "plain.zip"
        code, _, _ = run_main(pack, [str(source), str(out)])
        self.assertEqual(code, 0)
        self.assertNotIn("discordsync-pack.json", self.names(out))

    def test_omit_leaves_the_listed_pictures_out_and_makes_a_format_2_pack(self):
        source, files = self.make_source()
        omit = self.dir / "omit.txt"
        omit.write_text("# from the comparison\n" + PREFIX + "%s/0.png\n" % pack.encode_registry("mod:a")
                        + "mod:b\t0\t" + "c" * 64 + "\n", encoding="utf-8")
        out = self.dir / "slim.zip"

        code, stdout, stderr = run_main(pack, [str(source), str(out), "--id", "p", "--name", "P", "--revision", "5",
                                               "--omit", str(omit)])

        self.assertEqual(code, 0, stderr)
        names = self.names(out)
        self.assertNotIn(entry("mod:a", "0.png"), names)
        self.assertNotIn(entry("mod:b", "0-" + "c" * 64 + ".png"), names)
        self.assertEqual([n for n in names if n.startswith(PREFIX)],
                         sorted([entry("mod:a", "1.png"), entry("mod:b", "0.png"), entry("mod:c", "7.png")]))
        with zipfile.ZipFile(out) as z:
            self.assertEqual(json.loads(z.read("discordsync-pack.json")),
                             {"id": "p", "name": "P", "revision": 5, "format": pack.MAX_FORMAT})
            recipes = z.read(pack.RECIPES_ENTRY).decode("utf-8")
        self.assertEqual(pack.validate_recipes(recipes), 0, "without --recipes the file is a comment only placeholder")
        self.assertIn("Before: 5 icons", stdout)
        self.assertIn("After:  3 icons", stdout)
        self.assertIn("Omitted 2 icons", stdout)
        listed = printed_entry(stdout)
        self.assertEqual(listed["format"], pack.MAX_FORMAT)
        self.assertIn('"packs2"', stdout)
        self.assertIn("NOT", stdout)

    def test_recipes_are_validated_and_stored(self):
        source, files = self.make_source()
        recipes = self.dir / "recipes.tsv"
        text = "# c\nmod:a\t0\t\tcube;1;mod:blocks/x;mod:blocks/y;mod:blocks/z\nmod:a\t1\t\tsprite;mod:items/y\n"
        recipes.write_bytes(text.encode("utf-8"))  # write_text would turn the line feeds into CR LF on Windows
        out = self.dir / "slim.zip"

        code, stdout, _ = run_main(pack, [str(source), str(out), "--id", "p", "--name", "P", "--revision", "5",
                                          "--recipes", str(recipes)])

        self.assertEqual(code, 0)
        with zipfile.ZipFile(out) as z:
            self.assertEqual(z.read(pack.RECIPES_ENTRY).decode("utf-8"), text)
            self.assertEqual(json.loads(z.read("discordsync-pack.json"))["format"], pack.MAX_FORMAT)
        self.assertEqual(len([n for n in self.names(out) if n.startswith(PREFIX)]), 5, "nothing omitted")
        self.assertIn("Recipes: 2 stored / 0 skipped", stdout)

        recipes.write_bytes(b"mod:a\t0\t\tplane;x\n")
        code, _, stderr = run_main(pack, [str(source), str(self.dir / "bad.zip"), "--id", "p", "--name", "P",
                                          "--revision", "6", "--recipes", str(recipes)])
        self.assertEqual(code, 2)
        self.assertIn("cube;, sprite; or box;", stderr)
        self.assertFalse((self.dir / "bad.zip").exists())

    def test_the_recipes_are_stored_byte_for_byte_and_skipped_lines_stop_the_run_unless_allowed(self):
        source, _ = self.make_source()
        recipes = self.dir / "recipes.tsv"
        # a CR LF file with a byte order mark, one recipe DiscordSync keeps and one (a space in the registry) it skips
        data = b"\xef\xbb\xbf" + (recipe(meta="0") + "\r\n" + recipe(registry="a b:c") + "\r\n").encode("utf-8")
        recipes.write_bytes(data)
        base = [str(source), None, "--id", "p", "--name", "P", "--revision", "5", "--recipes", str(recipes)]

        base[1] = str(self.dir / "refused.zip")
        code, stdout, stderr = run_main(pack, base)
        self.assertEqual(code, 2)
        self.assertIn("1 of 2 recipe lines would be skipped", stderr)
        self.assertIn("recipes.tsv, line 2", stderr)
        self.assertIn("--allow-skipped-recipes", stderr)
        self.assertFalse((self.dir / "refused.zip").exists())

        base[1] = str(self.dir / "allowed.zip")
        code, stdout, stderr = run_main(pack, base + ["--allow-skipped-recipes"])
        self.assertEqual(code, 0, stderr)
        self.assertIn("Recipes: 1 stored / 1 skipped", stdout)
        self.assertIn("recipes.tsv, line 2", stderr)
        with zipfile.ZipFile(self.dir / "allowed.zip") as z:
            self.assertEqual(z.read(pack.RECIPES_ENTRY), data, "the file is stored as it was read")

    def test_a_recipes_file_over_the_limits_is_refused_before_anything_is_written(self):
        source, _ = self.make_source()
        recipes = self.dir / "recipes.tsv"
        recipes.write_bytes(b"#" * (pack.RECIPES_MAX_BYTES + 1))
        code, _, stderr = run_main(pack, [str(source), str(self.dir / "o.zip"), "--id", "p", "--name", "P", "--revision", "5",
                                          "--recipes", str(recipes)])
        self.assertEqual(code, 2)
        self.assertIn("4,194,304", stderr)
        self.assertFalse((self.dir / "o.zip").exists())

    def test_a_damaged_source_never_replaces_a_good_pack_nor_leaves_a_partial_one(self):
        source, files = self.make_source()
        victim = entry("mod:b", "0.png")  # a stored member in the middle of the pack: flip a byte of its data
        raw = bytearray(source.read_bytes())
        at = raw.find(files[victim])
        self.assertGreater(at, 0)
        raw[at + len(files[victim]) // 2] ^= 0xFF
        source.write_bytes(bytes(raw))
        with zipfile.ZipFile(source) as z:
            self.assertRaises(zipfile.BadZipFile, z.read, victim)  # the test needs a real CRC error

        old = self.dir / "pack.zip"
        old.write_bytes(b"PREVIOUS GOOD PACK")
        fresh = self.dir / "fresh.zip"
        for output in (old, fresh):
            code, stdout, stderr = run_main(pack, [str(source), str(output), "--id", "p", "--name", "P", "--revision", "3"])
            self.assertEqual(code, 2, stdout)
            self.assertIn(victim, stderr)
            self.assertIn("CRC", stderr)
        self.assertEqual(old.read_bytes(), b"PREVIOUS GOOD PACK", "the old output survives a failed run untouched")
        self.assertFalse(fresh.exists(), "no valid looking partial pack is left behind")
        self.assertEqual(sorted(p.name for p in self.dir.iterdir()), ["capture.zip", "pack.zip"], "no temporary file")

        # and a good run replaces the old output completely, again without leftovers
        good, _ = self.make_source()  # rewrites capture.zip without the damage
        good.rename(self.dir / "good.zip")
        code, _, stderr = run_main(pack, [str(self.dir / "good.zip"), str(old), "--id", "p", "--name", "P", "--revision", "3"])
        self.assertEqual(code, 0, stderr)
        self.assertIn("discordsync-pack.json", self.names(old))
        self.assertEqual(sorted(p.name for p in self.dir.iterdir()), ["good.zip", "pack.zip"])

    def test_a_source_that_is_no_zip_is_an_error_not_a_traceback(self):
        notzip = self.dir / "notzip.zip"
        notzip.write_bytes(b"this is not a zip")
        code, _, stderr = run_main(pack, [str(notzip), str(self.dir / "o.zip")])
        self.assertEqual(code, 2)
        self.assertIn("cannot read", stderr)
        self.assertFalse((self.dir / "o.zip").exists())

    def test_a_slim_pack_cannot_be_format_1_or_anonymous(self):
        source, _ = self.make_source()
        omit = self.dir / "omit.txt"
        omit.write_text("mod:a\t0\t\n", encoding="utf-8")
        base = [str(source), str(self.dir / "x.zip")]

        code, _, stderr = run_main(pack, base + ["--id", "p", "--name", "P", "--revision", "1", "--omit", str(omit),
                                                "--format", "1"])
        self.assertEqual(code, 2)
        self.assertIn("format 2", stderr)

        code, _, stderr = run_main(pack, base + ["--omit", str(omit)])
        self.assertEqual(code, 2)
        self.assertIn("--id", stderr)

        code, _, stderr = run_main(pack, base + ["--id", "p", "--name", "P", "--revision", "1", "--format", "9"])
        self.assertEqual(code, 2)
        self.assertFalse((self.dir / "x.zip").exists())

    def test_an_explicit_format_2_without_omissions_still_marks_the_pack(self):
        source, _ = self.make_source()
        out = self.dir / "f2.zip"
        code, stdout, _ = run_main(pack, [str(source), str(out), "--id", "p", "--name", "P", "--revision", "2",
                                          "--format", "2"])
        self.assertEqual(code, 0)
        self.assertIn(pack.RECIPES_ENTRY, self.names(out))
        self.assertEqual(printed_entry(stdout)["format"], 2)

    def test_omitting_everything_or_naming_unknown_entries(self):
        source, files = self.make_source()
        everything = self.dir / "all.txt"
        everything.write_text("\n".join(n for n in files if n.startswith(PREFIX)) + "\n", encoding="utf-8")
        code, _, stderr = run_main(pack, [str(source), str(self.dir / "empty.zip"), "--id", "p", "--name", "P",
                                          "--revision", "2", "--omit", str(everything)])
        self.assertEqual(code, 2)
        self.assertIn("no pictures", stderr)

        stale = self.dir / "stale.txt"
        stale.write_text("mod:gone\t1\t\n" + PREFIX + pack.encode_registry("mod:a") + "/0.png\n", encoding="utf-8")
        out = self.dir / "slim.zip"
        code, _, stderr = run_main(pack, [str(source), str(out), "--id", "p", "--name", "P", "--revision", "2",
                                          "--omit", str(stale)])
        self.assertEqual(code, 0)
        self.assertIn("1 omitted entries are not in the source", stderr)
        self.assertNotIn(entry("mod:a", "0.png"), self.names(out))

    def test_the_summary_counts_and_sizes_before_and_after(self):
        source, files = self.make_source()
        omit = self.dir / "omit.txt"
        omit.write_text("mod:a\t0\t\nmod:a\t1\t\n", encoding="utf-8")
        _, stdout, _ = run_main(pack, [str(source), str(self.dir / "slim.zip"), "--id", "p", "--name", "P",
                                       "--revision", "2", "--omit", str(omit)])
        before = sum(len(v) for n, v in files.items() if n.startswith(PREFIX))
        after = before - len(files[entry("mod:a", "0.png")]) - len(files[entry("mod:a", "1.png")])
        self.assertIn("%.1f MB of PNG data" % (before / 1048576.0), stdout)
        self.assertIn("%.1f MB of PNG data" % (after / 1048576.0), stdout)
        self.assertIn("ZIP", stdout)

    def test_the_source_and_output_must_differ_and_hold_icons(self):
        source, _ = self.make_source()
        self.assertEqual(run_main(pack, [str(source), str(source)])[0], 2)
        empty = self.dir / "empty-source.zip"
        write_zip(empty, {"readme.txt": b"x"})
        self.assertEqual(run_main(pack, [str(empty), str(self.dir / "o.zip")])[0], 2)


# ---------------------------------------------------------------------------------------------------- metrics


class MetricsTest(unittest.TestCase):
    def test_an_identical_render_has_no_error_and_a_full_overlap(self):
        a = textured(1)
        m = cmp.compare_arrays(a, a.copy())
        self.assertEqual((m["err"], m["iou"], m["dx"], m["dy"], m["bad_px"]), (0.0, 1.0, 0, 0, 0))
        self.assertTrue(cmp.accepted({"status": "ok", **m}, cmp.DEFAULT_MAX_ERROR, cmp.DEFAULT_MIN_IOU))

    def test_identical_files_take_the_fast_path_and_decoded_copies_score_the_same(self):
        data = png(textured(1))
        fast = cmp.evaluate_pair(data, data)
        self.assertEqual((fast["status"], fast["err"], fast["iou"]), ("ok", 0.0, 1.0))
        buffer = io.BytesIO()
        Image.fromarray(textured(1), "RGBA").save(buffer, "PNG", optimize=True, compress_level=1)
        self.assertNotEqual(buffer.getvalue(), data, "the test needs different bytes for the same picture")
        reencoded = cmp.evaluate_pair(data, buffer.getvalue())
        self.assertEqual((reencoded["status"], reencoded["err"], reencoded["iou"]), ("ok", 0.0, 1.0))

    def test_a_render_one_pixel_off_is_accepted_and_the_shift_reported(self):
        a = textured(2)
        for dy, dx in [(0, 1), (0, -1), (1, 0), (-1, 0), (1, 1), (-1, 1), (1, -1), (-1, -1)]:
            with self.subTest(shift=(dy, dx)):
                m = cmp.compare_arrays(a, shifted(a, dy, dx))
                self.assertEqual((m["dy"], m["dx"]), (dy, dx), "where the runtime picture sits")
                self.assertEqual(m["err"], 0.0)
                self.assertTrue(cmp.accepted({"status": "ok", **m}, cmp.DEFAULT_MAX_ERROR, cmp.DEFAULT_MIN_IOU))
                self.assertGreater(m["err0"], 10, "unshifted, the offset would be a large error")

    def test_without_shift_tolerance_the_same_render_is_rejected(self):
        a = textured(2)
        m = cmp.compare_arrays(a, shifted(a, 0, 1), max_shift=0)
        self.assertEqual((m["dx"], m["dy"]), (0, 0))
        self.assertGreater(m["err"], cmp.DEFAULT_MAX_ERROR)

    def test_two_pixels_off_is_rejected(self):
        a = textured(2)
        m = cmp.compare_arrays(a, shifted(a, 0, 2))
        self.assertFalse(cmp.accepted({"status": "ok", **m}, cmp.DEFAULT_MAX_ERROR, cmp.DEFAULT_MIN_IOU))
        self.assertGreater(m["err"], 10)

    def test_a_different_icon_is_rejected(self):
        for other in [textured(99), textured(2, box=(20, 4, 44, 60))]:
            m = cmp.compare_arrays(textured(2), other)
            self.assertFalse(cmp.accepted({"status": "ok", **m}, cmp.DEFAULT_MAX_ERROR, cmp.DEFAULT_MIN_IOU))
            self.assertGreater(m["err"], 20)

    def test_the_same_outline_in_other_colours_is_rejected_by_the_colour_error(self):
        a = textured(2)
        other = a.copy()
        other[..., :3] = np.clip(other[..., :3].astype(np.int16) + 30, 0, 255).astype(np.uint8)
        m = cmp.compare_arrays(a, other)
        self.assertEqual(m["iou"], 1.0)
        self.assertGreater(m["err"], cmp.DEFAULT_MAX_ERROR)

    def test_a_little_noise_is_within_the_default_error(self):
        a = textured(2)
        noisy = a.astype(np.int16)
        noisy[..., :3] += np.random.RandomState(4).randint(-2, 3, noisy[..., :3].shape)
        noisy = np.clip(noisy, 0, 255).astype(np.uint8)
        m = cmp.compare_arrays(a, noisy)
        self.assertTrue(0 < m["err"] <= cmp.DEFAULT_MAX_ERROR, m)
        self.assertTrue(cmp.accepted({"status": "ok", **m}, cmp.DEFAULT_MAX_ERROR, cmp.DEFAULT_MIN_IOU))

    def test_a_small_wrong_part_hardly_moves_the_mean_but_the_bad_pixels_catch_it(self):
        a = textured(2)
        wrong = a.copy()
        wrong[10:15, 10:15, :3] = 255 - wrong[10:15, 10:15, :3]  # 25 pixels of 2304
        m = cmp.compare_arrays(a, wrong)
        self.assertLess(m["err"], cmp.DEFAULT_MAX_ERROR)
        self.assertEqual(m["iou"], 1.0)
        self.assertGreater(m["bad_px"], cmp.DEFAULT_MAX_BAD_PIXELS)
        self.assertFalse(cmp.accepted({"status": "ok", **m}, cmp.DEFAULT_MAX_ERROR, cmp.DEFAULT_MIN_IOU))
        self.assertTrue(cmp.accepted({"status": "ok", **m}, cmp.DEFAULT_MAX_ERROR, cmp.DEFAULT_MIN_IOU, 100))

    def test_colour_hidden_behind_zero_alpha_does_not_count(self):
        a = textured(2)
        b = a.copy()
        b[0:6, 0:6, :3] = 200  # transparent in both
        m = cmp.compare_arrays(a, b)
        self.assertEqual((m["err"], m["iou"]), (0.0, 1.0))

    def test_a_faint_pixel_weighs_less_than_a_solid_one(self):
        captured = np.zeros((64, 64, 4), dtype=np.uint8)
        captured[10:20, 10:20] = (100, 100, 100, 255)
        solid = captured.copy()
        solid[10:20, 15:20, :3] = 200   # half the block 100 levels off, drawn solid
        faint = solid.copy()
        faint[10:20, 15:20, 3] = 20     # the same wrong colour, but drawn almost see-through
        self.assertAlmostEqual(cmp.compare_arrays(captured, solid, max_shift=0)["err"], 50.0, places=3)
        self.assertLess(cmp.compare_arrays(captured, faint, max_shift=0)["err"], 10.0)
        self.assertEqual(cmp.compare_arrays(captured, faint, max_shift=0)["iou"], 1.0, "alpha > 0 is still the outline")

    def test_a_solid_render_of_a_faint_capture_is_not_the_same_picture(self):
        solid = textured(1)
        faint = solid.copy()
        faint[..., 3] = np.where(solid[..., 3] > 0, 40, 0)
        for captured, runtime in ((faint, solid), (solid, faint)):
            m = cmp.compare_arrays(captured, runtime, max_shift=0)
            # all the other metrics weigh a pixel by the smaller alpha and cannot see it: this is what the review found
            self.assertEqual((m["err"], m["iou"], m["bad_px"]), (0.0, 1.0, 0))
            self.assertAlmostEqual(m["alpha_err"], 215.0, places=3)
            metrics = {"status": "ok", **m}
            self.assertFalse(cmp.accepted(metrics, cmp.DEFAULT_MAX_ERROR, cmp.DEFAULT_MIN_IOU), m)
            self.assertTrue(cmp.accepted(metrics, cmp.DEFAULT_MAX_ERROR, cmp.DEFAULT_MIN_IOU, max_alpha_error=255),
                            "it is the alpha error that decides")
            self.assertTrue(cmp.accepted(metrics, cmp.DEFAULT_MAX_ERROR, cmp.DEFAULT_MIN_IOU,
                                         cmp.DEFAULT_MAX_BAD_PIXELS, 215.0))
            self.assertFalse(cmp.accepted(metrics, cmp.DEFAULT_MAX_ERROR, cmp.DEFAULT_MIN_IOU,
                                          cmp.DEFAULT_MAX_BAD_PIXELS, 214.9))

    def test_a_different_translucency_that_is_not_so_extreme_is_rejected_too(self):
        captured = textured(1)
        for runtime_alpha in (230, 200, 128, 60):  # the capture is solid
            runtime = captured.copy()
            runtime[..., 3] = np.where(captured[..., 3] > 0, runtime_alpha, 0)
            m = cmp.compare_arrays(captured, runtime, max_shift=0)
            self.assertAlmostEqual(m["alpha_err"], 255 - runtime_alpha, places=3)
            self.assertFalse(cmp.accepted({"status": "ok", **m}, cmp.DEFAULT_MAX_ERROR, cmp.DEFAULT_MIN_IOU), runtime_alpha)

    def test_a_capture_that_darkened_its_see_through_pixels_is_compared_the_same_way(self):
        render = np.zeros((64, 64, 4), dtype=np.uint8)
        render[10:40, 10:40] = (162, 95, 99, 140)
        render[40:50, 10:40] = (90, 90, 90, 255)
        captured = render.copy()
        captured[10:40, 10:40, :3] = (89, 52, 54)  # times 140 / 255

        files = png(captured), png(render)
        self.assertFalse(cmp.accepted(cmp.evaluate_pair(*files), cmp.DEFAULT_MAX_ERROR, cmp.DEFAULT_MIN_IOU))
        metrics = cmp.evaluate_pair(*files, premultiplied=True)
        self.assertEqual((metrics["err"], metrics["bad_px"], metrics["alpha_err"]), (0.0, 0, 0.0))

        # A renderer that did not blend left the colours as they are: the same option accepts that too.
        metrics = cmp.evaluate_pair(png(render), png(np.array(render)[:]), premultiplied=True)
        self.assertEqual((metrics["err"], metrics["bad_px"]), (0.0, 0))
        straight = render.copy()
        straight[45, 20] = (90, 90, 91, 255)
        metrics = cmp.evaluate_pair(png(render), png(straight), premultiplied=True)
        self.assertLess(metrics["err"], 0.1)

    def test_antialiased_silhouette_edges_are_within_the_default_alpha_error(self):
        captured = textured(1)  # a hard edged box, 48 x 48
        edged = captured.copy()
        edged[8:56, 8:56, 3] = 255
        edged[[8, 55], 8:56, 3] = 128   # the one pixel ring the renderer draws half covered
        edged[8:56, [8, 55], 3] = 128
        m = cmp.compare_arrays(captured, edged, max_shift=0)
        self.assertTrue(0 < m["alpha_err"] < cmp.DEFAULT_MAX_ALPHA_ERROR, m["alpha_err"])
        self.assertTrue(cmp.accepted({"status": "ok", **m}, cmp.DEFAULT_MAX_ERROR, cmp.DEFAULT_MIN_IOU), m)
        # the default sits between the legitimate edges seen in the real pack (up to 12.6) and real mismatches (15.9 up)
        self.assertTrue(12.6 < cmp.DEFAULT_MAX_ALPHA_ERROR < 15.9)

    def test_two_empty_pictures_match_and_an_empty_one_against_a_drawn_one_does_not(self):
        empty = np.zeros((64, 64, 4), dtype=np.uint8)
        m = cmp.compare_arrays(empty, empty.copy())
        self.assertEqual((m["err"], m["iou"]), (0.0, 1.0))
        m = cmp.compare_arrays(empty, textured(1))
        self.assertEqual((m["err"], m["iou"]), (255.0, 0.0))
        self.assertFalse(cmp.accepted({"status": "ok", **m}, cmp.DEFAULT_MAX_ERROR, cmp.DEFAULT_MIN_IOU))

    def test_unreadable_and_differently_sized_renders_are_never_accepted(self):
        data = png(textured(1))
        self.assertEqual(cmp.evaluate_pair(data, b"not a png")["status"], "error")
        small = io.BytesIO()
        Image.fromarray(textured(1)[:32, :32].copy(), "RGBA").save(small, "PNG")
        self.assertEqual(cmp.evaluate_pair(data, small.getvalue())["status"], "size")
        self.assertFalse(cmp.accepted({"status": "error"}, 100, 0))
        self.assertFalse(cmp.accepted({"status": "size"}, 100, 0))

    def test_overrides_parse(self):
        self.assertEqual(cmp.parse_override("gregtech:gt.blockmachines=0.5"),
                         ("gregtech:gt.blockmachines", (0.5, cmp.DEFAULT_MIN_IOU, cmp.DEFAULT_MAX_BAD_PIXELS,
                                                        cmp.DEFAULT_MAX_ALPHA_ERROR)))
        self.assertEqual(cmp.parse_override("a:b=1,0.99,3"), ("a:b", (1.0, 0.99, 3, cmp.DEFAULT_MAX_ALPHA_ERROR)))
        self.assertEqual(cmp.parse_override("a:b=1,0.99,3,40"), ("a:b", (1.0, 0.99, 3, 40.0)))
        self.assertEqual(cmp.parse_override("a:b=,,,30"), ("a:b", (cmp.DEFAULT_MAX_ERROR, cmp.DEFAULT_MIN_IOU,
                                                                  cmp.DEFAULT_MAX_BAD_PIXELS, 30.0)))
        self.assertEqual(cmp.parse_override("a:b=,0.9"), ("a:b", (cmp.DEFAULT_MAX_ERROR, 0.9, cmp.DEFAULT_MAX_BAD_PIXELS,
                                                                 cmp.DEFAULT_MAX_ALPHA_ERROR)))
        # a value left out is the one of the run when the run gives its limits
        self.assertEqual(cmp.parse_override("a:b=0.5", (3.0, 0.9, 7, 21.0)), ("a:b", (0.5, 0.9, 7, 21.0)))
        for bad in ["nothing", "=1", "a:b=x", "a:b=1,2,3,4,5"]:
            with self.subTest(bad=bad):
                with self.assertRaises(ValueError):
                    cmp.parse_override(bad)


# ---------------------------------------------------------------------------------------------------- a whole run


class CompareRunTest(TempDirTestCase):
    REG_A, REG_B, REG_C = "mod:a", "mod:b", "mod:c"
    KEY = "d" * 64

    def build(self):
        a0, a1, a2, b0, b1, c0 = (textured(seed) for seed in range(10, 16))
        captured = {
            entry(self.REG_A, "0.png"): png(a0),   # runtime identical
            entry(self.REG_A, "1.png"): png(a1),   # runtime one pixel off
            entry(self.REG_A, "2.png"): png(a2),   # runtime shows something else
            entry(self.REG_B, "0.png"): png(b0),   # no runtime render
            entry(self.REG_B, "1-" + self.KEY + ".png"): png(b1),  # runtime within noise
            entry(self.REG_C, "5.png"): png(c0),   # runtime unreadable
        }
        self.captured_zip = self.dir / "captured.zip"
        write_zip(self.captured_zip, captured)
        self.runtime = self.dir / "runtime"
        noisy = b1.astype(np.int16)
        noisy[..., :3] += np.random.RandomState(1).randint(-2, 3, noisy[..., :3].shape)
        renders = {
            (self.REG_A, "0.png"): png(a0),
            (self.REG_A, "1.png"): png(shifted(a1, 1, 0)),
            (self.REG_A, "2.png"): png(textured(77)),
            (self.REG_B, "1-" + self.KEY + ".png"): png(np.clip(noisy, 0, 255).astype(np.uint8)),
            (self.REG_C, "5.png"): b"garbage",
            ("mod:runtime-only", "0.png"): png(textured(3)),
        }
        for (registry, name), data in renders.items():
            folder = self.runtime / pack.encode_registry(registry)
            folder.mkdir(parents=True, exist_ok=True)
            (folder / name).write_bytes(data)
        return captured

    def rows(self, out):
        with open(out / "metrics.csv", newline="", encoding="utf-8") as handle:
            return {row["path"]: row for row in csv.DictReader(handle)}

    def test_every_entry_is_judged_and_only_good_matches_are_omitted(self):
        captured = self.build()
        out = self.dir / "out"

        totals = cmp.compare(self.captured_zip, self.runtime, out)

        rows = self.rows(out)
        self.assertEqual(set(rows), set(captured), "one row per captured entry, none for runtime-only renders")
        decisions = {path.rsplit("/", 2)[-1] + "@" + row["registry"]: row["decision"] for path, row in rows.items()}
        self.assertEqual(decisions, {
            "0.png@mod:a": "omit",
            "1.png@mod:a": "omit",
            "2.png@mod:a": "keep",
            "0.png@mod:b": "no-runtime",
            "1-" + self.KEY + ".png@mod:b": "omit",
            "5.png@mod:c": "unreadable",
        })
        shifted_row = rows[entry(self.REG_A, "1.png")]
        self.assertEqual((shifted_row["dx"], shifted_row["dy"]), ("0", "1"))
        self.assertEqual(float(shifted_row["err"]), 0.0)
        self.assertGreater(float(shifted_row["err_unshifted"]), 10)
        self.assertEqual(rows[entry(self.REG_B, "0.png")]["err"], "")
        self.assertEqual(rows[entry(self.REG_B, "1-" + self.KEY + ".png")]["nbt_key"], self.KEY)
        self.assertEqual(rows[entry(self.REG_A, "0.png")]["meta"], "0")
        self.assertEqual(totals["omit"], 3)
        self.assertEqual(totals["runtime_only"], 1)
        self.assertEqual(totals["compared"], 4)

    def test_omit_txt_lists_only_accepted_entries_and_feeds_the_packaging_script(self):
        captured = self.build()
        out = self.dir / "out"
        cmp.compare(self.captured_zip, self.runtime, out)

        lines = [l for l in (out / "omit.txt").read_text(encoding="utf-8").splitlines() if not l.startswith("#")]
        self.assertEqual(sorted(lines), sorted([entry(self.REG_A, "0.png"), entry(self.REG_A, "1.png"),
                                                entry(self.REG_B, "1-" + self.KEY + ".png")]))
        self.assertNotIn(entry(self.REG_B, "0.png"), lines, "an entry the runtime cannot draw is never omitted")
        self.assertTrue((out / "omit.txt").read_text(encoding="utf-8").startswith("#"))

        slim = self.dir / "slim.zip"
        code, _, stderr = run_main(pack, [str(self.captured_zip), str(slim), "--id", "p", "--name", "P",
                                          "--revision", "2", "--omit", str(out / "omit.txt")])
        self.assertEqual(code, 0, stderr)
        with zipfile.ZipFile(slim) as z:
            kept = sorted(n for n in z.namelist() if n.startswith(PREFIX))
        self.assertEqual(kept, sorted([entry(self.REG_A, "2.png"), entry(self.REG_B, "0.png"), entry(self.REG_C, "5.png")]))
        self.assertEqual(len(captured) - 3, len(kept))

    def test_the_summary_counts_each_registry_and_the_bytes_that_would_be_saved(self):
        captured = self.build()
        out = self.dir / "out"
        totals = cmp.compare(self.captured_zip, self.runtime, out)

        with open(out / "summary.csv", newline="", encoding="utf-8") as handle:
            summary = {row["registry"]: row for row in csv.DictReader(handle)}
        a = summary[self.REG_A]
        self.assertEqual((a["entries"], a["compared"], a["omit"], a["keep"], a["no_runtime_render"]),
                         ("3", "3", "2", "1", "0"))
        saved = len(captured[entry(self.REG_A, "0.png")]) + len(captured[entry(self.REG_A, "1.png")])
        self.assertEqual(int(a["png_bytes_saved"]), saved)
        self.assertGreater(int(a["zip_bytes_saved"]), saved, "the ZIP records of the omitted entries are saved too")
        b = summary[self.REG_B]
        self.assertEqual((b["entries"], b["omit"], b["no_runtime_render"]), ("2", "1", "1"))
        self.assertEqual(int(b["png_bytes_saved"]), len(captured[entry(self.REG_B, "1-" + self.KEY + ".png")]))
        self.assertEqual((summary[self.REG_C]["unreadable"], summary[self.REG_C]["omit"]), ("1", "0"))
        self.assertEqual(totals["bytes_saved"], sum(int(r["png_bytes_saved"]) for r in summary.values()))
        self.assertEqual(totals["bytes"], sum(len(v) for v in captured.values()))

    def test_contact_sheets_show_the_worst_borderline_and_a_sample(self):
        self.build()
        out = self.dir / "out"
        totals = cmp.compare(self.captured_zip, self.runtime, out, worst=3, borderline=2, sample=2, seed=5)

        names = sorted(p.name for p in out.glob("*.png"))
        self.assertEqual(names, ["accepted-sample-01.png", "borderline-01.png", "worst-01.png"])
        self.assertEqual(len(totals["sheets"]), 3)
        for sheet in out.glob("*.png"):
            with Image.open(sheet) as image:
                self.assertGreater(image.width, 400)
                self.assertGreater(image.height, 100)
                colours = image.convert("RGB").getcolors(maxcolors=1 << 20)
                self.assertGreater(len(colours), 50, "the pictures are on the sheet")

    def test_the_worst_sheet_starts_with_the_worst_match(self):
        captured = self.build()
        # the one rejected entry must be the first cell: compare its pixels with the captured left half
        out = self.dir / "out"
        cmp.compare(self.captured_zip, self.runtime, out, worst=1, borderline=0, sample=0)
        with Image.open(out / "worst-01.png") as sheet:
            sheet = sheet.convert("RGBA")
            cell = np.asarray(sheet.crop((cmp.CELL_PAD, 18 + cmp.CELL_PAD, cmp.CELL_PAD + 128, 18 + cmp.CELL_PAD + 128)))
        expected = Image.open(io.BytesIO(captured[entry(self.REG_A, "2.png")])).convert("RGBA")
        expected = np.asarray(expected.resize((128, 128), Image.NEAREST))
        opaque = expected[..., 3] == 255
        self.assertTrue((cell[opaque][:, :3] == expected[opaque][:, :3]).all())

    def test_the_sample_is_reproducible_for_a_seed_and_never_larger_than_asked(self):
        captured = {entry("mod:s", "%d.png" % i): png(textured(i)) for i in range(40)}
        zip_path = self.dir / "c.zip"
        write_zip(zip_path, captured)
        folder = self.dir / "r" / pack.encode_registry("mod:s")
        folder.mkdir(parents=True)
        for i in range(40):
            (folder / ("%d.png" % i)).write_bytes(png(textured(i)))
        first = cmp.compare(zip_path, self.dir / "r", self.dir / "o1", worst=0, borderline=0, sample=5, seed=3)
        second = cmp.compare(zip_path, self.dir / "r", self.dir / "o2", worst=0, borderline=0, sample=5, seed=3)
        self.assertEqual(first["omit"], 40)
        self.assertEqual(len(first["sheets"]), 1)
        self.assertEqual((self.dir / "o1" / "accepted-sample-01.png").read_bytes(),
                         (self.dir / "o2" / "accepted-sample-01.png").read_bytes())
        self.assertEqual(len(second["sheets"]), 1)

    def test_thresholds_and_overrides_change_what_is_accepted(self):
        self.build()
        strict = cmp.compare(self.captured_zip, self.runtime, self.dir / "strict", max_error=0.1)
        self.assertEqual(strict["omit"], 2, "the noisy render is no longer good enough")
        override = cmp.compare(self.captured_zip, self.runtime, self.dir / "override", max_error=0.1,
                               overrides={self.REG_B: (5.0, 0.9, 100)})
        self.assertEqual(override["omit"], 3)
        self.assertIn("# override for mod:b", (self.dir / "override" / "omit.txt").read_text(encoding="utf-8"))
        lax = cmp.compare(self.captured_zip, self.runtime, self.dir / "lax", max_error=300, min_iou=0, max_bad_pixels=10**6)
        self.assertEqual(lax["omit"], 4, "even a wrong picture passes when nothing is required, but never a missing or "
                                         "unreadable one")

    def test_a_pack_tree_directory_and_an_unpacked_inventory_folder_are_read_like_a_zip(self):
        captured = self.build()
        tree = self.dir / "tree"
        for name, data in captured.items():
            target = tree / name
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_bytes(data)
        as_zip = cmp.compare(self.captured_zip, self.runtime, self.dir / "o-zip")
        as_tree = cmp.compare(tree, self.runtime, self.dir / "o-tree")
        as_folder = cmp.compare(tree / "assets" / "discordsync" / "textures" / "inventory", self.runtime,
                                self.dir / "o-folder")
        for totals in (as_tree, as_folder):
            self.assertEqual(totals["omitted"], as_zip["omitted"])

    def faint_capture_and_solid_render(self):
        """mod:f 0 is a faint capture drawn solid at run time, mod:f 1 a solid one drawn the same; other bytes each time."""
        faint = textured(40)
        faint[..., 3] = np.where(faint[..., 3] > 0, 40, 0)
        solid = textured(40)
        same = textured(41)
        reencoded = io.BytesIO()
        Image.fromarray(same, "RGBA").save(reencoded, "PNG", optimize=True, compress_level=1)
        write_zip(self.dir / "faint.zip", {entry("mod:f", "0.png"): png(faint), entry("mod:f", "1.png"): png(same)})
        folder = self.dir / "faint-runtime" / pack.encode_registry("mod:f")
        folder.mkdir(parents=True)
        (folder / "0.png").write_bytes(png(solid))
        (folder / "1.png").write_bytes(reencoded.getvalue())
        return self.dir / "faint.zip", self.dir / "faint-runtime"

    def test_a_solid_render_of_a_faint_capture_is_kept_and_the_alpha_limit_can_be_changed(self):
        captured, runtime = self.faint_capture_and_solid_render()
        key = lambda totals: sorted(rel.rsplit("/", 1)[1] for rel in totals["omitted"])  # noqa: E731

        default = cmp.compare(captured, runtime, self.dir / "o1")
        self.assertEqual(key(default), ["1.png"], "the faint capture is kept: its alpha is far from the render's")
        with open(self.dir / "o1" / "metrics.csv", newline="", encoding="utf-8") as handle:
            rows = {row["meta"]: row for row in csv.DictReader(handle)}
        self.assertEqual((rows["0"]["decision"], float(rows["0"]["err"]), float(rows["0"]["alpha_err"])), ("keep", 0.0, 215.0))

        lax = cmp.compare(captured, runtime, self.dir / "o2", max_alpha_error=255)
        self.assertEqual(key(lax), ["0.png", "1.png"])
        override = cmp.compare(captured, runtime, self.dir / "o3", overrides={"mod:f": (2.0, 0.97, 16, 255)})
        self.assertEqual(key(override), ["0.png", "1.png"])
        three = cmp.compare(captured, runtime, self.dir / "o4", overrides={"mod:f": (2.0, 0.97, 16)}, max_alpha_error=255)
        self.assertEqual(key(three), ["0.png", "1.png"], "a limit an override leaves out is the one of the run")
        header = (self.dir / "o3" / "omit.txt").read_text(encoding="utf-8")
        self.assertIn("alpha_err <= 14.0", header)
        self.assertIn("# override for mod:f: err <= 2.0, iou >= 0.97, bad_px <= 16, alpha_err <= 255", header)
        self.assertIn("alpha_err <= 255", header)

    def test_the_command_line_takes_the_alpha_limit_and_applies_it_to_overrides(self):
        captured, runtime = self.faint_capture_and_solid_render()
        base = [str(captured), str(runtime), "--jobs", "1", "--allow-identical"]
        code, stdout, _ = run_main(cmp, base + ["--out", str(self.dir / "a")])
        self.assertEqual((code, "would omit 1 " in stdout), (0, True), stdout)
        code, stdout, _ = run_main(cmp, base + ["--out", str(self.dir / "b"), "--max-alpha-error", "255"])
        self.assertEqual((code, "would omit 2 " in stdout), (0, True), stdout)
        code, stdout, _ = run_main(cmp, base + ["--out", str(self.dir / "c"), "--max-alpha-error", "255",
                                                "--override", "mod:f=0.5"])
        self.assertEqual((code, "would omit 2 " in stdout), (0, True), "the override keeps the alpha limit of the run: " + stdout)
        self.assertIn("--max-alpha-error", cmp.build_parser().format_help())

    def pack_as_runtime(self, count=20):
        entries = {entry("mod:p", "%d.png" % i): png(textured(i)) for i in range(count)}
        zip_path = self.dir / "pack.zip"
        write_zip(zip_path, entries)
        folder = self.dir / "same-as-pack" / pack.encode_registry("mod:p")
        folder.mkdir(parents=True)
        for i in range(count):
            (folder / ("%d.png" % i)).write_bytes(entries[entry("mod:p", "%d.png" % i)])
        return zip_path, self.dir / "same-as-pack"

    def test_a_runtime_directory_that_is_the_captured_pack_is_refused(self):
        zip_path, same = self.pack_as_runtime()
        out = self.dir / "out"
        out.mkdir()
        (out / "omit.txt").write_text("stale\n", encoding="utf-8")

        for runtime in (same, zip_path):  # an unpacked copy, and the very same ZIP (a typo in the command line)
            code, stdout, stderr = run_main(cmp, [str(zip_path), str(runtime), "--out", str(out), "--jobs", "1"])
            self.assertEqual(code, 1)
            self.assertIn("byte-identical", stderr)
            self.assertIn("WARNING", stderr)
            self.assertIn("--allow-identical", stderr)
            self.assertIn("20 of the 20", stderr)
            self.assertFalse((out / "omit.txt").exists(), "no (and no stale) list of omissions after a refused run")
            self.assertTrue((out / "metrics.csv").exists(), "the numbers are kept for finding the mistake")
            self.assertNotIn("omit.txt,", stdout)

        code, stdout, stderr = run_main(cmp, [str(zip_path), str(same), "--out", str(out), "--jobs", "1",
                                              "--allow-identical"])
        self.assertEqual(code, 0, stderr)
        self.assertIn("would omit 20", stdout)
        self.assertEqual(len([l for l in (out / "omit.txt").read_text(encoding="utf-8").splitlines()
                              if not l.startswith("#")]), 20)

    def test_a_few_identical_files_are_normal_and_the_share_can_be_changed(self):
        entries = {entry("mod:p", "%d.png" % i): png(textured(i)) for i in range(40)}
        zip_path = self.dir / "pack.zip"
        write_zip(zip_path, entries)
        folder = self.dir / "r" / pack.encode_registry("mod:p")
        folder.mkdir(parents=True)
        for i in range(40):
            data = entries[entry("mod:p", "%d.png" % i)]
            if i >= 2:  # a render is never the same file: re-encode it
                buffer = io.BytesIO()
                Image.open(io.BytesIO(data)).save(buffer, "PNG", optimize=True, compress_level=1)
                data = buffer.getvalue()
                self.assertNotEqual(data, entries[entry("mod:p", "%d.png" % i)])
            (folder / ("%d.png" % i)).write_bytes(data)
        args = [str(zip_path), str(self.dir / "r"), "--jobs", "1"]
        code, stdout, stderr = run_main(cmp, args + ["--out", str(self.dir / "o1")])  # 2 of 40: 5 %, not more than 5 %
        self.assertEqual(code, 0, stderr)
        self.assertIn("2 of the compared entries are byte-identical", stdout)
        code, _, stderr = run_main(cmp, args + ["--out", str(self.dir / "o2"), "--max-identical-share", "0.04"])
        self.assertEqual(code, 1)
        self.assertIn("2 of the 40", stderr)
        code, _, _ = run_main(cmp, args + ["--out", str(self.dir / "o3"), "--max-identical-share", "0.04",
                                           "--allow-identical"])
        self.assertEqual(code, 0)
        self.assertEqual(run_main(cmp, args + ["--out", str(self.dir / "o4"), "--max-identical-share", "2"])[0], 2)

    def test_the_command_line_runs_and_reports(self):
        self.build()
        out = self.dir / "cli"
        code, stdout, stderr = run_main(cmp, [str(self.captured_zip), str(self.runtime), "--out", str(out),
                                              "--jobs", "1", "--override", "mod:b=0.01", "--allow-identical"])
        self.assertEqual(code, 0, stderr)
        self.assertIn("Compared 4 of 6", stdout)
        self.assertIn("would omit 2", stdout)
        self.assertIn("alpha_err <= %s" % cmp.DEFAULT_MAX_ALPHA_ERROR, stdout)
        self.assertTrue((out / "metrics.csv").exists())
        self.assertEqual(run_main(cmp, [str(self.captured_zip), str(self.runtime), "--out", str(out), "--override", "x"])[0], 2)
        self.assertEqual(run_main(cmp, [str(self.captured_zip), str(self.runtime), "--out", str(out),
                                        "--max-alpha-error", "-1"])[0], 2)
        self.assertEqual(run_main(cmp, [str(self.dir / "missing.zip"), str(self.runtime), "--out", str(out)])[0], 2)


# ---------------------------------------------------------------------------------------------------- the real parser


class RenderToolTest(TempDirTestCase):
    """scripts/render-icon-recipes.java, run as a single source file against the built core classes."""

    def run_tool(self, tsv_text, jar_files=None):
        java, classes = find_java_for_probe()
        if java is None:
            self.skipTest(classes)
        tsv = self.dir / "recipes.tsv"
        tsv.write_bytes(tsv_text.encode("utf-8"))
        mods = self.dir / "mods"
        mods.mkdir(exist_ok=True)
        if jar_files:
            write_zip(mods / "mod.jar", jar_files)
        client = self.dir / "client.jar"
        write_zip(client, {})
        out = self.dir / "out"
        done = subprocess.run([java, "-cp", str(classes), str(SCRIPTS / "render-icon-recipes.java"), str(out), str(mods),
                               str(client), str(tsv)], capture_output=True, text=True, encoding="utf-8", timeout=180)
        return done, out

    def test_it_draws_a_recipe_into_the_layout_of_a_pack(self):
        texture = np.zeros((16, 16, 4), dtype=np.uint8)
        texture[...] = (200, 120, 40, 255)
        done, out = self.run_tool("# header\n" + recipe(registry="mod:machine", meta="7", nbt="k",
                                                         spec="cube;1;test:blocks/a;test:blocks/a;test:blocks/a") + "\n",
                                  {"assets/test/textures/blocks/a.png": png(texture)})
        self.assertEqual(done.returncode, 0, done.stderr)
        self.assertIn("drawn 1, not drawn 0", done.stdout)
        written = out / pack.encode_registry("mod:machine") / "7-k.png"
        with Image.open(written) as image:
            self.assertEqual((image.size, image.mode), ((64, 64), "RGBA"))
            self.assertGreater(np.asarray(image)[..., 3].sum(), 0)

    def test_a_meta_or_key_that_would_leave_the_output_directory_is_rejected_before_anything_is_written(self):
        for label, line in [("meta", recipe(meta="../../escaped")), ("meta", recipe(meta="1/../2")),
                            ("key", recipe(nbt="../../escaped")), ("key", recipe(nbt="a\\b")), ("meta", recipe(meta="+7")),
                            ("key", recipe(nbt="a.b"))]:
            with self.subTest(line=line):
                done, out = self.run_tool(recipe(meta="1") + "\n" + line + "\n")
                self.assertEqual(done.returncode, 2, done.stdout + done.stderr)
                self.assertIn("rejected", done.stderr)
                self.assertIn("line 2", done.stderr)
                self.assertIn(label.replace("key", "nbt key"), done.stderr)
                self.assertFalse(out.exists(), "nothing is written when a line is refused")
                self.assertFalse((self.dir / "escaped.png").exists())
                self.assertFalse((self.dir.parent / "escaped.png").exists())




def tricky_recipe_files():
    """(label, file text) pairs: lines on which a Python validator and the Java parser easily part ways. Every one is
    judged by both, and they must agree on how many recipes are kept and how many lines are skipped."""
    spec = VALID_SPEC
    cube = "cube;1;mod:blocks/t;mod:blocks/l;mod:blocks/r"
    box = lambda corners: "box;%s;a:b;a:b;a:b" % corners  # noqa: E731
    cases = [
        ("a sprite", recipe()),
        ("a cube", recipe(spec=cube)),
        ("a slab with tinted layers and alternatives", recipe(spec="cube;0.5;a:b#FF00ff,c:d|e:f;g:h;i:j#000000")),
        ("a box", recipe(spec=box("0,0.4375,0.4375,1,0.5625,0.5625"))),
        ("a box with exponents, the limits and a hexadecimal corner", recipe(spec=box("-4,1e-1,4.0,0x.8p1,+.5,-0"))),
        ("a height as a Java double: suffix d, hexadecimal, trailing dot", recipe(spec="cube;1d;a:b;a:b;a:b")
         + "\n" + recipe(meta="2", spec="cube;0x1p0;a:b;a:b;a:b") + "\n" + recipe(meta="3", spec="cube;.5f;a:b;a:b;a:b")
         + "\n" + recipe(meta="4", spec="cube;1.;a:b;a:b;a:b") + "\n" + recipe(meta="5", spec="cube;+1E0;a:b;a:b;a:b")),
        ("a negative meta", recipe(meta="-5")),
        ("a signed meta and leading zeros", recipe(meta="+7") + "\n" + recipe(meta="007", nbt="k")),
        ("the largest and smallest meta", recipe(meta="2147483647") + "\n" + recipe(meta="-2147483648")),
        ("a meta one too large", recipe(meta="2147483648")),
        ("a meta one too small", recipe(meta="-2147483649")),
        ("a meta in Arabic-Indic digits", recipe(meta="\u0663")),
        ("a meta that is not a number", recipe(meta="1.5") + "\n" + recipe(meta="") + "\n" + recipe(meta="0x10")
         + "\n" + recipe(meta="1_0") + "\n" + recipe(meta="\u00b2")),
        ("the same meta written in two ways", recipe(meta="1") + "\n" + recipe(meta="+1") + "\n" + recipe(meta="01")
         + "\n" + recipe(meta="\u0661")),
        ("a registry with padding", recipe(registry="  a:b\u0001 ")),
        ("a registry with a space inside", recipe(registry="a b:c")),
        ("a registry that is only control characters", recipe(registry="\u0001\u0002")),
        ("a registry with a no-break space, U+2028, U+FEFF and a NUL inside", recipe(registry="a\u00a0b\u2028c\ufeffd\u0000e")),
        ("the same recipe twice and the second spelled differently", recipe() + "\n" + recipe(spec=cube)),
        ("a key with a space around it", recipe(nbt=" ab ") + "\n" + recipe(meta="2", nbt="a b")),
        ("a key with other characters", recipe(nbt="caf\u00e9") + "\n" + recipe(meta="2", nbt="a/b")
         + "\n" + recipe(meta="3", nbt="a" * 64)),
        ("windows line ends", recipe(meta="1") + "\r\n" + recipe(meta="2") + "\r\n"),
        ("a byte order mark first", "\ufeff" + recipe()),
        ("a byte order mark on the second line", recipe() + "\n\ufeff" + recipe(meta="2")),
        ("a lone carriage return between two recipes", recipe(meta="1") + "\r" + recipe(meta="2") + "\n"),
        ("U+2028 between two recipes", recipe(meta="1") + "\u2028" + recipe(meta="2") + "\n"),
        ("U+0085 between two recipes", recipe(meta="1") + "\u0085" + recipe(meta="2") + "\n"),
        ("a vertical tab and a form feed between two recipes", recipe(meta="1") + "\x0b" + recipe(meta="2") + "\x0c"
         + recipe(meta="3")),
        ("trailing whitespace of every kind Java knows", recipe() + " \t\u2028\u2029\u1680\u2003\u205f\u3000\x1c\x1f\x0b"),
        ("a trailing no-break space", recipe() + "\u00a0"),
        ("a trailing U+0085", recipe() + "\u0085"),
        ("a trailing control character", recipe() + "\u0001"),
        ("spaces around the spec and its parts", recipe(spec="  cube ; 1 ; a:b , c:d#00ff00 ;a:b; a:b  ")),
        ("comments", "# c\n   # c\n\t# c\n\u0001# c\n#" + recipe() + "\n" + recipe(meta="2")),
        ("a line that only looks like a comment", "\u00a0# c\n\u2028# c\n"),
        ("blank and whitespace-only lines", "\n  \n\t\n\u2028\n\r\n" + recipe()),
        ("no line feed after the last recipe", recipe()),
        ("a bad tint", recipe(spec="sprite;a:b#GGGGGG") + "\n" + recipe(meta="2", spec="sprite;a:b#FFF")
         + "\n" + recipe(meta="3", spec="sprite;a:b##ffffff") + "\n" + recipe(meta="4", spec="sprite;a:b#12345678")
         + "\n" + recipe(meta="5", spec="sprite;#ffffff") + "\n" + recipe(meta="6", spec="sprite;a:b#")),
        ("a good tint in both cases", recipe(spec="sprite;a:b#aBcDeF")),
        ("the wrong number of parts", recipe(spec="cube;top=a;side=b;bottom=c") + "\n" + recipe(meta="2", spec="cube;1;a:b;a:b")
         + "\n" + recipe(meta="3", spec="cube;1;a:b;a:b;a:b;a:b") + "\n" + recipe(meta="4", spec="sprite;a:b;c:d")
         + "\n" + recipe(meta="5", spec=box("0,0,0,1,1,1")[:-4]) + "\n" + recipe(meta="6", spec="cube;1;a:b;a:b;a:b;")),
        ("a kind in the wrong case or with a prefix", recipe(spec="Cube;1;a:b;a:b;a:b") + "\n" + recipe(meta="2", spec="cubes;1;a:b;a:b;a:b")
         + "\n" + recipe(meta="3", spec=";a:b") + "\n" + recipe(meta="4", spec="")),
        ("heights that are not in (0, 1]", recipe(spec="cube;0;a:b;a:b;a:b") + "\n" + recipe(meta="2", spec="cube;1.0000001;a:b;a:b;a:b")
         + "\n" + recipe(meta="3", spec="cube;-1;a:b;a:b;a:b") + "\n" + recipe(meta="4", spec="cube;NaN;a:b;a:b;a:b")
         + "\n" + recipe(meta="5", spec="cube;Infinity;a:b;a:b;a:b") + "\n" + recipe(meta="6", spec="cube;1e999;a:b;a:b;a:b")
         + "\n" + recipe(meta="7", spec="cube;1,0;a:b;a:b;a:b") + "\n" + recipe(meta="8", spec="cube;\u0661;a:b;a:b;a:b")
         + "\n" + recipe(meta="9", spec="cube;1e-999;a:b;a:b;a:b")),
        ("heights that are not Java numbers", recipe(spec="cube;1_0;a:b;a:b;a:b") + "\n" + recipe(meta="2", spec="cube;0x1;a:b;a:b;a:b")
         + "\n" + recipe(meta="3", spec="cube;1e;a:b;a:b;a:b") + "\n" + recipe(meta="4", spec="cube;.;a:b;a:b;a:b")
         + "\n" + recipe(meta="5", spec="cube;1 0;a:b;a:b;a:b") + "\n" + recipe(meta="6", spec="cube;1ff;a:b;a:b;a:b")),
        ("box corners out of range, missing, extra or not numbers", recipe(spec=box("-4.001,0,0,1,1,1")) + "\n"
         + recipe(meta="2", spec=box("0,0,0,1,1,4.5")) + "\n" + recipe(meta="3", spec=box("0,0,0,1,1"))
         + "\n" + recipe(meta="4", spec=box("0,0,0,1,1,1,1")) + "\n" + recipe(meta="5", spec=box("0,0,0,1,1,NaN"))
         + "\n" + recipe(meta="6", spec=box("0,0,0,1,1,")) + "\n" + recipe(meta="7", spec=box("0,0,0,1,1,1e999"))),
        ("a box that is not ordered", recipe(spec=box("1,1,1,0,0,0"))),
        ("texture names that are fine", recipe(spec="sprite;plain") + "\n" + recipe(meta="2", spec="sprite;..:x")
         + "\n" + recipe(meta="3", spec="sprite;a-b_c.d:e/f.g-h") + "\n" + recipe(meta="4", spec="sprite;discordsync:inventoryx")),
        ("texture names with dots, colons, slashes or spaces", recipe(spec="sprite;a:b/./c") + "\n"
         + recipe(meta="2", spec="sprite;a:b/../c") + "\n" + recipe(meta="3", spec="sprite;a:b:c")
         + "\n" + recipe(meta="4", spec="sprite;a:b/") + "\n" + recipe(meta="5", spec="sprite;a:/b")
         + "\n" + recipe(meta="6", spec="sprite;a b:c") + "\n" + recipe(meta="7", spec="sprite;\u00e9:b")
         + "\n" + recipe(meta="8", spec="sprite;a:b||c:d") + "\n" + recipe(meta="9", spec="sprite;.:.")),
        ("a name of a captured picture", recipe(spec="sprite;discordsync:inventory/x") + "\n"
         + recipe(meta="2", spec="sprite;DiscordSync:INVENTORY/x/y") + "\n" + recipe(meta="3", spec="sprite;a:b|discordsync:inventory/x")),
        ("eight layers and nine", recipe(spec="sprite;" + ",".join("a:b%d" % i for i in range(8))) + "\n"
         + recipe(meta="2", spec="sprite;" + ",".join("a:b%d" % i for i in range(9)))),
        ("an empty layer", recipe(spec="sprite;a:b,,c:d") + "\n" + recipe(meta="2", spec="sprite;a:b,")),
        ("too few and too many columns", "a:b\t1\tsprite;a:b\na:b\t1\t\tsprite;a:b\textra\njust text\n\t\t\t"),
        ("a line of exactly the longest length and one more", recipe(spec="sprite;x:" + "y" * (8192 - len(recipe(spec="sprite;x:"))))
         + "\n" + recipe(meta="2", spec="sprite;x:" + "y" * (8193 - len(recipe(meta="2", spec="sprite;x:"))))),
        ("a long line of emoji (counted in UTF-16 characters)", recipe(registry="\U0001f600" * 4097) + "\n"
         + recipe(meta="2", registry="\U0001f600" * 4000)),
        ("a long comment", "# " + "c" * 20000 + "\n" + recipe()),
    ]
    return cases


def find_java_for_probe():
    """(java executable, core classes directory) or (None, why not)."""
    classes = Path(os.environ.get("DISCORDSYNC_CORE_CLASSES") or SCRIPTS.parent / "core" / "build" / "classes" / "java" / "main")
    if not (classes / "dev" / "robothanzo" / "discordsync" / "core" / "item" / "InventoryRecipes.class").is_file():
        return None, "the core classes are not built (./gradlew :core:compileJava; looked in %s)" % classes
    candidates = []
    if os.environ.get("JAVA_HOME"):
        candidates.append(str(Path(os.environ["JAVA_HOME"]) / "bin" / "java"))
    candidates.append(shutil.which("java") or "")
    for java in candidates:
        if java and (Path(java).is_file() or Path(java + ".exe").is_file()):
            version = subprocess.run([java, "-version"], capture_output=True, text=True).stderr
            found = re.search(r'version "(\d+)', version)
            if found and int(found.group(1)) >= 11:
                return java, classes
    return None, "no java 11 or newer (JAVA_HOME, PATH) to run scripts/tests/ParseProbe.java"


class JavaParserAgreementTest(TempDirTestCase):
    """The packaging script says "N stored / M skipped": that is only true if it reads a recipes file as DiscordSync
    does. This runs the real InventoryRecipes.parse (through scripts/tests/ParseProbe.java) over the same files."""

    def test_python_and_java_keep_and_skip_the_same_lines(self):
        java, classes = find_java_for_probe()
        if java is None:
            self.skipTest(classes)
        cases = tricky_recipe_files()
        self.assertGreaterEqual(len(cases), 40)
        folder = self.dir / "cases"
        folder.mkdir()
        for number, (label, text) in enumerate(cases):
            (folder / ("%03d.tsv" % number)).write_bytes(text.encode("utf-8"))
        done = subprocess.run([java, "-cp", str(classes), str(SCRIPTS / "tests" / "ParseProbe.java"), str(folder)],
                              capture_output=True, text=True, encoding="utf-8", timeout=180)
        self.assertEqual(done.returncode, 0, done.stderr)
        results = {}
        for line in done.stdout.splitlines():
            name, kept, skipped = line.split("\t")
            results[name] = (int(kept), int(skipped))
        self.assertEqual(len(results), len(cases))

        disagreements = []
        for number, (label, text) in enumerate(cases):
            scan = pack.scan_recipes(text)
            if (scan.stored, scan.skipped) != results["%03d.tsv" % number]:
                disagreements.append("%s: python kept %d / skipped %d (%s), java kept %d / skipped %d"
                                     % (label, scan.stored, scan.skipped, scan.listed[:2], *results["%03d.tsv" % number]))
        self.assertEqual(disagreements, [])
        # the table must have teeth: plenty on both sides
        self.assertGreater(sum(kept for kept, _ in results.values()), 25)
        self.assertGreater(sum(skipped for _, skipped in results.values()), 60)

    def test_a_real_looking_file_is_read_the_same_by_both(self):
        java, classes = find_java_for_probe()
        if java is None:
            self.skipTest(classes)
        lines = []
        for meta in range(300):
            lines.append("gregtech:gt.blockmachines\t%d\t\tcube;1;gregtech:blocks/iconsets/MACHINE_CASING_%d;"
                         "gregtech:blocks/iconsets/OVERLAY_%d#c8c8ff,gregtech:blocks/iconsets/GLOW;gregtech:blocks/iconsets/R"
                         % (meta, meta % 9, meta % 5))
        text = "# header\n" + "\n".join(lines) + "\n"
        folder = self.dir / "real"
        folder.mkdir()
        (folder / "000.tsv").write_bytes(text.encode("utf-8"))
        done = subprocess.run([java, "-cp", str(classes), str(SCRIPTS / "tests" / "ParseProbe.java"), str(folder)],
                              capture_output=True, text=True, encoding="utf-8", timeout=180)
        self.assertEqual(done.returncode, 0, done.stderr)
        self.assertEqual(done.stdout.strip().split("\t")[1:], ["300", "0"])
        self.assertEqual(pack.validate_recipes(text), 300)


if __name__ == "__main__":
    unittest.main()
