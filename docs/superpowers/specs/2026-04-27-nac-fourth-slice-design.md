# Nac 第四刀：ARQC oracle cross-check + Set Factor 模态 + t_paramitem key 对齐 BMI

**日期**：2026-04-27
**范围**：α 用独立 oracle 验证 ARQC self-pinned 向量 + β Set Factor UI 模态 + θ NacPageParamDao key 名对齐 PDA `BMI.dmp`
**前置**：第三刀已完成（commit `e7ad579`）；handoff `docs/superpowers/handoffs/2026-04-27-nac-handoff.md`；调研结果：
- BitDataType code 8 复核（原 γ）已在第二刀做完，本刀**跳过**
- PDA `pda.decrypted.db` page=4 真实 19 keys：`AsciiLength / BcdLength / BitName / ClientAuth / CloseAfterSend / CommType / DelayTime / EnableARQC / EnableSSL / HexLLVarBits / IdleTime / InfoHeader / NoLength / PluginID / RS232Attr / RS232Port / SaveLog / TcpPort / UsePlugin`
- α 没有 EMV Book 2 PDF，改用"独立第二实现 oracle"路径

---

## 1. 目标

按用户偏好（[CLAUDE.md] coding-style.md 显式错误处理 + 系统边界验证）补齐三个独立缺口：

1. **α. ARQC oracle cross-check**：第二刀的 3 个加密向量（UDK / ARQC / ARPC self-pinned）配独立第二实现交叉验证，把"先跑一次拷贝 actual 进 expected"的 self-pinned 改成"两个独立 oracle 一致 → 可信"。
2. **β. Set Factor UI 模态**：仿第二刀 `SetAcKeyModal` 模板做 `t_arqc_factor` CRUD 模态；Rsp Data 菜单加"Set Factor"入口。
3. **θ. NacPageParamDao key 名对齐 BMI.dmp**：内部 `Snapshot.recvLengthMode` enum 保留（UI 友好），但 DAO 层 load/save 拆成 4 个 PDA-原生 boolean key（`BcdLength / AsciiLength / HexLLVarBits / NoLength`），保证导入/导出 BMI.dmp 时 row 完全对齐。

三个 chunk 互相独立 → 派 3 个并行 agent。

## 2. 范围内 vs 范围外

**范围内**：
- 新 `core/nac/src/test/kotlin/cross/pda/nac/arqc/ArqcOracleTest.kt` 或扩充既有 3 个 ArqcXxxTest：用独立 reference 实现（spec §3.4）跑同输入，断言两路输出一致 → 删 self-pinned `shouldBe "8…"` 那条 TODO，改成 `expected == oracle.derive(...)` 的形式
- 新 `app/src/main/kotlin/cross/pda/app/ui/dialogs/SetFactorModal.kt`（独立文件，不放进既有 `NacModals.kt` —— 第二刀 NacModals.kt 已 1k+ 行）
- 改 `app/src/main/kotlin/cross/pda/app/ui/pages/NacPage.kt`：Rsp Data 下拉菜单加 "Set Factor" 项（与现有 "Set AcKey" 同位）
- 改 `core/storage/src/main/kotlin/cross/pda/storage/NacPageParam.kt`：删 `RECV_LENGTH_MODE` 单 key、加 4 个 boolean key（`BcdLength / AsciiLength / HexLLVarBits / NoLength`）
- 改 `core/storage/src/main/kotlin/cross/pda/storage/NacPageParamDao.kt`：load() 读 4 个 boolean，按优先级还原成 enum mode 字符串；save() 写 4 个 boolean（exactly-one-true 不变量）；setSingle 路径加帮助函数 `setRecvLengthMode(paramId, mode)`
- 改 `core/storage/src/test/kotlin/cross/pda/storage/NacPageParamDaoTest.kt`：roundtrip 测试改成存 4 个 boolean → 读出 mode；加 "all-zero defaults to BCD" 容错用例
- 改 `app/src/main/kotlin/cross/pda/app/ui/pages/NacPage.kt`：用新 `setRecvLengthMode` helper 替换原 `setSingle("RecvLengthMode", ...)`

