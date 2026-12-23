"""Makes the book fonts in src/engine/fonts from the variable fonts of Google Fonts.

    pip install fonttools
    python3 scripts/fonts.py <folder with the sources> [<folder to write to>]

Sources, from https://github.com/google/fonts (SIL Open Font License, see src/engine/fonts/OFL.txt):
    ofl/literata  Literata[opsz,wght].ttf, Literata-Italic[opsz,wght].ttf
    ofl/notosans  NotoSans[wdth,wght].ttf, NotoSans-Italic[wdth,wght].ttf
    ofl/notoserif NotoSerif[wdth,wght].ttf

The page engine takes only fixed styles, so each source gives a regular and a bold file, with the
letters of Latin (Vietnamese included), Greek and Cyrillic. The font for letters the others lack is
the phone app's own (Builder/fonts/ttf, Noto Serif 1.03, Apache License 2.0), whole. For signs, which
belong to no script, it is a newer Noto Serif: 1.03 has no ⸺, ※ or ₁.
"""
import sys
from pathlib import Path

from fontTools import subset
from fontTools.ttLib import TTFont
from fontTools.unicodedata import script
from fontTools.varLib import instancer

WEB = Path(__file__).resolve().parent.parent
FALLBACK = WEB.parent / "Builder/fonts/ttf/NotoSerif-Regular.ttf"
SOURCES = [
	("Literata[opsz,wght].ttf", {"opsz": 12}, "Literata", False),
	("Literata-Italic[opsz,wght].ttf", {"opsz": 12}, "Literata", True),
	("NotoSans[wdth,wght].ttf", {"wdth": 100}, "NotoSans", False),
	("NotoSans-Italic[wdth,wght].ttf", {"wdth": 100}, "NotoSans", True),
]
LETTERS = [
	(0x0000, 0x052F), (0x1E00, 0x1FFF),  # Latin, accents, Greek, Cyrillic
	(0x2000, 0x209F), (0x20A0, 0x20CF), (0x2100, 0x22FF), (0x25A0, 0x25FF),  # punctuation, money, signs, arrows
	(0xFB00, 0xFB06), (0xFEFF, 0xFEFF), (0xFFFD, 0xFFFD),
]
NO_WIDTH = [0x061C, *range(0x2060, 0x2070), *range(0xFE00, 0xFE10)]


def cut(font, letters):
	"""Leaves these letters, and what makes them stand well together."""
	options = subset.Options(hinting=False, notdef_outline=True, name_IDs=["*"],
		layout_features=["kern", "liga", "mark", "mkmk", "ccmp", "locl", "calt"])
	cutter = subset.Subsetter(options)
	cutter.populate(unicodes=letters)
	cutter.subset(font)


def mend(font):
	"""Signs without a width must not show as boxes, and the two other hyphens are plain ones."""
	nothing = font.getBestCmap().get(0x200B)
	for table in font["cmap"].tables:
		if not table.isUnicode():
			continue
		if nothing:
			table.cmap.update((c, nothing) for c in NO_WIDTH)
		for hyphen in (0x2010, 0x2011):
			table.cmap.setdefault(hyphen, table.cmap[0x2D])


def name_style(font, weight, italic):
	bold = weight == 700
	font["head"].macStyle = bold | italic << 1
	font["OS/2"].fsSelection = font["OS/2"].fsSelection & ~0x61 | bold << 5 | italic | (not bold and not italic) << 6
	font["OS/2"].usWeightClass = weight


def save(font, file):
	font.save(file)
	print(file, file.stat().st_size)


def main(sources, out):
	for source, axes, family, italic in SOURCES:
		for weight in (400, 700):
			font = instancer.instantiateVariableFont(TTFont(sources / source), {**axes, "wght": weight})
			cut(font, [c for first, last in LETTERS for c in range(first, last + 1)])
			mend(font)
			name_style(font, weight, italic)
			style = ("Bold" if weight == 700 else "") + ("Italic" if italic else "")
			save(font, out / f"{family}-{style or 'Regular'}.ttf")
	font = instancer.instantiateVariableFont(TTFont(sources / "NotoSerif[wdth,wght].ttf"), {"wdth": 100, "wght": 400})
	cut(font, [c for c in font.getBestCmap() if script(chr(c)) == "Zyyy"])
	mend(font)
	save(font, out / "NotoSerif-Signs.ttf")
	font = TTFont(FALLBACK)
	mend(font)
	save(font, out / FALLBACK.name)


if __name__ == "__main__":
	if not 2 <= len(sys.argv) <= 3:
		sys.exit(__doc__)
	main(Path(sys.argv[1]), Path(sys.argv[2]) if len(sys.argv) > 2 else WEB / "src/engine/fonts")
