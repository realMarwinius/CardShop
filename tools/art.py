"""16x16 pixel art for every card. Original art, drawn with simple shapes."""
import random
from PIL import Image


def hexc(h, a=255):
    h = h.lstrip('#')
    return (int(h[0:2], 16), int(h[2:4], 16), int(h[4:6], 16), a)


class Canvas:
    def __init__(self, bg):
        self.img = Image.new('RGBA', (16, 16), hexc(bg))

    def rect(self, x0, y0, x1, y1, color):
        for y in range(y0, y1 + 1):
            for x in range(x0, x1 + 1):
                if 0 <= x < 16 and 0 <= y < 16:
                    self.img.putpixel((x, y), hexc(color))
        return self

    def px(self, color, *points):
        for (x, y) in points:
            if 0 <= x < 16 and 0 <= y < 16:
                self.img.putpixel((x, y), hexc(color))
        return self

    def noise(self, x0, y0, x1, y1, colors, seed):
        rnd = random.Random(seed)
        for y in range(y0, y1 + 1):
            for x in range(x0, x1 + 1):
                self.img.putpixel((x, y), hexc(rnd.choice(colors)))
        return self

    def mirror_eyes(self, color, x, y, w=2, h=2):
        """Two eyes, symmetric around the middle."""
        self.rect(x, y, x + w - 1, y + h - 1, color)
        self.rect(15 - x - w + 1, y, 15 - x, y + h - 1, color)
        return self


def grid(rows, pal):
    img = Image.new('RGBA', (16, 16))
    for y, row in enumerate(rows):
        assert len(row) == 16, row
        for x, ch in enumerate(row):
            img.putpixel((x, y), hexc(pal[ch]))
    return img


def zombie():
    c = Canvas('#7fa7c9')
    c.noise(2, 2, 13, 14, ['#4f8a3a', '#477f34', '#56933f'], 1)
    c.rect(2, 2, 13, 4, '#2f5a24')
    c.rect(4, 7, 5, 8, '#1a1a1a').rect(10, 7, 11, 8, '#1a1a1a')
    c.rect(7, 9, 8, 10, '#3a6b2c')
    c.rect(5, 12, 10, 12, '#2a4a20')
    return c.img


def skeleton():
    c = Canvas('#5d6b7d')
    c.rect(2, 2, 13, 14, '#d9d9d9').rect(2, 13, 13, 14, '#bdbdbd')
    c.rect(4, 6, 5, 8, '#1a1a1a').rect(10, 6, 11, 8, '#1a1a1a')
    c.px('#555555', (7, 10), (8, 10))
    for x in range(4, 12):
        c.px('#4a4a4a' if x % 2 else '#f4f4f4', (x, 12))
    return c.img


def spider():
    c = Canvas('#2c2420')
    for y in (5, 8, 11):
        c.rect(0, y, 2, y, '#1c1c1c').rect(13, y, 15, y, '#1c1c1c')
    c.rect(3, 3, 12, 13, '#2f2f2f').rect(3, 3, 12, 4, '#3a3a3a')
    c.rect(4, 7, 5, 8, '#d0262b').rect(10, 7, 11, 8, '#d0262b')
    c.px('#ff6b6b', (4, 7), (10, 7))
    c.px('#a61e22', (6, 5), (9, 5), (5, 10), (10, 10))
    c.rect(6, 11, 9, 12, '#141414')
    return c.img


def cow():
    c = Canvas('#9fd36a')
    c.rect(2, 1, 3, 3, '#ddd3b8').rect(12, 1, 13, 3, '#ddd3b8')
    c.rect(2, 3, 13, 14, '#5b3a29')
    c.rect(2, 3, 5, 7, '#e8e8e8').rect(10, 9, 13, 12, '#e8e8e8')
    c.rect(4, 6, 5, 7, '#111111').rect(10, 6, 11, 7, '#111111')
    c.rect(4, 10, 11, 14, '#c9a38a')
    c.px('#5a3a2c', (6, 12), (9, 12))
    return c.img


