# Nac Tab 修复工作接力文档（第三刀完成后）

> **For the next session**: 你接手的是 PDA Cross 项目 Nac Tab 修复工作，前三刀已完成。**阅读顺序**：先这份文档 → 必要时 read `2026-04-26-nac-handoff.md`（前两刀总览）+ 第三刀 spec/plan。

**项目根**：`/Users/fen/Desktop/tmp/pda-cross/`
**当前 HEAD**：`5bf3e5a feat(app): NacPage Recv chip 4-mode select + load/save persistence`
**项目状态**：`./gradlew test` 全绿（42 任务）
**修复工作起点**：commit `8c4155c`（最后一个非 Nac 修复 commit）

---

## 1. 已完成总览（三刀，47 个 commits）

### 第一刀：发送域死按钮复活（`22ec384`..`40ad36f`，13 个 commits）
- spec：`docs/superpowers/specs/2026-04-26-nac-send-domain-revival-design.md`
- plan：`docs/superpowers/plans/2026-04-26-nac-send-domain-revival.md`
- 见 `docs/superpowers/handoffs/2026-04-26-nac-handoff.md` §1

### 第二刀：ARQC/ARPC 链 + Set AcKey 模态（`f5af833`..`386b703`，15 个 commits）
- spec：`docs/superpowers/specs/2026-04-26-nac-arqc-chain-design.md`
- plan：`docs/superpowers/plans/2026-04-26-nac-arqc-chain.md`
- 见 `docs/superpowers/handoffs/2026-04-26-nac-handoff.md` §1

### 第三刀：SaveLog + Recv Ascii/Hex + 持久化 + criteria 编码对齐（`d1b9d8f`..`5bf3e5a`，19 个 commits）
- spec：`docs/superpowers/specs/2026-04-26-nac-third-slice-design.md`
- plan：`docs/superpowers/plans/2026-04-26-nac-third-slice.md`
- 完成项：
  - **A. SaveLog**（4 commits）：`core/nac/log/NacLogger.kt`（二进制 append: 方向 + 时戳 + payload + LF）+ `NacServerController.Config.saveLog` + `~/.pda-cross/logs/nac_<sysparam-name>.log`
  - **B. Recv Ascii/Hex + 持久化**（8 commits）：`LengthFormat.BINARY` + `Iso8583Unpacker/Packer` LL/LLL BINARY length encoding + `FrameCodec` BINARY 编解 + `NacPageParamDao`（page=4，7 字段 Snapshot：`recvLengthMode/infoHeader/delaySeconds/idleSeconds/saveLog/usePlugin/enableArqc`）+ `NacPage` `RecvLengthMode` 4 段单选 enum + `LaunchedEffect(profileId)` load + per-control `setSingle` write
  - **D. criteria 编码对齐**（5 commits）：`Criteria` enum NORMAL `0→-1`、EXTRABIT `2→0`、BITMAP `1` 不变；`RspRuleMapper` 对齐；`NacAutoResponderTest` 硬编码 → `Criteria.BITMAP.code`
- 派发方式：3 个并行 agent + worktree 隔离 + cherry-pick 合并；A/D 的 GREEN 末尾 stream timeout 由主 session 接手收尾

### 累计测试增量
- 第三刀新增 ~26 测试（D 11 + A 7 + B 8）
- 主要覆盖：NacLogger 行为、NacServerController saveLog 集成、Iso8583 BINARY length、NacPageParamDao roundtrip、Criteria.of() 边界、RspRuleMapper 双向

---

## 2. 还没做的功能（第四刀候选）

合并前两刀 handoff §2 残留 + 第三刀派生的新条目：

### α. **EMV 公开向量替换 self-pinned ARQC 向量**（P1，独立专题）
- 第二刀 `core/nac/test/arqc/UdkDeriver/ArqcVerifier/ArpcGenerator/Bit55MutatorTest` 用 self-pinned 向量（"先跑一次拷贝 actual 进 expected"）
- 替换为 EMV Book 2 §6.4.2（UDK 派生）+ §8.1.1（ARQC）+ §8.2.1 Method 1（ARPC）公开向量
- 工作量：1 工作 session（找官方向量 + 一次性替换 + 跑测）
- 影响文件：4 个 ArqcXxxTest

