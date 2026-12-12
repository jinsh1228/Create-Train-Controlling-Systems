"""Client for BezierServer.java: evaluates Create's own BezierConnection so Python samples the same curve the game builds."""
import os
import subprocess

CP_FILE = os.environ.get('KOYA_CP', '/tmp/claude-0/work/harness/cp.txt')
OUT_DIR = os.environ.get('KOYA_CLASSES', '/tmp/claude-0/work/harness/out')
_proc = None
_cache = {}


def _start():
    global _proc
    if _proc is None:
        cp = open(CP_FILE).read().strip() + ':' + OUT_DIR
        _proc = subprocess.Popen(['java', '-cp', cp, 'BezierServer'], stdin=subprocess.PIPE, stdout=subprocess.PIPE,
                                 stderr=subprocess.DEVNULL, text=True)
    return _proc


def sample(p1, a1, p2, a2, n=48):
    """p = (x, y, z) block, a = (ax, az) horizontal axis pointing along the curve. Returns (length, [(x, y, z), ...])."""
    key = (tuple(p1), tuple(a1), tuple(p2), tuple(a2), n)
    if key in _cache:
        return _cache[key]
    proc = _start()
    proc.stdin.write(f'{p1[0]} {p1[1]} {p1[2]} {a1[0]} {a1[1]} {p2[0]} {p2[1]} {p2[2]} {a2[0]} {a2[1]} {n}\n')
    proc.stdin.flush()
    t = proc.stdout.readline().split()
    length = float(t[0])
    v = list(map(float, t[2:]))
    pts = [(v[i], v[i + 2], v[i + 1]) for i in range(0, len(v), 3)]  # printed as x z y -> (x, y, z)
    _cache[key] = (length, pts)
    return _cache[key]
