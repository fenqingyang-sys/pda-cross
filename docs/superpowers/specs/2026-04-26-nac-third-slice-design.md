# Nac 第三刀：SaveLog + Recv Ascii/Hex + 持久化 + criteria 编码对齐

**日期**：2026-04-26
**范围**：A SaveLog 文件 IO + B Recv Ascii(1312)/Hex(1492) chip + BINARY length encoding + 全 NAC chip 持久化 + D `criteria` 编码与 PDA `BMI.dmp` 对齐
**前置**：第二刀已完成（commit `60e6fba`）；handoff `docs/superpowers/handoffs/2026-04-26-nac-handoff.md`；逆向报告 `_nac_gap_send.md` / `_nac_gap_recv.md` / `_nac_gap_menu.md`。

---

## 1. 目标

按 PDA `Dialog 134` 行为补齐三个独立缺口：

1. **A. SaveLog**（`sendSaveLog` chip 复活）：Listen 期间，每个 Request/Response 二进制 append 到 `~/.pda-cross/logs/nac_<sysparam-name>.log`，含时间戳 + 方向标记。
2. **B. Recv Ascii/Hex 长度头**（控件 1312/1492）+ **B.2** `Iso8583Unpacker` 加 `BINARY` length encoding 路径 + **B.3** Recv chip 与 Send 长尾控件全部 `t_paramitem` 持久化（启动 load → onChange immediate write）。
3. **D. `criteria` 编码与 `BMI.dmp` 对齐**：`Criteria.NORMAL` 由 `0` 改为 `-1`，`Criteria.EXTRABIT` 由 `2` 改为 `0`，`Criteria.BITMAP` 保持 `1`。同步 UI mapper、修保留语义的现有测试。

三个 chunk 互相独立 → 派三个并行 agent。

## 2. 范围内 vs 范围外

**范围内**：
- `core/nac/log/NacLogger.kt`：监听 `NacResponderEvent.{Request,Response}` 写文件
- `NacServerController.Config.saveLog: Boolean` + `start()` 时按 sysparam 名派生路径并 wire NacLogger
- `Iso8583Unpacker.readLengthPrefix` 加 `Encoding.BINARY` 分支（`LL` 单字节 / `LLL` 双字节大端）
- `NacPage` Recv 区新增 2 个 chip（Ascii Len / Hex Len）+ 让 `recvBcdLen / recvAsciiLen / recvHexLen / recvNoLen` 在前端做 4 段互斥单选
- `NacPage` Listen 启动时按 chip 选择派生 `LengthFormat`：`NoLen → NONE`, `BcdLen → BCD`, `AsciiLen → ASCII`, `HexLen → BINARY`（新加）
- `core/storage/NacPageParam.kt`：`NacPageParamDao` 包装 `PageParamDao(page=4)`，专门存 `BcdLength/AsciiLength/HexLength/NoLength/InfoHeader/DelayTime/IdleTime/SaveLog/UsePlugin/EnableARQC` 共 10 字段
- `NacPage` 启动时 `loadAll()` → state 默认值；每个 chip / TextField onChange 立即 `upsert`
- `Criteria.NORMAL/EXTRABIT` 的 `code` 调整 + `RspRuleMapper.criteriaCodeToLabel/criteriaLabelToCode` 同步
- 把现有用了硬编码 `criteria = 1` 的两个测试改成 `Criteria.BITMAP.code` 保持语义（`NacAutoResponderTest.kt:70`、`NacServerControllerTest.kt:73`）

**范围外（推迟）**：
- Set Factor UI 模态（handoff §3 已建议先不做）
- Plugin SPI（handoff §3.F；独立专题）
- RS232 整链（handoff §3.G；独立专题）
- 把第二刀 self-pinned ARQC 向量替换为 EMV Book 2 公开向量（独立刀）
- LLLLVAR/LLLLLVAR 的 BINARY length encoding（PDA 没用，spec 只覆盖 LL/LLL）

## 3. Chunk A：SaveLog

