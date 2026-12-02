"""Package the captured inventory PNGs from a DiscordSync jar or capture ZIP."""

import argparse
from pathlib import Path
from zipfile import ZipFile, ZipInfo


PREFIX = "assets/discordsync/textures/inventory/"


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path, help="jar or ZIP containing captured inventory PNGs")
    parser.add_argument("output", type=Path, help="path for the standalone ZIP")
    args = parser.parse_args()
    if args.source.resolve() == args.output.resolve():
        parser.error("the source and output must be different files")

    with ZipFile(args.source) as source:
        names = sorted(name for name in source.namelist() if name.startswith(PREFIX) and name.endswith(".png"))
        if not names or len(names) != len(set(names)):
            parser.error("the source must contain inventory PNGs with unique paths")
        args.output.parent.mkdir(parents=True, exist_ok=True)
        with ZipFile(args.output, "w") as output:
            for name in names:
                output.writestr(ZipInfo(name), source.read(name))
    print(f"Wrote {len(names):,} icons to {args.output}")


if __name__ == "__main__":
    main()
