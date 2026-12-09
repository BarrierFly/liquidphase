# 液相 Liquid Phase

**中文** | [English](#english)

中文部分约 4660 字，英文部分约 2271 词，各需要 10~15 分钟阅读。LICENSE 71 词，阅读需 1 分钟以内。

让"可含水方块"（楼梯、台阶、墙、栅栏、告示牌、箱子、树叶、蜡、锁链……）能额外持有一个**填充相**：
熔岩、黑曜石、冰、霜冰，以及在宿主表面工作的红石线 / 中继器 / 比较器 / 侦测器。
一格 = 宿主方块 + 至多一个被含的填充。

支持 **Fabric** 1.19.4 / 1.20.1 / 1.21.1 / 1.21.10 / 1.21.11 / 26.3。

---

## 这个 mod 做了什么

### 功能一：更多 logged 方块（双端必装）

- **含熔岩**：熔岩桶（或液体熔岩物品）右键可含水方块、发射器装填、熔岩源流进该格，都会让它变成"含熔岩方块"。
  内部熔岩是真实化熔岩源：按宿主形状从没被固体填充挡住的方向流出，也会被相邻熔岩按形状灌入；
  整格发光 15；处于其中的实体会着火；随机刻复刻原版火蔓延。
  
  > 台阶/蜡烛/营火/干化恶魂等自己覆写了 `placeLiquid` 的宿主由专门 mixin 接管熔岩分支：
  > 熔岩桶右键、相邻熔岩按形状灌入、放置吸收都可用。见 `docs/host-coverage-audit.md` §4.3。
- **充水冲落**：水会冲掉宿主里的**可冲落填充相**——红石填充掉红石粉、元件掉对应元件物品
  ——然后照常含水，对齐原版"水冲掉红石粉/红石火把"。是否可冲落是按条目种类**实时判断**的
  （`FillingExtra.isWashable`），以后新增可冲落种类不用改水的判定。材料填充（冰/霜冰/黑曜石/熔岩）
  不受影响：仍按"水不能直接替换材料填充"的既有规则处理。
- **右键调档**：宿主自己没有使用键交互时，右键它就能调所含元件档位——
  中继器延迟 1→2→3→4→1、比较器在比较/减法之间切换。宿主自带使用键交互的（箱子、告示牌、
  活板门、光源方块……）保持原版行为；手持方块右键仍是放置、手持元件右键仍是装配。
  **潜行右键**不受影响。
- **凝固**：含熔岩方块旁边出现水 → 含熔岩变为**含黑曜石**，伴随嘶声粒子。
- **含冰 / 含霜冰**：雨天低温下"含水的方块"会冻结成含冰填充（原版只会冻水源方块，本 mod 把判定扩展到宿主）；
  冰填充在光照足够时融化回水填充；下界/水蒸发维度融化时直接消失。
  霜冰填充按原版 AGE 0–3 的裂纹推进与相邻融化规则演化（`frosted_0`…`frosted_3`）。
- **破坏保留 / 存活判定**：破坏含填充方块 → 先按原版掉落宿主战利品，然后尝试把填充留在原格：
  材料填充变成真实熔岩源 / 黑曜石 / 冰 / 霜冰；红石填充变成红石线（保留原功率，随后像原版一样按邻居重算）；
  元件填充变成对应朝向/延迟/模式的原版元件方块。
  **只有实体化后的方块在该位置能存活时才留下，否则掉落对应物品**（冰/霜冰没有物品）。
  因此红石线/中继器/比较器/侦测器在宿主消失、下方又没有支撑时会正常掉落，不会被强行留在空中。
  **被另一个方块直接替换时不弹出填充/条目物品**：材料填充随旧状态消失，红石/元件条目只清表。
  **含填充方块本身可以像原版方块一样正常破坏**：准星落在宿主露出的部分就按宿主材质挖，落在填充露出的部分才按填充材质挖
  （`filling=none` 的兄弟状态参与命中判定，形状表型宿主也不会误判）。
- **收走填充**：功能三开启时空桶左键；关闭时空桶右键。固体填充（冰/霜冰/黑曜石）不响应右键收取。
- **放置吸收**：拿冰/黑曜石物品指向可含水方块 → 写入该格；把可含水方块放进冰/黑曜石/熔岩源所在的格子 → 吸收该填充。
- **碰撞**：宿主方块和填充相独立生效；红石填充不加碰撞。
- **直接挖填充**：准星指向填充露出的部分时，挖掘速度与掉落按填充材质计算（黑曜石需钻石镐；冰/霜冰不精准采集则化水，霜冰无物品）。
- **所有宿主的填充都是"内缩叠加层"**：宿主模型始终照常渲染，填充材质是一层比方块小 0.25px 的立方体。
  覆盖层由动态模型按状态发射，每个面各自选渲染图层：冰/霜冰走半透明层、
  黑曜石走 cutout 层。
- **渲染**：中继器/比较器只显示杆（红石火把，含点亮光晕）和红条，按
  1/16 像素列逐列搭在宿主顶面（台阶上会有逐像素落差），不再画 2px 平滑石底板。
  **中继器锁定态显示原版锁形**：活动杆被基岩锁条替换、固定杆保留（锁条同样逐列贴宿主顶面）；
  未锁定态仍是两根杆。侦测器只显示"脸部"和输出口两块裁切平面；观察面或输出面被宿主整面盖住时，
  该面换成叉形"无效"贴图（眼睛 / 圆形端口变叉），另一面保持原样
  （六朝向预烘焙、固定在方块内、画在宿主相应表面外侧一层、双面内外可见），
  不显示任何完整表面。
  **输入/输出按宿主相应面露出判定**：红石/中继器/比较器的输入/输出、中继器/比较器的侧向输入、
  比较器的容量检测、侦测器的观察面/输出面都会被宿主方块相应方向的完整表面拦截；红石线也能连接到元件宿主
  （中继器/比较器的输入与输出面、侦测器的输出面）。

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

### 功能三：玩家与液体互动（**强制双端**）

- 手持**空桶**左键液体（水源、熔岩源、含熔岩方块的熔岩填充）→ 瞬间"挖掉"并**掉落液体物品**（不直接进包）。
- 手持水/熔岩"液体物品"右键 → 像放方块一样放液体：对可含水方块写入填充/含水，对空气放流体，
  消耗 1 个、不返还空桶。合成/其他消耗也不再返还空桶。
- 装了 mod 的客户端手持空桶时，准星会对液体启用流体射线（原版射线打不中液体）。
- 创造模式：仍只有空桶能挖，挖不掉落；放置不消耗。

> ⚠️ **功能三必须客户端与服务端都装**。只装服务端的原版客户端：桶的装/倒会被禁用，且因为原版射线打不中液体，无法挖液体（这是不装客户端功能时的固有限制）。

---

## 必须双端装 / 只要服务端装

| 功能 | 双端必装 | 仅服务端 |
| --- | --- | --- |
| 功能一（填充属性、含熔岩/冰/黑曜石/霜冰、红石填充、元件填充） | ✅ | — |
| 功能二（炼药锅转化、发射器、漏斗） | — | ✅ |
| 功能三（液体物品、桶左键挖掘、准星射线） | ✅ | — |

**关闭双端功能以兼容原版客户端**：编辑 `config/liquidphase.json`，把 `fillingEnabled` 与 `liquidInteraction` 置 `false`。
关闭后服务端跳过状态注入与新方块注册，所有产生新填充的路径返回拒绝；**旧存档里已有的填充会直接丢失**（原版状态回退机制决定，无法补救）。

### 填充的 FluidState 出口（0.3.0）

- 黑曜石、冰、霜冰、红石、中继器、比较器、侦测器各登记一个原版 `Fluid`；水与熔岩沿用
  `minecraft:water` / `minecraft:lava`。`level.getFluidState(pos)` 对任何含填充的宿主格
  返回完整参数，F3、实体、桶、炼药锅与第三方 mod 都能读到。
- 方块状态入口 `BlockState.getFluidState()` 维持原样：只报告水和熔岩；渲染仍由动态模型负责。
- 新增子开关 `fillingFluidState`（默认开），只在 `fillingEnabled=true` 时有效。关闭它时不注册
  7 个填充流体、坐标入口回到原版结果，但 `filling` 属性、旁路表和现有玩法照常工作。
- `/liquidphase get <pos>`、`/liquidphase set <pos> <fluid>`、`/liquidphase clear <pos>`
  （仅服务端，权限等级 2）用于查看/写入/清空填充；流体写法与 F3、日志、自检一致，例如
  `liquidphase:repeater[delay=2,facing=east,locked=false,powered=true]`。

---

## 怎么玩

1. 装 Fabric Loader + Fabric API，把 jar 放进 `mods/`。
2. 拿熔岩桶点楼梯侧面 → 楼梯变含熔岩；用水桶点它 → 变含黑曜石，破坏楼梯掉楼梯 + 留下黑曜石。
3. 雨天放一个含水楼梯（水桶点楼梯）→ 低温会冻成含冰楼梯；光照够了会化回水填充。
4. 空桶左键水源 → 掉落"水"物品；拿着它右键空气 → 放一个水源，物品消失、没有桶。
5. 熔岩锅旁边倒水 → 掉黑曜石；水锅上倒熔岩 → 按水位掉石头/圆石/圆石台阶。
6. 拿红石粉点楼梯 → 楼梯变成**含红石线的楼梯**（红石外壳按功率着色）。
   也可以反过来：把楼梯/台阶等可含水方块**放进红石线所在的那一格**，那条线就被吸进宿主、
   变成含红石填充的方块（功率沿原线）。
7. **普通右键**宿主（下半砖、下半楼梯等顶面留有空腔的宿主），手持中继器/比较器/侦测器
   → 元件贴到宿主表面。**潜行右键**仍是原版"把元件放在宿主上面一格"（需要真实元件方块时用它）。
   点**旁边**的方块、让元件"落进"宿主格也能装配（与冰/黑曜石/红石粉的手势一致）；
   发射器/命令/其它 mod 放下元件物品同样会装配（不要求有玩家）。
   左键元件先拆元件并掉落对应物品，宿主保留；破坏宿主时元件按“实体化后能否存活”处理
   （有支撑就留下真实元件方块，没支撑才掉物品）。元件只能放在顶面有空腔的宿主上
   （整格方块、上半砖放不下）。
   装好之后再**普通右键**（宿主本身没有使用键交互时）可以调档：
   中继器延迟 1→2→3→4→1、比较器在比较/减法之间切换。
   给含红石填充/元件的宿主**充水**时，水会把它们冲落成对应物品（红石粉/元件物品）后正常含水。
8. 拿空桶**左键**水锅/熔岩锅 → 整锅拆空、掉落"水"/"熔岩"物品；**锅本身保留**。
   只有满锅才能取（水锅必须是 3 级）；右键对着锅不再取水。

---

## 兼容性注意

- **移除本 mod 会丢失所有填充相**（含熔岩/冰/黑曜石/红石填充）与旁路表里的元件；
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
- **红石填充/元件填充不占 `filling` 取值**：红石功率与元件参数在旁路表里（见"方案 C"），
  不注册任何新方块；方块仍是原版楼梯/台阶/墙/栅栏。红石外壳与元件几何由动态模型按坐标
  发射，外壳亮度随功率变化。覆盖面口径仍是"运行时真的拿到 `filling` 属性的方块"，
  清单由 `tools/gen_filling_blocks.py` 从原版注册表推导，并用运行时注入数硬校验。
- **旁路表同步是整块替换**：客户端按区块请求一次，服务端回该区块的完整权威快照，客户端
  **整块替换**（不是合并）——本地残留会被自愈，被清除的位置也会标脏重画；单格变化仍走
  `extra_update`。材料填充的 filling-only 状态变化同样会强制重画所属 section
  （`ModelManager.requiresRender` 补门）。
- **吸收按"可替换填充相"规则判定**：向宿主写材料填充相时只看**现有填充相**——
  空格 / 含水 / 含熔岩填充可替换（冰替换水=冻结、熔岩或黑曜石替换水、黑曜石覆盖熔岩填充），
  冰/霜冰/黑曜石填充不可替换、材料按不可放置处理。红石/元件条目走单独的
  `canAcceptExtra`：现有条目必须为空，且 `filling` 为 `none` 或熔岩（水/熔岩会被清回
  `none`）。水的流体路径不变：水桶/水流仍只进无填充宿主，水不能直接替换熔岩填充
  （含熔岩填充宿主遇水邻居走凝固成黑曜石填充）。
  **"这一格装着哪种填充"只由 `FillingAbsorption.cellOf` 判定一处**（0.2.6）：
  交互层、`Level.setBlock` 改写层、下落方块、放置接受层都委托它，新增填充种类只需改一处。
- **红石填充初始功率按"是不是重新放置"区分，落地后一律立即重算**：
  **新放置**（红石粉点宿主、改写层把线状态写进宿主格）的初始状态是"单独放置红石粉"的
  初始状态——功率 0；**吸收**（宿主放进/落进红石线格）那格的红石线本来就在、不是重新
  放置，初始功率**沿用原线**。以初始状态落地后，该格像原版红石线一样立即按邻居
  重算出真实功率。
- **告示牌/箱子/屏障/光源方块等原生"不渲染方块模型"的宿主也能显示填充**：全部填充宿主状态
  强制 `getRenderShape = MODEL`，宿主本体仍由各自的原版渲染路径绘制；
  这些方块的 blockstate 模型本身没有 `elements`，不会凭空多出宿主几何。
- **状态数**：`filling` 共 **8** 个取值（`none` + 7 个材料类别）。
  1.21.11 注入 **413** 个方块、总状态 **176,563**（含给传送门补的 WATERLOGGED）（方案 C 预算档）；启动注入时间仍随宿主数增长。
- 含固体填充方块的**填充覆盖层**是一层内缩 0.25px 的填充材质立方体，碰撞是**宿主 ∪ 整格的组合形状**
  （对所有宿主一致，挂在状态级；栅栏/玻璃板/铁栏杆、墙、墙悬挂告示牌、脚手架这些
  自己覆写碰撞的宿主也生效——栅栏/墙延伸到方块外的碰撞柱照常保留）。挖掘按双口径：
  准星落在宿主露出的部分就挖宿主，落在填充露出的部分就挖填充。黑曜石填充需要钻石镐才能挖动填充本身。
- **熔岩桶右键按原版倒水优先级**（与原版"水桶点方块"完全同规则）：
  原版交互不消费右键的宿主（楼梯/台阶/栅栏/玻璃板/树叶等）→ 右键直接灌入；
  原版交互消费右键的宿主（**活板门开关、箱子/末影箱开箱、光源方块调亮度、告示牌开编辑、
  装饰陶罐收纳、搁物架/铜傀儡雕像交互**）→ 原版行为优先、不灌入，
  和"水桶点活板门只会开关它"一样。要给这些宿主灌填充：**潜行右键**（原版绕过方块交互）、
  发射器、或放置吸收（拿方块放进熔岩源格）。
- **传送门也是宿主**：下界门 / 末地门 / 末地折跃门可含填充相。它们原版没有 `WATERLOGGED`，
  0.2.0 起由注入器补上该布尔属性，含水语义与其它宿主完全一致（水桶灌入/空桶取水/
  水流判定/融化回水）；含冰/霜冰/黑曜石时整格碰撞会堵住传送门（见已知限制）。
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

### 吸收机制（0.2.9，方案 A）

- **吸收是方块写入机制，不只是手持放置**：宿主通过 `Level.setBlock` 写进真实
  元件/红石线/材料/熔岩源格时，由统一改写层接管。因此玩家放置、下落方块、
  `/setblock` default/keep/replace/strict 与第三方 mod 写入都会吸收；非宿主方块
  覆盖元件仍按原版静默摧毁。`/setblock destroy` 先掉物品再写空气，不吸收；
  活塞推入元件格也保持原版摧毁语义。
- 条目在原版替换通知之前写入；比较器输出在改写点直读仍存活的方块实体，红石线
  继承旧状态功率。宿主替换真实元件不会额外掉物品；宿主格已有条目被非宿主替换时
  统一不弹出物品，只清条目。
- **合成路径**：其他 mod 把真实元件/线写进宿主格时，不产生方块实体，而是得到
  “宿主 + 元件条目”，初始功率 0 并发送世界通知；这是兼容性口径，不是原版元件。
- 原版无坐标的 `isSignalSource()` 仍无法识别填充态元件；有坐标的 vanilla 信号读取
  由独立 mixin 接管。侦测器不是二极管，不参与原版中继器的锁存判定。
- **0.2.9 修复**：原版中继器/比较器读取填充态宿主时，`getControlInputSignal` 的
  “源格 / 读取方”参数错位（0.2.8 守卫查错格、委托错位一格）；同时补上
  `DiodeBlock.shouldPrioritize` 的正前方条目判定与 `HangingEntity.survives`
  （画等直接子类）的填充宿主支撑放行。
- 含熔岩填充/冰填充的宿主不是填充材料格：宿主物品不能替换它（会正常落到上方），
  `setBlock` 替换时原填充消失且不转移。

### 客户端挖掘移除填充后的残留（0.3.0 修复）

从填充侧左键（只拆填充、宿主保留）后，0.3.0 的客户端会在服务端已经移除填充之后又把填充"吸"回去：
材料填充回退成 `filling=obsidian`，红石/元件则方块状态正确、但旁路表条目复活（动态模型继续画外壳），
直到重新加载区块才消失。根因不是 section 没标脏，而是客户端预测的 ack 还原被改写层二次吸收：
0.3.0 的填充流体出口让客户端挖掘预测解析出**真实**冰/黑曜石/红石线/元件方块；服务端移除填充后，
客户端 ack 用 3 参 `Level.setBlock` 还原预测前的宿主状态，`FillingPlacementMixin` 把这次还原当成
普通写入，按"当前是填充材料格"把填充写了回去。修复后客户端只改写**本地预测**写入
（`UPDATE_IMMEDIATE`），网络包与预测还原（`UPDATE_KNOWN_SHAPE`）原样应用；服务端不受影响。
真实客户端回归覆盖材料/红石/元件三种挖掘与 `/liquidphase clear` 远程对照。

### 已知限制（0.3.0）

1. **旧存档不兼容**：`filling` 的取值域已变更（8 个材料类别），旧状态无法映射。
2. **元件只能放在有顶面空腔的宿主**：下半砖/下半楼梯等可以（足迹内存在 `top < 1` 的列），
   整格方块、上半砖拒绝。
3. **填充相不随活塞或下落方块移动**：黑曜石填充相一律推不动；其余填充相被推/拉走时
   留在原格（被覆盖/摧毁 → 弹出物品；被清空 → 按存活条件保留或掉落），红石/元件条目同样不随动。
   下落方块（钟乳石、脚手架等）在起点保留填充，实体本身被剥掉填充，落地后不再携带。
   粘性拉回/剩余清格时红石填充留对应功率红石线；元件在能存活时留下真实元件方块，否则掉物品。
4. **中继器 `locked` 显示原版锁形**：活动杆被基岩锁条替换、固定杆保留；锁定逻辑本身不变，
   这只是视觉，locked 不再与未锁定外观完全一致（未锁定仍是两根杆）。
5. **1.19.4–1.21.11 所有填充宿主方块（所有状态）都走 CUTOUT**：红石外壳是透明底贴图，
   因此失去原版 SOLID 的 mipmap（视觉/性能取舍）；26.3 由贴图透明度自动推导。
   材料填充覆盖层**不受这条影响**：它由动态模型逐 quad 选图层（冰/霜冰 TRANSLUCENT、
   黑曜石 CUTOUT），所以半透明填充与不透明填充能各自正确显示。
6. **含固体填充的传送门会被整格碰撞堵住**：下界门/末地门/末地折跃门都是相容宿主，
   冰/霜冰/黑曜石填充按通用规则给整格碰撞。
7. **Sodium/光影**：渲染走 Fabric Rendering API（Indigo），未承诺 Sodium 兼容。
8. **`getRenderShape` 对全部填充宿主状态强制 `MODEL`**：红石/元件存在性在状态里看不出来。
   隐形宿主（barrier/light/告示牌）的 blockstate 模型本身没有 `elements`，不会凭空多出几何。
9. 红石填充没有弱充能方块能力。
10. **中继器/比较器只渲染杆与红条**：原版的 2px 平滑石底板不画；中继器锁定态额外画原版
    基岩锁条（替换活动杆、固定杆保留），未锁定态仍是两根杆。杆/红条/锁条按
    1/16 像素列各自贴在宿主顶面；在楼梯上，高半格那一侧的杆会随顶面升到方块顶面之上
    （这就是"每像素搭在相应最高处"的直接结果）。
11. **侦测器只渲染 16×16 的五官与输出口**：六朝向预烘焙，位置固定在方块内、画在宿主
    相应表面外侧 0.01；平面双面（方块内外都可见）；不渲染侧面/顶面/底面。楼梯等形状
    变化较大的宿主上，两张平面可能与宿主露出的侧脸重叠（被遮住的部分本来就不可见）。
    **观察面/输出面被宿主整面盖住时，该面换成叉形"无效"贴图**（眼睛、圆形端口变叉），
    另一面不变；判定跟着宿主当前形状走，宿主形状变化后立刻重画到正确的子模型。
12. **元件 I/O 的"露出"是整面判定**：`Block.isFaceFull` 为 false 即视为露出（与红石填充
    同一口径）；部分被宿主覆盖的面仍可作为输入/输出面。
14. **元件填充与原版独立方块的行为差异（详见 `docs/element-consistency-audit.md`）：
    - **元件宿主格的 `isSignalSource()` 仍是 false**：无坐标的状态级判定做不到按格等价。
      两个原版调用点已按坐标补齐（元件格**禁止刷怪**——半砖上的元件会让整格禁止刷怪，
      与原版元件所在格一致；铁轨朝向按"恰好 3 个潜在连接 + 旁边是元件宿主"更新）；
      **任意第三方 mod 直接调 `isSignalSource()`** 的那条做不到，仍需视为差异。
    - **侦测器不提供碰撞**（原版是整格碰撞），这是"元件贴在宿主表面"表示法的有意取舍；
      中继器/比较器同样不加碰撞。
    - **元件仍然只能放在有顶面空腔的宿主**（下半砖/下半楼梯等；整格方块/上半砖拒绝）。
    - **中继器 `locked` 显示原版锁形**（基岩锁条 + 固定杆，见第 4 条；逻辑锁定本身不变）。
15. **1.21.11 的 `TryFindLand`** 仍会把含填充格当作“有流体”而拒绝作为寻陆目标；
    26.3 已改用方块状态入口，不受影响。这是 AI 寻路的轻微差异，不影响玩家机制。

## English

Let waterloggable blocks (stairs, slabs, walls, fences, signs, chests, leaves, chains, candles, …) hold a **filling**:
lava, obsidian, ice, frosted ice, and redstone wire / repeaters / comparators / observers working on the host surface.
One block = the host block itself + at most one filling.

**Supported:** Fabric 1.19.4 / 1.20.1 / 1.21.1 / 1.21.10 / 1.21.11 / 26.3.

### Feature 1 — more logged blocks (required on both sides)

- **Lava inside**: a lava bucket (or a liquid-lava item), a dispenser, or a lava source flowing into a waterloggable block fills it.
  The contained lava is a real source: it flows out through the faces the host block leaves open, is fed by neighbouring lava using
  vanilla shape checks, emits light 15, ignites entities inside, and reproduces vanilla fire spread on random ticks.
- **Solidification**: water next to a lava-containing block turns its filling into **obsidian** (with the vanilla fizz).
- **Ice / frosted ice**: during cold precipitation, water-containing blocks freeze (vanilla only freezes water source blocks;
  this mod extends the check to hosts). Ice melts back to water when lit; in water-evaporating dimensions it simply disappears.
  Frosted ice follows the vanilla AGE 0–3 crack progression and neighbour rules (`frosted_0`…`frosted_3`).
- **Breaking keeps the filling when it can survive**: breaking a filled block drops the host loot, then tries to leave the
  real filling block behind: material filling → real lava/obsidian/ice/frosted ice; redstone filling → a wire at its power
  (then re-evaluated immediately like vanilla); scheduled-tick component filling → a real repeater/comparator/observer with its facing/delay/mode. The block is kept only if
  `canSurvive` succeeds at the cell; otherwise the filling item drops (ice/frosted ice have no item). Direct replacement
  by another block never pops filling/entry items: the material filling disappears and redstone/scheduled-tick component entries are cleared.
  The filled block itself breaks like a vanilla block: aim at a part where the host is exposed and it mines at host speed,
  aim at an exposed filling and it mines as the filling material.
- **Removing the filling**: empty bucket with left-click when feature 3 is on (right-click when it is off). Solid fillings cannot be collected.
- **Placement absorption**: point an ice/obsidian item at a waterloggable block to fill it; place a waterloggable block into a tile holding
  ice/obsidian/a lava source to absorb that filling.
- **Collision**: the solid-filling (ice/obsidian) combined collision is the **host's collision ∪ a full
  cube** — hosts whose collision column extends above the block (fences and walls are 1.5 blocks tall)
  keep the part outside the block; lava adds no collision (it is a fluid) and the redstone filling adds none either.
- **Mining the filling directly**: when the crosshair points at an exposed filling, mining speed and drops follow the filling material
  (obsidian needs a diamond pickaxe; ice melts to water without silk touch; frosted ice has no item).
  **Water flushing**: water flushes a **washable** filling — the redstone filling drops redstone dust and a scheduled-tick component
  drops its item — and then waterlogs the cell, matching vanilla "water washes away dust/torches". Washability is judged
  **live by entry kind** (`FillingExtra.isWashable`), so future washable kinds need no change here. Material fillings
  (ice/frosted ice/obsidian/lava) are unaffected.
  **Right-click tuning**: when the host has no use-key interaction of its own, right-clicking it cycles the
  contained repeater's delay (1→2→3→4→1) or the comparator's mode (compare↔subtract). Hosts that consume the click
  (chests, signs, trapdoors, light blocks…) keep vanilla behaviour; a block in hand still places and a scheduled-tick component in hand
  still assembles. Sneak right-click is unaffected.
  **Rendering narrowed to the spec**: repeaters/comparators draw only the rods (redstone torches, including the lit
  glow) and the red bar, seated per 1/16-pixel column on the host top (stepped on stairs; no 2px smooth-stone base).
  A locked repeater shows the vanilla lock shape: the movable torch is replaced by the bedrock lock bar and the fixed
  torch remains (the bar is seated on the host top per 1/16-pixel column too); unlocked variants keep both torches.
  Observers draw only the 16×16 "face" and "output port" cutout
  planes (six facings pre-baked, fixed in the block, drawn 0.01 outside the host's corresponding surface, double-sided
  so they are visible from inside and outside), with no side/top/bottom faces.
  When the host fully covers the detection or output face, that face switches to a crossed-out "invalid" texture
  (the eyes / the round port become an X) while the other face stays normal.
  **I/O follows the host faces**: repeater/comparator input and output, comparator side inputs, repeater locking, and
  the observer's detection/output faces are all gated by whether the host face is exposed; redstone wire also connects
  to scheduled-tick component hosts (both faces of a repeater/comparator, the output face of an observer).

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

### Feature 3 — player ↔ liquid interaction (**required on both sides**)

Left-click liquids with an **empty bucket** to instantly mine them and **drop the liquid item**; right-click with a water/lava liquid item
to place liquid like a block (**one consumed, no bucket returned**, and no remainder in recipes). A modded client enables fluid rays for the
crosshair while holding an empty bucket. Creative mode keeps bucket-only mining with no drops and free placement.

> ⚠️ Feature 3 needs the mod on **both** sides. With a vanilla client on a modded server, bucket fill/place is disabled and liquids cannot be
> mined (the vanilla crosshair ray never hits fluids).

### Both sides vs server only

| Feature | Both sides | Server only |
| --- | --- | --- |
| Feature 1 (fillings, scheduled-tick components) | ✅ | — |
| Feature 2 (cauldrons, dispensers, hoppers) | — | ✅ |
| Feature 3 (liquid items, mining, raycast) | ✅ | — |

Turn the two-sided features off for vanilla clients via `config/liquidphase.json` (`fillingEnabled`, `liquidInteraction` = `false`).
Existing fillings in old worlds are then **lost permanently** (vanilla drops unknown states).

### FluidState exposure (0.3.0)

- Obsidian, ice, frosted ice, redstone, repeater, comparator and observer each register one vanilla `Fluid`; water and lava
  keep `minecraft:water` / `minecraft:lava`. `level.getFluidState(pos)` returns the full filling with all parameters.
- `BlockState.getFluidState()` still reports only water and lava, so the vanilla fluid renderer never draws a filling.
- `fillingFluidState` (default on) is a sub-switch of `fillingEnabled`: turning it off skips the seven fluids, their tags and
  the coordinate entry, while the `filling` property, side table and gameplay keep working.
- `/liquidphase get <pos>`, `/liquidphase set <pos> <fluid>` and `/liquidphase clear <pos>` (server only, permission level 2)
  inspect or write fillings; the fluid notation is the same as F3/log/selftest, for example
  `liquidphase:repeater[delay=2,facing=east,locked=false,powered=true]`.

### Compatibility notes

Removing this mod loses every filling and every side-table scheduled-tick component; `world/data/liquidphase_<dimension>.dat` is no
longer read. It does not interoperate with generic fluidlogged mods (coexistence is not supported, data is not shared).
The filling property is `filling`. Resource packs are merged automatically: when a pack replaces a host's blockstate
JSON, the client merges the filling parts into the winning definition, so the pack only affects the host part, the
filling visuals survive, and the pack's own host geometry is left untouched. A log line reports every merge
(`merged filling overlays into …`), and `overlay could not be merged …` when a definition cannot be merged. Packs made
for this mod (referencing `liquidphase:` models) still override freely; `packMerge=false` disables merging entirely
(filling parts are then lost — for troubleshooting only).
Filling absorption judges **the existing filling's replaceability**: empty / waterlogged / lava-filled hosts accept
any material filling (ice replaces water, obsidian covers lava); ice/frosted/obsidian fillings are not replaceable.
Redstone/scheduled-tick component entries use `canAcceptExtra`: the entry must be empty and `filling` must be `none` or lava
(water/lava is then cleared back to `none`). The water fluid path is unchanged — buckets and flowing water still only
enter empty hosts.
Redstone power and scheduled-tick component parameters do not occupy `filling` values; they live in the side table (see "Plan C").
Redstone-filling blocks are not guaranteed to match vanilla wire behaviour (no weak charging capability for example).
The shell and component geometry are emitted by the dynamic model for **all** filling-capable hosts, including
transparent ones (leaves, grates, glass panes, iron bars, ladders, chains).
Side-table data is synced per chunk with a complete authoritative snapshot: the client **replaces** the whole chunk
table (empty replies clear local residue) and removed positions are marked dirty; single-cell changes still use
`extra_update`. Material-filling state changes force a section rebuild through a `ModelManager.requiresRender` hook
(all filling states of a host share one model group, so vanilla would skip it).
Initial power differs by direction — placing dust starts at power 0, while a host placed into a wire tile carries the
wire's current power as its initial state — and the block then settles against its neighbours immediately, exactly
like a freshly placed vanilla wire. Signals decay by 1 into neighbouring wires but stay at full power for lamps,
pistons and other components.
Every host keeps rendering its own model while filled; the solid filling is a 0.25px-inset cube of the filling material.
The host-filling combined collision (host ∪ full cube) applies to **every** host (state-level, including fences, panes,
bars, walls, wall hanging signs and scaffolding that override the block-level shape — the fence/wall collision columns
that stick out above the block are kept); mining is two-lane: aim at the exposed host and it mines at host speed, aim
at the exposed filling and it mines as the filling material (obsidian still needs a diamond pickaxe).
On 1.19.4–1.21.11 every state of every filling host is forced onto the CUTOUT layer via
`ItemBlockRenderTypes.getChunkRenderType` (only when the original layer is SOLID); translucent hosts (glass panes,
stained glass) keep TRANSLUCENT. The same mixin also fixes `getMovingBlockRenderType`, so falling blocks and
piston-moved filled blocks are not drawn on the opaque layer. This must be a mixin: the `BlockRenderLayerMap` table is
rebuilt by the resource reload and silently loses mappings registered during client init. 26.3 has no
`ItemBlockRenderTypes` and derives the layer from texture transparency.
All filling hosts force `getRenderShape = MODEL` for every state, so hosts whose vanilla shape is not `MODEL` (barriers,
light blocks, sign blocks, chest/pot families on older versions) still render the filling; the host itself keeps being
drawn by its own vanilla render path, and blockstate models without `elements` do not gain host geometry.
Lava buckets follow the vanilla water-bucket interaction priority: hosts whose vanilla interaction consumes the click
(trapdoors toggle, chests/ender chests open, light blocks cycle, signs open the editor, decorated pots store the item,
shelves/statues act) are not filled by a plain right-click — sneak right-click, dispensers and placing a block into a
lava source still fill them; every other host fills on right-click through the vanilla `useItem` path, identical on
all six versions.
Portals are hosts too: nether portals / end portals / end gateways accept material fillings and were given a
`WATERLOGGED` property at injection time, so waterlogging works exactly like on any other host (bucket fill,
bucket pickup, water flow, melting back to water); with ice/frosted ice/obsidian the full-cube collision blocks the
portal (see known limitations).
`barrier` is not a filling host on 1.19.4/1.20.1 (those versions have no `WATERLOGGED` on it); on 1.21.1+ it stays a
host, but bucket/placement fill is refused there (vanilla only accepts fluids on barriers in creative mode).
Slabs/candles/campfires/dried ghasts accept lava from neighbouring lava sources (their shadowed
`placeLiquid`/`canPlaceLiquid` lava branch is restored by dedicated mixins), and `offsetType` hosts leave their filling
behind when broken.
Feature 3 is client driven but server authoritative, so the server announces itself with a `liquidphase:handshake`
packet on join and the client only enables its filling features after receiving it. A vanilla server never sends it, so
the client falls back to vanilla behaviour there (single player works because the integrated server still sends the
handshake).
Mining the filling itself (left-click the exposed filling, host kept) no longer leaves the filling behind on the client.
Since 0.3.0 the client mining prediction resolves the filling fluid's `createLegacyBlock()` to the real
ice/obsidian/redstone-wire/scheduled-tick component block; the prediction ack restore (`ClientLevel.syncBlockState`, flags 19) was then
re-absorbed by the client-side `Level.setBlock` rewrite layer as if that predicted block were an existing filling cell,
undoing the server's removal (material fell back to `filling=obsidian`, redstone/scheduled-tick component re-added their side-table entry).
The rewrite is now limited to local prediction writes (`UPDATE_IMMEDIATE`); network corrections and prediction restores
(`UPDATE_KNOWN_SHAPE`) are applied verbatim, while the server keeps rewriting every source. A real-client regression
mines material/redstone/scheduled-tick component fillings and compares the compiled section mesh with a rebuild from the converged data;
a `/liquidphase clear` remote-removal control isolates the local prediction path.
1.19.4/1.20.1 use **Statement** for state injection (shipped as a dependency).
Dependency floors follow each version's real minimum (`fabricloader` 0.15.0 / 0.16.10 / 0.15.11 /
0.17.0 / 0.17.3 / 0.19.3 respectively), `minecraft` stays patch-level (`~x.y.z`), and `fabric-api` plus
`statement` remain required. Note: loader 0.15.x/0.16.x bundle an old Mixin that cannot read JDK 25 class
files (`Unsupported class file major version 69`) — use a newer loader or JDK 17/21 in that case.

