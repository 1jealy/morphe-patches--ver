#!/usr/bin/env python3
# Modified version: part of the Japanese study tools. Not part of the original Morphe patches.
"""Builds the dictionary files of the Japanese study screen. See README.md for the sources.

usage: build.py SOURCES_DIRECTORY OUTPUT_DIRECTORY
"""
import csv
import json
import re
import struct
import sys
import zlib
from pathlib import Path

import ipadic
import MeCab
from wordfreq import get_frequency_dict

BLOCK_BYTES = 64 * 1024
ENTRIES_IN_BLOCK = 160
MAX_SENSES = 8
MAX_GLOSSES = 4
# Words nobody marked as common are kept from this many uses in a million words.
MINIMUM_FREQUENCY = 0.1
OLD = {"arch", "obs", "rare", "hist"}
HIDDEN_FORMS = {"sK", "sk", "rK", "rk", "iK", "ik", "oK", "ok"}

POS = [
    (r"v(1|5|4|2|k|s-|z|r|n|unspec).*", "v"), (r"adj-ix?", "i"), (r"adj-na", "a"), (r"adj-(pn|f|t|kari|ku|shiku|nari)", "p"),
    (r"adv(-to)?", "d"), (r"prt", "t"), (r"aux.*|cop.*", "x"), (r"exp", "e"), (r"int", "j"), (r"conj", "c"),
    (r"suf|n-suf", "s"), (r"pref|n-pref", "f"), (r"ctr", "u"), (r"pn", "r"), (r"vs", "S"), (r"vt", "T"), (r"vi", "I"),
    (r"n|n-.*|num|adj-no", "n"),
]

# Other kanji are kept from this many uses in a million words, counting the words they are in.
MINIMUM_KANJI_FREQUENCY = 0.02

# Forms used in Japan, with the ones that Korean lists have.
PRINTED_FORMS = dict(pair.split("=") for pair in (
    "繋=繫 掴=摑 掻=搔 蝉=蟬 涛=濤 躯=軀 焔=焰 鹸=鹼 蝋=蠟 涜=瀆 顛=顚 嚢=囊 蝿=蠅 填=塡 唖=啞 溌=潑 醗=醱 莱=萊 "
    "撹=攪 鴬=鶯 屡=屢 賎=賤 蛎=蠣 繍=繡 潅=灌 麸=麩 竃=竈 箪=簞 騨=驒").split())

# Kanji that Korean lists have no name for, by what they mean in Japanese.
JAPANESE_MEANINGS = {
    "儚": "덧없다", "呟": "중얼거리다", "唸": "신음하다, 으르렁거리다", "縺": "얽히다", "睨": "흘겨보다", "頷": "끄덕이다",
    "掴": "잡다, 움켜쥐다", "焔": "불꽃", "滲": "번지다, 스미다", "儘": "~대로", "冑": "투구", "搦": "휘감다", "冴": "맑다, 선명하다",
    "瞑": "눈을 감다", "燻": "그을리다", "揉": "주무르다", "拗": "토라지다, 비틀다",
}

# Characters made in Japan have no Korean name, so these say what they mean.
MADE_IN_JAPAN = {
    "俣": "갈래", "凧": "연", "凪": "바람이 멎음", "匁": "돈(무게 단위)", "噺": "이야기", "柾": "곧은 나뭇결", "桝": "되(부피 단위)",
    "椛": "단풍", "躾": "예의범절", "毟": "쥐어뜯다", "糀": "누룩", "裃": "에도 시대 예복", "颪": "산에서 부는 바람", "辻": "네거리", "榊": "비쭈기나무", "簗": "어살", "籾": "벼, 왕겨", "雫": "물방울", "鰯": "정어리", "麿": "이름에 쓰는 글자",
}


def rows(path):
    with open(path, encoding="utf-8", newline="") as file:
        yield from csv.DictReader(file, delimiter="\t")


def varint(value):
    out = bytearray()
    while value > 127:
        out.append(value & 127 | 128)
        value >>= 7
    out.append(value)
    return bytes(out)


def write_blocks(path, records):
    """Records sorted by key, in blocks compressed on their own, after an index of their first keys."""
    records = sorted(records, key=lambda record: record[0].encode("utf-16-be"))
    blocks, body, first = [], bytearray(), None
    for key, value in records:
        name = key.encode("utf-8")
        if first is None:
            first = name
        body += varint(len(name)) + varint(len(value)) + name + value
        if len(body) >= BLOCK_BYTES:
            blocks.append((first, bytes(body)))
            body, first = bytearray(), None
    if body:
        blocks.append((first, bytes(body)))
    index, data = bytearray(), bytearray()
    for name, block in blocks:
        packed = zlib.compress(block, 9)
        index += struct.pack(">HII", len(name), len(packed), len(block)) + name
        data += packed
    Path(path).write_bytes(b"MJS1" + struct.pack(">II", len(blocks), len(index)) + index + data)
    print(f"{path}: {len(records)} records, {len(blocks)} blocks, {Path(path).stat().st_size} bytes")


