#!/usr/bin/env python3
"""Writes tiny.litematic next to this script, the fixture for LitematicReaderTest.

Independent re-implementation of the .litematic layout (gzipped NBT, Litematica's tightly packed
long arrays), so the Java reader is checked against a second encoder. Run: python3 make_tiny_litematic.py (from this folder).
"""
import gzip, struct, math

def s(x): b = x.encode('utf-8'); return struct.pack('>H', len(b)) + b
def tag(t, name, payload): return bytes([t]) + s(name) + payload
def i32(name, v): return tag(3, name, struct.pack('>i', v))
def string(name, v): return tag(8, name, s(v))
def compound(name, *items): return tag(10, name, b''.join(items) + b'\x00')
def longs(name, arr): return tag(12, name, struct.pack('>i', len(arr)) + b''.join(struct.pack('>q', v) for v in arr))
def compound_list(name, entries):  # entries: list of payload bytes (without end)
    return tag(9, name, bytes([10]) + struct.pack('>i', len(entries)) + b''.join(e + b'\x00' for e in entries))
def xyz(name, x, y, z): return compound(name, i32('x', x), i32('y', y), i32('z', z))

def pack(values, bits):
    total = len(values) * bits
    n = (total + 63) // 64
    big = 0
    for i, v in enumerate(values):
        big |= v << (i * bits)
    out = []
    for k in range(n):
        u = (big >> (64 * k)) & ((1 << 64) - 1)
        out.append(u - (1 << 64) if u >= 1 << 63 else u)
    return out

def palette_entry(name, props=None):
    p = string('Name', name)
    if props:
        p += compound('Properties', *[string(k, v) for k, v in props.items()])
    return p

def region(name, pos, size, palette, blocks):
    sx, sy, sz = (abs(v) for v in size)
    vals = [0] * (sx * sy * sz)
    for (x, y, z), idx in blocks.items():
        vals[(y * sz + z) * sx + x] = idx
    bits = max(2, math.ceil(math.log2(len(palette))))
    return compound(name, xyz('Position', *pos), xyz('Size', *size),
                    compound_list('BlockStatePalette', [palette_entry(*p) for p in palette]),
                    longs('BlockStates', pack(vals, bits)))

base_palette = [('minecraft:air',), ('minecraft:stone',), ('minecraft:sand',),
                ('minecraft:oak_log', {'axis': 'x'}), ('minecraft:wall_torch', {'facing': 'south'}),
                ('minecraft:water', {'level': '0'})]
base = {(x, 0, z): 1 for x in range(3) for z in range(3)}
base.update({(0, 1, 0): 2, (1, 1, 1): 3, (1, 1, 2): 4,
             (0, 2, 0): 2, (0, 2, 1): 1, (2, 2, 2): 1, (2, 2, 0): 5})
roof_palette = [('minecraft:air',), ('minecraft:oak_slab', {'type': 'top', 'waterlogged': 'false'})]
roof = {(x, 0, z): 1 for x in range(3) for z in range(2)}

root = compound('',
    i32('Version', 6), i32('MinecraftDataVersion', 4325),
    compound('Metadata', string('Name', 'Tiny hut'), string('Author', 'test'), xyz('EnclosingSize', 3, 4, 3)),
    compound('Regions',
             region('base', (0, 0, 0), (3, 3, 3), base_palette, base),
             region('roof', (2, 3, 1), (-3, 1, -2), roof_palette, roof)))
with gzip.open(__import__("os").path.join(__import__("os").path.dirname(__file__), "tiny.litematic"), 'wb') as f:
    f.write(root)
print('ok')
