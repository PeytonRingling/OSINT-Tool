package vip.ringling.recon.domain

/** Which law the letter names. The user picks: Recon doesn't know or guess where they live. */
enum class PrivacyLaw(val label: String) { NONE("Any place"), EU_UK("EU or UK"), CALIFORNIA("California") }

/**
 * A letter asking a company to delete what it holds. Written on the phone from what the user typed; the user sends it from their own mail app.
 * Deadlines: GDPR Article 12(3), one month; California Civil Code 1798.105 and 1798.130, 45 days.
 */
data class DeletionRequest(
    val company: String,
    /** A people-search company: asks for the listing to go. Otherwise asks for the account to be closed. */
    val broker: Boolean,
    val name: String = "", val email: String = "", val username: String = "", val link: String = "",
    val law: PrivacyLaw = PrivacyLaw.NONE,
) {
    val subject: String get() = if (broker) "Request to remove my listing and delete my data" else "Request to close my account and delete my data"

    val body: String get() = buildList {
        add("Hello,")
        add(if (broker) "Please remove every listing about me from $company and delete the personal data you hold about me." else "Please close my $company account and delete the personal data you hold about me.")
        listOf("Name" to name, "E-mail address" to email, "Username" to username, (if (broker) "Listing" else "Profile") to link)
            .filter { it.second.isNotBlank() }.joinToString("\n") { (label, value) -> "$label: ${value.trim()}" }.takeIf { it.isNotEmpty() }?.let(::add)
        when (law) {
            PrivacyLaw.NONE -> add("Please tell me when this is done, or why you can't do it.")
            PrivacyLaw.EU_UK -> add("I make this request under Article 17 of the GDPR" + (if (broker) ", and I object to any further use of my data under Article 21" else "") + ". Please answer within one month, as Article 12(3) requires.")
            PrivacyLaw.CALIFORNIA -> add("I am a California resident and make this request under the California Consumer Privacy Act (Civil Code 1798.105)." + (if (broker) " Please also stop selling and sharing my data (1798.120)." else "") + " Please answer within 45 days.")
        }
        add("If you have to confirm who I am, please ask only for what you need for that.")
        add(if (name.isBlank()) "Thank you" else "Thank you,\n${name.trim()}")
    }.joinToString("\n\n")

    companion object {
        /** A web search for where to send it. It names the company only, never the user. */
        fun contactSearch(company: String): String = "https://duckduckgo.com/?q=" + java.net.URLEncoder.encode("$company privacy contact e-mail delete my data", "UTF-8")
    }
}
