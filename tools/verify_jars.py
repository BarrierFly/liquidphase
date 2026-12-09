"""发布前抽查 dist/ 里的 jar：版本号、坏 condition、关键实现是否真的在包里。

用法: python tools/verify_jars.py [版本 ...]
默认检查 dist/ 下所有 liquidphase-<ver>+<mc>.jar。
"""
import glob
import json
import os
import re
import sys
import zipfile

VERSIONS = sys.argv[1:]
# 只检查指定 mod 版本（例如发布时 dist/ 里还留着旧包）：LIQUIDPHASE_VERIFY_VERSION=0.2.4
TARGET_VERSION = os.environ.get('LIQUIDPHASE_VERIFY_VERSION', '').strip()

# jar 里的类已 remap 成 intermediary，不能按 Mojang 名查字符串，
# 只能查我们自己写的、不会被 remap 的 handler/方法名。
REQUIRED_MARKERS = {
    'org/liquidphase/mixin/FillingRenderShapeMixin.class': b'liquidphase$filledRenderShape',
    'org/liquidphase/filling/FillingRenderSupport.class': b'hasFilling',
    'org/liquidphase/sync/FillingSyncState.class': b'serverSupportsFillings',
    'org/liquidphase/sync/FillingHandshake.class': b'currentBits',
    'org/liquidphase/fluid/FillingFluids.class': b'hasFilling',
    'org/liquidphase/mixin/LevelFluidStateMixin.class': b'liquidphase$fillingFluidState',
    # 0.3.0：客户端只改写本地预测写入；ack 还原/网络包不得被改写层二次吸收。
    'org/liquidphase/mixin/FillingPlacementMixin.class': b'liquidphase$shouldRewrite',
    'org/liquidphase/command/FillingCommand.class': b'liquidphase',
}

FLUID_CLASSES = [
    'org/liquidphase/fluid/FillingFluid.class',
    'org/liquidphase/fluid/ObsidianFillingFluid.class',
    'org/liquidphase/fluid/IceFillingFluid.class',
    'org/liquidphase/fluid/FrostedIceFillingFluid.class',
    'org/liquidphase/fluid/RedstoneFillingFluid.class',
    'org/liquidphase/fluid/RepeaterFillingFluid.class',
    'org/liquidphase/fluid/ComparatorFillingFluid.class',
    'org/liquidphase/fluid/ObserverFillingFluid.class',
]

FLUID_TAGS = [
    'data/liquidphase/tags/fluid/fillings.json',
    'data/liquidphase/tags/fluid/material_fillings.json',
    'data/liquidphase/tags/fluid/scheduled_tick_fillings.json',
    'data/liquidphase/tags/fluid/washable.json',
    'data/liquidphase/tags/fluid/pickable.json',
    'data/liquidphase/tags/fluids/fillings.json',
    'data/liquidphase/tags/fluids/material_fillings.json',
    'data/liquidphase/tags/fluids/scheduled_tick_fillings.json',
    'data/liquidphase/tags/fluids/washable.json',
    'data/liquidphase/tags/fluids/pickable.json',
]
# 26.3 按贴图透明度自动推导图层，没有 render-layer mixin。
LAYER_MARKER_VERSIONS = {'1.19.4', '1.20.1', '1.21.1', '1.21.10', '1.21.11'}

# 内缩填充覆盖层 / 外扩红石外壳的模型都不能带 cullface（见 AGENTS §3.2）。
NO_CULLFACE_MODELS = [
    'filling_obsidian', 'filling_ice',
    'filling_frosted_0', 'filling_frosted_1', 'filling_frosted_2', 'filling_frosted_3',
] + ['redstone_filling_%d' % i for i in range(16)]

# 外壳 16 个功率档位必须是 16 份不同贴图（0 档熄灭、15 档满功率）。
SHELL_POWERS = range(16)


