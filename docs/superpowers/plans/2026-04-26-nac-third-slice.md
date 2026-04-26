# Nac 第三刀实施 Plan

**Spec**：`docs/superpowers/specs/2026-04-26-nac-third-slice-design.md`
**起点 commit**：`60e6fba`（main）
**派发方式**：3 个并行 agent（A / B / D），main session 监督 + 收尾

---

## 三个 chunk 完全独立

| chunk | 涉及模块 | 文件冲突？|
|---|---|---|
| A SaveLog | `core/nac/log/`, `app/.../NacServerController.kt`, `app/test/.../NacServerControllerTest.kt` | 与 D 在 `NacServerControllerTest.kt` 同文件 — **A 优先 merge**，D rebase |
| B Recv Ascii/Hex + 持久化 | `core/iso8583/**`, `core/nac/LengthFormat.kt`, `core/nac/FrameCodec.kt`, `core/storage/NacPageParam*.kt`, `app/.../NacPage.kt` | 独立 |
| D criteria 编码 | `core/nac/.../rules/Criteria.kt`, `app/.../RspRuleMapper.kt`, `core/nac/test/.../NacAutoResponderTest.kt`, `app/test/.../NacServerControllerTest.kt` | 与 A 同文件（见上） |

**冲突处理**：A 和 D 都改 `NacServerControllerTest.kt`。Plan 里把 D 在该文件的两行硬编码测试改动写进 chunk A 的范围（A 的 agent 顺手改），D 的 agent 不动这个文件 → 完全无冲突。

---

## Chunk A：SaveLog（4 commits）

**目标**：`Listen + sendSaveLog=true` → `~/.pda-cross/logs/nac_<name>.log` 落 R/T 二进制记录。

### Task A.1：NacLogger + Test（RED → GREEN）

文件：
- 新 `core/nac/src/main/kotlin/cross/pda/nac/log/NacLogger.kt`
- 新 `core/nac/src/test/kotlin/cross/pda/nac/log/NacLoggerTest.kt`

步骤：
1. **RED commit** `test(nac): NacLogger spec`
   - 写 4 个 Kotest StringSpec 用例：
     - "writes Request record with R direction marker"
     - "writes Response record with T direction marker"
     - "creates parent directory if missing"
     - "swallows IO errors silently"
   - 每个用例用 `@TempDir` 拿临时目录，verify 字节布局：`byte0 == 'R' or 'T'`，`byte1..8 == clock millis BE`，`byte9..end-1 == payload`，`end == 0x0A`
   - `./gradlew :core:nac:test` → RED（class 不存在）
2. **GREEN commit** `feat(nac): NacLogger appends Request/Response binary records`
   - `class NacLogger(logDir: Path, fileName: String, clock: () -> Long = System::currentTimeMillis) : AutoCloseable`
   - 内部 `synchronized` lock + lazy `FileChannel.open(APPEND, CREATE)`
   - `onEvent(NacResponderEvent)` 只 match Request/Response，其余 `else -> Unit`
   - 失败吞掉（catch `IOException`）
   - `./gradlew :core:nac:test` → GREEN

### Task A.2：NacServerController 接 NacLogger（RED → GREEN）

文件：
- 改 `app/src/main/kotlin/cross/pda/app/nac/NacServerController.kt`
- 改 `app/src/test/kotlin/cross/pda/app/nac/NacServerControllerTest.kt`

步骤：
1. **RED commit** `test(app): NacServerController spawns NacLogger when Config.saveLog`
   - 加用例 "starts NacLogger when saveLog=true and writes log file under user.home"
   - 用 `System.setProperty("user.home", tempDir)` overlay
   - 启动 controller + push 一笔 Request → 验证 `tempDir/.pda-cross/logs/nac_<name>.log` 存在且非空
   - 同 commit 顺手改既有的 `criteria = 1, // BITMAP` 为 `Criteria.BITMAP.code`（避免与 chunk D 冲突）
   - `./gradlew :app:test` → RED
