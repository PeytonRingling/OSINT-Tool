package vip.ringling.recon.domain

import vip.ringling.recon.data.lab.LinkTracer

/** Which Lab tool reads a piece of pasted text. */
enum class LabTool(val title: String) { LINK("Link"), MESSAGE("Message"), HEADERS("E-mail headers"), DECODE("Code"), QR("QR code"), PHOTO("Clean a photo"), PASSWORD("Password") }

object LabRouter {
    private val header = Regex("(?im)^(received|from|to|subject|date|return-path|reply-to|message-id|mime-version|delivered-to|dkim-signature|authentication-results|received-spf|x-[a-z-]+):")
    private val site = Regex("""(?i)^(?:[a-z0-9-]+\.)+[a-z]{2,}(?:[:/?#]\S*)?$""")

    /** Null for nothing. Anything that isn't clearly something else is a message, which is checked on the phone. */
    fun detect(raw: String): LabTool? {
        val t = raw.trim()
        if (t.isEmpty()) return null
        val names = header.findAll(t).map { it.groupValues[1].lowercase() }.toSet()
        if ("received" in names || (names.size >= 3 && "from" in names)) return LabTool.HEADERS
        if (t.any { it.isWhitespace() }) return LabTool.MESSAGE
        if (IncomingText.isLink(t)) return LabTool.LINK
        if (LabDecoder.run(t).any { it.label != "ROT13" }) return LabTool.DECODE
        if (site.matches(t) && LinkTracer.normalize(t) != null) return LabTool.LINK
        return LabTool.MESSAGE
    }
}
