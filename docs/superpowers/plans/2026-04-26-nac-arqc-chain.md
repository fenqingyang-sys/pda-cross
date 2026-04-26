# Nac 第二刀：ARQC/ARPC 链 + Set AcKey 模态 — 实施计划

> **For agentic workers:** REQUIRED: Use superpowers:subagent-driven-development or superpowers:executing-plans. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Nac Tab ARQC=on 时校验 POS 上送的 ARQC + 生成 ARPC + 写回响应 Bit 55 (Tag 91/8A)；同时提供 Set AcKey 模态让用户管理 t_ackey。

**Architecture:** 新建 `core/nac/arqc/` 子包持算法（UdkDeriver / ArqcVerifier / ArpcGenerator / Bit55Mutator / ArqcEngine）；`core/storage` 加 `AcKeyDao` 与 `DefArqcFactorDao`；`NacAutoResponder` 注入可选 `ArqcEngine`；`NacServerController.Config.enableArqc` 控制是否启用；UI ARQC chip 透传 + Set AcKey 模态接通 dao。

**Tech Stack:** Kotlin 21 + Compose Desktop · Kotest StringSpec · 复用 `core/crypto` 已有 `Tdes` (3DES ECB) + `RetailMac` (X9.19) + `core/emvtlv` `TlvParser`. **不引入新依赖**.

**Spec reference:** `docs/superpowers/specs/2026-04-26-nac-arqc-chain-design.md`

---

## File Structure

| 层 | 文件 | 类型 |
|---|---|---|
| storage | `AcKey.kt` / `AcKeyType.kt` / `AcKeyDao.kt` | 新 |
| storage | `DefArqcFactor.kt` / `DefArqcFactorDao.kt` | 新 |
| storage (test) | `AcKeyDaoTest.kt` / `DefArqcFactorDaoTest.kt` | 新 |
| core/nac/arqc | `CvnMethod.kt` / `UdkDeriver.kt` / `Cdol1Builder.kt` / `ArqcVerifier.kt` / `ArpcGenerator.kt` / `Bit55Mutator.kt` / `ArqcEngine.kt` | 新 |
| core/nac/arqc (test) | `UdkDeriverTest.kt` / `ArqcVerifierTest.kt` / `ArpcGeneratorTest.kt` / `Bit55MutatorTest.kt` / `ArqcEngineImplTest.kt` | 新 |
| core/nac | `NacAutoResponder.kt` | 改：构造加 `arqcEngine: ArqcEngine? = null` + hook |
| core/nac (event) | `NacResponderEvent.kt` (即 NacAutoResponder.kt 内 sealed class) | 改：加 `Arqc` variant |
| core/nac (test) | `NacAutoResponderTest.kt` | 改：加 ARQC end-to-end case |
| app | `NacServerController.kt` | 改：`Config.enableArqc` + 注入 ArqcEngine + `updateResponderConfig(arqcEnabled=)` |
| app (test) | `NacServerControllerTest.kt` | 改：加 enableArqc case |
| app (UI) | `NacModals.kt` | 改：加 `SetAcKeyModal` composable |
| app (UI) | `NacPage.kt` | 改：ARQC chip 透传 + 下拉菜单加 "Set AcKey" 入口 |

预计 **18 新文件 / 5 改文件**，约 **30 测试**。

---

## Build Commands

- `./gradlew :core:storage:test --tests "*AcKey*"`
- `./gradlew :core:nac:test --tests "cross.pda.nac.arqc.*"`
- `./gradlew :core:nac:test`
- `./gradlew :app:test`
- `./gradlew test`

---

## Golden Test Vectors (固定使用)

**所有 ARQC/ARPC/UDK 测试都用这一组**（self-consistent, 暂不针对真实 EMV 卡，加 TODO 待之后用 EMV Book 2 公开向量替换）：

```
MDK_HEX  = "0123456789ABCDEFFEDCBA9876543210"
PAN      = "4761739001010119"
PSN      = "01"
PAN+PSN  = "476173900101011901"  -> last 8 digits: "01011901"
                                    BCD packed:    0x01 0x01 0x19 0x01 0x00 0x00 0x00 0x00
                                    (right-pad to 8 bytes with 0x00)

注意: 测试 spec 要求 PAN+PSN last 8 digits 这一步实际要从右数 8 位:
       PAN+PSN = "476173900101011901" (18 chars)
       last 8  = "01011901"  → BCD pack 4 bytes: 0x01 0x01 0x19 0x01
       该 4B 右补到 8B: 0x01 0x01 0x19 0x01 0x00 0x00 0x00 0x00
       ★ 实际 EMV: 取最后 16 位 + 左补 0 凑 16 位再 BCD pack 8B。
       本 spec 简化: 取最后 16 位，不足左补 '0'，再 BCD pack。

ARC_HEX  = "3030"  // ASCII "00" → BCD pack 已经是 0x30 0x30；EMV ARC 通常存 ASCII 数字
ARQC_INPUT_DATA_HEX (CDOL1) = 由 ArqcVerifierTest.kt 内固定一段 41 byte 测试数据
```

**测试自举模式**：第一次跑测试用 `assertSoftly { actual shouldBe placeholder }` 让测试故意失败、把 actual 打印出来；然后把 actual 复制成 expected pin 进测试代码。这样虽然不是"真 EMV 向量"，至少 pin 死自己实现的输出 — 防止后续重构时 silently 改语义。

---

## Chunk A: storage · AcKey + DefArqcFactor DAOs（独立）

### Task A.1: 新增 `AcKey` / `AcKeyType` 数据类

**Files:**
- Create: `core/storage/src/main/kotlin/cross/pda/storage/AcKey.kt`
- Create: `core/storage/src/main/kotlin/cross/pda/storage/AcKeyType.kt`

- [ ] **Step 1: 写数据类**

`AcKeyType.kt`：
```kotlin
package cross.pda.storage

/**
 * Maps directly to `t_ackey.type`. Mirrors PDA "AC MDK/UDK Value" radio
 * in the Set PBOC/EMV Key for AC dialog.
 *
 * - [PREFIX] (code=0): the [AcKey.pan] field is a PAN prefix and the
 *   [AcKey.keyHex] field is an ACMDK (master derivation key) — the
 *   matching code derives a per-card UDK at use time.
 * - [EXACT] (code=1): the [AcKey.pan] is a full PAN and [AcKey.keyHex]
 *   is an already-derived UDK that is used directly.
 */
enum class AcKeyType(val code: Int) {
    PREFIX(0),
    EXACT(1);

    companion object {
        fun fromCode(code: Int): AcKeyType =
            entries.firstOrNull { it.code == code }
                ?: throw IllegalArgumentException("unknown AcKey type code=$code")
    }
}
```

`AcKey.kt`：
```kotlin
package cross.pda.storage

/**
 * One row of `t_ackey`. Loaded by [AcKeyDao] during ARQC processing
 * (`AcKeyDao.findByPanLongestPrefix`) and edited by the Set AcKey
 * modal in the Nac tab.
 */
data class AcKey(
    val pan: String,
    val type: AcKeyType,
    val keyHex: String,
    val comment: String,
) {
    init {
        require(pan.isNotBlank()) { "AcKey.pan must not be blank" }
        require(keyHex.length == 32) {
            "AcKey.keyHex must be 32 hex chars (16-byte 2-key 3DES), got ${keyHex.length}"
        }
        require(keyHex.all { it in '0'..'9' || it in 'A'..'F' || it in 'a'..'f' }) {
            "AcKey.keyHex must be hex"
        }
    }
}
```

- [ ] **Step 2: 编译**

`./gradlew :core:storage:compileKotlin`

- [ ] **Step 3: Commit**

```
git add core/storage/src/main/kotlin/cross/pda/storage/AcKey.kt \
        core/storage/src/main/kotlin/cross/pda/storage/AcKeyType.kt
git commit -m "feat(storage): add AcKey + AcKeyType data classes"
```

---

### Task A.2: 写 `AcKeyDao` 测试 (RED)

**Files:**
- Create: `core/storage/src/test/kotlin/cross/pda/storage/AcKeyDaoTest.kt`