### 3.1 文件命名 / 落点

```
~/.pda-cross/logs/nac_<sysparam-name>.log
```

- `<sysparam-name>` 来自 `t_sysparam.name`（取启动时 `Config.paramId` 对应行）
- `name` 字段取**前 8 字节**（PDA 的 `OemFnGetSysParamName8` 行为）
- `name` 不可作文件名时（含 `/` `\` 等），fallback 为 `nac_<paramId>.log`
- 父目录不存在时由 `NacLogger` 创建（与 `DevKeystore.loadOrCreate` 同约定）

### 3.2 记录格式（二进制 append）

每条记录 = 9 字节固定头 + N 字节原始 payload + `0x0A` 行尾分隔：

```
+0   1   方向标记: 0x52 ('R' = Request 入站) | 0x54 ('T' = Transmit 出站)
+1   8   wall-clock millis since epoch（big-endian 64-bit）
+9   N   原始 wire bytes（**不**做 hex 转换，二进制直存）
+9+N 1   0x0A
```

理由：与 PDA 真实 log 格式不一致（PDA 是 Win32 C 二进制，包含 struct 头），但用户协作偏好（[CLAUDE.md] coding-style.md）禁止臆造逆向格式；这里采用一个清晰自描述的最小格式，未来若要兼容 PDA 工具可再加 `t_paramitem.LogFormat` 切换。

### 3.3 NacLogger 接口

```kotlin
package cross.pda.nac.log

class NacLogger(
    private val logDir: Path,                         // ~/.pda-cross/logs/
    private val fileName: String,                     // nac_<name>.log
    private val clock: () -> Long = System::currentTimeMillis,
) : AutoCloseable {

    fun onEvent(event: NacResponderEvent) {           // 只处理 Request/Response，其他无视
        when (event) {
            is NacResponderEvent.Request  -> append('R'.code.toByte(), event.bytes)
            is NacResponderEvent.Response -> append('T'.code.toByte(), event.bytes)
            else -> Unit
        }
    }

    private fun append(direction: Byte, payload: ByteArray) { ... }  // 含创建父目录 + 失败吞掉
    override fun close() { ... }
}
```

- **失败吞掉**：disk full / permission denied 不能让 responder pipeline 崩。`NacAutoResponder.emit` 已经吞掉 listener 异常，这里只是再保险一层（不在 logger 内 throw）。
- **线程安全**：与 `NacAutoResponder.emit` 同线程（worker），FileChannel 共享下用 synchronized。

### 3.4 NacServerController 集成

```kotlin
data class Config(
    ...,
    val saveLog: Boolean = false,                     // 新
)

private var nacLogger: NacLogger? = null

fun start(config: Config) {
    ...
    if (config.saveLog) {
        val name = services.sysParamDao.findById(config.paramId)?.name
            ?.take(8)?.replace(Regex("[^a-zA-Z0-9_-]"), "_")
            ?.takeIf { it.isNotBlank() } ?: config.paramId.toString()
        nacLogger = NacLogger(
            logDir = Paths.get(System.getProperty("user.home"), ".pda-cross", "logs"),
            fileName = "nac_${name}.log",
        )
        subscribers.add { event -> nacLogger?.onEvent(event) }
    }
    ...
}

