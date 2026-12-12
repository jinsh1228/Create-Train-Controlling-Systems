"""Design of the Nankai Koya (Sakaihigashi - Kawachinagano) and Semboku (Nakamozu - Izumichuo) world.

Simplified layout (user instruction): the Koya line is one straight line along +z (north to south), the Semboku line
leaves it at Nakamozu, dives under the Koya up track in a cut-and-cover tunnel and then runs straight west along -x.
Station spacing and line lengths are the real operating kilometres; track, platform and equipment sizes are 1 m = 1 block
except that every platform is 30 blocks long.

Output: design.json, executed by net.createfrontier.dev.KoyaTestWorld.
"""
import json
import math
import sys
from pathlib import Path

import bezier
import stations as st
import facilities

HERE = Path(__file__).resolve().parent

Y = -49                 # rail block height on level ground; the ground surface block is Y - 1
GROUND_TOP = Y - 1
CAT = 9                 # catenary holder height above the rail block
SPAN = 30.0             # maximum distance between two holders on a straight lane (CEE allows 64 m)
SPAN_BEZ = 15.0         # ... and on curves
PLATFORM = 30           # platform length in blocks
STATION_FIT = 14        # a 2-car train stops with its front 14 blocks from the platform centre
VOLTS = 10_000

# Koya line: along +z, frame origin at the centre of Sakaihigashi's platform
KOYA_RUNOUT_N = 700
KOYA_RUNOUT_S = 700
# Semboku dive
DIVE_START = 180        # metres after the Nakamozu platform centre where the descent begins
DIVE_PIECES = 4
DIVE_DROP = 3           # rail drops per piece (blocks)
DIVE_LEN = 100          # length of each descent piece
ARC_R = 100             # centre line radius of the 90 degree turn to the west
DEPTH = DIVE_PIECES * DIVE_DROP
Y_DEEP = Y - DEPTH      # rail height of the Semboku tunnel
SEMBOKU_RUNOUT = 700


class Frame:
    """Maps (s along travel, r to the right of travel) to world (x, z)."""

    def __init__(self, ox, oz, ux, uz):
        self.ox, self.oz, self.ux, self.uz = ox, oz, ux, uz

    def xz(self, s, r):
        return (self.ox + self.ux * s - self.uz * r, self.oz + self.uz * s + self.ux * r)

    def axis(self, sign=1):
        return (self.ux * sign, self.uz * sign)


class World:
    def __init__(self):
        self.runs = []          # ["z"|"x", fixed, a, b, y, lane]
        self.beziers = []       # [x1, y1, z1, ax1, az1, x2, y2, z2, ax2, az2, lane]
        self.stations = []
        self.signals = []
        self.ops = []
        self.cat_lines = []     # lists of [x, y, z] holders along one lane
        self.bonds = []
        self.feeders = []
        self.names = {}
        self.forceload = set()
        self.notes = []

    def run(self, frame, r, s0, s1, y, lane):
        (x0, z0), (x1, z1) = frame.xz(s0, r), frame.xz(s1, r)
        if x0 == x1:
            self.runs.append(['z', x0, min(z0, z1), max(z0, z1), y, lane])
        else:
            self.runs.append(['x', z0, min(x0, x1), max(x0, x1), y, lane])

    def bez(self, frame_a, ra, sa, ya, frame_b, rb, sb, yb, lane, forward_a=1, forward_b=-1):
        """Bezier between two lane points; axes point along the curve from each end."""
        xa, za = frame_a.xz(sa, ra)
        xb, zb = frame_b.xz(sb, rb)
        axa = frame_a.axis(forward_a)
        axb = frame_b.axis(forward_b)
        self.beziers.append([xa, ya, za, axa[0], axa[1], xb, yb, zb, axb[0], axb[1], lane])


def chunk_range(w, x0, z0, x1, z1, pad=2):
    for cx in range(math.floor((min(x0, x1) - pad) / 16), math.floor((max(x0, x1) + pad) / 16) + 1):
        for cz in range(math.floor((min(z0, z1) - pad) / 16), math.floor((max(z0, z1) + pad) / 16) + 1):
            w.forceload.add((cx, cz))


# ---------------------------------------------------------------------------------------------------------------
# Lanes (one physical track each) and catenary sampling
# ---------------------------------------------------------------------------------------------------------------

def unit(v):
    n = math.hypot(*v)
    return (v[0] / n, v[1] / n)


def quantise(v):
    """Nearest axis direction of a plane vector."""
    return (round(v[0]), 0) if abs(v[0]) >= abs(v[1]) else (0, round(v[1]))


