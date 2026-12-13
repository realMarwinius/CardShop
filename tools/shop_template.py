"""Generates the island shops (src/main/resources/shop_template_<level>.txt) placed for every player, one per
expansion level, and preview images (tools/island_<level>.png).

Level 1: small island, counter case + 2 card racks.
Level 2: bigger island and shop, 3 racks, pond, benches, more flowers.
Level 3: biggest island, 4 racks, waterfall, fountain, garden, big tree.
All levels share the same centre, so an expansion is simply built over the old one.
"""
import math
import os
import random
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))

LEVELS = {
    #     size, ground, radius, racks (left/right rel z), building depth
    1: dict(W=29, G=11, R=13.2, depth=11, racks=[('L', 6), ('R', 6)]),
    2: dict(W=39, G=15, R=18.0, depth=13, racks=[('L', 6), ('R', 6), ('L', 9)]),
    3: dict(W=49, G=21, R=23.0, depth=13, racks=[('L', 6), ('R', 6), ('L', 9), ('R', 9)]),
}


def generate(level):
    cfg = LEVELS[level]
    W = D = cfg['W']
    G = cfg['G']
    R = cfg['R']
    C = W // 2
    H = G + 15
    rnd = random.Random(7 + level)
    grid = {}

    def put(x, y, z, b):
        grid[(x, y, z)] = b

    # ---- island ----
    def radius(x, z):
        a = math.atan2(z - C, x - C)
        return R + 1.1 * math.sin(a * 3 + 1) + 0.7 * math.sin(a * 5 + 2) + (0.6 * math.sin(a * 7) if level > 1 else 0)

    top = set()
    for x in range(W):
        for z in range(D):
            d = math.hypot(x - C, z - C)
            r = radius(x, z)
            if d > r:
                continue
            top.add((x, z))
            depth = int((1 - d / r) ** 0.7 * (10 + 3 * level)) + 1 + rnd.randint(0, 1)
            for k in range(depth + 1):
                y = G - k
                if y < 0:
                    break
                if k == 0:
                    b = 'minecraft:grass_block'
                elif k <= 2:
                    b = 'minecraft:dirt'
                else:
                    b = rnd.choice(['minecraft:stone'] * 5 + ['minecraft:andesite', 'minecraft:cobblestone',
                                                                'minecraft:tuff'])
                    if level == 3 and k > 6 and rnd.random() < 0.05:
                        b = 'minecraft:amethyst_block'
                put(x, y, z, b)
            for y in range(G + 1, H):
                put(x, y, z, None)

    # ---- building ----
    X0, X1 = C - 6, C + 6
    Z0 = C - 7 - (level - 1)
    Z1 = Z0 + cfg['depth'] - 1
    counter_z = Z0 + 3
    PL, LOG, BR = 'minecraft:spruce_planks', 'minecraft:stripped_spruce_log[axis=y]', 'minecraft:stone_bricks'
    rack_rows = {rel for _, rel in cfg['racks']}
    for x in range(X0, X1 + 1):
        for z in range(Z0, Z1 + 1):
            put(x, G, z, 'minecraft:dark_oak_planks')
            wall = x in (X0, X1) or z in (Z0, Z1)
            for y in range(G + 1, G + 5):
                if not wall:
                    continue
                corner = x in (X0, X1) and z in (Z0, Z1)
                b = LOG if corner else (BR if y == G + 1 else PL)
                rel = z - Z0
                if not corner and y in (G + 2, G + 3):
                    if z == Z1 and abs(x - C) in (2, 3, 4):
                        b = 'minecraft:glass_pane'
                    if x in (X0, X1) and 3 <= rel <= cfg['depth'] - 3 and rel not in rack_rows:
                        b = 'minecraft:glass_pane'
                    if z == Z0 and abs(x - C) == 3:
                        b = 'minecraft:glass_pane'
                if z == Z1 and x == C and y in (G + 1, G + 2):
                    b = None  # doorway
                put(x, y, z, b)
    for x in range(X0, X1 + 1):
        for z in (Z0, Z1):
            put(x, G + 4, z, 'minecraft:stripped_dark_oak_log[axis=x]')
    for z in range(Z0 + 1, Z1):
        for x in (X0, X1):
            put(x, G + 4, z, 'minecraft:stripped_dark_oak_log[axis=z]')
    mid = (Z0 + Z1) // 2
    ridge = G + 4 + (mid - Z0 + 1)
    for x in range(X0 - 1, X1 + 2):
        for z in range(Z0 - 1, Z1 + 2):
            dz = z - mid
            y = ridge - abs(dz)
            if dz == 0:
                put(x, y, z, 'minecraft:dark_oak_slab[type=bottom]')
                put(x, y - 1, z, 'minecraft:dark_oak_planks')
            else:
                put(x, y, z, 'minecraft:dark_oak_stairs[facing=%s,half=bottom,shape=straight]'
                    % ('north' if dz > 0 else 'south'))
    for x in (X0, X1):
        for z in range(Z0, Z1 + 1):
            for y in range(G + 5, ridge - abs(z - mid)):
                put(x, y, z, PL)
        put(x, G + 6, mid, 'minecraft:glass_pane')
    # awning and sign over the door
    for x in range(X0 + 1, X1):
        if x != C:
            put(x, G + 3, Z1 + 1, 'minecraft:red_wool' if (x - C) % 2 else 'minecraft:white_wool')
    put(C, G + 3, Z1 + 1, 'minecraft:dark_oak_wall_sign[facing=south]')

    # ---- inside ----
    for x in range(X0 + 1, X1):
        if x < X1 - 1:
            put(x, G + 1, counter_z, 'minecraft:stripped_dark_oak_log[axis=x]')
    put(X1 - 1, G + 1, counter_z, 'minecraft:spruce_trapdoor[facing=south,half=top,open=false]')
    put(X0 + 1, G + 2, counter_z, 'minecraft:lantern[hanging=false]')
    put(X1 - 2, G + 2, counter_z, 'minecraft:lantern[hanging=false]')
    put(X0 + 3, G + 2, counter_z, 'minecraft:flower_pot')
    for x in range(X0 + 1, X1):  # back wall shelves
        put(x, G + 1, Z0 + 1, 'minecraft:barrel[facing=up]' if x % 3 == 0 else 'minecraft:bookshelf')
        put(x, G + 2, Z0 + 1, 'minecraft:chiseled_bookshelf[facing=south]' if x % 2 else 'minecraft:bookshelf')
        put(x, G + 3, Z0 + 1, 'minecraft:spruce_slab[type=bottom]')
    for z in range(counter_z + 1, Z1):  # carpet from the door to the counter
        put(C, G + 1, z, 'minecraft:red_carpet')
    for x, z in ((X0 + 1, Z1 - 1), (X1 - 1, Z1 - 1), (X0 + 1, counter_z + 1), (X1 - 1, counter_z + 1)):
        put(x, G + 1, z, 'minecraft:potted_fern' if (x + z) % 2 else 'minecraft:potted_azalea_bush')
    for side, rel in cfg['racks']:
        x = X0 + 1 if side == 'L' else X1 - 1
        put(x, G + 1, Z0 + rel, 'minecraft:stripped_dark_oak_wood[axis=y]')
    for x in (C - 3, C + 3):
        put(x, G + 4, mid, 'minecraft:light[level=15]')
        put(x, G + 6, mid, 'minecraft:iron_chain[axis=y]')
        put(x, G + 5, mid, 'minecraft:lantern[hanging=true]')
    put(C, G + 4, counter_z - 1, 'minecraft:light[level=15]')
    put(C, G + 4, Z1 - 2, 'minecraft:light[level=15]')

    # ---- outside ----
    az = max(z for (x, z) in top if x == C) - 1
    for z in range(Z1 + 1, az + 1):
        for x in (C - 1, C, C + 1):
            if (x, z) in top and (x == C or rnd.random() < 0.6):
                put(x, G, z, 'minecraft:dirt_path')
    for z in range(Z1 + 3, az - 1, 4):
        for x in (C - 2, C + 2):
            if (x, z) in top:
                put(x, G + 1, z, 'minecraft:spruce_fence')
                put(x, G + 2, z, 'minecraft:lantern[hanging=false]')
    for x in (C - 2, C + 2):  # arch where customers arrive
        for y in range(G + 1, G + 4):
            put(x, y, az, 'minecraft:stripped_spruce_log[axis=y]')
    for x in range(C - 2, C + 3):
        put(x, G + 4, az, 'minecraft:spruce_slab[type=bottom]')
    put(C, G + 3, az, 'minecraft:lantern[hanging=true]')

    def free(x, z, r=0):
        for dx in range(-r, r + 1):
            for dz in range(-r, r + 1):
                p = (x + dx, z + dz)
                if p not in top or grid.get((p[0], G, p[1])) != 'minecraft:grass_block' \
                        or grid.get((p[0], G + 1, p[1])) is not None:
                    return False
                if X0 - 2 <= p[0] <= X1 + 2 and Z0 - 2 <= p[1] <= Z1 + 3:
                    return False
                if abs(p[0] - C) <= 2 and p[1] > Z1:
                    return False
        return True

    def tree(tx, tz, h, big=False):
        log = 'minecraft:oak_log[axis=y]' if not big else 'minecraft:dark_oak_log[axis=y]'
        leaves = 'minecraft:oak_leaves[persistent=true]' if not big else 'minecraft:dark_oak_leaves[persistent=true]'
        for y in range(G + 1, G + 1 + h):
            put(tx, y, tz, log)
        rr_top = 3 if big else 2
        for dx in range(-rr_top, rr_top + 1):
            for dz in range(-rr_top, rr_top + 1):
                for dy in range(h - 2, h + 2):
                    rr = rr_top if dy < h else rr_top - 1
                    if abs(dx) <= rr and abs(dz) <= rr and not (abs(dx) == rr and abs(dz) == rr and rnd.random() < 0.6):
                        p = (tx + dx, G + 1 + dy, tz + dz)
                        if grid.get(p) is None:
                            put(*p, leaves)

    def bench(x, z, facing):
        put(x, G + 1, z, 'minecraft:spruce_stairs[facing=%s,half=bottom,shape=straight]' % facing)

    # pond (level 2+)
    pond = None
    if level >= 2:
        for _ in range(200):
            a = rnd.uniform(0, 2 * math.pi)
            px, pz = int(C + math.cos(a) * R * 0.55), int(C + math.sin(a) * R * 0.55)
            if free(px, pz, 3):
                pond = (px, pz)
                break
        if pond:
            px, pz = pond
            for dx in range(-3, 4):
                for dz in range(-3, 4):
                    d = math.hypot(dx, dz)
                    if d <= 2.4:
                        put(px + dx, G, pz + dz, 'minecraft:water[level=0]')
                        put(px + dx, G - 1, pz + dz, 'minecraft:clay')
                    elif d <= 3.2:
                        put(px + dx, G, pz + dz, 'minecraft:mossy_cobblestone' if rnd.random() < 0.5 else 'minecraft:moss_block')
            put(px + 1, G + 1, pz, 'minecraft:lily_pad')
            put(px - 1, G + 1, pz + 1, 'minecraft:lily_pad')
            put(px, G + 1, pz - 1, 'minecraft:lily_pad')
    # waterfall from the pond over the island edge (level 3)
    if level == 3 and pond:
        px, pz = pond
        ang = math.atan2(pz - C, px - C)
        x, z = float(px), float(pz)
        while (int(round(x)), int(round(z))) in top:
            ix, iz = int(round(x)), int(round(z))
            if grid.get((ix, G, iz)) != 'minecraft:water[level=0]':
                put(ix, G, iz, 'minecraft:water[level=0]')
                put(ix, G - 1, iz, 'minecraft:clay')
                for sx, sz in ((ix + 1, iz), (ix - 1, iz), (ix, iz + 1), (ix, iz - 1)):
                    if grid.get((sx, G, sz)) == 'minecraft:grass_block' and rnd.random() < 0.5:
                        put(sx, G, sz, 'minecraft:mossy_cobblestone')
            x += math.cos(ang) * 0.5
            z += math.sin(ang) * 0.5
        ix, iz = int(round(x)), int(round(z))
        for y in range(1, G + 1):
            put(ix, y, iz, 'minecraft:water[level=8]')  # falling water, frozen in place (no physics)
    # fountain and garden (level 3)
    if level == 3:
        for _ in range(200):
            a = rnd.uniform(0, 2 * math.pi)
            fx, fz = int(C + math.cos(a) * R * 0.6), int(C + math.sin(a) * R * 0.6)
            if free(fx, fz, 2):
                for dx in range(-2, 3):
                    for dz in range(-2, 3):
                        if max(abs(dx), abs(dz)) == 2:
                            put(fx + dx, G + 1, fz + dz, 'minecraft:stone_brick_wall')
                        else:
                            put(fx + dx, G, fz + dz, 'minecraft:water[level=0]')
                            put(fx + dx, G - 1, fz + dz, 'minecraft:stone_bricks')
                put(fx, G + 1, fz, 'minecraft:chiseled_stone_bricks')
                put(fx, G + 2, fz, 'minecraft:water[level=8]')
                put(fx, G + 3, fz, 'minecraft:sea_lantern')
                break
        for _ in range(200):
            a = rnd.uniform(0, 2 * math.pi)
            gx, gz = int(C + math.cos(a) * R * 0.5), int(C + math.sin(a) * R * 0.5)
            if free(gx, gz, 2):
                for dx in range(-2, 3):
                    for dz in range(-2, 3):
                        if max(abs(dx), abs(dz)) == 2:
                            put(gx + dx, G + 1, gz + dz, 'minecraft:spruce_fence')
                        elif dx == 0 and dz == 0:
                            put(gx, G, gz, 'minecraft:water[level=0]')
                        else:
                            put(gx + dx, G, gz + dz, 'minecraft:farmland[moisture=7]')
                            crop = rnd.choice(['minecraft:wheat[age=7]', 'minecraft:carrots[age=7]',
                                               'minecraft:pumpkin', 'minecraft:melon'])
                            put(gx + dx, G + 1, gz + dz, crop)
                            if crop in ('minecraft:pumpkin', 'minecraft:melon'):
                                put(gx + dx, G, gz + dz, 'minecraft:dirt')
                break
    # benches along the path (level 2+)
    if level >= 2:
        for z in range(Z1 + 5, az - 1, 5):
            for x, facing in ((C - 3, 'east'), (C + 3, 'west')):
                if free(x, z) or ((x, z) in top and grid.get((x, G + 1, z)) is None):
                    bench(x, z, facing)
    # trees
    count = {1: 3, 2: 6, 3: 9}[level]
    planted = 0
    for _ in range(600):
        if planted >= count:
            break
        tx, tz = rnd.randint(2, W - 3), rnd.randint(2, D - 3)
        if math.hypot(tx - C, tz - C) < R - 2.5 and free(tx, tz, 2):
            tree(tx, tz, rnd.randint(4, 6))
            planted += 1
    if level == 3:
        for _ in range(400):
            tx, tz = rnd.randint(4, W - 5), rnd.randint(4, D - 5)
            if math.hypot(tx - C, tz - C) < R - 4 and free(tx, tz, 3):
                tree(tx, tz, 8, big=True)
                break
    flowers = ['minecraft:short_grass'] * 6 + ['minecraft:poppy', 'minecraft:dandelion', 'minecraft:cornflower',
                                                'minecraft:azure_bluet', 'minecraft:oxeye_daisy']
    if level >= 2:
        flowers += ['minecraft:allium', 'minecraft:lily_of_the_valley', 'minecraft:pink_tulip', 'minecraft:tall_grass[half=lower]']
    for (x, z) in sorted(top):
        if grid.get((x, G, z)) == 'minecraft:grass_block' and grid.get((x, G + 1, z)) is None \
                and rnd.random() < 0.18 + 0.05 * level and free(x, z):
            f = rnd.choice(flowers)
            put(x, G + 1, z, f)
            if f.startswith('minecraft:tall_grass'):
                put(x, G + 2, z, 'minecraft:tall_grass[half=upper]')
    for (x, z) in sorted(top):
        if grid.get((x, G, z)) == 'minecraft:grass_block' and rnd.random() < 0.08:
            put(x, G, z, rnd.choice(['minecraft:moss_block', 'minecraft:coarse_dirt', 'minecraft:rooted_dirt']))

    # ---- markers ----
    markers = {
        'door': (C + 0.5, G + 1, az + 0.5, 0.0),
        'path': (C + 0.5, G + 1, Z1 + 2.0, 180.0),
        'counter': (C + 0.5, G + 1, counter_z + 1.5, 180.0),
        'case0': (C + 0.5, G + 2.5, counter_z + 0.5, 0.0),
        'owner': (C + 0.5, G + 1, Z0 + 2.5, 0.0),
        'spawn': (C + 0.5, G + 1, Z1 + 3.5, 180.0),
        'sign': (C, G + 3, Z1 + 1, 0.0),
    }
    for i, (side, rel) in enumerate(cfg['racks']):
        z = Z0 + rel + 0.5
        if side == 'L':
            markers['rack%d' % i] = (X0 + 1.5, G + 2.5, z, 270.0)
            markers['stand%d' % i] = (X0 + 2.9, G + 1, z, 90.0)
        else:
            markers['rack%d' % i] = (X1 - 0.5, G + 2.5, z, 90.0)
            markers['stand%d' % i] = (X1 - 1.9, G + 1, z, 270.0)
    return W, H, D, (C, G + 1, C), grid, markers