fun stop() {
    ...
    nacLogger?.close(); nacLogger = null
}
```

注意：复用既有 `subscribe` 机制，不改 `NacAutoResponder` —— `NacResponderEvent` 监听是公开 API。

### 3.5 持久化

`saveLog` 状态本身在 Chunk B.3 走 `t_paramitem`（item name = `SaveLog`，`"0"`/`"1"`）。Chunk A 只**消费** Config 字段。

## 4. Chunk B：Recv Ascii/Hex chip + BINARY length + 持久化

### 4.1 chip 模型（Recv 区 4 段单选）

| chip | LengthFormat | t_paramitem name |
|---|---|---|
| BCD Len（已有）| `BCD` | `BcdLength` |
| Ascii（**新**）| `ASCII` | `AsciiLength` |
| Hex（**新**）| `BINARY`（新） | `HexLength`（命名见 §4.2 注） |
| No Len（已有）| `NONE` | `NoLength` |

UI 行为：4 个 chip 互斥（同一时刻只有一个 ON）。当前 `recvBcdLen` + `recvNoLen` 两个独立 boolean 改为：

```kotlin
enum class RecvLengthMode { BCD, ASCII, HEX, NONE }
var recvLengthMode by remember { mutableStateOf(RecvLengthMode.BCD) }
```

每个 chip 的 `onClick = { recvLengthMode = RecvLengthMode.X }`。

注：handoff §3 列出的 `HexLLVarBits` 字段是 PDA 老 spec 的子位掩码；本刀仅做 4 段单选，子位掩码留到将来。`item name = "HexLength"`（不是 HexLLVarBits）保持简洁；如果 `BMI.dmp` 实际写的 key 不是这个，可以在 Chunk B 测试里加一份 `dump → load → roundtrip` 测试发现并改 key。

### 4.2 Iso8583Unpacker BINARY length 分支

`Iso8583Unpacker.readLengthPrefix` 现在 `Encoding.BINARY` 直接 throw。新增：

```kotlin
Encoding.BINARY -> {
    // BINARY length: wireBytes 单字节直接是 length 数值（big-endian）
    var v = 0
    for (i in 0 until wireBytes) v = (v shl 8) or (slice[i].toInt() and 0xFF)
    v.toString()
}
```

并在 `llvarWireBytes` / `lllvarWireBytes` 加：
```kotlin
Encoding.BINARY -> 1   // LL：1 字节支持 0..255
Encoding.BINARY -> 2   // LLL：2 字节支持 0..65535
```

`llllvarWireBytes` / `lllllvarWireBytes` 暂不支持 BINARY（仍 throw，保留 spec §2 范围外的承诺）。

`Iso8583Packer.encodeLengthPrefix`（对偶 op）也要加 BINARY 分支，否则 round-trip 测试会 RED。

### 4.3 NacPage chip → Listen frameSpec

```kotlin
frameSpec = when (recvLengthMode) {
    RecvLengthMode.BCD   -> FrameSpec(LengthFormat.BCD)
    RecvLengthMode.ASCII -> FrameSpec(LengthFormat.ASCII)
    RecvLengthMode.HEX   -> FrameSpec(LengthFormat.BINARY)   // 新加 enum entry
    RecvLengthMode.NONE  -> FrameSpec(LengthFormat.BCD)      // No Len 仍 fallback BCD（同现有）
}
```

`LengthFormat` enum 新增 `BINARY`，`FrameCodec` 同步加 BINARY 长度编码分支（1 字节 LL）。

### 4.4 持久化层 — `NacPageParamDao`

```kotlin
package cross.pda.storage

class NacPageParamDao(private val pageParamDao: PageParamDao) {
    companion object { const val PAGE = 4 }

    data class Snapshot(
        val recvLengthMode: String = "BCD",   // BCD / ASCII / HEX / NONE
        val infoHeader: String = "",
        val delaySeconds: Int = 0,
        val idleSeconds: Int = 120,
        val saveLog: Boolean = false,
        val usePlugin: Boolean = false,
        val enableArqc: Boolean = false,
    )

