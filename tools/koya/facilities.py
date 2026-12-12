"""Station facilities of the Koya / Semboku world: roofs, name boards, footbridges, concourses, lifts, buildings.

Everything is placed in a frame (s along the line, r to the right) at heights h above the rail block (h=0 is the rail
block, platform surface blocks are h=1, the platform walking level is h=2). Facilities follow the station articles of
ja.wikipedia (structure, exits, lifts, toilets, shops); sizes are 1 m = 1 block.
"""
import math

Y = -49

FACING = {(1, 0): 'east', (-1, 0): 'west', (0, 1): 'south', (0, -1): 'north'}
SIGN_ROT = {(0, 1): 0, (-1, 0): 4, (0, -1): 8, (1, 0): 12}   # direction the sign text faces


def vec_name(v):
    return FACING[(round(v[0]), round(v[1]))]


class Fx:
    def __init__(self, w, frame, y=Y):
        self.w, self.f, self.y = w, frame, y

    # --- primitives ---------------------------------------------------------------------------------------------
    def box(self, s0, s1, r0, r1, h0, h1, state):
        (xa, za), (xb, zb) = self.f.xz(s0, r0), self.f.xz(s1, r1)
        self.w.ops.append(['fill', min(xa, xb), self.y + min(h0, h1), min(za, zb), max(xa, xb), self.y + max(h0, h1), max(za, zb), state])

    def at(self, s, r, h, state):
        x, z = self.f.xz(s, r)
        self.w.ops.append(['set', x, self.y + h, z, state])

    def sign(self, s, r, h, facing_vec, lines, wall=False):
        x, z = self.f.xz(s, r)
        self.w.ops.append(['sign', x, self.y + h, z, SIGN_ROT[(round(facing_vec[0]), round(facing_vec[1]))], list(lines)])

    def wall_sign(self, s, r, h, facing_vec, lines):
        """A wall sign on the block behind (s, r); facing_vec points away from the wall."""
        x, z = self.f.xz(s, r)
        self.w.ops.append(['wallsign', x, self.y + h, z, vec_name(facing_vec), list(lines)])

    def lat(self, sign=1):
        """World vector of +r (to the right) times sign."""
        return (-self.f.uz * sign, self.f.ux * sign)

    def lon(self, sign=1):
        return (self.f.ux * sign, self.f.uz * sign)

    def stair(self, s, r, h, ascend, state='minecraft:stone_brick_stairs', half='bottom'):
        self.at(s, r, h, f'{state}[facing={vec_name(ascend)},half={half}]')

    def slab(self, s0, s1, r0, r1, h, state='minecraft:smooth_stone_slab', kind='bottom'):
        self.box(s0, s1, r0, r1, h, h, f'{state}[type={kind}]')


# ---------------------------------------------------------------------------------------------------------------
# Platform equipment
# ---------------------------------------------------------------------------------------------------------------

