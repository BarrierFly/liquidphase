#!/usr/bin/env python3
"""生成计划刻元件填充的子模型（方案 C，动态模型按坐标发射）。

从客户端 jar 的**原版**模型/贴图生成"只显示要求部位"的计划刻元件子模型：

- ``scheduled_tick_repeater_<1..4>tick[_on][_locked].json``
  仅中继器的**杆**（红石火把，含点亮光晕）与**红条**（顶面贴图里的红色条带）；
  原版 2px 平滑石底板不渲染。锁定态（``_locked``）**忠实还原原版锁形**：以原版
  ``_locked`` 模型为来源——保留固定杆（z=2..4 的不动火把）与基岩锁存条（``#lock``，
  z=6..8，替换原来的活动杆），不生成活动杆。未锁定态仍是两根杆 + 光晕。
- ``scheduled_tick_comparator[_on][_subtract].json``
  同上：三根杆 + 红条，无底板。
- ``scheduled_tick_observer[_<facing>][_on].json``（6 朝向 × on/off）
  16×16 正常比例、**固定在方块内**（不做抬升/旋转）；只保留侦测面"五官"和输出面
  "输出口"两块裁切区域，不显示任何一个整面。每块平面是**双面**的（朝外 + 朝内
  两个面，同一张贴图），方块内外都可见。六朝向预烘焙，运行期只按 facing 选模型。
- ``dynamic.json``
  无条件 part 的空模型；旧代由自定义 UnbakedModel 接管，新代由 BlockStateModel 包装器发射几何。

杆/红条按 **1/16 像素列**切分：运行时把每个小格按它所在列的宿主顶面高度整体平移，
从而实现规划要求的"每一平方像素都搭在宿主相应像素的最高处；同一杆/红条内部允许落差"。
（不切分的话只能做到顶点插值，跨台阶时面会悬空/埋入。）
切分两条规则（``split_element``）：单面元素（光晕）只沿平行于该面的轴切，
垂直坐标不复制；子盒只保留落在原盒外边界上的面，切分产生的内部共面全部丢弃。

配套贴图（写到 ``assets/liquidphase/textures/block/``）：

- ``scheduled_tick_repeater_bar[_on].png``（2×8，原版中继器顶面红条裁切）
- ``scheduled_tick_comparator_bar[_on].png``（8×2，原版比较器顶面红条裁切）
- ``scheduled_tick_observer_front.png``（16×16，只保留五官区域，其余透明）
- ``scheduled_tick_observer_port[_on].png``（16×16，只保留输出口区域，其余透明）

用法: python tools/gen_scheduled_tick_models.py <client-jar> <out-dir>
"""
import json
import math
import struct
import sys
import zipfile
import zlib
from pathlib import Path


# ----------------------------------------------------------------------
# PNG（只需要 8-bit、非隔行；原版贴图是调色板/灰度/RGBA）
# ----------------------------------------------------------------------

