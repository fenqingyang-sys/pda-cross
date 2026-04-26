# Nac Tab 修复工作接力文档

> **For the next session**: 你接手的是 PDA Cross 项目的 Nac Tab 修复工作。前两刀已完成，本文件让你无缝对接做第三刀。**阅读顺序：先这份文档 → 必要时 read 引用的 spec/plan**。

**项目根**：`/Users/fen/Desktop/tmp/pda-cross/`  
**当前 HEAD**：`386b703 feat(app): SetAcKeyModal + NacPage Set AcKey menu entry`  
**项目状态**：`./gradlew test` 全绿（42 任务）  
**修复工作起点**：commit `8c4155c`（最后一个非 Nac 修复 commit）

---

## 1. 已完成总览

### 第一刀：发送域死按钮复活 (commits `22ec384`..`40ad36f`，13 个 commits)
- spec：`docs/superpowers/specs/2026-04-26-nac-send-domain-revival-design.md`
- plan：`docs/superpowers/plans/2026-04-26-nac-send-domain-revival.md`
- 完成项：
  - 手工 Send 按钮真发到当前 client (`NacTcpServer.sendToActiveClient`)
  - Close 按钮只断当前 client (`NacTcpServer.closeActiveClient`)
  - Send/Auto 真热切换 (`NacAutoResponder.autoEnabled` lambda + `Skipped` event)
  - Send/Pack on/off 控制 ISO8583 pack vs raw hex 直发
  - Send/BitName 控制 `parseRecv` 渲染是否带字段名
  - Connected pill 在第一笔 Request 自动变绿
  - Bonus: 修了一个 pre-existing race (`stop()` 内 COW.toList vs concurrent remove)

### 第二刀：ARQC/ARPC 链 + Set AcKey 模态 (commits `f5af833`..`386b703`，15 个 commits)
- spec：`docs/superpowers/specs/2026-04-26-nac-arqc-chain-design.md`
- plan：`docs/superpowers/plans/2026-04-26-nac-arqc-chain.md`
- 完成项：
  - `core/storage`: `AcKey` / `AcKeyType` / `AcKeyDao`（含 KCV + 最长 PAN 前缀）+ `DefArqcFactor` / `DefArqcFactorDao`
  - `core/nac/arqc/`: `CvnMethod` + `UdkDeriver`(Visa CVN10) + `Cdol1Builder` + `ArqcVerifier` + `ArpcGenerator`(Method 1) + `Bit55Mutator` + `ArqcEngine` / `ArqcEngineImpl`
  - `core/nac`: `NacAutoResponder` 注入可选 `arqcEngine` + `arqcFactors` lambda + `Arqc` event
  - `app`: `NacServerController.Config.enableArqc` + `updateResponderConfig(arqcEnabled=)` + `AppServices.{acKeyDao,arqcFactorDao}`
  - `app/UI`: `SetAcKeyModal` (NacModals.kt) + NacPage 接通 (ARQC chip + Set AcKey 菜单入口)
- **算法 self-pinned vector**（标 TODO 替换为 EMV Book 2 Annex A2 公开向量）

---

## 2. 还没做的功能（第三刀候选）

来自 `_nac_gap_send.md` / `_nac_gap_conn.md` / `_nac_gap_recv.md` / `_nac_gap_menu.md` 残留 P0/P1 项：

### A. **SaveLog 文件 IO**（P1，工作量小，独立）
- UI checkbox `sendSaveLog` 是 dead state；`grep nac_.*log` 全项目 0 命中
- 需要：监听 `NacResponderEvent.{Request,Response}` → 按 `t_sysparam.name` 前 8 字节派生 `nac_<name>.log` → ab+ append 二进制 + 时间戳 + 方向标记
- 文件落点：建议 `~/.pda-cross/logs/`（与 DevKeystore 同目录约定）
- 影响文件：`NacServerController.kt`（注入 `NacLogger`）+ 新建 `core/nac/log/NacLogger.kt`
- 工作量估计：3-4 commits，1-2 hours

