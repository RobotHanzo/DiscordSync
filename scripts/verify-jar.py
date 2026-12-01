#!/usr/bin/env python3
"""Checks that a built DiscordSync mod jar is packaged correctly.

These are the packaging mistakes that compile fine and pass unit tests but break on a real server:

  * a class compiled for newer than Java 8 (1.7.10 servers mostly run Java 8; FML's ASM 5 scanner chokes on it)
  * leftover multi-release / module-info entries
  * a bundled library that was NOT relocated (it would clash with other mods' copies)
  * the SLF4J provider registration lost or not relocated (library logging would vanish)
  * mcmod.info still containing its ${modVersion} placeholder
  * a platform class that was never reobfuscated to SRG names (it would fail with NoSuchMethodError)

Usage: verify-jar.py JAR --version 1.2.3 [--srg CLASS=MCP_NAME ...] [--require-class CLASS ...]
"""
import argparse
import re
import struct
import sys
import zipfile

ROOT_PACKAGE = "dev/robothanzo/discordsync"
JAVA_8_MAJOR = 52
# Third-party roots that must only ever appear under <ROOT_PACKAGE>/libs/ (JDA itself stays net/dv8tion/jda).
UNRELOCATED = re.compile(r"^(okhttp3|okio|kotlin|kotlinx|com/fasterxml|org/slf4j|org/yaml|gnu/trove|"
                         r"com/neovisionaries|org/apache/commons|org/jetbrains|org/intellij)/")


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("jar")
    parser.add_argument("--version", required=True, help="the version the jar is expected to carry in mcmod.info")
    parser.add_argument("--srg", action="append", default=[], metavar="CLASS=MCP_NAME",
                        help="a class that must have been reobfuscated: its bytes must not contain MCP_NAME")
    parser.add_argument("--require-class", action="append", default=[], metavar="CLASS")
    args = parser.parse_args()

    failures = []

    def check(ok: bool, description: str, detail: str = "") -> None:
        print(("  ok    " if ok else "  FAIL  ") + description + ("" if ok or not detail else "  (" + detail + ")"))
        if not ok:
            failures.append(description)

    with zipfile.ZipFile(args.jar) as jar:
        names = jar.namelist()
        classes = [n for n in names if n.endswith(".class")]
        check(len(classes) > 1000, "the jar bundles the libraries", f"{len(classes)} classes")

        too_new = []
        for name in classes:
            major = struct.unpack(">H", jar.read(name)[6:8])[0]
            if major > JAVA_8_MAJOR:
                too_new.append(f"{name} ({major})")
        check(not too_new, "every class is Java 8 compatible", ", ".join(too_new[:3]))

        multi_release = [n for n in names if n.startswith("META-INF/versions/") or n.endswith("module-info.class")]
        check(not multi_release, "no multi-release or module-info entries", ", ".join(multi_release[:3]))

        stray = [n for n in names if UNRELOCATED.match(n)]
        check(not stray, "no third-party library is left unrelocated", ", ".join(stray[:3]))
        check(any(n.startswith(ROOT_PACKAGE + "/libs/okhttp3/") for n in names), "libraries were relocated into libs/")
        check(any(n.startswith("net/dv8tion/jda/") for n in names), "JDA is bundled under its real name")

        services = {n: jar.read(n).decode("utf-8", "replace") for n in names if n.startswith("META-INF/services/") and not n.endswith("/")}
        provider = [n for n in services if n.endswith("org.slf4j.spi.SLF4JServiceProvider")]
        check(len(provider) == 1 and provider[0] == "META-INF/services/" + ROOT_PACKAGE.replace("/", ".") + ".libs.org.slf4j.spi.SLF4JServiceProvider",
              "the SLF4J service file is relocated", ", ".join(provider))
        check(bool(provider) and "DsSlf4jServiceProvider" in services[provider[0]], "the SLF4J service file names our provider")
        check("META-INF/services/org.slf4j.spi.SLF4JServiceProvider" not in names, "no unrelocated SLF4J service file")

        mcmod = jar.read("mcmod.info").decode("utf-8") if "mcmod.info" in names else ""
        check('"modid": "discordsync"' in mcmod, "mcmod.info is present")
        check("${" not in mcmod and f'"version": "{args.version}"' in mcmod, "mcmod.info carries the real version", args.version)

        for cls in args.require_class:
            check(cls in names, f"required class present: {cls}")
        for spec in args.srg:
            cls, mcp_name = spec.split("=", 1)
            data = jar.read(cls) if cls in names else b""
            check(bool(data) and mcp_name.encode() not in data and b"field_" in data,
                  f"{cls.rsplit('/', 1)[-1]} was reobfuscated to SRG names", f"still contains '{mcp_name}'" if mcp_name.encode() in data else "")

    print()
    if failures:
        print(f"JAR VERIFICATION FAILED ({len(failures)} problem(s))")
        return 1
    print("JAR VERIFIED")
    return 0


if __name__ == "__main__":
    sys.exit(main())