def read_png(data):
    """{@return (w, h, pixels)}，pixels[y][x] = (r, g, b, a)。"""
    if data[:8] != b"\x89PNG\r\n\x1a\n":
        raise ValueError("not a PNG")
    pos = 8
    idat = b""
    palette = None
    trns = None
    width = height = depth = color = None
    while pos < len(data):
        length = struct.unpack(">I", data[pos:pos + 4])[0]
        kind = data[pos + 4:pos + 8]
        chunk = data[pos + 8:pos + 8 + length]
        pos += 12 + length
        if kind == b"IHDR":
            width, height, depth, color, _, _, interlace = struct.unpack(">IIBBBBB", chunk)
            if depth != 8 or interlace != 0:
                raise ValueError("unsupported PNG (depth=%s interlace=%s)" % (depth, interlace))
        elif kind == b"PLTE":
            palette = chunk
        elif kind == b"tRNS":
            trns = chunk
        elif kind == b"IDAT":
            idat += chunk
        elif kind == b"IEND":
            break
    raw = zlib.decompress(idat)
    channels = {0: 1, 2: 3, 3: 1, 4: 2, 6: 4}[color]
    stride = width * channels
    rows = []
    previous = bytearray(stride)
    index = 0
    for _ in range(height):
        filter_type = raw[index]
        index += 1
        row = bytearray(raw[index:index + stride])
        index += stride
        for x in range(stride):
            a = row[x - channels] if x >= channels else 0
            b = previous[x]
            c = previous[x - channels] if x >= channels else 0
            if filter_type == 1:
                row[x] = (row[x] + a) & 0xFF
            elif filter_type == 2:
                row[x] = (row[x] + b) & 0xFF
            elif filter_type == 3:
                row[x] = (row[x] + ((a + b) >> 1)) & 0xFF
            elif filter_type == 4:
                p = a + b - c
                pa, pb, pc = abs(p - a), abs(p - b), abs(p - c)
                pr = a if (pa <= pb and pa <= pc) else (b if pb <= pc else c)
                row[x] = (row[x] + pr) & 0xFF
            elif filter_type != 0:
                raise ValueError("bad PNG filter %s" % filter_type)
        rows.append(bytes(row))
        previous = row
    pixels = []
    for y in range(height):
        line = []
        for x in range(width):
            if color == 3:
                i = rows[y][x]
                r, g, b = palette[i * 3:i * 3 + 3]
                a = trns[i] if trns is not None and i < len(trns) else 255
            elif color == 6:
                r, g, b, a = rows[y][x * 4:x * 4 + 4]
            elif color == 2:
                r, g, b = rows[y][x * 3:x * 3 + 3]
                a = 255
            elif color == 4:
                r, g, a = rows[y][x * 2:x * 2 + 2]
                b = r
                g = 0
            else:
                r = g = b = rows[y][x]
                a = 255
            line.append((r, g, b, a))
        pixels.append(line)
    return width, height, pixels


def write_png(path, width, height, pixels):
    raw = bytearray()
    for y in range(height):
        raw.append(0)
        for x in range(width):
            raw += bytes(pixels[y][x])

    def chunk(kind, payload):
        body = struct.pack(">I", len(payload)) + kind + payload
        return body + struct.pack(">I", zlib.crc32(kind + payload) & 0xFFFFFFFF)

    out = b"\x89PNG\r\n\x1a\n"
    out += chunk(b"IHDR", struct.pack(">IIBBBBB", width, height, 8, 6, 0, 0, 0))
    out += chunk(b"IDAT", zlib.compress(bytes(raw), 9))
    out += chunk(b"IEND", b"")
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_bytes(out)


def texture_pixels(zf, name):
    return read_png(zf.read("assets/minecraft/textures/block/%s.png" % name))[2]


# ----------------------------------------------------------------------
# 原版模型
# ----------------------------------------------------------------------

def load_model(zf, model_id):
    namespace, path = (model_id.split(":", 1) if ":" in model_id else ("minecraft", model_id))
    name = "assets/%s/models/%s.json" % (namespace, path)
    if name not in zf.namelist():
        raise SystemExit("missing vanilla model: " + name)
    return json.loads(zf.read(name))


def resolve(zf, model_id):
    """{@return (textures, elements)}；textures 按父链合并，elements 取第一个有 elements 的模型。"""
    model = load_model(zf, model_id)
    textures = dict(model.get("textures") or {})
    elements = model.get("elements")
    parent = model.get("parent")
    seen = set()
    while elements is None and parent and parent not in seen:
        seen.add(parent)
        model = load_model(zf, parent)
        for key, value in (model.get("textures") or {}).items():
            textures.setdefault(key, value)
        elements = model.get("elements")
        parent = model.get("parent")
    if elements is None:
        raise SystemExit("no elements in " + model_id)
    return textures, elements


# ----------------------------------------------------------------------
# 分列 / UV 细分
# ----------------------------------------------------------------------

def default_uv(frm, to, direction):
    """原版 FaceBakery.defaultFaceUV 的等价物（16 单位贴图空间）。"""
    x0, y0, z0 = frm
    x1, y1, z1 = to
    if direction == "down":
        return (x0, 16.0 - z1, x1, 16.0 - z0)
    if direction == "up":
        return (x0, z0, x1, z1)
    if direction == "north":
        return (16.0 - x1, 16.0 - y1, 16.0 - x0, 16.0 - y0)
    if direction == "south":
        return (x0, 16.0 - y1, x1, 16.0 - y0)
    if direction == "west":
        return (z0, 16.0 - y1, z1, 16.0 - y0)
    if direction == "east":
        return (16.0 - z1, 16.0 - y1, 16.0 - z0, 16.0 - y0)
    raise ValueError(direction)