### Known limitations

1. **Old worlds are incompatible**: the `filling` value domain changed (8 material classes); old states cannot be mapped.
2. **Scheduled-tick components only fit hosts with top-face cavity**: bottom slabs / bottom stairs work (some column has `top < 1`);
   full blocks and top slabs are refused.
3. **Fillings never travel with pistons or falling blocks**: obsidian-filled hosts are unpushable; other fillings stay at the
   origin cell when the host is pushed/pulled (popped as items when covered/destroyed, retained-or-dropped by survival
   when the origin is cleared), and redstone/scheduled-tick component entries likewise. On the pull path redstone leaves a wire at its
   power and scheduled-tick components stay as real blocks when they can survive, otherwise drop their item. Falling blocks (pointed
   dripstone, scaffolding, …) keep the filling at the origin and the falling state is stripped before it lands.
4. **Repeater `locked` shows the vanilla lock shape**: the movable torch is replaced by the bedrock lock bar while the
   fixed torch remains; the locking logic itself is unchanged, so locked and unlocked no longer look identical
   (unlocked keeps both torches).
5. **On 1.19.4–1.21.11 every state of every filling host uses CUTOUT**: the redstone shell is a cutout texture, so
   vanilla SOLID mipmaps are lost (a visual/performance trade-off); 26.3 derives the layer from texture transparency.
   Material-filling overlays are **not affected**: the dynamic model picks their layer per quad (ice/frosted ice
   TRANSLUCENT, obsidian CUTOUT), so translucent and opaque fillings display correctly side by side.
