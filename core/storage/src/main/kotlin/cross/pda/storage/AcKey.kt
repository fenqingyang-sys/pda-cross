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
