# Nac 第二刀：ARQC/ARPC 链 + Set AcKey 模态

**日期**：2026-04-26  
**范围**：Nac Tab 的 ARQC 复选框（控件 1510）真正生效 + 右键菜单 Set AcKey (32823) 模态  
**前置**：第一刀已完成（commit `40ad36f`）；逆向报告 §6.6/§7（`nac_page_full_reverse.md`）；reports/06_arqc_mac_emv_icc_reverse_findings.md。

---

## 1. 目标

在 BMI profile + Auto=on + ARQC=on 场景下：

1. POS 送一笔 0100 含 Bit 55 EMV TLV（含 9F26 ARQC + 9F02/5F2A/9A/9C/9F36/9F37/9F1A/82/95/9F37 等 CDOL1 标签 + 5F34 PSN）。
2. PDA 取 PAN (Bit 2) → `t_ackey` 最长前缀匹配 → 派生 UDK → CMAC 算预期 ARQC → 比较。
3. 校验通过 → 用 ARC=`Bit 39` 生成 ARPC；失败 → 用 Failure ARC=`Bit 59`。
4. 走 Auto 应答生成响应 0110，pack 之前把 ARPC 写入响应 Bit 55 EMV TLV (Tag 91 + Tag 8A)。
5. UI Set AcKey 模态：列出 / 增 / 改 / 删 t_ackey 行，含 KCV 显示。

## 2. 范围内 vs 范围外

**范围内**：
- `AcKey` 数据类 + `AcKeyDao`（含最长 PAN 前缀匹配）
- `core/nac/arqc/` 新子包：`UdkDeriver` (Visa CVN10 = Method A) + `ArqcVerifier` + `ArpcGenerator` + `Bit55Mutator`
- `NacAutoResponder` 加可选 `arqcEngine` hook：unpack 后校验、generate 后写回 Bit55
- `NacServerController.Config.enableArqc` + `updateResponderConfig(arqcEnabled=...)` 热切换
- `NacPage` ARQC chip 接通到 `Config.enableArqc`
- `Set AcKey` 模态（CRUD + KCV 自动显示）
- `DefArqcFactorDao`（读 `t_def_arqc_factor`，新 paramid 时复制到 `t_arqc_factor`）

**范围外（推迟）**：
- Set Factor UI 模态（DAO 已就位，留给第三刀，本刀只做 DefArqcFactorDao）
- ARPC Method 2（少见，Method 1 够主流场景）
- CVN 自动选择（固定 Visa Method A = CVN10；接口预留 `enum class CvnMethod { VISA_CVN10 }`，未来 add MC CVN16 等）
- CDOL1 自定义重组（直接读 Bit55 里已携带的 9F02/5F2A/9A/9C/9F36/9F37/9F1A/82/95/9F37 拼接，不查终端配置）
- ARQC 校验失败时是否仍 send 响应（按 PDA：仍 send，使用 Failure ARC）

## 3. 关键算法（固定 Visa CVN10 / Method A）

### 3.1 UDK 派生

```text
Y = last_8_digits(PAN || PSN)            -- 取 PAN+PSN 的最后 8 位 ASCII 数字
                                            (PSN 不足 2 位前补 0；PAN 长度 < 8 时左补 0)
Y_bytes = bcd_pack(Y)                    -- 8 字节 BCD
UDK_left  = Tdes_ECB_encrypt(MDK_16B, Y_bytes)                     -- 8B
UDK_right = Tdes_ECB_encrypt(MDK_16B, Y_bytes XOR 0xFFFF...)        -- 8B
UDK = UDK_left || UDK_right              -- 16 字节
```

实现：`Tdes.encrypt(MDK, data, ECB, NONE)` → 已就位。

### 3.2 ARQC 校验

```text
data = (9F02 || 9F03 || 9F1A || 95 || 5F2A || 9A || 9C || 9F37 || 82 || 9F36 || (9F10 if present))
expected_ARQC = X9.19 RetailMAC(UDK_16B, data, ISO9797_METHOD_2_padding)
ok = expected_ARQC == bit55_tag_9F26
```

实现：`RetailMac.compute(UDK, data, MacPadding.ISO9797_METHOD_2, iv=null, iccMacPadding=false)` → 已就位。