6. **Portals containing a solid filling are blocked by full-cube collision**: nether portals / end portals / end gateways are
   filling-capable hosts, and ice/frosted ice/obsidian apply the usual full-cube collision.
7. **Sodium / shaders**: rendering uses the Fabric Rendering API (Indigo); Sodium compatibility is not promised.
8. **`getRenderShape` is forced to `MODEL` for every state of every filling host**: redstone/scheduled-tick component presence is not visible
   in the state. Invisible hosts (barrier/light/signs) have no `elements` in their blockstate model, so no host geometry
   appears out of nowhere.
9. The redstone filling has no weak-charging capability.
10. **Repeaters/comparators draw only rods and the red bar**: the vanilla 2px smooth-stone base is not drawn. A locked
    repeater additionally draws the vanilla bedrock lock bar in place of the movable torch, while the fixed torch
    remains; unlocked keeps both torches. Rods/bar/lock bar are seated per 1/16-pixel column; on stairs the high-step
    side follows the surface and can rise above the block top (a direct consequence of "every pixel rests on its own
    highest point").
11. **Observers draw only the 16×16 face and output-port cutouts**: six facings are pre-baked, fixed in the block and
    drawn 0.01 outside the host's corresponding surface; the planes are double-sided (visible from inside and outside
    the block); no side/top/bottom faces. On strongly shaped hosts (stairs) the planes may overlap the host's exposed
    side (the covered part is invisible by definition). **A face the host fully covers shows a crossed-out "invalid"
    texture instead** (eyes / round port become an X), the other face is unchanged, and the choice follows the host's
    current shape, so a shape change repaints the right face.