**范围外（推迟）**：
- 9 个其他 PDA key（`BitName / ClientAuth / CloseAfterSend / CommType / EnableSSL / PluginID / TcpPort / RS232Attr / RS232Port`）—— θ 仅修第三刀错配；这 9 个 key 留第五刀
- ArqcFactor 模态的"导入 default 模板"（DefArqcFactorDao 已就位但当前没 wire）—— β 只做 CRUD
- Bit55MutatorTest 不需要 cross-check（不是密码学，TLV 重组测试已稳定）
- BMI.dmp 实际数据迁移脚本（key 名变更后，老数据"消失"，但既有 dump-load 路径会重新写入新 key，无需迁移代码）

## 3. Chunk α：ARQC oracle cross-check

### 3.1 现状

| 测试文件 | self-pinned vector | Input |
|---|---|---|
| `UdkDeriverTest.kt:18` | UDK = `80A89A585BBF65C2F12814BE578EAAE1` | MDK + PAN + PSN |
| `ArqcVerifierTest.kt:38` | ARQC = `04F8D757AE08AA80` | UDK + Bit55 (CDOL1 tags) |
| `ArpcGeneratorTest.kt:21` | ARPC = `6E465CFBE1819A72` | UDK + ARQC + ARC |

每个都有 `// Self-pinned vector. TODO: replace with EMV Book 2 Annex A2 published vector once available.` 注释。

### 3.2 做法

写一个独立 Kotlin reference 实现 `ArqcReferenceImpl`（**只用 JCE 标准 API**，不依赖项目 `core/nac/arqc/*`），放进 `core/nac/src/test/.../arqc/oracle/`：

```kotlin
package cross.pda.nac.arqc.oracle

/**
 * Independent reference implementation of Visa CVN10 (Method A) UDK
 * derivation, ARQC computation (X9.19 Retail MAC over EMV Book 2 §8.1.1
 * CDOL1 byte stream) and ARPC generation (Method 1, EMV Book 2 §8.2.1).
 *
 * Used **only** in tests as a second oracle to cross-check the
 * production [cross.pda.nac.arqc] package. Two independent
 * implementations producing the same output gives the same confidence
 * as a published vector — see project handoff (§4.2 fourth slice α).
 *
 * Built on `javax.crypto.Cipher` ("DESede/ECB/NoPadding") and Kotlin
 * stdlib so the dependency surface is intentionally disjoint from the
 * production code's `cross.pda.crypto.{Tdes, RetailMac}` helpers.
 */
object ArqcReferenceImpl {
    fun deriveUdk(mdk: ByteArray, pan: String, psn: String): ByteArray
    fun computeArqc(udk: ByteArray, cdol1Bytes: ByteArray): ByteArray
    fun generateArpcMethod1(udk: ByteArray, arqc: ByteArray, arc: ByteArray): ByteArray
}
```

**关键不同点**（确保是独立实现，不只是同一代码换皮）：
1. **不引用** `cross.pda.crypto.Tdes` / `RetailMac` 任何 helper —— 直接用 `javax.crypto.Cipher.getInstance("DESede/ECB/NoPadding")`
2. **不引用** `cross.pda.nac.arqc.UdkDeriver / ArqcVerifier / ArpcGenerator`
3. CDOL1 字节拼接：项目用 TLV node 列表迭代；oracle 用 EMV §8.1.1 标签数组 hardcode 顺序 + raw byte 拼接（不走 TLV parser）

### 3.3 测试改动

每个 self-pinned `shouldBe "..."` 替换为 oracle 比对 + 保留原 hardcoded vector 作 "regression tripwire"：

```kotlin
"compute is stable (cross-checked against ArqcReferenceImpl)" {
    val nodes = TlvParser.parse(Hex.decode(bit55Hex))
    val arqc = ArqcVerifier.compute(udk, nodes)

    // Cross-check: independent reference implementation produces same bytes.
    val cdol1Bytes = oracleCdol1Concat(bit55Hex)        // helper in test
    val oracleArqc = ArqcReferenceImpl.computeArqc(udk, cdol1Bytes)
    arqc.contentEquals(oracleArqc) shouldBe true

    // Regression tripwire: also pin the actual hex so an inadvertent
    // change to *both* implementations gets caught (low likelihood but
    // cheap to enforce).
    Hex.encode(arqc, uppercase = true) shouldBe "04F8D757AE08AA80"
}
```

