#!/usr/bin/env python3
"""Writes app/src/main/assets/fonts/PokemonClassic.ttf: PokeFlower's default vanilla-style pixel font (CC0).

Clean-room bitmap pixel font designed for PokeFlower with authentic handheld RPG proportions on Pixel
Operator's exact metric grid:
  - 1600 units/em, 100 units per font pixel (UPM=1600, PX=100)
  - ascent 1300, descent -300, line gap 72
  - 9px capitals (capHeight = 900/1600 = 0.5625), 6px x-height, 2px descenders
  - ~6px proportional advance (5px ink + 1px spacing) so every layout sized to PixelSmall/PixelOperator fits
  - Foreground ink only (no baked shadow; GbaText draws dynamic 1px pixel drop shadows)

Missing glyphs (CJK, Hangul, Cyrillic, rare symbols) fall back cleanly to PixelOperator -> PixelMplusJP /
GalmuriKO / PixelCJK / GalmuriCYR on the exact same 16px em and baseline.

    python3 scripts/gen_pokemon_font.py          (writes PokemonClassic.ttf)
    python3 scripts/gen_pokemon_font.py --check  (fails if PokemonClassic.ttf is stale)
    python3 scripts/gen_pokemon_font.py --preview (prints ASCII art of A-Z, a-z, 0-9, and symbols)
"""
import os
import struct
import sys
import unicodedata

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
OUT = os.path.join(ROOT, "app/src/main/assets/fonts/PokemonClassic.ttf")

UPM, PX, ASC, DESC, GAP = 1600, 100, 1300, -300, 72
CAP_ROWS = 9          # rows 0..8 sit above baseline (y=0..900); rows 9..11 are descenders (y=-100..-300)
X_ROWS = 6            # lowercase body occupies rows 3..8 (y=0..600)
FAMILY = "PokeFlower Classic"

