package cross.pda.emvtlv.dict

import java.io.BufferedReader
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets

/**
 * Tiny TSV reader shared by the dict loaders. Skips the header row, ignores
 * blank lines, splits each remaining line on '\t' (no quoting). The dict
 * files we ship are generated from JSON dumps so they never contain literal
 * tabs/newlines inside cells — we keep the parser deliberately strict.
 */
internal object TsvReader {

    fun readResource(path: String): List<List<String>> {
        val stream = this::class.java.getResourceAsStream(path)
            ?: error("missing classpath resource: $path")
        return BufferedReader(InputStreamReader(stream, StandardCharsets.UTF_8)).use { reader ->
            val rows = mutableListOf<List<String>>()
            var first = true
            for (line in reader.lineSequence()) {
                if (first) {
                    first = false
                    continue // header
                }
                if (line.isEmpty()) continue
                rows.add(line.split('\t'))
            }
            rows
        }
    }
}
