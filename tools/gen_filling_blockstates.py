#!/usr/bin/env python3
"""生成"填充覆盖"blockstate JSON（规划 §3.6 渲染方案 (a)，决策点 D11）。

对每个相容方块 id：从 Minecraft 客户端 jar 提取原版 blockstate JSON，
把 variants 转换为等价的 multipart（每个变体一条 when 条件），并追加**一条无条件**
动态 part ``liquidphase:block/dynamic``。

0.2.5 起 blockstate 里**只有**宿主 part + 这一条动态 part：

- 材料填充覆盖层（obsidian / ice / frosted_0..3，内缩 0.25px 的立方体叠加层）不再写进
  blockstate，改由动态模型按状态发射。原因：静态 part 的渲染图层是**整块状态**决定的
  （``ItemBlockRenderTypes.getChunkRenderType``），而冰贴图 alpha=190、黑曜石不透明——
  一刀切会把半透明冰画成死白，或把玻璃宿主上的黑曜石拖进排序层。挪进动态模型后
  每个 quad 各自选图层，宿主几何保持原图层。
- 红石外壳（``gen_redstone_assets.py`` 生成的 16 份 ``redstone_filling_N`` 模型）、计划刻元件填充
  与材料填充覆盖层都由该模型在渲染期按坐标/状态发射，不再写任何 ``when{filling: ...}``。
- 填充覆盖层与外壳都**不带 cullface**：它们的面不在方块边界上，原版 cullface 会拿
  "邻居是否盖住整面"去判断，对台阶/楼梯这类部分覆盖的邻居会错误剔掉不该剔的面
  （0.1.9 的实机 bug）。

熔岩填充不覆盖——由原版流体渲染直接绘制。

整格模型宿主（树叶 / 铜格栅 / 红树根 / 白杨树叶等原版模型本身就是 0..16 完整立方体）
同样用内缩覆盖层、宿主 part 照常渲染（0.1.18 的核心修正）。曾经的做法是屏蔽宿主
part、换成整格 filling_*_full——结果"含冰/黑曜石时树叶整个消失"，而熔岩填充走原版流体
渲染、宿主照常可见，同一个方块两种填充观感不同；且 filling_*_full 与 0..16 的宿主模型
完全共面会 z-fighting。内缩后宿主稳定在外层：不透明树叶遮住填充、贴图缝隙里露出填充，
与含熔岩一致。

**整格宿主的判定不再是手写白名单**：这里直接从客户端 jar 解析每个宿主 blockstate
能引用的全部模型，按几何判定"是否恰好铺满 0..16 立方体且六个边界面都被完全覆盖"。
26.3 新增的白杨树叶就是靠这条自动判定才被正确识别的（手写清单会漏）。

判定粒度是 **part（变体）**（0.1.13 修，audit §4.1）：台阶这类"混合模型"宿主里，
`type=double` 变体引用整块模型（整格），`type=bottom/top` 引用半砖模型（非整格）——
方块级 `all(...)` 必然判否。0.1.18 起该判定只用于分类统计与断言（full/mixed/inset
三类宿主的产物完全一致），不再影响产物形状。

用法: python gen_filling_blockstates.py <client-jar> <ids-file> <out-dir>
输出: <out-dir>/assets/minecraft/blockstates/<id>.json
"""
import json
import sys
import zipfile
from pathlib import Path

# 填充覆盖模型：键 = filling 取值，值 = 模型 id。熔岩填充（lava）不需要覆盖层。
# 0.1.18 起全部宿主统一内缩版；filling_*_full 已退役（模型资源仅作旧包兼容保留）。
#
# 0.2.5 起这份清单**不再用来写 blockstate part**（只有下面的自检/模型存在性校验
# 还会用到它）：材料填充覆盖层改由动态模型按状态发射，从而可以逐 quad 选渲染图层。
# 模型文件本身仍是必需的子资源（`liquidphase:block/filling_*`）。
OVERLAYS = [
    ("obsidian", "liquidphase:block/filling_obsidian"),
    ("ice", "liquidphase:block/filling_ice"),
    ("frosted_0", "liquidphase:block/filling_frosted_0"),
    ("frosted_1", "liquidphase:block/filling_frosted_1"),
    ("frosted_2", "liquidphase:block/filling_frosted_2"),
    ("frosted_3", "liquidphase:block/filling_frosted_3"),
]