- [ ] **Step 1: 写测试 (Kotest StringSpec)**

```kotlin
package cross.pda.storage

import cross.pda.codec.Hex
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe

class AcKeyDaoTest : StringSpec({

    fun freshDb(): Database = Database.openInMemory().also { Schema.applyAll(it) }

    "listAll on empty t_ackey returns empty list" {
        val db = freshDb()
        AcKeyDao(db).listAll() shouldBe emptyList()
    }

    "upsert + listAll round-trips a PREFIX key" {
        val db = freshDb()
        val dao = AcKeyDao(db)
        val key = AcKey(
            pan = "4761",
            type = AcKeyType.PREFIX,
            keyHex = "0123456789ABCDEFFEDCBA9876543210",
            comment = "ADVT Visa",
        )
        dao.upsert(key)
        dao.listAll() shouldBe listOf(key)
    }

    "upsert with same pan replaces existing row" {
        val db = freshDb()
        val dao = AcKeyDao(db)
        dao.upsert(AcKey("4761", AcKeyType.PREFIX, "0".repeat(32), "v1"))
        dao.upsert(AcKey("4761", AcKeyType.EXACT, "F".repeat(32), "v2"))
        val rows = dao.listAll()
        rows shouldHaveSize 1
        rows[0].type shouldBe AcKeyType.EXACT
        rows[0].keyHex shouldBe "F".repeat(32)
    }

    "delete removes row" {
        val db = freshDb()
        val dao = AcKeyDao(db)
        dao.upsert(AcKey("4761", AcKeyType.PREFIX, "0".repeat(32), ""))
        dao.delete("4761")
        dao.listAll() shouldBe emptyList()
    }

    "findByPanLongestPrefix picks the longest prefix that matches" {
        val db = freshDb()
        val dao = AcKeyDao(db)
        dao.upsert(AcKey("4",        AcKeyType.PREFIX, "1".repeat(32), "any visa"))
        dao.upsert(AcKey("4761",     AcKeyType.PREFIX, "2".repeat(32), "BIN 4761"))
        dao.upsert(AcKey("47617390", AcKeyType.PREFIX, "3".repeat(32), "specific"))

        val match = dao.findByPanLongestPrefix("4761739001010119")
        match shouldNotBe null
        match!!.pan shouldBe "47617390"
        match.keyHex shouldBe "3".repeat(32)
    }

    "findByPanLongestPrefix returns null when no prefix matches" {
        val db = freshDb()
        val dao = AcKeyDao(db)
        dao.upsert(AcKey("5", AcKeyType.PREFIX, "1".repeat(32), "MC"))
        dao.findByPanLongestPrefix("4761739001010119").shouldBeNull()
    }

    "computeKcv returns 6 hex chars (3 bytes) of Tdes(key, 0x00...0)" {
        val key = "0123456789ABCDEFFEDCBA9876543210"
        val kcv = AcKeyDao.computeKcv(key)
        kcv.length shouldBe 6
        kcv shouldBe kcv.uppercase()
    }
})
```

- [ ] **Step 2: 跑测试，期望 RED**

`./gradlew :core:storage:test --tests "cross.pda.storage.AcKeyDaoTest"` → 编译错 `Unresolved AcKeyDao`.

- [ ] **Step 3: Commit RED**

```
git add core/storage/src/test/kotlin/cross/pda/storage/AcKeyDaoTest.kt
git commit -m "test(storage): AcKeyDao CRUD + longest-prefix + KCV (RED)"
```

---

### Task A.3: 实现 `AcKeyDao`

**Files:**
- Create: `core/storage/src/main/kotlin/cross/pda/storage/AcKeyDao.kt`

- [ ] **Step 1: 实现**

```kotlin
package cross.pda.storage

import cross.pda.codec.Hex
import cross.pda.crypto.CipherMode
import cross.pda.crypto.Padding
import cross.pda.crypto.Tdes

/**
 * `t_ackey` accessor.
 *
 *   t_ackey(pan TEXT, type INTEGER, data TEXT, comment TEXT)
 *
 * The pan column doubles as the primary key (no surrogate id) — same
 * convention as the original PDA SQL. There is no schema-level UNIQUE
 * constraint, so [upsert] uses DELETE+INSERT for idempotency.
 *
 * [findByPanLongestPrefix] mirrors the PDA's runtime ARQC lookup:
 *
 *   SELECT * FROM t_ackey
 *   WHERE pan = SUBSTR(?, 1, LENGTH(pan))
 *   ORDER BY LENGTH(pan) DESC
 *   LIMIT 1
 *
 * — pick the row whose PAN is a longest prefix of the requested PAN.
 */
class AcKeyDao(private val database: Database) {

    fun listAll(): List<AcKey> {
        val out = mutableListOf<AcKey>()
        database.connection.prepareStatement(
            "SELECT pan, type, data, comment FROM t_ackey ORDER BY pan ASC",
        ).use { ps ->
            ps.executeQuery().use { rs ->
                while (rs.next()) out.add(rowToAcKey(rs))
            }
        }
        return out
    }

    fun findByPanLongestPrefix(pan: String): AcKey? {
        database.connection.prepareStatement(
            """
            SELECT pan, type, data, comment FROM t_ackey
            WHERE pan = SUBSTR(?, 1, LENGTH(pan))
            ORDER BY LENGTH(pan) DESC LIMIT 1
            """.trimIndent(),
        ).use { ps ->
            ps.setString(1, pan)
            ps.executeQuery().use { rs ->
                return if (rs.next()) rowToAcKey(rs) else null
            }
        }
    }

    fun upsert(key: AcKey) {
        database.connection.prepareStatement("DELETE FROM t_ackey WHERE pan = ?").use { ps ->
            ps.setString(1, key.pan); ps.executeUpdate()
        }
        database.connection.prepareStatement(
            "INSERT INTO t_ackey (pan, type, data, comment) VALUES (?, ?, ?, ?)",
        ).use { ps ->
            ps.setString(1, key.pan)
            ps.setInt(2, key.type.code)
            ps.setString(3, key.keyHex.uppercase())
            ps.setString(4, key.comment)
            ps.executeUpdate()
        }
    }

    fun delete(pan: String) {
        database.connection.prepareStatement("DELETE FROM t_ackey WHERE pan = ?").use { ps ->
            ps.setString(1, pan); ps.executeUpdate()
        }
    }

    private fun rowToAcKey(rs: java.sql.ResultSet): AcKey = AcKey(
        pan = rs.getString(1),
        type = AcKeyType.fromCode(rs.getInt(2)),
        keyHex = (rs.getString(3) ?: "").uppercase(),
        comment = rs.getString(4) ?: "",
    )

    companion object {
        /**
         * Standard payment-industry KCV: Tdes_ECB(key, ZERO_8)[0:3] hex.
         * The PDA's Set AcKey dialog displays this next to the key
         * field so operators can verify they typed the correct hex
         * without revealing the key.
         */
        fun computeKcv(keyHex: String): String {
            val key = Hex.decode(keyHex)
            val cipher = Tdes.encrypt(
                key = key,
                data = ByteArray(8),
                mode = CipherMode.ECB,
                padding = Padding.NONE,
            )
            return Hex.encode(cipher.copyOfRange(0, 3), uppercase = true)
        }
    }
}
```

- [ ] **Step 2: 跑测试 GREEN**

`./gradlew :core:storage:test --tests "cross.pda.storage.AcKeyDaoTest"` → 全绿

- [ ] **Step 3: Commit**

```
git add core/storage/src/main/kotlin/cross/pda/storage/AcKeyDao.kt
git commit -m "feat(storage): AcKeyDao CRUD + longest-PAN-prefix + KCV"
```

---

### Task A.4: `DefArqcFactor` + `DefArqcFactorDao`

**Files:**
- Create: `core/storage/src/main/kotlin/cross/pda/storage/DefArqcFactor.kt`
- Create: `core/storage/src/main/kotlin/cross/pda/storage/DefArqcFactorDao.kt`
- Create: `core/storage/src/test/kotlin/cross/pda/storage/DefArqcFactorDaoTest.kt`

- [ ] **Step 1: 数据类 + DAO**