    fun load(paramId: Int): Snapshot { ... }       // 不存在的 key 返回默认值
    fun save(paramId: Int, snap: Snapshot) { ... } // 全量 upsert（10 个 key）
    fun setSingle(paramId: Int, name: String, value: String) { ... }  // onChange 单字段写
}
```

读时机：`NacPage` 在 `LaunchedEffect(profileId)` 里 `load(profileId)` → 注入 state；每个 onChange 调 `setSingle(profileId, name, value)`。

### 4.5 Send 长尾控件持久化

`sendSaveLog / sendPlugin / sendArqc / delay / idle / header` 共 6 个 onChange callback 都加一行 `nacPageParamDao.setSingle(...)`。

`Auto / Pack / BitName` 三个 chip 是 UI-only（即时影响 transport / 渲染，重启无意义）→ **不**持久化。

### 4.6 第一次 Listen 启动时 chip 不变

完整启动流程：
1. `LaunchedEffect(profileId) { snap = nacPageParamDao.load(profileId) }`
2. 注入到 state（recvLengthMode、saveLog、idle、delay、…）
3. 用户改 chip → state 改 → `nacPageParamDao.setSingle(...)`
4. 用户点 Listen → `NacServerController.start()` 读 state 派生 Config

## 5. Chunk D：criteria 编码对齐

### 5.1 改动

`core/nac/.../Criteria.kt`:
```kotlin
enum class Criteria(val code: Int) {
    NORMAL(-1),    // 由 0 改为 -1
    BITMAP(1),     // 不变
    EXTRABIT(0),   // 由 2 改为 0
    ...
}
```

`app/.../RspRuleMapper.kt`:
```kotlin
internal fun criteriaLabelToCode(label: String): Int = when (label.trim()) {
    "Normal", "" -> -1
    "Bitmap" -> 1
    "ExtraBit" -> 0
    else -> -1
}
internal fun criteriaCodeToLabel(code: Int): String = when (code) {
    -1 -> "Normal"
    0 -> "ExtraBit"
    1 -> "Bitmap"
    else -> "Normal"
}
```

### 5.2 测试同步

- `core/nac/test/.../NacAutoResponderTest.kt:70` 硬编码 `criteria = 1` 改 `Criteria.BITMAP.code`
- `app/test/.../NacServerControllerTest.kt:73` 同上
- `RspRuleMatcherTest.kt:363` `criteria = 99` 当 unknown 测试 — 99 不在 {-1,0,1}，仍有效，**不改**
- `RspRuleMatcherTest.kt` 其他 `Criteria.X.code` 用法对外是常量，自动跟着 enum 走，**不改**
- `RspRuleDaoTest.kt` 用了 `criteria = 0` / `criteria = 1` 数字字面量但语义只是"测 upsert 区分两个 row"，**不改**（无语义依赖）

### 5.3 注释更新

`Criteria.kt` KDoc 把 "Wave 2 working assumption" 那段删掉，换成 "确认编码来自 PDA `BMI.dmp` 真实数据：reports/16 §3.3"。

### 5.4 Schema 注释 / DAO 注释审视

`Schema.kt:88` 只声明 `criteria INTEGER`，无语义注释 → 不动。
`RspRuleDao.kt` 只用 `criteria` 当 upsert key 一部分 → 不动。

## 6. 测试策略

| Chunk | Module | 关键测试 |
|---|---|---|
| A | `core/nac/log/NacLoggerTest` | new file → append Request → append Response → close → 重开 → 内容连续 |
| A | `core/nac/log/NacLoggerTest` | 父目录不存在自动创建 |
| A | `core/nac/log/NacLoggerTest` | 失败吞掉（用 `Files.setPosixFilePermissions` 模拟 readonly 父目录） |
| A | `app/test/.../NacServerControllerTest` | `Config.saveLog=true` + sysparam name → log 文件落到约定路径，含 R + T |
| B.2 | `core/iso8583/test/Iso8583UnpackerTest` | LL BINARY: `[0x05][5 个 payload byte]` → 解出 5 byte |
| B.2 | `core/iso8583/test/Iso8583UnpackerTest` | LLL BINARY: `[0x01][0x00][256 个 payload byte]` → 解出 256 byte |
| B.2 | `core/iso8583/test/Iso8583PackerTest` | LL/LLL BINARY round-trip |
| B.4 | `core/storage/test/NacPageParamDaoTest` | load 空表 → 全默认值 |
| B.4 | `core/storage/test/NacPageParamDaoTest` | save → load 完整 10 字段 round-trip |
| B.4 | `core/storage/test/NacPageParamDaoTest` | setSingle 不影响其他 key |
| B（UI 不直接测）| — | — |
| D | `core/nac/test/.../CriteriaTest` | `Criteria.of(-1) == NORMAL`, `of(0) == EXTRABIT`, `of(1) == BITMAP`, `of(2) == null`（曾经的 EXTRABIT 现在是 unknown） |
| D | `app/test/.../RspRuleMapperTest`（新） | "Normal" ↔ -1，"ExtraBit" ↔ 0，"Bitmap" ↔ 1 round-trip |

## 7. 文件清单

```
core/nac/log/NacLogger.kt                                       [新]
core/nac/test/log/NacLoggerTest.kt                              [新]

