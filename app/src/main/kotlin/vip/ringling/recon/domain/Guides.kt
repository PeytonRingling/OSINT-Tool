package vip.ringling.recon.domain

/** One thing to do. [link] is always an official page. */
data class GuideStep(val title: String, val text: String, val link: Link? = null)

data class Guide(val id: String, val title: String, val summary: String, val steps: List<GuideStep>)

/**
 * What to do after something went wrong, in the order that limits the damage. Written for the United States, from FTC, FCC, IRS and USA.gov pages
 * (looked up in December 2026). Nothing here is sent anywhere. Ticks are stored by position: only ever ADD steps at the end of a guide.
 */
object Guides {
    private val identityTheft = Link("IdentityTheft.gov", "https://www.identitytheft.gov/")
    private val reportFraud = Link("ReportFraud.ftc.gov", "https://reportfraud.ftc.gov/")
    private val freeze = Link("Freeze pages on USA.gov", "https://www.usa.gov/credit-freeze")
    private val hacked = Link("FTC: hacked account help", "https://consumer.ftc.gov/consumer-alerts/2024/10/email-or-social-media-hacked-heres-what-do")
    private val scammed = Link("FTC: if you were scammed", "https://consumer.ftc.gov/articles/what-do-if-you-were-scammed")

    val all = listOf(
        Guide("clicked", "I clicked a bad link", "Or opened an attachment, or typed something into a fake page.", listOf(
            GuideStep("Close the page", "Don't type anything else, and don't call a number it shows. Delete anything it downloaded without opening it."),
            GuideStep("Change any password you typed", "Go to the real site yourself, not through the message. Change it everywhere else you used it too."),
            GuideStep("Turn on two-step sign-in", "A stolen password is then not enough on its own. If you gave away a sign-in code, also sign out every device in the account's security settings."),
            GuideStep("Call your bank if you gave card or account details", "Use the number on the back of your card and ask for a new one."),
            GuideStep("Scan the device", "Run your security software, or Play Protect on Android, and remove anything you didn't install."),
            GuideStep("Report it", "Forward a scam text to 7726 (SPAM) and report the scam to the FTC.", reportFraud),
        )),
        Guide("hacked", "Someone is in my account", "Sign-ins you don't recognize, or you're locked out.", listOf(
            GuideStep("Get back in", "Use the service's own account recovery. Never pay anyone who offers to do it for you.", hacked),
            GuideStep("Change the password and sign out everywhere", "Use a new one you've never used. Signing out every device ends the intruder's session."),
            GuideStep("Check the recovery e-mail and phone number", "Remove any that aren't yours, or they can get straight back in."),
            GuideStep("Look for forwarding rules and linked apps", "In e-mail, delete forwarding rules you didn't make. In any account, remove apps you don't know."),
            GuideStep("Turn on two-step sign-in", "Use a passkey or an authenticator app where you can."),
            GuideStep("Secure accounts that reset through it", "If it was your e-mail, change your bank and other important passwords next."),
            GuideStep("Warn your contacts", "Messages asking for money or codes may have gone out in your name."),
        )),
        Guide("card", "My card or bank details leaked", "In a breach, or because you gave them to someone.", listOf(
            GuideStep("Call the bank or card issuer", "Use the number on the card or statement. Ask them to block it and send a new one."),
            GuideStep("Go through recent payments", "Dispute anything you don't recognize, small test payments included."),
            GuideStep("Turn on payment alerts", "Most banks can notify you of every charge."),
            GuideStep("Change the bank password", "Do this if the login may have leaked too, and turn on two-step sign-in."),
            GuideStep("Report misuse", "If money was taken or an account was opened, this makes a recovery plan and an official report.", identityTheft),
        )),
        Guide("identity", "My SSN or ID leaked", "Social Security number, driver's license or passport.", listOf(
            GuideStep("Freeze your credit at all three bureaus", "Equifax, Experian and TransUnion, each on its own. It's free, doesn't affect your score, and stops most new accounts in your name.", freeze),
            GuideStep("Get an IRS Identity Protection PIN", "Nobody can then file a tax return with your number. It's free and changes every year.", Link("IRS: about the IP PIN", "https://www.irs.gov/identity-theft-fraud-scams/frequently-asked-questions-about-the-identity-protection-personal-identification-number-ip-pin")),
            GuideStep("Read your credit reports", "They are free. Look for accounts and addresses you don't know.", Link("AnnualCreditReport.com", "https://www.annualcreditreport.com/")),
            GuideStep("Tell whoever issued the ID", "For a license, ask the state's driver licensing office whether to replace it. For a passport, ask the State Department."),
            GuideStep("If it has been used, report it", "This makes a recovery plan and an official identity theft report.", identityTheft),
            GuideStep("Expect calls that sound real", "A caller who knows your number isn't proven to be your bank or the government. Hang up and call back on a number you look up."),
        )),
        Guide("sim", "My phone suddenly has no service", "A thief may have moved your number to their SIM.", listOf(
            GuideStep("Call your carrier from another phone", "Say you suspect a SIM swap or port-out, and ask them to give the number back to you.", Link("FCC: port-out fraud", "https://www.fcc.gov/consumers/scam-alert/port-out-fraud-targets-your-private-accounts")),
            GuideStep("Warn your bank", "Codes sent by text now go to the thief. Ask the bank to watch or block the account."),
            GuideStep("Change your e-mail password first", "Then every account that sends its codes by text."),
            GuideStep("Lock the number", "Ask for the carrier's free lock against SIM changes and port-outs, and set an account PIN."),
            GuideStep("Move off text codes", "Use an authenticator app or a passkey, so your number can't open accounts any more."),
            GuideStep("Report it", "File a police report if money is gone, and report identity theft to the FTC.", identityTheft),
        )),
        Guide("paid", "I paid a scammer", "How you paid decides who can stop it. Be quick.", listOf(
            GuideStep("Contact whoever moved the money", "Card, bank, wire service, payment app or gift card company. Say it was fraud and ask them to reverse it.", scammed),
            GuideStep("Stop talking to them", "Don't send more to \"release\" what you paid. Keep the messages, numbers and receipts."),
            GuideStep("Secure what you shared", "Change passwords you gave them. Remove any remote-access app they had you install."),
            GuideStep("Report it", "To the FTC, and to the police if you lost money.", reportFraud),
            GuideStep("Ignore offers to get it back", "Anyone who asks for a fee to recover your money is running the next scam."),
        )),
        Guide("lost", "My phone is lost or stolen", "Lock it before anything else.", listOf(
            GuideStep("Lock it from another device", "Try to find it, mark it as lost, and erase it if you can't get it back.", Link("Find an Android phone", "https://www.google.com/android/find")),
            GuideStep("Call your carrier", "Have the line suspended, so codes sent by text don't reach the thief."),
            GuideStep("Change your main passwords", "Your Google or Apple account and your e-mail first, then your bank."),
            GuideStep("Remove the phone from your accounts", "Sign it out in each account's list of devices, and take cards out of its wallet."),
            GuideStep("Report a theft to the police", "Your insurer and carrier may ask for the report."),
        )),
        Guide("spied", "Someone may be spying on my phone", "A partner, relative or anyone who has held it.", listOf(
            GuideStep("Talk to someone who knows this first", "If it could be someone close to you, removing an app can tip them off and make things worse. Use a phone they have never held. In the US the hotline is 1-800-799-7233, or text START to 88788.", Link("National Domestic Violence Hotline", "https://www.thehotline.org/")),
            GuideStep("Run the phone check-up", "It's on Recon's home screen. Look for apps you don't know that read the screen, hide their icon or didn't come from a store."),
            GuideStep("Keep a record before you change anything", "Write down what you noticed and when, and photograph the screens with another device. Removing an app can erase the proof."),
            GuideStep("Decide how to get rid of it", "A new phone with a new account is the safest. A factory reset usually works too. Don't restore an old backup: it can bring the app back.", Link("FTC: what to know about stalkerware", "https://consumer.ftc.gov/articles/stalkerware-what-know")),
            GuideStep("Lock the phone", "Set a new screen lock nobody can guess, and remove fingerprints and faces that aren't yours."),
            GuideStep("Change your passwords from another device", "Your Google or Apple account first. Sign out devices you don't know, and check who can see your location."),
        )),
    )

    fun find(id: String?): Guide? = all.firstOrNull { it.id == id }

    private val ids = setOf("social security numbers", "government issued ids", "passport numbers", "driver's licenses", "drivers licenses", "national ids", "tax file numbers")
    private val money = setOf("credit cards", "credit card cvv", "bank account numbers")

    /** The guide that fits what a breach leaked: only for data that needs more than a new password. */
    fun forLeak(classes: List<String>): Guide? {
        val c = classes.map { it.lowercase() }
        return when { c.any { it in ids } -> find("identity"); c.any { it in money } -> find("card"); else -> null }
    }
}