def jars():
    found = sorted(glob.glob('dist/liquidphase-*.jar'))
    out = []
    for jar in found:
        if 'sources' in os.path.basename(jar):
            continue
        match = re.search(r'\+([^/\\]+)\.jar$', jar)
        if not match:
            continue
        ver = match.group(1)
        if VERSIONS and ver not in VERSIONS:
            continue
        out.append((ver, jar))
    return out


def bad_conditions(data):
    bad = 0
    for part in data.get('multipart') or []:
        def walk(cond):
            nonlocal bad
            if not isinstance(cond, dict):
                return
            for key, value in cond.items():
                if key in ('AND', 'OR'):
                    for sub in (value if isinstance(value, list) else []):
                        walk(sub)
                elif isinstance(value, str) and ('&' in value or '(' in value):
                    bad += 1
        walk(part.get('when') or {})
    return bad


def always_true_conditions(data):
    """原版 `KeyValueCondition` 对"覆盖属性全部取值"的条件会打 always-true 警告。

    我们生成的 `filling` 条件里，一个 `|` 分隔值若包含全部 24 个填充取值就算恒真。
    每个方块状态一条警告，1.21.10+ 会把加载日志刷爆。
    """
    all_values = {'none', 'lava', 'obsidian', 'ice',
                  'frosted_0', 'frosted_1', 'frosted_2', 'frosted_3'}
    hits = 0

    def walk(cond):
        nonlocal hits
        if not isinstance(cond, dict):
            return
        for key, value in cond.items():
            if key in ('AND', 'OR'):
                for sub in (value if isinstance(value, list) else []):
                    walk(sub)
                continue
            if key == 'filling' and isinstance(value, str):
                terms = {t.lstrip('!') for t in value.split('|')}
                if all_values <= terms:
                    hits += 1

    for part in (data.get('multipart') or []):
        walk(part.get('when') or {})
    return hits