12. **Scheduled-tick component I/O exposure is face-level**: `Block.isFaceFull == false` counts as exposed (the same rule as the
    redstone filling); a partially covered face can still act as an input/output face.
13. **`TryFindLand` on 1.21.11** still sees a filled cell as non-empty and refuses it as a land target;
   26.3 reads the block-state entry and is unaffected. This only changes a minor AI path.
14. **Scheduled-tick component filling behaviour differences that remain after 0.2.7** (see `docs/element-consistency-audit.md`):
    - **`isSignalSource()` on a scheduled-tick component host is still false**: it is a position-less state predicate. The two
      vanilla call sites are covered positionally (scheduled-tick component cells block natural spawns — a component on a slab blocks
      spawns for the whole cell, exactly like a vanilla component block; rails update their direction when a
      neighbouring scheduled-tick component host is involved and the rail has exactly 3 potential connections). A **third-party mod
      calling `isSignalSource()` directly** still sees a difference.
    - **Observers provide no collision** (vanilla is a full cube) — an intentional trade-off of the
      "scheduled-tick component drawn on the host surface" representation; repeaters/comparators add no collision either.
    - **Scheduled-tick components still require a top-face cavity** in the host (bottom slabs/stairs yes; full blocks/top slabs no).
    - **Repeater `locked` shows the vanilla lock shape** (bedrock lock bar plus the fixed torch; item 4).

### Licence

WTFPL v2 — see `LICENSE`. Credits: Lavalogged (MIT), Statement (MIT), cauldronfix (CC0), Fluidlogged (MIT);
cauldron-expansion (CC-BY-NC-SA) used for **behaviour comparison only**, no code or assets copied.
Decompiled sources via guardian, used locally for verification only.
