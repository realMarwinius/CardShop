"""The 3D card rack (cardshop:shelf/rack): a stepped wooden stand that holds 4 cards, 2 low in front, 2 high behind.
Front is +Z, like flat items, so the rack and its cards face the same way in-game."""
import json
import os
import random

from PIL import Image

NS = 'cardshop'


def _noise_tex(base, spread, seed, grain=None):
    rnd = random.Random(seed)
    img = Image.new('RGBA', (16, 16))
    for y in range(16):
        row = rnd.randint(-spread, spread) if grain == 'rows' else 0
        for x in range(16):
            v = row + rnd.randint(-spread, spread) // 2
            if grain == 'rows' and y % 4 == 3:
                v -= spread  # plank gaps
            img.putpixel((x, y), tuple(max(0, min(255, c + v)) for c in base) + (255,))
    return img


def textures():
    gold = _noise_tex((222, 170, 52), 18, 3)
    for x in range(16):  # shine line
        gold.putpixel((x, 4), (255, 226, 120, 255))
    return {
        'wood': _noise_tex((92, 60, 34), 14, 1, 'rows'),
        'dark': _noise_tex((58, 38, 22), 10, 2, 'rows'),
        'gold': gold,
        'velvet': _noise_tex((128, 24, 36), 10, 4),
    }


def box(frm, to, tex):
    faces = {d: {'uv': [0, 0, 16, 16], 'texture': '#' + tex} for d in ('north', 'south', 'east', 'west', 'up', 'down')}
    return {'from': frm, 'to': to, 'faces': faces}


ELEMENTS = [
    box([0, 0, 1], [16, 2, 15], 'dark'),            # plinth
    box([-0.3, 0.4, 14.6], [16.3, 1.2, 15.3], 'gold'),  # gold trim along the front of the plinth
    box([0, 2, 9], [16, 4, 15], 'wood'),            # low step (front row)
    box([0.6, 4, 9.6], [15.4, 4.3, 14.4], 'velvet'),
    box([0, 2, 2], [16, 11, 9], 'wood'),            # high step (back row)
    box([0.6, 11, 2.6], [15.4, 11.3, 8.4], 'velvet'),
    box([0, 2, 0.5], [16, 23, 2], 'wood'),          # back panel
    box([1.2, 12, 2], [14.8, 22, 2.3], 'velvet'),   # velvet backing
    box([-0.6, 0, 0], [1, 24, 2.6], 'dark'),        # side posts
    box([15, 0, 0], [16.6, 24, 2.6], 'dark'),
    box([-1, 23, -0.2], [17, 25, 3], 'dark'),       # crest
    box([-1, 23.5, 3], [17, 24.3, 3.3], 'gold'),
    box([-0.9, 25, 0.3], [1.1, 26.2, 2.3], 'gold'),  # knobs
    box([14.9, 25, 0.3], [16.9, 26.2, 2.3], 'gold'),
]


def model():
    return {
        # textures must be under textures/item/ (or block/), other folders are not loaded into the atlas
        'textures': {k: f'{NS}:item/shelf/{k}' for k in ('wood', 'dark', 'gold', 'velvet')}
                    | {'particle': f'{NS}:item/shelf/wood'},
        'elements': ELEMENTS,
        # same as flat items in "fixed", so cards placed on it line up
        'display': {'fixed': {'rotation': [0, 180, 0], 'translation': [0, 0, 0], 'scale': [1, 1, 1]}},
    }


def write(out):
    for name, img in textures().items():
        p = os.path.join(out, 'assets', NS, 'textures', 'item', 'shelf', name + '.png')
        os.makedirs(os.path.dirname(p), exist_ok=True)
        img.save(p)
    p = os.path.join(out, 'assets', NS, 'models', 'shelf', 'rack.json')
    os.makedirs(os.path.dirname(p), exist_ok=True)
    json.dump(model(), open(p, 'w'))
    p = os.path.join(out, 'assets', NS, 'items', 'shelf', 'rack.json')
    os.makedirs(os.path.dirname(p), exist_ok=True)
    json.dump({'model': {'type': 'minecraft:model', 'model': f'{NS}:shelf/rack'}}, open(p, 'w'))


def preview(path, card=None):
    """Front-left view with 4 card squares, only to check the shape."""
    from PIL import ImageDraw
    tex = textures()
    avg = {k: tuple(int(sum(v.getpixel((x, y))[i] for x in range(16) for y in range(16)) / 256) for i in range(3)) for k, v in tex.items()}
    S = 14
    img = Image.new('RGB', (520, 560), (40, 44, 54))
    d = ImageDraw.Draw(img)
    ox, oy = 260, 470

    def P(x, y, z):  # view from front-right: +z toward viewer
        return (ox + (x - 8) * S * 0.9 + (z - 8) * S * 0.45, oy - y * S + (z - 8) * S * 0.35 - (x - 8) * S * 0.1)

    polys = []
    for e in ELEMENTS:
        (x0, y0, z0), (x1, y1, z1) = e['from'], e['to']
        c = avg[e['faces']['up']['texture'][1:]]
        polys.append((z1, [P(x0, y1, z0), P(x1, y1, z0), P(x1, y1, z1), P(x0, y1, z1)], c, 1.0))
        polys.append((z1 + 0.01, [P(x0, y0, z1), P(x1, y0, z1), P(x1, y1, z1), P(x0, y1, z1)], c, 0.8))
        polys.append((z1, [P(x1, y0, z0), P(x1, y0, z1), P(x1, y1, z1), P(x1, y1, z0)], c, 0.6))
    cards = [(4, 4.3, 12), (12, 4.3, 12), (4, 11.3, 5.5), (12, 11.3, 5.5)]
    for x, y, z in cards:
        polys.append((z + 0.02, [P(x - 3.6, y, z), P(x + 3.6, y, z), P(x + 3.6, y + 7.2, z), P(x - 3.6, y + 7.2, z)],
                      (240, 232, 205), 1.0))
    for _, pts, c, k in sorted(polys, key=lambda t: t[0]):
        d.polygon(pts, fill=tuple(int(v * k) for v in c), outline=(20, 20, 20))
    img.save(path)


if __name__ == '__main__':
    preview('/tmp/rack.png')