ok = True
for ver, jar in jars():
    with zipfile.ZipFile(jar) as z:
        names = z.namelist()
        blockstates = [n for n in names
                       if n.startswith('assets/minecraft/blockstates/') and n.endswith('.json')]
        bad = 0
        always_true = 0
        for name in blockstates:
            try:
                data = json.loads(z.read(name))
            except Exception:
                print('  !! unreadable blockstate', name)
                ok = False
                bad += 1
                continue
            bad += bad_conditions(data)
            always_true += always_true_conditions(data)

        # 0.2.3 起：线格放行推广为"填充材料格放行"（FillingCellReplaceMixin），placeBlock 捕获
        # 推广为"填充材料格"（liquidphase$captureCell）。0.2.6 起捕获改名为 captureCell，
        # 并统一由 FillingAbsorption.cellOf 判定；0.2.8 方案 A 又把吸收写入迁到
        # Level.setBlock 改写层（FillingPlacementMixin.liquidphase$rewrite + AbsorptionWrite），
        # captureCell 已删除。各分支保留历史探针名，脚本可同时复核 dist 里的历史包。
        vmod = json.loads(z.read('fabric.mod.json'))
        vstr = str(vmod['version'])
        vnum = tuple(int(x) for x in re.match(r'(\d+)\.(\d+)\.(\d+)', vstr).groups())
        if vnum >= (0, 2, 8):
            # 0.2.8 方案 A：吸收改写层在 Level.setBlock HEAD（FillingPlacementMixin），
            # BlockItemMixin 的 captureCell/afterPlaceBlock 已删除。探针改查改写主体
            # 与 AbsorptionWrite 助手（预写/回滚/合成）。
            replace_mixin = z.read('org/liquidphase/mixin/FillingCellReplaceMixin.class')
            filling_placement = z.read('org/liquidphase/mixin/FillingPlacementMixin.class')
            block_item = z.read('org/liquidphase/mixin/BlockItemMixin.class')
            piston_base = z.read('org/liquidphase/mixin/PistonBaseBlockMixin.class')
            has_replace_mixin = b'liquidphase$fillingCellIsReplaceableForHost' in replace_mixin
            has_filling_write = (b'liquidphase$rewrite' in filling_placement
                               and 'org/liquidphase/filling/AbsorptionWrite.class' in names)
            # 0.2.6：单一判定源 + 无玩家/落点格子装配必须在包里。
            has_unified_cell = (b'FillingAbsorption' in block_item
                                and b'liquidphase$assembleComponent' in block_item)
            has_piston_hooks = (b'liquidphase$markDestroyListSetBlock' in piston_base
                                or b'liquidphase$destroyListAffect' in piston_base)
            has_piston_strip = b'liquidphase$stripCarriedFilling' in piston_base
        elif vnum >= (0, 2, 6):
            replace_mixin = z.read('org/liquidphase/mixin/FillingCellReplaceMixin.class')
            block_item = z.read('org/liquidphase/mixin/BlockItemMixin.class')
            piston_base = z.read('org/liquidphase/mixin/PistonBaseBlockMixin.class')
            has_replace_mixin = b'liquidphase$fillingCellIsReplaceableForHost' in replace_mixin
            has_filling_write = (b'liquidphase$captureCell' in block_item
                               or b'liquidphase$captureCellFilling' in block_item)
            # 0.2.6：单一判定源 + 无玩家/落点格子装配必须在包里。
            has_unified_cell = (b'FillingAbsorption' in block_item
                                and b'liquidphase$assembleComponent' in block_item)
            has_piston_hooks = (b'liquidphase$markDestroyListSetBlock' in piston_base
                                or b'liquidphase$destroyListAffect' in piston_base)
            has_piston_strip = b'liquidphase$stripCarriedFilling' in piston_base
        elif vnum >= (0, 2, 3):
            replace_mixin = z.read('org/liquidphase/mixin/FillingCellReplaceMixin.class')
            block_item = z.read('org/liquidphase/mixin/BlockItemMixin.class')
            piston_base = z.read('org/liquidphase/mixin/PistonBaseBlockMixin.class')
            has_replace_mixin = b'liquidphase$fillingCellIsReplaceableForHost' in replace_mixin
            has_filling_write = b'liquidphase$captureCellFilling' in block_item
            has_unified_cell = True
            # 活塞：破坏列表标记（≤1.21.1 走 setBlock 重定向，1.21.10+ 走 affect 重定向）+ 移动状态剥填充。
            has_piston_hooks = (b'liquidphase$markDestroyListSetBlock' in piston_base
                                or b'liquidphase$destroyListAffect' in piston_base)
            has_piston_strip = b'liquidphase$stripCarriedFilling' in piston_base
        else:
            replace_mixin = z.read('org/liquidphase/mixin/RedstoneWireReplaceMixin.class')
            block_item = z.read('org/liquidphase/mixin/BlockItemMixin.class')
            has_replace_mixin = b'liquidphase$wireIsReplaceableForHost' in replace_mixin
            has_filling_write = b'liquidphase$captureWirePower' in block_item
            has_unified_cell = True
            has_piston_hooks = has_piston_strip = True
        removed_wire_use = 'org/liquidphase/mixin/RedstoneWireUseMixin.class' not in names
        removed_wire_ctx = 'org/liquidphase/redstone/WirePlaceContext.class' not in names

        # 新增的渲染/同步实现必须在包里。
        markers = dict(REQUIRED_MARKERS)
        if ver in LAYER_MARKER_VERSIONS:
            markers['org/liquidphase/mixin/client/FillingRenderLayerMixin.class'] = b'liquidphase$filledLayer'
        missing_markers = []
        for path, marker in markers.items():
            if path not in names:
                missing_markers.append(path)
                continue
            if marker not in z.read(path):
                missing_markers.append(path + ' (marker missing)')

        # 内缩覆盖层/外扩外壳不能带 cullface（0.1.10 实机 bug 的根因）。
        cullface_models = []
        for model in NO_CULLFACE_MODELS:
            path = 'assets/liquidphase/models/block/%s.json' % model
            if path not in names:
                cullface_models.append(model + ' (missing)')
                continue
            if b'"cullface"' in z.read(path):
                cullface_models.append(model)

        # 外壳 16 个功率档位：模型与贴图都必须齐全且互不相同。
        shell_gaps = [p for p in SHELL_POWERS
                      if 'assets/liquidphase/models/block/redstone_filling_%d.json' % p not in names
                      or 'assets/liquidphase/textures/block/redstone_filling_%d.png' % p not in names]
        shell_textures = {z.read('assets/liquidphase/textures/block/redstone_filling_%d.png' % p)
                          for p in SHELL_POWERS
                          if 'assets/liquidphase/textures/block/redstone_filling_%d.png' % p in names}
        if len(shell_textures) != len(list(SHELL_POWERS)):
            shell_gaps.append('power textures not all distinct')

        # 计划刻元件子模型/贴图：69 个模型 + 9 份裁切贴图；中继器/比较器无底板，
        # 未锁定中继器无锁存条、锁定中继器带原版基岩锁存条（固定杆 + 锁条）；
        # 侦测器只有五官/输出口两块双面平面（朝外 + 朝内两个面），
        # 另有观察面/输出面各自"被宿主整面盖住"时的叉形无效变体。
        component_gaps = []
        component_models = (
            ['scheduled_tick_repeater_%dtick%s%s' % (d, on, lock)
             for d in range(1, 5) for on in ('', '_on') for lock in ('', '_locked')]
            + ['scheduled_tick_comparator' + on + sub for on in ('', '_on') for sub in ('', '_subtract')]
            + ['scheduled_tick_observer' + face + on + variant
               for face in ('', '_south', '_east', '_west', '_up', '_down')
               for on in ('', '_on')
               for variant in ('', '_front_invalid', '_port_invalid', '_invalid')]
            + ['dynamic']
        )
        for model in component_models:
            if 'assets/liquidphase/models/block/%s.json' % model not in names:
                component_gaps.append(model + ' (missing)')
        component_textures = ['scheduled_tick_repeater_bar', 'scheduled_tick_repeater_bar_on',
                            'scheduled_tick_comparator_bar', 'scheduled_tick_comparator_bar_on',
                            'scheduled_tick_observer_front', 'scheduled_tick_observer_port',
                            'scheduled_tick_observer_port_on',
                            'scheduled_tick_observer_front_invalid',
                            'scheduled_tick_observer_port_invalid',
                            'scheduled_tick_observer_port_invalid_on']
        for texture in component_textures:
            if 'assets/liquidphase/textures/block/%s.png' % texture not in names:
                component_gaps.append(texture + ' (missing)')
        for model in ('scheduled_tick_repeater_1tick_on', 'scheduled_tick_comparator_on_subtract'):
            path = 'assets/liquidphase/models/block/%s.json' % model
            if path in names:
                data = z.read(path)
                if any(marker in data for marker in
                       (b'smooth_stone', b'#slab', b'#lock', b'bedrock', b'"cullface"')):
                    component_gaps.append(model + ' still has base/lock/cullface')
                if b'scheduled_tick_repeater_bar' not in data and b'scheduled_tick_comparator_bar' not in data:
                    component_gaps.append(model + ' misses the red bar')
        # 锁定中继器还原原版锁形：必须带基岩锁存条 + 固定杆，且仍无底板/剔除面。
        for model in ('scheduled_tick_repeater_1tick_locked', 'scheduled_tick_repeater_1tick_on_locked'):
            path = 'assets/liquidphase/models/block/%s.json' % model
            if path in names:
                data = z.read(path)
                if any(marker in data for marker in (b'smooth_stone', b'#slab', b'"cullface"')):
                    component_gaps.append(model + ' still has base/cullface')
                if b'#lock' not in data or b'bedrock' not in data:
                    component_gaps.append(model + ' misses the vanilla bedrock lock bar')
                if b'#lit' not in data and b'#unlit' not in data:
                    component_gaps.append(model + ' misses the fixed torch')
                if b'scheduled_tick_repeater_bar' not in data:
                    component_gaps.append(model + ' misses the red bar')
        for face, opposite in (('', 'south'), ('_south', 'north'), ('_east', 'west'),
                               ('_west', 'east'), ('_up', 'down'), ('_down', 'up')):
            for on in ('', '_on'):
                model = 'scheduled_tick_observer' + face + on
                path = 'assets/liquidphase/models/block/%s.json' % model
                if path not in names:
                    continue
                data = json.loads(z.read(path))
                elements = data.get('elements') or []
                if len(elements) != 2:
                    component_gaps.append(model + ' must have two planes')
                    continue
                front = 'north' if face == '' else face[1:]
                expected = [front, opposite]
                opposite_of = {'north': 'south', 'south': 'north', 'east': 'west',
                               'west': 'east', 'up': 'down', 'down': 'up'}
                if any(set(element.get('faces') or {}) != {expected_face, opposite_of[expected_face]}
                       for element, expected_face in zip(elements, expected)):
                    component_gaps.append(model + ' planes must be double-sided facing the right way')
                if b'observer_side' in z.read(path) or b'observer_top' in z.read(path):
                    component_gaps.append(model + ' renders a side/top texture')
        # 侦测器"无效"变体：观察面/输出面被宿主整面盖住时，该面改用叉形贴图。
        # 3 个变体 × 6 朝向 × on/off，各自只该在对应的那一个面上用叉形贴图。
        for face in ('', '_south', '_east', '_west', '_up', '_down'):
            for on in ('', '_on'):
                base = 'scheduled_tick_observer' + face + on
                for variant, front_invalid, port_invalid in (
                        ('_front_invalid', True, False),
                        ('_port_invalid', False, True),
                        ('_invalid', True, True)):
                    model = base + variant
                    path = 'assets/liquidphase/models/block/%s.json' % model
                    if path not in names:
                        component_gaps.append(model + ' (missing)')
                        continue
                    raw = z.read(path)
                    if b'observer_side' in raw or b'observer_top' in raw:
                        component_gaps.append(model + ' renders a side/top texture')
                    if b'"cullface"' in raw:
                        component_gaps.append(model + ' must not cull')
                    planes = json.loads(raw).get('elements') or []
                    if len(planes) != 2:
                        component_gaps.append(model + ' must have two planes')
                        continue
                    front_tex = sorted({f.get('texture') for f in planes[0].get('faces', {}).values()})
                    port_tex = sorted({f.get('texture') for f in planes[1].get('faces', {}).values()})
                    want_front = ['#front_invalid'] if front_invalid else ['#front']
                    want_port = ['#back_invalid'] if port_invalid else ['#back']
                    if front_tex != want_front or port_tex != want_port:
                        component_gaps.append(
                            model + ' invalid faces %s/%s do not match blocked faces'
                            % (front_tex, port_tex))

        # 渲染层 mixin 配置必须在 fabric.mod.json 里接线（仅 1.19.4–1.21.11）。
        mod = json.loads(z.read('fabric.mod.json'))
        if TARGET_VERSION and mod['version'].split('+', 1)[0] != TARGET_VERSION:
            print('%-8s skip mod version %s (wanted %s)' % (ver, mod['version'], TARGET_VERSION))
            continue
        layer_wired = 'liquidphase.layer.mixins.json' in mod.get('mixins', [])
        if ver in LAYER_MARKER_VERSIONS and not layer_wired:
            missing_markers.append('layer mixin config not wired')
        if ver not in LAYER_MARKER_VERSIONS and layer_wired:
            missing_markers.append('layer mixin config wired on 26.3')
        # 材料填充 filling-only 状态变化的重画门必须常驻接线（六版本同一目标）。
        base_mixins = json.loads(z.read('liquidphase.mixins.json'))
        if 'client.FillingRequiresRenderMixin' not in (base_mixins.get('client') or []):
            missing_markers.append('FillingRequiresRenderMixin not wired in liquidphase.mixins.json')
        if 'org/liquidphase/mixin/client/FillingRequiresRenderMixin.class' not in names:
            missing_markers.append('FillingRequiresRenderMixin class missing')

        # 方案 C：**每一个**被本 mod 改写过的 blockstate 都必须有一条无条件的
        # `liquidphase:block/dynamic` part（红石外壳/计划刻元件填充的几何由它按坐标发射）。
        missing_dynamic = []
        for path in blockstates:
            block = path[len('assets/minecraft/blockstates/'):-len('.json')]
            try:
                data = json.loads(z.read(path))
            except Exception:
                missing_dynamic.append(block)
                continue
            if not any('liquidphase:block/' in json.dumps(part.get('apply') or {})
                       for part in (data.get('multipart') or [])):
                continue
            if not any(part.get('when') is None
                       and 'liquidphase:block/dynamic' in json.dumps(part.get('apply') or {})
                       for part in (data.get('multipart') or [])):
                missing_dynamic.append(block)

        # 反向：清单里每个 id 都要有产物，且产物集合不能有清单之外的多余项。
        # 只比数量不够——清单两边各错一个、数量一样，漏掉的那个方块仍然不显示红石填充。
        ids_file = 'tools/filling-blocks/%s.ids' % ver
        missing_blockstates = []
        if os.path.exists(ids_file):
            ids = [line.strip() for line in open(ids_file, encoding='utf-8') if line.strip()]
            missing_blockstates = [i for i in ids
                                   if 'assets/minecraft/blockstates/%s.json' % i not in names]
            generated = {path[len('assets/minecraft/blockstates/'):-len('.json')]
                         for path in blockstates}
            unlisted = sorted(generated - set(ids))
            if unlisted:
                missing_blockstates.append('unlisted: %s' % unlisted[:5])

        # 随 jar 发布的清单必须与这里读到的清单一致（防止打包漏带资源）。
        shipped = 'filling-blocks.ids'
        if shipped in names:
            bundled = {line.strip() for line in z.read(shipped).decode('utf-8').splitlines()
                       if line.strip() and not line.startswith('#')}
            if bundled != set(ids if os.path.exists(ids_file) else ()):
                missing_blockstates.append('bundled filling-blocks.ids != tools/filling-blocks/%s.ids' % ver)
        else:
            missing_blockstates.append('bundled filling-blocks.ids missing')

        missing_fluids = [c for c in FLUID_CLASSES if c not in names]
        missing_tags = [t for t in FLUID_TAGS if t not in names]
        line_ok = (bad == 0 and has_replace_mixin and has_filling_write and has_unified_cell
                   and has_piston_hooks and has_piston_strip
                   and removed_wire_use and removed_wire_ctx
                   and not missing_markers and not missing_dynamic and not missing_blockstates
                   and not missing_fluids and not missing_tags
                   and not cullface_models and not shell_gaps and not component_gaps
                   and always_true == 0)
        ok = ok and line_ok
        print('%-8s ver=%-8s blockstates=%-5d bad_conds=%-3d always_true=%-4d replace_mixin=%s '
              'filling_write=%s unified_cell=%s piston=%s/%s render_sync=%s cullface=%s shell=%s components=%s '
              'missing_dynamic=%s unrendered_ids=%s fluids=%s tags=%s -> %s'
              % (ver, mod['version'], len(blockstates), bad, always_true, has_replace_mixin,
                 has_filling_write, has_unified_cell, has_piston_hooks, has_piston_strip,
                 'ok' if not missing_markers else missing_markers,
                 cullface_models or 'none', shell_gaps or 'ok', component_gaps or 'ok',
                 missing_dynamic or 'none', missing_blockstates or 'none',
                  missing_fluids or 'ok', missing_tags or 'ok',
                 'OK' if line_ok else 'BROKEN'))

if not jars():
    print('no dist jars found')

sys.exit(0 if ok else 1)