def _remap(value0, value1, orig0, orig1, uv0, uv1):
    if orig1 == orig0:
        return uv0, uv0
    t0 = (value0 - orig0) / (orig1 - orig0)
    t1 = (value1 - orig0) / (orig1 - orig0)
    return uv0 + t0 * (uv1 - uv0), uv0 + t1 * (uv1 - uv0)


def subdivide_face_uv(face, orig_from, orig_to, sub_from, sub_to, direction):
    uv = face.get("uv")
    if uv is None:
        # 没有显式 UV 时，子盒自己的默认 UV 就是原默认 UV 的子区间；保持省略即可。
        return face
    orig = default_uv(orig_from, orig_to, direction)
    sub = default_uv(sub_from, sub_to, direction)
    u0, u1 = _remap(sub[0], sub[2], orig[0], orig[2], uv[0], uv[2])
    v0, v1 = _remap(sub[1], sub[3], orig[1], orig[3], uv[1], uv[3])
    out = dict(face)
    out["uv"] = [round(u0, 6), round(v0, 6), round(u1, 6), round(v1, 6)]
    return out


def breaks(lo, hi):
    """{@return [lo, ..., hi]}：在整数边界处切开；lo==hi 时只返回一个点。"""
    if hi <= lo:
        return [lo]
    values = [lo]
    x = math.floor(lo) + 1
    while x < hi:
        values.append(float(x))
        x += 1
    values.append(hi)
    return values


# 面法线所在的轴，以及法线是否指向负方向（用于外边界判定与单面元素的切分方向）。
FACE_AXIS = {"down": 1, "up": 1, "north": 2, "south": 2, "west": 0, "east": 0}
FACE_NEGATIVE = {"down", "north", "west"}


def split_element(element):
    """把一个盒元素沿 X/Z 切成 1/16 像素列；保留面与 UV/texture/shade 等属性。

    两条规则：
    - 单面元素（点亮光晕）只沿**平行于该面**的轴切分，垂直于面的坐标保持整段：
      否则每个子盒都会在自己的边界上重新导出该面，把一张平面复制成几张平行平面
      （overdraw，逐列抬升后还是可见的阶梯伪影）。
    - 子盒只保留落在**原盒外边界**上的面：切分产生的内部共面全部丢弃，
      避免相邻像素列 z-fighting / 楼梯上露出截面。保留的面 UV 仍按子盒细分。
    """
    if "rotation" in element:
        raise SystemExit("rotated element is not supported: %s" % element.get("name"))
    frm = [float(v) for v in element["from"]]
    to = [float(v) for v in element["to"]]
    for axis in range(3):
        if frm[axis] > to[axis]:
            frm[axis], to[axis] = to[axis], frm[axis]
    faces = element.get("faces") or {}
    xs = breaks(frm[0], to[0])
    zs = breaks(frm[2], to[2])
    if len(faces) == 1:
        axis = FACE_AXIS[next(iter(faces))]
        if axis == 0:
            xs = [frm[0], to[0]]
        elif axis == 2:
            zs = [frm[2], to[2]]
    extra = {k: v for k, v in element.items() if k not in ("from", "to", "faces")}
    cells = []
    for i in range(max(1, len(xs) - 1)):
        x0 = xs[i]
        x1 = xs[i + 1] if len(xs) > 1 else xs[i]
        for j in range(max(1, len(zs) - 1)):
            z0 = zs[j]
            z1 = zs[j + 1] if len(zs) > 1 else zs[j]
            sub_from = [x0, frm[1], z0]
            sub_to = [x1, to[1], z1]
            kept = {}
            for direction, face in faces.items():
                axis = FACE_AXIS[direction]
                if direction in FACE_NEGATIVE:
                    on_boundary = sub_from[axis] == frm[axis]
                else:
                    on_boundary = sub_to[axis] == to[axis]
                if on_boundary:
                    kept[direction] = subdivide_face_uv(
                        face, frm, to, sub_from, sub_to, direction)
            if not kept:
                continue
            cell = dict(extra)
            cell["from"] = sub_from
            cell["to"] = sub_to
            cell["faces"] = kept
            cells.append(cell)
    return cells


# ----------------------------------------------------------------------
# 红条：从原版顶面贴图里按"红色主导"识别，裁成小贴图，并生成逐像素平面
# ----------------------------------------------------------------------