### β. **Set Factor UI 模态**（P0 if 有人调，P2 实操）
- DAO 已就位（第二刀 `ArqcFactorDao` + `DefArqcFactorDao`）
- 仿 `SetAcKeyModal` 模板，4 列：item / value / type / KCV-skip
- 工作量：2-3 commits，30 min
- 影响文件：`NacModals.kt` + `NacPage.kt`

### γ. **`BitDataType.code 8` 语义复核**（P1，关闭 TODO）
- 项目 `BitDataType.INCREASE = 8`（数据上 1754 行 = INCREASE 行）
- 逆向报告 §6.3 推断 8 = MTI Gen
- 推荐：保持现状（数据已说明），加单元测试覆盖 Bit 0 走 INCREASE 路径，关闭 TODO
- 工作量：1-2 commits，30 min

### δ. **`Iso8583FieldProfile.bitNames` batch 接口**（P2）
- 第一刀末尾 TODO，当前从 `BitSpec.name` 派生 OK，但不暴露 batch 拿法
- 工作量：小

### ε. **`Connected` pill 自动派生统一**（P2）
- 当前事件驱动 + `onConnectToggle` 还有手动 click 路径
- 工作量：小

### ζ. **Set Plugin UI 模态**（P2）
- 与 Plugin SPI 配套（无 SPI 时模态没意义）
- 推迟到 SPI 落地之后

### η. **HexLLVarBits 子位掩码**（第三刀 spec §4.1 注里推迟的）
- 当前 `RecvLengthMode.HEX` = 1 字节 LL；老 PDA 还有 `HexLLVarBits` 多 bit 子选项
- 工作量：未估，需要先确认 PDA `BMI.dmp` 真实写的是不是 4 个 boolean key 还是合并 mode

### θ. **`t_paramitem` BMI.dmp 真实 key 名核对**（P1 数据兼容性）
- 第三刀 `NacPageParamDao` 用了 7 个英文 key（`BcdLength` 改成 `RecvLengthMode` 等）
- 实际 `BMI.dmp` 写的 key 名可能不一样；导入时需对齐
- 工作量：dump 一份真 BMI 看 key → 调整 NacPageParamDao 常量 → 加一份 dump-load roundtrip 测试

### ι. **LLLLVAR/LLLLLVAR BINARY length encoding**（P3，PDA 没用）
- 第三刀 spec §2 范围外
- 工作量：小（仿照 LL/LLL）

### κ. **Plugin SPI**（P2，跨平台 native 复杂）
- PDA 是 Win32 DLL；JVM 重写需重设计契约
- 工作量：未估，独立专题

### λ. **RS232 整链**（P2，需要新 transport）
- 完全空白；JVM 端需 `jSerialComm` / `jssc`
- 工作量：1 整工作 session

---

## 3. 推荐第四刀

**α + γ + θ "数据正确性三连"**（顺手把还没收的 P1 收掉）：

| 项 | 工作量 | 价值 |
|---|---:|---|
| α EMV 公开向量替换 ARQC self-pinned | 1 工作 session | 让 ARQC 算法可信（非自我一致） |
| γ BitDataType.code 8 单测 + 关 TODO | 30 min | 关一个老 TODO；防止误改 |
| θ t_paramitem 真 BMI key 核对 | 30-60 min | 数据兼容性，让 dump-load roundtrip 真的能 round-trip |

理由：
- α 是最重要的剩下项 —— ARQC 算法不验真实向量等于"功能完成但没法证明对"
- γ 顺手关 TODO，避免下次 grep 触发误改
- θ 是第三刀派生的新债务，趁热修

**先不做** β（Set Factor UI，手填的人不多）和 δ/ε（细枝末节）。

**完全推迟** ζ（Set Plugin）/ η（HexLLVarBits）/ ι（LLLLVAR BINARY）/ κ（Plugin SPI）/ λ（RS232）。

---

## 4. 新窗口启动流程