2. **GREEN commit** `feat(app): wire NacLogger via Config.saveLog`
   - `Config.saveLog: Boolean = false`
   - `start()` 时若 `saveLog` 为 true，按 spec §3.4 派生 fileName 并 `subscribers.add { event -> nacLogger?.onEvent(event) }`
   - `stop()` 时 close + null
   - `./gradlew :app:test` → GREEN

### A 完成判据

- 4 个新 test 全绿
- `./gradlew test` 全绿
- 4 commits（test → impl × 2）
- 文件改动只在 §A 范围内 + `NacServerControllerTest.kt` 那一行硬编码改语义

---

## Chunk B：Recv Ascii/Hex + 持久化（约 8 commits）

**目标**：`Iso8583Unpacker` 支持 BINARY length；NacPage 4 段 chip 互斥；NAC 页 10 个 chip/字段持久化。

### Task B.1：LengthFormat + FrameCodec BINARY（RED → GREEN）

文件：
- 改 `core/nac/.../LengthFormat.kt`
- 改 `core/nac/.../FrameCodec.kt`
- 改 `core/nac/test/.../FrameCodecTest.kt`

步骤：
1. **RED commit** `test(nac): FrameCodec BINARY 1-byte length`
   - 加 "encode/decode BINARY length: 0x05 + 5 bytes round-trips"
   - `./gradlew :core:nac:test` → RED
2. **GREEN commit** `feat(nac): LengthFormat.BINARY (1-byte big-endian)`
   - `LengthFormat` 加 `BINARY`
   - `FrameCodec.encode/decode` 加 BINARY 分支（1 字节 size，max 255）
   - 任何超出 255 的 payload size 在 BINARY 模式下 `require` 失败（清晰 IllegalArgumentException）
   - `./gradlew :core:nac:test` → GREEN

### Task B.2：Iso8583Unpacker/Packer BINARY length（RED → GREEN）

文件：
- 改 `core/iso8583/.../Iso8583Unpacker.kt`
- 改 `core/iso8583/.../Iso8583Packer.kt`
- 改 `core/iso8583/test/.../Iso8583UnpackerTest.kt`
- 改 `core/iso8583/test/.../Iso8583PackerTest.kt`

步骤：
1. **RED commit** `test(iso8583): LL/LLL BINARY length encoding`
   - 加 unpack 用例：构造 BitSpec(LLVAR, lengthEncoding=BINARY) + 1 byte length + payload → unpack 解出 payload
   - 加 unpack 用例：BitSpec(LLLVAR, lengthEncoding=BINARY) + 2 byte BE length + payload
   - 加 pack round-trip 用例（pack(unpack(x)) == x）
   - `./gradlew :core:iso8583:test` → RED
2. **GREEN commit** `feat(iso8583): support BINARY length encoding for LL/LLLVAR`
   - `readLengthPrefix` 加 `Encoding.BINARY` 分支：直接读 wireBytes 个字节，big-endian 拼成 int
   - `llvarWireBytes(BINARY) = 1`, `lllvarWireBytes(BINARY) = 2`
   - `llllvarWireBytes/lllllvarWireBytes(BINARY)` 仍 throw（spec §2 范围外）
   - `Iso8583Packer` 同对偶
   - `./gradlew :core:iso8583:test` → GREEN

### Task B.3：NacPageParamDao（RED → GREEN）

文件：
- 新 `core/storage/.../NacPageParam.kt`
- 新 `core/storage/.../NacPageParamDao.kt`
- 新 `core/storage/test/.../NacPageParamDaoTest.kt`

步骤：
1. **RED commit** `test(storage): NacPageParamDao roundtrip`
   - 用例 "load empty returns defaults"
   - 用例 "save → load roundtrips all 10 fields"
   - 用例 "setSingle does not affect other keys"
   - `./gradlew :core:storage:test` → RED