### B. **Recv 区 Ascii + Hex (HexLLVar) 复选框 + 长度策略持久化**（P1，工作量中）
- 当前 UI 只有 3 个 chip (Unpack/BCD Len/No Len)；Ascii (1312) / Hex (1492) 完全没渲染
- `LengthFormat.ASCII` 后端就位但 UI 不可见
- `HexLLVarBits` 0 命中 — 需要 `Iso8583Unpacker` 加 BINARY length encoding 支持
- 持久化：`BcdLength/AsciiLength/NoLength/HexLLVarBits/InfoHeader/DelayTime/IdleTime/SaveLog/UsePlugin/EnableARQC` 全部要写 `t_paramitem`（仿 BMI 默认参数）
- 影响文件：`NacPage.kt` UI + `NacPageState.kt` 解析 + `core/iso8583/Iso8583Unpacker.kt` BINARY enc + `core/storage/PageParamDao.kt`
- 工作量估计：6-8 commits，1 个工作 session

### C. **Set Factor UI 模态**（P0 if 有人要调，但 BMI 默认值 OK；P2 实操）
- DAO 已就位 (`ArqcFactorDao`) + `DefArqcFactorDao` 已建（第二刀）
- 缺 UI 模态 — 仿 SetAcKeyModal 模板做（更简单，4 列：item/value/type/-）
- 影响文件：`NacModals.kt` + `NacPage.kt`
- 工作量估计：2-3 commits，30 min

### D. **`criteria` 编码与 BMI 对齐**（P1 数据兼容性）
- 项目 `RspRuleMapper.kt:50-62`：`0=Normal/1=Bitmap/2=ExtraBit`
- 逆向报告：`-1=Normal/0=ExtraBit/1=Bitmap`（PDA 真实编码）
- 影响：导入 BMI.dmp 后 `t_rsprule` 跑错分支
- 影响文件：`RspRuleMapper.kt` + 可能 `RspRuleMatcher.kt`
- 工作量估计：1-2 commits + 仔细测，30-60 min

### E. **`BitDataType.code 8` 语义复核**（P1 BMI Bit0/MTI 风险）
- 项目 `BitDataType.INCREASE = 8`
- 逆向 §6.3 推断 8 = MTI Gen
- 但 `BitDataMapper.kt` 注释说 "1754/1754 INCREASE rows live on code 8"（来自实际 BMI.dmp 行计数）— 数据上 8 = INCREASE
- **建议**：保持现状（数据已说明），加单元测试覆盖 Bit 0 走 INCREASE 路径的具体行为，关闭 TODO

### F. **Plugin SPI**（P2，跨平台 native 复杂）
- 项目仅 schema 占位 `t_plugin/t_plugin_param`，无 DAO / 无加载机制
- PDA 是 Win32 DLL；JVM 重写需重设计契约（`ServiceLoader` / `ProcessBuilder` IPC 桥接）
- 工作量估计：未估，建议拆成独立专题

### G. **RS232 整链**（P2，需要新 transport）
- 完全空白
- 需要 `core/sermon` 或 `core/transport/RS232Server.kt` + worker mode 3 模拟
- JVM 端需 `jSerialComm` / `jssc` 库
- 工作量估计：1 整工作 session

---

## 3. 推荐第三刀

**A + B + D 一起做**（"小切片三连"）：

| | 工作量 | 价值 |
|---|---:|---|
| A SaveLog | 1-2h | 立即可见，UI dead state 复活 |
| B Recv Ascii/Hex/HexLLVar + 持久化 | half day | 支持非 BCD 长度头主机的兼容 |
| D criteria 编码对齐 | 30-60 min | 修数据正确性 bug |

理由：
- A 完全独立、零风险
- B 触及 UI/state/storage 但是连贯的"完成 Recv 域所有控件 + 把所有 dead state 持久化"
- D 是个数据正确性 bug，不修以后难追

**先不做** C（Set Factor UI）和 E（BitDataType 复核）— C 价值低，E 数据上已知是 INCREASE 没问题。

