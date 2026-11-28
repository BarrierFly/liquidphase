# 液相 0.2.7 诊断报告：填充态元件信号与「吸收真实元件」的时序

- 日期：2026-11-28
- 范围：元件相（中继器/比较器/侦测器）的 vanilla 可读性；宿主吸收真实元件时的旁路表写入时序；红石相吸收的同类问题；相关一致性/持久化/并发
- 方法：源码阅读 + 1.21.11 merged jar `javap -p -c` 字节码核对；抽查 1.19.4 / 1.20.1 / 1.21.1 / 1.21.10 / 26.3 的方法签名与调用条件
- 状态：**未修改任何代码**，以下为诊断与修改思路

---

## 0. 结论摘要

1. **填充态元件读不到**的主因是 vanilla 的两道「无坐标/按 Block 类型」门控：
   `DiodeBlock.isDiode(state)` 与 `BlockState.isSignalSource()`。它们出现在
   `SignalGetter.getControlInputSignal` 里，挡住了填充态元件，`getDirectSignal` 根本没被调用。
   `getDirectSignal` / `getDirectSignalTo` 本身工作正常，不需要改。
2. **吸收时「读不到新状态」**不是方块没就位，而是**元件记录（旁路表条目）没就位**：
   vanilla 替换方块时，旧状态的 removal 钩子会先于条目写入发出前方通知；此刻世界格是宿主、
   表为空，读到 0；随后 `absorbBlock` 用 `Notify.NONE` 静默写回，0 再也无人纠正。
3. **红石相吸收**（宿主进红石线格）存在同一时序问题，且当前 `INSIDE_BLOCK_WRITE + updatePower`
   在「继承功率不变」时不会扇出，横向非线邻居（活塞/灯/比较器）可能停在 0。
4. **材料相（冰/霜冰/黑曜石/熔岩）不受影响**：相写在 BlockState 里，替换通知时新状态已包含相。
5. 「接管原版写入」是正确方向，但必须同时处理：capture 快照顺序、`liquidphase$removed` 的 J-1 判定、
   `absorbBlock` 二次写入、strip 的第二次 `setBlock`、通知波只能发一套。
6. 另有几处独立问题：`ElementSignals` 陈旧捕获、`LevelChunkExtraMixin` 重入、
   持久化孤儿条目、`FillingPlacementMixin` 路径缺通知/初态、直接 `setBlock(host)` 不吸收。

---

## 1. 已定位问题

### P1. 填充态元件无法通过 vanilla 的 direct signal / 二极管检查

**根因**

元件不占方块状态，宿主状态的 `Block` 不是 `DiodeBlock`、`isSignalSource()` 也是 false。
mod 只覆盖了带坐标的 `BlockStateBase.getSignal` / `getDirectSignal`（`RedstoneSignalMixin`）；
凡是「先过门、再取信号」的调用点都读取不到元件。

**证据（1.21.11 字节码）**

`SignalGetter.getControlInputSignal(pos, dir, diodesOnly)`：

- `diodesOnly == true`：bci 15 `DiodeBlock.isDiode(state)` → 真才 `getDirectSignal(pos, dir)`，否则 0；
- `diodesOnly == false`：红石块 → 15；红石线 → `POWER`；否则 bci 76 `state.isSignalSource()`
  → 真才 `getDirectSignal(pos, dir)`，否则 0。

`SignalGetter.getDirectSignalTo(pos)`（bci 0–159）只做 6 次 `getDirectSignal` + `Math.max`，
**没有任何 isDiode/isSignalSource 判定**；`ElementBlocks.getDirectSignal` 就是 `getSignal`，
语义与原版三种元件一致。所以失败的是门，不是信号读取。

**受影响点**

| 调用点 | 症状 | 状态 |
|---|---|---|
| `SignalGetter.getControlInputSignal(..., true)` | 原版中继器/比较器贴在填充态中继器/比较器侧面读不到 → 原版中继器不 `LOCKED`、比较器侧输入恒 0 | ❌ 未接管（主缺口） |
| `SignalGetter.getControlInputSignal(..., false)` | 原版比较器侧向读不到填充态任一元件，也读不到红石相 → 减法/比较侧输入失效 | ❌ 未接管 |
| `DiodeBlock.shouldPrioritize` | 原版二极管正前方是「朝向不同」的填充态二极管时拿不到 `EXTREMELY_HIGH`（tick 优先级差异，理论症状，未实机取证） | ❌ 未接管 |
| `ItemFrame.survives` / `HangingEntity.survives` | 展示框/画贴不上非 solid 的填充态元件宿主（栅栏/锁链/梯子/墙/铜栏杆/细柱等；台阶/楼梯/整块不受影响） | ❌ 未接管 |
| 26.3 `SignalGetter.getBestOwnOrNeighbourSignal` | 硫磺立方体不响应脚下填充态元件 | ❌ 仅 26.3 |
| `RedStoneWireBlock.shouldConnectTo` | 红石线不连比较器宿主等 | ✅ `RedStoneWireBlockMixin` / 26.3 `BlockStateBaseMixin` |
| `NaturalSpawner` / `RailBlock` | 刷怪 / 铁轨朝向 | ✅ 已有 mixin |
| 第三方直接调 `isSignalSource()` | 结构性不可达 | 文档限制 |

**修法建议**

- 主修点：`SignalGetter.getControlInputSignal` HEAD/cancellable（接口 default 方法可 mixin），
  一条同时覆盖 `diodesOnly` 两分支。邻居格有表条目时按 `diodesOnly` 走
  `ElementBlocks` 的等价逻辑；没有条目时原样放行。
  - 覆盖 1.20.1 / 1.21.1 / 1.21.10 / 1.21.11 / 26.3（这几版字节码一致）。
  - 注意不要把 `RedstoneBlocks.exposed(readerHost, side)` 套进来：那是「元件自己作为读取方」的门控；
    vanilla 读取方没有这个语义。元件自己的输出面露出由 `ElementBlocks.getDirectSignal` 内部判定。
