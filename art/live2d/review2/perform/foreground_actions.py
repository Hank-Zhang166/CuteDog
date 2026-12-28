"""Whole-dog wave and vertical hop. Both routes preserve their old 24-Hz joins."""

import argparse, os, shutil, sys
from functools import lru_cache
from pathlib import Path
import cv2
import numpy as np
from PIL import Image
from scipy.interpolate import RBFInterpolator

HERE = Path(__file__).resolve().parent
POSES = HERE.parents[1] / "poses"
Y, X = np.mgrid[:512, :512].astype("f")
GY, GX = np.mgrid[:519:5, :519:5]
GRID = np.column_stack((GX.ravel(), GY.ravel()))
STATIC = np.array(
    [
        (-30, -30),
        (256, -35),
        (545, -30),
        (-25, 245),
        (550, 245),
        (-30, 545),
        (256, 545),
        (545, 545),
    ],
    float,
)


def ease(x):
    x = np.clip(x, 0, 1)
    return x * x * (3 - 2 * x)


def pm(a):
    a = np.asarray(a, dtype="f") / 255
    a[:, :, :3] *= a[:, :, 3:]
    return a


def straight(a):
    return np.uint8(
        np.round(
            255
            * np.clip(
                np.dstack((a[:, :, :3] / np.maximum(a[:, :, 3:], 1e-7), a[:, :, 3])),
                0,
                1,
            )
        )
    )


def rem(im, x, y):
    return cv2.remap(
        im,
        x.astype("f"),
        y.astype("f"),
        cv2.INTER_LINEAR,
        borderMode=cv2.BORDER_CONSTANT,
    )


def over(a, b):
    return a + (1 - a[:, :, 3:]) * b


# Both eyes, nose, lip corner/chin, both ears, front/back of shoulder,
# lifted paw, wrist and elbow. Its grounded counterpart has separate pins.
MARKS = {
    "sit": [
        (131, 144),
        (157, 151),
        (111, 165),
        (163, 178),
        (128, 199),
        (163, 80),
        (205, 83),
        (141, 248),
        (242, 226),
        (144, 412),
        (154, 391),
        (156, 315),
    ],
    "A": [
        (177, 128),
        (211, 136),
        (156, 154),
        (218, 169),
        (177, 193),
        (220, 49),
        (265, 53),
        (159, 261),
        (310, 231),
        (124, 374),
        (148, 352),
        (178, 310),
    ],
    "B": [
        (176, 129),
        (215, 141),
        (162, 157),
        (216, 174),
        (179, 200),
        (219, 48),
        (267, 53),
        (162, 266),
        (310, 231),
        (122, 267),
        (135, 290),
        (167, 325),
    ],
    "C": [
        (193, 131),
        (238, 147),
        (191, 161),
        (239, 179),
        (203, 209),
        (222, 47),
        (274, 54),
        (168, 267),
        (306, 231),
        (119, 201),
        (128, 229),
        (155, 278),
    ],
}
FIXED = np.array(
    [
        (197, 417),
        (205, 392),
        (203, 350),
        (263, 417),
        (305, 404),
        (310, 358),
        (367, 277),
        (394, 359),
    ],
    float,
)


def feature_points(p):
    extra = []
    for index, offsets in [
        (0, [(-3, 0), (3, 0)]),
        (1, [(-6, -2), (6, 1)]),
        (2, [(-7, 0), (6, 0), (0, 5)]),
        (3, [(-5, 1), (3, 1)]),
        (9, [(-8, -2), (7, -4), (2, 9)]),
    ]:
        extra.extend(p[index] + ofs for ofs in offsets)
    # On rising, both front paws are free. Use the hind feet as the only
    # floor constraints and lock a small patch around the second set of pads.
    if len(p) > 12:
        extra.extend(p[12] + ofs for ofs in [(-9, 0), (7, 0), (0, 9)])
        return np.vstack((p, extra, STATIC))
    return np.vstack((p, extra, FIXED, STATIC))


def field(now, rest):
    model = RBFInterpolator(now, rest - now, kernel="thin_plate_spline", smoothing=2.2)
    d = model(GRID).reshape(GX.shape + (2,)).astype("f")
    return rem(d, X / 5, Y / 5)