### 4.1 环境检查
```bash
cd /Users/fen/Desktop/tmp/pda-cross
git status                                # 应该 clean (除了 .claude/)
git log --oneline -3                      # 顶部应该是 5bf3e5a
./gradlew test 2>&1 | tail -3             # 应该 BUILD SUCCESSFUL，42 任务
```

### 4.2 上下文加载

按这个顺序 read（**不要全 read，按需**）：

1. **本文件** —— 已读，知道前三刀做了什么 + 候选 + 推荐
2. 必要时 read：
   - `docs/superpowers/handoffs/2026-04-26-nac-handoff.md`（前两刀完整接力）
   - 第二刀 spec/plan（如果做 α 要看 ARQC 测试结构）
   - 第三刀 spec/plan（如果做 θ 要看 NacPageParamDao 设计）
3. 关键源文件（**只在 plan 引用时再 read**）：
   - 三刀里所有改过的文件都已稳定，做下一刀时按需 read
   - `core/nac/arqc/*Test.kt`（α 目标）
   - `core/nac/generation/BitDataType.kt`（γ 目标）
   - `core/storage/NacPageParamDao.kt`（θ 起点）
   - `BMI.dmp` 在 `/Users/fen/Desktop/PDA_V10.0_20251209/`（θ 数据来源）

### 4.3 开干工作流

复用前三刀的节奏：
1. **brainstorm**：1 段话提议范围 + 关键决策点让用户确认
2. **写 spec** → commit `docs(nac): spec for ...`
3. **写 plan** → commit `docs(nac): plan for ...`
4. **派并行 agent** —— 第四刀 α/γ/θ 三个独立 → 派 3 个并行 agent
5. **TaskCreate** 每个 chunk 一个 task 跟踪
6. **commit 节奏**：每个 task RED + GREEN 两个 commit
7. **完成判据**：`./gradlew test` 全绿 + 主 session cherry-pick 合并

### 4.4 已知陷阱（前三刀踩过的，别重复）

| 陷阱 | 解决 |
|---|---|
| Compose `when (event)` exhaustive 报错 | 加 sealed class variant 时**同步**改 NacPage.kt subscribe 的 `when` |
| `Padding.NONE` 不存在 | 项目用 `Padding.NO_PADDING` |
| `Database.openInMemory + Schema.applyAll` 不存在 | 用 `Database.inMemory()` 一行 |
| `0x88` 字面量超 Byte 范围 | 用 `0x88.toByte()` 显式转 |
| `byteArrayOf(0x00, 0xff)` 同上 | `byteArrayOf(0x00, 0xff.toByte())` |
| Kotest `shouldBe contain(...)` 不对 | 应该是 `shouldContain "..."` from `io.kotest.matchers.string.shouldContain` |
| Self-pinned vector 测试 RED → 拷贝 actual 进 expected → GREEN | 第三刀 spec 明确说要替换为 EMV 公开向量；**新代码不要再产生 self-pinned 向量** |
| Agent stream timeout 后没 commit | 主 session 自己接手；timeout 通常发生在 prompt 太长或文件操作 > 8 分钟 |
| Worktree merge：cherry-pick range `A^..B` 在 zsh 用引号包 | `git cherry-pick '9a21310^..344b938'` |
| **第三刀新增**：3 个并行 agent 都改 `NacServerControllerTest.kt` 时不同区域不冲突 | 在 plan 里写明"chunk X 改这几行，chunk Y 改那几行"，cherry-pick 时 git auto-merge 帮忙 |
| **第三刀新增**：常量 `companion object` 容易被 agent 漏写 | 主 session review 时 grep 用了但未定义的常量 |
| **第三刀新增**：subscribe lambda 闭包要保留 unsubscribe handle | 不然 start/stop 循环会累积 stale listeners |

### 4.5 已知"打开但未做"清单（更新版）

来自前三刀 spec 的 §10 + 第三刀新留：
- α EMV 真测试向量替换 self-pinned vectors（**优先**）
- γ `BitDataType.code 8` 语义复核
- δ `Iso8583FieldProfile.bitNames` 字段化 batch 接口
- ε `Connected` pill 自动派生（手动 click 路径仍存）
- η `HexLLVarBits` 子位掩码（第三刀范围外）
- θ `t_paramitem` 真 BMI key 名核对（**第三刀新留**）
- ι LLLLVAR/LLLLLVAR BINARY length（第三刀范围外）