`DefArqcFactor.kt`：
```kotlin
package cross.pda.storage

/**
 * One row of `t_def_arqc_factor`, the global default ARQC factor
 * template. New profiles seed their per-paramid `t_arqc_factor` rows
 * by copying these — see [DefArqcFactorDao.copyToParam].
 */
data class DefArqcFactor(
    val item: String,
    val value: String,
    val type: Int,
)
```

`DefArqcFactorDao.kt`：
```kotlin
package cross.pda.storage

class DefArqcFactorDao(private val database: Database) {

    fun listAll(): List<DefArqcFactor> {
        val out = mutableListOf<DefArqcFactor>()
        database.connection.prepareStatement(
            "SELECT item, value, type FROM t_def_arqc_factor ORDER BY item ASC",
        ).use { ps ->
            ps.executeQuery().use { rs ->
                while (rs.next()) out.add(
                    DefArqcFactor(
                        item = rs.getString(1),
                        value = rs.getString(2) ?: "",
                        type = rs.getInt(3),
                    )
                )
            }
        }
        return out
    }

    fun upsert(row: DefArqcFactor) {
        database.connection.prepareStatement("DELETE FROM t_def_arqc_factor WHERE item = ?").use { ps ->
            ps.setString(1, row.item); ps.executeUpdate()
        }
        database.connection.prepareStatement(
            "INSERT INTO t_def_arqc_factor (item, value, type) VALUES (?, ?, ?)",
        ).use { ps ->
            ps.setString(1, row.item); ps.setString(2, row.value); ps.setInt(3, row.type)
            ps.executeUpdate()
        }
    }

    /**
     * Initialise per-paramid factors from the default template. No-op
     * when [paramId] already has rows (idempotent).
     */
    fun copyToParam(paramId: Int, target: ArqcFactorDao) {
        if (target.listForParam(paramId).isNotEmpty()) return
        listAll().forEach { row ->
            target.upsert(ArqcFactor(paramId = paramId, item = row.item, value = row.value, type = row.type))
        }
    }
}
```

`DefArqcFactorDaoTest.kt`：
```kotlin
package cross.pda.storage

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe

class DefArqcFactorDaoTest : StringSpec({

    fun freshDb(): Database = Database.openInMemory().also { Schema.applyAll(it) }

    "upsert + listAll round-trips" {
        val db = freshDb()
        val dao = DefArqcFactorDao(db)
        dao.upsert(DefArqcFactor("ARC", "39", 0))
        dao.upsert(DefArqcFactor("Failure ARC", "59", 1))
        dao.listAll() shouldBe listOf(
            DefArqcFactor("ARC", "39", 0),
            DefArqcFactor("Failure ARC", "59", 1),
        )
    }

    "copyToParam seeds an empty paramid" {
        val db = freshDb()
        val def = DefArqcFactorDao(db).also {
            it.upsert(DefArqcFactor("ARC", "39", 0))
            it.upsert(DefArqcFactor("ICC Data", "55", 0))
        }
        val target = ArqcFactorDao(db)
        def.copyToParam(34, target)
        target.listForParam(34) shouldHaveSize 2
    }

    "copyToParam is idempotent on a non-empty paramid" {
        val db = freshDb()
        val def = DefArqcFactorDao(db).also {
            it.upsert(DefArqcFactor("ARC", "39", 0))
        }
        val target = ArqcFactorDao(db)
        target.upsert(ArqcFactor(34, "PAN", "2", 0))
        def.copyToParam(34, target)   // 不应再插入 ARC
        target.listForParam(34) shouldHaveSize 1
    }
})
```

- [ ] **Step 2: 跑测试 GREEN**

`./gradlew :core:storage:test --tests "cross.pda.storage.DefArqcFactorDaoTest"`

- [ ] **Step 3: Commit**

```
git add core/storage/src/main/kotlin/cross/pda/storage/DefArqcFactor.kt \
        core/storage/src/main/kotlin/cross/pda/storage/DefArqcFactorDao.kt \
        core/storage/src/test/kotlin/cross/pda/storage/DefArqcFactorDaoTest.kt
git commit -m "feat(storage): DefArqcFactor data + DAO with copyToParam helper"
```

---

## Chunk B: core/nac/arqc · 算法 + 引擎（独立于 Chunk A）

### Task B.1: `CvnMethod` + `UdkDeriver`

**Files:**
- Create: `core/nac/src/main/kotlin/cross/pda/nac/arqc/CvnMethod.kt`
- Create: `core/nac/src/main/kotlin/cross/pda/nac/arqc/UdkDeriver.kt`
- Create: `core/nac/src/test/kotlin/cross/pda/nac/arqc/UdkDeriverTest.kt`

- [ ] **Step 1: `CvnMethod.kt`**

```kotlin
package cross.pda.nac.arqc

/**
 * Cryptogram Version Number — drives both UDK derivation and ARQC
 * computation. Only Visa CVN10 ("Method A") is supported in this slice;
 * MC CVN16 / Amex / etc. are stubs awaiting follow-up work.
 */
enum class CvnMethod {
    /**
     * Visa CVN 10, a.k.a. Method A:
     *   UDK_left  = Tdes_ECB(MDK, X)
     *   UDK_right = Tdes_ECB(MDK, X XOR FF...FF)
     * where X = BCD(last 16 digits of (PAN || PSN), left-padded with '0').
     * ARQC = X9.19 RetailMAC(UDK, CDOL1_data, ISO9797 method 2 padding).
     */
    VISA_CVN10
}
```

- [ ] **Step 2: `UdkDeriver.kt`**

```kotlin
package cross.pda.nac.arqc

import cross.pda.codec.Hex
import cross.pda.crypto.CipherMode
import cross.pda.crypto.Padding
import cross.pda.crypto.Tdes

/**
 * Derives a per-card UDK from a Master Derivation Key (MDK), per the
 * EMV Common Personalisation Method (Visa CVN 10 / Method A).
 *
 *   1. Build X = last 16 digits of (PAN || PSN), left-padded with '0'.
 *   2. UDK_left  = 3DES_ECB(MDK, BCD(X))            -- 8 bytes
 *      UDK_right = 3DES_ECB(MDK, BCD(X) XOR FF..FF) -- 8 bytes
 *   3. UDK = UDK_left || UDK_right                  -- 16 bytes (2-key 3DES)
 *
 * The PDA reverse report (reports/06 §1.3) does not pin a specific CVN;
 * Visa CVN 10 is the default because (a) it is the most common Visa
 * personalisation profile, and (b) ADVT test cards in `t_ackey` (BMI
 * dump) are Visa BINs.
 */
object UdkDeriver {

    fun derive(mdkHex: String, pan: String, psn: String, method: CvnMethod = CvnMethod.VISA_CVN10): ByteArray {
        require(method == CvnMethod.VISA_CVN10) { "Only VISA_CVN10 supported in this slice" }
        val mdk = Hex.decode(mdkHex)
        require(mdk.size == 16) { "MDK must be 16 bytes (32 hex), got ${mdk.size}" }

        val combined = pan + psn.padStart(2, '0')      // PSN 不足左补 0 凑 2
        val last16 = combined.takeLast(16).padStart(16, '0')
        require(last16.all { it in '0'..'9' }) { "PAN+PSN must be digits, got '$combined'" }

        val xBytes = bcdPack(last16)                   // 8 bytes
        val xInverted = xBytes.map { (it.toInt().inv() and 0xFF).toByte() }.toByteArray()

        val left = Tdes.encrypt(mdk, xBytes, CipherMode.ECB, Padding.NONE)
        val right = Tdes.encrypt(mdk, xInverted, CipherMode.ECB, Padding.NONE)
        return left + right
    }

    private fun bcdPack(digits: String): ByteArray {
        require(digits.length % 2 == 0) { "internal: bcdPack expects even length" }
        return ByteArray(digits.length / 2) { i ->
            val hi = digits[2 * i].digitToInt()
            val lo = digits[2 * i + 1].digitToInt()
            ((hi shl 4) or lo).toByte()
        }
    }
}
```

- [ ] **Step 3: `UdkDeriverTest.kt`** (self-pinned vector)

