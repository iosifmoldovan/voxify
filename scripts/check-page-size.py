#!/usr/bin/env python3
"""Fails when a 64-bit native library in the bundle cannot run on phones with memory pages of 16 KB, which Google Play asks for."""
import struct, sys, zipfile

bad = []
with zipfile.ZipFile(sys.argv[1]) as bundle:
    for name in bundle.namelist():
        if not name.endswith(".so") or "arm64" not in name:
            continue
        data = bundle.read(name)
        start, size, count = struct.unpack_from("<Q", data, 32)[0], *struct.unpack_from("<HH", data, 54)
        aligns = [struct.unpack_from("<Q", data, start + i * size + 48)[0] for i in range(count) if struct.unpack_from("<I", data, start + i * size)[0] == 1]
        print(f"{min(aligns):>6}  {name}")
        if min(aligns) < 16384:
            bad.append(name)
sys.exit("Not ready for 16 KB pages: " + ", ".join(bad) if bad else 0)