BAR_BOUNDS = {}


def red_bar_coords(pixels):
    coords = set()
    for y, line in enumerate(pixels):
        for x, (r, g, b, a) in enumerate(line):
            if a > 0 and r >= 40 and g <= 80 and b <= 80 and r > 2 * g and r > 2 * b:
                coords.add((x, y))
    return coords


def make_bar_assets(zf, out_dir, source, out_name):
    """生成红条裁切贴图，缓存 (width, height, x0, z0) 供逐像素平面使用。"""
    pixels = texture_pixels(zf, source)
    coords = red_bar_coords(pixels)
    if not coords:
        raise SystemExit("no red bar found in textures/block/%s.png" % source)
    x0 = min(x for x, _ in coords)
    x1 = max(x for x, _ in coords)
    z0 = min(y for _, y in coords)
    z1 = max(y for _, y in coords)
    width = x1 - x0 + 1
    height = z1 - z0 + 1
    cropped = []
    for y in range(z0, z1 + 1):
        line = []
        for x in range(x0, x1 + 1):
            if (x, y) not in coords:
                # 红条区域必须是实心矩形，否则逐像素平面会漏像素。
                raise SystemExit("red bar in %s is not a solid rectangle at (%d,%d)"
                                 % (source, x, y))
            r, g, b, _ = pixels[y][x]
            line.append((r, g, b, 255))
        cropped.append(line)
    write_png(out_dir / "assets" / "liquidphase" / "textures" / "block" / (out_name + ".png"),
              width, height, cropped)
    BAR_BOUNDS[out_name] = (width, height, x0, z0)


def bar_cells(texture_name):
    """{@return 红条的逐像素平面}；y=0.01 避免与宿主顶面共面 z-fighting。"""
    width, height, x0, z0 = BAR_BOUNDS[texture_name]
    elements = []
    for j in range(height):
        for i in range(width):
            u0 = i / width * 16.0
            u1 = (i + 1) / width * 16.0
            v0 = j / height * 16.0
            v1 = (j + 1) / height * 16.0
            elements.append({
                "from": [float(x0 + i), 0.01, float(z0 + j)],
                "to": [float(x0 + i + 1), 0.01, float(z0 + j + 1)],
                "faces": {"up": {
                    "uv": [round(u0, 6), round(v0, 6), round(u1, 6), round(v1, 6)],
                    "texture": "#bar",
                }},
            })
    return elements


# ----------------------------------------------------------------------
# 计划刻元件模型
# ----------------------------------------------------------------------

def keep_rod_element(element, keep_lock):
    faces = element.get("faces") or {}
    textures = {face.get("texture") for face in faces.values()}
    if "#slab" in textures or "#top" in textures:
        return False
    if "#lock" in textures:
        # 锁存条只在 locked 变体保留（原版把活动杆换成它）；未锁定变体的来源里没有它。
        return keep_lock
    return bool(textures)


def translate_down(element, pixels=2.0):
    out = dict(element)
    out["from"] = [element["from"][0], max(0.0, element["from"][1] - pixels), element["from"][2]]
    out["to"] = [element["to"][0], max(0.0, element["to"][1] - pixels), element["to"][2]]
    if out["from"][1] > out["to"][1]:
        out["from"][1], out["to"][1] = out["to"][1], out["from"][1]
    return out


def scheduled_tick_model(zf, vanilla_id, out_id, bar_texture, out_dir, keep_lock):
    textures, elements = resolve(zf, vanilla_id)
    kept = [translate_down(element) for element in elements if keep_rod_element(element, keep_lock)]
    if not kept:
        raise SystemExit("no rod elements left in " + vanilla_id)
    split = []
    for element in kept:
        split.extend(split_element(element))
    # 模型贴图：只保留杆/锁存条需要的原版贴图，加上红条贴图。
    model_textures = {}
    for key in ("particle", "unlit", "lit", "torch", "lock"):
        if key in textures:
            model_textures[key] = textures[key]
    model_textures["bar"] = "liquidphase:block/" + bar_texture
    out = {
        "ambientocclusion": False,
        "textures": model_textures,
        "elements": split + bar_cells(bar_texture),
    }
    target = out_dir / "assets" / "liquidphase" / "models" / "block" / (out_id + ".json")
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_text(json.dumps(out, separators=(",", ":"), sort_keys=False), encoding="utf-8")
    return out_id


