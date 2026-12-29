package com.lumendesk.stream.privacy

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import java.util.Locale

/**
 * 18-step Bank-Proof Fortress (ALWAYS ON for banking/UPI — non-disableable!):
 * - Expanded Indian & global bank, UPI, wallet, card & brokerage package database.
 * - Dynamic regional/cooperative bank detection via PackageManager launcher labels.
 * - Custom user-protected bank package list.
 * - OTP/CVV/MPIN/UPI PIN text shield for Driving Mode & Notification Reader.
 */
object PrivacyShield {
    val BANKING_KEYWORDS = listOf(
        "nbu.paisa", "phonepe", "paytm", "npci.upi", "bhim", "yono", "sbi.lotus", ".sbi",
        "hdfc", "icici", "axisbank", "kotak", "pnbone", "bobworld", "baroda", "canara",
        "unionbank", "idfcfirst", "indusind", "yesbank", "rblbank", "federalbank",
        "bandhanbank", "indianbank", "centralbank", "iob.", "ucobank", "boi.",
        "payzapp", "imobile", "netbanking", "mbanking", "cred.android", "dreamplug",
        "mobikwik", "freecharge", "bajajfinserv", "slicepay", "jupiter.money", "epifi",
        "groww", "zerodha", "upstox", "angelone", "airtelpayments", "jiofinance",
        "amazon.mshop.android.shopping.pay", "navi", "slice", "fi.money",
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
        "cred", "mobikwik", "freecharge", "paypal", "venmo", "cash app", "bank",
        "upi", "payzapp", "netbanking", "mobile banking", "baroda", "union bank"
    )

    private val REGIONAL_LABEL_REGEX = Regex(
        "\\b(bank|banking|upi|netbanking|bhim|payzapp|yono|imobile|mobikwik|paytm|phonepe|gpay|google pay|cred)\\b",
        RegexOption.IGNORE_CASE
    )

    private val OTP_REGEX = Regex(
        "\\b(otp|one[- ]time password|verification code|cvv|mpin|upi pin|atm pin|secret code|login code)\\b",
        RegexOption.IGNORE_CASE
    )

    @Volatile
    private var cachedRegionalPkgs: Set<String> = emptySet()
    @Volatile
    private var regionalScanAtMs: Long = 0L

    /** Pure-JVM matcher for dynamic launcher labels (catches small regional/cooperative banks!). */
    fun matchesRegionalBankLabel(label: String): Boolean {
        val clean = label.trim()
        if (clean.isEmpty()) return false
        return REGIONAL_LABEL_REGEX.containsMatchIn(clean)
    }

    /** Cached PackageManager scan finding installed banking/UPI apps by display label. */
    fun refreshRegionalBankPackages(context: Context, force: Boolean = false): Set<String> {
        val now = System.currentTimeMillis()
        if (!force && cachedRegionalPkgs.isNotEmpty() && now - regionalScanAtMs < 5 * 60_000L) {
            return cachedRegionalPkgs
        }
        return try {
            val pm = context.packageManager
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val resolved = pm.queryIntentActivities(intent, PackageManager.MATCH_ALL)
            val found = mutableSetOf<String>()
            for (ri in resolved) {
                val pkg = ri.activityInfo?.packageName.orEmpty()
                if (pkg.isEmpty() || pkg == context.packageName) continue
                val lbl = try { ri.loadLabel(pm).toString() } catch (_: Throwable) { "" }
                if (isBankingOrPaymentPackage(pkg) || matchesRegionalBankLabel(lbl)) {
                    found.add(pkg.lowercase(Locale.US))
                }
            }
            cachedRegionalPkgs = found
            regionalScanAtMs = now
            found
        } catch (_: Throwable) {
            cachedRegionalPkgs
        }
    }

    /** ALWAYS-ON hard check for banking/UPI/fintech apps (cannot be disabled in Settings!). */
    fun isBankingOrPaymentPackage(pkg: String, extraKeywords: List<String> = emptyList()): Boolean {
        val p = pkg.trim().lowercase(Locale.US)
        if (p.isEmpty()) return false
        if (p in cachedRegionalPkgs) return true
        val extras = extraKeywords.map { it.trim().lowercase(Locale.US) }.filter { it.isNotEmpty() }
        return (BANKING_KEYWORDS + extras).any { p.contains(it) } ||
            p.contains(".bank") || p.contains("banking")
    }

    /** Blocks launching banking/UPI apps via AI open_app. */
    fun isBankingAppName(appName: String): Boolean {
        val n = appName.trim().lowercase(Locale.US)
        if (n.isEmpty()) return false
        return BANK_APP_NAMES.any { n.contains(it) } || matchesRegionalBankLabel(n)
    }

    /** Prevents Driving Mode / Notification Reader from reading bank OTPs, PINs, or CVVs aloud. */
    fun containsOtpOrBankSecret(text: String): Boolean = OTP_REGEX.containsMatchIn(text)

    fun isSensitivePackage(pkg: String, extraKeywords: List<String> = emptyList()): Boolean {
        val p = pkg.trim().lowercase(Locale.US)
        if (p.isEmpty()) return false
        return isBankingOrPaymentPackage(p, extraKeywords) || PASSWORD_KEYWORDS.any { p.contains(it) }
    }
}