DYNAMIC_MODEL = "liquidphase:block/dynamic"


# ---------------------------------------------------------------------------
# 整格宿主的自动判定（不再手写白名单）
# ---------------------------------------------------------------------------
# 判据：宿主 blockstate 能引用的**每一个**模型
#   ① 沿 parent 链解析出的 elements 不含 rotation；
#   ② 全部 model element（几何元素）的包围盒恰好是 0..16；
#   ③ 六个边界面（x/y/z = 0 与 16）都被面片段完全覆盖。
#
# 为什么要检查③：包围盒是整格**不等于**视觉上是实心立方体。原版 `mangrove_roots`
# 就是"外皮 + 内部十字"的结构，六个边界面确实被 0.002 厚的薄板铺满，所以它是整格宿主；
# 而台阶/楼梯的包围盒虽然是整格（两个长方体拼满对角），六个边界面远没有被铺满，
# 必须留在内缩路径。只按包围盒判定会把所有楼梯/台阶都误判成整格宿主。
PLANE_STEP = 0.5  # 0.5px 栅格足以区分原版模型的 0.002 级偏移


def _covers_full(rects):
    if not rects:
        return False
    n = int(round(16 / PLANE_STEP))
    grid = bytearray(n * n)
    for a0, a1, b0, b1 in rects:
        i0 = max(0, int(round(a0 / PLANE_STEP)))
        i1 = min(n, int(round(a1 / PLANE_STEP)))
        j0 = max(0, int(round(b0 / PLANE_STEP)))
        j1 = min(n, int(round(b1 / PLANE_STEP)))
        for i in range(i0, i1):
            grid[i * n + j0:i * n + j1] = b"\x01" * (j1 - j0)
    return all(grid)


def is_full_cube_geometry(elements):
    if not elements:
        return False
    lo = [99.0, 99.0, 99.0]
    hi = [-99.0, -99.0, -99.0]
    planes = {}
    for e in elements:
        if "rotation" in e:
            return False
        frm, to = e["from"], e["to"]
        for axis in range(3):
            lo[axis] = min(lo[axis], frm[axis])
            hi[axis] = max(hi[axis], to[axis])
        for axis in range(3):
            for side in (0.0, 16.0):
                if frm[axis] != side and to[axis] != side:
                    continue
                a, b = [i for i in range(3) if i != axis]
                planes.setdefault((axis, side), []).append((frm[a], to[a], frm[b], to[b]))
    if lo != [0.0, 0.0, 0.0] or hi != [16.0, 16.0, 16.0]:
        return False
    return all(_covers_full(planes.get((axis, side), []))
               for axis in range(3) for side in (0.0, 16.0))


class ModelGeometry:
    """从客户端 jar 里按需解析模型几何（只缓存"是否整格"这一结论）。"""

    def __init__(self, zf):
        self.zf = zf
        self.names = set(zf.namelist())
        self._raw = {}
        self._elements = {}
        self._full = {}

    def _model(self, model_id):
        if model_id in self._raw:
            return self._raw[model_id]
        ns, path = (model_id.split(":", 1) if ":" in model_id
                    else ("minecraft", model_id))
        name = "assets/%s/models/%s.json" % (ns, path)
        data = json.loads(self.zf.read(name)) if name in self.names else None
        self._raw[model_id] = data
        return data

    def elements(self, model_id):
        if model_id in self._elements:
            return self._elements[model_id]
        chain, seen, found = [], set(), None
        cur = model_id
        while cur and cur not in seen:
            seen.add(cur)
            data = self._model(cur)
            if data is None:
                break
            chain.append(cur)
            if "elements" in data:
                found = data["elements"]
                break
            cur = data.get("parent")
        self._elements[model_id] = found
        return found

    def is_full_cube(self, model_id):
        if model_id in self._full:
            return self._full[model_id]
        result = is_full_cube_geometry(self.elements(model_id))
        self._full[model_id] = result
        return result