class Lane:
    def __init__(self, w, name):
        self.w = w
        self.name = name
        self.pieces = []

    def run(self, frame, r, s0, s1, y, mast_d=None):
        self.w.run(frame, r, s0, s1, y, self.name)
        self.pieces.append(dict(kind='run', frame=frame, r=r, s0=s0, s1=s1, y=y, mast_d=mast_d))

    def bez(self, fa, ra, sa, ya, fb, rb, sb, yb, mast_d=None, fwd_a=1, fwd_b=-1):
        self.w.bez(fa, ra, sa, ya, fb, rb, sb, yb, self.name, fwd_a, fwd_b)
        xa, za = fa.xz(sa, ra)
        xb, zb = fb.xz(sb, rb)
        aa, ab = fa.axis(fwd_a), fb.axis(fwd_b)
        self.pieces.append(dict(kind='bez', a=(xa, ya, za), b=(xb, yb, zb), aa=aa, ab=ab, mast_d=mast_d))

    def sample(self, marks=()):
        """Holders along the lane: list of dict(pos=(x,y,z), tangent, mast_d). marks: extra (x, z) points to include."""
        out = []

        def add(pt, tangent, mast_d):
            pos = (math.floor(pt[0]), round(pt[1]) + CAT, math.floor(pt[2]))
            if out and out[-1]['pos'] == pos:
                return
            out.append(dict(pos=pos, tangent=tangent, mast_d=mast_d))

        for pc in self.pieces:
            if pc['kind'] == 'run':
                f = pc['frame']
                (x0, z0), (x1, z1) = f.xz(pc['s0'], pc['r']), f.xz(pc['s1'], pc['r'])
                length = abs(pc['s1'] - pc['s0'])
                n = max(1, math.ceil(length / SPAN))
                step = (1 if pc['s1'] >= pc['s0'] else -1)
                ss = {pc['s0'] + (pc['s1'] - pc['s0']) * i / n for i in range(n + 1)}
                for m in marks:
                    mx, mz = m
                    s_m = (mx - f.ox) * f.ux + (mz - f.oz) * f.uz
                    xm, zm = f.xz(s_m, pc['r'])
                    if min(pc['s0'], pc['s1']) < s_m < max(pc['s0'], pc['s1']) and (xm, zm) == (mx, mz):
                        ss.add(s_m)
                ss = sorted(ss, reverse=pc['s1'] < pc['s0'])
                dense = [ss[0]]
                for s_next in ss[1:]:
                    prev = dense[-1]
                    k = max(1, math.ceil(abs(s_next - prev) / SPAN))
                    for j in range(1, k + 1):
                        dense.append(prev + (s_next - prev) * j / k)
                tangent = f.axis(step)
                for s in dense:
                    x, z = f.xz(s, pc['r'])
                    add((x + .5, pc['y'], z + .5), tangent, pc['mast_d'])
            else:
                length, pts = bezier.sample(pc['a'], pc['aa'], pc['b'], pc['ab'], 96)
                acc = 0.0
                last_added = 0.0
                add(pts[0], pc['aa'], pc['mast_d'])
                for i in range(1, len(pts)):
                    acc += math.dist(pts[i], pts[i - 1])
                    if acc - last_added >= SPAN_BEZ - 1.0 or i == len(pts) - 1:
                        t = unit((pts[i][0] - pts[i - 1][0], pts[i][2] - pts[i - 1][2]))
                        add(pts[i], t, pc['mast_d'])
                        last_added = acc
        return out


# ---------------------------------------------------------------------------------------------------------------
# Layout
# ---------------------------------------------------------------------------------------------------------------

HALF = {'island4': 160, 'side2': 90, 'island2': 110}
TRACK_NO = {'island4': 4, 'side2': 2, 'island2': 2}


def station_name(meta, no):
    return f"{meta['name']} {no}番線"


