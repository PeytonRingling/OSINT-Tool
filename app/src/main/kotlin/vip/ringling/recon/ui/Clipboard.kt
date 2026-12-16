package vip.ringling.recon.ui

import android.content.ClipData
import android.os.PersistableBundle

/** Plain-text clip flagged sensitive, so Android 13+ keeps it out of the clipboard preview and history. Every copy in Recon goes through this. */
fun sensitiveClip(label: String, text: String): ClipData = ClipData.newPlainText(label, text).apply {
    // ClipDescription.EXTRA_IS_SENSITIVE (API 33) by value: older Android ignores the extra.
    description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
}