def write(level, path):
    W, H, D, origin, grid, markers = generate(level)
    palette = {None: '.'}
    chars = iter('abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789!$%&*+-=?@^_~<>()[]{}|:;,/')
    for b in sorted({b for b in grid.values() if b}):
        palette[b] = next(chars)
    out = ['# Generated by tools/shop_template.py - island shop level %d' % level,
           'size %d %d %d' % (W, H, D), 'origin %d %d %d' % origin]
    for b, ch in palette.items():
        if b:
            out.append('palette %s %s' % (ch, b))
    for name, (x, y, z, yaw) in markers.items():
        out.append('marker %s %s %s %s %s' % (name, x, y, z, yaw))
    for y in range(H):
        out.append('layer %d' % y)
        for z in range(D):
            out.append(''.join(palette[grid[(x, y, z)]] if (x, y, z) in grid else ' ' for x in range(W)))
    open(path, 'w').write('\n'.join(out) + '\n')
    print('level', level, 'size', W, H, D, 'blocks', sum(1 for b in grid.values() if b),
          'palette', len(palette) - 1)
    return grid, W, H, D


COL = {'grass': (95, 160, 60), 'dirt': (120, 85, 55), 'path': (150, 125, 80), 'stone': (125, 125, 125),
       'andesite': (135, 135, 135), 'cobble': (110, 110, 110), 'tuff': (105, 105, 95), 'amethyst': (150, 100, 200),
       'spruce_planks': (115, 85, 50), 'spruce_log': (150, 115, 70), 'stone_brick': (120, 120, 120),
       'dark_oak_leaves': (50, 100, 35), 'dark_oak_log': (70, 50, 30), 'dark_oak': (70, 48, 28),
       'glass': (180, 220, 235), 'red_wool': (170, 40, 40), 'white_wool': (235, 235, 235), 'sign': (70, 48, 28),
       'lantern': (240, 190, 80), 'barrel': (125, 90, 55), 'bookshelf': (140, 100, 60), 'carpet': (170, 40, 40),
       'leaves': (60, 120, 45), 'oak_log': (105, 80, 50), 'moss': (90, 130, 50), 'coarse': (110, 80, 55),
       'rooted': (130, 95, 65), 'fence': (115, 85, 50), 'trapdoor': (115, 85, 50), 'pot': (140, 80, 60),
       'water': (50, 90, 200), 'clay': (150, 155, 170), 'lily': (40, 120, 40), 'farmland': (90, 60, 35),
       'wheat': (210, 190, 90), 'carrots': (230, 130, 40), 'pumpkin': (220, 130, 30), 'melon': (100, 150, 40),
       'sea_lantern': (200, 230, 230), 'wall': (120, 120, 120), 'stairs': (115, 85, 50), 'slab': (115, 85, 50),
       'iron_chain': (60, 60, 70)}


