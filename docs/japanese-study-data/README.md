# Data of the Japanese study screen

Modified version: part of the Japanese study tools for the lyrics, not of the original Morphe patches.

`build.py` and `levels.py` make the files in `patches/src/main/resources/lyricsstudydata`. The patch puts them in
the app as assets, where `StudyData` reads them. They need no connection.

| File | Content |
|---|---|
| `entries.bin` | About 68,000 words: spellings, readings, parts of speech, Korean meanings, JLPT level, example |
| `words.bin` | The words by spelling and by reading |
| `kanji.bin` | 4,273 kanji: Korean name, strokes, school year, JLPT level, form used in Korea, readings with words |
| `strokes.bin` | The strokes of those kanji in the order they are written |
| `levels.bin` | The words and kanji of each JLPT level, those that are used the most first |

## Sources

| Source | Used for | License |
|---|---|---|
| [jmdict-simplified](https://github.com/scriptin/jmdict-simplified) 3.6.2+20261221203755 (JMdict, KANJIDIC2 by [EDRDG](https://www.edrdg.org/edrdg/licence.html)) | words, readings, parts of speech, kanji | CC BY-SA 4.0 |
| [jmdict-ko](https://github.com/kongchu2/jmdict-ko) a4ce97d | Korean meanings, Korean names of kanji | CC BY-SA 4.0 |
| [yomitomo-data](https://github.com/yomitomo/yomitomo-data) 3249008 (also OpenJLPT, Tatoeba) | short meanings, JLPT levels, examples, kanji | CC BY-SA 4.0 |
| [KanjiVG](https://github.com/KanjiVG/kanjivg) 9b39713 | strokes | CC BY-SA 3.0 |
| [libhangul](https://github.com/libhangul/libhangul) 7aa71a1 | Korean names of kanji outside of the school lists | BSD 3-Clause |
| [OpenCC](https://github.com/BYVoid/OpenCC) 6ec93bf | forms of kanji used in Korea | Apache 2.0 |
| [wordfreq](https://github.com/rspeer/wordfreq) 3 | order of the words and kanji | CC BY-SA 4.0 |

`words.bin`, `entries.bin`, `kanji.bin` and `levels.bin` are shared under CC BY-SA 4.0, `strokes.bin` under CC BY-SA 3.0.
The scripts are under the license of this repository.

The Korean meanings of both sources were written with an AI model. Entries their author marked as
uncertain keep that mark, and the app shows it. Examples in which the word is not read the way it is
taught were left out.

## Building

Put the sources next to each other in one directory, with the two JSON files of jmdict-simplified
(`jmdict-eng` and `kanjidic2-en`) unpacked beside them.

    pip install wordfreq mecab-python3 ipadic
    python3 build.py SOURCES_DIRECTORY ../../patches/src/main/resources/lyricsstudydata
    python3 levels.py ../../patches/src/main/resources/lyricsstudydata
