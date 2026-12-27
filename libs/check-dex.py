#!/usr/bin/env python3
"""Fail the build if the dex references a non-framework class that is
not defined in any dex (the v3.3 crash: a class-less
androidx.collection metadata jar let NoClassDefFoundError reach the
phone). Usage: check-dex.py classes.dex [classes2.dex ...]"""
import struct
import sys

FRAMEWORK = (
    "Landroid/", "Ljava/", "Ljavax/", "Ldalvik/", "Lcom/android/",
    "Lorg/json", "Lorg/xml", "Lorg/w3c", "Lsun/",
    # libVLC's own R classes: its resources are not merged (cast UI
    # only); present since v2.0 without incident.
    "Lorg/videolan/R",
    # Kotlin annotation types referenced by AndroidX metadata;
    # missing annotation classes are ignored at runtime. Any real
    # kotlin runtime class (Function/Unit/Intrinsics...) still fails.
    "Lkotlin/Metadata;", "Lkotlin/Deprecated;", "Lkotlin/ReplaceWith;",
    "Lkotlin/annotation/", "Lkotlin/annotations/",
)


def parse(path):
    data = open(path, "rb").read()
    u32 = lambda o: struct.unpack_from("<I", data, o)[0]
    str_size, str_off = u32(56), u32(60)
    type_size, type_off = u32(64), u32(68)
    class_size, class_off = u32(96), u32(100)

    def uleb(o):
        r = s = 0
        while True:
            b = data[o]
            o += 1
            r |= (b & 0x7F) << s
            if not b & 0x80:
                return r, o
            s += 7

    strings = []
    for i in range(str_size):
        _, o = uleb(u32(str_off + i * 4))
        strings.append(data[o:data.index(b"\x00", o)].decode("utf-8", "replace"))
    types = [strings[u32(type_off + i * 4)] for i in range(type_size)]
    defined = {types[u32(class_off + i * 32)] for i in range(class_size)}
    return set(types), defined


all_types, all_defined = set(), set()
for p in sys.argv[1:]:
    t, d = parse(p)
    all_types |= t
    all_defined |= d

missing = sorted(
    t for t in all_types
    if t.startswith("L") and t not in all_defined
    and not t.startswith(FRAMEWORK)
)
if missing:
    print("MISSING CLASSES referenced but not in dex:")
    for m in missing:
        print(" ", m)
    sys.exit(1)
print("dex class audit OK: %d types, %d defined, 0 missing non-framework"
      % (len(all_types), len(all_defined)))
