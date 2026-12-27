"""Bake corrected *interior samples* of the 512px review animations.

Read a pristine pet3d pack. Write sparse lossless overrides, never edit input,
boundaries, phase exits or manifest. The affected indices and facial anchors
below belong to the 24 Hz registered drawings, before any retiming.
"""
import argparse
import json
from concurrent.futures import ThreadPoolExecutor
from functools import lru_cache
from pathlib import Path

import cv2
import numpy as np
from PIL import Image


HERE = Path(__file__).resolve().parent
PACK = HERE.parents[3] / "app/src/main/assets/pet3d"
LENGTHS = {
    "wave": 64, "groom": 125, "scratch": 83, "yawn": 64,
    "side_lie": 28, "side_to_lie": 28, "curl": 31, "uncurl": 36,
    "fall_asleep": 56, "wake": 57, "belly_up": 109, "lick_paw": 213,
    "stretch": 63, "lie": 43, "lie_to_stand": 42, "sit": 24, "stand_up": 21,
    "turn": 57, "turn_to_left": 57, "jump": 30, "jump_takeoff": 16,
    "land": 14, "hop": 26, "rebound": 34,
}
for k in ("jump", "jump_takeoff", "land", "rebound"):
    LENGTHS[k + "_right"] = LENGTHS[k]
# These resting silhouettes have no open space between
# the muzzle and paws. A depression in the alpha plane reveals the wallpaper.
REST = {"curl", "uncurl", "fall_asleep", "wake", "side_lie", "side_to_lie", "belly_up"}
# Nose positions on the turning dog. Four neighbouring exposures at each
# end of the head swivel accidentally contain a second nose and tongue.
NOSES = {7:(138,177), 8:(145,177), 9:(152,176), 10:(158,176), 11:(166,176),
         41:(345,176), 42:(351,175), 43:(356,173), 44:(362,171),
         45:(368,169), 46:(373,168)}
DONOR = {7:11, 8:11, 9:11, 10:11, 42:41, 43:41, 44:41, 45:46}


def smooth(t):
    t = np.clip(t, 0, 1)
    return t * t * (3 - 2 * t)


def disk(n):
    return cv2.getStructuringElement(cv2.MORPH_ELLIPSE, (n, n))


def principal(alpha, level):
    _, labels, stats, _ = cv2.connectedComponentsWithStats((alpha >= level).astype("u1"))
    return (labels == np.argmax(stats[1:, -1]) + 1).astype("u1")


@lru_cache(30)
def source(pack, name, frame):
    p = pack / name / f"{frame:05}.webp"
    q = cv2.imread(str(p), cv2.IMREAD_UNCHANGED)
    if q is None or q.shape != (512, 512, 4):
        raise ValueError(p)
    return q


def muzzle(pack, q, i):
    """Transfer the hidden cheek and lip from a nearby clean turn drawing.

    Registration is a rigid translation at the nose. Coverage belongs to
    the target silhouette until the snout clears the far cheek.
    """
    j = DONOR[i]
    x, y = NOSES[i]
    sx, sy = NOSES[j]
    sign = 1 if x < 256 else -1
    yy, xx = np.mgrid[-20:57, -54:55]
    view = q[y-20:y+57, x-54:x+55]
    art = source(pack, "turn", j)[sy-20:sy+57, sx-54:sx+55]
    gate = smooth((24 - xx * sign) / 16) * smooth((yy + 19) / 7) * smooth((55 - yy) / 9)
    cover = gate * smooth((art[:, :, 3].astype("f") - 12) / 120)
    view[:, :, :3] = np.rint(view[:, :, :3] + cover[:, :, None] *
                             (art[:, :, :3].astype("f") - view[:, :, :3]))
    if i in (43, 44, 45):
        # The outgoing profile had a small triangular nose beyond its cheek.
        profiles = {
            43: [379, 379, 379, 379, 379, 379, 378, 377, 376, 376],
            44: [376, 376, 376, 376, 376, 376, 375, 374, 373, 373],
            45: [373, 373, 373, 375, 377, 377, 374, 374, 371, 370],
        }
        boundary = np.interp(yy, [-20, -15, -11, -8, -4, 6, 13, 27, 38, 55], profiles[i])
        view[:, :, 3] = np.minimum(view[:, :, 3], np.rint(255*smooth((boundary-x-xx+2)/4)))
    if i == 45:
        # At profile the protruding tongue has air under its tip.
        a = view[:, :, 3]
        lip = smooth((yy-6)/7) * smooth((55-yy)/10) * smooth((xx+24)/12)
        # Pin the neck at its old position while the nose advances.
        neck = cv2.remap(art, (xx+54-5*smooth((yy-30)/14)).astype("f"),
                         (yy+20).astype("f"), cv2.INTER_LINEAR, borderMode=cv2.BORDER_REPLICATE)
        weight = lip * smooth((neck[:, :, 3].astype("f")-12)/120)
        view[:, :, :3] = np.rint(view[:, :, :3] + weight[:, :, None] *
                                 (neck[:, :, :3].astype("f") - view[:, :, :3]))
        a[:] = np.rint(a + lip*(neck[:, :, 3].astype("f") - a))


