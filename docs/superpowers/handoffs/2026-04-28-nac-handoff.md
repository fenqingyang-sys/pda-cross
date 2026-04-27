# Nac Tab 修复工作接力文档（第四刀完成后）

> **For the next session**: 你接手的是 PDA Cross 项目 Nac Tab 修复工作，前四刀已完成。**阅读顺序**：先这份文档 → 必要时 read 之前的 handoff（`2026-04-26-nac-handoff.md` / `2026-04-27-nac-handoff.md`）+ 第四刀 spec/plan。

**项目根**：`/Users/fen/Desktop/tmp/pda-cross/`
**当前 HEAD**：`58577de chore(app): NacPage uses setRecvLengthMode for chip persistence`
**项目状态**：`./gradlew test` 全绿（42 任务）
**修复工作起点**：commit `8c4155c`（最后一个非 Nac 修复 commit）

---

## 1. 已完成总览（四刀，56 个 commits）

### 第一刀（13 commits）— 发送域死按钮复活
见 `2026-04-26-nac-handoff.md` §1

### 第二刀（15 commits）— ARQC/ARPC 链 + Set AcKey 模态
见 `2026-04-26-nac-handoff.md` §1

### 第三刀（19 commits）— SaveLog + Recv Ascii/Hex + 持久化 + criteria 编码对齐
见 `2026-04-27-nac-handoff.md` §1

### 第四刀（9 commits + 2 docs，HEAD `58577de` ahead of `e7ad579`）
- spec：`docs/superpowers/specs/2026-04-27-nac-fourth-slice-design.md`
- plan：`docs/superpowers/plans/2026-04-27-nac-fourth-slice.md`
- 完成项：
  - **α. ARQC oracle cross-check**（2 commits）：`core/nac/test/.../arqc/oracle/ArqcReferenceImpl.kt` 独立 reference 实现（仅依赖 `javax.crypto.Cipher`）→ 改 3 个 ArqcXxxTest 加 oracle 比对，self-pinned hex pin 转为 "tripwire"。Oracle 与项目实现完全一致 → ARQC 算法可信。
  - **β. Set Factor UI 模态**（2 commits）：`SetFactorModal` 加进 `NacModals.kt`（与 SetAcKeyModal 同 file，因为 `EditableCell`/`TableTh` 是 file-private helper）+ NacPage Rsp Data 菜单"Set Factor"入口
  - **θ. NacPageParamDao key 名对齐 BMI**（2 commits）：内部 `Snapshot.recvLengthMode` enum string 不变，DAO 拆 4 个 PDA-原生 boolean key（`BcdLength` / `AsciiLength` / `HexLLVarBits` / `NoLength`）；新 `setRecvLengthMode` helper；NacPage 调用点切换
  - **辅助**：1 个 chore commit 修 `git add -A` 误把 worktree 当 submodule + 加 `.gitignore .claude/`

### 派发方式（关键经验）

**第四刀全部 3 个 agent 都因 cert error 中断**（API 层问题，非项目）。主 session 接手收尾：
- α: agent 留下 `ArqcReferenceImpl.kt`（完整），主 session 拷到 main + 改 3 个 test
- β: agent 0 产出，主 session 完整重做（合到 NacModals.kt 而非独立文件 — 因 file-private helper 限制）
- θ: agent 0 产出，主 session 完整做完

如果 cert error 复现，**直接主 session 做**比反复重派 agent 更高效。

### 累计测试增量
- 第四刀新增 11 测试（α 自动 inline + θ 11 新用例 + β 无单测）
- `./gradlew test` 42 任务全绿

---

## 2. 还没做的功能（第五刀候选）

### α'. **ArqcReferenceImpl 加自洽测试**（P3，可选）
- 第四刀 oracle 没有独立的 `ArqcReferenceImplTest`（仅通过 3 个 ArqcXxxTest 间接测）
- 加 hardcoded test vector 自洽测试（任意小输入，验证 oracle 自身实现正确）
- 工作量：30 min

### θ.2. **持久化剩余 9 个 PDA key**（P1 数据兼容性，handoff 长期债）
- 第四刀 θ 只修了 4 个 length boolean。PDA 真实 page=4 还有 9 个 key 当前未存：
  - `BitName / ClientAuth / CloseAfterSend / CommType / EnableSSL / PluginID / TcpPort / RS232Attr / RS232Port`
- 这些需要：
  - `Snapshot` 加 9 个字段（boolean/string/int 混合）
  - DAO load/save 加 9 个 key 处理
  - NacPage 把对应的 chip / textfield onChange 加 setSingle 持久化（`BitName / ClientAuth / EnableSSL / TcpPort / IdleTime` 已经在 UI 但没存；`PluginID / CommType / RS232Attr / RS232Port` UI 也没暴露）
- 工作量：1 工作 session（拆 chunk：DAO 扩 + NacPage UI wire 各一）

### γ. **`BitDataType.code 8` 已完成**（前一 handoff 错误推荐 — 现已 cancelled）
跳过。