注意：以上 CDOL1 顺序是 EMV 标准 Visa 默认值；如果某个 tag 缺失，用全 0 填该字段长度（按 Tag → 默认长度表）。

### 3.3 ARPC 生成 (Method 1)

```text
ARPC_input = ARQC XOR pad8(ARC)          -- ARC 通常 2 byte ASCII (e.g. "00")，
                                            转 BCD 2B 后右补 0x00 到 8B
ARPC = Tdes_ECB_encrypt(UDK_16B, ARPC_input)[0:8]
```

### 3.4 写回 Bit 55

```text
parse Bit55 → List<TlvNode>
remove existing 91 / 8A
append Tag 91 (Issuer Authentication Data, 8 bytes) = ARPC
append Tag 8A (Authorization Response Code, 2 bytes ASCII) = ARC
re-serialize
```

实现：`TlvParser.parse` 已在；新写一个 `TlvSerializer` 把 `List<TlvNode>` 转回 bytes（如已有就复用）。

## 4. 数据模型

```kotlin
data class AcKey(
    val pan: String,          // PAN 前缀（type=0）或完整 PAN（type=1）
    val type: AcKeyType,      // PREFIX / EXACT
    val keyHex: String,       // 32 hex (16 byte 双倍长)
    val comment: String,
)
enum class AcKeyType(val code: Int) {
    PREFIX(0),    // type=0 ACMDK：PAN 前缀匹配，data = MDK
    EXACT(1);     // type=1 ACUDK：PAN 完整匹配，data = UDK 直用
    companion object { fun fromCode(c: Int): AcKeyType = values().first { it.code == c } }
}

class AcKeyDao(private val database: Database) {
    fun listAll(): List<AcKey>
    fun findByPanLongestPrefix(pan: String): AcKey?
    fun upsert(key: AcKey)
    fun delete(pan: String)
    fun computeKcv(keyHex: String): String   // Tdes(key, ZERO_8)[0:3].hex
}
```

## 5. ArqcEngine 接口

```kotlin
sealed class ArqcResult {
    data class Verified(val arc: String, val arpc: ByteArray) : ArqcResult()
    data class Failed(val failureArc: String, val arpc: ByteArray) : ArqcResult()
    data object NoKey : ArqcResult()                         // PAN 没匹配上 t_ackey
    data object NoArqcInBit55 : ArqcResult()                 // 解出来 Bit55 没 9F26
    data class Skipped(val reason: String) : ArqcResult()    // 因子缺失等
}

interface ArqcEngine {
    fun process(
        request: Iso8583Message,
        response: Iso8583Message,
        factors: Map<String, ArqcFactor>,
    ): ArqcOutcome
}

data class ArqcOutcome(
    val verifyResult: ArqcResult,
    val mutatedResponse: Iso8583Message,   // 已写回 Tag 91/8A 的响应（或原响应）
)
```

## 6. NacAutoResponder Hook 点

```text
respond(req):
  ... emit Request, profile reload, unpack ...
  ... [若 autoEnabled=false] short-circuit ...
  match → MatchedRule → generate response
  if (arqcEngine != null && enableArqc) {
      outcome = arqcEngine.process(parsed, response, factors)
      response = outcome.mutatedResponse
      emit ArqcEvent(outcome.verifyResult)   // 新增 NacResponderEvent.Arqc
  }
  pack response → bytes
  ... return ...
```

`ArqcEngine` 通过构造函数注入（默认 null = 关闭）。`NacServerController` 在 `start` 时按 `Config.enableArqc` 决定要不要 new 一个 `ArqcEngineImpl(acKeyDao)`。

## 7. UI 改动

### 7.1 ARQC chip
当前 `sendArqc` 状态已有，但未透传。改 `Config.enableArqc = sendArqc`；onAuqcToggle 调 `updateResponderConfig(arqcEnabled = sendArqc)`。

### 7.2 Set AcKey 模态
弹出 `Set PBOC/EMV Key for AC` 标题（与 PDA 一致）：

| 列 | 编辑 | 校验 |
|---|---|---|
| PAN | string | 8-19 数字 |
| Type | dropdown PREFIX/EXACT | 必选 |
| Key (32 hex) | hex string | 32 hex chars，否则飘红 |
| KCV | read-only | 自动算 = `Tdes(key, 8B 0)[0:3]` |
| Comment | string | 可选 |

