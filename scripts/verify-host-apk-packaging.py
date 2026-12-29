#!/usr/bin/env python3
"""Check release Host ZIP methods without changing or re-signing the APK."""
import argparse
from pathlib import Path
import re
import subprocess
import sys
import zipfile


def verify_methods(apk: Path) -> int:
    with zipfile.ZipFile(apk) as archive:
        dex_entries = [entry for entry in archive.infolist()
                       if re.fullmatch(r"classes(?:\d+)?\.dex", entry.filename)]
        if not any(entry.filename == "classes.dex" for entry in dex_entries):
            raise ValueError("missing primary classes.dex")
        for entry in dex_entries:
            if entry.compress_type != zipfile.ZIP_DEFLATED:
                raise ValueError(f"{entry.filename} must use DEFLATE in a release Host APK")
        if "resources.arsc" not in archive.namelist():
            raise ValueError("missing resources.arsc")
        if archive.getinfo("resources.arsc").compress_type != zipfile.ZIP_STORED:
            raise ValueError("resources.arsc must remain uncompressed")
        return len(dex_entries)


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    parser.add_argument("--zipalign", required=True, type=Path, help="Android SDK zipalign tool")
    args = parser.parse_args()
    try:
        dex_count = verify_methods(args.apk)
        subprocess.run([args.zipalign, "-c", "-P", "16", "4", args.apk], check=True)
    except (ValueError, OSError, zipfile.BadZipFile, subprocess.CalledProcessError) as error:
        print(f"Host APK packaging check failed: {error}", file=sys.stderr)
        return 1
    print(f"{args.apk.name}: {dex_count} deflated DEX file(s); resources and ZIP alignment OK")
    return 0


if __name__ == "__main__":
    sys.exit(main())