注意：保留 hex pin 是 "tripwire" 不是 "oracle"。注释说明清楚。

### 3.4 Oracle 实现要点（spec 不写代码细节，由 agent 实现）

#### UDK (Visa CVN10 / Method A)
```
Y = last_8_digits(PAN || PSN)            -- 取 PAN+PSN 的最后 16 位 ASCII 数字
                                            (PSN 不足 2 位前补 0；PAN 不够 14 位前补 0)
Y_left  = bcd_pack(Y[0..14])              -- 8 字节 BCD
Y_right = bcd_pack(Y[0..14]) XOR 0xFFFFFFFFFFFFFFFF
UDK_left  = Tdes_ECB_encrypt(MDK_16B, Y_left)     -- 8B
UDK_right = Tdes_ECB_encrypt(MDK_16B, Y_right)    -- 8B
UDK = UDK_left || UDK_right
```

#### ARQC (X9.19 Retail MAC)
```
data = (9F02 || 9F03 || 9F1A || 95 || 5F2A || 9A || 9C || 9F37 || 82 || 9F36 || (9F10 if present))
data_padded = ISO9797_method2(data)       -- 0x80 + 0x00 * (8 - n%8 - 1)
H_0 = 0
for each 8B block in data_padded:
    H_i = Tdes_ECB_encrypt(UDK_left, H_{i-1} XOR block)  -- single DES with K1 only
ARQC = Tdes_ECB_encrypt(UDK_right, Tdes_ECB_decrypt(UDK_left, H_n))   -- TDES on last block
```

#### ARPC (Method 1)
```
ARPC_input = ARQC XOR pad8(ARC)          -- ARC 转 ASCII bytes 后右补 0x00 到 8B
ARPC = Tdes_ECB_encrypt(UDK_16B, ARPC_input)
```

参考来源：EMV Book 2 §6.4.2 (UDK), §8.1.1 (ARQC), §8.2.1 (ARPC)，公开规范但不依赖具体页码引用。

## 4. Chunk β：Set Factor UI 模态

### 4.1 数据模型

复用既有 `core/storage/.../ArqcFactor.kt` + `ArqcFactorDao.kt`（第二刀引入）。模态行 = `ArqcFactor` 一行 = `(item, value, type)`。

每行字段：
| 列 | 编辑 | 校验 |
|---|---|---|
| Item | string | 非空，唯一（key 主键） |
| Value | string | 任意（依 item 语义） |
| Type | int | 0..3 dropdown（待确认实际枚举；如未知用 free-form int input） |
| - | - | Add / Update / Delete |

### 4.2 UI 入口

NacPage.kt 的 Rsp Data 菜单（`rspMenuOpen`）当前已有：Set Rule / Set Data / Set AcKey / (待加 Set Factor)。在 `Set AcKey` 之后加一项 "Set Factor"。

### 4.3 模态文件

新建 `app/src/main/kotlin/cross/pda/app/ui/dialogs/SetFactorModal.kt`。仿 `NacModals.kt` 中 `SetAcKeyModal` 模板：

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

`NacPage.kt` 加：
- `var setFactorOpen by remember { mutableStateOf(false) }`
- `var arqcFactorsVersion by remember { mutableStateOf(0) }`
- `val arqcFactors: SnapshotStateList<ArqcFactor> = remember(profileId, arqcFactorsVersion) { ... services.arqcFactorDao.listForParam(...) ... }`
- 菜单加项 + 模态调用

### 4.4 onSave 持久化

按 `SetAcKeyModal` 既有模式：onSave 时 deleteAllForParam + 全部重 upsert。这会丢失"未列出"的 type 行，但 PDA 行为如此（Set Factor 是全量编辑面板）。

## 5. Chunk θ：NacPageParamDao key 对齐 BMI

### 5.1 内部模型不变

`Snapshot.recvLengthMode: String`（"BCD" / "ASCII" / "HEX" / "NONE"）保持不变 —— UI 拿到的是 enum mode，不需要看到 4 个 boolean。

### 5.2 DAO 层映射

