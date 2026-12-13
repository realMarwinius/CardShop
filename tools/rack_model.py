"""The 3D card rack (cardshop:shelf/rack): a small shop display that holds 4 cards, 2 low in front and 2 high
behind. Front is +Z, like flat items, so the rack and its cards face the same way in-game.

    python tools/rack_model.py   -> renders tools/rack_preview.png to check how it looks
"""
import json
import os
import random

from PIL import Image

NS = 'cardshop'
HERE = os.path.dirname(os.path.abspath(__file__))


# ---- textures (16x16, one texel per model pixel, like vanilla) ----

def _clamp(c):
    return tuple(max(0, min(255, int(v))) for v in c)


def _shade(c, k):
    return _clamp(v * k for v in c)


def _wood(base, seed):
    """Planks running sideways: 4px boards, dark seams, grain streaks and the odd knot."""
    rnd = random.Random(seed)
    img = Image.new('RGBA', (16, 16))
    for board in range(4):
        tone = 1 + rnd.uniform(-0.07, 0.07)
        offset = rnd.randint(0, 15)
        for y in range(board * 4, board * 4 + 4):
            for x in range(16):
                k = tone
                if y == board * 4 + 3:
                    k *= 0.62  # seam
                elif y == board * 4:
                    k *= 1.08  # top edge catches light
                if (x + offset) % 16 in (3, 4, 5, 6) and y == board * 4 + 1 + (board % 2):
                    k *= 0.85  # grain
                if (x + offset * 3) % 16 in (10, 11) and y == board * 4 + 2:
                    k *= 0.88
                k *= 1 + rnd.uniform(-0.03, 0.03)
                img.putpixel((x, y), _shade(base, k) + (255,))
        if rnd.random() < 0.5:  # knot
            kx = rnd.randint(2, 13)
            img.putpixel((kx, board * 4 + 1), _shade(base, 0.6) + (255,))
            img.putpixel((kx + 1, board * 4 + 1), _shade(base, 0.7) + (255,))
    for x in range(16):  # vertical board ends now and then
        pass
    return img