def warp(im, now, rest):
    df = field(feature_points(now), feature_points(rest))
    if len(now) > 12:
        # Each pad follows its own wrist as a rigid contact surface. Free
        # the outside edge of the fur gradually towards the elbow.
        for j in (9, 12):
            a = rest[j+1] - rest[j]
            b = now[j+1] - now[j]
            angle = np.arctan2(a[1], a[0]) - np.arctan2(b[1], b[0])
            c, s = np.cos(angle)-1, np.sin(angle)
            dx, dy = X - now[j,0], Y - now[j,1]
            rigid = np.stack((c*dx - s*dy, s*dx + c*dy), axis=-1) + rest[j] - now[j]
            w = ease((35 - np.hypot(dx, dy))/15)
            df += w[:, :, None] * (rigid - df)
    return rem(im, X + df[:, :, 0], Y + df[:, :, 1])


def distance(a):
    m = (a > 0.5).astype("u1")
    return cv2.distanceTransform(m, cv2.DIST_L2, 5) - cv2.distanceTransform(
        1 - m, cv2.DIST_L2, 5
    )


def registered(atlas, neutral):
    base = pm(neutral)
    # The hidden limb must vacate its old ground contact. The planted right
    # foreleg retains its own anatomical boundary, foot and original painting.
    edge = np.interp(
        Y,
        [285, 302, 323, 346, 369, 385, 397, 408, 420, 429],
        [170, 179, 184, 188, 186, 181, 174, 170, 172, 183],
    )
    ground = base * ease((X - edge + 0.7) / 1.4)[:, :, None]
    regs = {"sit": base}
    marks = {"sit": np.array(MARKS["sit"], float)}
    cell = atlas.width // 3
    ratio = 0.82
    dx, dy = 8, 41
    for k, n in enumerate(["A", "B", "C"]):
        im = pm(atlas.crop((k * cell, 0, (k + 1) * cell, cell)))
        layer = rem(
            im, (X - dx) / ratio * (cell / 512), (Y - dy) / ratio * (cell / 512)
        )
        q = np.array(MARKS[n], float) * ratio + [dx, dy]
        # Keep the one painted raised limb down to its actual sole, while the
        # photographed extra ground footprint behind it is removed.
        if n == "A":
            curl = [
                (306, 70),
                (326, 122),
                (335, 153),
                (338, 169),
                (344, 180),
                (349, 184),
            ]
        elif n == "B":
            curl = [
                (280, 81),
                (299, 101),
                (318, 121),
                (326, 136),
                (331, 148),
                (335, 159),
                (340, 171),
                (345, 180),
                (352, 185),
            ]
        else:
            curl = [
                (260, 79),
                (281, 97),
                (295, 112),
                (307, 133),
                (313, 147),
                (319, 161),
                (325, 172),
                (333, 180),
                (345, 185),
            ]
        pts = curl + [
            (368, 186),
            (384, 182),
            (396, 175),
            (408, 170),
            (425, 173),
            (433, 180),
        ]
        border = np.interp(Y, *np.asarray(pts).T)
        keep = ease((X - border + 1.2) / 2.4)
        if n == "A":
            split = np.interp(
                Y,
                [305, 320, 330, 335, 340, 348, 358, 368, 378],
                [131, 143, 153, 161, 151, 141, 137, 131, 108],
            )
            moving = ease((split - X + 1.2) / 2.4) * (1 - ease((Y - 363) / 7))
            keep = np.maximum(keep, moving)
        layer *= keep[:, :, None]
        w = ease((Y - 346) / 36) * ease((X - border - 1) / 8)
        den = (1 - w) * layer[:, :, 3] + w * ground[:, :, 3]
        a = np.where(w < 0.5, layer[:, :, 3], ground[:, :, 3])
        common = (layer[:, :, 3] > 0.88) & (ground[:, :, 3] > 0.88)
        a = np.where(common, den, a)
        rgb = (
            layer[:, :, :3] * (1 - w[:, :, None]) + ground[:, :, :3] * w[:, :, None]
        ) / np.maximum(den[:, :, None], 1e-7)
        regs[n] = np.dstack((rgb * a[:, :, None], a)).astype("f")
        marks[n] = q
    return regs, marks