```kotlin
package cross.pda.nac.arqc

import cross.pda.codec.Hex
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

class UdkDeriverTest : StringSpec({

    "MDK + PAN + PSN derives stable UDK (Visa CVN10, self-pinned)" {
        val udk = UdkDeriver.derive(
            mdkHex = "0123456789ABCDEFFEDCBA9876543210",
            pan = "4761739001010119",
            psn = "01",
        )
        // Pinned after first GREEN run. TODO: replace with EMV Book 2 Annex
        // A2 published vector once we have access to it.
        Hex.encode(udk, uppercase = true) shouldBe "TODO_PIN_AFTER_FIRST_RUN"
    }

    "MDK length must be 16 bytes" {
        runCatching {
            UdkDeriver.derive("00", pan = "4", psn = "0")
        }.exceptionOrNull()!!.message!! shouldBe contain("16 bytes")
    }
})
```

> 注意：第一次 RED 测试肯定 fail（pin 是占位）；GREEN 后用 actual hex 替换 `"TODO_PIN_AFTER_FIRST_RUN"` 即把测试 freeze。Step 5 描述这个 self-bootstrap。

- [ ] **Step 4: 跑测试 RED**

`./gradlew :core:nac:test --tests "cross.pda.nac.arqc.UdkDeriverTest"` → 第一个 case fail（actual != "TODO_PIN_AFTER_FIRST_RUN"），第二个 case 可能编译错（`contain` 缺 import）

修测试 import `io.kotest.matchers.string.shouldContain`，把第 2 case 改成 `.message!! shouldContain "16 bytes"`

- [ ] **Step 5: 把第一个 case 实际输出 pin 进测试**

跑后看 actual，例如：
```
expected:<"TODO_PIN_AFTER_FIRST_RUN"> but was:<"AB12CD34EF56...">
```
把 expected 改成 actual hex，再跑 → GREEN.

- [ ] **Step 6: Commit**

```
git add core/nac/src/main/kotlin/cross/pda/nac/arqc/CvnMethod.kt \
        core/nac/src/main/kotlin/cross/pda/nac/arqc/UdkDeriver.kt \
        core/nac/src/test/kotlin/cross/pda/nac/arqc/UdkDeriverTest.kt
git commit -m "feat(nac/arqc): UdkDeriver Visa CVN10 (Method A) + CvnMethod enum"
```

---

### Task B.2: `Cdol1Builder` + `ArqcVerifier`

**Files:**
- Create: `core/nac/src/main/kotlin/cross/pda/nac/arqc/Cdol1Builder.kt`
- Create: `core/nac/src/main/kotlin/cross/pda/nac/arqc/ArqcVerifier.kt`
- Create: `core/nac/src/test/kotlin/cross/pda/nac/arqc/ArqcVerifierTest.kt`

- [ ] **Step 1: `Cdol1Builder.kt`**

```kotlin
package cross.pda.nac.arqc

import cross.pda.emvtlv.TlvNode

/**
 * Builds the byte-string that goes into the ARQC MAC. Per Visa CVN 10
 * (and consistent with most EMV CDOL1 templates), the order is:
 *
 *     9F02 9F03 9F1A 95 5F2A 9A 9C 9F37 82 9F36 (9F10?)
 *
 * Each tag is looked up in [tlvNodes] (the parsed Bit 55). Missing
 * tags get filled with zeros at the tag's "expected length" — keeps
 * the MAC computation deterministic when the issuer omits an optional
 * field (rare in practice; ARQC will then fail to match, which is the
 * correct outcome).
 */
object Cdol1Builder {

    private val DEFAULT_TAGS_AND_LENGTHS: List<Pair<String, Int>> = listOf(
        "9F02" to 6,    // Amount, Authorised
        "9F03" to 6,    // Amount, Other
        "9F1A" to 2,    // Terminal Country Code
        "95"   to 5,    // Terminal Verification Results
        "5F2A" to 2,    // Transaction Currency Code
        "9A"   to 3,    // Transaction Date
        "9C"   to 1,    // Transaction Type
        "9F37" to 4,    // Unpredictable Number
        "82"   to 2,    // Application Interchange Profile
        "9F36" to 2,    // Application Transaction Counter (ATC)
        // 9F10 (Issuer Application Data) only included when present
    )

    fun build(tlvNodes: List<TlvNode>): ByteArray {
        val flat = flatten(tlvNodes).associateBy { it.tag.uppercase() }
        val out = ArrayList<Byte>(64)
        for ((tag, defaultLen) in DEFAULT_TAGS_AND_LENGTHS) {
            val node = flat[tag]
            if (node != null) {
                out.addAll(node.value.toList())
            } else {
                repeat(defaultLen) { out.add(0) }
            }
        }
        flat["9F10"]?.let { out.addAll(it.value.toList()) }
        return out.toByteArray()
    }

    private fun flatten(nodes: List<TlvNode>): List<TlvNode> = buildList {
        for (n in nodes) {
            add(n)
            if (n.children.isNotEmpty()) addAll(flatten(n.children))
        }
    }
}
```

- [ ] **Step 2: `ArqcVerifier.kt`**

```kotlin
package cross.pda.nac.arqc

import cross.pda.crypto.MacPadding
import cross.pda.crypto.RetailMac
import cross.pda.emvtlv.TlvNode

/**
 * Verifies an incoming ARQC tag (9F26) against an expected value
 * computed from the request's CDOL1 data + UDK.
 *
 *   expected_ARQC = X9.19 RetailMAC(UDK, CDOL1_bytes, ISO9797 method 2)
 *
 * Padding mode 2 is the EMV-mandated padding (single 0x80 byte then
 * zero-fill to the next 8-byte boundary).
 */
object ArqcVerifier {

    /** Returns true iff [bit55Nodes] contains a 9F26 that matches the
     *  computed ARQC. False when 9F26 is missing or different. */
    fun verify(udk: ByteArray, bit55Nodes: List<TlvNode>): Boolean {
        require(udk.size == 16) { "UDK must be 16 bytes (2-key 3DES)" }
        val expected = compute(udk, bit55Nodes)
        val actual = findTag(bit55Nodes, "9F26") ?: return false
        return actual.contentEquals(expected)
    }

    /** Standalone CDOL1 → expected ARQC. Exposed for ARPC generation
     *  and for tests that want to round-trip the algorithm without
     *  going through a full Bit 55. */
    fun compute(udk: ByteArray, bit55Nodes: List<TlvNode>): ByteArray {
        val data = Cdol1Builder.build(bit55Nodes)
        return RetailMac.compute(
            key = udk,
            data = data,
            padding = MacPadding.ISO9797_METHOD_2,
            iv = null,
            iccMacPadding = false,
        )
    }

    private fun findTag(nodes: List<TlvNode>, tag: String): ByteArray? {
        for (n in nodes) {
            if (n.tag.equals(tag, ignoreCase = true)) return n.value
            findTag(n.children, tag)?.let { return it }
        }
        return null
    }
}
```

- [ ] **Step 3: `ArqcVerifierTest.kt`** (self-pinned)