def variant_entry_to_apply(entry):
    """variants 条目 → multipart 的 apply 值（丢弃 weight，multipart 不支持）。"""
    if isinstance(entry, list):
        return [variant_entry_to_apply(e) for e in entry]
    apply = {"model": entry["model"]}
    for key in ("x", "y", "z", "uvlock"):
        if key in entry:
            apply[key] = entry[key]
    return apply


def variant_key_to_when(key):
    """"facing=north,waterlogged=true" → {"facing": "north", ...}；空键 → None（无条件）。"""
    key = key.strip()
    if not key:
        return None
    when = {}
    for piece in key.split(","):
        piece = piece.strip()
        if not piece:
            continue
        prop, _, value = piece.partition("=")
        when[prop.strip()] = value.strip()
    return when or None


def host_parts(state_json):
    """宿主 blockstate → multipart part 列表（variants 逐条转 when，multipart 原样保留）。"""
    parts = []
    if "variants" in state_json:
        for key, entry in state_json["variants"].items():
            part = {}
            when = variant_key_to_when(key)
            if when is not None:
                part["when"] = when
            part["apply"] = variant_entry_to_apply(entry)
            parts.append(part)
    elif "multipart" in state_json:
        for src in state_json["multipart"]:
            parts.append({k: v for k, v in src.items()})
    else:
        raise ValueError("unknown blockstate layout")
    return parts


def part_models(part):
    models = set()

    def walk(apply):
        if isinstance(apply, list):
            for sub in apply:
                walk(sub)
        else:
            models.add(apply["model"])

    walk(part["apply"])
    return models


def convert(state_json, geometry):
    """宿主原版 part + 填充覆盖层 + 红石外壳。

    **宿主 part 不带 filling 条件**（普通宿主）：覆盖层与外壳都是叠加层，宿主照常渲染。
    这样既不会出现"含填充时宿主消失"，也不会给客户端塞一条恒真条件
    （`KeyValueCondition.instantiate` 会为它打 `Condition ... is always true` 警告，
    1.21.10+ 每个方块状态各一条，加载日志直接被刷屏）。

    整格判定按 **part（变体）** 粒度，不是方块粒度（0.1.13 修，audit §4.1）：
    台阶是"混合模型"宿主——`type=bottom/top` 引用半砖模型（非整格），
    `type=double` 引用整块模型（整格）。方块级 `all(...)` 必然判否，于是双台阶
    含固体填充时整格宿主模型 + 0.25 内缩覆盖层，覆盖层完全藏在宿主内部、一点看不见。
    现在按变体判定：
    - 全部变体整格 → 维持原行为（宿主 part 限制在"宿主可见"的填充，整格填充材质替换）；
    - 全部变体非整格 → 维持原行为（内缩覆盖层叠加）；
    - 混合 → 整格变体的宿主 part 限制在"宿主可见"的填充、固体填充换整格填充材质；
      非整格变体保持宿主常驻 + 内缩覆盖层（条件取整格变体 when 的取反）。
    """
    parts = host_parts(state_json)
    full_flags = []
    for part in parts:
        models = part_models(part)
        full_flags.append(bool(models) and all(geometry.is_full_cube(m) for m in models))

    mode = "mixed"
    if parts and all(full_flags):
        mode = "full"
    elif parts and not any(full_flags):
        mode = "inset"

    # 0.1.18 起三类宿主（整格 / 混合 / 非整格）的产物完全一致：宿主 part 一律常驻。
    # 0.2.5 起材料填充覆盖层**也不再写进 blockstate**：它由动态模型按状态发射，
    # 这样每个 quad 可以各自按材质透明度选渲染图层（冰 alpha=190 必须 TRANSLUCENT，
    # 黑曜石不透明走 CUTOUT），宿主几何保持原图层——"一种填充有透明度、一种填充不透明"才正常。
    # 静态 part 的唯一后果是整块状态只能有一个图层（SOLID→CUTOUT 一刀切），
    # 半透明填充被画成死白、玻璃宿主上的不透明填充被拖进排序层。

    # 资源包兼容片段（0.1.17）：烘焙 JSON 之外，另出一份"纯填充部件"的片段
    # （assets/liquidphase/filling_parts/<id>.json）。第三方包整体覆盖宿主
    # blockstate 时，客户端在加载点把片段合并进获胜定义（FillingPackMergeCore），
    # 使包只生效于宿主 part。
    #
    # 0.1.18 起**所有宿主都不再门控**：宿主 part 一律保持渲染，填充只作为叠加层，
    # 因此片段不再产出 gates；键位保留为空列表（Java 侧对旧片段/旧包的 gate
    # 匹配继续兼容）。
    # 方案 C（0.2.0）起：不再有 16 条 `when{filling: redstone_N}` 的 part。
    # 0.2.5 起：材料填充覆盖层也退出静态 part。片段只剩一条**无条件**动态部件，
    # 保证第三方包覆盖宿主 blockstate 时填充照常显示。
    #   - ≤1.21.1：`liquidphase:block/dynamic` 被自定义 UnbakedModel 接管，emitBlockQuads 里发几何；
    #   - 1.21.10+：该 part 是空模型，几何由包在 BlockStateModel 外层的动态模型发射。
    fragment_parts = [{"apply": {"model": DYNAMIC_MODEL}}]

    parts.append({"apply": {"model": DYNAMIC_MODEL}})

    fragment = {"parts": fragment_parts, "gates": []}
    return {"multipart": parts}, mode, fragment