def between(a, b, pa, pb, t):
    if t <= 0:
        return a
    if t >= 1:
        return b
    q = (1 - t) * pa + t * pb
    qa, qb = warp(a, q, pa), warp(b, q, pb)
    aa, bb = qa[:, :, 3], qb[:, :, 3]
    av = (1 - t) * aa + t * bb
    contour = np.clip(0.5 + (1 - t) * distance(aa) + t * distance(bb), 0, 1)
    w = ease(np.abs(aa - bb) / 0.67)
    aout = av + (contour - av) * w
    rgb = (qa[:, :, :3] * (1 - t) + qb[:, :, :3] * t) / np.maximum(av[:, :, None], 1e-7)
    # A single sharp registration owns the eyes/nose and paw pads at every
    # frame. Their texture never dissolves into an offset duplicate.
    owner = qa if t < 0.5 else qb
    opaque = (qa[:, :, 3] > 0.94) & (qb[:, :, 3] > 0.94)
    masks = np.zeros_like(X)
    landmarks = [(0, 6, 5), (1, 10, 7), (2, 12, 9), (3, 8, 6), (9, 15, 13)]
    if len(q) > 12:
        # The second paw turns from claws to pads in profile. Keep the
        # complete paw with its owner instead of dissolving through it.
        landmarks += [(12, 27, 25), (9, 21, 20), (2, 26, 17), (3, 18, 12)]
    for i, rx, ry in landmarks:
        cx, cy = q[i]
        masks = np.maximum(
            masks, ease((1.45 - ((X - cx) / rx) ** 2 - ((Y - cy) / ry) ** 2) / 0.65)
        )
    masks *= opaque
    rgb = (
        rgb * (1 - masks[:, :, None])
        + owner[:, :, :3] / np.maximum(owner[:, :, 3:], 1e-7) * masks[:, :, None]
    )
    return np.dstack((rgb * aout[:, :, None], aout)).astype("f")


def seat_bridge(directory, indices):
    """Sample the six approved sitting drawings through one moving surface."""
    sources = [
        pm(Image.open(directory / f"{i:05}.webp").convert("RGBA")) for i in indices
    ]
    dis = cv2.DISOpticalFlow_create(cv2.DISOPTICAL_FLOW_PRESET_MEDIUM)
    dis.setFinestScale(0)

    def grey(a):
        q = a[:, :, :3] + (1 - a[:, :, 3:]) * np.array([0.22, 0.29, 0.36])
        return cv2.cvtColor(
            np.uint8(np.rint(np.clip(q, 0, 1) * 255)), cv2.COLOR_RGB2GRAY
        )

    pairs = {}

    def draw(t):
        v = 5 * ease(t)
        j = min(4, int(v))
        u = float(v - j)
        a, b = sources[j : j + 2]
        if u < 1e-5:
            return a
        if u > 1 - 1e-5:
            return b
        right = u > 0.5
        if (j, right) not in pairs:
            pairs[j, right] = dis.calc(
                grey(b if right else a), grey(a if right else b), None
            )
        flow = pairs[j, right]
        frac = (1 - u) if right else u
        delta = flow
        for _ in range(3):
            delta = rem(flow, X - frac * delta[:, :, 0], Y - frac * delta[:, :, 1])
        return rem(
            b if right else a, X - frac * delta[:, :, 0], Y - frac * delta[:, :, 1]
        )

    return draw