2. **GREEN commit** `feat(storage): NacPageParamDao for t_paramitem page=4`
   - `data class Snapshot(...)` 含 10 字段 + 默认值
   - `NacPageParamDao(pageParamDao)` 委托给 PageParamDao + 10 个 key 名常量
   - `load(paramId): Snapshot` — 每个 key 用 `pageParamDao.findValue(PAGE, paramId, name)` 拿，缺失 fallback 默认
   - `save(paramId, snap)` — 10 个 upsert 包在 `database.withTransaction { }`
   - `setSingle(paramId, name, value)` — 单 upsert
   - `./gradlew :core:storage:test` → GREEN

### Task B.4：NacPage chip 模型 + load/save 注入（手测，无单测）

文件：
- 改 `app/.../ui/pages/NacPage.kt`

步骤：
1. **commit** `feat(app): NacPage Recv chip 4-mode select + load/save persistence`
   - 删 `recvBcdLen` / `recvNoLen` 两个 boolean
   - 加 `var recvLengthMode by remember { mutableStateOf(RecvLengthMode.BCD) }`
   - 加 `enum class RecvLengthMode { BCD, ASCII, HEX, NONE }`（在 NacPage.kt 文件内 private）
   - `RecvHeaderRow` 接收 `mode: RecvLengthMode, onSelect: (RecvLengthMode) -> Unit` 渲染 4 个 chip，selected = (mode == 自己)
   - Listen 启动派生 frameSpec 用 `when (recvLengthMode)`（spec §4.3）
   - 在 NacPage 顶层加 `LaunchedEffect(profileId) { loaded = nacPageParamDao.load(profileId); 注入 6 个 state }`
   - 每个 chip onChange + 每个 TextField onChange 加 `nacPageParamDao.setSingle(profileId, name, encode(value))`
   - **本 task 不写 Compose 单测**（项目惯例）
   - 不动 `t_paramitem` 写入时的 paramId（用 `profileId ?: return@`，nullable 时 noop）
2. **commit** `chore(app): wire NacPageParamDao into AppServices`
   - `AppServices` 加 `val nacPageParamDao: NacPageParamDao = NacPageParamDao(pageParamDao)`
   - `pageParamDao` 已存在或在 AppBootstrap 里 ensure
   - `./gradlew test` 全绿（compile + 既有 test）

### B 完成判据

- 8 commits（4 RED + 4 GREEN，B.4 是 1 个 feat + 1 个 chore）
- `./gradlew test` 全绿（无 UI 单测）
- B.1 BINARY 1 字节 max 255 在 packer/codec 都强制
- B.4 不破坏既有 BcdLen/NoLen 默认行为（默认 mode=BCD）

---

## Chunk D：criteria 编码（3 commits）

**目标**：`Criteria.NORMAL/EXTRABIT/BITMAP` 数值与 PDA `BMI.dmp` 对齐。

### Task D.1：Criteria enum + CriteriaTest（RED → GREEN）

文件：
- 改 `core/nac/.../rules/Criteria.kt`
- 新 `core/nac/test/.../rules/CriteriaTest.kt`

步骤：
1. **RED commit** `test(nac): Criteria.of for PDA BMI codes (-1/0/1)`
   - 用例 "Criteria.of(-1) == NORMAL"
   - 用例 "Criteria.of(0) == EXTRABIT"
   - 用例 "Criteria.of(1) == BITMAP"
   - 用例 "Criteria.of(2) == null (legacy code now unknown)"
   - `./gradlew :core:nac:test` → RED（既有 enum 数值不符）
2. **GREEN commit** `fix(nac): align Criteria codes with BMI.dmp (-1=Normal, 0=ExtraBit, 1=Bitmap)`
   - `NORMAL(0) → NORMAL(-1)`
   - `EXTRABIT(2) → EXTRABIT(0)`
   - `BITMAP(1)` 不变
   - 删除 KDoc 里 "Wave 2 working assumption" 段，换成 "Confirmed against PDA BMI.dmp (reports/16 §3.3)"
   - `./gradlew :core:nac:test` → GREEN

### Task D.2：RspRuleMapper + Test（RED → GREEN）

文件：
- 改 `app/.../ui/pages/RspRuleMapper.kt`
- 新 `app/test/.../ui/pages/RspRuleMapperTest.kt`