### δ. **`Iso8583FieldProfile.bitNames` batch 接口**（P2）
- 第一刀末尾 TODO；当前从 `BitSpec.name` 派生 OK，但不暴露 batch 拿法
- 工作量：小，1-2 commits

### ε. **`Connected` pill 自动派生统一**（P2）
- 当前事件驱动 + `onConnectToggle` 还有手动 click 路径
- 工作量：小

### ζ. **Set Plugin UI 模态**（P2，与 Plugin SPI 配套）
- 当前 Rsp Data 菜单的 "Set Plugin" 是 placeholder
- 仿 SetFactorModal / SetAcKeyModal 模板做 CRUD 模态
- 但 Plugin SPI 没落地时模态没意义
- 工作量：30 min（如果做空模态）

### η. **HexLLVarBits 子位掩码**（P2，等真实 BMI 数据驱动）
- 第三刀 spec §4.1 注里推迟
- PDA `HexLLVarBits` 当前作为 boolean 用；如果实际是位掩码（多 bit 各代表不同 LL/LLL 行为），需要拆解
- 工作量：未估，先 dump 真实 BMI 看值

### ι. **LLLLVAR/LLLLLVAR BINARY length encoding**（P3，PDA 没用）
- 第三刀 spec §2 范围外
- 工作量：小（仿照 LL/LLL）

### κ. **Plugin SPI**（P2，跨平台 native 复杂）
- PDA 是 Win32 DLL；JVM 重写需重设计契约
- 工作量：未估，独立专题

### λ. **RS232 整链**（P2，需要新 transport）
- 完全空白；JVM 端需 `jSerialComm` / `jssc`
- 工作量：1 整工作 session

### μ. **真实 EMV Book 2 公开向量**（P3）
- 第四刀 α 用独立 oracle cross-check，已经达成"两份独立实现一致"的可信度
- 如果以后获得 EMV Book 2 PDF / 测试卡 vector，可以再用真实公开向量加一层保险
- 不紧迫

---

## 3. 推荐第五刀

**θ.2 + ζ 双连**：

| 项 | 工作量 | 价值 |
|---|---:|---|
| θ.2 持久化剩余 9 个 PDA key | 1 session | 数据兼容性彻底，BMI dump-load 真 round-trip |
| ζ Set Plugin 空模态 | 30 min | 关闭最后一个 placeholder 菜单项；Plugin SPI 来时只填 onSave 即可 |

理由：
- θ.2 是第三刀+第四刀的"债务收尾" — 把第三刀引入的"7 字段简化"扩展到 PDA 完整 19 字段
- ζ 是 UI completeness — 当前 Rsp Data 菜单 "Set Plugin" 是死 placeholder，影响整体观感

**先不做** δ / ε（细枝末节）/ η（等真实数据驱动）/ ι（PDA 没用）

**完全推迟** κ（Plugin SPI）/ λ（RS232）/ μ（公开 vector）

---

## 4. 新窗口启动流程

### 4.1 环境检查
```bash
cd /Users/fen/Desktop/tmp/pda-cross
git status                                # 应该 clean (.claude/ 已 gitignore)
git log --oneline -3                      # 顶部应该是 58577de
./gradlew test 2>&1 | tail -3             # 应该 BUILD SUCCESSFUL，42 任务
```

### 4.2 上下文加载

按这个顺序 read（**不要全 read，按需**）：

1. **本文件** —— 已读
2. 必要时 read：
   - 之前 handoff（前两/三刀历史）
   - 第四刀 spec/plan（如果做 θ.2 要看 NacPageParam 数据结构）
3. 关键源文件（**只在 plan 引用时再 read**）：
   - `core/storage/.../NacPageParam.kt` + `NacPageParamDao.kt`（θ.2 起点）
   - `app/.../ui/pages/NacPage.kt`（state + chip wire）
   - `app/.../ui/dialogs/NacModals.kt`（SetFactorModal 在这里，做 ζ 时仿模板）
   - `pda.decrypted.db` 真实数据：用 `sqlite3 /Users/fen/Desktop/PDA_V10.0_20251209/pda.decrypted.db "SELECT * FROM t_paramitem WHERE page=4 LIMIT 30"` 看真实 row（θ.2 必看）

### 4.3 开干工作流

复用前四刀的节奏：
1. **brainstorm**：1 段话提议范围 + 关键决策点让用户确认
2. **写 spec** → commit
3. **写 plan** → commit
4. **派并行 agent**（如果 cert error 复发，**直接主 session 做**更高效）
5. **TaskCreate** 每个 chunk 一个 task 跟踪
6. **commit 节奏**：RED + GREEN（spec 中允许合并的小 chunk 例外）
7. **完成判据**：`./gradlew test` 全绿

### 4.4 已知陷阱（前四刀踩过的，别重复）