**完全推迟** F（Plugin SPI）和 G（RS232）— 工作量大，独立专题。

---

## 4. 新窗口启动流程

### 4.1 第一步：环境检查

```bash
cd /Users/fen/Desktop/tmp/pda-cross
git status                                # 应该 clean (除了 .claude/)
git log --oneline -3                      # 顶部应该是 386b703
./gradlew test 2>&1 | tail -3             # 应该 BUILD SUCCESSFUL
```

### 4.2 第二步：上下文加载

按这个顺序 read（**不要全 read，按需**）：

1. **本文件** — 已读，知道前两刀做了什么
2. 如果做第三刀 A/B/D：
   - 第三刀 spec（待写）→ 你需要先写一份 spec 到 `docs/superpowers/specs/2026-MM-DD-nac-third-slice-design.md`
   - 第三刀 plan（待写）→ `docs/superpowers/plans/2026-MM-DD-nac-third-slice.md`
3. 关键源文件（**只在 plan 引用时再 read**）：
   - `core/nac/src/main/kotlin/cross/pda/nac/NacAutoResponder.kt`（已稳定，仅扩展不改语义）
   - `app/src/main/kotlin/cross/pda/app/nac/NacServerController.kt`（已稳定）
   - `app/src/main/kotlin/cross/pda/app/ui/pages/NacPage.kt`（活跃改动区）
   - `app/src/main/kotlin/cross/pda/app/ui/dialogs/NacModals.kt`（SetRule/SetData/SetAcKey 模板齐全）
   - `core/storage/src/main/kotlin/cross/pda/storage/Schema.kt`（所有表 DDL）
   - `core/storage/src/main/kotlin/cross/pda/storage/PageParam.kt` + `PageParamDao.kt`（持久化层）

### 4.3 第三步：开干工作流

复用前两刀的节奏：

1. **brainstorm**：用 1 段话提议范围 + 一个关键决策点让用户确认
2. **写 spec** → commit `docs(nac): spec for ...`
3. **写 plan** → commit `docs(nac): plan for ...`
4. **派并行 agent** 跑独立 Chunk（A/B/D 三个 chunk 完全独立 → 派 3 个 agent 并行）
5. **TaskCreate** 每个 Chunk 一个 task 跟踪
6. **commit 节奏**：每个 task RED + GREEN 两个 commit（plan §Task X.N step 描述）
7. **完成判据**：`./gradlew test` 全绿

### 4.4 已知陷阱（避免重复踩）

| 陷阱 | 解决 |
|---|---|
| Compose `when (event)` exhaustive 报错 | 加 sealed class variant 时**同步**改 NacPage.kt:217 附近 subscribe 的 `when` |
| `Padding.NONE` 不存在 | 项目用 `Padding.NO_PADDING` |
| `Database.openInMemory + Schema.applyAll` 不存在 | 用 `Database.inMemory()` 一行搞定 |
| `0x88` 字面量超 Byte 范围 | 用 `0x88.toByte()` 显式转 |
| `byteArrayOf(0x00, 0xff)` 同上 | `byteArrayOf(0x00, 0xff.toByte())` |
| Kotest assertion `shouldBe contain(...)` | 应该是 `shouldContain "..."` from `io.kotest.matchers.string.shouldContain` |
| Self-pinned vector 测试 RED → 拷贝 actual 进 expected → GREEN | 第一次跑测试看 `expected:<"TODO_PIN_AFTER_FIRST_RUN"> but was:<"<actual>">`，复制 `<actual>` 替换占位 |
| Agent stream timeout 后没 commit | 主 session 自己接手；timeout 通常发生在 prompt 太长或文件操作 > 8 分钟 |

### 4.5 已知"打开但未做"清单

来自第一刀 + 第二刀 spec 的 §10：

- `criteria` 编码 (RspRuleMapper.kt:50)
- `BitDataType.code 8` 语义复核
- EMV 真测试向量替换 self-pinned vectors
- `Iso8583FieldProfile.bitNames` 字段化（当前从 `BitSpec.name` 派生 OK，但不暴露 batch 接口）
- `Connected` pill 自动派生（当前是事件驱动，但 `onConnectToggle` 还有手动 Click 路径）