步骤：
1. **RED commit** `test(app): RspRuleMapper criteria roundtrip with PDA codes`
   - 用例 ""Normal" ↔ -1, "ExtraBit" ↔ 0, "Bitmap" ↔ 1"（双向）
   - `./gradlew :app:test` → RED
2. **GREEN commit** `fix(app): align RspRuleMapper criteria labels with Criteria enum`
   - `criteriaLabelToCode`: "Normal" → -1, "ExtraBit" → 0, "Bitmap" → 1
   - `criteriaCodeToLabel`: -1 → "Normal", 0 → "ExtraBit", 1 → "Bitmap"
   - 删 KDoc 里 "placeholder mapping" 那段
   - `./gradlew :app:test` → GREEN

### Task D.3：清理硬编码测试（无 RED）

文件：
- 改 `core/nac/test/.../NacAutoResponderTest.kt`

步骤：
1. **commit** `chore(test): replace literal criteria=1 with Criteria.BITMAP.code in NacAutoResponderTest`
   - `criteria = 1, // BITMAP` → `criteria = Criteria.BITMAP.code,`
   - `import cross.pda.nac.rules.Criteria` 加上
   - `./gradlew :core:nac:test` → GREEN（保持语义，不依赖 enum 数值）

注：`NacServerControllerTest.kt:73` 同类硬编码已在 chunk A.2 RED commit 顺手改，D 不动。

### D 完成判据

- 5 commits（2 RED + 2 GREEN + 1 chore）
- `./gradlew test` 全绿
- `Criteria.of(2)` 现在返回 null —— 老的 wrong-encoded `t_rsprule` row 会被 matcher 静默忽略（与 spec §5.4 RspRuleMatcher 设计一致）

---

## 总完成判据

- HEAD 在 `60e6fba` 之上推进 ~17 commits
- `./gradlew test` 全绿
- 所有 spec §7 文件清单中的文件已存在 / 已改
- 第三刀不引入新的 self-pinned 向量（D 是修对齐，B 是 round-trip 测，A 是行为测）

---

## Agent 派发模板（按 handoff §5）

### Chunk A agent prompt
```
你是 TDD 实施 agent。**唯一任务**：完成 plan Chunk A（Task A.1 + A.2）。**只动指定文件**。
工作目录：/Users/fen/Desktop/tmp/pda-cross/
Plan：docs/superpowers/plans/2026-04-26-nac-third-slice.md
Spec：docs/superpowers/specs/2026-04-26-nac-third-slice-design.md
范围限定：
  - 新 core/nac/src/main/kotlin/cross/pda/nac/log/NacLogger.kt
  - 新 core/nac/src/test/kotlin/cross/pda/nac/log/NacLoggerTest.kt
  - 改 app/src/main/kotlin/cross/pda/app/nac/NacServerController.kt
  - 改 app/src/test/kotlin/cross/pda/app/nac/NacServerControllerTest.kt（含顺手改 criteria=1 那一行）
不要动：以上之外
关键 facts：
  - NacResponderEvent 已是 sealed class（Request/Response/MatchedRule/NoMatch/Error/Skipped/Arqc 7 个 variant）
  - subscribers 是 CopyOnWriteArrayList<(NacResponderEvent) -> Unit>，可直接 add
  - 测试框架：Kotest StringSpec
  - Database.inMemory() 一行（不是 openInMemory）
  - 父目录用 Files.createDirectories(path) 创建
  - Criteria.BITMAP.code 已在 cross.pda.nac.rules 包
  - build：./gradlew :core:nac:test :app:test
执行节奏：A.1 RED → A.1 GREEN → A.2 RED → A.2 GREEN（4 commits）
完成判据：4 commits + ./gradlew test 全绿
报告格式：[CHUNK-A-DONE] commits + test count + deviations 或 [CHUNK-A-BLOCKED] reason
```

