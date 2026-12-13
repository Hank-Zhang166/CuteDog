"""Measure only the rigid part of small head motions on the original artwork.

Large poses, contact, legs and the alpha boundary are never tracked. The four
authored turns use analytic Cubism keys. Other small nods use a single least
squares rotation and translation from interior details, rejecting occlusions.
"""
import gzip
import hashlib
import json
import math
from pathlib import Path
import struct
import sys

import cv2
import numpy as np

ROOT = Path(__file__).resolve().parents[4]
ASSETS = ROOT / "app/src/main/assets"
OUT = ROOT / "app/src/main/res/raw/coat_motion.gz"
sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "perform"))
import skull

cv2.setNumThreads(1)
CLIPS = set("expect request_pet seek follow call tilt focus soothe pet_head cuddle "
            "happy excited shy startled sleepy nuzzle relax".split())
PIVOT = np.array([144., 176.])
ZERO = (0., 0., 0.)


def keyed(a, b):
    x, y, r = skull.pose(a)
    u, v, s = skull.pose(b)
    c, d = math.cos(s - r), math.sin(s - r)
    return u - c*x + d*y, v - d*x - c*y, s - r


def surface(path):
    source = cv2.imread(str(ASSETS / path), cv2.IMREAD_UNCHANGED)[:270, :260]
    mask = cv2.erode((source[:, :, 3] >= 240).astype("uint8"), np.ones((9, 9), "uint8"))
    mask[:108, :] = mask[230:, :] = mask[:, 185:] = 0
    image = cv2.cvtColor(source, cv2.COLOR_BGRA2GRAY)
    return image, mask


def fit(a, b):
    # Kabsch fit with no scale term. Blinking, tongue movement and ear flicks
    # cannot individually change the span or aspect ratio of the muzzle.
    ac, bc = a.mean(0), b.mean(0)
    x, y = (a - ac).T
    u, v = (b - bc).T
    angle = math.atan2(x @ v - y @ u, x @ u + y @ v)
    c, s = math.cos(angle), math.sin(angle)
    rotation = np.array([[c, s], [-s, c]])
    delta = (PIVOT - ac) @ rotation + bc - PIVOT
    errors = np.linalg.norm((a - ac) @ rotation + bc - b, axis=1)
    return (*delta, angle), errors


def measured(src, dst):
    a, mask = src
    b, other = dst
    p = cv2.goodFeaturesToTrack(a, 70, .012, 5., mask=mask)
    if p is None or len(p) < 6:
        return ZERO
    q, ok, err = cv2.calcOpticalFlowPyrLK(a, b, p, None, winSize=(15, 15), maxLevel=2)
    r, back, _ = cv2.calcOpticalFlowPyrLK(b, a, q, None, winSize=(15, 15), maxLevel=2)
    xy = np.int32(np.rint(q[:, 0])).clip(0, [other.shape[1] - 1, other.shape[0] - 1])
    keep = ((ok & back & (err < 14)).ravel().astype(bool) &
            (np.linalg.norm(p - r, axis=2).ravel() < .55) & (other[xy[:, 1], xy[:, 0]] > 0))
    p, q = p[keep, 0], q[keep, 0]
    if len(p) < 6:
        return ZERO
    _, error = fit(p, q)
    p, q = p[error < 1.35], q[error < 1.35]
    if len(p) < 6 or np.ptp(p[:, 0]) < 28:
        return ZERO
    step, error = fit(p, q)
    x, y, angle = step
    if np.median(error) > .8 or math.hypot(x, y) > 12 or abs(angle) > .09:
        return ZERO
    return step


def run():
    manifest = (ASSETS / "pet3d/manifest.json").read_bytes()
    clips = {c["id"]: c for c in json.loads(manifest)["clips"]}
    records = {}
    for name in sorted(CLIPS.union(skull.LOOKS)):
        c = clips[name]
        assert not c["canTravel"] and c["entryPose"] == c["exitPose"] == "stand_left"
        paths = c["frames"]
        if name in skull.LOOKS:
            keys = skull.angles(name)
            assert len(keys) == len(paths) + 1
            records[name] = [keyed(a, b) for a, b in zip(keys, keys[1:])]
        else:
            rows = []
            a = surface(paths[0])
            for p in paths[1:] + paths[:1]:
                b = surface(p)
                rows.append(measured(a, b))
                a = b
            records[name] = rows
    with OUT.open("wb") as raw, gzip.GzipFile(fileobj=raw, filename="", mode="wb", mtime=0) as out:
        out.write(b"CDM2" + hashlib.sha256(manifest).digest())
        out.write(struct.pack(">H", len(records)))
        for name, rows in records.items():
            out.write(struct.pack(">H", len(name)) + name.encode("ascii") + struct.pack(">H", len(rows)))
            for x, y, roll in rows:
                out.write(struct.pack(">hhh", round(x * 256), round(y * 256), round(roll * 100000)))
    print(len(records), sum(len(v) for v in records.values()), OUT.stat().st_size)


if __name__ == "__main__":
    run()
