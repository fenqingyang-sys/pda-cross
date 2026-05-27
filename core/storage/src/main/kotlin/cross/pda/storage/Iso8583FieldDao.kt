package cross.pda.storage

import cross.pda.iso8583.BitSpec

/**
 * CRUD wrapper around `t_iso8583` for a given profile id.
 *
 * [loadProfile] materializes the rows into an [Iso8583FieldProfile];
 * [saveProfile] replaces all rows for a paramid atomically (delete
 * then insert, inside a single [Database.withTransaction]). Row
 * ordering mirrors the original PDA query `ORDER BY abs(bitno) ASC`.
 *
 * `t_iso8583` does not store wire encodings; [loadProfile] re-derives
 * them from `datatype` via [EnumMappers.defaultDataEncoding] and
 * [EnumMappers.defaultLengthEncoding]. A `BitSpec` saved with
 * non-default encodings therefore round-trips to the default — a
 * deliberate lossy projection that matches the original program's
 * behaviour.
 */
class Iso8583FieldDao(private val database: Database) {

    fun loadProfile(paramId: Int): Iso8583FieldProfile = database.withLock {
        var mtiSpec: BitSpec? = null
        val fields = LinkedHashMap<Int, BitSpec>()

        database.connection
            .prepareStatement(
                "SELECT bitno, datatype, lenattr, maxlen, name, align, padding " +
                    "FROM t_iso8583 WHERE paramid = ? ORDER BY abs(bitno) ASC"
            )
            .use { ps ->
                ps.setInt(1, paramId)
                ps.executeQuery().use { rs ->
                    while (rs.next()) {
                        val bit = rs.getInt(1)
                        val datatypeCode = rs.getInt(2)
                        val spec = BitSpec(
                            dataType = EnumMappers.codeToDataType(datatypeCode),
                            lengthType = EnumMappers.codeToLengthType(rs.getInt(3)),
                            maxLength = rs.getInt(4),
                            dataEncoding = EnumMappers.defaultDataEncoding(datatypeCode),
                            lengthEncoding = EnumMappers.defaultLengthEncoding(datatypeCode),
                            name = rs.getString(5) ?: "",
                            alignment = EnumMappers.codeToAlignment(rs.getInt(6)),
                            padding = rs.getString(7) ?: "",
                        )
                        when (bit) {
                            0 -> mtiSpec = spec
                            1 -> {
                                // Bit 1 is the secondary-bitmap flag; ignore if a stray row
                                // exists (shouldn't happen for data imported via .dmp, but
                                // guards hand-edited DBs).
                            }
                            else -> fields[bit] = spec
                        }
                    }
                }
            }
        Iso8583FieldProfile(mtiSpec = mtiSpec, fields = fields)
    }

    /**
     * Replaces all existing `t_iso8583` rows for [paramId] with [profile],
     * atomically inside a single transaction.
     */
    fun saveProfile(paramId: Int, profile: Iso8583FieldProfile) {
        database.withTransaction {
            deleteProfile(paramId)
            profile.mtiSpec?.let { insertRow(paramId, bit = 0, spec = it) }
            for ((bit, spec) in profile.fields) {
                insertRow(paramId, bit = bit, spec = spec)
            }
        }
    }

    /**
     * Remove every `t_iso8583` row with the given [paramId].
     *
     * Runs a single `DELETE`; standalone callers who want the operation
     * to be atomic alongside other writes should wrap the call in
     * [Database.withTransaction] themselves. [saveProfile] already does.
     */
    fun deleteProfile(paramId: Int): Unit = database.withLock {
        database.connection
            .prepareStatement("DELETE FROM t_iso8583 WHERE paramid = ?")
            .use { ps ->
                ps.setInt(1, paramId)
                ps.executeUpdate()
            }
    }

    private fun insertRow(paramId: Int, bit: Int, spec: BitSpec) {
        database.connection
            .prepareStatement(
                "INSERT INTO t_iso8583 " +
                    "(paramid, bitno, datatype, lenattr, maxlen, name, align, padding) " +
                    "VALUES (?, ?, ?, ?, ?, ?, ?, ?)"
            )
            .use { ps ->
                ps.setInt(1, paramId)
                ps.setInt(2, bit)
                ps.setInt(3, EnumMappers.dataTypeToCode(spec.dataType))
                ps.setInt(4, EnumMappers.lengthTypeToCode(spec.lengthType))
                ps.setInt(5, spec.maxLength)
                ps.setString(6, spec.name)
                ps.setInt(7, EnumMappers.alignmentToCode(spec.alignment))
                ps.setString(8, spec.padding)
                ps.executeUpdate()
            }
    }
}