```kotlin
package cross.pda.nac.arqc

import cross.pda.codec.Hex
import cross.pda.emvtlv.TlvParser
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

class ArqcVerifierTest : StringSpec({

    val udk = UdkDeriver.derive(
        mdkHex = "0123456789ABCDEFFEDCBA9876543210",
        pan = "4761739001010119",
        psn = "01",
    )

    // A made-up Bit 55 carrying the standard CDOL1 tags + 9F26 = 8 zeros
    // (verify will compute its own and compare). The test pins the
    // expected ARQC to whatever compute() outputs, then re-uses that
    // expected value as 9F26 to drive verify() to true.
    val bit55Hex = (
        "9F0206000000001000" +    // 9F02 Amount = 1000
            "9F03060000000000" +    // 9F03 OtherAmount = 0
            "9F1A020156" +          // 9F1A CountryCode = 0156 (China)
            "9505000000000000" +    // 95   TVR
            "5F2A020156" +          // 5F2A Currency = 0156
            "9A03260426" +          // 9A   Date 2026-04-26
            "9C0100" +              // 9C   TxnType
            "9F3704A1B2C3D4" +      // 9F37 UN
            "8202F800" +            // 82   AIP
            "9F3602001A"            // 9F36 ATC
    ).replace(" ", "")

    "compute is stable (self-pinned)" {
        val nodes = TlvParser.parse(Hex.decode(bit55Hex))
        val arqc = ArqcVerifier.compute(udk, nodes)
        Hex.encode(arqc, uppercase = true) shouldBe "TODO_PIN_AFTER_FIRST_RUN"
    }

    "verify returns true when 9F26 matches computed ARQC" {
        val rawNodes = TlvParser.parse(Hex.decode(bit55Hex))
        val expected = ArqcVerifier.compute(udk, rawNodes)
        val withArqc = TlvParser.parse(Hex.decode(bit55Hex + "9F2608" + Hex.encode(expected)))
        ArqcVerifier.verify(udk, withArqc) shouldBe true
    }

    "verify returns false when 9F26 differs" {
        val withWrongArqc = TlvParser.parse(Hex.decode(bit55Hex + "9F26080000000000000000"))
        ArqcVerifier.verify(udk, withWrongArqc) shouldBe false
    }

    "verify returns false when 9F26 is missing" {
        val noArqc = TlvParser.parse(Hex.decode(bit55Hex))
        ArqcVerifier.verify(udk, noArqc) shouldBe false
    }
})
```

- [ ] **Step 4: 跑测试 RED → pin → GREEN**

同 Task B.1 的 self-bootstrap 流程。

- [ ] **Step 5: Commit**

```
git add core/nac/src/main/kotlin/cross/pda/nac/arqc/Cdol1Builder.kt \
        core/nac/src/main/kotlin/cross/pda/nac/arqc/ArqcVerifier.kt \
        core/nac/src/test/kotlin/cross/pda/nac/arqc/ArqcVerifierTest.kt
git commit -m "feat(nac/arqc): Cdol1Builder + ArqcVerifier (X9.19 RetailMAC, ISO9797 method 2)"
```

---

### Task B.3: `ArpcGenerator`

**Files:**
- Create: `core/nac/src/main/kotlin/cross/pda/nac/arqc/ArpcGenerator.kt`
- Create: `core/nac/src/test/kotlin/cross/pda/nac/arqc/ArpcGeneratorTest.kt`

- [ ] **Step 1: `ArpcGenerator.kt`**

```kotlin
package cross.pda.nac.arqc

import cross.pda.crypto.CipherMode
import cross.pda.crypto.Padding
import cross.pda.crypto.Tdes

/**
 * EMV Issuer Authentication ARPC Method 1:
 *
 *   ARPC = Tdes_ECB(UDK, ARQC XOR pad8(ARC))
 *
 * Where pad8(ARC) right-pads the (raw) ARC bytes to 8 with 0x00.
 * Output is exactly 8 bytes; this is the value carried in EMV Tag 91
 * (Issuer Authentication Data).
 *
 * Method 2 (ARPC Response Code) is rarely used in the wild and is
 * deferred to a follow-up slice — see spec §10.
 */
object ArpcGenerator {

    fun generate(udk: ByteArray, arqc: ByteArray, arcBytes: ByteArray): ByteArray {
        require(udk.size == 16) { "UDK must be 16 bytes (2-key 3DES)" }
        require(arqc.size == 8) { "ARQC must be 8 bytes" }
        require(arcBytes.size in 1..8) { "ARC must be 1..8 bytes, got ${arcBytes.size}" }

        val padded = ByteArray(8)
        arcBytes.copyInto(padded, 0)
        val xored = ByteArray(8) { i -> (arqc[i].toInt() xor padded[i].toInt()).toByte() }
        return Tdes.encrypt(udk, xored, CipherMode.ECB, Padding.NONE)
    }
}
```

- [ ] **Step 2: `ArpcGeneratorTest.kt`**

```kotlin
package cross.pda.nac.arqc

import cross.pda.codec.Hex
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

class ArpcGeneratorTest : StringSpec({

    val udk = UdkDeriver.derive(
        mdkHex = "0123456789ABCDEFFEDCBA9876543210",
        pan = "4761739001010119",
        psn = "01",
    )

    "generate is stable (self-pinned)" {
        val arqc = Hex.decode("0123456789ABCDEF")
        val arc = "00".toByteArray(Charsets.US_ASCII)        // ASCII "00" → 0x30 0x30
        val arpc = ArpcGenerator.generate(udk, arqc, arc)
        Hex.encode(arpc, uppercase = true) shouldBe "TODO_PIN_AFTER_FIRST_RUN"
    }

    "different ARC produces different ARPC" {
        val arqc = Hex.decode("0123456789ABCDEF")
        val arpc1 = ArpcGenerator.generate(udk, arqc, "00".toByteArray(Charsets.US_ASCII))
        val arpc2 = ArpcGenerator.generate(udk, arqc, "59".toByteArray(Charsets.US_ASCII))
        (arpc1.contentEquals(arpc2)) shouldBe false
    }

    "ARQC must be 8 bytes" {
        val ex = runCatching {
            ArpcGenerator.generate(udk, ByteArray(7), "00".toByteArray())
        }.exceptionOrNull()!!
        ex.message!! shouldBe "ARQC must be 8 bytes"
    }
})
```

- [ ] **Step 3: 跑测试 → pin → GREEN**

- [ ] **Step 4: Commit**

```
git add core/nac/src/main/kotlin/cross/pda/nac/arqc/ArpcGenerator.kt \
        core/nac/src/test/kotlin/cross/pda/nac/arqc/ArpcGeneratorTest.kt
git commit -m "feat(nac/arqc): ArpcGenerator (Method 1)"
```

---

### Task B.4: `Bit55Mutator`

**Files:**
- Create: `core/nac/src/main/kotlin/cross/pda/nac/arqc/Bit55Mutator.kt`
- Create: `core/nac/src/test/kotlin/cross/pda/nac/arqc/Bit55MutatorTest.kt`

- [ ] **Step 1: `Bit55Mutator.kt`**

```kotlin
package cross.pda.nac.arqc

import cross.pda.emvtlv.TlvClass
import cross.pda.emvtlv.TlvNode
import cross.pda.emvtlv.TlvParser

/**
 * Insert / replace EMV Tag 91 (Issuer Authentication Data, the ARPC)
 * and Tag 8A (Authorization Response Code, the ARC) in a Bit 55 byte
 * string.
 *
 * The mutator parses the current Bit 55 with [TlvParser], strips any
 * existing 91 / 8A nodes (so a re-run is idempotent), appends the new
 * ones at the end, and re-serialises. Keeping the new tags at the end
 * is fine for issuer-script-style fields — order in EMV is loose for
 * top-level Bit 55 contents.
 */
object Bit55Mutator {

    fun writeIssuerAuth(bit55: ByteArray, arpc: ByteArray, arcBytes: ByteArray): ByteArray {
        require(arpc.size == 8) { "ARPC must be 8 bytes" }
        require(arcBytes.size in 1..2) { "ARC must be 1..2 bytes, got ${arcBytes.size}" }

        val existing = if (bit55.isEmpty()) emptyList() else TlvParser.parse(bit55, ffAsNull = false)
        val filtered = existing.filterNot { it.tag.equals("91", true) || it.tag.equals("8A", true) }
        val updated = filtered + listOf(
            TlvNode(tag = "91", tagClass = TlvClass.PRIMITIVE, value = arpc, children = emptyList()),
            TlvNode(tag = "8A", tagClass = TlvClass.PRIMITIVE, value = arcBytes, children = emptyList()),
        )
        return serialize(updated)
    }

    private fun serialize(nodes: List<TlvNode>): ByteArray {
        val out = ArrayList<Byte>(64)
        for (n in nodes) {
            // Tag bytes
            for (i in 0 until n.tag.length step 2) {
                val b = n.tag.substring(i, i + 2).toInt(16)
                out.add(b.toByte())
            }
            // Length (BER, short or long form)
            val len = n.value.size
            when {
                len < 0x80 -> out.add(len.toByte())
                len < 0x100 -> { out.add(0x81.toByte()); out.add(len.toByte()) }
                len < 0x10000 -> {
                    out.add(0x82.toByte())
                    out.add(((len ushr 8) and 0xFF).toByte())
                    out.add((len and 0xFF).toByte())
                }
                else -> error("BER length > 65535 not supported")
            }
            out.addAll(n.value.toList())
        }
        return out.toByteArray()
    }
}
```