# ---------------------------------------------------------------------------
# 产出前自检：按原版 multipart 解析语义校验 when 条件。
# 原版会把 when 的每个值按 "|" 拆成 term，逐项去 StateDefinition 的属性取值为里查；
# 查不到就抛 Unknown value / Unknown property，整份 blockstate 加载失败。
# ---------------------------------------------------------------------------
FILLING_VALUES = frozenset(
    ["none", "lava", "obsidian", "ice", "frosted_0", "frosted_1", "frosted_2", "frosted_3"]
)


def harvest_condition_values(state_json, known):
    """收集原版 blockstate 里出现过的 属性名 → 取值集合（用于校验我们新加的条件）。"""
    def walk(cond):
        if not isinstance(cond, dict):
            return
        for key, value in cond.items():
            if key in ("AND", "OR"):
                for sub in (value if isinstance(value, list) else []):
                    walk(sub)
                continue
            if isinstance(value, str):
                known.setdefault(key, set()).update(t.lstrip("!") for t in value.split("|"))

    for key in (state_json.get("variants") or {}):
        for piece in key.split(","):
            if "=" in piece:
                k, v = piece.split("=", 1)
                known.setdefault(k.strip(), set()).add(v.strip())
    for part in (state_json.get("multipart") or []):
        walk(part.get("when"))


def validate_result(state_json, known):
    """返回非法条件列表；空列表表示这份 blockstate 能被原版解析器接受。"""
    problems = []

    def walk(cond, where):
        if not isinstance(cond, dict):
            problems.append("%s: condition is not an object" % where)
            return
        if any(k in ("AND", "OR") for k in cond):
            if len(cond) != 1:
                # 原版 CombinedCondition 解码要求恰好一个 AND/OR 键，混入属性键整条失败。
                problems.append("%s: AND/OR mixed with property keys %s" % (where, sorted(cond)))
                return
            entries = next(iter(cond.values()))
            if not isinstance(entries, list) or not entries:
                problems.append("%s: empty combiner" % where)
                return
            for i, sub in enumerate(entries):
                walk(sub, "%s/%d" % (where, i))
            return
        for key, value in cond.items():
            valid = FILLING_VALUES if key == "filling" else known.get(key)
            if valid is None:
                problems.append("%s: unknown property '%s'" % (where, key))
                continue
            if not isinstance(value, str):
                problems.append("%s: non-string value for '%s'" % (where, key))
                continue
            for term in value.split("|"):
                if term.lstrip("!") not in valid:
                    problems.append("%s: unknown value '%s' for '%s'" % (where, term, key))
                    break

    for i, part in enumerate(state_json.get("multipart") or []):
        walk(part.get("when") or {}, "part%d" % i)
    return problems


