package com.lumendesk.stream.privacy

import java.util.Locale

/**
 * Automatically pauses screen capture & hides the ring when sensitive banking, UPI/payment,
 * or password-manager apps open — resuming seamlessly when the user leaves them!
 */
object PrivacyShield {
    val DEFAULT_BLOCKED_KEYWORDS = listOf(
        "nbu.paisa", "phonepe", "paytm", "npci.upi", "bhim", "paypal", "venmo",
        "bitwarden", "onepassword", "agilebits", "lastpass", "dashlane", "keepass",
        "authenticator", "hdfc", "icici", "sbi.lotus", "axisbank", "kotak", "chase",
        "bankofamerica", "wellsfargo", "citibank", "stripe", "cashapp", "robinhood", "coinbase"
    )

    fun isSensitivePackage(pkg: String, extraKeywords: List<String> = emptyList()): Boolean {
        val p = pkg.trim().lowercase(Locale.US)
        if (p.isEmpty()) return false
        val all = DEFAULT_BLOCKED_KEYWORDS + extraKeywords.map { it.trim().lowercase(Locale.US) }.filter { it.isNotEmpty() }
        return all.any { p.contains(it) }
    }
}