- [ ] **Step 2: `Bit55MutatorTest.kt`**

```kotlin
package cross.pda.nac.arqc

import cross.pda.codec.Hex
import cross.pda.emvtlv.TlvParser
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

class Bit55MutatorTest : StringSpec({

    "writeIssuerAuth on empty Bit55 emits 91 + 8A" {
        val arpc = Hex.decode("0102030405060708")
        val arc = "00".toByteArray(Charsets.US_ASCII)
        val out = Bit55Mutator.writeIssuerAuth(byteArrayOf(), arpc, arc)
        val nodes = TlvParser.parse(out)
        nodes.map { it.tag } shouldBe listOf("91", "8A")
        nodes[0].value shouldBe arpc
        nodes[1].value shouldBe arc
    }

    "writeIssuerAuth replaces existing 91 / 8A and keeps other tags" {
        val original = Hex.decode("9F2608AAAAAAAAAAAAAAAA9101FF8A0235")
        val arpc = Hex.decode("BBBBBBBBBBBBBBBB")
        val arc = byteArrayOf(0x30, 0x30)
        val out = Bit55Mutator.writeIssuerAuth(original, arpc, arc)
        val nodes = TlvParser.parse(out)
        nodes.map { it.tag } shouldBe listOf("9F26", "91", "8A")
        nodes[1].value shouldBe arpc
        nodes[2].value shouldBe arc
    }

    "round-trip: parse(writeIssuerAuth(x)) is well-formed TLV" {
        val out = Bit55Mutator.writeIssuerAuth(byteArrayOf(), ByteArray(8), byteArrayOf(0x30, 0x30))
        val nodes = TlvParser.parse(out)
        nodes.size shouldBe 2
    }
})
```

- [ ] **Step 3: 跑测试 GREEN**

`./gradlew :core:nac:test --tests "cross.pda.nac.arqc.*"` 应当全绿。

- [ ] **Step 4: Commit**

```
git add core/nac/src/main/kotlin/cross/pda/nac/arqc/Bit55Mutator.kt \
        core/nac/src/test/kotlin/cross/pda/nac/arqc/Bit55MutatorTest.kt
git commit -m "feat(nac/arqc): Bit55Mutator inserts/replaces Tag 91 + 8A"
```

---

## Chunk C: `ArqcEngine` 装配（依赖 A + B）

### Task C.1: `ArqcEngine` interface + Impl

**Files:**
- Create: `core/nac/src/main/kotlin/cross/pda/nac/arqc/ArqcEngine.kt`
- Create: `core/nac/src/test/kotlin/cross/pda/nac/arqc/ArqcEngineImplTest.kt`

- [ ] **Step 1: 接口 + 实现**

```kotlin
package cross.pda.nac.arqc

import cross.pda.codec.Hex
import cross.pda.emvtlv.TlvParser
import cross.pda.iso8583.Iso8583Message
import cross.pda.storage.AcKeyDao
import cross.pda.storage.AcKeyType
import cross.pda.storage.ArqcFactor

sealed class ArqcResult {
    data class Verified(val arc: ByteArray, val arpc: ByteArray) : ArqcResult()
    data class Failed(val arc: ByteArray, val arpc: ByteArray) : ArqcResult()
    data object NoKey : ArqcResult()
    data object NoArqcInBit55 : ArqcResult()
    data class Skipped(val reason: String) : ArqcResult()
}

data class ArqcOutcome(
    val verifyResult: ArqcResult,
    val mutatedResponse: Iso8583Message,
)

interface ArqcEngine {
    fun process(
        request: Iso8583Message,
        response: Iso8583Message,
        factors: Map<String, ArqcFactor>,
    ): ArqcOutcome
}

/**
 * Default [ArqcEngine] backed by [AcKeyDao]. Pulls PAN/PSN/Bit55 out
 * of [request] using factor mapping (default: PAN=Bit2, PSN=Bit23,
 * ICC Data=Bit55, ARC=Bit39, FailureARC=Bit59); derives or loads a
 * UDK, verifies ARQC, generates ARPC, mutates the response Bit 55.
 *
 * Keep this class small — algorithm details live in [UdkDeriver],
 * [ArqcVerifier], [ArpcGenerator], [Bit55Mutator]. This class just
 * orchestrates and translates between Iso8583 fields and byte buffers.
 */
class ArqcEngineImpl(private val acKeyDao: AcKeyDao) : ArqcEngine {

    override fun process(
        request: Iso8583Message,
        response: Iso8583Message,
        factors: Map<String, ArqcFactor>,
    ): ArqcOutcome {
        val panBit = factorBit(factors, "PAN") ?: return skip("PAN factor missing", response)
        val psnBit = factorBit(factors, "PAN Seq No")
        val iccBit = factorBit(factors, "ICC Data") ?: return skip("ICC Data factor missing", response)
        val arcBit = factorBit(factors, "ARC") ?: return skip("ARC factor missing", response)
        val failureArcBit = factorBit(factors, "Failure ARC") ?: arcBit

        val pan = bytesToAscii(request.fields[panBit]) ?: return skip("PAN not in request", response)
        val psn = psnBit?.let { bytesToAscii(request.fields[it]) } ?: "00"
        val bit55 = request.fields[iccBit] ?: return skip("Bit$iccBit absent", response)
        val rspArc = bytesToAscii(response.fields[arcBit])?.toByteArray(Charsets.US_ASCII)
            ?: return skip("response ARC missing", response)
        val failArc = bytesToAscii(response.fields[failureArcBit])?.toByteArray(Charsets.US_ASCII) ?: rspArc

        val acKey = acKeyDao.findByPanLongestPrefix(pan)
            ?: return ArqcOutcome(ArqcResult.NoKey, response)

        val udk = when (acKey.type) {
            AcKeyType.PREFIX -> UdkDeriver.derive(acKey.keyHex, pan, psn)
            AcKeyType.EXACT -> Hex.decode(acKey.keyHex)
        }

        val nodes = TlvParser.parse(bit55, ffAsNull = false)
        val expected = try {
            ArqcVerifier.compute(udk, nodes)
        } catch (t: Exception) {
            return ArqcOutcome(ArqcResult.Skipped("compute failed: ${t.message}"), response)
        }
        val incoming = findTag(nodes, "9F26")
            ?: return ArqcOutcome(ArqcResult.NoArqcInBit55, response)

        val matched = incoming.contentEquals(expected)
        val arcUsed = if (matched) rspArc else failArc
        val arpc = ArpcGenerator.generate(udk, expected, arcUsed)
        val newBit55 = Bit55Mutator.writeIssuerAuth(bit55, arpc, arcUsed)
        val mutatedFields = response.fields.toMutableMap().apply { put(iccBit, newBit55) }
        val mutated = response.copy(fields = mutatedFields)
        val verify = if (matched) ArqcResult.Verified(arcUsed, arpc)
                     else ArqcResult.Failed(arcUsed, arpc)
        return ArqcOutcome(verify, mutated)
    }

    private fun skip(reason: String, response: Iso8583Message): ArqcOutcome =
        ArqcOutcome(ArqcResult.Skipped(reason), response)

    private fun factorBit(factors: Map<String, ArqcFactor>, item: String): Int? =
        factors[item]?.value?.toIntOrNull()

    private fun bytesToAscii(b: ByteArray?): String? = b?.let { String(it, Charsets.US_ASCII).trim() }

    private fun findTag(nodes: List<cross.pda.emvtlv.TlvNode>, tag: String): ByteArray? {
        for (n in nodes) {
            if (n.tag.equals(tag, true)) return n.value
            findTag(n.children, tag)?.let { return it }
        }
        return null
    }
}
```

- [ ] **Step 2: 单测（mock dao + 已知 PAN）**

