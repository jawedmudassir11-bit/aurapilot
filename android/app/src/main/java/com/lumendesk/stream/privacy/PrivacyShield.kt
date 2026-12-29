package com.lumendesk.stream.privacy

import java.util.Locale

/**
 * Dual-layer safety shield:
 * 1) Hard Banking/UPI Lock (ALWAYS ON — non-disableable!): LumenDesk refuses to read,
 *    capture, announce OTPs, launch, or tap inside ANY banking or UPI app.
 * 2) Privacy Shield: also pauses screen capture & ring inside password managers/authenticators.
 */
object PrivacyShield {
    val BANKING_KEYWORDS = listOf(
        "nbu.paisa", "phonepe", "paytm", "npci.upi", "bhim", "yono", "sbi.lotus", ".sbi",
        "hdfc", "icici", "axisbank", "kotak", "pnbone", "bobworld", "baroda", "canara",
        "unionbank", "idfcfirst", "indusind", "yesbank", "rblbank", "federalbank",
        "payzapp", "imobile", "netbanking", "mbanking", "cred.android", "dreamplug",
        "mobikwik", "freecharge", "bajajfinserv", "slicepay", "jupiter.money", "epifi",
        "groww", "zerodha", "upstox", "angelone", "airtelpayments", "jiofinance",
        "revolut", "monzo", "transferwise", "com.wise", "hsbc", "barclays",
        "chase", "bankofamerica", "wellsfargo", "citibank", "paypal", "venmo",
        "cashapp", "stripe", "robinhood", "coinbase", "upi"
    )

    val PASSWORD_KEYWORDS = listOf(
        "bitwarden", "onepassword", "agilebits", "lastpass", "dashlane",
        "keepass", "authenticator", "authy", "proton.pass"
    )

    val DEFAULT_BLOCKED_KEYWORDS = BANKING_KEYWORDS + PASSWORD_KEYWORDS

    private val BANK_APP_NAMES = listOf(
        "gpay", "google pay", "phonepe", "paytm", "bhim", "yono", "sbi", "hdfc",
        "icici", "axis", "kotak", "pnb", "canara", "idfc", "indusind", "yes bank",
        "cred", "mobikwik", "freecharge", "paypal", "venmo", "cash app", "bank", "upi", "payzapp"
    )

    private val OTP_REGEX = Regex("\\b(otp|one[- ]time password|verification code|cvv|mpin|upi pin|atm pin)\\b", RegexOption.IGNORE_CASE)

    /** ALWAYS-ON hard check for banking/UPI/fintech apps (cannot be disabled in Settings!). */
    fun isBankingOrPaymentPackage(pkg: String, extraKeywords: List<String> = emptyList()): Boolean {
        val p = pkg.trim().lowercase(Locale.US)
        if (p.isEmpty()) return false
        val extras = extraKeywords.map { it.trim().lowercase(Locale.US) }.filter { it.isNotEmpty() }
        return (BANKING_KEYWORDS + extras).any { p.contains(it) } ||
            p.contains(".bank") || p.contains("banking")
    }

    /** Blocks launching banking/UPI apps via AI open_app. */
    fun isBankingAppName(appName: String): Boolean {
        val n = appName.trim().lowercase(Locale.US)
        if (n.isEmpty()) return false
        return BANK_APP_NAMES.any { n.contains(it) }
    }

    /** Prevents Driving Mode / Notification reader from reading bank OTPs, PINs, or CVVs aloud. */
    fun containsOtpOrBankSecret(text: String): Boolean = OTP_REGEX.containsMatchIn(text)

    fun isSensitivePackage(pkg: String, extraKeywords: List<String> = emptyList()): Boolean {
        val p = pkg.trim().lowercase(Locale.US)
        if (p.isEmpty()) return false
        return isBankingOrPaymentPackage(p, extraKeywords) || PASSWORD_KEYWORDS.any { p.contains(it) }
    }
}
