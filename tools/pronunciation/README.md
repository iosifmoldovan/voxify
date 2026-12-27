# Where the pronunciation tables come from

`RomanianSounds` in `core` works from three small files in `core/src/main/resources/ro/voxify/core`:

- `ro-stress.txt`: endings of words and how far from the end the stressed letter is. The longest ending that fits wins. Made by `stress.py` from the stress marks of [RoLEX](https://github.com/adrianastan/rolex): 19 000 endings give the right stress for all 269 000 distinct forms used, and for about 93% of words left out while testing.
- `ro-vowels.txt`: how groups of vowels sound, the most usual way first. Counted by `model.py` over the sounds that the voice was trained with.
- `ro-weak.txt`: small words that lean on their neighbours.

`ref.py` collects the reference sounds with eSpeak NG, on a computer; eSpeak NG (GPL) is neither in the app nor linked with it. The scripts expect `rolex.v1.txt` and a list of frequent words in the working directory, and run in the order `ref.py`, `model.py`, `tables.py`.

RoLEX is described by its authors as freely available but has no written licence. Cite it, and ask them before a commercial release:
B. Lőrincz, E. Irimia, A. Stan, V. Barbu Mititelu, "RoLEX: The development of an extended Romanian lexical dataset and its evaluation at predicting concurrent lexical information", Natural Language Engineering 29(3), 2023.

# English

`EnglishSounds` uses `en-us.txt` and `en-gb.txt` (sorted, a word and its sounds on each line, with other ways of saying it by part of speech) and `en-*-letters.txt` for words that are in no dictionary. They are made in `english`:

- `tables.py` packs the dictionaries of misaki, adds names from the CMU Pronouncing Dictionary and the biblical names in `names.txt`, and leaves out regular forms. Forms that the app would then say otherwise are listed in `back-us.txt` and `back-gb.txt` and kept.
- `l2s.py <folder> full 2 10` learns which letters make which sounds from these words. It gets about half of unseen words entirely right, stress included.

Compared with misaki itself on 42 000 words from public-domain books, 99.7% are said exactly the same.