def write_entries(path, entries):
    """Entries by their number, a fixed count of lines in each block."""
    blocks = [zlib.compress("\n".join(entries[at:at + ENTRIES_IN_BLOCK]).encode(), 9)
              for at in range(0, len(entries), ENTRIES_IN_BLOCK)]
    index = b"".join(struct.pack(">I", len(block)) for block in blocks)
    Path(path).write_bytes(b"MJE1" + struct.pack(">II", len(blocks), ENTRIES_IN_BLOCK) + index + b"".join(blocks))
    print(f"{path}: {len(entries)} records, {len(blocks)} blocks, {Path(path).stat().st_size} bytes")


def clean(text):
    return re.sub(r"\s+", " ", text).replace("/", "·").strip(" ,")


def parts_of_speech(sense):
    out = ""
    for tag in sense["partOfSpeech"]:
        for pattern, letter in POS:
            if re.fullmatch(pattern, tag):
                out += letter if letter not in out else ""
                break
    return out


def hiragana(text):
    return "".join(chr(ord(c) - 96) if "ァ" <= c <= "ヶ" else c for c in text)


class Examples:
    """Keeps an example only if the word is read in it as it is taught, which not all of them are."""

    def __init__(self):
        self.tagger = MeCab.Tagger(ipadic.MECAB_ARGS)
        self.kept = self.dropped = 0

    def fits(self, word, reading, example):
        read = []
        for line in self.tagger.parse(example).splitlines()[:-1]:
            surface, features = line.split("\t")
            features = features.split(",")
            read.append(features[7] if len(features) > 7 else surface)
        # The last kana of a word changes when it is inflected.
        ending = re.search("[ぁ-ん]$", word) and len(reading) > 1
        fits = hiragana(reading[:-1] if ending else reading) in hiragana("".join(read))
        self.kept += fits
        self.dropped += not fits
        return fits


def build_words(sources, output):
    korean = {}
    with open(sources / "jmdict-ko/translations/terms.jsonl", encoding="utf-8") as file:
        for line in file:
            record = json.loads(line)
            korean[record["id"]] = record
    reviewed = {row["ent_seq"] for row in rows(sources / "yomitomo-data/jmdict-ko.tsv")}
    learner = {}
    for row in rows(sources / "yomitomo-data/jlpt-ko.tsv"):
        learner.setdefault((row["word"], row["reading"]), row)

    used = get_frequency_dict("ja")
    keys, entries, taught, examples, meanings = {}, [], set(), Examples(), {}
    with open(next(sources.glob("jmdict-eng-3*.json")), encoding="utf-8") as file:
        words = json.load(file)["words"]
    for word in words:
        record = korean.get(word["id"])
        if record is None:
            continue
        forms = word["kanji"] + word["kana"]
        common = any(form["common"] for form in forms)
        lesson = None
        for kana in word["kana"]:
            for form in word["kanji"] or [kana]:
                lesson = lesson or learner.get((form["text"], kana["text"]))
            if lesson is None and any("uk" in sense["misc"] for sense in word["sense"]):
                lesson = learner.get((kana["text"], kana["text"]))
        if not (common or word["id"] in reviewed or lesson):
            if all(set(sense["misc"]) & OLD for sense in word["sense"]):
                continue
            # Counts are missing for words made of others, which many verbs are, so those are all kept.
            tags = [tag for sense in word["sense"] for tag in sense["partOfSpeech"]]
            inflected = "exp" not in tags and any(re.match("v[15kz]|adj-i", tag) for tag in tags)
            if not inflected and max(used.get(form["text"], 0) for form in forms) * 1e6 < MINIMUM_FREQUENCY:
                continue

        senses, kinds = [], ""
        aligned = len(record["s"]) == len(word["sense"])
        for position, glosses in enumerate(record["s"]):
            sense = word["sense"][position] if aligned else word["sense"][0]
            kinds += "".join(letter for letter in parts_of_speech(sense) if letter not in kinds)
            if aligned and set(sense["misc"]) & OLD and len(record["s"]) > 1:
                continue
            text = ", ".join(dict.fromkeys(clean(gloss) for gloss in glosses[:MAX_GLOSSES] if clean(gloss)))
            if text and text not in senses:
                senses.append(text)
        if not senses:
            continue
        flags = ("c" if common else "") + ("l" if record["c"] == "low" else "")
        if "uk" in word["sense"][0]["misc"]:
            flags += "k"
        level = re.fullmatch(r"N([1-5])", lesson["level"]) if lesson else None
        flags += level.group(1) if level else ""

        def shown(group):
            plain = [form["text"] for form in group if not set(form["tags"]) & HIDDEN_FORMS]
            return ",".join((plain or [form["text"] for form in group])[:3])

        fields = [shown(word["kanji"]), shown(word["kana"]), kinds, flags, "/".join(senses[:MAX_SENSES])]
        if lesson and id(lesson) not in taught:
            taught.add(id(lesson))
            fields.append(clean(lesson["ko"]))
            if lesson["example_ko"] and examples.fits(lesson["word"], lesson["reading"], lesson["example_ja"]):
                fields += [lesson["example_ja"], lesson["example_ko"]]
        at = len(entries)
        entries.append("\t".join(fields))
        for form in word["kanji"]:
            for kana in word["kana"]:
                meanings.setdefault((form["text"], kana["text"]), ", ".join(senses[0].split(", ")[:2]))
        written = max((used.get(form["text"], 0) for form in word["kanji"]), default=None)
        for form in forms:
            # Words that sound the same come in the order of how often they are used.
            often = used.get(form["text"], 0) if written is None or form in word["kanji"] else written
            keys.setdefault(form["text"], {})[at] = -often
    print(f"{len(entries)} words, {len(taught)} taught, {examples.kept} examples, {examples.dropped} left out")
    write_blocks(output / "words.bin", [(key, b"".join(at.to_bytes(3, "big") for at in sorted(found, key=found.get)))
                                     for key, found in keys.items()])
    write_entries(output / "entries.bin", entries)
    return meanings