```kotlin
package cross.pda.nac.arqc

import cross.pda.codec.Hex
import cross.pda.iso8583.Iso8583Message
import cross.pda.storage.AcKey
import cross.pda.storage.AcKeyType
import cross.pda.storage.ArqcFactor
import cross.pda.storage.Database
import cross.pda.storage.Schema
import cross.pda.storage.AcKeyDao
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf

class ArqcEngineImplTest : StringSpec({

    fun freshDao(): AcKeyDao {
        val db = Database.openInMemory().also { Schema.applyAll(it) }
        return AcKeyDao(db)
    }

    val factors = mapOf(
        "PAN"          to ArqcFactor(34, "PAN", "2", 0),
        "PAN Seq No"   to ArqcFactor(34, "PAN Seq No", "23", 0),
        "ICC Data"     to ArqcFactor(34, "ICC Data", "55", 0),
        "ARC"          to ArqcFactor(34, "ARC", "39", 0),
        "Failure ARC"  to ArqcFactor(34, "Failure ARC", "59", 1),
    )

    val pan = "4761739001010119"
    val psn = "01"
    val mdk = "0123456789ABCDEFFEDCBA9876543210"
    val udk = UdkDeriver.derive(mdk, pan, psn)

    val cdolBit55Hex = (
        "9F0206000000001000" +
        "9F03060000000000" +
        "9F1A020156" +
        "9505000000000000" +
        "5F2A020156" +
        "9A03260426" +
        "9C0100" +
        "9F3704A1B2C3D4" +
        "8202F800" +
        "9F3602001A"
    )

    fun bit55With9F26(arqc: ByteArray): ByteArray =
        Hex.decode(cdolBit55Hex + "9F2608" + Hex.encode(arqc))

    "Verified path mutates response Bit55 with Tag 91 + 8A using rspArc" {
        val dao = freshDao().also { it.upsert(AcKey(pan, AcKeyType.EXACT, Hex.encode(udk), "")) }
        val expectedArqc = ArqcVerifier.compute(udk, cross.pda.emvtlv.TlvParser.parse(Hex.decode(cdolBit55Hex)))
        val request = Iso8583Message(
            mti = "0100",
            fields = mapOf(
                2 to pan.toByteArray(Charsets.US_ASCII),
                23 to psn.toByteArray(Charsets.US_ASCII),
                55 to bit55With9F26(expectedArqc),
            ),
        )
        val response = Iso8583Message(
            mti = "0110",
            fields = mapOf(
                39 to "00".toByteArray(Charsets.US_ASCII),
                59 to "59".toByteArray(Charsets.US_ASCII),
                55 to byteArrayOf(),
            ),
        )
        val outcome = ArqcEngineImpl(dao).process(request, response, factors)
        outcome.verifyResult.shouldBeInstanceOf<ArqcResult.Verified>()
        val nodes = cross.pda.emvtlv.TlvParser.parse(outcome.mutatedResponse.fields[55]!!)
        nodes.any { it.tag == "91" } shouldBe true
        nodes.first { it.tag == "8A" }.value shouldBe "00".toByteArray(Charsets.US_ASCII)
    }

    "NoKey when t_ackey has no row matching the PAN" {
        val dao = freshDao()
        val request = Iso8583Message("0100", mapOf(
            2 to pan.toByteArray(Charsets.US_ASCII),
            23 to psn.toByteArray(Charsets.US_ASCII),
            55 to bit55With9F26(ByteArray(8)),
        ))
        val response = Iso8583Message("0110", mapOf(
            39 to "00".toByteArray(Charsets.US_ASCII),
            55 to byteArrayOf(),
        ))
        val outcome = ArqcEngineImpl(dao).process(request, response, factors)
        outcome.verifyResult shouldBe ArqcResult.NoKey
    }

    "Failed path uses Failure ARC when 9F26 mismatches" {
        val dao = freshDao().also { it.upsert(AcKey(pan, AcKeyType.EXACT, Hex.encode(udk), "")) }
        val request = Iso8583Message("0100", mapOf(
            2 to pan.toByteArray(Charsets.US_ASCII),
            23 to psn.toByteArray(Charsets.US_ASCII),
            55 to bit55With9F26(ByteArray(8)),     // wrong
        ))
        val response = Iso8583Message("0110", mapOf(
            39 to "00".toByteArray(Charsets.US_ASCII),
            59 to "59".toByteArray(Charsets.US_ASCII),
            55 to byteArrayOf(),
        ))
        val outcome = ArqcEngineImpl(dao).process(request, response, factors)
        outcome.verifyResult.shouldBeInstanceOf<ArqcResult.Failed>()
        val nodes = cross.pda.emvtlv.TlvParser.parse(outcome.mutatedResponse.fields[55]!!)
        nodes.first { it.tag == "8A" }.value shouldBe "59".toByteArray(Charsets.US_ASCII)
    }
})
```

- [ ] **Step 3: 跑测试 GREEN**

`./gradlew :core:nac:test --tests "cross.pda.nac.arqc.ArqcEngineImplTest"`

- [ ] **Step 4: Commit**

```
git add core/nac/src/main/kotlin/cross/pda/nac/arqc/ArqcEngine.kt \
        core/nac/src/test/kotlin/cross/pda/nac/arqc/ArqcEngineImplTest.kt
git commit -m "feat(nac/arqc): ArqcEngineImpl orchestrating UdkDeriver + Verifier + ArpcGenerator + Bit55Mutator"
```

---

### Task C.2: `NacAutoResponder` 接 ArqcEngine

**Files:**
- Modify: `core/nac/src/main/kotlin/cross/pda/nac/NacAutoResponder.kt`
- Modify: `core/nac/src/test/kotlin/cross/pda/nac/NacAutoResponderTest.kt`

- [ ] **Step 1: 加 `arqcEngine` 注入 + Arqc event variant**

构造函数末尾加：
```kotlin
private val arqcEngine: cross.pda.nac.arqc.ArqcEngine? = null,
private val arqcFactors: () -> Map<String, cross.pda.storage.ArqcFactor> = { emptyMap() },
```

`respond` 在 `generator.generate` **之后**、`Iso8583Packer.pack` **之前**插入：
```kotlin
val (response2, arqcResult) = if (arqcEngine != null) {
    val outcome = arqcEngine.process(parsed, response, arqcFactors())
    outcome.mutatedResponse to outcome.verifyResult
} else {
    response to null
}
```

后续 `bytes = Iso8583Packer.pack(response2, ...)` 用 `response2`。

`emit(NacResponderEvent.Response(...))` 之前加：
```kotlin
arqcResult?.let { emit(NacResponderEvent.Arqc(it)) }
```

加 sealed class variant：
```kotlin
data class Arqc(val result: cross.pda.nac.arqc.ArqcResult) : NacResponderEvent()
```

- [ ] **Step 2: 在 NacAutoResponderTest 加 1 case**

```kotlin
"ARQC engine when wired writes Tag 91/8A into response Bit55" {
    // Setup
    val db = freshDatabase().also { seed(it) }
    // 加 Bit55 spec + Bit39 spec; 加 t_ackey row + factors map
    // 用 ArqcEngineImplTest 中相同的 cdol+9F26 fixtures
    // 验证 emit(NacResponderEvent.Arqc(Verified(...)))
    // ...
}
```

> Spec writer 注意: 这个 case 复用 `ArqcEngineImplTest` 的 fixtures。建议在 NacAutoResponderTest 的 Auto path GREEN 之后再加这 case，避免影响 Auto 现有 8 个 case。

- [ ] **Step 3: 跑测试 GREEN**

- [ ] **Step 4: Commit**

```
git add core/nac/src/main/kotlin/cross/pda/nac/NacAutoResponder.kt \
        core/nac/src/test/kotlin/cross/pda/nac/NacAutoResponderTest.kt
git commit -m "feat(nac): NacAutoResponder wires optional ArqcEngine + Arqc event"
```

---

## Chunk D: `NacServerController` 接通 ARQC

### Task D.1: `Config.enableArqc` + 透传

**Files:**
- Modify: `app/src/main/kotlin/cross/pda/app/nac/NacServerController.kt`
- Modify: `app/src/test/kotlin/cross/pda/app/nac/NacServerControllerTest.kt`

