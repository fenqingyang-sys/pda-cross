package cross.pda.crypto

/**
 * Supported block-cipher modes.
 *
 * `ECB` encrypts each block independently and must never be given an IV.
 * `CBC` chains blocks and requires a fresh IV of exactly one block in size.
 * The enum name matches the JCA mode token used in transformation strings.
 */
enum class CipherMode {
    ECB,
    CBC,
}