- 1.19.4：没有 `SignalGetter`，注入 `DiodeBlock.getAlternateSignalAt(LevelReader, BlockPos, Direction)`
  （有坐标）；`isAlternateInput` 无坐标，不能作为挂点。
- 次级：`DiodeBlock.shouldPrioritize`（有 level+pos）；`ItemFrame.survives`/`HangingEntity.survives`
  （26.3 为 `isSupportingBlock`）；26.3 `getBestOwnOrNeighbourSignal`。
- `isSignalSource()` 本身无坐标，不能统一修；只能保留 README 限制。

---

### P2. 「读不到新状态」：旁路表写入晚于方块替换通知

**根因**

不是方块没就位，而是**元件记录没就位**。`filling` 只承载材料类别，红石/元件在旁路表里；
`absorbBlock` 在 `BlockItem.placeBlock` RETURN 之后才写表，而 vanilla 替换方块时旧状态的
removal 钩子已经发过前方通知。

**调用顺序（1.21.11 字节码）**

`LevelChunk.setBlockState`：

| bci | 动作 |
|---|---|
| 64–76 | `LevelChunkSection.setBlockState(...)` —— 新方块（宿主）已就位 |
| 373–435 | 旧方块有 BE → `preRemoveSideEffects` → `removeBlockEntity(pos)` |
| 472–490 | `oldState.affectNeighborsAfterRemoval(serverLevel, pos, movedByPiston)`（`flags & 1` 或活塞） |
| 493–513 | 回调期间方块被改掉 → `return null`（中止） |
| 532–542 | `newState.onPlace(level, pos, oldState, movedByPiston)` |

`Level.setBlock`：`chunk.setBlockState(...)`（39–47）之后才做
`updateNeighborsAt(pos, 旧方块)`（140–153）与形状更新（177–229）。

`BlockStateBase.affectNeighborsAfterRemoval` 只有一条委派指令：
`getBlock().affectNeighborsAfterRemoval(...)`（bci 881–892）。因此存在一个窗口：
`liquidphase$removed`（HEAD）之后、block 级 `DiodeBlock.affectNeighborsAfterRemoval`
（即 `updateNeighborsInFront`）之前。

`CollectingNeighborUpdater.addAndRun` 在 `count == 0` 时直接 `runUpdates()`，
即 removal 通知是同步执行的（不是下一 tick）。

**症状**

- 有输出的真实比较器/中继器被宿主替换：removal 的 `updateNeighborsInFront` 在
  表为空时通知前方导体及其余邻居 → 相邻即时红石相被写成 0；
- 随后 `ElementBlocks.absorbBlock` 用 `Notify.NONE`（`ElementBlocks.java:177`）静默写回继承值，
  `PhaseExtras.fireChanged` 在 `notify == NONE` 时不进 `PhaseNotifications`（`PhaseExtras.java:163`）；
- 红石相只在邻居事件里重算，于是停在 0，直到下一次邻居变化。

**修法建议**

- ~~路线 A（事后补通知）：`absorbBlock` 改 `Notify.INSIDE_BLOCK_WRITE`（仅前方通知）或 `WORLD`~~
  ~~（邻居+形状+前方）。能修稳态，但同 tick 的中间 0 仍存在（活塞/边沿敏感器件可见）；~~
  ~~`INSIDE_BLOCK_WRITE` 还不补形状更新，输入侧/比较器侧的红石线连接态可能仍错。~~（不能解决问题）
- 路线 B（事前预写）：在 `removed` 判定之后、block 级 removal 通知之前写表（`Notify.NONE`）。
  此时：
  - `LevelChunkExtraMixin.capture` 已在 `setBlockState` HEAD 快照 `oldEntry=EMPTY`、`pendingSweep=false`；
  - `liquidphase$removed` 已按空表 early-return；
  - block 级通知、`onPlace`、`Level.setBlock` 基础通道与形状更新都读到条目。
  这是唯一能同时消除下降沿、修正线连接态的顺序，且不需要改 `capture/sweep/removed` 的判定。
- ~~路线 C（影子条目）：不写真实表，用 ThreadLocal 覆盖层只让信号/连接读取看到待生效条目；~~
  ~~不破坏「条目非空 ⇒ 方块是宿主」的不变量，`capture/sweep/removed` 无需改动，失败时清覆盖层即可。~~
  ~~代价是 `PhaseExtras` 需要 effective / stored 两个读取口。~~（会掩盖时序错误的根本问题）
- 路线 D（原子接管）：在 `BlockItem.placeBlock` / `Level.setBlock` 层接管写入，控制
  `setBlock` 的 flags 与三条通知通道，只发一套。与 B/C 不冲突，但改动面最大。

**关键约束**

- 预写必须发生在 `capture` 快照之后。若在 `Level.setBlock` 之前裸写，`capture` 会把预写当 oldEntry，
  `sweep` 会误判并掉物品/清表。
- 旧二极管的 removal 前方通知本身就是正确的「元件出现」事件，**应保留**（只要条目已存在）；
  要打断的是 `liquidphase$removed` 的 J-1 掉落/清表判定，不是这条通知。
- 不要同时发「旧 removal 前方通知」和 `elementPlaced`，否则多一波。
- 吸收机制适用于任意填充相，修改必须作用于通用机制，使之对元件填充、熔岩填充、整块填充乃至未来可能新增的填充类型均生效，严禁仅改中继器、比较器等特定填充类型以掩盖现有不良机制在这些填充类型上表现出的症状。

---

### P3. 红石相吸收的同一时序问题

**根因**

宿主放进红石线格走 `BlockItemMixin` → `setRedstonePhase(level, pos, power)`：

- `RedStoneWireBlock.affectNeighborsAfterRemoval` 给该格 6 个邻居各发一次 `updateNeighborsAt`
  （1.21.11 字节码 bci 6–53）；此时表为空，邻居读到 0；