def floor_release(a, b, pa, pb, t):
    """Lift a grounded forepaw over the newly revealed rear paw.

    The toes overlap at takeoff. A single displacement field there would try
    to pin and lift the same texel. Keep the chest and supporting feet in a
    common coordinate system, and rotate the free paw around its own wrist.
    """
    p = pa + t * (pb - pa)

    def marks(q):
        return feature_points(np.delete(q, [12, 13, 14], axis=0))

    def torso(im, pins):
        d = field(marks(p), marks(pins))
        return rem(im, X + d[:, :, 0], Y + d[:, :, 1])

    # The seated painting has the uncovered chest, the next one the
    # uncovered hocks. Join them within the coat, under the moving elbow.
    chest, lower = torso(a, pa), torso(b, pb)
    line = 321 - 12 * ease((X - 248) / 35)
    w = ease((line - Y) / 14)
    body = lower + w[:, :, None] * (chest - lower)
    x = 198 + 6*t - 14*np.sin(np.pi*t)
    y = 412 - 120*ease(t)

    if t < .45:
        # Keep the sole unscaled. Bend from the elbow into the shoulder.
        u = X - x
        v = Y - y
        sx = 198 + u + (x - 198) * ease((-v - 18) / 80)
        sy = 412 + v + (y - 412) * ease((-v - 20) / 100)
        left = np.interp(sy, [305, 335, 370, 391, 408, 425], [166, 184, 187, 184, 172, 176])
        right = np.interp(sy, [305, 336, 374, 415, 427], [264, 248, 234, 226, 222])
        m = ease((sx-left+1)/3)*ease((right-sx+4)/8)*ease((sy-302)/31)
        arm = rem(a, sx, sy)
    else:
        # The curled forearm follows a circular arc, never a vertical stretch.
        angle = (1-t)*1.7
        c, s = np.cos(angle), np.sin(angle)
        sx = 204 + c*(X-x) - s*(Y-y)
        sy = 292 + s*(X-x) + c*(Y-y)
        palm = ((sx-205)/22)**2 + ((sy-292)/20)**2
        elbow = ((sx-240)/43)**2 + ((sy-288)/31)**2
        m = np.maximum(ease((1.12-palm)/.35), ease((1.09-elbow)/.62))
        arm = rem(b, sx, sy)
    return over(arm * m[:, :, None], body)