def pig():
    return grid([
        "bbbbbbbbbbbbbbbb", "bppppppppppppppb", "bppppppppppppppb", "bppppppppppppppb", "bppppppppppppppb",
        "bpwkppppppppkwpb", "bpwkppppppppkwpb", "bppppppppppppppb", "bppppnnnnnnppppb", "bppppnNnnNnppppb",
        "bppppnnnnnnppppb", "bppppppppppppppb", "bpPPPPPPPPPPPPpb", "bppppppppppppppb", "bppppppppppppppb",
        "bbbbbbbbbbbbbbbb"],
        dict(b='#8ecdf0', p='#f0a5a2', P='#d9807c', w='#ffffff', k='#1a1a1a', n='#e8898a', N='#7a3f3d'))


def sheep():
    c = Canvas('#8ecdf0')
    c.noise(1, 1, 14, 15, ['#ececec', '#f6f6f6', '#dedede'], 2)
    c.rect(4, 4, 11, 13, '#d9c2a8')
    c.rect(5, 7, 5, 7, '#ffffff').rect(6, 7, 6, 7, '#111111')
    c.rect(10, 7, 10, 7, '#ffffff').rect(9, 7, 9, 7, '#111111')
    c.rect(7, 10, 8, 11, '#e7a4a0')
    return c.img


def chicken():
    c = Canvas('#9fd36a')
    c.rect(4, 1, 11, 13, '#f4f4f4').rect(4, 12, 11, 13, '#dcdcdc')
    c.px('#111111', (5, 5), (10, 5))
    c.rect(6, 7, 9, 8, '#f0a020').rect(6, 8, 9, 8, '#c97f14')
    c.rect(7, 9, 8, 11, '#d02828')
    return c.img


def squid():
    c = Canvas('#163256')
    c.rect(4, 1, 11, 9, '#2c4a63').rect(4, 1, 11, 2, '#3a6080')
    c.rect(5, 5, 6, 6, '#ffffff').px('#111111', (6, 6))
    c.rect(9, 5, 10, 6, '#ffffff').px('#111111', (9, 6))
    for x in range(4, 12, 2):
        c.rect(x, 10, x, 14 + (x % 4 == 0), '#2c4a63')
    c.rect(6, 8, 9, 8, '#5d2a3a')
    return c.img


def villager():
    c = Canvas('#7fa7c9')
    c.rect(3, 1, 12, 13, '#c48e6b')
    c.rect(4, 5, 11, 5, '#4a3424')
    c.rect(4, 6, 5, 6, '#ffffff').px('#3a9a3a', (5, 6))
    c.rect(10, 6, 11, 6, '#ffffff').px('#3a9a3a', (10, 6))
    c.rect(7, 6, 8, 11, '#a56d4f')
    c.rect(5, 12, 10, 12, '#7a4a35')
    c.rect(2, 14, 13, 15, '#6b4a2f')
    return c.img


def rabbit():
    c = Canvas('#9fd36a')
    c.rect(4, 0, 5, 5, '#8a6a4f').rect(10, 0, 11, 5, '#8a6a4f')
    c.px('#e7a4a0', (4, 1), (4, 2), (4, 3), (11, 1), (11, 2), (11, 3))
    c.rect(3, 5, 12, 14, '#8a6a4f').rect(5, 10, 10, 14, '#c9b49a')
    c.px('#111111', (5, 7), (10, 7))
    c.rect(7, 10, 8, 10, '#e7a4a0')
    return c.img


def fish(body, belly, fin, seed):
    c = Canvas('#2f78a8')
    c.px('#5aa3d0', (2, 2), (12, 3), (4, 13), (13, 12))
    c.rect(2, 6, 11, 10, body).rect(3, 5, 9, 5, body).rect(3, 11, 9, 11, body)
    c.rect(3, 9, 10, 10, belly)
    c.rect(12, 5, 12, 11, fin).rect(13, 4, 13, 6, fin).rect(13, 10, 13, 12, fin).rect(14, 3, 14, 5, fin).rect(14, 11, 14, 13, fin)
    c.rect(6, 4, 8, 4, fin)
    c.px('#ffffff', (4, 7)).px('#111111', (4, 7))
    rnd = random.Random(seed)
    for _ in range(5):
        c.px(fin, (rnd.randint(5, 10), rnd.randint(6, 8)))
    return c.img


def cod():
    return fish('#b8a47a', '#ddd2b6', '#8a7a58', 3)