# 侦测器按观察面预烘焙：6 个朝向各一份，运行期不再旋转。
# facing = 观察面；正面（五官）朝 facing，背面（输出口）朝 facing.getOpposite()。
OBSERVER_FACES = {
    "north": ("north", "south"),
    "south": ("south", "north"),
    "east": ("east", "west"),
    "west": ("west", "east"),
    "up": ("up", "down"),
    "down": ("down", "up"),
}
OPPOSITE = {
    "north": "south", "south": "north", "east": "west", "west": "east",
    "up": "down", "down": "up",
}


def _plane_for(face, texture="#front"):
    """{@return 在该方块边界外侧 0.01 的 16×16 双面平面元素（face + 对面）}

    两个面共用同一张整图 UV：原版 FaceBakery 按顶点位置计算法线并重绕序，
    对面会得到正确缠绕的反向 quad，六个版本一致。不带 cullface、显式整图 UV
    （26.3 FaceBakery 透明度快速路径要求显式 UV）。
    """
    if face == "north":
        frm, to = [0, 0, -0.01], [16, 16, -0.01]
    elif face == "south":
        frm, to = [0, 0, 16.01], [16, 16, 16.01]
    elif face == "west":
        frm, to = [-0.01, 0, 0], [-0.01, 16, 16]
    elif face == "east":
        frm, to = [16.01, 0, 0], [16.01, 16, 16]
    elif face == "up":
        frm, to = [0, 16.01, 0], [16, 16.01, 16]
    elif face == "down":
        frm, to = [0, -0.01, 0], [16, -0.01, 16]
    else:
        raise ValueError(face)
    return {"from": frm, "to": to,
            "faces": {face: {"uv": [0, 0, 16, 16], "texture": texture},
                      OPPOSITE[face]: {"uv": [0, 0, 16, 16], "texture": texture}}}


def observer_model(out_dir, facing, powered):
    front = "scheduled_tick_observer_front"
    back = "scheduled_tick_observer_port" + ("_on" if powered else "")
    front_face, back_face = OBSERVER_FACES[facing]
    front_element = _plane_for(front_face)
    back_element = _plane_for(back_face)
    # 双面平面：两个面都要换成输出口贴图。
    for plane_face in back_element["faces"].values():
        plane_face["texture"] = "#back"
    out = {
        "ambientocclusion": False,
        "textures": {
            "particle": "liquidphase:block/" + front,
            "front": "liquidphase:block/" + front,
            "back": "liquidphase:block/" + back,
        },
        # 16×16 正常比例、位置固定（y=0..16），运行时不做任何抬升/旋转。
        # 只发侦测面/输出面两个双面平面（内外都可见）；贴图 alpha 再裁掉非五官/非输出口区域。
        # 平面放在方块边界外侧 0.01：既有宿主（下半砖/楼梯）的侧脸不会把它挡住，
        # 也避免与宿主边界上的面共面 z-fighting——这就是"显示在宿主相应表面的上层"。
        "elements": [front_element, back_element],
    }
    suffix = "" if facing == "north" else "_" + facing
    out_id = "scheduled_tick_observer" + suffix + ("_on" if powered else "")
    target = out_dir / "assets" / "liquidphase" / "models" / "block" / (out_id + ".json")
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_text(json.dumps(out, separators=(",", ":"), sort_keys=False), encoding="utf-8")
    return out_id


# "无效"面（宿主把该面整面盖住、无法输入/输出）：五官的眼睛、输出口的圆口都换成叉。
# 变体 id 后缀：`_front_invalid` / `_port_invalid`，两者都无效时 `_invalid`。
OBSERVER_INVALID = {
    "front": ("scheduled_tick_observer_front_invalid", "#front_invalid"),
    "port": ("scheduled_tick_observer_port_invalid", "#back_invalid"),
}