# Each entry: char -> (ink_width, rows[, top_row_offset])
# Advance width = (ink_width + 1) * PX (space is explicit).
# Rows start at `top` (default 0 = cap top, y=900 down to y=800). Row 8 sits on the baseline (y=0..100).
# Negative `top` puts diacritics above cap height (e.g., top=-3 starts at row -3, y=1200, safely inside ASC=1300).
BASE_GLYPHS = {
    " ": (3, []),
    "!": (2, [
        "##",
        "##",
        "##",
        "##",
        "##",
        "##",
        "..",
        "##",
        "##",
    ]),
    '"': (4, [
        "#..#",
        "#..#",
        "#..#",
    ]),
    "#": (5, [
        ".....",
        ".#.#.",
        "#####",
        ".#.#.",
        ".#.#.",
        "#####",
        ".#.#.",
        ".....",
        ".....",
    ]),
    "$": (5, [
        "..#..",
        ".####",
        "#.#..",
        "#.#..",
        ".###.",
        "..#.#",
        "..#.#",
        "####.",
        "..#..",
    ]),
    "%": (5, [
        ".....",
        "##..#",
        "##.#.",
        "..#..",
        "..#..",
        ".#.##",
        "#..##",
        ".....",
        ".....",
    ]),
    "&": (5, [
        ".###.",
        "#...#",
        "#...#",
        ".###.",
        "#.#..",
        "#..#.",
        "#..#.",
        "#...#",
        ".###.",
    ]),
    "'": (2, [
        ".#",
        ".#",
        "#.",
    ]),
    "(": (3, [
        "..#",
        ".#.",
        "#..",
        "#..",
        "#..",
        "#..",
        "#..",
        ".#.",
        "..#",
    ]),
    ")": (3, [
        "#..",
        ".#.",
        "..#",
        "..#",
        "..#",
        "..#",
        "..#",
        ".#.",
        "#..",
    ]),
    "*": (5, [
        ".....",
        "..#..",
        "#.#.#",
        ".###.",
        "#.#.#",
        "..#..",
        ".....",
        ".....",
        ".....",
    ]),
    "+": (5, [
        ".....",
        ".....",
        "..#..",
        "..#..",
        "#####",
        "..#..",
        "..#..",
        ".....",
        ".....",
    ]),
    ",": (2, [
        "..",
        "..",
        "..",
        "..",
        "..",
        "..",
        "..",
        ".#",
        ".#",
        "#.",
    ]),
    "-": (4, [
        "....",
        "....",
        "....",
        "....",
        "####",
        "....",
        "....",
        "....",
        "....",
    ]),
    ".": (2, [
        "..",
        "..",
        "..",
        "..",
        "..",
        "..",
        "..",
        "##",
        "##",
    ]),
    "/": (5, [
        "....#",
        "....#",
        "...#.",
        "...#.",
        "..#..",
        ".#...",
        ".#...",
        "#....",
        "#....",
    ]),
    # Digits 0-9: rounded-square classic Pokémon silhouettes, 9px tall, 5px wide
    "0": (5, [
        ".###.",
        "#...#",
        "#...#",
        "#...#",
        "#...#",
        "#...#",
        "#...#",
        "#...#",
        ".###.",
    ]),
    "1": (5, [
        "..#..",
        ".##..",
        "###..",
        "..#..",
        "..#..",
        "..#..",
        "..#..",
        "..#..",
        "#####",
    ]),
    "2": (5, [
        ".###.",
        "#...#",
        "....#",
        "....#",
        ".###.",
        "#....",
        "#....",
        "#....",
        "#####",
    ]),
    "3": (5, [
        ".###.",
        "#...#",
        "....#",
        "....#",
        ".###.",
        "....#",
        "....#",
        "#...#",
        ".###.",
    ]),
    "4": (5, [
        "...#.",
        "..##.",
        ".#.#.",
        "#..#.",
        "#..#.",
        "#####",
        "...#.",
        "...#.",
        "...#.",
    ]),
    "5": (5, [
        "#####",
        "#....",
        "#....",
        "####.",
        "....#",
        "....#",
        "....#",
        "#...#",
        ".###.",
    ]),
    "6": (5, [
        ".###.",
        "#...#",
        "#....",
        "####.",
        "#...#",
        "#...#",
        "#...#",
        "#...#",
        ".###.",
    ]),
    "7": (5, [
        "#####",
        "#...#",
        "....#",
        "...#.",
        "..#..",
        "..#..",
        "..#..",
        "..#..",
        "..#..",
    ]),
    "8": (5, [
        ".###.",
        "#...#",
        "#...#",
        "#...#",
        ".###.",
        "#...#",
        "#...#",
        "#...#",
        ".###.",
    ]),
    "9": (5, [
        ".###.",
        "#...#",
        "#...#",
        "#...#",
        ".####",
        "....#",
        "....#",
        "#...#",
        ".###.",
    ]),
    ":": (2, [
        "..",
        "..",
        "##",
        "##",
        "..",
        "..",
        "##",
        "##",
        "..",
    ]),
    ";": (2, [
        "..",
        "..",
        "##",
        "##",
        "..",
        "..",
        ".#",
        ".#",
        "#.",
    ]),
    "<": (4, [
        "....",
        "...#",
        "..#.",
        ".#..",
        "#...",
        ".#..",
        "..#.",
        "...#",
        "....",
    ]),
    "=": (4, [
        "....",
        "....",
        "....",
        "####",
        "....",
        "####",
        "....",
        "....",
        "....",
    ]),
    ">": (4, [
        "....",
        "#...",
        ".#..",
        "..#.",
        "...#",
        "..#.",
        ".#..",
        "#...",
        "....",
    ]),
    "?": (5, [
        ".###.",
        "#...#",
        "....#",
        "...#.",
        "..#..",
        "..#..",
        ".....",
        "..#..",
        "..#..",
    ]),
    "@": (5, [
        ".###.",
        "#...#",
        "#.##.",
        "#.#.#",
        "#.#.#",
        "#.##.",
        "#....",
        "#...#",
        ".###.",
    ]),
    # Uppercase A-Z: chunky rounded-square Gen 4 / Gen 3 Pokémon proportions, 9px tall
    "A": (5, [
        ".###.",
        "#...#",
        "#...#",
        "#...#",
        "#...#",
        "#####",
        "#...#",
        "#...#",
        "#...#",
    ]),
    "B": (5, [
        "####.",
        "#...#",
        "#...#",
        "#...#",
        "####.",
        "#...#",
        "#...#",
        "#...#",
        "####.",
    ]),
    "C": (5, [
        ".###.",
        "#...#",
        "#....",
        "#....",
        "#....",
        "#....",
        "#....",
        "#...#",
        ".###.",
    ]),
    "D": (5, [
        "####.",
        "#...#",
        "#...#",
        "#...#",
        "#...#",
        "#...#",
        "#...#",
        "#...#",
        "####.",
    ]),
    "E": (5, [
        "#####",
        "#....",
        "#....",
        "#....",
        "####.",
        "#....",
        "#....",
        "#....",
        "#####",
    ]),
    "F": (5, [
        "#####",
        "#....",
        "#....",
        "#....",
        "####.",
        "#....",
        "#....",
        "#....",
        "#....",
    ]),
    "G": (5, [
        ".###.",
        "#...#",
        "#....",
        "#....",
        "#..##",
        "#...#",
        "#...#",
        "#...#",
        ".###.",
    ]),
    "H": (5, [
        "#...#",
        "#...#",
        "#...#",
        "#...#",
        "#####",
        "#...#",
        "#...#",
        "#...#",
        "#...#",
    ]),
    "I": (3, [
        "###",
        ".#.",
        ".#.",
        ".#.",
        ".#.",
        ".#.",
        ".#.",
        ".#.",
        "###",
    ]),
    "J": (5, [
        "..###",
        "...#.",
        "...#.",
        "...#.",
        "...#.",
        "...#.",
        "#..#.",
        "#..#.",
        ".##..",
    ]),
    "K": (5, [
        "#...#",
        "#...#",
        "#..#.",
        "#.#..",
        "##...",
        "#.#..",
        "#..#.",
        "#...#",
        "#...#",
    ]),
    "L": (5, [
        "#....",
        "#....",
        "#....",
        "#....",
        "#....",
        "#....",
        "#....",
        "#....",
        "#####",
    ]),
    "M": (5, [
        "#...#",
        "##.##",
        "##.##",
        "#.#.#",
        "#.#.#",
        "#...#",
        "#...#",
        "#...#",
        "#...#",
    ]),
    "N": (5, [
        "#...#",
        "##..#",
        "##..#",
        "#.#.#",
        "#.#.#",
        "#..##",
        "#..##",
        "#...#",
        "#...#",
    ]),
    "O": (5, [
        ".###.",
        "#...#",
        "#...#",
        "#...#",
        "#...#",
        "#...#",
        "#...#",
        "#...#",
        ".###.",
    ]),
    "P": (5, [
        "####.",
        "#...#",
        "#...#",
        "#...#",
        "####.",
        "#....",
        "#....",
        "#....",
        "#....",
    ]),
    "Q": (5, [
        ".###.",
        "#...#",
        "#...#",
        "#...#",
        "#...#",
        "#...#",
        "#.#.#",
        "#..#.",
        ".##.#",
    ]),
    "R": (5, [
        "####.",
        "#...#",
        "#...#",
        "#...#",
        "####.",
        "#..#.",
        "#...#",
        "#...#",
        "#...#",
    ]),
    "S": (5, [
        ".###.",
        "#...#",
        "#....",
        "#....",
        ".###.",
        "....#",
        "....#",
        "#...#",
        ".###.",
    ]),
    "T": (5, [
        "#####",
        "..#..",
        "..#..",
        "..#..",
        "..#..",
        "..#..",
        "..#..",
        "..#..",
        "..#..",
    ]),
    "U": (5, [
        "#...#",
        "#...#",
        "#...#",
        "#...#",
        "#...#",
        "#...#",
        "#...#",
        "#...#",
        ".###.",
    ]),
    "V": (5, [
        "#...#",
        "#...#",
        "#...#",
        "#...#",
        "#...#",
        "#...#",
        ".#.#.",
        ".#.#.",
        "..#..",
    ]),
    "W": (5, [
        "#...#",
        "#...#",
        "#...#",
        "#...#",
        "#.#.#",
        "#.#.#",
        "##.##",
        "##.##",
        "#...#",
    ]),
    "X": (5, [
        "#...#",
        "#...#",
        ".#.#.",
        ".#.#.",
        "..#..",
        ".#.#.",
        ".#.#.",
        "#...#",
        "#...#",
    ]),
    "Y": (5, [
        "#...#",
        "#...#",
        "#...#",
        ".#.#.",
        "..#..",
        "..#..",
        "..#..",
        "..#..",
        "..#..",
    ]),
    "Z": (5, [
        "#####",
        "....#",
        "...#.",
        "...#.",
        "..#..",
        ".#...",
        ".#...",
        "#....",
        "#####",
    ]),
    "[": (3, [
        "###",
        "#..",
        "#..",
        "#..",
        "#..",
        "#..",
        "#..",
        "#..",
        "###",
    ]),
    "\\": (5, [
        "#....",
        "#....",
        ".#...",
        ".#...",
        "..#..",
        "...#.",
        "...#.",
        "....#",
        "....#",
    ]),
    "]": (3, [
        "###",
        "..#",
        "..#",
        "..#",
        "..#",
        "..#",
        "..#",
        "..#",
        "###",
    ]),
    "^": (5, [
        "..#..",
        ".#.#.",
        "#...#",
    ]),
    "_": (5, [
        ".....",
        ".....",
        ".....",
        ".....",
        ".....",
        ".....",
        ".....",
        ".....",
        ".....",
        "#####",
    ]),
    "`": (2, [
        "#.",
        ".#",
    ]),
    # Lowercase a-z: 6px x-height (rows 3..8), 9px ascenders (rows 0..8), 2px descenders (rows 9..10)
    "a": (5, [
        ".....",
        ".....",
        ".....",
        ".###.",
        "....#",
        ".####",
        "#...#",
        "#...#",
        ".####",
    ]),
    "b": (5, [
        "#....",
        "#....",
        "#....",
        "####.",
        "#...#",
        "#...#",
        "#...#",
        "#...#",
        "####.",
    ]),
    "c": (5, [
        ".....",
        ".....",
        ".....",
        ".###.",
        "#...#",
        "#....",
        "#....",
        "#...#",
        ".###.",
    ]),
    "d": (5, [
        "....#",
        "....#",
        "....#",
        ".####",
        "#...#",
        "#...#",
        "#...#",
        "#...#",
        ".####",
    ]),
    "e": (5, [
        ".....",
        ".....",
        ".....",
        ".###.",
        "#...#",
        "#####",
        "#....",
        "#...#",
        ".###.",
    ]),
    "f": (4, [
        "..##",
        ".#..",
        ".#..",
        "####",
        ".#..",
        ".#..",
        ".#..",
        ".#..",
        ".#..",
    ]),
    "g": (5, [
        ".....",
        ".....",
        ".....",
        ".####",
        "#...#",
        "#...#",
        "#...#",
        "#...#",
        ".####",
        "....#",
        ".###.",
    ]),
    "h": (5, [
        "#....",
        "#....",
        "#....",
        "####.",
        "#...#",
        "#...#",
        "#...#",
        "#...#",
        "#...#",
    ]),
    "i": (2, [
        "..",
        "#.",
        "..",
        "#.",
        "#.",
        "#.",
        "#.",
        "#.",
        "##",
    ]),
    "j": (3, [
        "...",
        "..#",
        "...",
        "..#",
        "..#",
        "..#",
        "..#",
        "..#",
        "..#",
        "..#",
        "##.",
    ]),
    "k": (5, [
        "#....",
        "#....",
        "#....",
        "#..#.",
        "#.#..",
        "##...",
        "#.#..",
        "#..#.",
        "#...#",
    ]),
    "l": (2, [
        "#.",
        "#.",
        "#.",
        "#.",
        "#.",
        "#.",
        "#.",
        "#.",
        "##",
    ]),
    "m": (5, [
        ".....",
        ".....",
        ".....",
        "##.#.",
        "#.#.#",
        "#.#.#",
        "#.#.#",
        "#.#.#",
        "#.#.#",
    ]),
    "n": (5, [
        ".....",
        ".....",
        ".....",
        "####.",
        "#...#",
        "#...#",
        "#...#",
        "#...#",
        "#...#",
    ]),
    "o": (5, [
        ".....",
        ".....",
        ".....",
        ".###.",
        "#...#",
        "#...#",
        "#...#",
        "#...#",
        ".###.",
    ]),
    "p": (5, [
        ".....",
        ".....",
        ".....",
        "####.",
        "#...#",
        "#...#",
        "#...#",
        "#...#",
        "####.",
        "#....",
        "#....",
    ]),
    "q": (5, [
        ".....",
        ".....",
        ".....",
        ".####",
        "#...#",
        "#...#",
        "#...#",
        "#...#",
        ".####",
        "....#",
        "....#",
    ]),
    "r": (4, [
        "....",
        "....",
        "....",
        "#.##",
        "##..",
        "#...",
        "#...",
        "#...",
        "#...",
    ]),
    "s": (5, [
        ".....",
        ".....",
        ".....",
        ".####",
        "#....",
        ".###.",
        "....#",
        "....#",
        "####.",
    ]),
    "t": (4, [
        "....",
        ".#..",
        ".#..",
        "####",
        ".#..",
        ".#..",
        ".#..",
        ".#..",
        "..##",
    ]),
    "u": (5, [
        ".....",
        ".....",
        ".....",
        "#...#",
        "#...#",
        "#...#",
        "#...#",
        "#...#",
        ".####",
    ]),
    "v": (5, [
        ".....",
        ".....",
        ".....",
        "#...#",
        "#...#",
        "#...#",
        ".#.#.",
        ".#.#.",
        "..#..",
    ]),
    "w": (5, [
        ".....",
        ".....",
        ".....",
        "#...#",
        "#...#",
        "#.#.#",
        "#.#.#",
        "##.##",
        "#...#",
    ]),
    "x": (5, [
        ".....",
        ".....",
        ".....",
        "#...#",
        ".#.#.",
        "..#..",
        "..#..",
        ".#.#.",
        "#...#",
    ]),
    "y": (5, [
        ".....",
        ".....",
        ".....",
        "#...#",
        "#...#",
        "#...#",
        "#...#",
        "#...#",
        ".####",
        "....#",
        ".###.",
    ]),
    "z": (5, [
        ".....",
        ".....",
        ".....",
        "#####",
        "...#.",
        "..#..",
        ".#...",
        "#....",
        "#####",
    ]),
    "{": (4, [
        "..##",
        ".#..",
        ".#..",
        ".#..",
        "#...",
        ".#..",
        ".#..",
        ".#..",
        "..##",
    ]),
    "|": (1, [
        "#",
        "#",
        "#",
        "#",
        "#",
        "#",
        "#",
        "#",
        "#",
    ]),
    "}": (4, [
        "##..",
        "..#.",
        "..#.",
        "..#.",
        "...#",
        "..#.",
        "..#.",
        "..#.",
        "##..",
    ]),
    "~": (5, [
        ".....",
        ".....",
        ".....",
        ".##.#",
        "#..#.",
    ]),
    # Extra Latin / punctuation / Pokémon UI symbols
    "×": (5, [
        ".....",
        ".....",
        "#...#",
        ".#.#.",
        "..#..",
        ".#.#.",
        "#...#",
        ".....",
        ".....",
    ]),
    "·": (2, [
        "..",
        "..",
        "..",
        "##",
        "##",
    ]),
    "ß": (5, [
        ".###.",
        "#...#",
        "#...#",
        "#.##.",
        "#...#",
        "#...#",
        "#...#",
        "#...#",
        "#.###",
    ]),
    "Œ": (7, [
        ".######",
        "#..#...",
        "#..#...",
        "#..#...",
        "#..####",
        "#..#...",
        "#..#...",
        "#..#...",
        ".######",
    ]),
    "œ": (7, [
        ".......",
        ".......",
        ".......",
        ".##.##.",
        "#..#..#",
        "#..####",
        "#..#...",
        "#..#..#",
        ".##.##.",
    ]),
    "¡": (2, [
        "..",
        "##",
        "##",
        "..",
        "##",
        "##",
        "##",
        "##",
        "##",
        "##",
    ]),
    "¿": (5, [
        ".....",
        "..#..",
        "..#..",
        ".....",
        "..#..",
        "..#..",
        ".#...",
        "#....",
        "#...#",
        ".###.",
    ]),
    "‘": (2, [
        ".#",
        "#.",
        "#.",
    ]),
    "’": (2, [
        ".#",
        ".#",
        "#.",
    ]),
    "“": (4, [
        ".#.#",
        "#.#.",
        "#.#.",
    ]),
    "”": (4, [
        ".#.#",
        ".#.#",
        "#.#.",
    ]),
    "…": (5, [
        ".....",
        ".....",
        ".....",
        ".....",
        ".....",
        ".....",
        ".....",
        ".....",
        "#.#.#",
    ]),
    "º": (3, [
        ".#.",
        "#.#",
        ".#.",
        "...",
        "###",
    ]),
    "°": (3, [
        ".#.",
        "#.#",
        ".#.",
    ]),
    "ª": (4, [
        ".##.",
        "...#",
        ".###",
        "#..#",
        ".###",
        "....",
        "####",
    ]),
    # Pokémon symbols: crisp, chunky, authentic DS/GBA proportions
    "♂": (7, [
        "....###",
        ".....##",
        "....#.#",
        ".###...",
        "#...#..",
        "#...#..",
        "#...#..",
        ".###...",
        ".......",
    ]),
    "♀": (5, [
        ".###.",
        "#...#",
        "#...#",
        "#...#",
        ".###.",
        "..#..",
        "#####",
        "..#..",
        "..#..",
    ]),
    "¥": (5, [
        "#...#",
        "#...#",
        ".#.#.",
        "#####",
        "..#..",
        "#####",
        "..#..",
        "..#..",
        "..#..",
    ]),
    # Pokédollar / Ruble sign (double-barred P/₽)
    "₽": (5, [
        "####.",
        "#...#",
        "#...#",
        "####.",
        "#....",
        "####.",
        "#....",
        "####.",
        "#....",
    ]),
    # Classic Pokémon menu selection triangle ▶ and scroll arrow ▼
    "▶": (5, [
        ".....",
        "#....",
        "##...",
        "###..",
        "####.",
        "###..",
        "##...",
        "#....",
        ".....",
    ]),
    "▼": (5, [
        ".....",
        ".....",
        ".....",
        "#####",
        "#####",
        ".###.",
        "..#..",
        ".....",
        ".....",
    ]),
}