def turn_feet(q, i):
    """Clear the short bridge accidentally joining the two crossing paws."""
    yy, xx = np.mgrid[370:411, 205:271]
    toe, far, mid = (244, 249, 391) if i == 47 else (242, 257, 388)
    r = toe - 0.037 * (yy - mid)**2
    l = far + 0.28 * (yy - mid)
    gap = smooth((xx-r+1.25) / 2.5) * smooth((l-xx+1.25) / 2.5)
    strength = smooth((yy-372) / 6) * smooth((410-yy) / 6)
    a = q[370:411, 205:271, 3]
    a[:] = np.rint(a * (1 - gap * strength))


def plume(q):
    """Align the top and bottom tail plates at the original horizontal seam."""
    part = q[332:400, 383:441]
    y, x = np.mgrid[:68, :58].astype("f")
    edge = 57 - np.argmax(part[:, ::-1, 3] >= 128, axis=1)
    if np.min(edge[17:46]) < 8:
        return
    fit = cv2.GaussianBlur(edge[:, None].astype("f"), (1, 41), 6.5).ravel()
    dx = (edge - fit)[:, None] * smooth((23 - np.abs(y-32)) / 10)
    # Interior coat and natural wisps well away from the seam are unchanged.
    offset = dx * smooth((x - 2) / 16)
    part[:] = cv2.remap(part, (x + offset).astype("f"), y, cv2.INTER_LINEAR)


def bend(pack, q, j):
    """Use the continuous seated-groom trajectory instead of five held cel cuts."""
    q[:] = source(pack, "groom", j)
    if j == 11:
        # The far foreleg matte protrudes into the gap at this knee angle.
        y, x = np.mgrid[347:419, 211:261]
        right = 233 - 0.195*(y-355)
        clear = smooth((x-right+1.5)/3) * smooth((244-x)/3) * smooth((y-347)/8)
        a = q[347:419, 211:261, 3]
        a[:] = np.rint(a * (1-clear))
        y, x = np.mgrid[371:399, 244:281]
        edge = np.interp(y, [371, 377, 382, 387, 393, 398], [259, 271, 275, 268, 257, 249])
        a = q[371:399, 244:281, 3]
        a[:] = np.minimum(a, np.rint(255*smooth((x-edge+1.5)/3)))
    if j == 14:
        p = q[337:407, 337:427]
        closed = cv2.morphologyEx(p[:, :, 3], cv2.MORPH_CLOSE, disk(11))
        missing = (p[:, :, 3] < 125) & (closed > 140)
        p[:, :, :3] = cv2.inpaint(p[:, :, :3], missing.astype("u1"), 4, cv2.INPAINT_NS)
        p[:, :, 3] = closed
    if j == 15:
        # Register the next clean hip pose using the plume top and toe
        # anchors. One coat owns the entire silhouette on this exposure.
        y, x = np.mgrid[145:436, 213:443].astype("f")
        u = smooth((417-y)/213)
        donor = source(pack, "groom", 16)
        part = cv2.remap(donor, x-4*(1-u), y+12*u, cv2.INTER_LINEAR)
        gate = smooth((x-215)/33)[:, :, None]
        target = q[145:436, 213:443]
        target[:] = np.rint(target + gate * (part.astype("f") - target))
    if j in (15, 20):
        y, x = np.mgrid[379:423, 212:248]
        region = q[379:423, 212:248, 3]
        if j == 15:
            hole = smooth((x-(225-.17*(y-391)))/3)*smooth((233-x)/3)*smooth((y-387)/7)
        else:
            hole = smooth((x-223)/3)*smooth((234-x)/3)*smooth((y-403)/6)
        region[:] = np.rint(region * (1 - hole))