def color(b):
    n = b.split(':')[1].split('[')[0]
    for k, v in COL.items():
        if k in n:
            return v
    return (230, 200, 220)


def preview(grid, W, H, D, path):
    from PIL import Image, ImageDraw
    S = 8
    img = Image.new('RGB', (W * S * 2 + 40, (W + D) * S + H * S + 40), (30, 34, 44))
    dr = ImageDraw.Draw(img)
    ox, oy = D * S + 20, H * S + 20
    items = sorted(((x, y, z, b) for (x, y, z), b in grid.items() if b and 'light' not in b),
                   key=lambda t: (t[0] + t[2], t[1]))
    small = ('poppy', 'dandelion', 'cornflower', 'bluet', 'daisy', 'allium', 'tulip', 'lily_of', 'carpet', 'pot',
             'lantern', 'chain', 'sign', 'short_grass', 'tall_grass', 'lily_pad', 'wheat', 'carrots')
    for x, y, z, b in items:
        c = color(b)
        px = ox + (x - z) * S
        py = oy + (x + z) * S // 2 - y * S
        if any(s in b for s in small):
            dr.ellipse([px - 2, py + S // 2 - 2, px + 2, py + S // 2 + 2], fill=c)
            continue
        dr.polygon([(px, py), (px + S, py + S // 2), (px, py + S), (px - S, py + S // 2)], fill=c)
        dr.polygon([(px - S, py + S // 2), (px, py + S), (px, py + 2 * S), (px - S, py + S + S // 2)],
                   fill=tuple(int(v * .75) for v in c))
        dr.polygon([(px, py + S), (px + S, py + S // 2), (px + S, py + S + S // 2), (px, py + 2 * S)],
                   fill=tuple(int(v * .55) for v in c))
    bbox = img.getbbox()
    img.save(path)


if __name__ == '__main__':
    out = os.path.join(ROOT, 'src', 'main', 'resources')
    old = os.path.join(out, 'shop_template.txt')
    if os.path.exists(old):
        os.remove(old)
    for level in LEVELS:
        grid, W, H, D = write(level, os.path.join(out, 'shop_template_%d.txt' % level))
        if '--preview' in sys.argv:
            preview(grid, W, H, D, '/tmp/island_%d.png' % level)