---

## 5. 项目里需要的 prompt 模板

### Brainstorming 阶段（用户问"做什么"时）
> "推荐做 X (1-2 句话理由)。范围：列 3-5 个 bullet。一个关键决策需要你定：A vs B。同意 → 我直接写 spec + plan + 派 agent；不同意告诉我。"

### 派 agent 模板（适用于 Chunk-level 实施）
> "你是 TDD 实施 agent。**唯一任务**：完成 plan Chunk X (Task X.1 + X.2 ...)。**只动指定文件**。  
> 工作目录：/Users/fen/Desktop/tmp/pda-cross/  
> Plan 文件：docs/superpowers/plans/...md  
> 范围限定：[文件清单]  
> 不要动：[禁止区]  
> 关键 facts：[现有 API / build cmd / 已知陷阱]  
> 执行节奏：1.写 RED 测试 → 2.跑 → 3.commit RED → 4.写 impl → 5.跑 → 6.commit GREEN  
> 完成判据：[N commits + ./gradlew :module:test 全绿]  
> 报告格式：`[CHUNK-X-DONE] commits + test count + deviations` 或 `[CHUNK-X-BLOCKED] reason`"

---

## 6. 项目"宪法"提醒

- 测试框架：**Kotest StringSpec** + JUnit5 platform，**不**用 JUnit assertions
- 测试 db：`Database.inMemory()`（不是 `openInMemory + Schema.applyAll`）
- 数据库 DAO 模式：`prepareStatement(...).use { ps -> ... rs.next() ... }`，全部 `try-with-resources`
- Padding 枚举：`Padding.NO_PADDING` / `Padding.PKCS7`（**没有** `NONE`）
- 模块 dep：core/nac → core/iso8583, core/storage, core/crypto, core/codec, core/emvtlv（最近新加）
- Compose 颜色 token：`val c = pdaColors()` 然后 `c.surface / c.surface2 / c.ink2 / c.ink3 / c.ink4 / c.accentText / c.accentSoft / c.tagTemplate / c.hairline / c.hairline2 / c.bg / c.bg2`
- Compose 组件：`PdaModal / PdaBtn / PdaBtnSize / PdaBtnVariant / PdaCheckChip / PdaSeg / PdaSegOption / PdaTextArea / PdaPanel / PdaPill / PdaPillKind / PdaTag / EditableCell / TableTh`
- Conventional Commits：`feat(scope):` `fix(scope):` `docs(scope):` `test(scope):` `chore(scope):` `refactor(scope):`

---

## 7. 跨域参考材料（非项目内）

如果新会话需要"逆向逻辑 vs 项目实现"对比，看：

- 主逆向报告：`/Users/fen/Desktop/tmp/nac_page_full_reverse.md`（2640 行，全控件 + 全菜单 + 算法）
- Gap 报告（4 份按域）：
  - `/Users/fen/Desktop/tmp/_nac_gap_recv.md`
  - `/Users/fen/Desktop/tmp/_nac_gap_send.md`
  - `/Users/fen/Desktop/tmp/_nac_gap_conn.md`
  - `/Users/fen/Desktop/tmp/_nac_gap_menu.md`
- 老 PDA 资料：`/Users/fen/Desktop/PDA_V10.0_20251209/`（PDA.exe + pda.decrypted.db + reports）
- 老 PDA 关键 reports：`/Users/fen/Desktop/tmp/PDA_V10_outputs/reports/`（编号 06/12/15/16/17/18/19）

---

## 8. 一句话给新会话

> 项目根 `/Users/fen/Desktop/tmp/pda-cross/`，read `docs/superpowers/handoffs/2026-04-26-nac-handoff.md`，按 §3 推荐做第三刀（A SaveLog + B Recv Ascii/Hex/持久化 + D criteria 编码对齐），按 §4 流程动手。