def readings_of(text):
    return "" if text in ("", "-") else re.sub(r"\s*/\s*", "/", text).strip()


def strokes_of(path):
    """Each stroke as its start and cubic curves, on a grid of 256 by 256, as steps from point to point."""
    out = bytearray()
    drawn = re.findall(r'<path [^>]*\bd="([^"]+)"', path.read_text(encoding="utf-8"))
    out.append(len(drawn))
    for stroke in drawn:
        tokens = re.findall(r"[A-Za-z]|-?\d*\.?\d+(?:e-?\d+)?", stroke)
        at, x, y, command, curves, control = 0, 0.0, 0.0, None, [], None

        def take(count):
            nonlocal at
            values = [float(token) for token in tokens[at:at + count]]
            at += count
            return values

        while at < len(tokens):
            if tokens[at].isalpha():
                command = tokens[at]
                at += 1
            relative = command.islower()
            base = (x, y) if relative else (0, 0)
            if command in "Mm":
                dx, dy = take(2)
                x, y = base[0] + dx, base[1] + dy
                start = (x, y)
                command = "l" if relative else "L"
            elif command in "Cc":
                values = take(6)
                points = [values[i] + base[i % 2] for i in range(6)]
                curves.append(points)
                control, x, y = points[2:4], points[4], points[5]
            elif command in "Ss":
                values = take(4)
                points = [values[i] + base[i % 2] for i in range(4)]
                first = [2 * x - control[0], 2 * y - control[1]] if control else [x, y]
                curves.append(first + points)
                control, x, y = points[0:2], points[2], points[3]
            elif command in "Ll":
                dx, dy = take(2)
                to = (base[0] + dx, base[1] + dy)
                curves.append([x, y, *to, *to])
                x, y = to
            else:
                raise ValueError(f"{path}: {command}")
        assert curves and len(curves) < 256, path

        def grid(value):
            return max(0, min(255, round(value * 255 / 109)))

        last = [grid(start[0]), grid(start[1])]
        out += bytes([len(curves), *last])
        for curve in curves:
            for i in range(0, 6, 2):
                point = [grid(curve[i]), grid(curve[i + 1])]
                out += bytes([(point[0] - last[0]) & 255, (point[1] - last[1]) & 255])
                last = point
    return bytes(out)


def korean_names(path):
    """The names of libhangul, which were written by people. Notes on other forms are left out."""
    names = {}
    with open(path, encoding="utf-8") as file:
        for line in file:
            fields = line.rstrip("\n").split(":")
            if len(fields) == 3 and len(fields[0]) == 1 and len(fields[1]) == 1:
                for name in fields[2].split(", "):
                    if re.fullmatch(r"[가-힣 ]+ [가-힣]", name.strip()) and "띠끌" not in name:
                        names.setdefault(fields[1], []).append(name.strip())
    return names


def other_kanji(sources, characters, known):
    """Kanji outside of the lists for schools and names that are met in common words, such as 儚."""
    used, count = get_frequency_dict("ja"), {}
    with open(next(sources.glob("jmdict-eng-3*.json")), encoding="utf-8") as file:
        for word in json.load(file)["words"]:
            for form in word["kanji"]:
                if not set(form["tags"]) & HIDDEN_FORMS:
                    for kanji in set(form["text"]):
                        if kanji in characters and kanji not in known:
                            count[kanji] = count.get(kanji, 0) + used.get(form["text"], 0) * 1e6
    return [kanji for kanji in count if count[kanji] >= MINIMUM_KANJI_FREQUENCY]