# Diacritic pixel offsets relative to (mark_anchor_row, center_col)
DIACRITICS = {
    "\u0300": [(-2, -1), (-1, 0)],                             # grave `
    "\u0301": [(-2, 1), (-1, 0)],                              # acute ´
    "\u0302": [(-2, 0), (-1, -1), (-1, 1)],                    # circumflex ^
    "\u0308": [(-1, -1), (-1, 1)],                             # diaeresis ¨
    "\u0303": [(-2, -1), (-2, 0), (-1, 1), (-2, 2), (-1, -2)], # tilde ~
}

ACCENTED = "ÀÁÂÄÃÇÈÉÊËÌÍÎÏÑÒÓÔÖÕÙÚÛÜàáâäãçèéêëìíîïñòóôöõùúûü"


def compose_accented(ch):
    """Build accented Latin glyph from its base letter + diacritic, staying inside ASC=1300 / DESC=-300."""
    decomp = unicodedata.normalize("NFD", ch)
    base, mark = decomp[0], decomp[1]
    w, rows = BASE_GLYPHS[base][0], list(BASE_GLYPHS[base][1])
    # Cedilla: attach under the baseline on C/c
    if mark == "\u0327":
        cx = w // 2
        extra = ["." * w, "." * w]
        # row 9 (descender 1): stem at cx; row 10 (descender 2): hook at cx-1..cx
        r9 = ["." for _ in range(w)]
        r10 = ["." for _ in range(w)]
        r9[cx] = "#"
        r10[max(0, cx - 1)] = "#"
        r10[cx] = "#"
        return (w, rows + ["".join(r9), "".join(r10)], 0)

    # For lowercase 'i', remove its tittle (row 1) so accent sits cleanly
    if base == "i":
        rows[1] = "." * w

    # Find topmost lit row in base glyph
    first_lit = next((r for r, line in enumerate(rows) if "#" in line), 0)
    # Anchor mark 1 row above first_lit (so capitals start at top=-3 -> y=1200 <= ASC=1300)
    anchor_row = first_lit - 1
    cx = w // 2

    # Build sparse pixel set so negative rows (above row 0) work seamlessly
    pts = set()
    for r, line in enumerate(rows):
        for c, px in enumerate(line):
            if px == "#":
                pts.add((r, c))

    mark_pts = DIACRITICS[mark]
    min_c = min(0, min(cx + dc for _, dc in mark_pts))
    max_c = max(w - 1, max(cx + dc for _, dc in mark_pts))
    shift_x = -min_c
    new_w = max_c - min_c + 1

    shifted = {(r, c + shift_x) for r, c in pts}
    for dr, dc in mark_pts:
        shifted.add((anchor_row + dr, cx + dc + shift_x))

    top_row = min(r for r, _ in shifted)
    bot_row = max(r for r, _ in shifted)
    out_rows = []
    for r in range(top_row, bot_row + 1):
        out_rows.append("".join("#" if (r, c) in shifted else "." for c in range(new_w)))
    return (new_w, out_rows, top_row)