```
BmiKey -> Snapshot.recvLengthMode

BcdLength=1 ∧ others=0     -> "BCD"
AsciiLength=1 ∧ others=0   -> "ASCII"
HexLLVarBits=1 ∧ others=0  -> "HEX"
NoLength=1 ∧ others=0      -> "NONE"
all=0                       -> "BCD" (default fallback, 与 PDA "未设置" 等价)
multiple=1                  -> 取第一个 hit (ascending key order: ASCII < BCD < HexLLVarBits < NoLength)
                              并在主 session 用 verbose log 警告（生产环境不会有，导入异常 BMI 才会触发）
```

### 5.3 NacPageParam.Key 改动

```kotlin
object Key {
    // 4 个 boolean key 直接对应 BMI.dmp 的真实 column
    const val BCD_LENGTH = "BcdLength"
    const val ASCII_LENGTH = "AsciiLength"
    const val HEX_LLVAR_BITS = "HexLLVarBits"
    const val NO_LENGTH = "NoLength"
    // 其余 6 个不变
    const val INFO_HEADER = "InfoHeader"
    const val DELAY_TIME = "DelayTime"
    const val IDLE_TIME = "IdleTime"
    const val SAVE_LOG = "SaveLog"
    const val USE_PLUGIN = "UsePlugin"
    const val ENABLE_ARQC = "EnableARQC"
}
```

删 `RECV_LENGTH_MODE` 常量。

### 5.4 NacPageParamDao.load 改动

```kotlin
fun load(paramId: Int): NacPageParam.Snapshot {
    val defaults = NacPageParam.Snapshot()
    val mode = decodeRecvLengthMode(
        bcd = readBool(paramId, NacPageParam.Key.BCD_LENGTH) ?: false,
        ascii = readBool(paramId, NacPageParam.Key.ASCII_LENGTH) ?: false,
        hex = readBool(paramId, NacPageParam.Key.HEX_LLVAR_BITS) ?: false,
        noLen = readBool(paramId, NacPageParam.Key.NO_LENGTH) ?: false,
    )
    return NacPageParam.Snapshot(
        recvLengthMode = mode,
        ...
    )
}
```

### 5.5 NacPageParamDao.save 改动

```kotlin
fun save(paramId: Int, snap: NacPageParam.Snapshot) {
    database.withTransaction {
        val (bcd, ascii, hex, none) = encodeRecvLengthMode(snap.recvLengthMode)
        putBool(paramId, NacPageParam.Key.BCD_LENGTH, bcd)
        putBool(paramId, NacPageParam.Key.ASCII_LENGTH, ascii)
        putBool(paramId, NacPageParam.Key.HEX_LLVAR_BITS, hex)
        putBool(paramId, NacPageParam.Key.NO_LENGTH, none)
        ...
    }
}
```

### 5.6 NacPage.kt 改动

替换原来 `services.nacPageParamDao.setSingle(it, "RecvLengthMode", recvLengthMode.name)` 为新 helper：

```kotlin
fun setRecvLengthMode(paramId: Int, mode: String) {
    database.withTransaction {
        // exactly-one-true invariant
        putBool(paramId, NacPageParam.Key.BCD_LENGTH, mode == "BCD")
        putBool(paramId, NacPageParam.Key.ASCII_LENGTH, mode == "ASCII")
        putBool(paramId, NacPageParam.Key.HEX_LLVAR_BITS, mode == "HEX")
        putBool(paramId, NacPageParam.Key.NO_LENGTH, mode == "NONE")
    }
}
```

## 6. 测试策略

| Chunk | Module | 关键测试 |
|---|---|---|
| α | `core/nac/test/.../arqc/UdkDeriverTest` | "compute is stable (cross-checked against ArqcReferenceImpl)" + tripwire hex pin |
| α | `core/nac/test/.../arqc/ArqcVerifierTest` | 同上 |
| α | `core/nac/test/.../arqc/ArpcGeneratorTest` | 同上 |
| α | `core/nac/test/.../arqc/oracle/ArqcReferenceImplTest`（**可选**） | 三个独立 helper 自洽：deriveUdk + computeArqc + generateArpcMethod1 用一组小输入 hardcode 期望 |
| β | `app/test/.../ui/dialogs/SetFactorModalTest`（**可选** Compose UI 测试，跳过） | — |
| β | `app/test/.../nac/NacServerControllerTest` 不动 | — |
| θ | `core/storage/test/.../NacPageParamDaoTest` | "load all-zero booleans defaults to BCD" |
| θ | `core/storage/test/.../NacPageParamDaoTest` | "save BCD mode writes BcdLength=1, others=0" |
| θ | `core/storage/test/.../NacPageParamDaoTest` | "save HEX mode writes HexLLVarBits=1, others=0" |
| θ | `core/storage/test/.../NacPageParamDaoTest` | "load HexLLVarBits=1 returns mode HEX" |
| θ | `core/storage/test/.../NacPageParamDaoTest` | "multiple=1 falls back to ascending priority hit" |
| θ | `core/storage/test/.../NacPageParamDaoTest` | "roundtrip BCD / ASCII / HEX / NONE" |

