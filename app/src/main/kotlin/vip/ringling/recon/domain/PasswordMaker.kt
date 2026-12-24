package vip.ringling.recon.domain

import java.security.SecureRandom
import kotlin.math.log2
import kotlin.random.Random
import kotlin.random.asKotlinRandom

/** Random passwords, made on the phone and kept nowhere. */
object PasswordMaker {
    const val MIN = 12
    const val MAX = 40
    const val DEFAULT = 20

    // No I, l, 1, O or 0: they are easy to mix up when a password has to be typed from another screen.
    private const val LOWER = "abcdefghijkmnopqrstuvwxyz"
    private const val UPPER = "ABCDEFGHJKLMNPQRSTUVWXYZ"
    private const val DIGITS = "23456789"
    private const val SYMBOLS = "!@#$%&*-_=+?"

    private fun sets(symbols: Boolean) = listOfNotNull(LOWER, UPPER, DIGITS, SYMBOLS.takeIf { symbols })

    /** Has at least one character of every kind, since many sites insist on it. Drawn again until it does, which keeps every such password equally likely. */
    fun make(length: Int = DEFAULT, symbols: Boolean = true, random: Random = SecureRandom().asKotlinRandom()): String {
        val sets = sets(symbols); val all = sets.joinToString("")
        val n = length.coerceIn(MIN, MAX)
        while (true) {
            val p = String(CharArray(n) { all[random.nextInt(all.length)] })
            if (sets.all { s -> p.any { it in s } }) return p
        }
    }

    /** Bits of randomness, rounded down. */
    fun bits(length: Int, symbols: Boolean): Int = (length * log2(sets(symbols).sumOf { it.length }.toDouble())).toInt()
}
