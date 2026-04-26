# Nac 第四刀实施 Plan

**Spec**：`docs/superpowers/specs/2026-04-27-nac-fourth-slice-design.md`
**起点 commit**：`e7ad579`（main）
**派发方式**：3 个并行 agent（α / β / θ），main session 监督 + 收尾

---

## 三 chunk 独立性 / 冲突分析

| chunk | 涉及模块 | NacPage.kt 改区 | 文件冲突？|
|---|---|---|---|
| α oracle cross-check | `core/nac/test/.../arqc/` | — | 完全独立 |
| β Set Factor 模态 | `app/.../ui/dialogs/SetFactorModal.kt`（新）+ `app/.../ui/pages/NacPage.kt` | 菜单入口区 + setFactorOpen state + arqcFactors list | 与 θ 同改 NacPage.kt 不同区域 |
| θ DAO key 对齐 | `core/storage/.../NacPageParam*.kt` + `app/.../ui/pages/NacPage.kt` | `setSingle("RecvLengthMode", ...)` 调用点（chip onChange callback 内） | 与 β 同改 NacPage.kt 不同区域 |

**冲突预案**：β 和 θ 都改 NacPage.kt 但不同区域（β 在菜单区 ~L160-170 + ~L380；θ 在 chip onChange 区 ~L300-400）。第三刀经验显示 cherry-pick 通常 auto-merge；如冲突主 session 手动解决（β 先 cherry-pick，θ 后 cherry-pick，θ 容易出现冲突时手解）。

---

## Chunk α：ARQC oracle cross-check（3 commits）

**目标**：删 3 个 self-pinned TODO，把 vector pin 改成"独立 oracle 一致 → 信"。

### Task α.1：ArqcReferenceImpl 独立实现（1 commit，含可选 self-test）

文件：
- 新 `core/nac/src/test/kotlin/cross/pda/nac/arqc/oracle/ArqcReferenceImpl.kt`
- 可选新 `core/nac/src/test/kotlin/cross/pda/nac/arqc/oracle/ArqcReferenceImplTest.kt`

步骤：
1. **commit** `test(nac): independent ArqcReferenceImpl oracle for Visa CVN10`
   - 新 `ArqcReferenceImpl` object（spec §3.4 算法）：`deriveUdk` / `computeArqc` / `generateArpcMethod1`
   - **唯一依赖**：`javax.crypto.Cipher` + Kotlin stdlib + `kotlin.experimental.xor` + 项目 `cross.pda.codec.Hex`
   - **禁止 import**：`cross.pda.crypto.*` / `cross.pda.nac.arqc.{UdkDeriver,ArqcVerifier,ArpcGenerator,Cdol1Builder}`
   - 可选：`ArqcReferenceImplTest` 用一组小 hardcoded vector（不必匹配项目，自洽即可）证明 oracle 自身实现正确
   - 跑 `./gradlew :core:nac:test` → GREEN
   - commit

### Task α.2：UdkDeriver / ArqcVerifier / ArpcGenerator cross-check（2 commits）

文件：
- 改 `core/nac/src/test/kotlin/cross/pda/nac/arqc/UdkDeriverTest.kt`
- 改 `core/nac/src/test/kotlin/cross/pda/nac/arqc/ArqcVerifierTest.kt`
- 改 `core/nac/src/test/kotlin/cross/pda/nac/arqc/ArpcGeneratorTest.kt`

步骤：
1. **commit** `test(nac): cross-check UDK/ARQC/ARPC against ArqcReferenceImpl`
   - 三个文件分别加：
     ```kotlin
     val oracle = ArqcReferenceImpl.deriveUdk(...)  // or computeArqc / generateArpcMethod1
     production.contentEquals(oracle) shouldBe true
     ```
   - **保留** 既有 `Hex.encode(production, uppercase = true) shouldBe "..."` pin 作 regression tripwire（注释改成 "cross-checked against ArqcReferenceImpl; this hex pin is a tripwire, not the oracle"）
   - 删既有 `// Self-pinned vector. TODO: replace with EMV Book 2 Annex A2 published vector once available.` 整段注释
   - 跑 `./gradlew :core:nac:test` → 应 GREEN（如果 oracle 与项目实现都正确，hex pin 也应该一致；如不一致 → 优先信 oracle，更新 hex pin，记 deviation）
   - commit