core/iso8583/.../Iso8583Unpacker.kt                             [改: BINARY length 分支]
core/iso8583/.../Iso8583Packer.kt                               [改: BINARY length encode 对偶]
core/iso8583/test/.../Iso8583UnpackerTest.kt                    [改: 加 LL/LLL BINARY 用例]
core/iso8583/test/.../Iso8583PackerTest.kt                      [改: 加 BINARY round-trip]

core/nac/.../LengthFormat.kt                                    [改: 加 BINARY 入口]
core/nac/.../FrameCodec.kt                                      [改: 加 BINARY 编码分支（1 字节 LL）]
core/nac/test/.../FrameCodecTest.kt                             [改: 加 BINARY 用例]

core/storage/.../NacPageParam.kt                                [新, Snapshot data class + 常量]
core/storage/.../NacPageParamDao.kt                             [新, load/save/setSingle]
core/storage/test/.../NacPageParamDaoTest.kt                    [新]

core/nac/.../rules/Criteria.kt                                  [改: enum 数值]
core/nac/test/.../rules/CriteriaTest.kt                         [新, of() 映射]

core/nac/test/.../NacAutoResponderTest.kt                       [改: 硬编码 1 → BITMAP.code]

app/.../nac/NacServerController.kt                              [改: Config.saveLog + start NacLogger 注入]
app/test/.../nac/NacServerControllerTest.kt                     [改: 硬编码 1 → BITMAP.code; 加 saveLog 用例]

app/.../ui/pages/NacPage.kt                                     [改: chip 模型 4 段 + load/save 注入]
app/.../ui/pages/RspRuleMapper.kt                               [改: -1/0/1 映射]
app/test/.../ui/pages/RspRuleMapperTest.kt                      [新]
```

预计 6 新文件 + 12 改文件 + ~15 测试。

## 8. 风险

- **`HexLength` key 名与 PDA `BMI.dmp` 不一致** —— 命名是猜测；mitigated by §6 的 `t_paramitem` round-trip 测试先用项目内一致性，未来发现真实 key 可改。
- **`BINARY` 长度在 LLLLVAR / LLLLLVAR 上的语义** —— 故意不实现，Iso8583Unpacker 这两路保持 throw。
- **数据迁移**：D 改了 enum 数值，但 BMI.dmp 真实导入数据本来就用 `-1/0/1` —— **改动反而修了导入不一致 bug**，无需迁移；但如果用户当前 DB 里用 0=NORMAL/2=EXTRABIT 存了**手填**的 rule，改后这些 rule 会变 EXTRABIT/未知。Mitigation：handoff 文档明确说"修一个数据正确性 bug"。
- **chip 4 段互斥的 UI 体验**：用户当前可能习惯 `BCD Len + No Len` 同选（虽然语义上诡异）；改后强制单选可能感知突变。Mitigation：默认 mode = BCD，与既有 `recvBcdLen=false, recvNoLen=false` 表现一致。
- **回滚**：每个 chunk 独立 commit，任意 chunk revert 不影响其他两个。

## 9. 后续刀（候选第四刀）

- Set Factor UI 模态（DAO 已就位）
- Set Plugin UI 模态
- 把 self-pinned ARQC 向量替换为 EMV Book 2 Annex A2 公开向量
- LLLLVAR/LLLLLVAR 的 BINARY length 编码（如果发现真实数据有用）
- Plugin SPI（独立专题）
- RS232 整链（独立专题）