- `Level.setBlock` 的 `updateNeighborsAt(pos, 旧线)` 再通知一次，仍为空；
- `setRedstonePhase(power)` 用 `INSIDE_BLOCK_WRITE`（`RedstoneBlocks.java:229`）；
  `PhaseNotifications.redstonePlaced(inside=true)` 只补上下邻居 + 邻线拐角 + `updatePower`；
- 若继承功率 == 原线功率，`updatePower` 不写表 → 没有 WORLD 扇出；横向非线邻居
  （活塞/灯/比较器）停在 0。线邻居可被 `cornerChanges` 自愈。

**修法建议**

- 与 P2 同一套预写/接管：在 removal 通知前写入红石条目（`Notify.NONE`），让通知读到继承功率；
  或至少在吸收后按 `Notify.WORLD` 补完整扇出。
- 注意红石线的「向线 -1」语义由 `RedstoneBlocks.getSignal` 自己处理；vanilla 接收线的
  `getIncomingWireSignal` 只对 `Blocks.REDSTONE_WIRE` 再减 1，不会对红石相宿主重复减
  （已核对 `RedstoneWireEvaluator` 字节码）。不要顺手改这段。
- 吸收机制适用于任意填充相，修改必须作用于通用机制，使之对元件填充、熔岩填充、整块填充乃至未来可能新增的填充类型均生效，严禁仅改红石等特定填充类型以掩盖现有不良机制在这些填充类型上表现出的症状。

---

### P4. `FillingPlacementMixin` 路径缺通知与初态

**根因**

`Level.setBlock(pos, 元件方块, flags)` 写进已有宿主格时，`liquidphase$rewrite` 在 HEAD
直接 `absorbCell` 并取消原版 `setBlock`（`FillingPlacementMixin.java:83-105`）：

- 没有方块替换 → 没有预写窗口；
- `absorbBlock` 用 `Notify.NONE` → 缺上升沿、缺基础邻居通道、缺形状更新；
- 比较器方块从未进入世界 → 没有 `ComparatorBlockEntity`，`OutputSignal` 只能是 0；
- 不排刻、不补初始结算。

**修法建议**

- 写表至少用 `Notify.WORLD`（这是「元件凭空出现」事件）。
- 初态需要单独定：这条路径没有可继承的活值，不能套「吸收有信号元件不置 0」。
  二选一：按 `shouldTurnOn` 排 1 tick（C-2），或~~现算输出（C-1）~~（与原版不符）。
- 兼容性：其他 mod/命令写比较器进宿主格会得到宿主+元件、没有 `ComparatorBlockEntity`；
  需要文档说明或明确拒绝。

---

### P5. 直接 `Level.setBlock(host)` 进元件格没有吸收路径

**现状**

- `FillingPlacementMixin` 只处理 `cellOf(newState)`（newState 是相材料格），
  newState 是宿主时返回 null；
- `BlockItemMixin` 只覆盖物品放置；`FallingBlockIntoWireMixin` 只覆盖下落方块；
- 其他来源直接 `setBlock(pos, oak_stairs)` 到真实比较器格 → 比较器被静默替换，不吸收、不保留。

**需要口径**

- 若「宿主写进元件格」也应吸收：这是缺少的第四条路径，必须挂在 `Level.setBlock` /
  `LevelChunk.setBlockState` 层，不能只在 `BlockItemMixin`。
- 若只认物品放置/下落：AGENTS/docs 里「写进」的表述要改准确。
- 需查 `setBlock` 的调用路径。

---

### P6. `ElementSignals` 陈旧捕获 / 键 / 清理

**现状**

- `LevelChunkExtraMixin.capture` 对**任何**「上一状态是比较器、方块类型变化」的
  `setBlockState` 都 `capture(pos, OutputSignal)`，包括玩家拆、爆炸、活塞、被石头覆盖；
- 不吸收就留下暂存值；`PhaseExtras.write` 只在值真的变化时 `discard`
  （同值写入 early-return，不清）；
- `ElementSignals` 是 `ThreadLocal<Long2IntMap>`，key 只有 `pos.asLong()`，没有 Level；
  服务器主线程跨维度同坐标可能串；
- 客户端 `capture` 直接 return（client early-return），客户端吸收比较器会先落 `power=0`，
  靠服务端 `extra_update` 纠正。

**修法建议**

- 只允许在吸收的逻辑内 capture（`absorbBlock`（当然不能是现在这个替换逻辑都完事了才生效的写法）或其他同功能逻辑，需确认时序与原方块实体失效在同一处）。
- 键加 Level 或每 Level 一份；保留 `MAX_PENDING` 兜底。
- 同值写入也应能清理暂存（或在吸收收尾统一 `discard`）。

---

### P7. `LevelChunkExtraMixin` 的 `oldEntry/pendingSweep` 可重入

**根因**

`oldEntry` / `pendingSweep` 是 `LevelChunk` 的实例字段，而 `setBlockState` 会重入：
`affectNeighborsAfterRemoval` / `onPlace` 里的邻居回调（红石线重算、方块 `onPlace`）
可能再对同一 chunk `setBlock`。内层 `capture` 覆盖外层状态，外层 RETURN 的 `sweep(pos)` 可能：

- 用内层 `oldEntry` 在外层 pos 掉物品/清表；或
- 内层把 `pendingSweep` 置回 false → 外层该掉的没掉、条目泄漏。

**修法建议**

- 改成 per-call 状态（栈或 ThreadLocal `(pos, oldEntry)`）；`BlockItemMixin` 的
  `LIQUIDPHASE$CELL/WIRE_POWER` 同理不防嵌套（低概率，但建议一起改成可嵌套）。

---

### P8. 持久化孤儿条目

**现状**

`PhasePersistence.load` 只 `putRaw`，不校验该格方块是否还是带 `filling` 的宿主
（`PhasePersistence.java:65-125`）。表文件与区块文件分开存、存盘时机不同
（表 30 s，区块按原版节奏），崩溃/外部编辑/区块重生成后可能留下「石头上的元件条目」；
`RedstoneSignalMixin` 会照读，石头会输出红石信号。

