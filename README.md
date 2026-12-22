# 液相 Liquid Phase

**中文** | [English](#english)

中文部分约 3440 字，英文部分约 1800 词，各需要 8~12 分钟阅读。LICENSE 75 词，阅读需 1 分钟以内。

让可含水方块能持有一个除水外的**填充相**：
熔岩、黑曜石、冰、霜冰，以及在宿主表面工作的红石线 / 中继器 / 比较器 / 侦测器。
一格 = 宿主方块 + 至多一个被含的填充。

支持 **Fabric** 1.19.4 / 1.20.1 / 1.21.1 / 1.21.10 / 1.21.11 / 26.3。

---

## 这个 mod 做了什么

### 功能一：更多 logged 方块（双端必装）

- **含熔岩**：熔岩桶（或液体熔岩物品）右键可含水方块、发射器装填、熔岩源流进该格，都会让它变成"含熔岩方块"。
  内部熔岩是真实化熔岩源：按宿主形状从没被固体填充挡住的方向流出，也会被相邻熔岩按形状灌入；
  整格发光 15；处于其中的实体会着火；随机刻复刻原版火蔓延。

  > 台阶/蜡烛/营火/干化恶魂等自己覆写了 `placeLiquid` 的宿主由专门 mixin 接管熔岩分支。

- **充水冲落**：水会冲掉宿主里的**可冲落填充相**（目前即红石填充与计划刻元件）；冰/霜冰/黑曜石/熔岩不可冲。

- **右键调档**：宿主自己没有使用键交互时，右键它就能调所含计划刻元件的档位——
  中继器延迟 1→2→3→4→1、比较器在比较/减法之间切换。宿主自带使用键交互的（箱子、告示牌、
  活板门、光源方块……）保持原版行为；手持方块右键仍是放置、手持计划刻元件右键仍是装配。
  潜行右键不受影响。

- **凝固**：含熔岩方块旁边出现水 → 含熔岩变为**含黑曜石**，伴随嘶声粒子。

- **含冰 / 含霜冰**：雨天低温下"含水的方块"会冻结成含冰填充（原版只会冻水源方块，本 mod 把判定扩展到宿主）；
  冰填充在光照足够时融化回水填充；下界/水蒸发维度融化时直接消失。
  霜冰填充按原版 AGE 0–3 的裂纹推进与相邻融化规则演化（`frosted_0`…`frosted_3`）。

- **破坏判定**：破坏含填充方块 → 先按原版掉落宿主相战利品，然后尝试把填充相留在原格；挖掘时准星落在宿主露出的部分就按宿主材质挖，落在填充露出的部分才按填充材质挖，挖掘速度与掉落按填充材质计算（黑曜石需钻石镐；冰/霜冰不精准采集则化水，霜冰无物品）（`filling=none` 的兄弟状态参与命中判定，形状表型宿主也不会误判）。

- **收走填充**：功能三开启时空桶左键；关闭时空桶右键。固体填充（冰/霜冰/黑曜石）不响应右键收取。

- **放置吸收**：拿冰/黑曜石物品指向可含水方块 → 写入该格；把可含水方块放进冰/黑曜石/熔岩源所在的格子 → 吸收该填充。

- **碰撞**：宿主方块和填充相独立生效；红石填充不加碰撞。

- **输入/输出按宿主相应面露出判定**：红石/中继器/比较器的输入/输出、中继器/比较器的侧向输入、
  比较器的容量检测、侦测器的观察面/输出面都会被宿主方块相应方向的完整表面拦截；红石线也能连接到计划刻元件宿主
  （中继器/比较器的输入与输出面、侦测器的输出面）。

- **填充的 FluidState 出口**

  - 黑曜石、冰、霜冰、红石、中继器、比较器、侦测器各登记一个原版 `Fluid`；水与熔岩沿用
    `minecraft:water` / `minecraft:lava`。`level.getFluidState(pos)` 对任何含填充的宿主格
    返回完整参数，F3、实体、桶、炼药锅与第三方 mod 都能读到。
  - 方块状态入口 `BlockState.getFluidState()` 维持原样：只报告水和熔岩；渲染仍由动态模型负责。
  - 新增子开关 `fillingFluidState`（默认开），只在 `fillingEnabled=true` 时有效。关闭它时不注册
    7 个填充流体、坐标入口回到原版结果，但 `filling` 属性、旁路表和现有玩法照常工作。
  - `/liquidphase get <pos>`、`/liquidphase set <pos> <fluid>`、`/liquidphase clear <pos>`
    （仅服务端，权限等级 2）用于查看/写入/清空填充；流体写法与 F3、日志、自检一致，例如
    `liquidphase:repeater[delay=2,facing=east,locked=false,powered=true]`。

- **传送门也是宿主**：下界门 / 末地门 / 末地折跃门可含填充相。它们原版没有 `WATERLOGGED`，
  由注入器补上该布尔属性。

- **填充相不随活塞或下落方块移动**：黑曜石填充相一律推不动；其余填充相被推/拉走时
  留在原格（被覆盖/摧毁 → 弹出物品；被清空 → 按存活条件保留或掉落），红石填充与计划刻元件条目同样不随动。
  下落方块（钟乳石、脚手架等）在起点保留填充，实体本身被剥掉填充，落地后不再携带。
  粘性拉回/剩余清格时计划刻元件填充在能存活时留下真实计划刻元件方块，否则掉物品。

### 功能二：炼药锅（仅服务端，原版方块可表达的部分）

- 熔岩锅 + 水 → 掉落 1 个黑曜石、锅清空。
- 水锅 + 熔岩 → 按水位 3/2/1 掉落 石头 / 圆石 / 圆石台阶、锅清空。
- 空锅收流体：**只收六向直接接触的源**（水→水锅，熔岩→熔岩锅）。
- 混凝土粉末 + 水锅 → 消耗 1 水位，1 个粉末换成对应颜色的混凝土（16 色）。
- 细雪锅遇水/熔岩 → 满水锅。
- 发射器：液体物品填锅、空桶抽锅/抽液体、玻璃瓶从水锅装水瓶；漏斗：流体锅 ↔ 液体物品。
- **桶与锅**（功能三开启时）：手持空桶**左键**水锅/熔岩锅 → 整锅一次拆空并掉落对应液体物品，
  **锅本身保留**；只有满锅才能取（水锅要求 3 级水位）。右键取水被禁用（桶不再被换成液体物品，
  也不再凭空消失）；拿液体物品往空锅/未满水锅倾倒照常填锅，消耗 1 个且不返还空桶。
  发射器空桶抽锅、漏斗抽锅同样按满锅口径。功能三关闭时全部回到原版桶语义。
- 暂未添加药水锅、染色锅、装黑曜石的锅。

### 功能三：玩家与液体互动（双端必装）

- 手持**空桶**左键液体（水源、熔岩源、含熔岩方块的熔岩填充）→ 瞬间"挖掉"并**掉落液体物品**（不直接进包）。
- 手持水/熔岩"液体物品"右键 → 像放方块一样放液体：对可含水方块写入填充/含水，对空气放流体，
  消耗 1 个、不返还空桶。合成/其他消耗也不再返还空桶。
- 装了 mod 的客户端手持空桶时，准星会对液体启用流体射线（原版射线打不中液体）。
- 水桶/熔岩桶显示成本 mod 的“液体物品”（水滴图标 + 名称“水”/“熔岩”）只在握手确认服务端启用功能三后生效；
  连没有安装本 mod 的服务器（或服务端/本地关闭 `liquidInteraction`）时，它们仍显示原版水桶/熔岩桶的图标与名称。
- 创造模式：仍只有空桶能挖，挖不掉落；放置不消耗。

---

## 必须双端装 / 只要服务端装

| 功能 | 双端必装 | 仅服务端 |
| --- | --- | --- |
| 功能一（填充属性、含熔岩/冰/黑曜石/霜冰、红石填充、计划刻元件填充） | ✅ | — |
| 功能二（炼药锅转化、发射器、漏斗） | — | ✅ |
| 功能三（液体物品、桶左键挖掘、准星射线） | ✅ | — |

**关闭双端功能以兼容原版客户端**：编辑 `config/liquidphase.json`，把 `fillingEnabled` 与 `liquidInteraction` 置 `false`。
关闭后服务端跳过状态注入与新方块注册，所有产生新填充的路径返回拒绝；**旧存档里已有的填充会直接丢失**（原版状态回退机制决定，无法补救）。

## 怎么玩

1. 装 Fabric Loader + Fabric API，把 jar 放进 `mods/`。
2. 拿熔岩桶点楼梯侧面 → 楼梯变含熔岩；用水桶点它 → 变含黑曜石，破坏楼梯掉楼梯 + 留下黑曜石。
3. 放一个含水楼梯（水桶点楼梯）→ 低温会冻成含冰楼梯；光照够了会化回水填充。
4. 空桶左键水源 → 掉落"水"物品；拿着它右键空气 → 放一个水源，物品消失、没有桶。
5. 熔岩锅旁边倒水 → 掉黑曜石；水锅上倒熔岩 → 按水位掉石头/圆石/圆石台阶。
6. 拿红石粉点楼梯 → 楼梯变成**含红石线的楼梯**（红石外壳按功率着色）。
   也可以反过来：把楼梯/台阶等可含水方块**放进红石线所在的那一格**，那条线就被吸进宿主、
   变成含红石填充的方块（功率沿原线）。
7. **普通右键**宿主，手持中继器/比较器/侦测器 → 计划刻元件贴到宿主表面。
   **潜行右键**仍是原版"把计划刻元件放在宿主上面一格"（需要真实计划刻元件方块时用它）。
   任何相容宿主都能装配（下半砖、下半楼梯、整格方块、上半砖都行）。整格方块的所有面都是完整整面，
   装在上面的计划刻元件没有可用的输入/输出面；上半砖只有顶面是完整整面，其余面仍可输入/输出。
   点**旁边**的方块、让计划刻元件"落进"宿主格也能装配（与冰/黑曜石/红石粉的手势一致）；
   发射器/命令/其它 mod 放下计划刻元件物品同样会装配（不要求有玩家）。
   左键计划刻元件会先拆下它并掉落对应物品，宿主保留。
   装好之后再**普通右键**（宿主本身没有使用键交互时）可以调档：
   中继器延迟 1→2→3→4→1、比较器在比较/减法之间切换。
   给含红石填充/计划刻元件的宿主**充水**时，水会把它们冲落成对应物品（红石粉/计划刻元件物品）后正常含水。
8. 拿空桶**左键**水锅/熔岩锅 → 整锅拆空、掉落"水"/"熔岩"物品；**锅本身保留**。
   只有满锅才能取（水锅必须是 3 级）；右键对着锅不再取水。

---

## 兼容性注意

- **移除本 mod 会丢失所有填充相**（含熔岩/冰/黑曜石/红石填充）与旁路表里的计划刻元件；
  `world/data/liquidphase_<dimension>.dat` 也不会再被读取。
- 本 mod 独占"填充相"语义，**不兼容 Fluidlogged 这类通用 fluidlogged mod **。
- **与第三方资源包自动兼容**：资源包覆盖宿主 blockstate
  （`assets/minecraft/blockstates/<宿主>.json`——栅栏/树叶/告示牌类包很常见）时，
  客户端会把填充部件**合并进包的定义**，包只生效于宿主 part、填充照常显示，
  并且不会改动包的宿主几何。日志有一条 `merged filling overlays into …`，
  无法合并时为 `overlay could not be merged …`。针对本 mod 的资源包
  （引用 `liquidphase:` 模型）不受合并影响，仍可整体覆盖。
  配置 `packMerge=false` 会**关闭合并**，此时填充部件整体丢失，仅用于排查问题。
- 含红石填充方块不与原版红石线行为一致，例如没有弱充能方块能力。
- **状态数**：`filling` 共 **8** 个取值（`none` + 7 个材料类别）。
  1.21.11 注入 **413** 个方块、总状态 **176,563**（含给传送门补的 WATERLOGGED）（方案 C 预算档）；启动注入时间仍随宿主数增长。
- 1.21.1+ 的 `barrier` 仍是相容宿主（红石填充正常显示），但桶/放置吸收/相邻熔岩充不进填充：
  原版对 barrier 的流体接受是"创造模式限定"，而填充充入的探测调用不携带玩家身份
  （熔岩桶点 barrier 只是拒绝，不会崩）。
- 1.19.4/1.20.1 的状态注入使用 **Statement** 依赖。
- **依赖下限**：`fabricloader` 按各版本实测最小需求声明（1.19.4 ≥0.15.0、1.20.1 ≥0.16.10、
  1.21.1 ≥0.15.11、1.21.10 ≥0.17.0、1.21.11 ≥0.17.3、26.3 ≥0.19.3），
  `minecraft` 仍是补丁级匹配（`~x.y.z`），`fabric-api` 与 `statement` 为必需依赖。
- ⚠️ **旧 loader + 新 JDK 会启动失败**：loader 0.15.x/0.16.x 内置的 Mixin 读不了 JDK 25 的类
  （`Unsupported class file major version 69`），这不是本 mod 的问题。用 JDK 25 时请把 loader
  升到较新版本，或改用 JDK 17/21 启动。

## 已知限制

1. **旧存档不兼容**：`filling` 的取值域已变更（8 个材料类别），旧状态无法映射。
2. **整格方块上的计划刻元件没有可用的输入/输出面**：整格方块与整格宿主的所有面都是完整整面，
   装在上面的计划刻元件不会输入或输出；上半砖只有顶面是完整整面，其余面仍可输入/输出。
6. **含固体填充的传送门会被整格碰撞堵住**：下界门/末地门/末地折跃门都是相容宿主，
   冰/霜冰/黑曜石填充按通用规则给整格碰撞。
4. **Sodium/光影**：渲染走 Fabric Rendering API（Indigo），未承诺 Sodium 兼容。
5. 红石填充没有弱充能方块能力。
10. **中继器/比较器只渲染杆与红条**：原版的 2px 平滑石底板不画；中继器锁定态额外画原版
    基岩锁条（替换活动杆、固定杆保留），未锁定态仍是两根杆。杆/红条/锁条按
    1/16 像素列各自贴在宿主顶面；在楼梯上，高半格那一侧的杆会随顶面升到方块顶面之上
    （这就是"每像素搭在相应最高处"的直接结果）。
14. 计划刻元件填充与原版独立方块的行为差异：
    - **计划刻元件宿主格的 `isSignalSource()` 仍是 false**：无坐标的状态级判定做不到按格等价。
      两个原版调用点已按坐标补齐（计划刻元件格**禁止刷怪**——半砖上的计划刻元件会让整格禁止刷怪，
      与原版计划刻元件所在格一致；铁轨朝向按"恰好 3 个潜在连接 + 旁边是计划刻元件宿主"更新）；
      **任意第三方 mod 直接调 `isSignalSource()`** 的那条做不到，仍需视为差异。
    - **侦测器不提供碰撞**（原版是整格碰撞），这是"计划刻元件贴在宿主表面"表示法的有意取舍；
      中继器/比较器同样不加碰撞。
    - **计划刻元件可以放在任何相容宿主上**（含整格方块、上半砖）；整格方块上装出来的计划刻元件没有可用的
      输入/输出面（上半砖保留除顶面外的面）。
15. **1.21.11 的 `TryFindLand`** 仍会把含填充格当作“有流体”而拒绝作为寻陆目标；
    26.3 已改用方块状态入口，不受影响。这是 AI 寻路的轻微差异，不影响玩家机制。

## English

Let waterloggable blocks hold a **filling** besides water:
lava, obsidian, ice, frosted ice, and redstone wire / repeaters / comparators / observers working on the host surface.
One block = the host block itself + at most one filling.

**Supported:** Fabric 1.19.4 / 1.20.1 / 1.21.1 / 1.21.10 / 1.21.11 / 26.3.

### Feature 1 — more logged blocks (required on both sides)

- **Lava inside**: a lava bucket (or a liquid-lava item), a dispenser, or a lava source flowing into a waterloggable block fills it.
  The contained lava is a real source: it flows out through the faces the host block leaves open, is fed by neighbouring lava using
  vanilla shape checks, emits light 15, ignites entities inside, and reproduces vanilla fire spread on random ticks.

  > Hosts that override `placeLiquid` themselves (slabs, candles, campfires, dried ghasts…) get their lava branch handled by a dedicated mixin.

- **Water flushing**: water flushes a **washable** filling (currently redstone and scheduled-tick components); ice / frosted ice / obsidian / lava cannot be flushed.
- **Right-click tuning**: when the host has no use-key interaction of its own, right-clicking it cycles the
  contained repeater's delay (1→2→3→4→1) or the comparator's mode (compare↔subtract). Hosts that consume the click
  (chests, signs, trapdoors, light blocks…) keep vanilla behaviour; a block in hand still places and a scheduled-tick component in hand
  still assembles. Sneak right-click is unaffected.
- **Solidification**: water next to a lava-containing block turns its filling into **obsidian** (with the vanilla fizz).
- **Ice / frosted ice**: during cold precipitation, water-containing blocks freeze (vanilla only freezes water source blocks;
  this mod extends the check to hosts). Ice melts back to water when lit; in water-evaporating dimensions it simply disappears.
  Frosted ice follows the vanilla AGE 0–3 crack progression and neighbour rules (`frosted_0`…`frosted_3`).
- **Breaking**: breaking a filled block drops the host loot first and then tries to leave the filling in the cell; when mining,
  a crosshair on an exposed host part mines at host speed, while an exposed filling mines at the filling material's speed and drops
  (obsidian needs a diamond pickaxe; ice/frosted ice melt to water without silk touch; frosted ice has no item)
  (`filling=none` sibling states participate in the hit test, so shape-table hosts are not misjudged).
- **Removing the filling**: empty bucket with left-click when feature 3 is on (right-click when it is off). Solid fillings cannot be collected.
- **Placement absorption**: point an ice/obsidian item at a waterloggable block to fill it; place a waterloggable block into a tile holding
  ice/obsidian/a lava source to absorb that filling.
- **Collision**: the host and the filling collide independently; the redstone filling adds no collision.
- **I/O follows the host faces**: redstone/repeater/comparator inputs and outputs, repeater/comparator side inputs, the comparator's
  capacity detection, and the observer's detection/output faces are all blocked by a full host face in that direction; redstone wire
  also connects to scheduled-tick component hosts (both input and output faces of repeaters/comparators, the output face of observers).
- **FluidState exposure**

  - Obsidian, ice, frosted ice, redstone, repeater, comparator and observer each register one vanilla `Fluid`; water and lava
    keep `minecraft:water` / `minecraft:lava`. `level.getFluidState(pos)` returns the full parameters for any filled host cell,
    readable by F3, entities, buckets, cauldrons and third-party mods.
  - The block-state entry `BlockState.getFluidState()` stays as-is: it reports only water and lava; rendering is still handled by the dynamic model.
  - The sub-switch `fillingFluidState` (default on) only takes effect when `fillingEnabled=true`. Turning it off skips the seven
    filling fluids and the coordinate entry returns vanilla results, while the `filling` property, side table and existing gameplay keep working.
  - `/liquidphase get <pos>`, `/liquidphase set <pos> <fluid>` and `/liquidphase clear <pos>` (server only, permission level 2)
    inspect, write or clear fillings; the fluid notation matches F3/log/selftest, for example
    `liquidphase:repeater[delay=2,facing=east,locked=false,powered=true]`.
- **Portals are hosts too**: nether portals / end portals / end gateways can hold fillings. They have no vanilla `WATERLOGGED`, so the injector adds that boolean property.
- **Fillings never travel with pistons or falling blocks**: an obsidian filling is unpushable; other fillings stay at the origin cell
  when pushed/pulled (covered/destroyed → items pop; cleared → retained or dropped by survival), and redstone/component entries likewise.
  Falling blocks (pointed dripstone, scaffolding, …) keep the filling at the origin, the entity itself is stripped, and it no longer carries
  the filling after landing. On the pull/clear path, a scheduled-tick component filling stays as a real component block when it can survive, otherwise its item drops.

### Feature 2 — cauldron behaviour (server-side only, vanilla-representable part)

Lava cauldron + water drops one obsidian and empties; water cauldron + lava drops stone/cobblestone/cobblestone slab by level 3/2/1;
empty cauldrons collect only **directly adjacent** source fluid; concrete powder + water cauldron hardens into 16 coloured concretes
(one level each); powder-snow cauldron + water/lava becomes a water cauldron; dispensers fill/empty cauldrons and bottles;
hoppers move liquid items in and out of fluid cauldrons.

With feature 3 on, buckets interact with cauldrons the "liquid item" way: **left-click** a water/lava cauldron with an empty bucket
to empty the whole cauldron and drop the matching liquid item **without breaking the cauldron itself**; only a full cauldron
(water cauldron at level 3) can be emptied. Right-click pouring is disabled (the bucket is never swapped away);
pouring a liquid item into an empty/partially filled cauldron still fills it but consumes one item with no bucket returned.
**Currently not** included: potion cauldrons, dyed-water cauldrons, obsidian-block cauldrons.

### Feature 3 — player ↔ liquid interaction (required on both sides)

Left-click liquids with an **empty bucket** to instantly mine them and **drop the liquid item**; right-click with a water/lava liquid item
to place liquid like a block (**one consumed, no bucket returned**, and no remainder in recipes). A modded client enables fluid rays for the
crosshair while holding an empty bucket. Creative mode keeps bucket-only mining with no drops and free placement.
The water/lava bucket liquid-item appearance (droplet icon and the names "Water"/"Lava") only applies after the handshake confirms feature 3
on the server; connecting to a server without this mod (or with `liquidInteraction` off) keeps the vanilla bucket icon and name.

### Both sides vs server only

| Feature | Both sides | Server only |
| --- | --- | --- |
| Feature 1 (fillings, scheduled-tick components) | ✅ | — |
| Feature 2 (cauldrons, dispensers, hoppers) | — | ✅ |
| Feature 3 (liquid items, mining, raycast) | ✅ | — |

Turn the two-sided features off for vanilla clients via `config/liquidphase.json` (`fillingEnabled`, `liquidInteraction` = `false`).
Existing fillings in old worlds are then **lost permanently** (vanilla drops unknown states).

### Compatibility notes

Removing this mod loses every filling and every side-table scheduled-tick component; `world/data/liquidphase_<dimension>.dat` is no
longer read. It does not interoperate with generic fluidlogged mods (coexistence is not supported, data is not shared).
The filling property is `filling`. Resource packs are merged automatically: when a pack replaces a host's blockstate
JSON, the client merges the filling parts into the winning definition, so the pack only affects the host part, the
filling visuals survive, and the pack's own host geometry is left untouched. A log line reports every merge
(`merged filling overlays into …`), and `overlay could not be merged …` when a definition cannot be merged. Packs made
for this mod (referencing `liquidphase:` models) still override freely; `packMerge=false` disables merging entirely
(filling parts are then lost — for troubleshooting only).
Redstone-filling blocks are not guaranteed to match vanilla wire behaviour (no weak charging capability for example).
`barrier` is not a filling host on 1.19.4/1.20.1 (those versions have no `WATERLOGGED` on it); on 1.21.1+ it stays a
host, but bucket/placement fill is refused there (vanilla only accepts fluids on barriers in creative mode).
Feature 3 is client driven but server authoritative, so the server announces itself with a `liquidphase:handshake`
packet on join and the client only enables its filling features after receiving it. A vanilla server never sends it, so
the client falls back to vanilla behaviour there (single player works because the integrated server still sends the
handshake).
1.19.4/1.20.1 use **Statement** for state injection (shipped as a dependency).
Dependency floors follow each version's real minimum (`fabricloader` 0.15.0 / 0.16.10 / 0.15.11 /
0.17.0 / 0.17.3 / 0.19.3 respectively), `minecraft` stays patch-level (`~x.y.z`), and `fabric-api` plus
`statement` remain required. Note: loader 0.15.x/0.16.x bundle an old Mixin that cannot read JDK 25 class
files (`Unsupported class file major version 69`) — use a newer loader or JDK 17/21 in that case.

