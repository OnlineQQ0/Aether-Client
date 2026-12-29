"""Makes the client's own short sounds in four sets, from plain sines and noise: assets/aether/sounds/chime/<set>/<name>.ogg and
sounds.json. Needs numpy and ffmpeg on the PATH."""
import json, os, subprocess, wave
import numpy as np
R = 48000
OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'src', 'main', 'resources', 'assets', 'aether')
rng = np.random.default_rng(7)

def t(sec): return np.arange(int(R * sec)) / R
def note(n): return 440 * 2 ** ((n - 69) / 12)
def fade(x, a=0.002, r=0.02):
    n, m = int(R * a), int(R * r); x = x.copy()
    x[:n] *= np.linspace(0, 1, n) ** 0.5 if n else 1; x[-m:] *= np.linspace(1, 0, m) ** 2
    return x
def low(x, hz):
    # a gentle one-pole low pass, twice
    a = 1 - np.exp(-2 * np.pi * hz / R)
    for _ in range(2):
        y = np.empty_like(x); s = 0.0
        for i, v in enumerate(x): s += a * (v - s); y[i] = s
        x = y
    return x

def glass(n, sec=0.7, vel=1.0):
    f, x = note(n), t(sec); out = np.zeros_like(x)
    for ratio, amp, d in ((1, 1, 5.5), (2.0, .28, 8), (2.76, .20, 11), (5.4, .07, 22), (1.003, .35, 5)):
        out += amp * np.exp(-x * d / (0.75 + 0.25 * vel)) * np.sin(2 * np.pi * f * ratio * x)
    return fade(out * vel, 0.003, 0.06)
def wood(n, sec=0.45, vel=1.0):
    f, x = note(n), t(sec)
    body = np.exp(-x * 11) * np.sin(2 * np.pi * f * x) + .32 * np.exp(-x * 26) * np.sin(2 * np.pi * f * 3.93 * x) + .10 * np.exp(-x * 60) * np.sin(2 * np.pi * f * 9.2 * x)
    knock = low(rng.normal(size=len(x)) * np.exp(-x * 260), 2600) * .5
    return fade((body + knock) * vel, 0.001, 0.05)
def silk(n, sec=0.6, vel=1.0):
    # no beginning to hear: it swells in and goes, almost a pure tone with a slow breath under it
    f, x = note(n - 12), t(sec + .15)
    env = np.sin(np.pi / 2 * np.minimum(1, x / .055)) ** 2 * np.exp(-np.maximum(0, x - .055) * 6.0)
    out = np.sin(2 * np.pi * f * x) + .22 * np.sin(4 * np.pi * f * x) * np.exp(-x * 8) + .16 * np.sin(2 * np.pi * f * 1.004 * x + .6)
    return fade(out * env * vel, 0.01, 0.15)
def drop(n, sec=0.35, vel=1.0):
    # a drop of water: the pitch rises a little while it goes, with a round start
    f, x = note(n - 12), t(sec)
    ph = 2 * np.pi * np.cumsum(f * (1 + .10 * (1 - np.exp(-x * 26)))) / R
    env = np.sin(np.pi / 2 * np.minimum(1, x / .016)) ** 2 * np.exp(-np.maximum(0, x - .016) * 13)
    return fade((np.sin(ph) + .12 * np.sin(2 * ph) * np.exp(-x * 20)) * env * vel, 0.004, 0.06)

def lay(*parts):
    """(start in seconds, sound) put together."""
    end = max(int(s * R) + len(p) for s, p in parts); out = np.zeros(end)
    for s, p in parts: i = int(s * R); out[i:i + len(p)] += p
    return out

def events(v):
    # one scale for everything (D major pentatonic), so sounds that meet never clash; up is good, down is off or a warning
    return {
        'on': lay((0, v(74, .30, .8)), (.055, v(81, .40, 1))),
        'off': lay((0, v(78, .26, .8)), (.055, v(71, .36, .9))),
        'totem_self': lay((0, v(62, .9, 1)), (0, v(69, .9, .8)), (.07, v(74, .9, .9)), (.14, v(78, .9, .8)), (.21, v(86, 1.0, .7))),
        'totem': lay((0, v(83, .5, .9)), (.06, v(86, .6, .7))),
        'friend': lay((0, v(74, .4, .8)), (.09, v(78, .4, .8)), (.18, v(81, .6, .9))),
        'event': lay((0, v(76, .5, .9)), (.16, v(76, .6, .9))),
        'message': lay((0, v(81, .45, .9)), (.07, v(78, .5, .6))),
        'warning': lay((0, v(69, .45, 1)), (.13, v(66, .6, 1))),
        'capture': lay((0, v(86, .22, .5)), (.045, v(90, .35, .6))),
    }
SETS = {'glass': glass, 'wood': wood, 'silk': silk, 'drop': drop}
LEVEL = {'on': .16, 'off': .14, 'totem_self': .24, 'totem': .18, 'friend': .18, 'event': .18, 'message': .17, 'warning': .22, 'capture': .13}

def save(name, x, level):
    loud = np.sqrt(np.mean(x[:int(R * .25)] ** 2)); x = x / loud * level * .55
    top = np.max(np.abs(x)); x = x * min(1, .85 / top)
    raw = name + '.wav'
    with wave.open(raw, 'wb') as w:
        w.setnchannels(1); w.setsampwidth(2); w.setframerate(R); w.writeframes((x * 32767).astype('<i2').tobytes())
    subprocess.run(['ffmpeg', '-y', '-loglevel', 'error', '-i', raw, '-c:a', 'libvorbis', '-q:a', '4', name + '.ogg'], check=True)
    os.remove(raw); return os.path.getsize(name + '.ogg'), len(x) / R, top

listed = {}
for s, v in SETS.items():
    os.makedirs(os.path.join(OUT, 'sounds', 'chime', s), exist_ok=True)
    for name, x in events(v).items():
        save(os.path.join(OUT, 'sounds', 'chime', s, name), x, LEVEL[name] * (.8 if s in ('silk', 'drop') else 1))
        listed['chime.%s.%s' % (s, name)] = {'sounds': ['aether:chime/%s/%s' % (s, name)]}
with open(os.path.join(OUT, 'sounds.json'), 'w', encoding='utf-8', newline='\n') as f:
    json.dump(listed, f, indent=2)
    f.write('\n')