**修法建议**

- `putRaw` 过滤 `kind == 0`。其他情况不管，谁玩出来就让他玩。

---

### P9. `strip` 的第二次 `setBlock` 与 `absorbBlock` 幂等

**`strip` 作用**

`withoutFillingAndWater(host)` 把 `filling` 清回 `none`、`WATERLOGGED` 清 false，
保证「一格一个相」（`canAcceptExtra` 允许 `filling` 为 none/熔岩，且不检查 `waterlogged`）。

- BlockItem / 下落路径：宿主落进元件格通常已干（非必然）、`filling=none` → 实际是 no-op；
- `FillingPlacementMixin` 路径：宿主可能 `filling=lava` / `waterlogged=true` → **真正需要**；
- 若做预写，这次 strip 的 `setBlock` 在条目已存在时再换一次宿主状态：
  - ≤1.21.1 `onRemove` 服务端无条件调用（字节码 bci 309–328），同方块 strip 也进
    `liquidphase$removed` → 命中 J-1 分支；
  - 1.21.10+ `affectNeighborsAfterRemoval` 只在方块类型变化时调用，同方块 strip 不进。

**修法建议**

- 预写/接管时把 strip 提前：BlockItem 路径在 `captureCell` 里直接 strip 落位状态；
  FillingPlacement 路径在写条目之前 strip；这样 `absorbBlock` 不再有第二次 `setBlock`。
- `absorbBlock` 幂等：`absorbBlock` 逻辑移入 `BlockItem.placeBlock` 内。比较器尤其要避免用 `cell.element()` 的 `power=0` 覆盖继承值。
- 写前再查一次 `canAcceptExtra`。

---

### P10. 接管写入时的 flags / 通知波

`Level.setBlock` 三条通道独立：

- `flags & 1` → `updateNeighborsAt` + 可能 `updateNeighbourForOutputSignal`，
  也是 `affectNeighborsAfterRemoval` 的触发条件；
- `flags & 16` → 是否跳过形状更新；
- 形状更新还受 recursion limit 影响。

「接管 `placeBlock`」不是只改一行：必须明确用哪个 flags、由谁发哪一波。
最稳：保留旧二极管 removal 的 `updateNeighborsInFront`（条目已存在），不要再发 `elementPlaced`；
若选择抑制它，就自己发完整一套（邻居 + 形状 + 前方），不能两套都发。

---

### P11. 继承值的一致性

- 比较器的 `output` 与 `POWERED` 是同一次 `refreshOutputState` 的结果；继承时照抄
  「当前观察到的值」并保留已排的 tick，**不要按当前输入现算**（会产生假边沿）。
  若异常状态下 `output>0` 而 `POWERED=false`，元素会「有值但不出信号」，建议吸收后做一致性校正/断言。
- 侦测器：`powered=true` 且没有待执行刻会永远亮；吸收时要确认原刻还在
  （tick key 相同），或按口径复位。
- 「吸收有信号元件不置 0」只适用于真实元件被吸收；`FillingPlacementMixin` 的
  「从未存在的元件」没有可继承信号，需单独定初态（见 P4）。

---

## 2. 建议修改思路（按落地顺序）

### 2.1 先定口径

1. 吸收初态：真实元件被吸收时**继承观察到的值**（当前 §14.1 口径），还是~~按 C-2~~
   ~~写 `power=0/powered=false` 再排 1 tick~~？
   - 用户已明确「有信号的元件被吸收时置 0 是错的」→ 真实元件吸收取继承；
   - `FillingPlacementMixin` 的合成路径需要单独定（排刻 vs 现算）。
2. 「宿主写进元件格」是否也要吸收（P5）。
3. 是否要求「无中间态」（瞬时元件看不到假脉冲）：
   - ~~只要求稳态 → 路线 A（补通知）~~；
   - 要求无中间态 → 路线 B/~~C~~（预写/~~影子条目~~）。

### 2.2 问题一

- `SignalGetter.getControlInputSignal` 一处注入（1.20.1–26.3），1.19.4 用
  `DiodeBlock.getAlternateSignalAt`；抽取 `ElementBlocks` 的表感知逻辑复用，避免两份漂移。
- 次级：`shouldPrioritize`、`ItemFrame`/`HangingEntity`、26.3 `getBestOwnOrNeighbourSignal`。
- `isSignalSource()` 不动。

### 2.3 问题二/三（元件 + 红石相）

推荐顺序：

1. 把「算吸收条目」抽成一份（`computeAbsorbExtra`：含比较器 `OutputSignal`、朝向/延迟/模式/locked）。
2. 在 `BlockStateBase.affectNeighborsAfterRemoval`（1.21.10+）/ `onRemove`（≤1.21.1）的
   HEAD 处理器里：
   - 先跑 `liquidphase$removed`（空表 → early-return）；
   - 只要需写填充相，就要预写；若 `self` 是真实元件/红石线且 `level.getBlockState(pos)` 是宿主 → 预写（`Notify.NONE`）；
   - 再委派 block 级 removal（前方通知读到条目）。
3. `BlockItemMixin.captureCell` 对元件格先 strip 落位状态；`FillingPlacementMixin` 在写条目前 strip。
4. `BlockItemMixin.afterPlaceBlock`：若已预写 → `discard` capture + 校验/幂等返回；
   此时 `absorbBlock`（FillingPlacement 路径用 `WORLD`）逻辑应当已执行完，无需继续处理。
5. 失败（`placeBlock` false / `setBlockState` 中止）→ 回滚条目。
6. 红石相同一套：预写继承功率，或至少吸收后 `WORLD` 全扇出。

~~若不想动 `setBlockState` 热路径，改用「影子条目」覆盖层（只影响信号/连接读取），~~
~~可避开 capture/sweep/removed 的所有判定改动。~~

### 2.4 数据与健壮性

- `ElementSignals`：capture 条件收窄、未吸收 discard、键加 Level。
- `LevelChunkExtraMixin`：per-call 状态；`BlockItemMixin` ThreadLocal 可嵌套。
- 持久化：加载/区块加载校验孤儿条目；`putRaw` 过滤空条目。
- `absorbBlock`：幂等 + 写前复查门控。

