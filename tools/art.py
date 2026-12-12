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


# ---- Nether, End, Ocean: places and objects ----

def _scene(bg, ground=None, gy=11, seed=0):
    c = Canvas(bg)
    if ground:
        c.noise(0, gy, 15, 15, ground, seed)
    return c


def lava_lake():
    c = _scene('#3a1512', ['#e8611c', '#f28a22', '#d14a14'], 9, 2)
    c.rect(0, 7, 3, 9, '#5a2320').rect(12, 6, 15, 9, '#5a2320')
    c.px('#ffd25a', (5, 11), (9, 13), (12, 10), (7, 6), (8, 4))
    return c.img


def netherrack():
    c = Canvas('#3a1512')
    c.noise(0, 8, 15, 15, ['#6e2a2a', '#7d3331', '#5c2222'], 3)
    for x, h in ((1, 4), (2, 3), (3, 5), (10, 2), (11, 1), (12, 3), (13, 5)):
        c.rect(x, h, x, 8, '#6e2a2a')
    return c.img


def _flame(c, outer, inner, core):
    c.rect(5, 6, 10, 11, outer).rect(6, 3, 8, 6, outer).rect(9, 5, 10, 6, outer)
    c.px(outer, (7, 2), (4, 9), (11, 8), (11, 9))
    c.rect(6, 7, 9, 11, inner).px(inner, (7, 5), (7, 6))
    c.rect(7, 9, 8, 11, core)


def soul_fire():
    c = _scene('#14181f', ['#4a3b30', '#3d3028'], 12, 4)
    _flame(c, '#1c8fa0', '#46d6df', '#d8fdff')
    return c.img


def _fungus(bg, ground, stem, cap, spot, seed):
    c = _scene(bg, ground, 12, seed)
    c.rect(4, 6, 5, 11, stem).rect(3, 3, 7, 5, cap).rect(4, 2, 6, 2, cap)
    c.rect(11, 8, 11, 11, stem).rect(9, 6, 13, 7, cap).rect(10, 5, 12, 5, cap)
    c.px(spot, (4, 4), (6, 3), (10, 6), (12, 7))
    return c.img


def crimson_forest():
    return _fungus('#4a1018', ['#7a1f24', '#8c272b'], '#c98a78', '#b3202a', '#ff9a4a', 5)


def warped_forest():
    return _fungus('#10272b', ['#17635e', '#1d746c'], '#8a6a8a', '#1fa39a', '#ffb060', 6)


def glowstone_cluster():
    c = Canvas('#2a1010')
    c.rect(0, 0, 15, 2, '#5c2222')
    c.noise(3, 3, 12, 6, ['#ffd66b', '#e8a93a', '#fff0a8'], 7)
    c.noise(5, 7, 10, 9, ['#ffd66b', '#e8a93a', '#fff0a8'], 8)
    c.noise(7, 10, 8, 11, ['#ffd66b', '#e8a93a'], 9)
    return c.img


def gold_hoard():
    c = Canvas('#2a1a14')
    for x, y in ((2, 11), (7, 11), (11, 12), (4, 8), (9, 8), (6, 5)):
        c.rect(x, y, x + 3, y + 2, '#e8ad26').rect(x, y, x + 3, y, '#fff0a0').rect(x + 3, y + 1, x + 3, y + 2, '#b37d12')
    c.px('#ffffff', (3, 4), (13, 6))
    return c.img


def basalt_pillars():
    c = _scene('#5a2a22', ['#3c3a40', '#46444b'], 13, 10)
    for x, top in ((1, 5), (6, 2), (11, 7)):
        c.rect(x, top, x + 3, 13, '#55525c').rect(x, top, x + 3, top, '#8a8794').rect(x + 2, top + 1, x + 2, 13, '#3c3a40')
    return c.img


def nether_portal():
    c = Canvas('#3a1512')
    c.rect(3, 1, 12, 14, '#1c1030')
    c.noise(5, 3, 10, 12, ['#7b2fd0', '#9a4ae8', '#5c1fa8', '#c48aff'], 11)
    return c.img


def fortress():
    c = _scene('#2a0d0d', ['#d14a14', '#e8611c'], 13, 12)
    c.rect(0, 6, 15, 8, '#4a1f26')
    for x in (1, 7, 13):
        c.rect(x, 8, x + 1, 13, '#3a171d')
    for x in range(0, 16, 3):
        c.rect(x, 5, x + 1, 5, '#4a1f26')
    c.rect(5, 2, 10, 6, '#4a1f26').px('#ffb040', (7, 4), (8, 4), (3, 7), (12, 7))
    return c.img


