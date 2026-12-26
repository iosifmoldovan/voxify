# Where the pronunciation tables come from

`RomanianSounds` in `core` works from three small files in `core/src/main/resources/ro/voxify/core`:

- `ro-stress.txt`: endings of words and how far from the end the stressed letter is. The longest ending that fits wins. Made by `stress.py` from the stress marks of [RoLEX](https://github.com/adrianastan/rolex): 19 000 endings give the right stress for all 269 000 distinct forms used, and for about 93% of words left out while testing.
- `ro-vowels.txt`: how groups of vowels sound, the most usual way first. Counted by `model.py` over the sounds that the voice was trained with.
- `ro-weak.txt`: small words that lean on their neighbours.

`ref.py` collects the reference sounds with eSpeak NG, on a computer; eSpeak NG (GPL) is neither in the app nor linked with it. The scripts expect `rolex.v1.txt` and a list of frequent words in the working directory, and run in the order `ref.py`, `model.py`, `tables.py`.

RoLEX is described by its authors as freely available but has no written licence. Cite it, and ask them before a commercial release:
B. Lőrincz, E. Irimia, A. Stan, V. Barbu Mititelu, "RoLEX: The development of an extended Romanian lexical dataset and its evaluation at predicting concurrent lexical information", Natural Language Engineering 29(3), 2023.
