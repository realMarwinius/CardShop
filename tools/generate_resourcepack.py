"""
Builds the CardShop resource pack from cards.yml and config.yml.

    pip install pillow pyyaml
    python tools/generate_resourcepack.py

Output: resourcepack/  (zip its contents, or let GitHub Actions do it)
Every card gets one texture per wear level (mint, clean, worn, played, damaged).
Cards without art in art.py get a "?" placeholder, so new cards never break the pack.
"""
import json
import os
import shutil
import sys

import yaml
from PIL import Image, ImageDraw

sys.path.insert(0, os.path.dirname(__file__))
import art  # noqa: E402
import rack_model  # noqa: E402

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RES = os.path.join(ROOT, 'src', 'main', 'resources')
OUT = os.path.join(ROOT, 'resourcepack')
NS = 'cardshop'

hexc = art.hexc
RARITY = {  # frame, shade, light, pips
    'COMMON':    ('#a6a6a6', '#7a7a7a', '#d0d0d0', 1),
    'UNCOMMON':  ('#3fae4a', '#2a7d33', '#7be086', 2),
    'RARE':      ('#3b6fd6', '#284ea0', '#86aaf5', 3),
    'EPIC':      ('#a347d6', '#7330a0', '#d79bf7', 4),
    'LEGENDARY': ('#e8ad26', '#b37d12', '#fff0a0', 5),
    'MYTHIC':    ('#e0393e', '#a3242a', '#ff9a9c', 6),
    'SECRET':    ('#14141c', '#ff00c8', '#00f0ff', 7),
}
WEAR = ['mint', 'clean', 'worn', 'played', 'damaged']
OUTLINE = '#1b1b1f'
PAPER = '#efe6cf'
PAPER2 = '#e3d7b8'


