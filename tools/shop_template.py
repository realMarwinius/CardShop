"""Generates src/main/resources/shop_template.txt (the island shop /cardadmin buildshop places) and a preview."""
import math, random, sys
random.seed(7)
W = D = 29; C = 14; G = 11; H = G + 14
R = 13.2
grid = {}  # (x,y,z) -> blockdata string; None = clear to air

def put(x, y, z, b): grid[(x, y, z)] = b

# ---- island ----
def radius(x, z):
    a = math.atan2(z - C, x - C)
    return R + 1.1 * math.sin(a * 3 + 1) + 0.7 * math.sin(a * 5 + 2)

top = set()
for x in range(W):
    for z in range(D):
        d = math.hypot(x - C, z - C)
        r = radius(x, z)
        if d > r:
            continue
        top.add((x, z))
        depth = int((1 - d / r) ** 0.7 * 10) + 1 + random.randint(0, 1)
        for k in range(depth + 1):
            y = G - k
            if y < 0: break
            if k == 0: b = 'minecraft:grass_block'
            elif k <= 2: b = 'minecraft:dirt'
            else: b = random.choice(['minecraft:stone'] * 5 + ['minecraft:andesite', 'minecraft:cobblestone', 'minecraft:tuff'])
            put(x, y, z, b)
        for y in range(G + 1, H):
            put(x, y, z, None)

# ---- building: x 8..20, z 7..17 (front = south, z 17), door at x 14 ----
X0, X1, Z0, Z1 = 8, 20, 7, 17
PL, LOG, BR = 'minecraft:spruce_planks', 'minecraft:stripped_spruce_log[axis=y]', 'minecraft:stone_bricks'
for x in range(X0, X1 + 1):
    for z in range(Z0, Z1 + 1):
        put(x, G, z, 'minecraft:dark_oak_planks')
        wall = x in (X0, X1) or z in (Z0, Z1)
        for y in range(G + 1, G + 5):
            if not wall:
                continue
            corner = x in (X0, X1) and z in (Z0, Z1)
            b = LOG if corner else (BR if y == G + 1 else PL)
            if not corner and y in (G + 2, G + 3):
                if z == Z1 and x in (10, 11, 12, 16, 17, 18): b = 'minecraft:glass_pane'
                if x in (X0, X1) and z in (10, 11, 13, 14): b = 'minecraft:glass_pane'
                if z == Z0 and x in (11, 17): b = 'minecraft:glass_pane'
            if z == Z1 and x == 14 and y in (G + 1, G + 2): b = None  # doorway
            put(x, y, z, b)
# trim beam above walls
for x in range(X0, X1 + 1):
    for z in (Z0, Z1):
        put(x, G + 4, z, 'minecraft:stripped_dark_oak_log[axis=x]')
for z in range(Z0 + 1, Z1):
    for x in (X0, X1):
        put(x, G + 4, z, 'minecraft:stripped_dark_oak_log[axis=z]')
# gable roof, ridge along x at z 12
for x in range(X0 - 1, X1 + 2):
    for z in range(Z0 - 1, Z1 + 2):
        dz = z - 12
        y = G + 10 - abs(dz)
        if dz == 0:
            put(x, y, z, 'minecraft:dark_oak_slab[type=bottom]')
            put(x, y - 1, z, 'minecraft:dark_oak_planks')
        else:
            put(x, y, z, 'minecraft:dark_oak_stairs[facing=%s,half=bottom,shape=straight]' % ('north' if dz > 0 else 'south'))
    # gable ends
for x in (X0, X1):
    for z in range(Z0, Z1 + 1):
        for y in range(G + 5, G + 10 - abs(z - 12)):
            put(x, y, z, PL if z != 12 or y < G + 7 else 'minecraft:glass_pane')
# gable windows
for x in (X0, X1):
    put(x, G + 6, 12, 'minecraft:glass_pane')
# awning over the front, with the sign in the middle
for x in range(9, 20):
    if x != 14:
        put(x, G + 3, 18, 'minecraft:red_wool' if x % 2 else 'minecraft:white_wool')
put(14, G + 3, 18, 'minecraft:dark_oak_wall_sign[facing=south]')

# ---- inside ----
for x in range(9, 20):  # counter at z 10, gap at x 19 for the owner
    if x < 19:
        put(x, G + 1, 10, 'minecraft:stripped_dark_oak_log[axis=x]')