---

## 5. 项目里需要的 prompt 模板

### Brainstorming 阶段（用户问"做什么"时）
> "推荐做 X (1-2 句话理由)。范围：列 3-5 个 bullet。一个关键决策需要你定：A vs B。同意 → 我直接写 spec + plan + 派 agent；不同意告诉我。"

### 派 agent 模板（第三刀已 battle-tested）
> "你是 TDD 实施 agent。**唯一任务**：完成 plan Chunk X (Task X.1 + X.2 ...)。**只动指定文件**。
> 工作目录：/Users/fen/Desktop/tmp/pda-cross/
> Spec/Plan：[路径]
> 范围限定：[文件清单]
> 不要动：[禁止区]
> 关键 facts：[现有 API / build cmd / 已知陷阱 / **常量必须定义在 companion object**]
> 执行节奏：1.写 RED 测试 → 2.跑 → 3.commit RED → 4.写 impl → 5.跑 → 6.commit GREEN
> 完成判据：[N commits + ./gradlew :module:test 全绿]
> 报告格式：`[CHUNK-X-DONE] commits + test count + deviations` 或 `[CHUNK-X-BLOCKED] reason`"

派发用 Agent tool with `isolation: "worktree"` + `run_in_background: true`，并行所有独立 chunk。

---

## 6. 项目"宪法"提醒

- 测试框架：**Kotest StringSpec** + JUnit5 platform，**不**用 JUnit assertions
- 测试 db：`Database.inMemory()`（不是 `openInMemory + Schema.applyAll`）
- 数据库 DAO 模式：`prepareStatement(...).use { ps -> ... rs.next() ... }`，全部 `try-with-resources`
- Padding 枚举：`Padding.NO_PADDING` / `Padding.PKCS7`（**没有** `NONE`）
- 模块 dep：core/nac → core/iso8583, core/storage, core/crypto, core/codec, core/emvtlv
- Compose 颜色 token：`val c = pdaColors()` 然后 `c.surface / c.surface2 / c.ink2 / c.ink3 / c.ink4 / c.accentText / c.accentSoft / c.tagTemplate / c.hairline / c.hairline2 / c.bg / c.bg2`
- Compose 组件：`PdaModal / PdaBtn / PdaBtnSize / PdaBtnVariant / PdaCheckChip / PdaSeg / PdaSegOption / PdaTextArea / PdaPanel / PdaPill / PdaPillKind / PdaTag / EditableCell / TableTh`
- Conventional Commits：`feat(scope):` `fix(scope):` `docs(scope):` `test(scope):` `chore(scope):` `refactor(scope):`

---

## 7. 跨域参考材料（非项目内）

- 主逆向报告：`/Users/fen/Desktop/tmp/nac_page_full_reverse.md`（2640 行）
- Gap 报告（4 份按域）：`/Users/fen/Desktop/tmp/_nac_gap_recv.md` / `_nac_gap_send.md` / `_nac_gap_conn.md` / `_nac_gap_menu.md`
- 老 PDA 资料：`/Users/fen/Desktop/PDA_V10.0_20251209/`（PDA.exe + pda.decrypted.db + reports）
- 老 PDA 关键 reports：`/Users/fen/Desktop/tmp/PDA_V10_outputs/reports/`（编号 06/12/15/16/17/18/19）
- **第四刀 α 用**：EMV Book 2 §6.4.2 / §8.1.1 / §8.2.1（公开向量来源）
- **第四刀 θ 用**：`/Users/fen/Desktop/PDA_V10.0_20251209/pda.decrypted.db` 里 `t_paramitem` page=4 的真实 row（`SELECT * FROM t_paramitem WHERE page=4 AND paramid=BMI_ID`）

---

## 8. 一句话给新会话

> 项目根 `/Users/fen/Desktop/tmp/pda-cross/`，read `docs/superpowers/handoffs/2026-04-27-nac-handoff.md`，按 §3 推荐做第四刀（α EMV 公开向量 + γ BitDataType.code 8 + θ t_paramitem BMI key 核对），按 §4 流程动手。
