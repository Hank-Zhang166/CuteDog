"""Sample Cubism ParamHeadYaw with one rigid facial plane and a flexible ruff."""
from pathlib import Path
import json
import math
import cv2
import numpy as np
from PIL import Image

LOOKS = ("look_left", "look_right", "look_around", "curious")
HERE = Path(__file__).resolve().parent


def angles(name):
    motion = json.loads((HERE / "motions" / (name + ".motion3.json")).read_bytes())
    keys = next(c["Segments"] for c in motion["Curves"] if c["Id"] == "ParamHeadYaw")
    assert all(v == 0 for v in keys[2::3]) and keys[1] == keys[-1] == 0
    return keys[1::3]


def pose(yaw):
    # The projected neck lever sweeps horizontally. The face itself never scales.
    a = math.radians(yaw)
    return 54 * math.sin(a), -3.5 * math.sin(a), .19 * a


def position(x, y, yaw):
    tx, ty, roll = pose(yaw)
    c, s = math.cos(roll) - 1, math.sin(roll)
    dx, dy = x - 144, y - 176
    def smooth(z):
        v = np.clip(z, 0, 1)
        return v * v * (3 - 2 * v)
    # Constant weight over the whole skull, including the open jaw. Take up
    # the movement below the chin and behind the cheek, before the shoulder.
    w = smooth((274 - x) / 75) * smooth((274 - y) / 60)
    return x + (tx + c * dx - s * dy) * w, y + (ty + s * dx + c * dy) * w


def sample(stand, yaw):
    if not yaw:
        return stand.copy()
    # Invert the articulated surface. Sample the original once, in premultiplied
    # colour. Keep all untouched pixels (including transparent RGB) identical.
    y, x = np.mgrid[:275, :275].astype("f")
    u, v = x.copy(), y.copy()
    for _ in range(12):
        px, py = position(u, v, yaw)
        u += x - px
        v += y - py
    src = stand[:280, :280].astype("f")
    src[:, :, :3] *= src[:, :, 3:] / 255
    data = cv2.remap(src, u, v, cv2.INTER_CUBIC, borderMode=cv2.BORDER_CONSTANT)
    data[:, :, :3] *= 255 / np.maximum(data[:, :, 3:], .25)
    out = stand.copy()
    moved = (np.abs(x - u) + np.abs(y - v)) > .01
    out[:275, :275][moved] = np.uint8(np.rint(np.clip(data[moved], 0, 255)))
    return out


if __name__ == "__main__":
    import sys
    stand = np.array(Image.open(HERE.parents[1] / "poses/Stand.png").convert("RGBA"))
    cv2.setNumThreads(1)
    for name in LOOKS:
        path = Path(sys.argv[1]) / name
        path.mkdir(exist_ok=True, parents=True)
        for i, a in enumerate(angles(name)[:-1]):
            Image.fromarray(sample(stand, a)).save(path / f"{i:05}.webp", lossless=True, exact=True, method=1)
        print(name, i + 1)