### 2.5 通知与 flags

- 只发一套：保留旧 removal 前方通知（条目已存在）或自己发完整一套，不要叠加。
- 接管写入时显式选择 `flags` 的邻居/形状通道。

### 2.6 测试

- 自检补「邻居可见」断言：
  - 吸收有输出比较器（输出面=导体，导体后=红石相）→ 同一 tick 后红石相功率等于继承值，且无下降沿；
  - 输入面/输出面旁的真实红石线连接态在吸收后正确；
  - 原版中继器被填充态中继器锁存、原版比较器读填充态侧输入；
  - 红石相吸收（宿主进线格）时相邻~~活塞/灯~~（错误例子，这俩都不会响应瞬时负脉冲，需选择能够瞬时响应的元件）不被误关；
  - 旧比较器被石头替换后再在同坐标走 `setBlock` 吸收 → 不读到陈旧 `OutputSignal`；
  - `LevelChunkExtraMixin` 重入场景（外层替换宿主时邻居 `setBlock` 同 chunk）；
  - 持久化孤儿条目加载后被清；
  - 其他预期行为验证所需测试。
- 版本矩阵：1.19.4 / 1.20.1 / 1.21.1 / 1.21.10 / 1.21.11 / 26.3。

---

## 3. 剩余问题 / 尚需确认

1. **未实机取证**：`shouldPrioritize` 的 tick 优先级差异、活塞抖动、持久化崩溃窗口、重入的实际触发频率。
2. **1.21.10+ 同方块 strip 是否进 removal 钩子**：已按字节码确认 `affectNeighborsAfterRemoval`
   只在方块类型变化或铁轨时调用；若后续版本再变，需要重新核对。
3. **客户端预测**：预写/接管在客户端可能先写 `power=0`，靠服务端同步纠正；需避免这一帧闪烁。
4. **`FillingPlacementMixin` 的兼容性**：别的 mod 写比较器进宿主格会得到「宿主+元件」而非比较器方块，
   这是产品口径，不是纯 bug。
5. **`isSignalSource()` 第三方调用**：只能文档化，无法统一修。

---

## 4. 需决策项

| # | 决策 | 选项 | 倾向 |
|---|---|---|---|
| D1 | 真实元件吸收的初态 | (a) 继承观察值；(b) C-2 写 0 + 排刻 | 按用户口径取 (a)；文档需覆盖 §13.4 的 C-2 冲突 |
| D2 | `FillingPlacementMixin` 合成元件的初态 | (a) 排 1 tick；(b) 立即现算；(c) 保持请求状态 | (a) （完全复刻原版放置时序） |
| D3 | 是否要求无中间态 | (a) 只修稳态（路线 A）；(b) 无中间态（路线 B/C） | 若要活塞不抖（事实上活塞无论如何都不会抖），选 (b) |
| D4 | 「宿主写进元件格」是否吸收 | (a) 吸收（补第四条路径）；(b) 不吸收，改文档 | 先查此行为的调用路径再定 |
| D5 | 预写形态 | (a) 真写表（需处理 capture/sweep/removed/strip/回滚）；(b) 影子条目覆盖层 | 不允许 (b) ，根据时序能否实现完善决定是否选 (a) |
| D6 | 问题一的次级点 | (a) 只修 `getControlInputSignal`；(b) 连 `shouldPrioritize`/展示框/26.3 一起 | 一次全部解决 |
| D7 | 展示框/画贴非 solid 元件宿主 | (a) 修；(b) 文档限制 | (a) |
| D8 | 孤儿条目策略 | (a) 加载时清除；(b) 清除并掉落元件物品；(c) 版本对账 | 加必要校验，其余不管，不做加载校验 |
| D9 | `ElementSignals` 键 | (a) 加 Level；(b) 每 Level 一份 | (b) |
| D10 | 红石相吸收 | (a) 与元件同套预写；(b) 仅 `WORLD` 补扇出 | (a)（不分填充类型同步修改） |
| D11 | 通知去重 | (a) 保留旧 removal 前方通知；(b) 抑制并自己发一套 | 二选一，不能叠加，视必要性决定 |

---

## 5. 附录：关键字节码证据（1.21.11）

- `LevelChunk.setBlockState`：64–76 section 写入；373–435 `removeBlockEntity`；
  472–490 `oldState.affectNeighborsAfterRemoval`；532–542 `newState.onPlace`。
- `Level.setBlock`：39–47 `chunk.setBlockState`；140–153 `updateNeighborsAt(pos, 旧方块)`；
  177–229 形状更新。
- `BlockStateBase.affectNeighborsAfterRemoval`：881–892 仅委派
  `getBlock().affectNeighborsAfterRemoval(...)`。
- `SignalGetter.getControlInputSignal`：bci 15 `DiodeBlock.isDiode`；bci 76 `isSignalSource`。
- `SignalGetter.getDirectSignalTo`：无门控。
- `DiodeBlock.affectNeighborsAfterRemoval`：`!movedByPiston` → `updateNeighborsInFront`。
- `RedStoneWireBlock.affectNeighborsAfterRemoval`：6 邻居 `updateNeighborsAt` + `updatePowerStrength`
  + `updateNeighborsOfNeighboringWires`。
- `RedstoneWireEvaluator.getIncomingWireSignal`：只对 `Blocks.REDSTONE_WIRE` 减 1
  （红石相宿主不会被重复减）。
- 1.21.1 `LevelChunk.setBlockState`：服务端无条件 `oldState.onRemove(...)`（bci 309–328），
  同方块换状态也会调用；1.21.10+ `affectNeighborsAfterRemoval` 仅在方块类型变化时调用。
- `PhasePersistence.load`：只 `putRaw`，无方块校验。

## 此前决策记录