def with_words(kanji, readings, meanings):
    """Readings that end in kana, such as つぶや.く, as a word with its meaning. Rare readings are left out."""
    found, plain = [], []
    for reading in readings:
        reading = reading.strip("-")
        stem, _, ending = reading.partition(".")
        shown = f"{stem}({ending})" if ending else stem
        meaning = meanings.get((kanji + ending, stem + ending))
        if meaning:
            found.append(f"{shown}: {kanji}({stem}){ending} {meaning}")
        else:
            plain.append(shown)
    return "/".join(dict.fromkeys(found[:6] or plain[:4]))


def build_kanji(sources, output, meanings):
    names = {}
    with open(sources / "jmdict-ko/translations/kanji.jsonl", encoding="utf-8") as file:
        for line in file:
            record = json.loads(line)
            names[record["c"]] = record["hunum"]
    lessons = {row["kanji"]: row for row in rows(sources / "yomitomo-data/kanji-ko.tsv")}
    old_forms = {}
    with open(sources / "OpenCC/data/dictionary/JPShinjitaiCharacters.txt", encoding="utf-8") as file:
        for line in file:
            if "\t" in line and not line.startswith("#"):
                new, old = line.rstrip("\n").split("\t")
                old_forms[new] = [form for form in old.split(" ") if form != new]
    with open(next(sources.glob("kanjidic2-en-3*.json")), encoding="utf-8") as file:
        characters = {character["literal"]: character for character in json.load(file)["characters"]}

    listed = korean_names(sources / "libhangul/data/hanja/hanja.txt")
    others = other_kanji(sources, characters, {*names, *lessons})
    for kanji in others:
        old = PRINTED_FORMS.get(kanji)
        names[kanji] = listed.get(kanji) or listed.get(old) or []
        if old:
            old_forms[kanji] = [old]
    records, strokes = [], []
    for kanji in dict.fromkeys([*names, *lessons, *others]):
        lesson = lessons.get(kanji, {})
        character = characters.get(kanji, {})
        misc = character.get("misc", {})
        reading = character.get("readingMeaning") or {}
        plain = {"ja_on": [], "ja_kun": [], "korean_h": []}
        for group in reading.get("groups", []):
            for entry in group["readings"]:
                if entry["type"] in plain:
                    plain[entry["type"]].append(entry["value"])
        reviewed = lesson.get("hun_eum", "")
        more = [name for name in names.get(kanji, []) if name.replace(" ", "") != reviewed.replace(" ", "")]
        if reviewed:
            # The second source only adds readings that the reviewed name does not have.
            sounds = {name.split()[-1] for name in reviewed.split(" / ")}
            named = [reviewed] + [name for name in more if name.split()[-1] not in sounds]
        else:
            named = more
        meaning = ", ".join(named[:3])
        if not meaning and kanji in MADE_IN_JAPAN:
            meaning = MADE_IN_JAPAN[kanji] + " (일본에서 만든 한자)"
        elif not meaning and kanji in JAPANESE_MEANINGS:
            meaning = JAPANESE_MEANINGS[kanji] + " (일본에서 쓰는 뜻)"
        elif not meaning and plain["korean_h"]:
            meaning = "음 " + ", ".join(dict.fromkeys(plain["korean_h"]))
        if not meaning:
            continue
        count = (misc.get("strokeCounts") or [0])[0]
        drawing = sources / "kanjivg/kanji" / f"{ord(kanji):05x}.svg"
        if drawing.is_file():
            strokes.append((kanji, strokes_of(drawing)))
            # Some kanji are counted in two ways, so the count is the one that is drawn.
            count = strokes[-1][1][0]
        level = re.fullmatch(r"N([1-5])", lesson.get("level", ""))
        records.append((kanji, "\t".join([
            meaning, str(count), str(misc.get("grade") or ""),
            level.group(1) if level else "", "".join(old_forms.get(kanji, [])[:1]),
            readings_of(lesson.get("on", "")) or "/".join(plain["ja_on"][:5]),
            readings_of(lesson.get("kun", "")) or with_words(kanji, plain["ja_kun"], meanings),
        ]).encode()))
    write_blocks(output / "kanji.bin", records)
    write_blocks(output / "strokes.bin", strokes)


if __name__ == "__main__":
    source_directory, output_directory = Path(sys.argv[1]), Path(sys.argv[2])
    output_directory.mkdir(parents=True, exist_ok=True)
    build_kanji(source_directory, output_directory, build_words(source_directory, output_directory))