def ancient_debris():
    c = Canvas('#3a1512')
    c.rect(2, 3, 13, 13, '#5e4238').rect(2, 3, 13, 5, '#7a594c')
    c.rect(4, 7, 11, 11, '#3f2c26').rect(6, 8, 9, 10, '#7a594c').rect(7, 9, 8, 9, '#3f2c26')
    c.px('#d9a070', (3, 4), (12, 4), (8, 3), (3, 12), (12, 12))
    return c.img


def _star(c, x, y, color, light):
    c.rect(x - 1, y - 1, x + 1, y + 1, color)
    for d in range(2, 6):
        c.px(color if d < 4 else light, (x - d, y), (x + d, y), (x, y - d), (x, y + d))
    c.px(light, (x, y), (x - 2, y - 2), (x + 2, y - 2), (x - 2, y + 2), (x + 2, y + 2))


def nether_star():
    c = Canvas('#1a0f24')
    _star(c, 7, 8, '#dfe8ff', '#8fa8e8')
    c.px('#ffffff', (2, 3), (13, 2), (14, 12), (1, 13))
    return c.img


def _void_sky(seed):
    c = Canvas('#140c22')
    rnd = random.Random(seed)
    for _ in range(14):
        c.px(rnd.choice(['#ffffff', '#b98cff', '#6a4a9a']), (rnd.randrange(16), rnd.randrange(16)))
    return c


def end_stone():
    c = _void_sky(13)
    c.noise(3, 9, 12, 10, ['#e6e8a8', '#d4d690'], 14)
    c.noise(4, 11, 11, 12, ['#c2c47e', '#b4b672'], 15)
    c.noise(6, 13, 9, 14, ['#a2a466'], 16)
    return c.img


def chorus_plant():
    c = _void_sky(17)
    c.rect(7, 6, 8, 15, '#7a4a7a').rect(3, 8, 6, 9, '#7a4a7a').rect(3, 5, 4, 8, '#7a4a7a')
    c.rect(9, 10, 12, 11, '#7a4a7a').rect(11, 7, 12, 10, '#7a4a7a')
    for x, y in ((6, 3), (2, 3), (10, 5)):
        c.rect(x, y, x + 3, y + 2, '#b98ab9').rect(x + 1, y, x + 2, y, '#e8c8e8')
    return c.img


def _orb(c, ring, fill, core):
    c.rect(5, 3, 10, 12, ring).rect(3, 5, 12, 10, ring).rect(4, 4, 11, 11, ring)
    c.rect(5, 5, 10, 10, fill).rect(7, 6, 8, 9, core)


def ender_pearl():
    c = _void_sky(18)
    _orb(c, '#0b4a44', '#1f8c7c', '#061f1c')
    c.px('#a8f0e0', (5, 5), (6, 5), (5, 6))
    return c.img


def purpur_tower():
    c = _void_sky(19)
    c.rect(4, 6, 11, 15, '#a97ba9').rect(3, 4, 12, 6, '#c49ac4').rect(5, 2, 10, 3, '#a97ba9')
    c.px('#f6e8a0', (7, 8), (8, 8), (7, 12), (8, 12))
    for y in (10, 14):
        c.rect(4, y, 11, y, '#8a5f8a')
    return c.img


def eye_of_ender():
    c = _void_sky(20)
    _orb(c, '#1d5c34', '#5fd07a', '#0a2414')
    c.px('#e8ffd8', (5, 5), (6, 5))
    return c.img


def end_rod():
    c = _void_sky(21)
    c.rect(5, 13, 10, 14, '#8a7a9a').rect(7, 3, 8, 12, '#ffffff')
    c.rect(6, 3, 6, 12, '#d8c8ff').rect(9, 3, 9, 12, '#d8c8ff')
    c.px('#ffffff', (4, 4), (11, 6), (3, 9), (12, 11))
    return c.img


def shulker_box():
    c = _void_sky(22)
    c.rect(3, 4, 12, 13, '#8e5f8e').rect(3, 4, 12, 6, '#b084b0').rect(3, 9, 12, 9, '#4a2f4a')
    c.rect(6, 8, 9, 10, '#d8c060')
    return c.img