读不到新状态是写旁路表时机错误导致的，placeBlock返回之后才写已经晚了，新方块放置时就该写，所谓预写就是在解决这个。
比较器丢信号是absorbBlock 在 BlockItem.placeBlock 返回之后才执行的问题，得在这里面打断破坏流程才对，需要走接管原版这套语义的路线。strip和写新条目在吸收流程里相遇，只要合并成一次写入也就没有二次写入的问题了。
capture/sweep也是顺序问题。
比较器被替换不清条目是疏漏。
有信号的元件被吸收时置0是错的。

---

## 6. 第二轮调研补充（2026-11-28：guardian 源码 × 本 mod 源码逐项核对）

- 方法：guardian（Minecraft 反编译源码历史库）`mojmap/vineflower` 分支的 1.19.4 / 1.20.1 /
  1.21.1 / 1.21.10 / 1.21.11 / 26.3 六个版本提交逐段核对（`SignalGetter`、`DiodeBlock`、
  `ComparatorBlock`、`ObserverBlock`、`RedStoneWireBlock`、`RedstoneWireEvaluator`、
  `LevelChunk.setBlockState`、`Level.setBlock`、`CollectingNeighborUpdater`、
  `NeighborUpdater.executeShapeUpdate`、`Block.updateOrDestroy`、`ItemFrame`/`HangingEntity`、
  `ServerLevel.tickBlock`、`SulfurCube`），并对照本 mod 0.2.7 全部相关源文件（`ElementBlocks`、
  `RedstoneBlocks`、`PhaseExtras`、`PhaseNotifications`、`PhaseAbsorption`、`PhaseHelper`、
  `ElementSignals`、`PhasePersistence`、`BlockStateBaseMixin`、`LevelChunkExtraMixin`、
  `BlockItemMixin`、`FillingPlacementMixin`、`FallingBlockIntoWireMixin`、`PhaseCellReplaceMixin`、
  `RedStoneWireBlockMixin`、`RedstoneSignalMixin`、`ElementShapeUpdateMixin`、
  `ServerLevelTickBlockMixin`）。仍为纯静态核对，未实机取证。

### 6.1 逐项核对结论

| 报告条目 | 结果 | 证据（guardian 版本 / 方法） |
|---|---|---|
| P1 主门控 | ✅ 证实 | 1.20.1 / 1.21.1 / 1.21.10 / 1.21.11 / 26.3 的 `SignalGetter.getControlInputSignal` 源码逐字一致（`DiodeBlock.isDiode` / `isSignalSource` 两道门，均无坐标）；`getDirectSignalTo` 六方向直读无门控。1.19.4 无 `SignalGetter`，等价门在 `DiodeBlock.getAlternateSignalAt(LevelReader, BlockPos, Direction)`（protected、有坐标，可注入）；`isAlternateInput(BlockState)` 无坐标不可挂 |
| P1 次级点 | ✅ 证实，全部可挂 | `DiodeBlock.shouldPrioritize(BlockGetter, BlockPos, BlockState)` 全版本存在（1.19.4 / 1.21.11 / 26.3 已核）；`ItemFrame.survives` / `HangingEntity.survives` 都是实例方法、实体坐标可得（1.21.11 内联 `isSolid() \|\| isDiode`，26.3 抽成静态 `HangingEntity.isSupportingBlock`——挂点都应选 `survives()`，不是那个无坐标的静态判定） |
| P2 时序链 | ✅ 证实 | 1.21.10 / 1.21.11 / 26.3 `LevelChunk.setBlockState`：section 写入 → BE 删除（1.21.11 起的 `shouldChangedStateKeepBlockEntity` 豁免仅铜箱子/铜傀儡雕像覆写，与比较器无关）→ `affectNeighborsAfterRemoval`（门：`类型变化 \|\| 铁轨`、`ServerLevel`、`(flags&1 \|\| movedByPiston)`）→ 中止检查 → `onPlace`（门：`!(flags&512)`）。≤1.21.1（1.19.4 / 1.20.1 / 1.21.1）：服务端**无条件** `oldState.onRemove(...)`（同方块属性变化也调用），BE 删除在它**之后**——≤1.21.1 的 removal 钩子内还能直接读到比较器方块实体；1.21.10+ 只能靠 HEAD 暂存（现状 `ElementSignals.capture` 即此）。`BlockItem.placeBlock` flags=11（含 UPDATE_NEIGHBORS）→ removal 钩子确实同步触发；`CollectingNeighborUpdater.addAndRun` 在 count==0 时同步 `runUpdates()`，removal 通知不是下一 tick |
| P3 红石相 | ✅ 证实 | `RedStoneWireBlock.affectNeighborsAfterRemoval`（1.21.11；≤1.21.1 的 onRemove 同型）：6 方向 `updateNeighborsAt` + `updatePowerStrength` + `updateNeighborsOfNeighboringWires`；`RedstoneWireEvaluator.getWireSignal` 只认 `state.is(wireBlock)`，红石相宿主不会被重复减 1 |
| P4 / P5 | ✅ 证实 | 与源码现状一致（`FillingPlacementMixin.rewrite` 只认 `cellOf(newState)`；宿主 newState 返回 null 放行原版覆盖；下落方块走 `canBeReplaced` 放行 + `FallingBlockIntoWireMixin` 吸收，元件格也认） |
| P6 | ✅ 证实 | `LevelChunkExtraMixin.capture` 对任何「旧状态是比较器且类型变化」的写入都 capture（不分是否吸收）；客户端 early-return；`PhaseExtras.write` 同值写入先 `return` 后 `discard`（`PhaseExtras.java:124-130`），同值不清暂存 |
| P7 | ✅ 证实 | `liquidphase$oldEntry / pendingSweep` 是 LevelChunk 实例字段；`BlockItemMixin` 的两个 ThreadLocal 同样不防嵌套 |
| P8 | ✅ 证实 | `PhasePersistence.load` 只 `putRaw`，无方块校验 |
| P9 strip | ✅ 证实，附一处精确化 | 「同方块 strip 进 removal 钩子 → J-1」只在**预写先行**的新顺序下成立。当前代码 strip（`withoutFillingAndWater`）都在写条目**之前**（`ElementBlocks.absorbBlock`、`RedstoneBlocks.setRedstonePhase`、`ElementBlocks.place`），条目还不存在 → `liquidphase$removed` 空表 early-return，现在并不命中 J-1。P9 的修法（strip 并入落位状态、合并成一次写入）正是避免该顺序问题的正解 |
| P10 | ✅ 证实 | `Level.setBlock` 三通道独立：`flags&1` → `updateNeighborsAt(pos, 旧方块)`（1.21.11 用 `blockState2.getBlock()`）+ `hasAnalogOutputSignal()` 才有的模拟量通知；`flags&16` 与深度 limit 门形状更新（旧状态 indirect + 新状态 neighbour + 新状态 indirect 三连发） |
| P11 | ✅ 证实 | 比较器 `output` 与 `POWERED` 同一次 `refreshOutputState`；`ObserverBlock.tick` 翻转后自排 2 tick——powered=true 且无待执行刻的原版侦测器本来就永远亮（世界编辑产物），吸收口径「确认原刻还在，否则接受该状态」即可。tick 继承机制成立：`ServerLevel.tickBlock` 只查 `blockState.is(block)`（1.21.11），mod 的 HEAD 注入按「条目 kind 与 tick key 匹配」执行并 cancel，被吸收元件已排的刻（tick key 不变）照常执行 |