def add_station(w, meta, no, frame, r_track, r_block, s_stop, y, positive, line, M):
    """A Create station block on the platform edge targeting the rail block at (r_track, s_stop)."""
    tx, tz = frame.xz(s_stop, r_track)
    bx, bz = frame.xz(s_stop, r_block)
    name = station_name(meta, no)
    pa = frame.xz(M - PLATFORM // 2, r_track)
    pb = frame.xz(M + PLATFORM // 2 - 1, r_track)
    axis = 'z' if frame.ux == 0 else 'x'
    idx = 1 if axis == 'z' else 0
    lo, hi = sorted((pa[idx], pb[idx]))
    # platform extent along the track in block coordinates: M-15 .. M+14 (platform is 30 blocks)
    w.stations.append(dict(name=name, sx=bx, sy=y + 2, sz=bz, tx=tx, ty=y, tz=tz, positive=positive, line=line,
                           station=meta['name'], no=no, axis=axis, platform=[lo, hi]))
    w.names[name] = dict(kanji=meta['name'], kana=meta['kana'], en=meta['en'], base=meta['name'], no=no, id=meta['id'])


def build(koya_count=len(st.KOYA), semboku_count=len(st.SEMBOKU)):
    w = World()
    K = Frame(0, 0, 0, 1)
    koya = st.KOYA[:koya_count]
    mk = {m['name']: round(m['km'] * 1000) for m in koya}
    z_first, z_last = -KOYA_RUNOUT_N, mk[koya[-1]['name']] + KOYA_RUNOUT_S
    nak = next((m for m in koya if m['name'] == '中百舌鳥'), None)
    M_nak = mk['中百舌鳥'] if nak else None
    lanes = {}
    marks = []      # (x, z) points where a branch leaves a main lane

    def lane(name):
        lanes[name] = Lane(w, name)
        return lanes[name]

    # --- Koya main lanes: south bound down lane r=-2, north bound up lane r=+2 --------------------------------------
    down = lane('K_down')
    up = lane('K_up')
    south_end_down, south_end_up = z_last, z_last
    pieces_down = [(z_first, z_last)]
    if nak:
        pieces_down = [(z_first, M_nak + DIVE_START)]
    down.run(K, -2, pieces_down[0][0], pieces_down[0][1], Y, mast_d=2)
    up.run(K, 2, pieces_down[0][0], pieces_down[0][1], Y, mast_d=-2)
    # --- stations ----------------------------------------------------------------------------------------------------
    for meta in koya:
        M = mk[meta['name']]
        kind = meta['kind']
        sid = meta['id']
        if kind == 'side2':
            add_station(w, meta, 1, K, -2, -5, M + STATION_FIT, Y, False, 'koya', M)
            add_station(w, meta, 2, K, 2, 5, M - STATION_FIT, Y, True, 'koya', M)
            w.platforms = getattr(w, 'platforms', [])
            w.platforms.append(dict(kind='side2', station=meta['name'], M=M, frame='K'))
        elif kind == 'island4':
            is_nak = meta['name'] == '中百舌鳥'
            t1 = lane(f'{sid}_T1')
            t4 = lane(f'{sid}_T4')
            a, b = M - 150, M - 60
            t1.bez(K, -2, a, Y, K, -15, b, Y, mast_d=-3)
            t4.bez(K, 2, a, Y, K, 15, b, Y, mast_d=3)
            marks += [K.xz(a, -2), K.xz(a, 2)]
            t1.run(K, -15, b, M + 60, Y, mast_d=-3)
            t4.run(K, 15, b, M + 60, Y, mast_d=3)
            if is_nak:
                # the outer tracks stay Koya tracks and run on beside the two Semboku tracks
                c = M_nak + DIVE_START + DIVE_PIECES * DIVE_LEN + 80
                t1.bez(K, -15, M + 60, Y, K, -6, M + 160, Y, mast_d=-3)
                t4.bez(K, 15, M + 60, Y, K, 6, M + 160, Y, mast_d=3)
                t1.run(K, -6, M + 160, c, Y, mast_d=-3)
                t4.run(K, 6, M + 160, c, Y, mast_d=3)
                t1.bez(K, -6, c, Y, K, -2, c + 80, Y, mast_d=2)
                t4.bez(K, 6, c, Y, K, 2, c + 80, Y, mast_d=-2)
                kd = lane('K_down_S')
                ku = lane('K_up_S')
                # catenary continues from the outer lanes onto the southern main lanes
                kd.run(K, -2, c + 80, z_last, Y, mast_d=2)
                ku.run(K, 2, c + 80, z_last, Y, mast_d=-2)
                marks += [K.xz(c + 80, -2), K.xz(c + 80, 2)]
            else:
                t1.bez(K, -15, M + 60, Y, K, -2, M + 150, Y, mast_d=-3)
                t4.bez(K, 15, M + 60, Y, K, 2, M + 150, Y, mast_d=3)
                marks += [K.xz(M + 150, -2), K.xz(M + 150, 2)]
            add_station(w, meta, 1, K, -15, -12, M + STATION_FIT, Y, False, 'koya', M)
            add_station(w, meta, 2, K, -2, -5, M + STATION_FIT, Y, False, 'koya', M)
            add_station(w, meta, 3, K, 2, 5, M - STATION_FIT, Y, True, 'koya', M)
            add_station(w, meta, 4, K, 15, 12, M - STATION_FIT, Y, True, 'koya', M)
    # --- crossovers (B type: down lane at the larger s, up lane at the smaller s) -------------------------------------
    for meta in koya:
        M = mk[meta['name']]
        if meta['name'] in ('北野田', '金剛', '河内長野'):
            sa = M - 290
        elif meta['name'] == '堺東':
            sa = M + 190
        elif meta['name'] == '中百舌鳥':
            sa = M + 100
        else:
            continue
        x = lane(f"{meta['id']}_X")
        x.bez(K, 2, sa, Y, K, -2, sa + 48, Y, mast_d=None)
        marks += [K.xz(sa, 2), K.xz(sa + 48, -2)]
    # --- Semboku line ------------------------------------------------------------------------------------------------
    if nak and semboku_count > 1:
        semboku = st.SEMBOKU[:semboku_count]
        s0 = M_nak + DIVE_START                      # descent starts here (Koya frame s)
        for i in range(DIVE_PIECES):
            sa, sb = s0 + i * DIVE_LEN, s0 + (i + 1) * DIVE_LEN
            ya, yb = Y - i * DIVE_DROP, Y - (i + 1) * DIVE_DROP
            down.bez(K, -2, sa, ya, K, -2, sb, yb, mast_d=2)
            up.bez(K, 2, sa, ya, K, 2, sb, yb, mast_d=-2)
        s_arc = s0 + DIVE_PIECES * DIVE_LEN
        S = Frame(-ARC_R, s_arc + ARC_R, -1, 0)
        # quarter turns: radius ARC_R + 2 for the outer (down, r=-2) track, ARC_R - 2 for the inner one
        down.bez(K, -2, s_arc, Y_DEEP, S, -2, 0, Y_DEEP, mast_d=2)
        up.bez(K, 2, s_arc, Y_DEEP, S, 2, 0, Y_DEEP, mast_d=-2)
        L0 = (s_arc - M_nak) + math.pi / 2 * ARC_R
        ms = {m['name']: round(m['km'] * 1000 - L0) for m in semboku[1:]}
        for i in range(DIVE_PIECES):
            sa, sb = i * DIVE_LEN, (i + 1) * DIVE_LEN
            ya, yb = Y_DEEP + i * DIVE_DROP, Y_DEEP + (i + 1) * DIVE_DROP
            down.bez(S, -2, sa, ya, S, -2, sb, yb, mast_d=2)
            up.bez(S, 2, sa, ya, S, 2, sb, yb, mast_d=-2)
        s_end = ms[semboku[-1]['name']] + SEMBOKU_RUNOUT
        cur = DIVE_PIECES * DIVE_LEN
        for meta in semboku[1:]:
            M = ms[meta['name']]
            a, b = M - 105, M - 35
            down.run(S, -2, cur, a, Y, mast_d=2)
            up.run(S, 2, cur, a, Y, mast_d=-2)
            down.bez(S, -2, a, Y, S, -7, b, Y, mast_d=-3)
            up.bez(S, 2, a, Y, S, 6, b, Y, mast_d=3)
            down.run(S, -7, b, M + 35, Y, mast_d=-3)
            up.run(S, 6, b, M + 35, Y, mast_d=3)
            down.bez(S, -7, M + 35, Y, S, -2, M + 105, Y, mast_d=2)
            up.bez(S, 6, M + 35, Y, S, 2, M + 105, Y, mast_d=-2)
            marks += []
            add_station(w, meta, 1, S, -7, -4, M + STATION_FIT, Y, True, 'semboku', M)
            add_station(w, meta, 2, S, 6, 3, M - STATION_FIT, Y, False, 'semboku', M)
            cur = M + 105
        down.run(S, -2, cur, s_end, Y, mast_d=2)
        up.run(S, 2, cur, s_end, Y, mast_d=-2)
        last = semboku[-1]
        xa = ms[last['name']] - 290
        x = lane(f"{last['id']}_X")
        x.bez(S, 2, xa, Y, S, -2, xa + 48, Y, mast_d=None)
        w.S = S
        w.semboku = (semboku, ms, s_arc, L0)
    w.marks = marks
    w.lanes = lanes
    w.koya = (koya, mk)
    w.K = K
    return w


# ---------------------------------------------------------------------------------------------------------------
# Equipment: catenary, masts, feeders, signals, platforms
# ---------------------------------------------------------------------------------------------------------------

def free_intervals(zones, lo, hi, margin=30):
    """Intervals of [lo, hi] outside the (a, b) zones."""
    out, cur = [], lo
    for a, b in sorted(zones):
        if a - margin > cur:
            out.append((cur, a - margin))
        cur = max(cur, b + margin)
    if cur < hi:
        out.append((cur, hi))
    return [(a, b) for a, b in out if b - a > 40]


def equipment(w):
    """Catenary holders, masts, bonds, feeders and signals from the lanes."""
    hold = {}           # position -> dict(lane names)
    chains = []
    for name, lane in w.lanes.items():
        pts = lane.sample(w.marks)
        chains.append((name, pts))
        for p in pts:
            hold.setdefault(p['pos'], {'lanes': set(), 'tangent': p['tangent'], 'mast_d': p['mast_d']})['lanes'].add(name)
    w.cat_lines = [[list(p['pos']) for p in pts] for _, pts in chains]
    # wire spans must not exceed the span limit
    longest = 0.0
    for _, pts in chains:
        for a, b in zip(pts, pts[1:]):
            longest = max(longest, math.dist(a['pos'], b['pos']))
    w.longest_span = longest
    masts = {}
    for pos, info in hold.items():
        d = info['mast_d']
        if not d:
            continue
        t = info['tangent']
        right = quantise((-t[1], t[0]))
        mx, mz = pos[0] + right[0] * d, pos[2] + right[1] * d
        if (mx, mz) in masts:
            continue
        step = (-right[0] * (1 if d > 0 else -1), -right[1] * (1 if d > 0 else -1))
        arms = [[mx + step[0] * k, pos[1] - 1, mz + step[1] * k] for k in range(1, abs(d))]
        masts[(mx, mz)] = dict(x=mx, z=mz, base=pos[1] - CAT, top=pos[1] - 1, arms=arms)
    w.masts = list(masts.values())
    # bonds between neighbouring lanes (up/down, loops): one wire per lane pair about every 60 blocks
    by_cell = {}
    for pos in hold:
        by_cell.setdefault((pos[0] // 4, pos[2] // 4), []).append(pos)
    last = {}
    kept = []
    for pos in sorted(hold, key=lambda p: (p[2], p[0])):
        info = hold[pos]
        for i in range(-3, 4):
            for j in range(-3, 4):
                for other in by_cell.get((pos[0] // 4 + i, pos[2] // 4 + j), []):
                    if other == pos or hold[other]['lanes'] & info['lanes'] or abs(other[1] - pos[1]) > 1:
                        continue
                    if math.dist(pos, other) > 13:
                        continue
                    key = tuple(sorted((tuple(sorted(info['lanes'])), tuple(sorted(hold[other]['lanes'])))))
                    if key in last and math.dist(last[key], pos) < 150:
                        continue
                    last[key] = pos
                    kept.append([list(pos), list(other)])
    w.bonds = kept
    w.holders = hold
    return w


def sections(w):
    """Free (station-less) intervals per line in the lane frames."""
    koya, mk = w.koya
    zones = []
    for m in koya:
        M = mk[m['name']]
        H = HALF[m['kind']]
        zones.append((M - H - (150 if m['kind'] == 'island4' else 0) if False else M - H - 130 if m['kind'] == 'island4' else M - H,
                      M + H + 10))
    # Nakamozu: the two-track tail with the descent is one long zone
    if '中百舌鳥' in mk:
        M = mk['中百舌鳥']
        zones = [z for z in zones if not (M - 300 < z[0] < M + 300)]
        zones.append((M - 160 - 130, M + DIVE_START + DIVE_PIECES * DIVE_LEN + 200))
    return zones


def signals_and_feeders(w):
    koya, mk = w.koya
    zones = sections(w)
    z_last = mk[koya[-1]['name']] + KOYA_RUNOUT_S
    # Koya line (frame K): signals every <= 480 m in the free intervals, one per direction and lane
    for lo, hi in free_intervals(zones, -KOYA_RUNOUT_N + 60, z_last - 60):
        n = max(1, math.ceil((hi - lo) / 480))
        for i in range(n):
            s = round(lo + (hi - lo) * (i + .5) / n)
            add_signal(w, w.K, -2, -4, s, Y, False, 'K_down')
            add_signal(w, w.K, 2, 4, s + 3, Y, True, 'K_up')
            add_feeder(w, w.K, s + 6, -11, 'K_down')
    if hasattr(w, 'S'):
        semboku, ms, s_arc, L0 = w.semboku
        S = w.S
        zs = []
        for m in semboku[1:]:
            zs.append((ms[m['name']] - 105 - 20, ms[m['name']] + 105 + 20))
        s_end = ms[semboku[-1]['name']] + SEMBOKU_RUNOUT
        for lo, hi in free_intervals(zs, DIVE_PIECES * DIVE_LEN + 60, s_end - 60, margin=10):
            n = max(1, math.ceil((hi - lo) / 480))
            for i in range(n):
                s = round(lo + (hi - lo) * (i + .5) / n)
                add_signal(w, S, -2, -4, s, Y, True, 'K_down')
                add_signal(w, S, 2, 4, s + 3, Y, False, 'K_up')
                add_feeder(w, S, s + 6, -11, 'K_down')


def add_signal(w, frame, r_track, r_block, s, y, positive, lane):
    tx, tz = frame.xz(s, r_track)
    bx, bz = frame.xz(s, r_block)
    w.signals.append(dict(sx=bx, sy=y, sz=bz, tx=tx, ty=y, tz=tz, positive=positive, lane=lane))


def add_feeder(w, frame, s, r, lane):
    x, z = frame.xz(s, r)
    # nearest holder of any lane within reach
    best, bd = None, 99.0
    for pos in w.holders:
        d = math.dist((pos[0], pos[1] - CAT, pos[2]), (x, Y, z))
        if d < bd and pos[1] == Y + CAT:
            best, bd = pos, d
    w.feeders.append(dict(x=x, y=Y, z=z, holder=list(best), distance=round(bd, 1)))


# ---------------------------------------------------------------------------------------------------------------
# Platforms (basic) and export
# ---------------------------------------------------------------------------------------------------------------

def fill(w, x1, y1, z1, x2, y2, z2, state):
    w.ops.append(['fill', min(x1, x2), min(y1, y2), min(z1, z2), max(x1, x2), max(y1, y2), max(z1, z2), state])


def platform(w, frame, r0, r1, s0, s1, y, edge_side):
    """Platform block r0..r1 (inclusive, any order), s0..s1; edge_side = r of the row nearest to the track."""
    (xa, za), (xb, zb) = frame.xz(s0, r0), frame.xz(s1, r1)
    fill(w, xa, y, za, xb, y, zb, 'minecraft:smooth_stone')
    fill(w, xa, y + 1, za, xb, y + 1, zb, 'minecraft:smooth_stone')
    (xe0, ze0), (xe1, ze1) = frame.xz(s0, edge_side), frame.xz(s1, edge_side)
    fill(w, xe0, y + 1, ze0, xe1, y + 1, ze1, 'minecraft:yellow_concrete')


def platforms(w):
    koya, mk = w.koya
    for m in koya:
        M, kind = mk[m['name']], m['kind']
        s0, s1 = M - PLATFORM // 2, M + PLATFORM // 2 - 1
        if kind == 'side2':
            platform(w, w.K, -5, -8, s0, s1, Y, -5)
            platform(w, w.K, 5, 8, s0, s1, Y, 5)
        else:
            platform(w, w.K, -5, -12, s0, s1, Y, -5)
            fill(w, *w.K.xz(s0, -12), 0, 0, 0, 'minecraft:air') if False else None
            # tactile strip also along the outer track side of the island
            e0, e1 = w.K.xz(s0, -12), w.K.xz(s1, -12)
            fill(w, e0[0], Y + 1, e0[1], e1[0], Y + 1, e1[1], 'minecraft:yellow_concrete')
            platform(w, w.K, 5, 12, s0, s1, Y, 5)
            e0, e1 = w.K.xz(s0, 12), w.K.xz(s1, 12)
            fill(w, e0[0], Y + 1, e0[1], e1[0], Y + 1, e1[1], 'minecraft:yellow_concrete')
    if hasattr(w, 'S'):
        semboku, ms, s_arc, L0 = w.semboku
        for m in semboku[1:]:
            M = ms[m['name']]
            s0, s1 = M - PLATFORM // 2, M + PLATFORM // 2 - 1
            platform(w, w.S, -4, 3, s0, s1, Y, -4)
            e0, e1 = w.S.xz(s0, 3), w.S.xz(s1, 3)
            fill(w, e0[0], Y + 1, e0[1], e1[0], Y + 1, e1[1], 'minecraft:yellow_concrete')


def schedules(w):
    """Test trains for the verification run: where they are assembled and the stop order of their loop."""
    koya, mk = w.koya
    names = [m['name'] for m in koya]
    south = {n: 2 if m['kind'] == 'island4' else 1 for n, m in zip(names, koya)}
    north = {n: 3 if m['kind'] == 'island4' else 2 for n, m in zip(names, koya)}
    south['中百舌鳥'], north['中百舌鳥'] = 1, 4
    south['白鷺'], south['金剛'] = 1, 1
    north['北野田'] = 4
    loop = [f'{n} {south[n]}番線' for n in names[1:]] + [f'{n} {north[n]}番線' for n in reversed(names[:-1])]
    tests = [dict(name='高野線A', at='堺東 2番線', loop=loop),
             dict(name='高野線B', at=f'{names[-1]} 3番線', loop=loop[len(names) - 1:] + loop[:len(names) - 1])]
    if hasattr(w, 'S'):
        sem = [m['name'] for m in w.semboku[0][1:]]
        loop_s = [f'{n} 1番線' for n in sem] + [f'{n} 2番線' for n in reversed(sem[:-1])] + ['中百舌鳥 3番線']
        tests.append(dict(name='泉北線C', at='中百舌鳥 2番線', loop=loop_s))
        k = len(sem)
        j = loop_s.index(f'{sem[1]} 2番線')
        tests.append(dict(name='泉北線D', at=f'{sem[1]} 2番線', loop=loop_s[j + 1:] + loop_s[:j + 1]))
    return tests




# ---------------------------------------------------------------------------------------------------------------
# Semboku cut and tunnel, geometry checks
# ---------------------------------------------------------------------------------------------------------------

def rail_profile(pa, aa, pb, ab, axis):
    """Rail height at every block row/column along a vertical Bezier: {coordinate: y}."""
    length, pts = bezier.sample(pa, aa, pb, ab, 200)
    prof = {}
    for (x, y, z) in pts:
        prof[math.floor(z if axis == 'z' else x)] = y
    return prof


def carve_semboku(w):
    if not hasattr(w, 'S'):
        return
    koya, mk = w.koya
    M = mk['中百舌鳥']
    s0 = M + DIVE_START
    # descent between the Koya tracks (frame K, heading south): trench x -4..4, floor follows the rail
    for i in range(DIVE_PIECES):
        sa, sb = s0 + i * DIVE_LEN, s0 + (i + 1) * DIVE_LEN
        prof = rail_profile((0, Y - i * DIVE_DROP, sa), (0, 1), (0, Y - (i + 1) * DIVE_DROP, sb), (0, -1), 'z')
        for z in range(sa, sb):
            y = prof.get(z, Y - (i + 1) * DIVE_DROP)
            floor = math.floor(y)
            w.ops.append(['fill', -4, floor, z, 4, GROUND_TOP, z, 'minecraft:air'])
            w.ops.append(['fill', -4, floor - 1, z, 4, floor - 1, z, 'minecraft:stone_bricks'])
        w.ops.append(['fill', -5, GROUND_TOP, sa, -5, GROUND_TOP, sb - 1, 'minecraft:stone_bricks'])
        w.ops.append(['fill', 5, GROUND_TOP, sa, 5, GROUND_TOP, sb - 1, 'minecraft:stone_bricks'])
    s_arc = s0 + DIVE_PIECES * DIVE_LEN
    # the turn: annulus around (-ARC_R, s_arc); covered below the Koya tracks, open to the sky further west
    w.ops.append(['annulus', -ARC_R, s_arc, ARC_R - 5, ARC_R + 5, 0, 90, Y_DEEP, Y_DEEP + 10, 'minecraft:air', 9999])
    w.ops.append(['annulus', -ARC_R, s_arc, ARC_R - 5, ARC_R + 5, 0, 90, Y_DEEP - 1, Y_DEEP - 1, 'minecraft:stone_bricks', 9999])
    w.ops.append(['annulus', -ARC_R, s_arc, ARC_R - 5, ARC_R + 5, 0, 90, Y_DEEP + 11, GROUND_TOP, 'minecraft:air', -10])
    # the rise heading west (frame S): trench z = oz - 4 .. oz + 4
    S = w.S
    oz = S.oz
    for i in range(DIVE_PIECES):
        sa, sb = i * DIVE_LEN, (i + 1) * DIVE_LEN
        prof = rail_profile((-100 - sa, Y_DEEP + i * DIVE_DROP, oz), (-1, 0), (-100 - sb, Y_DEEP + (i + 1) * DIVE_DROP, oz), (1, 0), 'x')
        for x in range(-100 - sb, -100 - sa):
            y = prof.get(x, Y_DEEP + i * DIVE_DROP)
            floor = math.floor(y)
            w.ops.append(['fill', x, floor, oz - 4, x, GROUND_TOP, oz + 4, 'minecraft:air'])
            w.ops.append(['fill', x, floor - 1, oz - 4, x, floor - 1, oz + 4, 'minecraft:stone_bricks'])


def check_geometry(w):
    """Static checks: every Bezier end sits on a run block or another curve's end; nothing stands in the train envelope."""
    runs = [(r[0], r[1], r[2], r[3], r[4]) for r in w.runs]

    def on_run(x, y, z):
        for axis, fixed, a, b, ry in runs:
            if ry != y:
                continue
            if axis == 'z' and x == fixed and a <= z <= b:
                return True
            if axis == 'x' and z == fixed and a <= x <= b:
                return True
        return False

    ends = {}
    for b in w.beziers:
        for key in ((b[0], b[1], b[2]), (b[5], b[6], b[7])):
            ends[key] = ends.get(key, 0) + 1
    problems = []
    for b in w.beziers:
        for key in ((b[0], b[1], b[2]), (b[5], b[6], b[7])):
            if not on_run(*key) and ends[key] < 2:
                problems.append(f'Bezier end {key} of lane {b[10]} is not connected')
    # train envelope: lateral +-1 around every run and curve sample, h 1..6 (pantograph column up to 8 at the centre)
    boxes = []
    for axis, fixed, a, b, y in runs:
        if axis == 'z':
            boxes.append((fixed - 1, y + 1, a, fixed + 1, y + 6, b))
        else:
            boxes.append((a, y + 1, fixed - 1, b, y + 6, fixed + 1))
    for b in w.beziers:
        length, pts = bezier.sample((b[0], b[1], b[2]), (b[3], b[4]), (b[5], b[6], b[7]), (b[8], b[9]), max(8, int(length_hint(b))))
        for (x, y, z) in pts:
            xi, zi, yi = math.floor(x), math.floor(z), round(y)
            boxes.append((xi - 1, yi + 1, zi - 1, xi + 1, yi + 6, zi + 1))
    index = {}
    for k, bx in enumerate(boxes):
        for cx in range(bx[0] // 16, bx[3] // 16 + 1):
            for cz in range(bx[2] // 16, bx[5] // 16 + 1):
                index.setdefault((cx, cz), []).append(k)

    def hits(x0, y0, z0, x1, y1, z1):
        seen = set()
        for cx in range(x0 // 16, x1 // 16 + 1):
            for cz in range(z0 // 16, z1 // 16 + 1):
                for k in index.get((cx, cz), []):
                    if k in seen:
                        continue
                    seen.add(k)
                    bx = boxes[k]
                    if x0 <= bx[3] and x1 >= bx[0] and y0 <= bx[4] and y1 >= bx[1] and z0 <= bx[5] and z1 >= bx[2]:
                        return True
        return False

    dropped = 0
    keep = []
    for m in w.masts:
        if hits(m['x'], m['base'], m['z'], m['x'], m['top'], m['z']):
            dropped += 1
            continue
        keep.append(m)
    w.masts = keep
    w.masts_dropped = dropped
    for op in w.ops:
        kind = op[0]
        if kind == 'fill' and op[7] not in ('minecraft:air',) and not op[7].startswith('minecraft:stone_bricks'):
            if hits(op[1], op[2], op[3], op[4], op[5], op[6]):
                problems.append(f'{op[7]} {op[1:7]} stands in the train envelope')
        elif kind in ('set', 'sign', 'wallsign'):
            if hits(op[1], op[2], op[3], op[1], op[2], op[3]):
                problems.append(f'{kind} {op[1:4]} stands in the train envelope')
    for st_ in w.stations:
        if hits(st_['sx'], st_['sy'], st_['sz'], st_['sx'], st_['sy'], st_['sz']):
            problems.append(f"station block {st_['name']} stands in the train envelope")
    for sg in w.signals:
        if hits(sg['sx'], sg['sy'], sg['sz'], sg['sx'], sg['sy'], sg['sz']):
            problems.append(f"signal at {sg['sx'], sg['sz']} stands in the train envelope")
    return problems


def length_hint(b):
    return math.dist((b[0], b[2]), (b[5], b[7])) / 2 + 8


def compress_runs(w, keep_margin=40, max_edge=250):
    """Long straight runs keep real track blocks only where something is attached (stations, signals, branch nodes, ends).
    Everything else becomes straight Bezier edges between single node blocks, so Create builds a few hundred edges
    instead of tens of thousands of blocks."""
    need = {}   # (axis, fixed, y) -> list of (lo, hi) coordinates that must stay as blocks

    def want(axis, fixed, y, c0, c1):
        need.setdefault((axis, fixed, y), []).append((min(c0, c1), max(c0, c1)))

    for st_ in w.stations:
        c = st_['tz'] if st_['axis'] == 'z' else st_['tx']
        fixed = st_['tx'] if st_['axis'] == 'z' else st_['tz']
        want(st_['axis'], fixed, st_['ty'], c - 34, c + 34)
    for sg in w.signals:
        axis = 'z' if sg['tx'] == sg['sx'] or True else 'x'
    for sg in w.signals:
        # a signal stands beside the track on the axis it is perpendicular to
        if sg['tx'] == sg['sx']:
            want('x', sg['tz'], sg['ty'], sg['tx'] - 3, sg['tx'] + 3)   # the signal stands beside an x-axis track
        else:
            want('z', sg['tx'], sg['ty'], sg['tz'] - 3, sg['tz'] + 3)
    for b in w.beziers:
        for (x, y, z, ax, az) in ((b[0], b[1], b[2], b[3], b[4]), (b[5], b[6], b[7], b[8], b[9])):
            axis = 'x' if ax != 0 else 'z'
            want(axis, z if axis == 'x' else x, y, (x if axis == 'x' else z) - 2, (x if axis == 'x' else z) + 2)
    new_runs, extra = [], []
    saved = 0
    for axis, fixed, a, b, y, lane in w.runs:
        zones = sorted(need.get((axis, fixed, y), []) + [(a, a + 2), (b - 2, b)])
        merged = []
        for lo, hi in zones:
            lo, hi = max(lo, a), min(hi, b)
            if hi < lo:
                continue
            if merged and lo <= merged[-1][1] + keep_margin:
                merged[-1][1] = max(merged[-1][1], hi)
            else:
                merged.append([lo, hi])
        if not merged:
            merged = [[a, a + 1], [b - 1, b]]
        for lo, hi in merged:
            new_runs.append([axis, fixed, lo, hi, y, lane])
        for (l0, h0), (l1, h1) in zip(merged, merged[1:]):
            g0, g1 = h0, l1
            n = max(1, math.ceil((g1 - g0) / max_edge))
            pts = [round(g0 + (g1 - g0) * i / n) for i in range(n + 1)]
            for p0, p1 in zip(pts, pts[1:]):
                if axis == 'z':
                    extra.append([fixed, y, p0, 0, 1, fixed, y, p1, 0, -1, lane])
                else:
                    extra.append([p0, y, fixed, 1, 0, p1, y, fixed, -1, 0, lane])
            for q in pts[1:-1]:
                new_runs.append([axis, fixed, q, q, y, lane])
            saved += g1 - g0 - 1
    w.runs = new_runs
    w.beziers = w.beziers + extra
    w.blocks_saved = saved


def station_records(w):
    koya, mk = w.koya
    recs = []
    names = ['浅香山'] + [m['name'] for m in koya] + ['三日市町']
    for k, m in enumerate(koya):
        recs.append(dict(meta=m, M=mk[m['name']], frame=w.K, kind=m['kind'], left=names[k], right=names[k + 2]))
    if hasattr(w, 'S'):
        semboku, ms, s_arc, L0 = w.semboku
        sn = ['中百舌鳥'] + [m['name'] for m in semboku[1:]] + ['']
        for k, m in enumerate(semboku[1:]):
            recs.append(dict(meta=m, M=ms[m['name']], frame=w.S, kind=m['kind'], left=sn[k], right=sn[k + 2]))
    return recs


def camera(x, y, z, tx, ty, tz):
    dx, dy, dz = tx - x, ty - y, tz - z
    yaw = math.degrees(math.atan2(-dx, dz))
    pitch = -math.degrees(math.atan2(dy, math.hypot(dx, dz)))
    return round(yaw, 1), round(pitch, 1)


def shots(w):
    """Camera positions for the screenshots: every station from above, from its platform end, and the Nakamozu junction."""
    out = []
    for rec in station_records(w):
        meta, M, f, kind = rec['meta'], rec['M'], rec['frame'], rec['kind']
        side = -1 if kind != 'island2' else 1
        width = 20 if kind == 'island4' else 12
        (cx, cz), (tx, tz) = f.xz(M - 38, side * width), f.xz(M, 0)
        yaw, pitch = camera(cx + .5, Y + 14, cz + .5, tx + .5, Y + 2, tz + .5)
        out.append(dict(name=f"{meta['id']}_{meta['en']}_overview", x=cx + .5, y=Y + 14, z=cz + .5, yaw=yaw, pitch=pitch))
        (cx, cz), (tx, tz) = f.xz(M - 16, 0 if kind != 'side2' else -6.5), f.xz(M + 14, 0 if kind != 'side2' else -6.5)
        yaw, pitch = camera(cx + .5, Y + 5, cz + .5, tx + .5, Y + 3, tz + .5)
        out.append(dict(name=f"{meta['id']}_{meta['en']}_platform", x=cx + .5, y=Y + 5, z=cz + .5, yaw=yaw, pitch=pitch))
    if hasattr(w, 'S'):
        semboku, ms, s_arc, L0 = w.semboku
        K = w.K
        (cx, cz) = (-45, s_arc - 150)
        yaw, pitch = camera(cx, Y + 40, cz, 0, Y - 8, s_arc + 40)
        out.append(dict(name='NK59_Nakamozu_junction_aerial', x=cx, y=Y + 40, z=cz, yaw=yaw, pitch=pitch))
        yaw, pitch = camera(-40, Y - 4, s_arc + 90, -2, Y - 11, s_arc + 5)
        out.append(dict(name='NK59_Semboku_underpass', x=-40, y=Y - 4, z=s_arc + 90, yaw=yaw, pitch=pitch))
    return out


def export(w, path):
    koya, mk = w.koya
    data = dict(
        version=1, y=Y, ground_top=GROUND_TOP, cat=CAT, volts=VOLTS, span=SPAN,
        runs=w.runs, beziers=w.beziers, stations=w.stations, signals=w.signals, ops=w.ops,
        cat_lines=w.cat_lines, bonds=w.bonds, feeders=w.feeders, masts=w.masts, names=w.names,
        spawn=[8, Y + 3, -60], tests=schedules(w),
    )
    Path(path).write_text(json.dumps(data, ensure_ascii=False, separators=(',', ':')))
    return data


def main(argv):
    koya_count = int(argv[1]) if len(argv) > 1 else len(st.KOYA)
    semboku_count = int(argv[2]) if len(argv) > 2 else len(st.SEMBOKU)
    out = argv[3] if len(argv) > 3 else str(HERE / 'design.json')
    w = build(koya_count, semboku_count)
    equipment(w)
    signals_and_feeders(w)
    platforms(w)
    facilities.apply(w, station_records(w))
    carve_semboku(w)
    compress_runs(w)
    problems = check_geometry(w)
    for p_ in problems[:40]:
        print('PROBLEM', p_)
    print(f'{len(problems)} geometry problems, {w.masts_dropped} masts dropped for clearance')
    data = export(w, out)
    Path(out).with_name('shots.json').write_text(json.dumps(shots(w), ensure_ascii=False, indent=1))
    print(f"runs={len(w.runs)} beziers={len(w.beziers)} stations={len(w.stations)} signals={len(w.signals)} holders={len(w.holders)} "
          f"masts={len(w.masts)} bonds={len(w.bonds)} feeders={len(w.feeders)} ops={len(w.ops)} longest_span={w.longest_span:.1f}")
    return w


if __name__ == '__main__':
    main(sys.argv)