2. **commit** `chore(nac): drop Self-pinned TODOs from arqc tests`（如果 step 1 还残留 TODO 注释，单独 commit 收尾；否则跳过此 commit）

### α 完成判据

- 2-3 commits 落地
- `./gradlew test` 全绿
- 三个 ArqcXxxTest 都引用 `ArqcReferenceImpl` 且不依赖项目 production crypto helpers
- 残留 self-pinned TODO 全部清掉

---

## Chunk β：Set Factor UI 模态（2-3 commits）

**目标**：仿 SetAcKeyModal 做 ArqcFactor CRUD 模态，NacPage 菜单接通。

### Task β.1：SetFactorModal Compose 实现（1 commit）

文件：
- 新 `app/src/main/kotlin/cross/pda/app/ui/dialogs/SetFactorModal.kt`

步骤：
1. **commit** `feat(app): SetFactorModal for t_arqc_factor CRUD`
   - 仿 `NacModals.kt` 中 `SetAcKeyModal` 模板，参数：
     ```kotlin
     @Composable
     fun SetFactorModal(
         onDismiss: () -> Unit,
         rows: SnapshotStateList<ArqcFactor>,
         onAdd: () -> Unit,
         onUpdate: (Int, ArqcFactor) -> Unit,
         onDelete: (Int) -> Unit,
         onSave: () -> Unit,
     )
     ```
   - 4 列：Item / Value / Type / 删除按钮
   - 标题 "Set ARQC Factor"（与 PDA 控件一致）
   - 用 PdaModal / PdaBtn / EditableCell / TableTh / PdaCheckChip 既有组件
   - **不写 Compose UI 测试**（项目惯例）
   - 跑 `./gradlew :app:compileKotlin` → 编译通过
   - commit

### Task β.2：NacPage 菜单入口 + state wire（1 commit）

文件：
- 改 `app/src/main/kotlin/cross/pda/app/ui/pages/NacPage.kt`

步骤：
1. **commit** `feat(app): wire SetFactorModal into NacPage Rsp Data menu`
   - 加 state：
     ```kotlin
     var setFactorOpen by remember { mutableStateOf(false) }
     var arqcFactorsVersion by remember { mutableStateOf(0) }
     val arqcFactors: SnapshotStateList<ArqcFactor> = remember(profileId, arqcFactorsVersion) {
         val list = mutableStateListOf<ArqcFactor>()
         profileId?.let { id ->
             runCatching { services.arqcFactorDao.listForParam(id) }
                 .onSuccess { rows -> rows.forEach { list.add(it) } }
                 .onFailure { onLog(LogLevel.ERROR, "ArqcFactor load failed: ${it.message}") }
         }
         list
     }
     ```
   - Rsp Data 下拉菜单（`rspMenuOpen`）在 "Set AcKey" 后加项 `DropdownMenuItem(text = { Text("Set Factor") }, onClick = { rspMenuOpen = false; setFactorOpen = true })`
   - 模态调用区加：
     ```kotlin
     if (setFactorOpen) {
         val editing = remember(arqcFactorsVersion, setFactorOpen) {
             mutableStateListOf<ArqcFactor>().apply { addAll(arqcFactors) }
         }
         SetFactorModal(
             onDismiss = { setFactorOpen = false },
             rows = editing,
             onAdd = { editing.add(ArqcFactor(paramId = profileId ?: 0, item = "", value = "", type = 0)) },
             onUpdate = { i, r -> if (i in editing.indices) editing[i] = r },
             onDelete = { i -> if (i in editing.indices) editing.removeAt(i) },
             onSave = {
                 profileId?.let { id ->
                     runCatching {
                         services.arqcFactorDao.deleteAllForParam(id)
                         editing.forEach { services.arqcFactorDao.upsert(it.copy(paramId = id)) }
                     }.onFailure { onLog(LogLevel.ERROR, "ArqcFactor save failed: ${it.message}") }
                     arqcFactorsVersion++
                 }
                 setFactorOpen = false
             },
         )
     }
     ```
   - 跑 `./gradlew test` → GREEN（无新测试，编译过 + 既有不破）
   - commit