### 6.2 本轮新发现（报告未覆盖）

**N1. ≤1.21.1：同方块状态写入误触发 branch ⑤，弹出元件 / 静默清红石相（现有 live bug）**

链条（全版本核对）：

1. 形状更新最终走 `NeighborUpdater.executeShapeUpdate` → `Block.updateOrDestroy`（1.19.4 /
   1.21.1 / 1.21.11 均核对）：邻居 `updateShape` 返回**同方块不同状态**（栅栏/墙连接、楼梯
   形状、雪层、树叶 distance 等）时，调用 `level.setBlock(pos, 新状态, flags&-33)`——这是
   一次真实的 setBlock；
2. ≤1.21.1 的 `LevelChunk.setBlockState` 对**任何**旧≠新状态的写入都在服务端无条件调用
   `oldState.onRemove(...)`，包括同方块属性变化（1.21.10+ 被 `bl3` 类型变化门挡住，无此问题）；
3. `BlockStateBaseMixin.liquidphase$removed` 没有「方块类型变化」守卫：同方块写入时
   `cellAir=false` → 直接进 branch ⑤ → 元件条目弹出物品并清表；红石相条目被静默清掉
   （不实体化成线）。

后果：≤1.21.1 上，带元件/红石条目的栅栏、墙、雪层、树叶等宿主，在原版连接态更新
（邻居方块变化引发的 updateShape）时元件掉落 / 红石相消失。

修法：≤1.21.1 的 `liquidphase$onRemove` 处理器把 `newState` 传进 `liquidphase$removed`，
branch ⑤（以及「是否算移除」的总判定）加 `self.getBlock() != newState.getBlock()` 守卫，
把 ≤1.21.1 对齐 1.21.10+ 的 `bl3` 语义。**这是路线 B 在 ≤1.21.1 上的前置必修**：预写条目
落位后，同方块连接更新若仍误入 branch ⑤，会把预写的条目立刻弹掉。
（此条为静态推断，建议补实机/自检：栅栏宿主 + 元件条目，邻居变化触发连接更新 → 断言条目仍在。）

**N2. BlockItem 吸收路径没有过 `canAbsorbCell` 门控**

`BlockItemMixin.liquidphase$afterPlaceBlock` 直接调 `PhaseAbsorption.absorbCell`，不查
`canAbsorbCell`。后果：带冰/黑曜石填充相的宿主物品落进真实元件/红石线格时，
`absorbBlock` / `setRedstonePhase` 会先 `withoutFillingAndWater` 静默剥掉不可替换相再写
条目——绕过了 `canAcceptExtra` 的「冰/霜冰/黑曜石不可覆盖」规则。P9 的「写前再查一次
canAcceptExtra」顺带修掉这一处；注意 FillingPlacement 路径是查过门的，两边口径要对齐。

### 6.3 路线 B（预写）的落地结论

**总体可行**，且比 §1 预估的更顺：

- 注入点已经存在：`BlockStateBaseMixin` 的两个 removal 处理器（1.21.10+
  `liquidphase$affectNeighborsAfterRemoval`、≤1.21.1 `liquidphase$onRemove`）就是 §2.3
  第 2 步要的 HEAD 位置，只需在 `liquidphase$removed` early-return 之后追加预写体；
- 预写条件在钩子内可判定：`self` 是真实元件/红石线（`extraOfBlock` / `isWire`），
  `level.getBlockState(pos)` 已是新落位的宿主（section 写入先于 removal 钩子，全版本成立）；
- capture / sweep 无冲突：吸收格的 `oldEntry` 本来就是 EMPTY（真实元件/线没有条目），
  `pendingSweep=false`，RETURN 的 sweep 是 no-op；
- 比较器继承值来源：≤1.21.1 钩子内可直接读 BE（BE 删除在 onRemove 之后）；1.21.10+ 必须依赖
  `LevelChunkExtraMixin` HEAD 的 `ElementSignals.capture`（BE 删除在 removal 钩子之前）——
  现状机制已覆盖；
- 通知（D11）：路线 B 下答案自动收敛为 (a)——保留 vanilla 的 removal 前方通知、
  `updateNeighborsAt(pos, 旧元件)`、形状更新三条基础通道，全部读到预写条目，mod 不再自发
  `elementPlaced`（Notify.NONE）。不需要新加去重逻辑；
- 红石相（P3）同一套：预写继承功率后，wire 的 removal 波与 `Level.setBlock` 基础通道都读到
  正确值；`onPlace` 的 `updatePower` 若算出不同功率会自发 WORLD 波自纠（暴露面/输入面差异
  场景），同值则零额外通知。