def observer_invalid_model(out_dir, facing, powered, front_invalid, port_invalid):
    """{@return 侦测器模型；两个面各自按"是否被宿主整面盖住"选正常或叉形贴图}"""
    front = "scheduled_tick_observer_front"
    back = "scheduled_tick_observer_port" + ("_on" if powered else "")
    front_face, back_face = OBSERVER_FACES[facing]
    front_element = _plane_for(front_face,
                               OBSERVER_INVALID["front"][1] if front_invalid else "#front")
    back_element = _plane_for(back_face,
                              OBSERVER_INVALID["port"][1] if port_invalid else "#back")
    textures = {
        "particle": "liquidphase:block/" + front,
        "front": "liquidphase:block/" + front,
        "back": "liquidphase:block/" + back,
    }
    if front_invalid:
        textures["front_invalid"] = "liquidphase:block/" + OBSERVER_INVALID["front"][0]
    if port_invalid:
        textures["back_invalid"] = "liquidphase:block/" + OBSERVER_INVALID["port"][0]
    out = {
        "ambientocclusion": False,
        "textures": textures,
        "elements": [front_element, back_element],
    }
    suffix = "" if facing == "north" else "_" + facing
    variant = ""
    if front_invalid and port_invalid:
        variant = "_invalid"
    elif front_invalid:
        variant = "_front_invalid"
    elif port_invalid:
        variant = "_port_invalid"
    out_id = "scheduled_tick_observer" + suffix + ("_on" if powered else "") + variant
    target = out_dir / "assets" / "liquidphase" / "models" / "block" / (out_id + ".json")
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_text(json.dumps(out, separators=(",", ":"), sort_keys=False), encoding="utf-8")
    return out_id


def draw_x(pixels, box, color, thickness=2):
    """在 16×16 像素图上、给定矩形内画一个叉（两条对角线），就地修改。

    画之前先把该矩形内的像素清空（alpha=0）："无效"面不是叠一个叉在原图案上，
    而是把原来的形状（眼睛 / 圆形输出口）整个换成叉。
    """
    x0, y0, x1, y1 = box
    for y in range(y0, y1 + 1):
        for x in range(x0, x1 + 1):
            if 0 <= x < 16 and 0 <= y < 16:
                pixels[y][x] = (0, 0, 0, 0)
    width = x1 - x0
    height = y1 - y0
    span = max(width, height)
    if span <= 0:
        return
    for i in range(span + 1):
        fx = x0 + i * width / span
        fy = y0 + i * height / span
        gx = x0 + (span - i) * width / span
        for d in range(thickness):
            for (px, py) in ((round(fx) + d, round(fy) + d), (round(gx) - d, round(fy) + d)):
                if x0 <= px <= x1 and y0 <= py <= y1 and 0 <= px < 16 and 0 <= py < 16:
                    pixels[py][px] = color


def make_observer_cutout(zf, out_dir, source, out_name, rect, x_boxes=(), x_color=None,
                         x_thickness=1):
    """裁切侦测器的一块面；给定 ``x_boxes`` 时把这些区域里的形状换成叉（"无效"面）。"""
    pixels = texture_pixels(zf, source)
    x0, y0, x1, y1 = rect
    out = []
    for y in range(16):
        line = []
        for x in range(16):
            r, g, b, a = pixels[y][x]
            if x0 <= x <= x1 and y0 <= y <= y1:
                line.append((r, g, b, a))
            else:
                line.append((0, 0, 0, 0))
        out.append(line)
    for box in x_boxes:
        draw_x(out, box, x_color, thickness=x_thickness)
    write_png(out_dir / "assets" / "liquidphase" / "textures" / "block" / (out_name + ".png"),
              16, 16, out)