| 陷阱 | 解决 |
|---|---|
| Compose `when (event)` exhaustive 报错 | 加 sealed class variant 时**同步**改 NacPage subscribe 的 `when` |
| `Padding.NONE` 不存在 | 项目用 `Padding.NO_PADDING` |
| `Database.openInMemory + Schema.applyAll` 不存在 | 用 `Database.inMemory()` 一行 |
| `0x88` 字面量超 Byte 范围 | 用 `0x88.toByte()` |
| Kotest `shouldBe contain(...)` 不对 | 用 `shouldContain "..."` from `io.kotest.matchers.string.shouldContain` |
| Self-pinned vector 测试 | 用独立 oracle cross-check（第四刀 α 模式） |
| Agent stream timeout / cert error | 主 session 自己接手；timeout 通常发生在 prompt 太长或文件操作 > 8 分钟 |
| Worktree merge：cherry-pick range `A^..B` 在 zsh 用引号包 | `git cherry-pick '9a21310^..344b938'` |
| **第四刀新增**：`git add -A` 把 `.claude/worktrees/agent-*` 当成 submodule | `.gitignore` 已加 `.claude/`，但仍小心 `git add -A`，优先用具体 path |
| **第四刀新增**：Compose UI dialog 之间的 file-private helper | 跨文件复用要么搬到 components/、要么合并到同文件（SetFactorModal 走了第二条） |
| **第四刀新增**：3 个 agent 全部 cert error 中断 | 主 session 直接接手比重派更快；agent worktree 无产出会自动清理 |
| 常量 `companion object` 容易被 agent 漏写 | 主 session review 时 grep 用了但未定义的常量 |

### 4.5 已知"打开但未做"清单

来自前四刀 spec 的 §10 + 各 handoff §2 累积：
- α' ArqcReferenceImpl 自洽单测（可选）
- θ.2 持久化 9 个 PDA key（**优先**）
- δ `Iso8583FieldProfile.bitNames` 字段化 batch 接口
- ε `Connected` pill 自动派生（手动 click 路径剩下）
- ζ Set Plugin 空模态
- η `HexLLVarBits` 子位掩码（等真实 BMI 数据）
- ι LLLLVAR/LLLLLVAR BINARY length（PDA 没用）

---

## 5. prompt 模板

### Brainstorm（用户问"做什么"）
> "推荐做 X (1-2 句话理由)。范围：列 3-5 个 bullet。一个关键决策需要你定：A vs B。同意 → 我直接写 spec + plan + 派 agent；不同意告诉我。"

### 派 agent（前四刀 battle-tested）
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

**第四刀经验**：cert error 时直接主 session 接手；agent timeout 用 read worktree 状态判断进度然后接手。

---

## 6. 项目"宪法"提醒

- 测试框架：**Kotest StringSpec** + JUnit5 platform
- 测试 db：`Database.inMemory()`
- 数据库 DAO 模式：`prepareStatement(...).use { ps -> ... rs.next() ... }`，全部 `try-with-resources`
- Padding 枚举：`Padding.NO_PADDING` / `Padding.PKCS7`（**没有** `NONE`）
- 模块 dep：core/nac → core/iso8583, core/storage, core/crypto, core/codec, core/emvtlv
- Compose 颜色 token：`val c = pdaColors()` 然后 `c.surface / c.surface2 / c.ink2 / c.ink3 / c.ink4 / c.accentText / c.accentSoft / c.tagTemplate / c.hairline / c.hairline2 / c.bg / c.bg2`
- Compose 组件：`PdaModal / PdaBtn / PdaBtnSize / PdaBtnVariant / PdaCheckChip / PdaSeg / PdaSegOption / PdaTextArea / PdaPanel / PdaPill / PdaPillKind / PdaTag`
- Compose helper（NacModals.kt file-private）：`EditableCell / TableTh` —— 跨文件需要的话合并到 NacModals.kt 或拆到 components/
- Conventional Commits：`feat(scope):` `fix(scope):` `docs(scope):` `test(scope):` `chore(scope):` `refactor(scope):`
- `.gitignore`：`.claude/` 已加（防止 worktree 误入 commit）

---

## 7. 跨域参考材料（非项目内）

- 主逆向报告：`/Users/fen/Desktop/tmp/nac_page_full_reverse.md`
- Gap 报告（4 份按域）：`/Users/fen/Desktop/tmp/_nac_gap_recv.md` / `_nac_gap_send.md` / `_nac_gap_conn.md` / `_nac_gap_menu.md`
- 老 PDA 资料：`/Users/fen/Desktop/PDA_V10.0_20251209/`（PDA.exe + pda.decrypted.db + reports）
- 老 PDA 关键 reports：`/Users/fen/Desktop/tmp/PDA_V10_outputs/reports/`
- **第五刀 θ.2 用**：`sqlite3 /Users/fen/Desktop/PDA_V10.0_20251209/pda.decrypted.db "SELECT name, value FROM t_paramitem WHERE page=4 ORDER BY name"` 看 19 个真实 key + 取值范围

---

## 8. 一句话给新会话

> 项目根 `/Users/fen/Desktop/tmp/pda-cross/`，read `docs/superpowers/handoffs/2026-04-28-nac-handoff.md`，按 §3 推荐做第五刀（θ.2 持久化 9 个 PDA key + ζ Set Plugin 空模态），按 §4 流程动手。