剩余冲突（决策层，见 6.4）：

**N3. D4 被路线 B 收敛为二选一。** removal 钩子看不到写入来源：BlockItem 放置、下落方块、
`/setblock`、其它 mod 的 `Level.setBlock`，在钩子里的形态完全相同（self=真实元件，
格内=宿主）。所以「宿主写进元件格是否吸收」（P5/D4）不再是独立的可选路径——要么**统一吸收**
（所有来源预写继承，`/setblock` 楼梯进比较器格也从「静默摧毁」变为「吸收」），要么
**ThreadLocal 源标记**（`BlockItemMixin.captureCell` / `FallingBlockIntoWireMixin` 落位前置
标记）只对物品/下落来源预写，其余来源维持原版「静默摧毁」。活塞推宿主进元件格不受影响：
比较器在活塞 destroy 列表里先被 `destroyBlock`（掉物品）清成空气，宿主落进的是空气格，
不触发吸收，与原版一致。

**N4. `ElementSignals` 的 capture 范围与 N3 耦合。**

- capture 收窄为「意图标记」（P6 的建议）：非 BlockItem/下落来源的吸收（若 N3 取统一吸收）
  在 1.21.10+ 上读不到 BE（已删）→ 继承 `power=0`，朝向/延迟/模式/供电仍正常继承。要么接受
  并文档化，要么放弃意图标记；
- 维持 capture-all（现状）：陈旧值只可能被同坐标的下一次 absorbBlock 读走，而那次 absorb
  前必有新 capture 覆盖同 key——串值风险只剩「跨维度同坐标」的理论窗口（D9 取 per-Level
  后进一步缩小）；卫生问题靠「take 即删 + 任何写表 discard + MAX_PENDING 兜底」已经可接受，
  唯一漏网是同值写表不清（`PhaseExtras.java:124-130`），可在吸收收尾统一 discard 或把
  discard 挪到同值 early-return 之前；
- 结论倾向：**维持 capture-all + 收尾 discard**，落实 D9 的 per-Level；意图标记方案只在
  N3 取「仅物品/下落吸收」时才值得。

**残留限制（文档化即可）：**

- `flags&1` 不带的写入不会预写也不会吸收——该写入本身也不发任何邻居通知，行为自洽
  （原版正常路径几乎不存在这种写入；活塞内部用特殊 flags 且走 destroy-then-place）；
- 客户端预测窗口仍在：客户端吸收比较器先落 `power=0`，等服务端 `extra_update` 纠正
  （CL-1 口径下维持，README 已是文档口径）；预写发生在服务端逻辑内，不影响客户端镜像。

### 6.4 决策表修订建议

| # | 报告原倾向 | 本轮核对后的建议 |
|---|---|---|
| D1 | (a) 继承观察值 | ✅ 与路线 B 兼容（继承值来源见 6.3） |
| D2 | (a) 排 1 tick | ✅ 可行：合成路径无 BE、无已排刻，`scheduleTick(pos, tickKey, 1)` 与 `shouldTurnOn` 现算都具备（`ElementBlocks.place` 同款），通知走 `Notify.WORLD` |
| D4 | 先查调用路径再定 | **被迫二选一**（N3）：统一吸收（推荐——机制上零额外代码，与「吸收是通用机制」口径一致）或 ThreadLocal 源标记（多一层跨 mixin 状态，易漏）；活塞路径两者之下都不吸收（原版 destroy 语义） |
| D6 | 一次全部解决 | 26.3 `getBestOwnOrNeighbourSignal` 子项**建议先复核再决定**：`getBestNeighborSignal` → `getSignal` 走的是现有 BSB 钩子，硫磺立方体站在填充态元件宿主上**经邻居分支已经能看到信号**；被 `isSignalSource()` 挡住的只有 own 分支，而它读的是实体自身所在格（实体格内不可能有方块）。全库唯一调用点是 `SulfurCube.primeWhenOnPoweredPosition`。建议实机验证后大概率从清单去掉；若确有场景，接管点也应是该方法 HEAD（26.3 的 own 信号走新的 `Block.ownSignal`，与 `getSignal`/`getDirectSignal` 是不同路径，只修门不够） |
| D8 | 加必要校验，不做加载校验 | ✅ `putRaw` 过滤 `kind == 0` 一行即可 |
| D9 | (b) 每 Level 一份 | ✅ 可行（`ElementSignals` 改 per-Level ThreadLocal map） |
| D11 | 二选一 | 路线 B 下自动为 (a)（见 6.3），无需再去重 |
| 新增 | — | ≤1.21.1 branch ⑤ 类型守卫（N1）：按「与 1.21.10+ 语义一致」直接修，无需决策；它是路线 B 在旧版本上的前置条件 |

### 6.5 测试补充（对 §2.6 的修正与追加）

- §2.6 「相邻活塞/灯不被误关」用例按报告自注作废：活塞的伸/收走 block event（本 tick 末
  处理）、灯的点亮是同 tick 内的 setBlock，都不会暴露瞬时 0；能同 tick 内暴露中间值的只有
  红石线（`updatePowerStrength` 在 neighborChanged 里即时重算）。负脉冲断言用**相邻红石线
  功率**（服务端读 `RedstoneBlocks.getPower`）而不是活塞/灯。
- 追加（N1）：≤1.21.1 上栅栏/雪层/树叶宿主 + 元件/红石条目，邻居变化触发同方块连接更新 →
  断言条目仍在、物品未弹出。
- 追加（N2）：冰相宿主物品落进比较器格 → 断言按门控行为，与 FillingPlacement 路径一致。
- 追加（N3 取统一吸收时）：`/setblock` 宿主进真实比较器格 → 断言吸收并继承朝向/供电；
  `/setblock` 石头进比较器格 → 断言原版静默摧毁（不掉物品、无条目）。
- 追加（D6 复核）：硫磺立方体站在下向侦测器填充宿主上 → 断言起爆（若通过，把该行从 P1
  清单移入「已覆盖」）。