def main():
    if len(sys.argv) != 3:
        print("usage: python tools/gen_scheduled_tick_models.py <client-jar> <out-dir>", file=sys.stderr)
        return 2
    jar = Path(sys.argv[1])
    out_dir = Path(sys.argv[2])
    written = []
    with zipfile.ZipFile(jar) as zf:
        # 红条裁切贴图（原版顶面贴图里红色主导的像素；中继器 2×8、比较器 8×2）
        make_bar_assets(zf, out_dir, "repeater", "scheduled_tick_repeater_bar")
        make_bar_assets(zf, out_dir, "repeater_on", "scheduled_tick_repeater_bar_on")
        make_bar_assets(zf, out_dir, "comparator", "scheduled_tick_comparator_bar")
        make_bar_assets(zf, out_dir, "comparator_on", "scheduled_tick_comparator_bar_on")

        # 中继器：4 延迟 × (off/on) × (unlocked/locked)。
        # 未锁定：来源取原版未锁定模型（两根杆 + 光晕）。
        # 锁定：来源取原版 _locked 模型——固定杆（z=2..4）+ 基岩锁存条（z=6..8，替换活动杆），
        # 忠实还原原版锁形；锁存条与杆一样按 1/16 列切开、逐列抬升。
        for delay in range(1, 5):
            for powered in (False, True):
                for locked in (False, True):
                    vanilla = "minecraft:block/repeater_%dtick%s%s" % (
                        delay, "_on" if powered else "", "_locked" if locked else "")
                    out_id = "scheduled_tick_repeater_%dtick%s%s" % (
                        delay, "_on" if powered else "", "_locked" if locked else "")
                    bar = "scheduled_tick_repeater_bar_on" if powered else "scheduled_tick_repeater_bar"
                    written.append(scheduled_tick_model(zf, vanilla, out_id, bar, out_dir, locked))
        # 比较器
        for powered in (False, True):
            for subtract in (False, True):
                vanilla = "minecraft:block/comparator%s%s" % (
                    "_on" if powered else "", "_subtract" if subtract else "")
                out_id = "scheduled_tick_comparator%s%s" % (
                    "_on" if powered else "", "_subtract" if subtract else "")
                bar = "scheduled_tick_comparator_bar_on" if powered else "scheduled_tick_comparator_bar"
                written.append(scheduled_tick_model(zf, vanilla, out_id, bar, out_dir, False))

        # 侦测器：五官（正面中央面板）/ 输出口（背面中央端口）。
        # 区域取自原版贴图：正面 y=6..14、x=1..14；背面 y=5..10、x=5..10。
        # "无效"变体：宿主把该面整面盖住（无法输入/输出）时，五官的眼睛与输出口的圆口
        # 换成叉——区域取原版眼睛/圆口所在的像素范围，叉线用原版眼睛的黑色。
        make_observer_cutout(zf, out_dir, "observer_front", "scheduled_tick_observer_front",
                             (1, 6, 14, 14))
        make_observer_cutout(zf, out_dir, "observer_back", "scheduled_tick_observer_port",
                             (5, 5, 10, 10))
        make_observer_cutout(zf, out_dir, "observer_back_on", "scheduled_tick_observer_port_on",
                             (5, 5, 10, 10))
        # "无效"变体：宿主把该面整面盖住（无法输入/输出）时，五官的**两只眼睛**、
        # 输出口的**圆形端口**各自换成叉——不是把整张脸换成一个叉。
        # 眼睛在原版贴图上占 x=2..5 / x=10..13、y=8..11 两块（含眼眶），各取 4×4 画叉；
        # 圆形端口占 (5,5)-(10,10)，整块换成叉。叉线用原版眼睛的黑色。
        make_observer_cutout(zf, out_dir, "observer_front", "scheduled_tick_observer_front_invalid",
                             (1, 6, 14, 14),
                             x_boxes=[(2, 8, 5, 11), (10, 8, 13, 11)],
                             x_color=(0, 0, 0, 255), x_thickness=1)
        make_observer_cutout(zf, out_dir, "observer_back", "scheduled_tick_observer_port_invalid",
                             (5, 5, 10, 10), x_boxes=[(5, 5, 10, 10)], x_color=(0, 0, 0, 255),
                             x_thickness=1)
        make_observer_cutout(zf, out_dir, "observer_back_on", "scheduled_tick_observer_port_invalid_on",
                             (5, 5, 10, 10), x_boxes=[(5, 5, 10, 10)], x_color=(0, 0, 0, 255),
                             x_thickness=1)
        for facing in OBSERVER_FACES:
            for powered in (False, True):
                written.append(observer_model(out_dir, facing, powered))
                for front_invalid in (False, True):
                    for port_invalid in (False, True):
                        if front_invalid or port_invalid:
                            written.append(observer_invalid_model(
                                out_dir, facing, powered, front_invalid, port_invalid))

        dynamic = out_dir / "assets" / "liquidphase" / "models" / "block" / "dynamic.json"
        dynamic.parent.mkdir(parents=True, exist_ok=True)
        dynamic.write_text("{\"textures\":{}}", encoding="utf-8")
        written.append("dynamic")

    expected = 16 + 4 + 6 * 2 * 4 + 1
    print("wrote %d scheduled-tick component models + 9 textures -> %s" % (len(written), out_dir))
    if len(written) != expected:
        print("ERROR: expected %d models, wrote %d" % (expected, len(written)), file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
