package vip.ringling.recon.domain

/** The registrable ("organisational") part of a host name. One rule for every feature, so they can't disagree about what counts as the same site. */
object DomainNames {
    private val secondLevel = setOf("co", "com", "org", "net", "gov", "gob", "ac", "edu", "or", "ne", "go")

    /** "login.example.co.uk" -> ("example", "co.uk"); null when there is no registrable part. Second-level suffixes are assumed only under two-letter TLDs. */
    fun split(host: String): Pair<String, String>? {
        val labels = host.lowercase().trim('.').split('.').filter { it.isNotEmpty() }
        if (labels.size < 2) return null
        val two = labels.size >= 3 && labels.last().length == 2 && labels[labels.size - 2] in secondLevel
        return if (two) labels[labels.size - 3] to labels.takeLast(2).joinToString(".") else labels[labels.size - 2] to labels.last()
    }

    /** "login.example.co.uk" -> "example.co.uk"; a name without a registrable part comes back unchanged. */
    fun registrable(host: String): String = split(host)?.let { (name, suffix) -> "$name.$suffix" } ?: host.lowercase().trim('.')
}
