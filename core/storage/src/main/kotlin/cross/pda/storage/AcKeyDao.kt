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

    fun listAll(): List<AcKey> = database.withLock {
        val out = mutableListOf<AcKey>()
        database.connection.prepareStatement(
            "SELECT pan, type, data, comment FROM t_ackey ORDER BY pan ASC",
        ).use { ps ->
            ps.executeQuery().use { rs ->
                while (rs.next()) out.add(rowToAcKey(rs))
            }
        }
        out
    }

    fun findByPanLongestPrefix(pan: String): AcKey? = database.withLock {
        database.connection.prepareStatement(
            """
            SELECT pan, type, data, comment FROM t_ackey
            WHERE pan = SUBSTR(?, 1, LENGTH(pan))
            ORDER BY LENGTH(pan) DESC LIMIT 1
            """.trimIndent(),
        ).use { ps ->
            ps.setString(1, pan)
            ps.executeQuery().use { rs ->
                if (rs.next()) rowToAcKey(rs) else null
            }
        }
    }

    fun upsert(key: AcKey): Unit = database.withLock {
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

    fun delete(pan: String): Unit = database.withLock {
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
                padding = Padding.NO_PADDING,
            )
            return Hex.encode(cipher.copyOfRange(0, 3), uppercase = true)
        }
    }
}
