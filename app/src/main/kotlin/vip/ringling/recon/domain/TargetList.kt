package vip.ringling.recon.domain

/** What a pasted list of targets turned into. Nothing is dropped silently: [skipped] says which entries won't run and why. */
data class TargetList(val inputs: List<ScanInput>, val skipped: List<Skipped>) {
    data class Skipped(val text: String, val reason: String)

    companion object {
        /** Each target is several lookups, run one after another. */
        const val MAX = 25

        private val separators = Regex("[\\n\\r,;\\t]+")
        private val spaces = Regex("\\s+")

        /** One target per line, or separated by commas or semicolons. A run of e-mails or domains on one line works too. */
        fun parse(text: String): TargetList {
            val inputs = LinkedHashMap<String, ScanInput>()
            val skipped = mutableListOf<Skipped>()
            for (piece in text.split(separators).map { it.trim() }.filter { it.isNotEmpty() }.flatMap(::split)) {
                val type = InputDetector.detect(piece)
                val reason = when {
                    type == null -> "not recognized"
                    type.countsOnly -> "areas run one at a time"
                    else -> null
                }
                if (type == null || reason != null) { skipped += Skipped(piece, reason.orEmpty()); continue }
                val input = ScanInput(InputDetector.normalize(piece, type), type)
                val key = "${type.name}:" + if (type == InputType.WALLET) input.raw else input.raw.lowercase() // BTC addresses are case-sensitive
                if (key in inputs) continue
                if (inputs.size == MAX) skipped += Skipped(piece, "over the limit of $MAX") else inputs[key] = input
            }
            return TargetList(inputs.values.toList(), skipped)
        }

        /** Spaces belong to phone numbers and to names, so a line is only cut at them when every part is unmistakably a target of its own. */
        private fun split(line: String): List<String> {
            if (InputDetector.detect(line) != null) return listOf(line)
            val parts = line.split(spaces)
            val clear = parts.all { p -> InputDetector.detect(p).let { it != null && (it != InputType.USERNAME || p.startsWith("@")) } }
            return if (clear) parts else listOf(line)
        }
    }
}