def salmon():
    return fish('#b8473a', '#e7936e', '#7c2d25', 4)


def creeper():
    face = ["........", "........", ".XX..XX.", ".XX..XX.", "...XX...", "..XXXX..", "..XXXX..", "..X..X.."]
    rnd = random.Random(7)
    img = Image.new('RGBA', (16, 16))
    for y in range(16):
        for x in range(16):
            if face[y // 2][x // 2] == 'X':
                img.putpixel((x, y), hexc(rnd.choice(['#141414', '#202020', '#2b2b2b'])))
            else:
                img.putpixel((x, y), hexc(rnd.choice(['#5bb33f', '#4ea535', '#6cc24e', '#3f8a2c', '#8fd66d'])))
    return img


def slime():
    c = Canvas('#3b5a30')
    c.rect(1, 2, 14, 15, '#7ccf5c').rect(3, 4, 12, 13, '#5aa63f')
    c.px('#b8f0a0', (2, 3), (3, 3), (2, 4))
    c.rect(4, 6, 5, 7, '#234a1a').rect(10, 6, 11, 7, '#234a1a')
    c.px('#234a1a', (8, 11), (9, 11))
    return c.img


def witch():
    c = Canvas('#2b1f38')
    c.rect(6, 0, 9, 1, '#1e1426').rect(4, 2, 11, 3, '#1e1426').rect(1, 4, 14, 4, '#1e1426')
    c.rect(4, 3, 11, 3, '#4b8f2f')
    c.rect(3, 5, 12, 14, '#b58a6a')
    c.px('#6a2f8a', (5, 7), (10, 7)).px('#ffffff', (4, 7), (11, 7))
    c.rect(7, 7, 8, 12, '#9a6f52').px('#3a8a2a', (8, 10))
    c.rect(5, 13, 10, 13, '#7a5040')
    return c.img


def iron_golem():
    c = Canvas('#6f7f5f')
    c.rect(3, 1, 12, 14, '#c8c2b8').rect(3, 1, 12, 2, '#a9a397')
    c.rect(4, 5, 11, 5, '#8a8478')
    c.px('#b82020', (5, 6), (10, 6))
    c.rect(7, 7, 8, 12, '#a8a094')
    c.px('#4c8a2c', (3, 9), (3, 10), (4, 10), (12, 4), (12, 5), (11, 13))
    return c.img


def wolf():
    c = Canvas('#8ecdf0')
    c.rect(3, 1, 5, 3, '#9a9a9a').rect(10, 1, 12, 3, '#9a9a9a')
    c.rect(2, 3, 13, 13, '#d8d8d8')
    c.px('#111111', (5, 6), (10, 6))
    c.rect(5, 8, 10, 12, '#ececec').rect(7, 8, 8, 9, '#222222')
    c.rect(2, 14, 13, 15, '#c0262b')
    return c.img


def fox():
    c = Canvas('#2f5a3a')
    c.rect(2, 1, 4, 4, '#e3823b').rect(11, 1, 13, 4, '#e3823b')
    c.px('#2a1a10', (2, 1), (3, 1), (12, 1), (13, 1))
    c.rect(2, 4, 13, 13, '#e3823b')
    c.rect(2, 9, 5, 13, '#f4efe8').rect(10, 9, 13, 13, '#f4efe8').rect(6, 11, 9, 13, '#f4efe8')
    c.px('#111111', (5, 7), (10, 7)).rect(7, 10, 8, 10, '#111111')
    return c.img


def evoker():
    c = Canvas('#2a2140')
    c.rect(3, 1, 12, 11, '#8f8f8f')
    c.rect(4, 4, 11, 4, '#3a3a3a')
    c.px('#ffffff', (5, 5), (10, 5)).px('#2a5a2a', (5, 5), (10, 5))
    c.rect(7, 5, 8, 9, '#777777')
    c.rect(2, 12, 13, 15, '#1c1c1c').rect(7, 12, 8, 15, '#d8b03a')
    for x in (1, 4, 11, 14):
        c.px('#f2f2f2', (x, 13), (x, 14)).px('#c9c9c9', (x, 15))
    c.px('#b77be8', (1, 2), (14, 4), (2, 9), (13, 9))
    return c.img


def axolotl():
    return grid([
        "wwwwwwwwwwwwwwww", "wwwwwwwwwwwwwwww", "wgwwwwwwwwwwwwgw", "wggwwwwwwwwwwggw", "wgggppppppppgggw",
        "wwggppppppppggww", "wwwppppppppppwww", "wwwpkppppppkpwww", "wwwpkppppppkpwww", "wgwppppmmppppwgw",
        "wggppppppppppggw", "wgwPPPPPPPPPPwgw", "wwwwPPPPPPPPwwww", "wwwwwwwwwwwwwwww", "wwwvwwwwwwwwvwww",
        "wwwwwwwwwwwwwwww"],
        dict(w='#3aa9c9', v='#6fd0e8', p='#f2a7d0', P='#e07fb5', g='#c94f9a', k='#111111', m='#b0507f'))


def allay():
    c = Canvas('#1f3f73')
    c.rect(0, 6, 3, 10, '#e8f6ff').rect(12, 6, 15, 10, '#e8f6ff')
    c.rect(4, 2, 11, 13, '#6ec6f0').rect(5, 3, 10, 12, '#8fd7f6')
    c.rect(6, 9, 9, 11, '#d9fbff')
    c.px('#16365c', (6, 6), (9, 6))
    c.px('#ffffff', (2, 1), (13, 2), (1, 14), (14, 13))
    return c.img


def warden():
    return grid([
        "dddddddddddddddd", "dddddddddddddddd", "dcddddddddddddcd", "dccddddddddddccd", "ddcTttttttttTcdd",
        "dddTttttttttTddd", "dddTttttttttTddd", "dddTtCttttCtTddd", "dddTttttttttTddd", "dddTtttcctttTddd",
        "dddTttcCCcttTddd", "dddTtttcctttTddd", "dddTttttttttTddd", "ddTTttttttttTTdd", "dTTttttttttttTTd",
        "dTttttttttttttTd"],
        dict(d='#0b1a24', t='#123b4a', T='#1d5a6b', c='#2de0e8', C='#b8fbff'))


def elder_guardian():
    c = Canvas('#14394a')
    for i in range(3, 13, 3):
        c.px('#d88a3a', (i, 1), (i, 14), (1, i), (14, i))
    c.rect(2, 2, 13, 13, '#c9c3b0').rect(2, 2, 13, 3, '#ddd8c8')
    c.rect(5, 5, 10, 10, '#f2f2ee')
    c.rect(6, 6, 9, 9, '#6a3a8a').rect(7, 7, 8, 8, '#2a123a')
    c.px('#a48fb8', (6, 6))
    c.px('#9a9480', (3, 12), (12, 12), (12, 4))
    return c.img


def golden_apple():
    return grid([
        "eeeeeeeeeeeeeeee", "eeseeeeeeeeeeeee", "eeeeeeebeLLeeeee", "eeeeeeebLLeeesee", "eeeeyyyybyyyyeee",
        "eeeyyyyyyyyyyyee", "eeyylyyyyyyyyyye", "eeylyyyyyyyyyyye", "eeyyyyyyyyyyyyye", "eeyyyyyyyyyyyYye",
        "eeyyyyyyyyyyYYee", "eeeyyyyyyyyYYYee", "eeeeYyyyyyyYYeee", "esseeYYeeYYeeeee", "eeeeeeeeeeeeeese",
        "eeeeeeeeeeeeeeee"],
        dict(e='#3b1f5c', s='#ffd9ff', y='#f2c230', Y='#c9951c', l='#fff6b8', b='#6b4a1e', L='#4caf50'))


def unknown():
    """Placeholder for cards that have no art yet."""
    c = Canvas('#3a3a44')
    c.rect(5, 3, 10, 4, '#d0d0d0').rect(10, 5, 11, 7, '#d0d0d0').rect(7, 8, 9, 9, '#d0d0d0')
    c.rect(7, 10, 8, 10, '#d0d0d0').rect(7, 12, 8, 13, '#d0d0d0')
    c.rect(4, 5, 5, 6, '#d0d0d0')
    return c.img


ART = {name: fn for name, fn in globals().items() if callable(fn) and name not in (
    'hexc', 'grid', 'fish', 'unknown', 'Canvas', 'Image') and not name.startswith('_')}