α 不引入新单测文件（除 `ArqcReferenceImplTest` 可选自洽测试）；改的是既有 3 个 ArqcXxxTest 内的 vector pin 改成 cross-check。

## 7. 文件清单

```
core/nac/src/test/kotlin/cross/pda/nac/arqc/oracle/ArqcReferenceImpl.kt        [新]
core/nac/src/test/kotlin/cross/pda/nac/arqc/oracle/ArqcReferenceImplTest.kt    [新, 可选]
core/nac/src/test/kotlin/cross/pda/nac/arqc/UdkDeriverTest.kt                  [改]
core/nac/src/test/kotlin/cross/pda/nac/arqc/ArqcVerifierTest.kt                [改]
core/nac/src/test/kotlin/cross/pda/nac/arqc/ArpcGeneratorTest.kt               [改]

app/src/main/kotlin/cross/pda/app/ui/dialogs/SetFactorModal.kt                 [新]
app/src/main/kotlin/cross/pda/app/ui/pages/NacPage.kt                          [改: 菜单入口 + state + setRecvLengthMode 调用]

core/storage/src/main/kotlin/cross/pda/storage/NacPageParam.kt                 [改: Key 替换]
core/storage/src/main/kotlin/cross/pda/storage/NacPageParamDao.kt              [改: load/save 4 boolean + setRecvLengthMode helper]
core/storage/src/test/kotlin/cross/pda/storage/NacPageParamDaoTest.kt          [改: 测试 4 boolean 模式]
```

预计 3 新文件 + 7 改文件 + ~10 新测试。

## 8. 风险

- **α "tripwire" hex pin 与 oracle 输出不一致**：oracle 实现要等价；如果发现 hex pin 与 oracle 输出不等，**优先信 oracle**（因为是独立实现），把 hex pin 替换为 oracle 输出，commit 注明 "tripwire updated after cross-check found prior pin had drifted"
- **α oracle 必须真独立**：直接用 JCE Cipher 不引用项目 crypto helpers；agent 自查"oracle 文件 import 不能含 `cross.pda.crypto` 或 `cross.pda.nac.arqc`（除测试 SUT 外）"
- **β 全量 deleteAll-then-upsert 丢未列出 type 的行**：与 SetAcKeyModal 行为一致；没列出的 type 视为"被删"；接受
- **θ exactly-one-true 不变量**：导入异常 BMI（多个 Length=1）时降级到优先级 fallback；用一行注释说明，不抛
- **θ NacPage 调用点**：现存 `setSingle("RecvLengthMode", ...)` 是第三刀写法；要 grep 全项目把所有调用点改完，避免漏改导致 compile 通过但写错 key
- **回滚**：每 chunk 独立 commit；任意 chunk revert 不影响其他

## 9. 后续刀（候选第五刀）

- 把 PDA 真实剩余 9 个 key（`BitName / ClientAuth / CloseAfterSend / CommType / EnableSSL / PluginID / TcpPort / RS232Attr / RS232Port`）也存到 NacPageParamDao
- δ `Iso8583FieldProfile.bitNames` batch 接口
- ε `Connected` pill 自动派生（手动 click 路径剩下）
- ζ Set Plugin UI 模态（与 Plugin SPI 配套，可独立先做空模态）
- η HexLLVarBits 子位掩码（如果 PDA 真实数据需要）
- ι LLLLVAR/LLLLLVAR BINARY length encoding
- κ Plugin SPI（独立专题）
- λ RS232 整链（独立专题）