put(19, G + 1, 10, 'minecraft:spruce_trapdoor[facing=south,half=top,open=false]')
put(9, G + 2, 10, 'minecraft:lantern[hanging=false]')
put(18, G + 2, 10, 'minecraft:lantern[hanging=false]')
put(11, G + 2, 10, 'minecraft:flower_pot')
for x in range(9, 20):  # shelves on the back wall
    put(x, G + 1, 8, 'minecraft:barrel[facing=up]' if x % 3 == 0 else 'minecraft:bookshelf')
    put(x, G + 2, 8, 'minecraft:chiseled_bookshelf[facing=south]' if x % 2 else 'minecraft:bookshelf')
    put(x, G + 3, 8, 'minecraft:spruce_slab[type=bottom]')
for z in range(11, 17):  # red carpet runner from the door
    put(14, G + 1, z, 'minecraft:red_carpet')
for x, z in ((9, 16), (19, 16), (9, 11), (19, 11)):
    put(x, G + 1, z, 'minecraft:potted_fern' if (x + z) % 2 else 'minecraft:potted_azalea_bush')
# card showcases along both side walls: a pedestal with a glass-topped trim, the card stands on top
for z in (12, 13, 14, 15):
    for x in (9, 19):
        put(x, G + 1, z, 'minecraft:stripped_dark_oak_wood[axis=y]')
# little brass rails between the showcases
for z in (11, 16):
    for x in (9, 19):
        pass
for x, y, z in ((11, G + 4, 13), (17, G + 4, 13), (14, G + 4, 9), (14, G + 6, 13)):
    put(x, y, z, 'minecraft:light[level=15]')
for x in (11, 17):  # hanging lanterns from the roof
    put(x, G + 6, 12, 'minecraft:iron_chain[axis=y]')
    put(x, G + 5, 12, 'minecraft:lantern[hanging=true]')

# ---- outside ----
for z in range(18, 28):
    for x in (13, 14, 15):
        if (x, z) in top and (x == 14 or random.random() < 0.6):
            put(x, G, z, 'minecraft:dirt_path')
for z in (20, 24):
    for x in (12, 16):
        if (x, z) in top:
            put(x, G + 1, z, 'minecraft:spruce_fence')
            put(x, G + 2, z, 'minecraft:lantern[hanging=false]')
# arch at the island edge where customers arrive
for x in (12, 16):
    for y in range(G + 1, G + 4):
        put(x, y, 27 if (x, 27) in top else 26, 'minecraft:stripped_spruce_log[axis=y]')
az = 27 if (12, 27) in top else 26
for x in range(12, 17):
    put(x, G + 4, az, 'minecraft:spruce_slab[type=bottom]')
put(14, G + 3, az, 'minecraft:lantern[hanging=true]')

def tree(tx, tz, h):
    for y in range(G + 1, G + 1 + h):
        put(tx, y, tz, 'minecraft:oak_log[axis=y]')
    for dx in range(-2, 3):
        for dz in range(-2, 3):
            for dy in range(h - 2, h + 2):
                rr = 2 if dy < h else 1
                if abs(dx) <= rr and abs(dz) <= rr and not (abs(dx) == rr and abs(dz) == rr and random.random() < 0.6):
                    p = (tx + dx, G + 1 + dy, tz + dz)
                    if grid.get(p) is None:
                        put(*p, 'minecraft:oak_leaves[persistent=true]')
tree(4, 10, 5); tree(24, 19, 4); tree(6, 21, 4)
flowers = ['minecraft:short_grass'] * 6 + ['minecraft:poppy', 'minecraft:dandelion', 'minecraft:cornflower', 'minecraft:azure_bluet', 'minecraft:oxeye_daisy']
for (x, z) in top:
    if grid.get((x, G, z)) == 'minecraft:grass_block' and grid.get((x, G + 1, z)) is None and random.random() < 0.22:
        if not (X0 - 1 <= x <= X1 + 1 and Z0 - 1 <= z <= Z1 + 1):
            put(x, G + 1, z, random.choice(flowers))
for (x, z) in list(top):  # some texture on the grass
    if grid.get((x, G, z)) == 'minecraft:grass_block' and random.random() < 0.08:
        put(x, G, z, random.choice(['minecraft:moss_block', 'minecraft:coarse_dirt', 'minecraft:rooted_dirt']))

# ---- markers (template coordinates, feet level) ----
markers = {
    'door': (14.5, G + 1, az + 0.5, 0.0),
    'path': (14.5, G + 1, 19.0, 180.0),
    'counter': (14.5, G + 1, 11.5, 180.0),
    'shelf0': (14.5, G + 2.3, 10.5, 0.0),
    'stand0': (14.5, G + 1, 11.5, 180.0),
    'owner': (14.5, G + 1, 9.5, 0.0),
    'sign': (14, G + 3, 18, 0.0),
}