def all_glyphs():
    glyphs = dict(BASE_GLYPHS)
    for ch in ACCENTED:
        glyphs[ch] = compose_accented(ch)
    return glyphs


def outline(art, top=0):
    """Rectangles (x0, y0, x1, y1) in font units, one per horizontal run of lit pixels."""
    out = []
    for r, line in enumerate(art, top):
        x = 0
        while x < len(line):
            if line[x] != "#":
                x += 1
                continue
            s = x
            while x < len(line) and line[x] == "#":
                x += 1
            y_top = (CAP_ROWS - r) * PX
            out.append((s * PX, y_top - PX, x * PX, y_top))
    return out


def checksum(b):
    b = b + bytes(-len(b) % 4)
    return sum(struct.unpack(">%dI" % (len(b) // 4), b)) & 0xFFFFFFFF


def assemble(tables):
    n = len(tables)
    p, e = 1, 0
    while p * 2 <= n:
        p, e = p * 2, e + 1
    font = bytearray(struct.pack(">IHHHH", 0x10000, n, p * 16, e, n * 16 - p * 16))
    offset, body, head_off = 12 + 16 * n, bytearray(), 0
    for tag, b in tables.items():
        if tag == "head":
            head_off = offset
        font += tag.encode() + struct.pack(">III", checksum(b), offset, len(b))
        padded = b + bytes(-len(b) % 4)
        body += padded
        offset += len(padded)
    font += body
    font[head_off + 8:head_off + 12] = struct.pack(">I", (0xB1B0AFBA - checksum(bytes(font))) & 0xFFFFFFFF)
    return bytes(font)


def build():
    glyphs = all_glyphs()
    chars = sorted(glyphs, key=ord)
    outs = [[]] + [outline(*glyphs[c][1:3]) for c in chars]
    advs = [4 * PX] + [(glyphs[c][0] + 1) * PX for c in chars]  # .notdef, then ink width + 1px spacing
    glyf = bytearray()
    loca = []
    max_p = max_c = 0
    box = [0, 0, 0, 0]
    for rects in outs:
        loca.append(len(glyf))
        if not rects:
            continue
        n = len(rects)
        max_c, max_p = max(max_c, n), max(max_p, 4 * n)
        gx0, gy0 = min(r[0] for r in rects), min(r[1] for r in rects)
        gx1, gy1 = max(r[2] for r in rects), max(r[3] for r in rects)
        assert gy1 <= ASC and gy0 >= DESC, f"glyph bounds ({gy0}..{gy1}) exceed ASC/DESC ({DESC}..{ASC})"
        box = [min(box[0], gx0), min(box[1], gy0), max(box[2], gx1), max(box[3], gy1)]
        glyf += struct.pack(">hhhhh", n, gx0, gy0, gx1, gy1)
        glyf += b"".join(struct.pack(">H", c * 4 + 3) for c in range(n))
        glyf += struct.pack(">H", 0) + bytes([1] * (4 * n))  # no instructions, all points on-curve
        xs, ys = [], []
        for x0, y0, x1, y1 in rects:  # clockwise: up left, across top, down right
            xs += [x0, x0, x1, x1]
            ys += [y0, y1, y1, y0]
        for coords in (xs, ys):
            prev = 0
            for v in coords:
                glyf += struct.pack(">h", v - prev)
                prev = v
        while len(glyf) % 4:
            glyf.append(0)
    loca.append(len(glyf))
    count, max_adv = len(outs), max(advs)

    head = struct.pack(">IIIIHHqqhhhhHHhhh", 0x10000, 0x10000, 0, 0x5F0F3CF5, 0xB, UPM, 0, 0, *box, 0, 8, 2, 1, 0)
    hhea = struct.pack(">IhhhHhhhhhhhhhhhH", 0x10000, ASC, DESC, GAP, max_adv, 0, 0, max_adv, 1, 0, 0, 0, 0, 0, 0, 0, count)
    hmtx = b"".join(struct.pack(">Hh", advs[i], min((r[0] for r in outs[i]), default=0)) for i in range(count))
    loca_t = b"".join(struct.pack(">I", v) for v in loca)
    maxp = struct.pack(">IHHHHHHHHHHHHHH", 0x10000, count, max_p, max_c, 0, 0, 2, 0, 0, 0, 0, 0, 0, 0, 0)
    os2 = (
        struct.pack(">HhHHH", 4, 6 * PX, 400, 5, 0)
        + struct.pack(">8h", *([4 * PX] * 8))
        + struct.pack(">hhh", PX, 3 * PX, 0)
        + bytes(10)
        + struct.pack(">IIII", 0x3, 0, 0, 0)
        + b"PKFL"
        + struct.pack(">HHH", 0x40, ord(chars[0]), min(ord(chars[-1]), 0xFFFF))
        + struct.pack(">hhhHH", ASC, DESC, GAP, ASC, -DESC)
        + struct.pack(">II", 1, 0)
        + struct.pack(">hhHHH", X_ROWS * PX, CAP_ROWS * PX, 0, 32, 1)
    )
    # cmap format 4, one segment per character (glyph i + 1 for chars[i])
    segs = len(chars) + 1
    p, e = 1, 0
    while p * 2 <= segs:
        p, e = p * 2, e + 1
    codes = [ord(c) for c in chars]
    sub = struct.pack(">HHHHHHH", 4, 16 + segs * 8, 0, segs * 2, p * 2, e, segs * 2 - p * 2)
    sub += b"".join(struct.pack(">H", c) for c in codes) + struct.pack(">HH", 0xFFFF, 0)
    sub += b"".join(struct.pack(">H", c) for c in codes) + struct.pack(">H", 0xFFFF)
    sub += b"".join(struct.pack(">H", (i + 1 - c) & 0xFFFF) for i, c in enumerate(codes)) + struct.pack(">H", 1)
    sub += bytes(segs * 2)
    cmap = struct.pack(">HHHHI", 0, 1, 3, 1, 12) + sub
    strings = [(1, FAMILY), (2, "Regular"), (4, FAMILY), (6, FAMILY.replace(" ", ""))]
    data = [s.encode("utf-16-be") for _, s in strings]
    name = struct.pack(">HHH", 0, len(strings), 6 + 12 * len(strings))
    off = 0
    for (nid, _), d in zip(strings, data):
        name += struct.pack(">HHHHHH", 3, 1, 0x409, nid, len(d), off)
        off += len(d)
    name += b"".join(data)
    post = struct.pack(">IIhhIIIII", 0x30000, 0, -PX, PX, 0, 0, 0, 0, 0)
    tables = dict(sorted({
        "OS/2": os2, "cmap": cmap, "glyf": bytes(glyf), "head": head, "hhea": hhea,
        "hmtx": hmtx, "loca": loca_t, "maxp": maxp, "name": name, "post": post,
    }.items()))
    return assemble(tables), len(chars)


def preview():
    glyphs = all_glyphs()
    groups = [
        "ABCDEFGHIJKLM",
        "NOPQRSTUVWXYZ",
        "abcdefghijklm",
        "nopqrstuvwxyz",
        "0123456789",
        "♂♀₽¥▶▼éÉñÑßŒœ",
    ]
    for grp in groups:
        print(f"=== {grp} ===")
        for row in range(-3, 11):
            line_parts = []
            for ch in grp:
                entry = glyphs[ch]
                w, rows = entry[0], entry[1]
                top = entry[2] if len(entry) > 2 else 0
                idx = row - top
                s = rows[idx] if 0 <= idx < len(rows) else "." * w
                s = s.ljust(w, ".")
                line_parts.append(s)
            line = " ".join(line_parts)
            if "#" in line:
                tag = "B" if row == 8 else (" " if row >= 0 else "^")
                print(f"{row:2d}{tag}| {line}")


if __name__ == "__main__":
    if "--preview" in sys.argv:
        preview()
        sys.exit(0)
    font, n = build()
    if "--check" in sys.argv:
        with open(OUT, "rb") as f:
            if f.read() != font:
                sys.exit(f"{os.path.relpath(OUT, ROOT)} is stale: run python3 scripts/gen_pokemon_font.py")
        sys.exit(0)
    with open(OUT, "wb") as f:
        f.write(font)
    print(f"wrote {os.path.relpath(OUT, ROOT)}: {n} glyphs, {len(font)} bytes")