### Chunk B agent prompt
```
你是 TDD 实施 agent。**唯一任务**：完成 plan Chunk B（Task B.1 → B.4）。**只动指定文件**。
工作目录：/Users/fen/Desktop/tmp/pda-cross/
Plan：docs/superpowers/plans/2026-04-26-nac-third-slice.md
Spec：docs/superpowers/specs/2026-04-26-nac-third-slice-design.md
范围限定：
  - core/nac/.../LengthFormat.kt + FrameCodec.kt + test
  - core/iso8583/.../Iso8583Unpacker.kt + Iso8583Packer.kt + test
  - 新 core/storage/.../NacPageParam.kt + NacPageParamDao.kt + test
  - app/src/main/.../AppServices.kt（注入 nacPageParamDao）
  - app/src/main/.../ui/pages/NacPage.kt（chip 模型 + load/save wire；不写 UI 单测）
不要动：NacServerController.kt（chunk A 在改）、Criteria.kt / RspRuleMapper.kt（chunk D 在改）
关键 facts：
  - Iso8583Unpacker.readLengthPrefix 当前 BINARY throw — 加 BE 整数读
  - LengthFormat 当前 NONE/BCD/ASCII（enum class，无值）
  - PageParamDao 已就位（page+paramId+name+value）；page 用 4
  - profileId 在 NacPage 是 Int? — null 时 setSingle/save 应 noop
  - LaunchedEffect(profileId) 是 Compose 顺手 hook
  - 4 个 chip 互斥：用 enum RecvLengthMode（BCD/ASCII/HEX/NONE），不要用 4 个 boolean
  - 测试框架：Kotest StringSpec；Compose 不写单测
  - build：./gradlew test
执行节奏：B.1 RED → B.1 GREEN → B.2 RED → B.2 GREEN → B.3 RED → B.3 GREEN → B.4 feat → B.4 chore（8 commits）
完成判据：8 commits + ./gradlew test 全绿 + B.4 在 NacPage 做手测说明（不阻塞）
报告格式：[CHUNK-B-DONE] commits + test count + deviations 或 [CHUNK-B-BLOCKED] reason
```

### Chunk D agent prompt
```
你是 TDD 实施 agent。**唯一任务**：完成 plan Chunk D（Task D.1 → D.3）。**只动指定文件**。
工作目录：/Users/fen/Desktop/tmp/pda-cross/
Plan：docs/superpowers/plans/2026-04-26-nac-third-slice.md
Spec：docs/superpowers/specs/2026-04-26-nac-third-slice-design.md
范围限定：
  - 改 core/nac/src/main/kotlin/cross/pda/nac/rules/Criteria.kt
  - 新 core/nac/src/test/kotlin/cross/pda/nac/rules/CriteriaTest.kt
  - 改 app/src/main/kotlin/cross/pda/app/ui/pages/RspRuleMapper.kt
  - 新 app/src/test/kotlin/cross/pda/app/ui/pages/RspRuleMapperTest.kt
  - 改 core/nac/src/test/kotlin/cross/pda/nac/NacAutoResponderTest.kt（一行硬编码 → Criteria.BITMAP.code）
不要动：NacServerControllerTest.kt（chunk A 在改）、Iso8583/storage/log（chunk B 在改）
关键 facts：
  - 现行 enum: NORMAL(0), BITMAP(1), EXTRABIT(2)
  - 目标 enum: NORMAL(-1), BITMAP(1), EXTRABIT(0)
  - RspRuleMatcher 用 Criteria.of(int) — 改了 enum 数值后 RspRuleMatcher 自动跟着走
  - RspRuleMatcherTest 用 Criteria.X.code（语义引用），自动跟着走
  - RspRuleDaoTest 用数字字面量但只测 upsert 区分行 — 不动
  - 测试框架：Kotest StringSpec
  - build：./gradlew :core:nac:test :app:test
执行节奏：D.1 RED → D.1 GREEN → D.2 RED → D.2 GREEN → D.3 chore（5 commits）
完成判据：5 commits + ./gradlew test 全绿
报告格式：[CHUNK-D-DONE] commits + test count + deviations 或 [CHUNK-D-BLOCKED] reason
```
