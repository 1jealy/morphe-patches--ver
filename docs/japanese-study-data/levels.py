#!/usr/bin/env python3
"""Lists the words and kanji of each JLPT level, those that are used the most first.

Modified version: part of the Japanese study tools for the lyrics, not of the original Morphe patches.

Reads entries.bin and kanji.bin, which build.py writes, and puts levels.bin next to them:
"MJL1", then for each level from N5 to N1 the count of its words as two bytes, the number of each
entry as three bytes, the length of its kanji as two bytes and the kanji as UTF-8.

    pip install wordfreq
    python3 levels.py ../../patches/src/main/resources/lyricsstudydata
"""
import struct
import sys
import zlib
from pathlib import Path

from wordfreq import get_frequency_dict


def numbered(path):
    data = path.read_bytes()
    assert data[:4] == b"MJE1"
    blocks, = struct.unpack(">I", data[4:8])
    at = 12 + 4 * blocks
    for size in struct.unpack(f">{blocks}I", data[12:at]):
        yield from zlib.decompress(data[at:at + size]).decode().split("\n")
        at += size


def varint(block, at):
    value = shift = 0
    while True:
        value |= (block[at] & 127) << shift
        shift += 7
        at += 1
        if block[at - 1] < 128:
            return value, at


def keyed(path):
    data = path.read_bytes()
    assert data[:4] == b"MJS1"
    blocks, index = struct.unpack(">II", data[4:12])
    at, start = 12, 12 + index
    for _ in range(blocks):
        name, size, _ = struct.unpack(">HII", data[at:at + 10])
        at += 10 + name
        block = zlib.decompress(data[start:start + size])
        start += size
        here = 0
        while here < len(block):
            key_length, here = varint(block, here)
            length, here = varint(block, here)
            key = block[here:here + key_length].decode()
            here += key_length
            yield key, block[here:here + length].decode()
            here += length


def main(directory):
    used = get_frequency_dict("ja")
    words = {level: [] for level in "54321"}
    for number, line in enumerate(numbered(directory / "entries.bin")):
        spellings, readings, _, flags, _, *taught = line.split("\t")
        level = next((flag for flag in flags if flag.isdigit()), None)
        # Rare words that sound like a word of the list have its level too, but not its short meaning.
        if level and taught:
            # A word mostly written in kana is found there under its reading.
            forms = readings if "k" in flags or not spellings else spellings
            words[level].append((-max(used.get(form, 0) for form in forms.split(",")), number))
    kanji = {level: [] for level in "54321"}
    for character, record in keyed(directory / "kanji.bin"):
        level = record.split("\t")[3]
        if level:
            kanji[level].append((-used.get(character, 0), character))
    out = bytearray(b"MJL1")
    for level in "54321":
        out += struct.pack(">H", len(words[level]))
        out += b"".join(number.to_bytes(3, "big") for _, number in sorted(words[level]))
        characters = "".join(character for _, character in sorted(kanji[level])).encode()
        out += struct.pack(">H", len(characters)) + characters
        print(f"N{level}: {len(words[level])} words, {len(kanji[level])} kanji")
    (directory / "levels.bin").write_bytes(out)
    print(len(out), "bytes")


if __name__ == "__main__":
    main(Path(sys.argv[1]))