行内 Add / Update / Delete + Save 全量持久化。Rsp Data 按钮的下拉菜单加一项 "Set AcKey" 入口（与现有 Set Rule / Set Data / Set Plugin 同位）。

## 8. 测试策略

每个组件独立 TDD：

| Module | 关键测试 |
|---|---|
| `core/storage/AcKeyDao` | listAll / upsert / longest-prefix / delete / KCV 计算 |
| `core/nac/arqc/UdkDeriver` | 用 EMV Book 2 §6.4.2 标准向量 pin 死 UDK 派生 |
| `core/nac/arqc/ArqcVerifier` | EMV Book 2 §8.1.1 标准向量 |
| `core/nac/arqc/ArpcGenerator` | EMV Book 2 §8.2.1 Method 1 标准向量 |
| `core/nac/arqc/Bit55Mutator` | parse → mutate (insert/replace 91+8A) → re-encode round-trip |
| `core/nac/NacAutoResponder` | 加 `arqcEngine` 注入；end-to-end 校验通过/失败两条路径 |
| `app/NacServerController` | `Config.enableArqc=true` + UI hot-toggle |
| `app/SetAcKeyDialog` | UI render + 校验 + onSave 调 dao |

测试向量**必须**用 EMV 公开规范 / common 测试卡数据，避免随便写一个"自我一致"的向量。

## 9. 文件清单

```
core/storage/.../AcKey.kt                              [新]
core/storage/.../AcKeyDao.kt                           [新]
core/storage/.../DefArqcFactor.kt                      [新]
core/storage/.../DefArqcFactorDao.kt                   [新]
core/storage/test/AcKeyDaoTest.kt                      [新]
core/storage/test/DefArqcFactorDaoTest.kt              [新]

core/nac/arqc/UdkDeriver.kt                            [新]
core/nac/arqc/ArqcVerifier.kt                          [新]
core/nac/arqc/ArpcGenerator.kt                         [新]
core/nac/arqc/Bit55Mutator.kt                          [新]
core/nac/arqc/ArqcEngine.kt                            [新, interface + Impl]
core/nac/arqc/CvnMethod.kt                             [新, 枚举]
core/nac/arqc/Cdol1Builder.kt                          [新, 拼接 CDOL1 输入数据]
core/nac/test/arqc/*.kt                                [新, 5+ 测试]

core/nac/NacAutoResponder.kt                           [改: 加 arqcEngine 注入 + hook]
core/nac/NacAutoResponder.kt (NacResponderEvent)       [改: 加 Arqc variant]

app/.../NacServerController.kt                          [改: Config.enableArqc + start 注入 ArqcEngine]
app/test/.../NacServerControllerTest.kt                 [改: 加 enableArqc case]

app/.../ui/dialogs/SetAcKeyModal.kt                    [新]
app/test/.../ui/dialogs/SetAcKeyModalTest.kt           [新]
app/.../ui/pages/NacPage.kt                            [改: ARQC chip 接通 + 模态入口]
```

预计 ~13 新文件 + 5 改文件，~25 测试。

## 10. 风险

- **EMV 测试向量不准**：风险高。先用 EMV Book 2 公开向量 pin；不足就再找 CVN10 已知卡号样本。
- **CVN10 不是所有卡组**：先固定 CVN10，UI 不暴露选择；MC/AmEx 等卡走默认会失败 → ARQC chip 关掉就还能用 Auto；可接受。
- **Bit55 重新打包破坏顺序**：用 `TlvParser.parse → mutate → re-encode` 而不是字符串替换；append 时放在末尾不影响 EMV 行为。
- **AcKey UI 输入校验**：Key hex 长度强制 32；否则保存按钮 disable。
- **回滚**：每文件独立 commit；任意 commit revert 即可恢复对应组件。

## 11. 后续刀

- 第三刀：Set Factor UI 模态 + Set Plugin 模态（剩余右键菜单）
- 第四刀：Recv/Ascii + Recv/Hex + HexLLVar + 持久化字段
- 第五刀：CVN 多版本选择（MC CVN16、Amex 等）+ ARPC Method 2
- 第六刀：SaveLog + Plugin SPI
- 第七刀：RS232 整链