def standing_wave(dest):
    """Raise the hips, unfold both hocks and wave above the chest.

    These three paintings expose the belly and second hind paw that are
    hidden in the seated atlas. Map all of them onto the same floor contacts.
    Frames 18 and 45 are the original seated anchors.
    """
    sheet = pm(Image.open(HERE / "stand-wave.png").convert("RGBA"))
    # Eyes, nose, mouth, chin, ear tips, shoulder line, two paw/wrist/elbow
    # chains, both hind feet, knee and three points on the curled tail.
    seated = np.array([
        (166,149),(203,163),(165,173),(201,188),(166,209),(198,78),(248,94),
        (143,260),(263,229),(105,206),(112,233),(135,273),
        (198,412),(206,389),(213,344),(198,413),(267,413),
        (288,345),(331,260),(401,350),(353,406),
    ], float)
    lifted = [
        [(298,257),(351,281),(291,290),(352,313),(285,346),(360,157),(439,200),
         (233,406),(430,386),(188,321),(191,358),(203,417),
         (319,486),(327,521),(362,539),(313,676),(430,678),
         (472,563),(519,401),(604,535),(550,626)],
        [(1019,132),(1077,156),(1016,165),(1078,189),(1010,223),(1070,29),(1156,71),
         (971,299),(1142,284),(898,195),(904,234),(921,301),
         (1041,345),(1049,373),(1081,399),(982,672),(1125,679),
         (1133,539),(1213,356),(1273,452),(1228,521)],
        [(1745,116),(1804,140),(1746,145),(1797,171),(1745,200),(1801,14),(1887,59),
         (1696,280),(1864,263),(1644,175),(1652,217),(1663,274),
         (1812,234),(1796,267),(1796,322),(1731,667),(1827,671),
         (1824,524),(1917,328),(1979,435),(1928,499)],
    ]
    poses = {}
    for key, scale, left, floor, points in zip(
        ("gather", "up", "reach"), (.625, .592, .586), (313,982,1731), (697,697,694), lifted
    ):
        pixels = rem(sheet, (X - 198) / scale + left, (Y - 426) / scale + floor)
        # Reject stray coverage from the adjacent atlas cells.
        pixels[(X < 61) | (X > 439)] = 0
        pins = (np.array(points, float) - [left,floor]) * scale + [198,426]
        grounded = pins.copy()
        grounded[15:17] = seated[15:17]
        poses[key] = warp(pixels, grounded, pins), grounded

    for key, i in (("start", 18), ("end", 45)):
        poses[key] = pm(Image.open(dest / f"{i:05}.webp").convert("RGBA")), seated

    # On the second beat open the waving arm round the elbow, countering
    # the movement with the torso. The planted toes stay exactly in place.
    art, top = poses["reach"]
    swing = top.copy()
    swing[:9] += [5,3]
    for j, angle in [(9,-.32), (12,.24)]:
        limb = top[j:j+2] - top[j+2]
        c, s = np.cos(angle), np.sin(angle)
        swing[j:j+2] = limb @ [[c,s],[-s,c]] + top[j+2]
    swing[18:] += [8,-4]
    poses["open"] = warp(art, swing, top), swing
    keys = [(18,"start"), (22,"gather"), (26,"up"), (30,"reach"),
            (33,"open"), (36,"reach"), (39,"up"), (42,"gather"), (45,"end")]
    for (f0, src), (f1, dst) in zip(keys, keys[1:]):
        a, pa = poses[src]
        b, pb = poses[dst]
        for frame in range(max(19, f0), f1):
            t = (frame - f0) / (f1 - f0)
            blend = ease(t) if src in ("reach","open") and dst in ("open","reach") else t
            if src == "start":
                v = floor_release(a, b, pa, pb, t)
            elif dst == "end" and t:
                v = floor_release(b, a, pb, pa, 1-t)
            elif not t:
                v = a
            else:
                # Only one owner for each contour. At the top of the wave,
                # resample directly from the reach painting in either direction.
                q = pa + blend * (pb - pa)
                art, rest = poses["reach"] if "open" in (src, dst) else (
                    (a, pa) if t < .5 else (b, pb))
                if {src, dst} == {"gather", "up"}:
                    # The hocks unfold above the fixed toes. Track the inner
                    # contour of each leg separately as daylight opens up.
                    bent = np.array([(200,390), (253,390), (259,390), (324,390),
                                     (230,415), (235,415), (309,415)])
                    raised = np.array([(200,380), (240,380), (262,380), (310,380),
                                       (219,415), (242,415), (287,415)])
                    rise = t if src == "gather" else 1-t
                    q = np.vstack((q, bent + rise * (raised - bent)))
                    rest = np.vstack((rest, raised if rise >= .5 else bent))
                if {src, dst} == {"up", "reach"}:
                    # The wrist turns over. Roll a single pad and allow the
                    # elbow to follow instead of folding the coat over it.
                    shift = q[12] - rest[12]
                    q[13:15] = rest[13:15] + shift * [[.88], [.42]]
                v = warp(art, q, rest)
                if {src, dst} == {"up", "reach"} and art is poses["reach"][0]:
                    # Revealed cheek fur comes from the lowered arm pose.
                    # Do not stretch the upper border of the raised palm
                    # into that patch while the pads turn towards us.
                    up, low = poses["up"]
                    torso = q.copy()
                    torso[12:15] = low[12:15]
                    face = warp(up, torso, low)
                    u, h = X - q[12, 0], Y - q[12, 1]
                    side = ease((58 - abs(u)) / 26)
                    cheek = side * ease((-h - 14) / 8) * ease((h + 68) / 22)
                    v += cheek[:, :, None] * (face - v)
                    fixed = rem(art, X - shift[0], Y - shift[1])
                    palm = ease((1.35 - (u / 25)**2 - (h / 24)**2) / .42)
                    v += palm[:, :, None] * (fixed - v)
            Image.fromarray(straight(v)).save(dest / f"{frame:05}.webp", lossless=True, method=1, exact=True)