# shelves 1-4 on the left showcases (facing east), 5-8 on the right (facing west)
for i, z in enumerate((12, 13, 14, 15)):
    markers['shelf%d' % (i + 1)] = (9.55, G + 2.3, z + 0.5, 270.0)
    markers['stand%d' % (i + 1)] = (10.9, G + 1, z + 0.5, 90.0)
    markers['shelf%d' % (i + 5)] = (19.45, G + 2.3, z + 0.5, 90.0)
    markers['stand%d' % (i + 5)] = (18.1, G + 1, z + 0.5, 270.0)

# ---- write ----
palette = {None: '.'}
chars = iter('abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789!$%&*+-=?@^_~<>()[]{}|:;,/')
for b in sorted({b for b in grid.values() if b}):
    palette[b] = next(chars)
out = ['# Generated by tools/shop_template.py - the island shop placed by /cardadmin buildshop',
       'size %d %d %d' % (W, H, D), 'origin %d %d %d' % (C, G + 1, C)]
for b, ch in palette.items():
    if b: out.append('palette %s %s' % (ch, b))
for name, (x, y, z, yaw) in markers.items():
    out.append('marker %s %s %s %s %s' % (name, x, y, z, yaw))
for y in range(H):
    out.append('layer %d' % y)
    for z in range(D):
        out.append(''.join(palette[grid[(x, y, z)]] if (x, y, z) in grid else ' ' for x in range(W)))
open(sys.argv[1], 'w').write('\n'.join(out) + '\n')
print('blocks', sum(1 for b in grid.values() if b), 'air', sum(1 for b in grid.values() if not b), 'palette', len(palette) - 1)

# ---- preview ----
from PIL import Image, ImageDraw
COL = {'grass': (95, 160, 60), 'dirt': (120, 85, 55), 'path': (150, 125, 80), 'stone': (125, 125, 125), 'andesite': (135, 135, 135),
       'cobble': (110, 110, 110), 'tuff': (105, 105, 95), 'spruce_planks': (115, 85, 50), 'spruce_log': (150, 115, 70),
       'stone_bricks': (120, 120, 120), 'dark_oak': (70, 48, 28), 'glass': (180, 220, 235), 'red_wool': (170, 40, 40),
       'white_wool': (235, 235, 235), 'sign': (70, 48, 28), 'lantern': (240, 190, 80), 'barrel': (125, 90, 55),
       'bookshelf': (140, 100, 60), 'carpet': (170, 40, 40), 'leaves': (60, 120, 45), 'oak_log': (105, 80, 50),
       'moss': (90, 130, 50), 'coarse': (110, 80, 55), 'rooted': (130, 95, 65), 'fence': (115, 85, 50), 'trapdoor': (115, 85, 50),
       'pot': (140, 80, 60), 'poppy': (200, 30, 30), 'dandelion': (240, 220, 40), 'cornflower': (70, 100, 220), 'bluet': (220, 220, 240),
       'daisy': (240, 240, 230), 'short_grass': (95, 160, 60), 'iron_chain': (60, 60, 70), 'slab': (115, 85, 50), 'pressure': (115, 85, 50)}
def color(b):
    n = b.split(':')[1].split('[')[0]
    for k, v in COL.items():
        if k in n: return v
    return (255, 0, 255)
def render(path, cut):
    S = 12
    img = Image.new('RGB', (W * S * 2 + 40, (W + D) * S + H * S + 40), (30, 34, 44))
    dr = ImageDraw.Draw(img)
    ox, oy = D * S + 20, H * S + 20
    items = sorted(((x, y, z, b) for (x, y, z), b in grid.items() if b and not (cut and y > cut)), key=lambda t: (t[0] + t[2], t[1]))
    small = ('grass', 'poppy', 'dandelion', 'cornflower', 'bluet', 'daisy', 'carpet', 'pot', 'lantern', 'chain', 'sign', 'pressure', 'light')
    for x, y, z, b in items:
        if 'light' in b: continue
        c = color(b)
        px = ox + (x - z) * S
        py = oy + (x + z) * S // 2 - y * S
        if any(s in b for s in small) and 'grass_block' not in b:
            dr.ellipse([px - 3, py + S // 2 - 3, px + 3, py + S // 2 + 3], fill=c); continue
        top = [(px, py), (px + S, py + S // 2), (px, py + S), (px - S, py + S // 2)]
        left = [(px - S, py + S // 2), (px, py + S), (px, py + 2 * S), (px - S, py + S + S // 2)]
        right = [(px, py + S), (px + S, py + S // 2), (px + S, py + S + S // 2), (px, py + 2 * S)]
        dr.polygon(top, fill=c)
        dr.polygon(left, fill=tuple(int(v * .75) for v in c))
        dr.polygon(right, fill=tuple(int(v * .55) for v in c))
    img.save(path)
render('/tmp/shop_view.png', None)
render('/tmp/shop_cut.png', G + 3)