def main():
    jar = Path(sys.argv[1])
    ids_file = Path(sys.argv[2])
    out_dir = Path(sys.argv[3])
    ids = [line.strip() for line in ids_file.read_text(encoding="utf-8").splitlines() if line.strip()]

    converted = 0
    full_cube_hosts = []
    mixed_hosts = []
    missing = []
    problems = []
    written = set()
    written_fragments = set()
    known = {}
    with zipfile.ZipFile(jar) as zf:
        geometry = ModelGeometry(zf)
        names = set(zf.namelist())
        # 先在整包里收集"属性名 → 合法取值"，用于产出前自检（原版解析器就是按这个口径查的）。
        for name in names:
            if not (name.startswith("assets/minecraft/blockstates/") and name.endswith(".json")):
                continue
            try:
                state = json.loads(zf.read(name).decode("utf-8"))
            except Exception:
                continue
            harvest_condition_values(state, known)

        for block_id in ids:
            path = "assets/minecraft/blockstates/%s.json" % block_id
            if path not in names:
                missing.append(block_id)
                continue
            state = json.loads(zf.read(path).decode("utf-8"))
            result, mode, fragment = convert(state, geometry)
            bad = validate_result(result, known)
            if bad:
                problems.append((block_id, bad[:3]))
            # 片段的部件走同一套校验（合并后同样要被原版 multipart 解析器接受）。
            fragment_bad = validate_result({"multipart": fragment["parts"]}, known)
            if fragment_bad:
                problems.append(("%s (fragment parts)" % block_id, fragment_bad[:3]))
            target = out_dir / "assets" / "minecraft" / "blockstates" / ("%s.json" % block_id)
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_text(json.dumps(result, separators=(",", ":"), sort_keys=False), encoding="utf-8")
            written.add(target.name)
            fragment_target = (out_dir / "assets" / "liquidphase" / "filling_parts" / ("%s.json" % block_id))
            fragment_target.parent.mkdir(parents=True, exist_ok=True)
            fragment_target.write_text(
                json.dumps(fragment, separators=(",", ":"), sort_keys=False), encoding="utf-8")
            written_fragments.add(fragment_target.name)
            converted += 1
            if mode == "full":
                full_cube_hosts.append(block_id)
            elif mode == "mixed":
                mixed_hosts.append(block_id)

    # 删掉上一次生成、这一次不再产出的 blockstate / 片段。
    # 不清理的话，从 `<版本>.ids` 里移除某个 id 后旧文件仍留在输出目录里、继续被打进 jar：
    # 如果那个方块其实拿不到 `filling` 属性，客户端就会报 `Unknown property 'filling'`，
    # 整份 blockstate 加载失败、该方块全部状态退化成 missing model。
    stale = []
    state_dir = out_dir / "assets" / "minecraft" / "blockstates"
    if state_dir.is_dir():
        for path in state_dir.glob("*.json"):
            if path.name not in written:
                path.unlink()
                stale.append(path.name)
    fragment_dir = out_dir / "assets" / "liquidphase" / "filling_parts"
    if fragment_dir.is_dir():
        for path in fragment_dir.glob("*.json"):
            if path.name not in written_fragments:
                path.unlink()
                stale.append("fragment:" + path.name)

    if stale:
        print("removed %d stale blockstates: %s%s"
              % (len(stale), stale[:10], "..." if len(stale) > 10 else ""))

    if missing:
        print("WARNING: %d ids missing blockstates in jar: %s%s"
              % (len(missing), missing[:10], "..." if len(missing) > 10 else ""))
    print("converted %d/%d blockstates (%d full-cube hosts, %d mixed-model hosts) -> %s"
          % (converted, len(ids), len(full_cube_hosts), len(mixed_hosts), out_dir))
    print("full-cube hosts: %s" % ", ".join(full_cube_hosts))
    print("mixed-model hosts (per-variant full swap): %s" % ", ".join(mixed_hosts))
    if problems:
        # 生成出来的条件如果原版解析器读不了，整份 blockstate 会导致该方块所有状态变 missing model。
        # 这里硬失败，避免把坏资源打进 jar（历史 bug：0.1.5 的 "(a)&(b)" 伪语法）。
        print("ERROR: %d blockstates have invalid multipart conditions:" % len(problems), file=sys.stderr)
        for block_id, sample in problems[:20]:
            print("  %s: %s" % (block_id, sample), file=sys.stderr)
        return 1
    print("validated: all multipart conditions parse under vanilla semantics")
    return 0


if __name__ == "__main__":
    sys.exit(main())