def roof(fx, s0, s1, r0, r1, h=7, posts_every=6, post_rows=None):
    """Platform roof: slabs at height h on wall posts."""
    lo, hi = min(r0, r1), max(r0, r1)
    fx.slab(s0, s1, lo, hi, h)
    rows = post_rows if post_rows is not None else ([lo, hi] if hi - lo < 6 else [lo, (lo + hi) // 2, hi])
    s = s0
    while s <= s1:
        for r in rows:
            fx.box(s, s, r, r, 2, h - 1, 'minecraft:stone_brick_wall')
        s += posts_every
    for s in range(s0 + 3, s1, 8):
        fx.at(s, (lo + hi) // 2, h - 1, 'minecraft:sea_lantern')


def bench(fx, s, r, face):
    fx.stair(s, r, 2, face, 'minecraft:spruce_stairs')


def vending(fx, s, r, face, colour='red'):
    """Vending machine: two blocks of coloured concrete with a glass front."""
    fx.at(s, r, 2, f'minecraft:{colour}_concrete')
    fx.at(s, r, 3, f'minecraft:{colour}_concrete')
    x, z = fx.f.xz(s, r)
    fx.w.ops.append(['wallsign', x + round(face[0]), fx.y + 3, z + round(face[1]), vec_name(face), ['自動販売機', 'Vending', '', '']])


def name_board(fx, s, r, meta, face, left, right, left_dir='', right_dir=''):
    """駅名標: station number, kanji, hiragana, English and the neighbouring stations, on a post, text facing `face`."""
    fx.at(s, r, 2, 'minecraft:stone_brick_wall')
    fx.sign(s, r, 3, face, [f"{meta['id']} {meta['name']}", meta['kana'], meta['en'], f"{left_dir}{left} / {right}{right_dir}"])


def tactile_edges(fx, s0, s1, edges):
    for r in edges:
        fx.box(s0, s1, r, r, 1, 1, 'minecraft:yellow_concrete')


def stairs_to(fx, s_edge, asc, r0, r1, n=9, start_h=2):
    """Straight stair (2 wide or more) ascending towards the bridge edge s_edge; asc = +1 / -1 along s."""
    lon = fx.lon(asc)
    for i in range(n):
        s = s_edge - asc * (n - i)
        for r in range(min(r0, r1), max(r0, r1) + 1):
            fx.stair(s, r, start_h + i, lon)
            if i:
                fx.box(s, s, r, r, start_h, start_h + i - 1, 'minecraft:stone_bricks') if False else None
        # side rails
        for r in (min(r0, r1) - 1, max(r0, r1) + 1):
            fx.at(s, r, start_h + i + 1, 'minecraft:iron_bars')
            if i > 0:
                fx.at(s, r, start_h + i, 'minecraft:stone_brick_wall')


def lift(fx, s, r, top_h, label='EV', side=(0, 1)):
    """A glass lift shaft 2x2 from the platform to the concourse level (a landing, the cabin is decoration)."""
    fx.box(s, s + 1, r, r + 1, 2, top_h + 3, 'minecraft:glass')
    fx.box(s, s + 1, r, r + 1, 2, top_h + 2, 'minecraft:air')
    fx.box(s, s + 1, r, r + 1, 1, 1, 'minecraft:iron_block')
    fx.box(s, s + 1, r, r + 1, top_h + 4, top_h + 4, 'minecraft:iron_block')
    fx.at(s, r, 2, 'minecraft:iron_door[half=lower,facing=%s]' % vec_name(fx.lon(-1)))
    fx.at(s, r, 3, 'minecraft:iron_door[half=upper,facing=%s]' % vec_name(fx.lon(-1)))
    x, z = fx.f.xz(s, r)
    fx.w.ops.append(['sign', x, fx.y + 4, z, 0, [label, 'エレベーター', 'Lift', '']])


# ---------------------------------------------------------------------------------------------------------------
# Bridges and concourses
# ---------------------------------------------------------------------------------------------------------------

DECK = 10      # deck block height; walking surface at DECK + 1


def footbridge(fx, s0, s1, r_lo, r_hi, roofed=True):
    """Enclosed footbridge over all tracks between r_lo and r_hi, s0..s1."""
    fx.box(s0, s1, r_lo, r_hi, DECK, DECK, 'minecraft:smooth_stone')
    for s in (s0, s1):
        fx.box(s, s, r_lo, r_hi, DECK + 1, DECK + 3, 'minecraft:glass_pane')
    for r in (r_lo, r_hi):
        fx.box(s0, s1, r, r, DECK + 1, DECK + 3, 'minecraft:glass_pane')
    # open the bridge ends
    for r in range(r_lo + 1, r_hi):
        pass
    if roofed:
        fx.box(s0, s1, r_lo, r_hi, DECK + 4, DECK + 4, 'minecraft:smooth_stone_slab[type=bottom]')
    # frame
    for s in (s0, s1):
        for r in (r_lo, r_hi):
            fx.box(s, s, r, r, DECK + 1, DECK + 3, 'minecraft:quartz_pillar')
    fx.box(s0, s1, r_lo, r_hi, DECK + 1, DECK + 1, 'minecraft:air') if False else None
    return


def concourse(fx, s0, s1, r_lo, r_hi, label, gates_at=(), machines=True):
    """A closed concourse hall at the bridge level (橋上駅舎) with gates, ticket machines and a shop."""
    fx.box(s0, s1, r_lo, r_hi, DECK, DECK, 'minecraft:smooth_stone')
    fx.box(s0, s1, r_lo, r_hi, DECK + 1, DECK + 4, 'minecraft:air')
    for r in (r_lo, r_hi):
        fx.box(s0, s1, r, r, DECK + 1, DECK + 4, 'minecraft:white_concrete')
        fx.box(s0, s1, r, r, DECK + 2, DECK + 3, 'minecraft:glass_pane')
    for s in (s0, s1):
        fx.box(s, s, r_lo, r_hi, DECK + 1, DECK + 4, 'minecraft:white_concrete')
        fx.box(s, s, r_lo + 1, r_hi - 1, DECK + 2, DECK + 3, 'minecraft:glass_pane')
    fx.box(s0, s1, r_lo, r_hi, DECK + 5, DECK + 5, 'minecraft:smooth_stone_slab[type=bottom]')
    fx.box(s0 + 1, s1 - 1, (r_lo + r_hi) // 2, (r_lo + r_hi) // 2, DECK + 4, DECK + 4, 'minecraft:sea_lantern')
    # openings through the end walls (stairs / bridge)
    mid = (s0 + s1) // 2
    for r in range(r_lo + 2, r_hi - 1):
        pass
    fx.wall_sign(mid, r_lo + 1, DECK + 3, fx.lat(1), [label, '', '', ''])


def gate_line(fx, s, r_lo, r_hi, h=DECK + 1, n=3, opening='west'):
    """Ticket gates: iron bar partition with `n` fence-gate lanes of one block, and ticket machines in front."""
    mid = (r_lo + r_hi) // 2
    fx.box(s, s, r_lo, r_hi, h, h + 1, 'minecraft:iron_bars')
    start = mid - n
    for k in range(n):
        r = start + 2 * k + 1
        fx.box(s, s, r, r, h, h + 1, 'minecraft:air')
        fx.at(s, r, h, 'minecraft:oak_fence_gate[facing=%s,open=false]' % vec_name(fx.lon(1)))
    fx.wall_sign(s, mid, h + 2, fx.lon(-1), ['改札口', 'Ticket Gate', '', ''])


def ticket_machine(fx, s, r, face, h=DECK + 1):
    fx.at(s, r, h, 'minecraft:blast_furnace[facing=%s]' % vec_name(face))
    fx.at(s, r, h + 1, 'minecraft:blue_concrete')
    x, z = fx.f.xz(s, r)
    fx.w.ops.append(['wallsign', x + round(face[0]), fx.y + h + 1, z + round(face[1]), vec_name(face), ['自動券売機', 'Ticket', '', '']])


def small_building(fx, s0, s1, r0, r1, h=0, floor='minecraft:smooth_stone', wall='minecraft:white_concrete', height=4,
                   door_side=None, label=('', '', '', ''), roof_block='minecraft:smooth_stone'):
    """A small room: floor, walls, roof, one opening (door side 'lat-' etc. given as world direction), a sign."""
    lo_r, hi_r = min(r0, r1), max(r0, r1)
    fx.box(s0, s1, lo_r, hi_r, h, h, floor)
    fx.box(s0, s1, lo_r, hi_r, h + 1, h + height, 'minecraft:air')
    for r in (lo_r, hi_r):
        fx.box(s0, s1, r, r, h + 1, h + height, wall)
    for s in (s0, s1):
        fx.box(s, s, lo_r, hi_r, h + 1, h + height, wall)
    fx.box(s0, s1, lo_r, hi_r, h + height + 1, h + height + 1, roof_block)
    # windows
    for s in range(s0 + 1, s1, 2):
        for r in (lo_r, hi_r):
            fx.at(s, r, h + 2, 'minecraft:glass_pane')
    return


def door(fx, s, r, h, facing_vec):
    d = vec_name(facing_vec)
    fx.at(s, r, h + 1, f'minecraft:iron_door[half=lower,facing={d}]')
    fx.at(s, r, h + 2, f'minecraft:iron_door[half=upper,facing={d}]')


# ---------------------------------------------------------------------------------------------------------------
# Station assembly
# ---------------------------------------------------------------------------------------------------------------

def platform_gear(fx, meta, M, plats, left, right, roof_s=(0, 13), board_s=(6, 12), waiting=True, vend=True):
    """Roof, name boards, benches and a vending machine on every platform; plats = [(r_lo, r_hi, face_vec_to_track)]."""
    for k, (r_lo, r_hi, toward) in enumerate(plats):
        roof(fx, M + roof_s[0], M + roof_s[1], r_lo, r_hi)
        mid = (r_lo + r_hi) // 2
        for s in board_s:
            name_board(fx, M + s if k % 2 == 0 else M - s + roof_s[1] - 6, mid, meta, toward, left, right)
        if r_hi - r_lo >= 6:
            # island: boards also on the other edge
            name_board(fx, M + board_s[0] + 4, mid, meta, tuple(-c for c in toward), left, right)
        for s in (roof_s[0] + 2, roof_s[1] - 2):
            bench(fx, M + s, mid, fx.lon(1))
        if vend:
            vending(fx, M + roof_s[1] - 1, r_lo if toward[0] + toward[1] < 0 else r_hi, toward)


def exit_stairs(fx, s0, s1, r_end, outward, deck_h=DECK):
    """Stairs from the concourse level down to the street beyond the tracks, `outward` = +1 / -1 along r."""
    lat = fx.lat(-outward)           # ascending towards the concourse = against the outward direction
    for i in range(deck_h - 1):
        r = r_end + outward * (1 + i)
        for s in range(s0, s1 + 1):
            fx.stair(s, r, deck_h - 1 - i + 0, lat)
        for s in (s0 - 1, s1 + 1):
            fx.at(s, r, deck_h - i, 'minecraft:iron_bars')


def concourse_station(fx, meta, M, plats, r_lo, r_hi, left, right, extras, lifts=True, roof_s=(0, 13)):
    """橋上駅舎: a concourse over all tracks at the north end of the platforms, stairs and lifts to every platform."""
    s0, s1 = M - 18, M - 10
    concourse(fx, s0, s1, r_lo, r_hi, f"{meta['name']}駅")
    mid = (r_lo + r_hi) // 2
    gate_line(fx, s0 + 3, r_lo + 2, r_hi - 2, n=2)
    for k in range(3):
        ticket_machine(fx, s0 + 1, mid - 3 + k * 3, fx.lon(1))
    for (p_lo, p_hi, toward) in plats:
        w2 = 1 if p_hi - p_lo < 4 else 2
        # doorway through the end wall where the platform stairs arrive, floor stays
        fx.box(s1, s1, p_lo, p_lo + w2 - 1, DECK + 1, DECK + 3, 'minecraft:air')
        stairs_to(fx, s1, -1, p_lo, p_lo + w2 - 1)
        if lifts:
            lift(fx, M - 15, p_hi - 1, DECK)
            fx.box(M - 15, M - 14, p_hi - 1, p_hi, DECK, DECK, 'minecraft:air')
    # exits to the street on both sides: doorways through the side walls, stairs beyond the outer masts
    for r_end, out in ((r_lo, -1), (r_hi, +1)):
        fx.box(s0 + 2, s0 + 4, r_end, r_end, DECK + 1, DECK + 3, 'minecraft:air')
        exit_stairs(fx, s0 + 2, s0 + 4, r_end, out)
    fx.wall_sign(s0 + 5, r_lo + 1, DECK + 3, fx.lat(1), ['出口 Exit', '', '', ''])


def house(fx, s, r, face_r, label, kanji, en, gates=True):
    """Ground level station house beside a platform end: gate, ticket machine, office sign."""
    r0, r1 = (r, r + 4 * face_r)
    small_building(fx, s, s + 5, min(r0, r1), max(r0, r1), h=0, floor='minecraft:smooth_stone', wall='minecraft:white_concrete', height=4)
    door(fx, s + 1, r + face_r * 4 if False else (r1 if face_r > 0 else r0), 0, fx.lat(face_r))
    ticket_machine(fx, s + 2, r + face_r, fx.lat(-face_r) if False else fx.lon(-1), h=1)
    fx.wall_sign(s, r + face_r, 3, fx.lon(-1), [kanji, label, en, ''])


def ramp(fx, s_end, direction, r0, r1):
    """Two steps from the platform walking level down to the ground beyond s_end (direction +1 / -1 along s)."""
    for r in range(min(r0, r1), max(r0, r1) + 1):
        fx.stair(s_end + direction * 1, r, 1, fx.lon(-direction))
        fx.stair(s_end + direction * 2, r, 0, fx.lon(-direction))
        fx.box(s_end + direction * 1, s_end + direction * 1, r, r, 0, 0, 'minecraft:smooth_stone')


def station_house(fx, M, plat, side, south=True, kanji='', en='', gate_label='改札口'):
    """Ground level station house (駅舎) outside the platform end with its gate, ticket machine and office."""
    r_lo, r_hi = plat[0], plat[1]
    s_edge = M + 14 if south else M - 15
    d = 1 if south else -1
    ramp(fx, s_edge, d, r_lo, r_hi)
    s0 = s_edge + d * 3
    sa, sb = (s0, s0 + d * 6) if d > 0 else (s0 - 6, s0)
    small_building(fx, sa, sb, r_lo - 1, r_hi + 1, h=0, height=4)
    # opening towards the ramp
    sd = s0 if d > 0 else s0
    fx.box(sd, sd, (r_lo + r_hi) // 2, (r_lo + r_hi) // 2 + 1, 1, 2, 'minecraft:air')
    fx.box(sd, sd, (r_lo + r_hi) // 2, (r_lo + r_hi) // 2 + 1, 0, 0, 'minecraft:smooth_stone')
    inner = sa + 1 if d > 0 else sb - 1
    ticket_machine(fx, inner + d * 2, r_lo, fx.lon(-d), h=1)
    fx.wall_sign(inner + d * 4 if False else (sb if d > 0 else sa), (r_lo + r_hi) // 2, 3, fx.lon(-d), [kanji + '駅', gate_label, en + ' Station', ''])
    fx.box(sd + d * 2, sd + d * 2, r_lo, r_hi, 1, 2, 'minecraft:iron_bars')
    fx.box(sd + d * 2, sd + d * 2, (r_lo + r_hi) // 2, (r_lo + r_hi) // 2, 1, 2, 'minecraft:air')
    fx.at(sd + d * 2, (r_lo + r_hi) // 2, 1, 'minecraft:oak_fence_gate[facing=%s,open=false]' % vec_name(fx.lon(1)))
    fx.wall_sign(sd + d * 2, r_lo, 3, fx.lon(-d), ['駅事務所', 'Station Office', '', ''])


def footbridge_station(fx, meta, M, plats, r_lo, r_hi, s_bridge, lifts=True, label='跨線橋'):
    """Footbridge over the tracks with stairs on every platform and optional lifts; stairs arrive at the deck row s_bridge."""
    s0, s1 = s_bridge, s_bridge + 3
    footbridge(fx, s0, s1, r_lo, r_hi)
    for (p_lo, p_hi, toward) in plats:
        w2 = 1 if p_hi - p_lo < 4 else 2
        fx.box(s0, s0, p_lo, p_lo + w2 - 1, DECK + 1, DECK + 3, 'minecraft:air')
        stairs_to(fx, s0, 1, p_lo, p_lo + w2 - 1)
        if lifts:
            lift(fx, s0 + 1, p_hi - 1, DECK)
            fx.box(s0 + 1, s0 + 2, p_hi - 1, p_hi, DECK, DECK, 'minecraft:air')
    fx.wall_sign(s0 + 1, r_lo + 1, DECK + 3, fx.lat(1), [label, 'Footbridge', '', ''])


def underpass(fx, M, r_lo, r_hi, s):
    """初芝 style underpass: stairs down on both platforms and a lit tunnel below the tracks."""
    d0 = -5
    fx.box(s, s + 2, r_lo, r_hi, d0, d0 + 3, 'minecraft:air')
    fx.box(s - 1, s + 3, r_lo - 1, r_hi + 1, d0 - 1, d0 - 1, 'minecraft:stone_bricks')
    fx.box(s - 1, s - 1, r_lo - 1, r_hi + 1, d0, d0 + 4, 'minecraft:stone_bricks')
    fx.box(s + 3, s + 3, r_lo - 1, r_hi + 1, d0, d0 + 4, 'minecraft:stone_bricks')
    fx.box(s - 1, s + 3, r_lo - 1, r_hi + 1, d0 + 4, d0 + 4, 'minecraft:stone_bricks')
    for r in (r_lo + 3, (r_lo + r_hi) // 2, r_hi - 3):
        fx.at(s + 1, r, d0 + 3, 'minecraft:sea_lantern')


def apply(w, W):
    """Place the facilities of every station. W = list of dict(meta, M, frame, kind, left, right)."""
    BRIDGE = {'三国ヶ丘', '中百舌鳥', '白鷺', '北野田', '狭山', '金剛', '千代田', '河内長野', '深井', '泉ケ丘', '栂・美木多', '光明池', '和泉中央'}
    HOUSE_BOTH_SOUTH = {'百舌鳥八幡', '大阪狭山市'}
    for rec in W:
        meta, M, frame, kind, left, right = rec['meta'], rec['M'], rec['frame'], rec['kind'], rec['left'], rec['right']
        fx = Fx(w, frame)
        name = meta['name']
        if kind == 'side2':
            plats = [(-8, -5, fx.lat(1)), (5, 8, fx.lat(-1))]
            r_lo, r_hi = -11, 11
        elif kind == 'island4':
            plats = [(-12, -5, fx.lat(1)), (5, 12, fx.lat(-1))]
            r_lo, r_hi = -22, 22
        else:
            plats = [(-4, 3, fx.lat(1))]
            r_lo, r_hi = -13, 12
        rec['plats'] = plats
        roof_s = (-5, 5) if name == '堺東' else (0, 13) if name in BRIDGE else (-8, 8) if name in ('萩原天神', '滝谷') else (0, 13)
        platform_gear(fx, meta, M, plats, left, right, roof_s=roof_s, board_s=(3, 5) if name == '堺東' else (6, 12))
        if name in BRIDGE:
            concourse_station(fx, meta, M, plats, r_lo, r_hi, left, right, [])
        elif name in HOUSE_BOTH_SOUTH:
            for p in plats:
                station_house(fx, M, p, 0, True, name, meta['en'])
        elif name == '萩原天神':
            station_house(fx, M, plats[0], 0, False, name, meta['en'])
            footbridge_station(fx, meta, M, plats, r_lo, r_hi, M + 5, lifts=False)
        elif name == '滝谷':
            station_house(fx, M, plats[0], 0, False, name, meta['en'])
            footbridge_station(fx, meta, M, plats, r_lo, r_hi, M + 5, lifts=True)
        elif name == '初芝':
            station_house(fx, M, plats[0], 0, True, name, meta['en'])
            underpass(fx, M, -8, 8, M + 3)
        elif name == '堺東':
            footbridge_station(fx, meta, M, plats, r_lo, r_hi, M - 6, lifts=True, label='北側跨線橋')
            footbridge_station(fx, meta, M, plats, r_lo, r_hi, M + 15, lifts=True, label='南側跨線橋')