### Known limitations

1. **Old worlds are incompatible**: the `filling` value domain changed (8 material classes); old states cannot be mapped.
2. **Scheduled-tick components on full-cube hosts have no usable I/O face**: every face of a full-cube host is a full square,
   so a component there neither reads nor outputs; a top slab has only its top face full, so its other faces still work.
3. **Portals containing a solid filling are blocked by full-cube collision**: nether portals / end portals / end gateways are
   filling-capable hosts, and ice/frosted ice/obsidian apply the usual full-cube collision.
4. **Sodium / shaders**: rendering uses the Fabric Rendering API (Indigo); Sodium compatibility is not promised.
5. The redstone filling has no weak-charging capability.
6. **Repeaters/comparators draw only rods and the red bar**: the vanilla 2px smooth-stone base is not drawn. A locked
   repeater additionally draws the vanilla bedrock lock bar in place of the movable torch, while the fixed torch
   remains; unlocked keeps both torches. Rods/bar/lock bar are seated per 1/16-pixel column; on stairs the high-step
   side follows the surface and can rise above the block top (a direct consequence of "every pixel rests on its own
   highest point").
7. **Scheduled-tick component filling behaviour differences**:
   - **`isSignalSource()` on a scheduled-tick component host is still false**: it is a position-less state predicate. The two
     vanilla call sites are covered positionally (scheduled-tick component cells block natural spawns — a component on a slab blocks
     spawns for the whole cell, exactly like a vanilla component block; rails update their direction when a
     neighbouring scheduled-tick component host is involved and the rail has exactly 3 potential connections). A **third-party mod
     calling `isSignalSource()` directly** still sees a difference.
   - **Observers provide no collision** (vanilla is a full cube) — an intentional trade-off of the
     "scheduled-tick component drawn on the host surface" representation; repeaters/comparators add no collision either.
   - **Scheduled-tick components can be placed on any filling-capable host**, including full blocks and top slabs; on a full-cube
     host every face is full, so the component has no usable I/O face (top slabs keep their other faces).
8. **`TryFindLand` on 1.21.11** still sees a filled cell as non-empty and refuses it as a land target;
   26.3 reads the block-state entry and is unaffected. This only changes a minor AI path.

### Licence

WTFPL v2 — see `LICENSE`. Credits: Lavalogged (MIT), Statement (MIT), cauldronfix (CC0), Fluidlogged (MIT);
cauldron-expansion (CC-BY-NC-SA) used for **behaviour comparison only**, no code or assets copied.
Decompiled sources via guardian, used locally for verification only.