### β 完成判据

- 2 commits
- `./gradlew test` 全绿
- NacPage Rsp Data 菜单出现 "Set Factor"，点击弹模态

注：如果 `ArqcFactorDao.deleteAllForParam` / `upsert` 签名与 plan 不符，agent 自行调整 + 在报告 deviation 标注。

---

## Chunk θ：NacPageParamDao key 对齐 BMI（3 commits）

**目标**：内部 enum mode 不变，DAO 层拆 4 个 PDA-原生 boolean key + `HexLLVarBits` 重命名。

### Task θ.1：RED — 测试期望 4 boolean key 持久化（1 commit）

文件：
- 改 `core/storage/src/test/kotlin/cross/pda/storage/NacPageParamDaoTest.kt`

步骤：
1. **commit** `test(storage): NacPageParamDao persists Recv mode as 4 BMI booleans`
   - 加用例（每个 mode 一个）：
     - "save BCD mode writes BcdLength=1, AsciiLength=0, HexLLVarBits=0, NoLength=0"（用 PageParamDao.findValue 直查 t_paramitem 字符串值）
     - "save ASCII mode writes AsciiLength=1, others=0"
     - "save HEX mode writes HexLLVarBits=1, others=0"
     - "save NONE mode writes NoLength=1, others=0"
     - "load BcdLength=1 returns mode BCD"
     - "load HexLLVarBits=1 returns mode HEX"
     - "load all-zero booleans defaults to BCD"
     - "load multiple=1 falls back to ascending priority (Ascii<Bcd<HexLLVarBits<NoLength)"
     - "roundtrip BCD/ASCII/HEX/NONE through save then load"
   - 既存 "save → load roundtrips all fields" 用例可能要更新 expected value 检查（不再期望 `RecvLengthMode` 一个 key）
   - 跑 `./gradlew :core:storage:test` → RED
   - commit

### Task θ.2：GREEN — DAO key + load/save 实现（1 commit）

文件：
- 改 `core/storage/src/main/kotlin/cross/pda/storage/NacPageParam.kt`
- 改 `core/storage/src/main/kotlin/cross/pda/storage/NacPageParamDao.kt`

步骤：
1. **commit** `fix(storage): NacPageParamDao writes BMI-native 4 boolean keys`
   - `NacPageParam.Key`: 删 `RECV_LENGTH_MODE`，加 `BCD_LENGTH/ASCII_LENGTH/HEX_LLVAR_BITS/NO_LENGTH` 4 常量
   - `NacPageParam` KDoc 更新（删除 "collapses to one key" 段，改成 "matches BMI.dmp 4 separate boolean columns"）
   - `NacPageParamDao.load`: 读 4 boolean → priority ASCII < BCD < HEX < NONE → mode（all-zero default "BCD"）
   - `NacPageParamDao.save`: 写 4 boolean exactly-one-true（按 Snapshot.recvLengthMode 派生）
   - 加 `fun setRecvLengthMode(paramId: Int, mode: String)` helper（在 transaction 里写 4 boolean）
   - 跑 `./gradlew :core:storage:test` → GREEN
   - commit

### Task θ.3：chore — NacPage 调用点切换到 setRecvLengthMode（1 commit）

文件：
- 改 `app/src/main/kotlin/cross/pda/app/ui/pages/NacPage.kt`

步骤：
1. **commit** `chore(app): NacPage uses setRecvLengthMode for chip persistence`
   - grep 找所有 `setSingle(.*"RecvLengthMode"...)` 或 `setSingle(.*RECV_LENGTH_MODE...)` 调用，替换为 `setRecvLengthMode(profileId, recvLengthMode.name)`
   - 跑 `./gradlew test` → GREEN
   - commit

### θ 完成判据

- 3 commits（1 RED + 1 GREEN + 1 chore）
- `./gradlew test` 全绿
- `t_paramitem` 写入的 key 完全对齐 PDA `BMI.dmp`（4 个 length boolean + 5 其他不变）
- 无残留 `"RecvLengthMode"` 字符串

