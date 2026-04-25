package cross.pda.storage

/**
 * One row of `t_rsprule` — a request-matching rule that selects a
 * response dataset ([dataId]) when an incoming message matches on
 * `(msgCode, procCode, bitNo, criteria, offset, value)`.
 *
 * Field order mirrors the real-DB column order:
 * `(paramid, msgcode, procode, bitno, offset, length, criteria, value, dataid)`.
 *
 * `criteria` is an integer code (Normal / Bitmap / ExtraBit — see
 * `reports/12 §6`). A dedicated enum will be introduced when the NAC
 * engine is ported; the raw int is exposed here for now so that the
 * `.dmp` importer and editor can round-trip unchanged.
 */
data class RspRule(
    val paramId: Int,
    val msgCode: String,
    val procCode: String,
    val bitNo: Int,
    val offset: Int,
    val length: Int,
    val criteria: Int,
    val value: String,
    val dataId: Int,
)