- [ ] **Step 1: Config 加 `enableArqc: Boolean = false`** + `@Volatile var arqcEnabled: Boolean = false` + `start` 内：
  ```kotlin
  val arqcEngine: ArqcEngine? = if (config.enableArqc) ArqcEngineImpl(AcKeyDao(services.database)) else null
  val factorsLoader: () -> Map<String, ArqcFactor> = {
      if (this.arqcEnabled)
          ArqcFactorDao(services.database).listForParam(config.paramId).associateBy { it.item }
      else emptyMap()
  }
  ```
  传给 `NacAutoResponder(... arqcEngine = arqcEngine, arqcFactors = factorsLoader)`。

- [ ] **Step 2: `updateResponderConfig` 加 `arqcEnabled` 参数**：
  ```kotlin
  fun updateResponderConfig(autoEnabled: Boolean = this.autoEnabled, arqcEnabled: Boolean = this.arqcEnabled) {
      this.autoEnabled = autoEnabled
      this.arqcEnabled = arqcEnabled
  }
  ```

- [ ] **Step 3: 测试加 1 case**

```kotlin
"updateResponderConfig(arqcEnabled=true) gates Bit55 mutation" {
    // ... seed t_ackey + t_arqc_factor + Iso8583 spec ...
    // start with enableArqc=true, arqcEnabled defaults true via updateResponderConfig
    // send 0100 with valid ARQC → response Bit55 should contain Tag 91
    // call updateResponderConfig(arqcEnabled=false) → next response no Tag 91
}
```

- [ ] **Step 4: 跑测试 GREEN + commit**

```
git add app/src/main/kotlin/cross/pda/app/nac/NacServerController.kt \
        app/src/test/kotlin/cross/pda/app/nac/NacServerControllerTest.kt
git commit -m "feat(app): NacServerController.Config.enableArqc + hot toggle via updateResponderConfig"
```

---

## Chunk E: UI · ARQC chip 接通 + Set AcKey 模态

### Task E.1: ARQC chip 接通

**Files:**
- Modify: `app/src/main/kotlin/cross/pda/app/ui/pages/NacPage.kt`

- [ ] **Step 1: 找 onArqcToggle**

```bash
grep -n "sendArqc\|onArqcToggle\|ARQC" app/src/main/kotlin/cross/pda/app/ui/pages/NacPage.kt
```

把 `onArqcToggle = { sendArqc = !sendArqc }` 改成（仿照已做好的 onAutoToggle）：
```kotlin
onArqcToggle = {
    sendArqc = !sendArqc
    if (nacController.isRunning) {
        nacController.updateResponderConfig(arqcEnabled = sendArqc)
    }
    onLog(LogLevel.INFO, "Nac ARQC = $sendArqc")
},
```

Listen 启动 Config 加：
```kotlin
enableArqc = sendArqc,
```

- [ ] **Step 2: `nacController.subscribe` 加 ArqcEvent 处理**（log only）

```kotlin
is NacResponderEvent.Arqc -> {
    onLog(LogLevel.INFO, "Nac ARQC ${event.result::class.simpleName}")
}
```

- [ ] **Step 3: 跑全部 app 测试**

- [ ] **Step 4: Commit**

```
git add app/src/main/kotlin/cross/pda/app/ui/pages/NacPage.kt
git commit -m "feat(app): NacPage ARQC chip + Listen start wires enableArqc"
```

---

### Task E.2: `SetAcKeyModal`

**Files:**
- Modify: `app/src/main/kotlin/cross/pda/app/ui/dialogs/NacModals.kt`
- Modify: `app/src/main/kotlin/cross/pda/app/ui/pages/NacPage.kt`

- [ ] **Step 1: 在 NacModals.kt 末尾加 `SetAcKeyModal`**

```kotlin
@Composable
fun SetAcKeyModal(
    profileName: String,
    initial: List<cross.pda.storage.AcKey>,
    onDismiss: () -> Unit,
    onSave: (List<cross.pda.storage.AcKey>) -> Unit,
) {
    val rows = remember { initial.toMutableStateList() }
    PdaModal(
        title = "Set PBOC/EMV Key for AC - [$profileName]",
        onDismiss = onDismiss,
    ) {
        // 列表 + 编辑控件，含 KCV 自动显示，Save 调用 onSave(rows.toList())
        // 详细 UI 实现仿照 SetRuleModal 的形态
    }
}
```

> 详细 Compose UI 在 implementation 时按 SetRuleModal 模板照搬。

- [ ] **Step 2: 在 NacPage.kt 加入入口**

下拉菜单 onPickSetAcKey lambda 改成：
```kotlin
onPickSetAcKey = {
    rspMenuOpen = false
    setAcKeyModalOpen = true
},
```

加 modal 触发：
```kotlin
if (setAcKeyModalOpen) {
    val current = remember { services.acKeyDao.listAll().toMutableStateList() }
    SetAcKeyModal(
        profileName = profileName,
        initial = current,
        onDismiss = { setAcKeyModalOpen = false },
        onSave = { rows ->
            // 全量替换：删旧、插新
            services.acKeyDao.listAll().forEach { services.acKeyDao.delete(it.pan) }
            rows.forEach { services.acKeyDao.upsert(it) }
            setAcKeyModalOpen = false
        },
    )
}
```

`AppServices` 加 `val acKeyDao: AcKeyDao get() = AcKeyDao(database)`.

- [ ] **Step 3: 单测（基本 state）**

```kotlin
class SetAcKeyStateTest : StringSpec({
    "save dispatches with updated rows" { ... }
    "kcv recompute when keyHex changes" { ... }
})
```

- [ ] **Step 4: 全栈测试 + Commit**

```
./gradlew test
git add app/src/main/kotlin/cross/pda/app/ui/dialogs/NacModals.kt \
        app/src/main/kotlin/cross/pda/app/ui/pages/NacPage.kt \
        app/src/main/kotlin/cross/pda/app/AppServices.kt \
        app/src/test/...
git commit -m "feat(app): SetAcKeyModal + NacPage wire Set AcKey menu entry"
```

---

## Chunk F: 全栈验证

### Task F.1: 全库测试 + smoke

- [ ] **Step 1**: `./gradlew test` 全绿
- [ ] **Step 2**: 启动 app `./gradlew :app:run`
  - Set AcKey 模态：加一行 `pan=4761`、`type=PREFIX`、`keyHex=0123456789ABCDEFFEDCBA9876543210` → Save
  - Listen 3000 + ARQC=on
  - netcat 模拟一笔带 9F26 的 0100（hex 准备好）
  - 期待响应 Bit55 含 Tag 91 (8B ARPC) + Tag 8A "00"
- [ ] **Step 3**: 自评清单
  - ☐ Set AcKey 模态可保存
  - ☐ ARQC=on 时 Verified 路径走通
  - ☐ ARQC=on + 故意篡改 9F26 → Failed 路径，Tag 8A=Failure ARC
  - ☐ ARQC=off 不动 Bit55
  - ☐ 既有 Auto / Plugin / SaveLog 路径不退化（plugin 仍 disabled）

---

## Risk Register

| # | 风险 | 缓解 |
|---|---|---|
| 1 | EMV 算法测试向量不准 | self-pinned + TODO 标 EMV Book 2 公开向量 |
| 2 | UDK CVN 多版本（MC/Amex 走不同算法） | 固定 Visa CVN10；其它 CVN 留 enum 扩展点 |
| 3 | TlvParser 默认 ffAsNull=true 把 0xFF 当 null | Bit55Mutator 明确 ffAsNull=false |
| 4 | TlvSerializer 不存在 | Bit55Mutator 内私有实现，避免新依赖 |
| 5 | `core/nac` 依赖 `core/storage`（已在 build.gradle.kts） | 已确认 build deps OK |

---

## Out of Scope（再次列）

- Set Factor UI 模态（DAO 已有）
- ARPC Method 2
- MC CVN16 / Amex / 其它 CVN
- CDOL1 自定义重组（用 Bit55 已带的 tag）
- Plugin SPI / SaveLog / RS232 / Recv-Ascii / Recv-Hex / 持久化字段
