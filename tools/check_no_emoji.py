#!/usr/bin/env python3
"""Fail if production Android source/resources contain pictographic emoji glyphs."""
from pathlib import Path
import sys

ROOT = Path(__file__).resolve().parents[1]
TREES = (ROOT / "app/src/main", ROOT / "app/src/qa", ROOT / "tester/src/main")
EXTENSIONS = {".kt", ".java", ".xml", ".json", ".properties"}
# ✓ and ✕ are monochrome text marks used as status controls, not emoji pictographs.
TEXT_MARKS = {"✓", "✕"}


def is_emoji(ch: str) -> bool:
    if ch in TEXT_MARKS:
        return False
    cp = ord(ch)
    return (
        0x1F000 <= cp <= 0x1FAFF
        or 0x2300 <= cp <= 0x23FF
        or 0x2600 <= cp <= 0x27BF
        or 0x2B00 <= cp <= 0x2BFF
        or cp in {0xFE0F, 0x200D}
    )


def main() -> int:
    failures = []
    for tree in TREES:
        for path in tree.rglob("*"):
            if not path.is_file() or path.suffix not in EXTENSIONS:
                continue
            for line_no, line in enumerate(path.read_text(errors="replace").splitlines(), 1):
                chars = sorted({ch for ch in line if is_emoji(ch)})
                if chars:
                    glyphs = " ".join(f"U+{ord(ch):04X}" for ch in chars)
                    failures.append(f"{path.relative_to(ROOT)}:{line_no}: {glyphs}")
    if failures:
        print("Emoji glyphs found in production sources/resources:", file=sys.stderr)
        print("\n".join(failures), file=sys.stderr)
        return 1
    print("No pictographic emoji glyphs in production Android sources/resources.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