def end_crystal():
    c = _void_sky(23)
    c.rect(4, 13, 11, 14, '#55525c')
    for i in range(5):
        c.rect(7 - i, 2 + i, 8 + i, 2 + i, '#ff8ad8')
        c.rect(7 - i, 11 - i, 8 + i, 11 - i, '#c85aa8')
    c.rect(6, 5, 9, 8, '#ffd8f4')
    return c.img


def end_gateway():
    c = _void_sky(24)
    c.rect(4, 2, 11, 13, '#0a0612')
    c.noise(5, 4, 10, 11, ['#0a0612', '#0a0612', '#2fd6c0', '#8a4ae8'], 25)
    c.rect(3, 1, 12, 2, '#3a3a44').rect(3, 13, 12, 14, '#3a3a44')
    return c.img


def elytra():
    c = _void_sky(26)
    for i in range(7):
        c.rect(1 + i // 2, 3 + i, 6 - i // 4, 3 + i, '#8a8aa8')
        c.rect(9 + i // 4, 3 + i, 14 - i // 2, 3 + i, '#8a8aa8')
    c.rect(2, 3, 6, 3, '#d0d0e8').rect(9, 3, 13, 3, '#d0d0e8')
    c.rect(7, 4, 8, 7, '#4a4a60')
    return c.img


def dragon_egg():
    c = _void_sky(27)
    c.rect(3, 13, 12, 14, '#d4d690')
    for y, x0, x1 in ((2, 7, 8), (3, 6, 9), (4, 5, 10), (5, 5, 10), (6, 4, 11), (7, 4, 11),
                      (8, 3, 12), (9, 3, 12), (10, 3, 12), (11, 4, 11), (12, 5, 10)):
        c.rect(x0, y, x1, y, '#1c1026')
    c.px('#9a4ae8', (7, 4), (5, 8), (10, 7), (8, 10), (6, 11), (11, 10))
    return c.img


def the_void():
    c = Canvas('#000000')
    for r, color in ((6, '#2a0a44'), (4, '#5c1fa8'), (2, '#000000')):
        c.rect(8 - r, 8 - r // 2, 7 + r, 7 + r // 2, color).rect(8 - r // 2, 8 - r, 7 + r // 2, 7 + r, color)
    c.px('#ffffff', (1, 2), (14, 3), (2, 13), (13, 14), (7, 1))
    c.px('#ff4a6a', (6, 7), (9, 7))
    return c.img


def _sea(seed, sand=True):
    c = Canvas('#1d5f8a')
    c.rect(0, 0, 15, 2, '#2f7fab')
    c.px('#bfe8ff', (2, 3), (12, 2), (13, 7), (3, 8))
    if sand:
        c.noise(0, 12, 15, 15, ['#d8c890', '#cbb980'], seed)
    return c


def seashell():
    c = _sea(30)
    for y, x0, x1 in ((5, 6, 9), (6, 4, 11), (7, 3, 12), (8, 3, 12), (9, 4, 11), (10, 5, 10), (11, 6, 9), (12, 7, 8)):
        c.rect(x0, y, x1, y, '#f2b8a0')
    for x in (5, 7, 8, 10):
        c.rect(x, 6, x, 10, '#d8907a')
    return c.img


def kelp():
    c = _sea(31)
    for x in (2, 7, 12):
        for y in range(3 + x % 3, 13):
            c.px('#3f9a3a', (x + y % 2, y))
            c.px('#5fc050', (x + 1 - 2 * (y % 2), y) if y % 3 == 0 else (x + y % 2, y))
    return c.img


def coral():
    c = _sea(32)
    for x, color in ((2, '#e8507a'), (7, '#f0a030'), (12, '#9a5ae0')):
        c.rect(x, 7, x + 1, 12, color).px(color, (x - 1, 8), (x - 1, 6), (x + 2, 9), (x + 2, 7), (x, 6))
    return c.img


def anchor():
    c = _sea(33)
    c.rect(7, 2, 8, 12, '#8a6a5a').rect(5, 5, 10, 5, '#8a6a5a').rect(6, 2, 9, 3, '#a8826a')
    c.rect(3, 9, 4, 11, '#8a6a5a').rect(11, 9, 12, 11, '#8a6a5a').rect(4, 11, 11, 12, '#8a6a5a')
    return c.img


def message_bottle():
    c = _sea(34)
    c.rect(7, 3, 8, 4, '#8a5a2a').rect(7, 5, 8, 6, '#9fd8c8').rect(5, 7, 10, 13, '#9fd8c8')
    c.rect(6, 9, 9, 11, '#f0e4c0').rect(6, 10, 9, 10, '#c0b090').px('#ffffff', (6, 7), (6, 8))
    return c.img


def sand_castle():
    c = Canvas('#8fd0ee')
    c.noise(0, 12, 15, 15, ['#d8c890', '#cbb980'], 35)
    c.rect(3, 7, 12, 12, '#e8d49a')
    for x in (2, 7, 11):
        c.rect(x, 5, x + 2, 8, '#e8d49a').px('#e8d49a', (x, 4), (x + 2, 4))
    c.rect(7, 10, 8, 12, '#8a7648').rect(8, 1, 10, 2, '#d0262b').rect(7, 1, 7, 4, '#5a4020')
    return c.img


def pearl():
    c = _sea(36)
    c.rect(3, 9, 12, 11, '#8a7aa0').rect(4, 12, 11, 12, '#6a5a80')
    c.rect(6, 5, 9, 9, '#f4f0ff').rect(5, 6, 10, 8, '#f4f0ff').px('#ffffff', (6, 6)).px('#c0b8d8', (9, 8), (8, 9))
    return c.img


def lighthouse():
    c = Canvas('#1a2748')
    c.rect(0, 12, 15, 15, '#1d5f8a').rect(4, 11, 11, 13, '#55525c')
    for y in range(4, 11):
        c.rect(6, y, 9, y, '#e8e8e8' if (y // 2) % 2 else '#d0262b')
    c.rect(6, 2, 9, 3, '#ffe070').rect(6, 1, 9, 1, '#3a3a44')
    c.px('#ffe070', (4, 2), (3, 2), (2, 1), (11, 2), (12, 2), (13, 3))
    return c.img


def treasure_map():
    c = Canvas('#5a4632')
    c.rect(2, 2, 13, 13, '#e8d8a8').rect(2, 2, 13, 2, '#f4ead0').rect(2, 13, 13, 13, '#c4b488')
    c.px('#5a4020', (4, 11), (5, 10), (6, 10), (7, 9), (7, 8), (8, 7), (9, 7))
    c.px('#d0262b', (10, 4), (12, 4), (11, 5), (10, 6), (12, 6))
    c.rect(4, 4, 6, 5, '#7aa860')
    return c.img


def shipwreck():
    c = _sea(37)
    c.rect(3, 9, 13, 11, '#6a4628').rect(4, 12, 12, 12, '#4a3018').rect(12, 7, 13, 9, '#6a4628')
    c.rect(7, 2, 7, 9, '#4a3018').rect(8, 3, 11, 6, '#c8c0a8').px('#1d5f8a', (10, 5), (11, 4), (9, 6))
    return c.img


def sunken_chest():
    c = _sea(38)
    c.rect(3, 6, 12, 12, '#8a5a2a').rect(3, 6, 12, 8, '#a87038').rect(3, 9, 12, 9, '#3a2410')
    c.rect(7, 8, 8, 10, '#ffd25a').px('#ffd25a', (4, 13), (11, 13), (13, 12), (2, 12))
    c.rect(4, 5, 11, 5, '#ffd25a')
    return c.img


def trident():
    c = _sea(39, sand=False)
    c.rect(7, 4, 8, 15, '#2f9a90').rect(3, 6, 12, 7, '#5fd0c0')
    c.rect(3, 2, 4, 6, '#5fd0c0').rect(11, 2, 12, 6, '#5fd0c0').rect(7, 1, 8, 6, '#8ff0e0')
    return c.img


def the_glitch():
    c = Canvas('#05050a')
    rnd = random.Random(666)
    for y in range(16):
        x = 0
        while x < 16:
            w = rnd.randrange(1, 5)
            color = rnd.choice(['#05050a'] * 5 + ['#ff00c8', '#00f0ff', '#39ff14', '#ffffff'])
            c.rect(x, y, x + w - 1, y, color)
            x += w
    c.rect(4, 4, 11, 11, '#05050a')
    c.rect(6, 6, 9, 7, '#ffffff').rect(8, 8, 9, 8, '#ffffff').rect(7, 9, 8, 9, '#ffffff').rect(7, 11, 8, 11, '#ff00c8')
    return c.img


ART = {name: fn for name, fn in globals().items() if callable(fn) and name not in (
    'hexc', 'grid', 'fish', 'unknown', 'Canvas', 'Image') and not name.startswith('_')}
