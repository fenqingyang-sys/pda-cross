package cross.pda.storage

/**
 * Thrown by [TemplateImportExport.fromJson] when the supplied text
 * isn't valid JSON or is missing a required field. Catch this at the
 * UI boundary to render a user-friendly error (V11 l10n keys
 * `tpl.import.invalidFile`, `tpl.import.dbError`).
 */
class TemplateImportException(message: String) : RuntimeException(message)

/**
 * Hand-rolled JSON I/O for [TemplateSnapshot]. Hand-written rather
 * than via `kotlinx.serialization` because the storage module has no
 * JSON dependency today and the schema is tiny (5 fields, no nested
 * polymorphism); pulling in a dep + plugin chain is overkill.
 *
 * Wire format (V11 compatibility — see `01 §3.8` + `03 §2.2`):
 * ```json
 * {
 *   "version": 1,
 *   "paramid": 5,
 *   "funcs": [
 *     {
 *       "func_code": "PROXY_LEFT_PORT",
 *       "params": [
 *         {"name": "host", "value": "127.0.0.1"},
 *         {"name": "port", "value": "8000"}
 *       ]
 *     }
 *   ]
 * }
 * ```
 *
 * `value` may be JSON null (preserves V11's NULL vs "" distinction).
 * `version` is bumped only if the wire format itself changes; missing
 * version is tolerated for forward compatibility but logged via the
 * import-time validators if we ever need stricter checks.
 */
object TemplateImportExport {

    private const val VERSION: Int = 1

    // ---- export -----------------------------------------------------------

    fun toJson(snapshot: TemplateSnapshot): String = buildString {
        append("{")
        append("\"version\":").append(VERSION).append(',')
        append("\"paramid\":").append(snapshot.paramid).append(',')
        append("\"funcs\":[")
        snapshot.funcs.forEachIndexed { i, entry ->
            if (i > 0) append(',')
            append("{")
            append("\"func_code\":").append(quote(entry.funcCode)).append(',')
            append("\"params\":[")
            entry.params.forEachIndexed { j, nv ->
                if (j > 0) append(',')
                append("{")
                append("\"name\":").append(quote(nv.name)).append(',')
                append("\"value\":").append(if (nv.value == null) "null" else quote(nv.value))
                append("}")
            }
            append("]")
            append("}")
        }
        append("]")
        append("}")
    }

    // ---- import -----------------------------------------------------------

    fun fromJson(text: String): TemplateSnapshot {
        val parser = JsonParser(text)
        val root = try {
            parser.parseValue()
        } catch (e: JsonParseException) {
            throw TemplateImportException("Invalid template JSON: ${e.message}")
        }
        parser.skipWhitespace()
        if (!parser.atEnd()) {
            throw TemplateImportException("Invalid template JSON: trailing data after root object")
        }
        if (root !is Map<*, *>) {
            throw TemplateImportException("Invalid template JSON: root must be an object")
        }
        val paramid = root["paramid"]
            ?: throw TemplateImportException("Missing required field: paramid")
        val paramidLong = (paramid as? Number)?.toLong()
            ?: throw TemplateImportException("Field 'paramid' must be a number, got ${paramid::class.simpleName}")
        val funcsRaw = root["funcs"]
            ?: throw TemplateImportException("Missing required field: funcs")
        val funcsList = (funcsRaw as? List<*>)
            ?: throw TemplateImportException("Field 'funcs' must be an array")

        val funcs = funcsList.mapIndexed { idx, raw ->
            val obj = (raw as? Map<*, *>)
                ?: throw TemplateImportException("funcs[$idx] must be an object")
            val funcCode = obj["func_code"] as? String
                ?: throw TemplateImportException("funcs[$idx] missing required field: func_code")
            val paramsRaw = obj["params"]
                ?: throw TemplateImportException("funcs[$idx] missing required field: params")
            val paramsList = (paramsRaw as? List<*>)
                ?: throw TemplateImportException("funcs[$idx].params must be an array")
            val params = paramsList.mapIndexed { pidx, p ->
                val po = (p as? Map<*, *>)
                    ?: throw TemplateImportException("funcs[$idx].params[$pidx] must be an object")
                val name = po["name"] as? String
                    ?: throw TemplateImportException("funcs[$idx].params[$pidx] missing required field: name")
                val value = po["value"]
                if (value != null && value !is String) {
                    throw TemplateImportException(
                        "funcs[$idx].params[$pidx].value must be a string or null"
                    )
                }
                NameValue(name = name, value = value as String?)
            }
            TemplateFuncEntry(funcCode = funcCode, params = params)
        }
        return TemplateSnapshot(paramid = paramidLong, funcs = funcs)
    }

    // ---- helpers ----------------------------------------------------------

    private fun quote(s: String): String = buildString(s.length + 2) {
        append('"')
        s.forEach { c ->
            when (c) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                '\b' -> append("\\b")
                '' -> append("\\f")
                else -> if (c.code < 0x20) {
                    append("\\u").append(c.code.toString(16).padStart(4, '0'))
                } else {
                    append(c)
                }
            }
        }
        append('"')
    }
}