---

## 总完成判据

- HEAD 在 `e7ad579` 之上推进 ~9 commits
- `./gradlew test` 全绿
- 三 chunk worktree 都通过 cherry-pick 合并到 main，无未解决冲突
- 第四刀 spec §7 文件清单中所有文件都已存在 / 已改

---

## Agent 派发模板

### Chunk α agent prompt
```
你是 PDA Cross 项目 TDD 实施 agent。**唯一任务**：第四刀 plan Chunk α（ArqcReferenceImpl + 3 个测试 cross-check）。
工作目录：当前 worktree（已隔离）
Spec：docs/superpowers/specs/2026-04-27-nac-fourth-slice-design.md
Plan：docs/superpowers/plans/2026-04-27-nac-fourth-slice.md
范围限定（**只动这些**）：
  - 新 core/nac/src/test/kotlin/cross/pda/nac/arqc/oracle/ArqcReferenceImpl.kt
  - 可选 core/nac/src/test/kotlin/cross/pda/nac/arqc/oracle/ArqcReferenceImplTest.kt
  - 改 core/nac/src/test/kotlin/cross/pda/nac/arqc/UdkDeriverTest.kt
  - 改 core/nac/src/test/kotlin/cross/pda/nac/arqc/ArqcVerifierTest.kt
  - 改 core/nac/src/test/kotlin/cross/pda/nac/arqc/ArpcGeneratorTest.kt
不要动：core/nac/src/main/.../arqc/* (production 实现) + 任何 chunk β/θ 范围
关键 facts：
  - 项目用 Kotest StringSpec
  - oracle **禁止 import** cross.pda.crypto.* 或 cross.pda.nac.arqc.{UdkDeriver,ArqcVerifier,ArpcGenerator,Cdol1Builder}
  - oracle 可以 import cross.pda.codec.Hex 和 cross.pda.emvtlv.TlvParser（前者只是 hex util，后者是 spec 内 TLV 解析）
  - 直接用 javax.crypto.Cipher.getInstance("DESede/ECB/NoPadding") 实现 TDES
  - 算法见 spec §3.4：UDK Visa CVN10 + ARQC X9.19 RetailMAC + ARPC Method 1
  - 现有 self-pinned vector 在 3 个测试文件，对应 input 也都已写好（spec §3.1 列出）
  - 如果 oracle 输出与 hex pin 不一致：**优先信 oracle**，更新 hex pin，commit 注 deviation
  - build：./gradlew :core:nac:test
执行节奏：α.1 oracle 实现 → α.2 三个测试 cross-check（可一并 commit 或分文件 commit）→ 可选 α.3 chore
完成判据：2-3 commits + ./gradlew :core:nac:test 全绿 + 残留 self-pinned TODO 清掉
报告格式：[CHUNK-α-DONE] N commits, M new oracle calls, deviations: ... 或 [CHUNK-α-BLOCKED] reason
```

### Chunk β agent prompt
```
你是 PDA Cross 项目 TDD 实施 agent。**唯一任务**：第四刀 plan Chunk β（SetFactorModal + NacPage 菜单接通）。
工作目录：当前 worktree（已隔离）
Spec：docs/superpowers/specs/2026-04-27-nac-fourth-slice-design.md
Plan：docs/superpowers/plans/2026-04-27-nac-fourth-slice.md
范围限定（**只动这些**）：
  - 新 app/src/main/kotlin/cross/pda/app/ui/dialogs/SetFactorModal.kt
  - 改 app/src/main/kotlin/cross/pda/app/ui/pages/NacPage.kt（**只动菜单 / state / modal 调用区，不动 chip onChange callback**）
不要动：core/nac/* (chunk α) + core/storage/.../NacPageParam* (chunk θ) + chunk θ 在 NacPage.kt 的 setSingle 调用区
关键 facts：
  - SetAcKeyModal 在 app/.../ui/dialogs/NacModals.kt 里，read 它学模板
  - ArqcFactor 在 core/storage/.../ArqcFactor.kt，4 字段 (paramId, item, value, type)
  - ArqcFactorDao 已就位（第二刀），需要 read 看具体方法名（listForParam / upsert / deleteAllForParam）
  - AppServices 已挂 arqcFactorDao
  - Compose 用 PdaModal / PdaBtn / PdaBtnSize / PdaBtnVariant / EditableCell / TableTh
  - 颜色：val c = pdaColors() 然后 c.surface / c.ink2 等
  - **不写 Compose UI 单元测试**（项目惯例）
  - build：./gradlew test
执行节奏：β.1 feat SetFactorModal → β.2 feat NacPage 接通（2 commits）
完成判据：2 commits + ./gradlew test 全绿 + NacPage Rsp Data 菜单可点 "Set Factor"
报告格式：[CHUNK-β-DONE] N commits, deviations: ... 或 [CHUNK-β-BLOCKED] reason
```

