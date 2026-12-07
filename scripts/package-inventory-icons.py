"""Package the captured inventory PNGs from a DiscordSync jar or capture ZIP into a standalone icon pack.

With --id, --name and --revision the pack also carries discordsync-pack.json, which is how DiscordSync knows which
pack and revision is installed (a pack without it counts as revision 1 of an unknown pack). Raise --revision for each new
upload of the same pack, then add the entry this script prints to packs/inventory-icons.json once the ZIP is published.
"""

import argparse
import hashlib
import json
import re
from pathlib import Path
from zipfile import ZipFile, ZipInfo


PREFIX = "assets/discordsync/textures/inventory/"
METADATA = "discordsync-pack.json"
SAFE_ID = re.compile(r"[A-Za-z0-9._-]{1,64}")


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("source", type=Path, help="jar or ZIP containing captured inventory PNGs")
    parser.add_argument("output", type=Path, help="path for the standalone ZIP")
    parser.add_argument("--id", help="the pack's id, for example gtnh-2.9.2 (letters, digits, . _ -)")
    parser.add_argument("--name", help="the pack's display name, for example 'GT New Horizons 2.9.2'")
    parser.add_argument("--revision", type=int, help="1 for the first upload of the pack, raised for each new one")
    parser.add_argument("--minecraft", default="", help="the Minecraft version the pack is for, for the manifest entry")
    parser.add_argument("--url", default="", help="where the ZIP will be published, for the manifest entry")
    parser.add_argument("--notes", default="", help="what changed in this revision, for the manifest entry")
    args = parser.parse_args()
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

    with ZipFile(args.source) as source:
        names = sorted(name for name in source.namelist() if name.startswith(PREFIX) and name.endswith(".png"))
        if not names or len(names) != len(set(names)):
            parser.error("the source must contain inventory PNGs with unique paths")
        args.output.parent.mkdir(parents=True, exist_ok=True)
        with ZipFile(args.output, "w") as output:
            if args.id is not None:
                metadata = {"id": args.id, "name": args.name, "revision": args.revision}
                output.writestr(ZipInfo(METADATA), json.dumps(metadata, indent=2) + "\n")
            for name in names:
                output.writestr(ZipInfo(name), source.read(name))
    print(f"Wrote {len(names):,} icons to {args.output}")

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
        print("Entry for packs/inventory-icons.json:")
        print(json.dumps(entry, indent=2))


if __name__ == "__main__":
    main()