// ---- minimal JSON parser ----------------------------------------------------

private class JsonParseException(message: String) : RuntimeException(message)

/**
 * Tiny recursive-descent JSON parser. Returns plain Kotlin types:
 *   object → `Map<String, Any?>` (LinkedHashMap, key order preserved)
 *   array  → `List<Any?>`
 *   string → `String`
 *   number → `Long` if it fits, otherwise `Double`
 *   bool   → `Boolean`
 *   null   → Kotlin `null`
 *
 * Internal-only — exposed surface stays the [TemplateImportExport]
 * façade. Sufficient for V11's template wire format, no support for
 * comments / trailing commas / NaN / unicode surrogate pairs (the
 * format is ASCII-safe and machine-emitted).
 */
private class JsonParser(private val src: String) {
    private var pos: Int = 0

    fun atEnd(): Boolean = pos >= src.length

    fun skipWhitespace() {
        while (pos < src.length && src[pos].isWhitespace()) pos++
    }

    fun parseValue(): Any? {
        skipWhitespace()
        if (atEnd()) throw JsonParseException("unexpected end of input")
        return when (val c = src[pos]) {
            '{' -> parseObject()
            '[' -> parseArray()
            '"' -> parseString()
            't', 'f' -> parseBoolean()
            'n' -> parseNull()
            '-', in '0'..'9' -> parseNumber()
            else -> throw JsonParseException("unexpected character '$c' at $pos")
        }
    }

    private fun parseObject(): Map<String, Any?> {
        expect('{')
        val out = linkedMapOf<String, Any?>()
        skipWhitespace()
        if (peek() == '}') { pos++; return out }
        while (true) {
            skipWhitespace()
            if (peek() != '"') throw JsonParseException("expected string key at $pos")
            val key = parseString()
            skipWhitespace()
            expect(':')
            val value = parseValue()
            out[key] = value
            skipWhitespace()
            when (val c = peek()) {
                ',' -> { pos++; continue }
                '}' -> { pos++; return out }
                else -> throw JsonParseException("expected ',' or '}' at $pos, got '$c'")
            }
        }
    }

    private fun parseArray(): List<Any?> {
        expect('[')
        val out = mutableListOf<Any?>()
        skipWhitespace()
        if (peek() == ']') { pos++; return out }
        while (true) {
            out += parseValue()
            skipWhitespace()
            when (val c = peek()) {
                ',' -> { pos++; continue }
                ']' -> { pos++; return out }
                else -> throw JsonParseException("expected ',' or ']' at $pos, got '$c'")
            }
        }
    }

    private fun parseString(): String {
        expect('"')
        val sb = StringBuilder()
        while (true) {
            if (atEnd()) throw JsonParseException("unterminated string")
            val c = src[pos++]
            when {
                c == '"' -> return sb.toString()
                c == '\\' -> {
                    if (atEnd()) throw JsonParseException("unterminated escape")
                    val esc = src[pos++]
                    when (esc) {
                        '"', '\\', '/' -> sb.append(esc)
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'b' -> sb.append('\b')
                        'f' -> sb.append('')
                        'u' -> {
                            if (pos + 4 > src.length) throw JsonParseException("bad \\u escape")
                            val hex = src.substring(pos, pos + 4)
                            pos += 4
                            sb.append(hex.toInt(16).toChar())
                        }
                        else -> throw JsonParseException("bad escape '\\$esc'")
                    }
                }
                else -> sb.append(c)
            }
        }
    }

    private fun parseNumber(): Any {
        val start = pos
        if (peek() == '-') pos++
        while (!atEnd() && src[pos] in '0'..'9') pos++
        var isDouble = false
        if (!atEnd() && src[pos] == '.') {
            isDouble = true
            pos++
            while (!atEnd() && src[pos] in '0'..'9') pos++
        }
        if (!atEnd() && (src[pos] == 'e' || src[pos] == 'E')) {
            isDouble = true
            pos++
            if (!atEnd() && (src[pos] == '+' || src[pos] == '-')) pos++
            while (!atEnd() && src[pos] in '0'..'9') pos++
        }
        val raw = src.substring(start, pos)
        return if (isDouble) raw.toDouble() else raw.toLongOrNull() ?: raw.toDouble()
    }

    private fun parseBoolean(): Boolean {
        if (src.regionMatches(pos, "true", 0, 4)) { pos += 4; return true }
        if (src.regionMatches(pos, "false", 0, 5)) { pos += 5; return false }
        throw JsonParseException("expected boolean at $pos")
    }

    private fun parseNull(): Any? {
        if (src.regionMatches(pos, "null", 0, 4)) { pos += 4; return null }
        throw JsonParseException("expected null at $pos")
    }

    private fun expect(ch: Char) {
        if (atEnd() || src[pos] != ch) {
            throw JsonParseException("expected '$ch' at $pos, got '${peek()}'")
        }
        pos++
    }

    private fun peek(): Char = if (atEnd()) ' ' else src[pos]
}
