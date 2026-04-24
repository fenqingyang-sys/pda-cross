package cross.pda.nac.rules

/**
 * Thrown when a `t_rsprule` row cannot be interpreted — e.g. `data` is not
 * valid hex, or a declared length is negative. Ignoring the row silently
 * would mask real data corruption, so we fail fast with a message that
 * identifies the offending value.
 */
class MatchException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)