def card_front(picture, rarity):
    frame, shade, light, pips = RARITY[rarity]
    img = Image.new('RGBA', (32, 32), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    d.rectangle([4, 0, 27, 31], fill=hexc(OUTLINE))
    d.rectangle([5, 1, 26, 30], fill=hexc(frame))
    d.rectangle([5, 29, 26, 30], fill=hexc(shade))
    d.rectangle([25, 1, 26, 30], fill=hexc(shade))
    d.rectangle([5, 1, 26, 1], fill=hexc(light))
    d.rectangle([7, 3, 24, 27], fill=hexc(PAPER))
    d.rectangle([7, 3, 24, 20], fill=hexc(OUTLINE))
    img.paste(picture, (8, 4))
    d.rectangle([9, 22, 22, 23], fill=hexc(PAPER2))
    for x in (10, 11, 12, 14, 15, 17, 18, 19, 20):
        img.putpixel((x, 22), hexc('#5a5040'))
    start = 16 - pips
    for i in range(pips):
        img.putpixel((start + i * 2, 25), hexc(frame))
        img.putpixel((start + i * 2 + 1, 25), hexc(shade))
    if rarity == 'SECRET':
        # broken frame: coloured scan lines sticking out of the black border
        for x, y, w, color in [(2, 5, 5, light), (25, 11, 5, shade), (3, 19, 4, shade), (24, 24, 6, light),
                               (5, 28, 9, light), (16, 1, 10, shade)]:
            for i in range(w):
                img.putpixel((x + i, y), hexc(color))
    if rarity in ('LEGENDARY', 'MYTHIC'):
        for (x, y) in [(6, 2), (24, 28), (25, 9), (6, 18)]:
            img.putpixel((x, y), hexc('#ffffff'))
    return img


def lighten(px, amount):
    r, g, b, a = px
    return (min(255, r + amount), min(255, g + amount), min(255, b + amount), a)


def wear(img, level):
    img = img.copy()
    if level == 'mint':
        for (x, y) in [(23, 5), (22, 6), (24, 6), (23, 7)]:
            img.putpixel((x, y), hexc('#ffffff'))
    if level in ('worn', 'played', 'damaged'):
        for (x, y) in [(5, 1), (26, 1), (5, 30), (26, 30), (6, 1), (5, 2)]:
            img.putpixel((x, y), lighten(img.getpixel((x, y)), 90))
    if level in ('played', 'damaged'):
        for x in range(8, 24):
            y = 12 + (x % 3 == 0)
            img.putpixel((x, y), lighten(img.getpixel((x, y)), 55))
        for (x, y) in [(5, 15), (26, 9)]:
            img.putpixel((x, y), lighten(img.getpixel((x, y)), 100))
    if level == 'damaged':
        for (x, y) in [(26, 0), (27, 0), (27, 1), (26, 1), (25, 1), (27, 2), (26, 2), (27, 3)]:
            img.putpixel((x, y), (0, 0, 0, 0))
        for (x, y) in [(24, 2), (25, 3), (26, 4)]:
            img.putpixel((x, y), hexc(OUTLINE))
        for (x, y) in [(10, 24), (11, 24), (11, 25), (20, 8), (21, 8), (20, 9), (14, 16)]:
            r, g, b, a = img.getpixel((x, y))
            img.putpixel((x, y), (int(r * 0.6), int(g * 0.5), int(b * 0.35), a))
    return img


def card_back(tier):
    """tier None = the normal back. A rarity = the back glowing in that colour (rarity climb)."""
    border, pattern, emblem, inner = '#c9952a', '#2c3a6e', '#e8ad26', '#1f2a52'
    if tier:
        frame, shade, light, _ = RARITY[tier]
        border, emblem, pattern = frame, light, shade
    img = Image.new('RGBA', (32, 32), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    d.rectangle([4, 0, 27, 31], fill=hexc(OUTLINE))
    d.rectangle([5, 1, 26, 30], fill=hexc(border))
    d.rectangle([6, 2, 25, 29], fill=hexc(inner))
    for y in range(3, 29):
        for x in range(7, 25):
            if (x + y) % 4 == 0 or (x - y) % 4 == 0:
                img.putpixel((x, y), hexc(pattern))
    d.polygon([(16, 9), (21, 15), (16, 21), (11, 15)], fill=hexc(emblem))
    d.polygon([(16, 11), (19, 15), (16, 19), (13, 15)], fill=hexc(inner))
    img.putpixel((16, 15), hexc('#ffffff' if tier else '#fff0a0'))
    if tier:
        for (x, y) in [(6, 2), (25, 29), (25, 2), (6, 29)]:
            img.putpixel((x, y), hexc('#ffffff'))
    return img


SET_STYLE = {  # foil colour, shine, mascot card
    'overworld': ('#2f8f4e', '#6fd18f', 'creeper'),
    'nether':    ('#8a2a20', '#e8611c', 'nether_portal'),
    'end':       ('#4a2a6a', '#b98cff', 'ender_pearl'),
    'ocean':     ('#1f6a9a', '#7fd0f0', 'seashell'),
}


def pack_texture(set_name):
    foil, shine, mascot = SET_STYLE.get(set_name, ('#6a4f9a', '#a98fd6', None))
    img = Image.new('RGBA', (32, 32), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    d.rectangle([6, 2, 25, 29], fill=hexc(OUTLINE))
    d.rectangle([7, 3, 24, 28], fill=hexc(foil))
    for x in range(7, 25):
        c = '#c0c0c8' if x % 2 else '#8a8a94'
        for y in (3, 4, 27, 28):
            img.putpixel((x, y), hexc(c))
    for y in range(5, 27):
        x = 9 + (y - 5) // 3
        if x < 24:
            img.putpixel((x, y), hexc(shine))
    picture = art.ART[mascot]() if mascot in art.ART else art.unknown()
    img.paste(picture.resize((10, 10), Image.NEAREST), (11, 9))
    d.rectangle([10, 21, 21, 23], fill=hexc('#e8ad26'))
    for x in (11, 13, 14, 16, 18, 19):
        img.putpixel((x, 22), hexc('#5a3d06'))
    return img


def write_item(path_id, img):
    """Saves texture + model + item model definition for cardshop:<path_id>."""
    tex = os.path.join(OUT, 'assets', NS, 'textures', 'item', path_id + '.png')
    model = os.path.join(OUT, 'assets', NS, 'models', 'item', path_id + '.json')
    item = os.path.join(OUT, 'assets', NS, 'items', path_id + '.json')
    for p in (tex, model, item):
        os.makedirs(os.path.dirname(p), exist_ok=True)
    img.save(tex)
    with open(model, 'w') as f:
        json.dump({'parent': 'minecraft:item/generated', 'textures': {'layer0': f'{NS}:item/{path_id}'}}, f)
    with open(item, 'w') as f:
        json.dump({'model': {'type': 'minecraft:model', 'model': f'{NS}:item/{path_id}'}}, f)


def main():
    cards = yaml.safe_load(open(os.path.join(RES, 'cards.yml')))['cards']
    config = yaml.safe_load(open(os.path.join(RES, 'config.yml')))
    if os.path.exists(OUT):
        shutil.rmtree(OUT)
    os.makedirs(OUT)
    with open(os.path.join(OUT, 'pack.mcmeta'), 'w') as f:
        json.dump({'pack': {
            'description': 'CardShop cards and packs',
            # 26.3 snapshots moved the resource pack version into the 90s; keep the range wide.
            'min_format': 90, 'max_format': 140}}, f, indent=2)

    missing = []
    previews = []
    for card_id, c in cards.items():
        card_id = card_id.lower()
        fn = art.ART.get(card_id)
        if fn is None:
            missing.append(card_id)
            picture = art.unknown()
        else:
            picture = fn()
        front = card_front(picture, c['rarity'].upper())
        for level in WEAR:
            write_item(f'card/{card_id}/{level}', wear(front, level))
        previews.append((c.get('number', 0), c.get('name', card_id), front))

    write_item('card_back/normal', card_back(None))
    for tier in RARITY:
        write_item(f'card_back/{tier.lower()}', card_back(tier))
    for pack_id, p in config['packs'].items():
        write_item(f'pack/{pack_id}', pack_texture(p.get('set', 'default')))
    rack_model.write(OUT)

    # Overview image of every card (not part of the pack)
    previews.sort(key=lambda t: t[0])
    s, cols = 6, 8
    rows = (len(previews) + cols - 1) // cols
    sheet = Image.new('RGBA', (cols * 32 * s, rows * 32 * s), (34, 34, 40, 255))
    for i, (_, _, img) in enumerate(previews):
        sheet.alpha_composite(img.resize((32 * s, 32 * s), Image.NEAREST), ((i % cols) * 32 * s, (i // cols) * 32 * s))
    sheet.save(os.path.join(ROOT, 'tools', 'all_cards_preview.png'))

    print(f'Generated {len(cards)} cards x {len(WEAR)} wear levels, card backs, {len(config["packs"])} pack(s).')
    if missing:
        print('No art yet (placeholder used): ' + ', '.join(missing))


if __name__ == '__main__':
    main()