def _gold(seed):
    rnd = random.Random(seed)
    base = (226, 172, 52)
    img = Image.new('RGBA', (16, 16))
    for y in range(16):
        for x in range(16):
            band = y % 4
            k = (1.25, 1.05, 0.92, 0.78)[band]
            k *= 1 + rnd.uniform(-0.04, 0.04)
            img.putpixel((x, y), _shade(base, k) + (255,))
    for _ in range(6):  # sparkles
        img.putpixel((rnd.randint(0, 15), rnd.randint(0, 15) // 4 * 4), (255, 244, 190, 255))
    return img


def _velvet(seed):
    """Deep red cloth with soft vertical folds."""
    rnd = random.Random(seed)
    base = (132, 22, 38)
    img = Image.new('RGBA', (16, 16))
    folds = [1.12, 1.05, 0.96, 0.86, 0.9, 1.0, 1.08, 1.1]
    for y in range(16):
        for x in range(16):
            k = folds[x % 8] * (1 + rnd.uniform(-0.05, 0.05))
            if (x + y) % 7 == 0:
                k *= 1.06  # weave
            img.putpixel((x, y), _shade(base, k) + (255,))
    return img


def _gem():
    img = Image.new('RGBA', (16, 16))
    for y in range(16):
        for x in range(16):
            d = abs(x - 7.5) + abs(y - 7.5)
            c = (90, 220, 255) if d < 6 else (40, 140, 220) if d < 10 else (20, 80, 170)
            img.putpixel((x, y), c + (255,))
    for p in ((5, 4), (6, 4), (5, 5)):
        img.putpixel(p, (230, 255, 255, 255))
    return img


FONT = {  # 3x5 pixel letters
    'C': ['###', '#..', '#..', '#..', '###'],
    'A': ['.#.', '#.#', '###', '#.#', '#.#'],
    'R': ['##.', '#.#', '##.', '#.#', '#.#'],
    'D': ['##.', '#.#', '#.#', '#.#', '##.'],
    'S': ['###', '#..', '###', '..#', '###'],
}


def _plaque():
    """Dark wooden sign with "CARDS" in gold, 32x8."""
    img = Image.new('RGBA', (32, 8), (54, 34, 20, 255))
    for x in range(32):
        img.putpixel((x, 0), (226, 172, 52, 255))
        img.putpixel((x, 7), (160, 112, 30, 255))
    for y in range(8):
        img.putpixel((0, y), (226, 172, 52, 255))
        img.putpixel((31, y), (160, 112, 30, 255))
    x0 = (32 - 19) // 2
    for i, ch in enumerate('CARDS'):
        for row, line in enumerate(FONT[ch]):
            for col, px in enumerate(line):
                if px == '#':
                    img.putpixel((x0 + i * 4 + col, 2 + row - 1 + 1 - 1 + 0), (255, 214, 90, 255)) \
                        if False else img.putpixel((x0 + i * 4 + col, 1 + row), (255, 214, 90, 255))
    return img


def textures():
    return {
        'wood': _wood((104, 68, 40), 1),
        'dark': _wood((64, 41, 24), 2),
        'gold': _gold(3),
        'velvet': _velvet(4),
        'gem': _gem(),
        'plaque': _plaque(),
    }


# ---- geometry (model pixels; 16 = one block; middle of the rack is 8,8,8) ----

def _uv(a0, a1):
    """UV range for a face side, one texel per pixel, kept inside 0..16."""
    w = min(16.0, a1 - a0)
    u0 = a0 % 16
    if u0 + w > 16:
        u0 = 16 - w
    return u0, u0 + w


def box(frm, to, tex, faces=('north', 'south', 'east', 'west', 'up', 'down'), glow=0, full=None):
    (x0, y0, z0), (x1, y1, z1) = frm, to
    out = {}
    for f in faces:
        if full and f in full:
            uv = [0, 0, 16, 16]
        elif f in ('north', 'south'):
            u0, u1 = _uv(x0, x1)
            v0, v1 = _uv(16 - y1, 16 - y0)
            uv = [u0, v0, u1, v1]
        elif f in ('east', 'west'):
            u0, u1 = _uv(z0, z1)
            v0, v1 = _uv(16 - y1, 16 - y0)
            uv = [u0, v0, u1, v1]
        else:
            u0, u1 = _uv(x0, x1)
            v0, v1 = _uv(z0, z1)
            uv = [u0, v0, u1, v1]
        out[f] = {'uv': [round(v, 3) for v in uv], 'texture': '#' + tex}
    element = {'from': frm, 'to': to, 'faces': out}
    if glow:
        element['light_emission'] = glow
    return element


def mirror(frm, to):
    """The same box on the other side (x mirrored around the middle)."""
    return [16 - to[0], frm[1], frm[2]], [16 - frm[0], to[1], to[2]]


ELEMENTS = []


def add(frm, to, tex, both=False, **kw):
    ELEMENTS.append(box(frm, to, tex, **kw))
    if both:
        ELEMENTS.append(box(*mirror(frm, to), tex, **kw))


# feet and plinth
add([0.2, 0, 1.6], [2.2, 1, 3.6], 'dark', both=True)
add([0.2, 0, 12.8], [2.2, 1, 14.8], 'dark', both=True)
add([0, 1, 1], [16, 2.5, 15.6], 'dark')
add([-0.2, 1.5, 15.6], [16.2, 2.2, 15.9], 'gold')
# low step (front row of cards)
add([0.5, 2.5, 9], [15.5, 4, 15.2], 'wood')
add([1, 4, 9.4], [15, 4.3, 14.6], 'velvet', faces=('up', 'north', 'south', 'east', 'west'))
add([0.5, 4, 14.6], [15.5, 5, 15.2], 'gold')                       # lip the cards lean on
add([2.5, 2.8, 15.2], [13.5, 3.7, 15.4], 'dark', faces=('south', 'up', 'down', 'east', 'west'))
# high step (back row)
add([0.5, 2.5, 2], [15.5, 11, 9], 'wood')
add([1, 11, 2.4], [15, 11.3, 8.6], 'velvet', faces=('up', 'north', 'south', 'east', 'west'))
add([0.5, 11, 8.4], [15.5, 12, 9], 'gold')
add([2.5, 5.4, 9], [13.5, 10.2, 9.25], 'dark', faces=('south', 'up', 'down', 'east', 'west'))
add([2.2, 5.1, 9], [13.8, 5.4, 9.3], 'gold', faces=('south', 'up', 'down'))
add([2.2, 10.2, 9], [13.8, 10.5, 9.3], 'gold', faces=('south', 'up', 'down'))
# back panel with an arched top
add([0.5, 2.5, 0.5], [15.5, 22, 2], 'wood')
add([2, 22, 0.5], [14, 23.5, 2], 'wood')
add([3.5, 23.5, 0.5], [12.5, 24.6, 2], 'wood')
add([5.5, 24.6, 0.5], [10.5, 25.4, 2], 'wood')
# velvet backing in a gold frame
add([2.2, 12.6, 2], [13.8, 20.6, 2.25], 'velvet', faces=('south',))
add([1.7, 20.6, 2], [14.3, 21.2, 2.45], 'gold', faces=('south', 'up', 'down', 'east', 'west'))
add([1.7, 12.1, 2], [14.3, 12.6, 2.45], 'gold', faces=('south', 'up', 'down', 'east', 'west'))
add([1.7, 12.6, 2], [2.2, 20.6, 2.45], 'gold', faces=('south', 'east', 'west'), both=True)
# "CARDS" plaque and a glowing gem on top
add([4.4, 21.6, 2], [11.6, 23.6, 2.35], 'plaque', faces=('south',), full=('south',))
add([4.2, 21.4, 2], [11.8, 21.6, 2.4], 'gold', faces=('south', 'up', 'down'))
add([7.2, 25.4, 0.8], [8.8, 26, 1.7], 'gold')
add([7.5, 26, 0.95], [8.5, 27, 1.55], 'gem', glow=12, full=('north', 'south', 'east', 'west', 'up', 'down'))
# pillars with gold rings, caps and finials
add([-0.6, 1, 0], [1.1, 22.4, 2.7], 'dark', both=True)
add([-0.8, 7, -0.2], [1.3, 7.6, 2.9], 'gold', both=True)
add([-0.8, 15.5, -0.2], [1.3, 16.1, 2.9], 'gold', both=True)
add([-0.9, 22.4, -0.3], [1.4, 23.2, 3], 'gold', both=True)
add([-0.3, 23.2, 0.6], [0.8, 24.6, 1.8], 'gold', both=True)


# ---- counter case: a low velvet tray, 2 blocks wide, where 4 cards lie (tilted a little toward customers) ----
CASE = []


def add_case(frm, to, tex, **kw):
    CASE.append(box(frm, to, tex, **kw))


add_case([-8, 0, 3], [24, 1, 13.5], 'dark')                       # base
add_case([-7.5, 1, 3.5], [23.5, 1.3, 13], 'velvet', faces=('up',))  # velvet bed
add_case([-8, 1, 13], [24, 2, 13.5], 'gold')                      # rim front
add_case([-8, 1, 3], [24, 2.6, 3.5], 'gold')                      # rim back (a bit higher)
add_case([-8, 1, 3.5], [-7.5, 2, 13], 'gold')                     # rim sides
add_case([23.5, 1, 3.5], [24, 2, 13], 'gold')
for x in (0, 8, 16):                                              # dividers between the 4 cards
    add_case([x - 0.2, 1, 3.5], [x + 0.2, 1.6, 13], 'gold', faces=('up', 'east', 'west', 'south'))
for x in (-7.6, 23.1):                                            # little corner posts
    add_case([x, 2, 3], [x + 0.5, 3.4, 3.5], 'gold')


def case_model():
    return {
        'textures': {k: f'{NS}:item/shelf/{k}' for k in ('dark', 'gold', 'velvet')} | {'particle': f'{NS}:item/shelf/dark'},
        'elements': CASE,
        'display': {'fixed': {'rotation': [0, 180, 0], 'translation': [0, 0, 0], 'scale': [1, 1, 1]}},
    }


def model():
    return {
        # textures must be under textures/item/ (or block/), other folders are not loaded into the atlas
        'textures': {k: f'{NS}:item/shelf/{k}' for k in textures()} | {'particle': f'{NS}:item/shelf/wood'},
        'elements': ELEMENTS,
        # same as flat items in "fixed", so cards placed on it line up
        'display': {'fixed': {'rotation': [0, 180, 0], 'translation': [0, 0, 0], 'scale': [1, 1, 1]}},
    }


def write(out):
    for name, img in textures().items():
        p = os.path.join(out, 'assets', NS, 'textures', 'item', 'shelf', name + '.png')
        os.makedirs(os.path.dirname(p), exist_ok=True)
        img.save(p)
    for name, data in (('rack', model()), ('case', case_model())):
        for sub, content in (('models', data),
                             ('items', {'model': {'type': 'minecraft:model', 'model': f'{NS}:shelf/{name}'}})):
            p = os.path.join(out, 'assets', NS, sub, 'shelf', name + '.json')
            os.makedirs(os.path.dirname(p), exist_ok=True)
            json.dump(content, open(p, 'w'))


# ---- preview: a small ray tracer so the shape and textures can be checked without the game ----

def preview(path, cards=True, size=(560, 720), card_texture=None, elements=None, spots=None, tilt=10,
            centre=(8, 13, 8), scale=15):
    import numpy as np
    tex = {k: np.asarray(v.convert('RGB'), dtype=float) for k, v in textures().items()}
    boxes = [(e['from'], e['to'], e['faces'], e.get('light_emission', 0)) for e in (elements or ELEMENTS)]
    card_files = []
    if cards:  # real card textures (from the generated pack), tilted like in-game (10 degrees back)
        base = os.path.join(os.path.dirname(HERE), 'resourcepack', 'assets', NS, 'textures', 'item', 'card')
        for name in ('creeper', 'warden', 'axolotl', 'nether_star'):
            f = os.path.join(base, name, 'clean.png')
            if os.path.exists(f):
                card_files.append(np.asarray(Image.open(f).convert('RGBA'), dtype=float))
        cards = len(card_files) == 4
    W, H = size
    # orthographic camera looking at the front from the right and a bit above
    import math
    yaw, pitch = math.radians(-28), math.radians(18)
    fwd = np.array([math.sin(yaw) * math.cos(pitch), -math.sin(pitch), -math.cos(yaw) * math.cos(pitch)])
    right = np.array([math.cos(yaw), 0, math.sin(yaw)])
    up = np.cross(right, fwd)
    ys, xs = np.mgrid[0:H, 0:W]
    centre = np.array(centre)
    orig = (centre - fwd * 60)[None, None, :] + ((xs - W / 2) / scale)[..., None] * right \
        + ((H / 2 - ys) / scale)[..., None] * up
    best = np.full((H, W), np.inf)
    img = np.zeros((H, W, 3)) + (38, 42, 52)
    shade = {'up': 1.0, 'down': 0.5, 'north': 0.8, 'south': 0.8, 'east': 0.6, 'west': 0.6}
    d = fwd
    inv = 1 / np.where(d == 0, 1e-9, d)
    items = list(boxes)
    if cards:
        for i, (cx, cy, cz) in enumerate(spots or ((4, 8.3, 12), (12, 8.3, 12), (4, 15.3, 5.5), (12, 15.3, 5.5))):
            items.append(('card', (cx, cy, cz), card_files[i]))
    for item in items:
        if item[0] == 'card':
            cx, cy, cz = item[1]
            # an 8px square tilted back by 10 degrees around its middle
            t = math.radians(tilt)
            n = np.array([0, math.sin(t), math.cos(t)])
            denom = d @ n
            tt = ((np.array([cx, cy, cz]) - orig) @ n) / denom
            p = orig + tt[..., None] * d
            rel = p - np.array([cx, cy, cz])
            u = rel[..., 0] / 8.0 + 0.5
            v = 0.5 - (rel[..., 1] * math.cos(t) - rel[..., 2] * math.sin(t)) / 8.0
            texture = item[2]
            th, tw = texture.shape[:2]
            col = texture[(np.clip(v, 0, 0.999) * th).astype(int), (np.clip(u, 0, 0.999) * tw).astype(int)]
            hit = (u >= 0) & (u < 1) & (v >= 0) & (v < 1) & (tt < best) & (col[..., 3] > 128)
            img[hit] = col[..., :3][hit] * 0.95
            best[hit] = tt[hit]
            continue
        (x0, y0, z0), (x1, y1, z1), faces, glow = item
        lo, hi = np.array([x0, y0, z0]), np.array([x1, y1, z1])
        t1 = (lo - orig) * inv
        t2 = (hi - orig) * inv
        tmin = np.minimum(t1, t2)
        tnear = tmin.max(-1)
        tfar = np.maximum(t1, t2).min(-1)
        hit = (tnear <= tfar) & (tnear < best)
        if not hit.any():
            continue
        axis = tmin.argmax(-1)
        p = orig + tnear[..., None] * d
        for a, (neg, pos) in enumerate((('west', 'east'), ('down', 'up'), ('north', 'south'))):
            face = pos if d[a] < 0 else neg
            m = hit & (axis == a)
            if not m.any() or face not in faces:
                continue
            f = faces[face]
            u0, v0, u1, v1 = f['uv']
            texture = tex[f['texture'][1:]]
            th, tw = texture.shape[:2]
            if a == 2:
                fu, fv = (p[..., 0] - x0) / (x1 - x0), (y1 - p[..., 1]) / (y1 - y0)
            elif a == 0:
                fu, fv = (p[..., 2] - z0) / (z1 - z0), (y1 - p[..., 1]) / (y1 - y0)
            else:
                fu, fv = (p[..., 0] - x0) / (x1 - x0), (p[..., 2] - z0) / (z1 - z0)
            tu = np.clip((u0 + (u1 - u0) * fu) / 16 * tw, 0, tw - 1).astype(int)
            tv = np.clip((v0 + (v1 - v0) * fv) / 16 * th, 0, th - 1).astype(int)
            col = texture[tv, tu] * (1.0 if glow else shade[face])
            img[m] = col[m]
            best[m] = tnear[m]
    Image.fromarray(img.clip(0, 255).astype('uint8')).save(path)


if __name__ == '__main__':
    preview(os.path.join(HERE, 'rack_preview.png'))
    # counter case: cards 75 degrees back = lying, tilted 15 degrees toward the customer
    preview('/tmp/case_preview.png', elements=CASE, spots=[(-4, 2.4, 8.2), (4, 2.4, 8.2), (12, 2.4, 8.2), (20, 2.4, 8.2)],
            tilt=75, centre=(8, 2, 8), scale=12, size=(620, 360))
    print(len(ELEMENTS), 'elements')
