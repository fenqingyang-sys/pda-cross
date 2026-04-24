package cross.pda.storage

/**
 * Classify a single `.dmp` line per the legacy PDA parser (reports/09 §3).
 *
 * Rules, applied to the trimmed line:
 * - empty, `#...`, `//...` → [DmpLine.Ignore]
 * - `NN,...` where the first two chars are digits:
 *   - `00` → Ignore
 *   - `01` → [DmpLine.ProfileHeader]; empty/missing name becomes `"New Parameter"`;
 *     malformed id (non-numeric) falls back to Ignore
 *   - `02` → [DmpLine.Sql] with profile-id substitution enabled
 *   - `03` → [DmpLine.Sql] with profile-id substitution disabled
 *   - anything else → Ignore (the original parser silently drops these)
 * - any other line → [DmpLine.Sql] with substitution enabled (the
 *   "bare SQL" default, `code=2` in the disassembly)
 */
fun classify(line: String): DmpLine {
    val trimmed = line.trim()
    if (trimmed.isEmpty()) return DmpLine.Ignore
    if (trimmed.startsWith("#") || trimmed.startsWith("//")) return DmpLine.Ignore

    val hasControlCode = trimmed.length >= 3 &&
        trimmed[0].isDigit() &&
        trimmed[1].isDigit() &&
        trimmed[2] == ','

    if (!hasControlCode) {
        return DmpLine.Sql(text = trimmed, substituteProfileId = true)
    }

    val code = trimmed.substring(0, 2).toInt()
    val payload = trimmed.substring(3)

    return when (code) {
        0 -> DmpLine.Ignore
        1 -> parseProfileHeader(payload)
        2 -> DmpLine.Sql(text = payload, substituteProfileId = true)
        3 -> DmpLine.Sql(text = payload, substituteProfileId = false)
        else -> DmpLine.Ignore
    }
}

private fun parseProfileHeader(payload: String): DmpLine {
    // Payload shape: "<oldId>" or "<oldId>,<name>". Name may be empty.
    val comma = payload.indexOf(',')
    val idPart: String
    val namePart: String
    if (comma < 0) {
        idPart = payload
        namePart = ""
    } else {
        idPart = payload.substring(0, comma)
        namePart = payload.substring(comma + 1)
    }
    val oldId = idPart.trim().toIntOrNull() ?: return DmpLine.Ignore
    val trimmedName = namePart.trim()
    val name = if (trimmedName.isEmpty()) DEFAULT_PROFILE_NAME else trimmedName
    return DmpLine.ProfileHeader(oldId = oldId, name = name)
}

private const val DEFAULT_PROFILE_NAME: String = "New Parameter"