def jaw(pack, name, i, q):
    """Keep one continuous lower lip as the chin approaches the forepaws."""
    if name == "side_to_lie":
        i = 28-i
    elif name == "lick_paw":
        i = i-43 if i <= 71 else 171-i
    elif name != "side_lie" and name != "wake":
        return
    if name == "wake":
        track = {43:(87,370), 44:(88,362), 45:(88,352), 46:(89,340), 47:(90,330)}
    else:
        track = {14:(89,335), 15:(89,343), 16:(88,352),
                 17:(88,359), 18:(88,366), 19:(87,372)}
    if i not in track:
        return
    x, y = track[i]
    yy, xx = np.mgrid[3:49, -3:65]
    art = source(pack, "side_lie", 13)[330:376, 87:155]
    view = q[y+3:y+49, x-3:x+65]
    fade = smooth((yy-4)/5) * smooth((43-yy)/9) * smooth((63-xx)/13)
    # New underside of the chin contacts a paw, not transparent air.
    cover = fade * smooth((art[:, :, 3].astype("f") - 20) / 160)
    view[:, :, :3] = np.rint(view[:, :, :3] + cover[:, :, None] *
                             (art[:, :, :3].astype("f") - view[:, :, :3]))
    patch = q[365:395, 92:126, :3]
    yy, xx = np.mgrid[365:395, 92:126]
    light = (patch.min(axis=2) > 206) & (q[365:395, 92:126, 3] > 88)
    strength = smooth((yy-y-16)/6)*smooth((395-yy)/5)*smooth((126-xx)/8)
    weight = (light*strength*0.9)[:, :, None]
    patch[:] = np.rint(patch + weight*(q[365:395, 121:155, :3].astype("f") - patch))


def nose_edge(pack, q):
    """Rejoin the tiny translucent strip alongside the nose during a curl."""
    p = q[375:405, 66:136]
    _, _, stats, _ = cv2.connectedComponentsWithStats(
        ((p[:, :, 3] > 180) & (p[:, :, :3].mean(axis=2) < 110)).astype("u1"))
    items = [s for s in stats[1:] if s[-1] > 95]
    if len(items) != 1:
        return
    x, y, w, h, _ = items[0]
    if not 12 <= x < 37:
        return
    yy, xx = np.mgrid[:30, :70]
    line = x-3.5 + (yy-y-h/2)**2 * .026
    cover = smooth((xx-line+1.5)/3)*smooth((x+2-xx)/2)*smooth((yy-1)/4)*smooth((29-yy)/4)
    ridge = cv2.morphologyEx(p[:, :, 3], cv2.MORPH_CLOSE, disk(9))
    join = smooth((xx-x+10)/4)*smooth((x+2-xx)/2)*smooth(yy/5)*smooth((29-yy)/4)
    cover = np.maximum(cover, join * ridge / 255)
    # Register the neighbouring continuous rim at its actual nose width.
    # The iris and central nose detail always remain on the target drawing.
    donor = source(pack, "curl", 11)
    aligned = cv2.remap(donor, (119+(xx-x)*22/w).astype("f"),
                        (383+(yy-y)*20/h).astype("f"), cv2.INTER_LINEAR)
    strength = smooth((x+3-xx)/4)*smooth((xx-x+10)/4)*smooth((yy-1)/4)*smooth((29-yy)/4)
    strength = np.maximum(strength, ((cover > 0) & (p[:, :, 3] < 180)).astype("f"))
    p[:, :, :3] = np.rint(p[:, :, :3] + strength[:, :, None] *
                          (aligned[:, :, :3].astype("f") - p[:, :, :3]))
    p[:, :, 3] = np.maximum(p[:, :, 3], np.rint(cover*252))


def adjust(pack, name, i, q):
    if name == "wave":
        j = min(i, LENGTHS[name]-i)
        if j <= 7:
            bend(pack, q, (0, 1, 4, 7, 10, 13, 16, 20)[j])
        elif j >= 10 and not 19 <= i < 45:
            plume(q)
    elif name == "sit":
        if i == 1:
            return  # small anticipatory weight shift before the hocks flex
        bend(pack, q, i-1)
    elif name == "stand_up":
        bend(pack, q, 21-i)
    elif name == "groom":
        j = min(i, LENGTHS[name]-i)
        if j <= 21:
            bend(pack, q, j)
    elif name == "belly_up" and i >= 106:
        # The returning muzzle has a transparent hole through the cheek.
        # These identical authored positions also occur on entry.
        q[:] = source(pack, name, 109-i)
    jaw(pack, name, i, q)
    if name in ("curl", "uncurl", "fall_asleep") or (name == "wake" and i < 36):
        nose_edge(pack, q)
    if name in ("turn", "turn_to_left"):
        j = i if name == "turn" else 57-i
        if j in DONOR:
            muzzle(pack, q, j)
        if j in (47, 48):
            turn_feet(q, j)