def wave(base, dest):
    dest.mkdir(exist_ok=True, parents=True)
    atlas = Image.open(HERE / "wave-reference.png").convert("RGBA")
    reg, m = registered(atlas, Image.open(base / "00008.webp").convert("RGBA"))
    reg["end"] = pm(Image.open(base / "00040.webp").convert("RGBA"))
    m["end"] = m["sit"]
    keys = [
        (8, "sit"),
        (12, "A"),
        (15, "B"),
        (18, "C"),
        (29, "C"),
        (33, "B"),
        (37, "A"),
        (40, "end"),
    ]
    settle = seat_bridge(base, [0, 1, 3, 4, 6, 8])
    rise = seat_bridge(base, [48, 46, 45, 43, 42, 40])
    for src in sorted(base.glob("*.webp")):
        i = int(src.stem)
        if 18 < i < 29:
            continue
        out = dest / f"{i if i <= 18 else i+16:05}.webp"
        if i in (0, 8, 40, 48):
            shutil.copyfile(src, out)
            continue
        if i < 8 or i > 40:
            v = settle(i / 8) if i < 8 else rise((48 - i) / 8)
            Image.fromarray(straight(v)).save(out, lossless=True, method=1, exact=True)
            continue
        (f0, s), (f1, e) = next(
            (a, b) for a, b in zip(keys, keys[1:]) if a[0] <= i <= b[0]
        )
        t = (i - f0) / (f1 - f0)
        v = between(reg[s], reg[e], m[s], m[e], t)
        Image.fromarray(straight(v)).save(out, lossless=True, method=1, exact=True)
    standing_wave(dest)


def hop(dest):
    sys.path.insert(0, str(HERE.parent / "gait"))
    import locomotion as gait
    import math

    dest.mkdir(exist_ok=True, parents=True)
    rig = gait.Renderer()
    for i in range(27):
        st = gait.neutral()
        b = st["b"]
        st["stride"] = gait.B(i / 26)
        def beat(t, start, peak, end):
            phase = (t - start) / (peak - start) if t < peak else (end - t) / (end - peak)
            return gait.unit(np.clip(phase, 0, 1))

        spring = beat(i, 4, 8, 13)
        brace = beat(i, 14, 18, 22)
        lift = 0.0
        if i < 7:
            u = i / 7
            b["cy"] = 13 * gait.B(u) - 1.6 * gait.unit(u)
            b["head"] = -0.042 * gait.B(u)
        elif i <= 19:
            u = (i - 7) / 12
            lift = 63 * 4 * u * (1 - u)
            b["cy"] = -1.6 - 0.97 * lift
            b["tail"] = 0.13 * gait.B(u)
            b["head"] = -0.036 * gait.B(u)
        else:
            u = (i - 19) / 7
            b["cy"] = -1.6 * (1 - gait.unit(u)) + 14 * gait.B(u)
        b["angle"] = .067 * spring - .065 * brace
        b["head"] += .045 * spring - .06 * brace
        for k, points in gait.LEG.items():
            # The forefeet leave first and reach ahead for landing. The
            # rear pair push, gather under the belly, then settle last.
            phase = i + (.35 if k[1] == "f" else -.35)
            if k[0] == "f":
                fold = beat(phase, 4, 11, 17)
                stretch = beat(phase, 10, 15, 19)
                dx, dy = 7 * fold - 29 * stretch, 32 * fold + 17 * stretch
                angle = -.45 * fold + .40 * stretch
            else:
                kick = beat(phase, 7, 10, 14)
                fold = beat(phase, 10, 15, 21)
                dx, dy = 9 * kick - 16 * fold, 7 * kick + 24 * fold
                angle = -.16 * kick + .31 * fold
            toe = points[-1] + gait.z(dx, -lift - dy)
            st["legs"][k] = (toe, lift + dy < 0.05, angle, 0)
        st["neutral"] = i in (0, 1, 25, 26)
        Image.fromarray(rig.render(st)).save(
            dest / f"{i:05}.webp", lossless=True, method=1, exact=True
        )


if __name__ == "__main__":
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("base", type=Path)
    p.add_argument("output", type=Path)
    p.add_argument("names", nargs="*", default=["wave", "hop"])
    a = p.parse_args()
    if "wave" in a.names:
        wave(a.base / "wave", a.output / "wave")
    if "hop" in a.names:
        hop(a.output / "hop")