### Chunk θ agent prompt
```
你是 PDA Cross 项目 TDD 实施 agent。**唯一任务**：第四刀 plan Chunk θ（NacPageParamDao key 对齐 PDA BMI.dmp）。
工作目录：当前 worktree（已隔离）
Spec：docs/superpowers/specs/2026-04-27-nac-fourth-slice-design.md
Plan：docs/superpowers/plans/2026-04-27-nac-fourth-slice.md
范围限定（**只动这些**）：
  - 改 core/storage/src/main/kotlin/cross/pda/storage/NacPageParam.kt
  - 改 core/storage/src/main/kotlin/cross/pda/storage/NacPageParamDao.kt
  - 改 core/storage/src/test/kotlin/cross/pda/storage/NacPageParamDaoTest.kt
  - 改 app/src/main/kotlin/cross/pda/app/ui/pages/NacPage.kt（**只改 setSingle("RecvLengthMode", ...) 调用点**，不动菜单 / modal）
不要动：core/nac/* (chunk α) + chunk β 在 NacPage.kt 的菜单 / modal 区
关键 facts：
  - PDA BMI.dmp 真实 page=4 keys (sqlite 已查过)：BcdLength / AsciiLength / HexLLVarBits / NoLength + InfoHeader / DelayTime / IdleTime / SaveLog / UsePlugin / EnableARQC（共 10 个我们关心；另 9 个 chunk θ 范围外）
  - **HexLLVarBits 不是 HexLength** — 重命名时小心
  - Snapshot.recvLengthMode 字符串值: "BCD" / "ASCII" / "HEX" / "NONE"（保持不变）
  - exactly-one-true 不变量：save 时按 mode 写 (true,false,false,false) 之一
  - load 容错：all-zero → "BCD"（不是 "NONE"）；multiple=1 → ascending priority Ascii<Bcd<HexLLVarBits<NoLength
  - 加 helper `fun setRecvLengthMode(paramId, mode)` 在 transaction 里写 4 boolean
  - NacPage.kt 现存调用 `services.nacPageParamDao.setSingle(it, "RecvLengthMode", recvLengthMode.name)` 全部替换为 `services.nacPageParamDao.setRecvLengthMode(it, recvLengthMode.name)`
  - 测试框架：Kotest StringSpec + Database.inMemory()
  - build：./gradlew :core:storage:test 然后 ./gradlew test
执行节奏：θ.1 RED test → θ.2 GREEN DAO → θ.3 chore NacPage（3 commits）
完成判据：3 commits + ./gradlew test 全绿 + grep "RecvLengthMode" 项目无残留（除 KDoc 历史说明）
报告格式：[CHUNK-θ-DONE] N commits, M new tests, deviations: ... 或 [CHUNK-θ-BLOCKED] reason
```

---

## 主 session 收尾

agent 全完成（或 timeout）后：
1. 主 session 接手任何未 commit 的改动（参考第三刀经验：companion 常量、stop() close 等容易被 agent 漏写）
2. cherry-pick 顺序：α → β → θ（α 完全独立先做；β 先于 θ 是因为 β 改 NacPage.kt 区域更小，θ 后 cherry-pick 时如有冲突更明显）
3. 跑 `./gradlew test` 全绿
4. 写第五刀 handoff 文档 `docs/superpowers/handoffs/2026-04-28-nac-handoff.md`
5. commit handoff