def coat(q, resting):
    """Remove unlinked coverage, then repair only dips *inside* the coat."""
    a = q[:, :, 3]
    solid = principal(a, 155)
    core = cv2.morphologyEx(solid, cv2.MORPH_OPEN, disk(5))
    # Keep normal subpixel hairs intact within 2.5 px of the coat. Remove
    # transparent illustration residue and detached parallel outlines.
    dist = cv2.distanceTransform(1-core, cv2.DIST_L2, 5)
    linked = (core > 0).astype("u1")
    fringe = (a >= 12).astype("u1")
    for _ in range(5):
        linked = cv2.dilate(linked, disk(3)) & fringe
    gap = cv2.distanceTransform(1-linked, cv2.DIST_L2, 3)
    fade = np.maximum(smooth((dist-2.5) / 4.5), smooth((gap-0.9) / 2.9))
    a[:] = np.rint(a * (1-fade))
    # Gray-scale closing catches hidden alpha troughs in otherwise opaque
    # artwork. Restrict repairs to the inside of the silhouette so open
    # spaces between feet and the curled tail cannot be bridged.
    closed = cv2.morphologyEx(a, cv2.MORPH_CLOSE, disk(13))
    inside = cv2.erode(closed, disk(5))
    if resting:
        air = (closed < 148).astype("u1")
        cv2.floodFill(air, None, (0, 0), 2)
        inside[air == 1] = 250
        # Fill short coverage valleys between the turning nose and the paw.
        # Both sides must already belong to the same painted silhouette.
        v = a[370:409, 68:142]
        bridge = np.minimum(np.maximum.accumulate(v, axis=1), np.maximum.accumulate(v[:, ::-1], axis=1)[:, ::-1])
        inside[370:409, 68:142] = np.maximum(inside[370:409, 68:142], bridge)
    else:
        inside[cv2.erode(solid, disk(3)) == 0] = 0
    need = (inside >= 239) & (a < 246)
    if need.any():
        missing = need & (a < 166)
        if missing.any():
            q[:, :, :3] = cv2.inpaint(q[:, :, :3], missing.astype("u1"), 3, cv2.INPAINT_NS)
        a[need] = np.maximum(a[need], np.minimum(inside[need], 252))
    # Filter only steep one-pixel cuts, never uniformly soften the drawing.
    border = cv2.morphologyEx(a, cv2.MORPH_GRADIENT, disk(3))
    cut = (border >= 193) & (dist < 2.5)
    if cut.any():
        soft = cv2.GaussianBlur(a, (5, 5), 0.82)
        new = cut & (a < 20)
        if new.any():
            # Recover hair colour from premultiplied coverage before exposing
            # formerly transparent pixels. Black hidden RGB creates dark rims.
            premul = q[:, :, :3].astype("f") * a[:, :, None]
            rgb = cv2.GaussianBlur(premul, (5, 5), .82)
            rgb = rgb[new] / np.maximum(soft[new, None], 1)
            q[new, :3] = np.rint(rgb.clip(0, 255))
        a[cut] = soft[cut]
    q[a == 0, :3] = 0


def bake(pack, out, task):
    name, i = task
    raw = source(pack, name, i)
    q = raw.copy()
    adjust(pack, name, i, q)
    coat(q, name in REST or (name == "lick_paw" and 43 < i < 170))
    if name in ("lick_paw", "stretch", "lie_to_stand"):
        # The shared shoulder transition has a single detached fleck.
        a = q[:, :, 3]
        q[(a >= 128) & (principal(a, 128) == 0)] = 0
    if np.array_equal(q, raw):
        return 0
    path = out / name / f"{i:05}.webp"
    Image.fromarray(cv2.cvtColor(q, cv2.COLOR_BGRA2RGBA)).save(
        path, lossless=True, exact=True, method=1)
    return 1


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--input", type=Path, default=PACK)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--workers", type=int, default=4)
    parser.add_argument("clips", nargs="*", default=list(LENGTHS))
    a = parser.parse_args()
    pack, out = a.input.resolve(), a.output.resolve()
    if out == pack or pack in out.parents:
        raise ValueError("Output must be separate from the original pack")
    manifest = json.loads((pack/"manifest.json").read_text(encoding="utf8"))
    clips = {c["id"]: c for c in manifest["clips"]}
    tasks = []
    for name in a.clips:
        c = clips[name]
        n = LENGTHS[name]
        if "phaseEntry" in c or len(c["frameSha256"]) != n:
            raise ValueError(name)
        (out/name).mkdir(parents=True, exist_ok=True)
        for i in range(1, n):
            if name.startswith("jump") and i == 16:
                continue  # shared with land/00000.webp
            tasks.append((name, i))
    cv2.setNumThreads(1)
    with ThreadPoolExecutor(max_workers=a.workers) as pool:
        count = sum(pool.map(lambda task: bake(pack, out, task), tasks))
    print(f"Staged {count} interior samples in {out}")


if __name__ == "__main__":
    main()
