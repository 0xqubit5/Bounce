package com.messageredirect.app.logic

/**
 * Pure Kotlin matcher for incoming SMS sender addresses.
 *
 * Handles:
 * - Phone numbers with formatting characters (spaces, dashes, parentheses, dots).
 * - Country code and leading trunk-zero differences (e.g., "+91 98765 43210" matches
 *   "9876543210" and "09876543210").
 * - Alphanumeric sender IDs used by banks/services (e.g., "VK-HDFCBK" or "HDFCBK")
 *   using case-insensitive exact or carrier-prefix suffix matching.
 */
object PhoneNumberMatcher {

    /**
     * Strips formatting characters from a phone number while keeping digits and an optional
     * leading '+'. Returns an empty string if the input is blank.
     */
    fun normalizePhoneNumber(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        val hasLeadingPlus = trimmed.startsWith("+")
        val digitsOnly = trimmed.filter { it.isDigit() }
        return if (hasLeadingPlus && digitsOnly.isNotEmpty()) "+$digitsOnly" else digitsOnly
    }

    /**
     * Returns true when [value] contains letters (e.g. a bank/service alphanumeric sender ID).
     */
    fun isAlphanumericSender(value: String): Boolean {
        return value.any { it.isLetter() }
    }

    /**
     * Validates a configured sender value (either a phone number with at least 3 digits
     * or an alphanumeric sender ID with at least 2 characters).
     */
    fun isValidSender(raw: String): Boolean {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return false
        return if (isAlphanumericSender(trimmed)) {
            val cleaned = trimmed.filter { it.isLetterOrDigit() || it == '-' || it == '_' }
            cleaned.length >= 2 && cleaned == trimmed.replace(" ", "")
        } else {
            val digits = trimmed.filter { it.isDigit() }
            digits.length in 3..15 && trimmed.all { it.isDigit() || it in "+-() ." }
        }
    }

    /**
     * Validates a destination phone number (must be numeric, 3..15 digits).
     */
    fun isValidPhoneNumber(raw: String): Boolean {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return false
        if (trimmed.any { it.isLetter() }) return false
        val digits = trimmed.filter { it.isDigit() }
        return digits.length in 3..15 && trimmed.all { it.isDigit() || it in "+-() ." }
    }

    /**
     * Returns true if [incomingSender] matches the user's [configuredSender].
     *
     * Never matches if either input is blank.
     */
    fun matches(incomingSender: String, configuredSender: String): Boolean {
        val incomingTrimmed = incomingSender.trim()
        val configuredTrimmed = configuredSender.trim()
        if (incomingTrimmed.isEmpty() || configuredTrimmed.isEmpty()) return false

        val incomingAlpha = isAlphanumericSender(incomingTrimmed)
        val configuredAlpha = isAlphanumericSender(configuredTrimmed)

        if (incomingAlpha || configuredAlpha) {
            return matchAlphanumeric(incomingTrimmed, configuredTrimmed)
        }

        return matchPhoneNumbers(incomingTrimmed, configuredTrimmed)
    }

    private fun matchAlphanumeric(incoming: String, configured: String): Boolean {
        val normIn = incoming.uppercase().replace(" ", "")
        val normCfg = configured.uppercase().replace(" ", "")

        if (normIn == normCfg) return true

        // Strip common carrier route prefix (e.g. "VK-", "AD-", "AX-", "JM-") and
        // trailing DLT category suffix (e.g. "-S", "-T", "-P", "-G" used in India since 2025)
        // so "AD-HDFCBK-S" or "VK-HDFCBK-T" matches "HDFCBK" or "AX-HDFCBK".
        val coreIn = extractCoreSenderId(normIn)
        val coreCfg = extractCoreSenderId(normCfg)
        if (coreIn.isNotEmpty() && coreIn == coreCfg) {
            return true
        }

        // Also allow matching when the user typed a raw header without hyphens against a
        // prefixed header (e.g. "HDFCBK" vs "AD-HDFCBK").
        if (!normCfg.contains('-') && normIn.contains('-')) {
            val afterPrefix = normIn.substringAfter('-')
            if (afterPrefix.isNotEmpty() && afterPrefix == normCfg) {
                return true
            }
        }

        return false
    }

    /**
     * Produces a canonical deduplication key for a sender so the same message seen by both
     * SMS_RECEIVED ("+919876543210") and Messages notification ("+91 98765 43210") deduplicates.
     */
    fun canonicalSenderKey(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        return if (isAlphanumericSender(trimmed)) {
            extractCoreSenderId(trimmed.uppercase().replace(" ", ""))
        } else {
            val digits = trimmed.filter { it.isDigit() }.trimStart('0')
            if (digits.length >= 10) digits.takeLast(10) else digits
        }
    }

    /**
     * Extracts the core alphanumeric sender ID by stripping an optional 2-letter carrier route
     * prefix (e.g. "AD-") and an optional 1-letter DLT category suffix (e.g. "-S", "-T", "-P", "-G").
     */
    private fun extractCoreSenderId(normalizedUppercase: String): String {
        var core = normalizedUppercase
        // Remove optional 2-character carrier prefix like "VK-", "AD-", "57-" -> only when followed by >= 3 chars.
        if (core.length > 3 && core[2] == '-' && core[0].isLetterOrDigit() && core[1].isLetterOrDigit()) {
            core = core.substring(3)
        }
        // Remove optional DLT trailing category suffix like "-S", "-T", "-P", "-G".
        if (core.length > 2 && core[core.length - 2] == '-' && core.last() in "STPG") {
            core = core.substring(0, core.length - 2)
        }
        return core
    }

    private fun matchPhoneNumbers(incoming: String, configured: String): Boolean {
        val inDigits = incoming.filter { it.isDigit() }
        val cfgDigits = configured.filter { it.isDigit() }
        if (inDigits.isEmpty() || cfgDigits.isEmpty()) return false

        // Exact normalized digit match (covers same country code and short codes like 56767).
        if (inDigits == cfgDigits) return true

        // Strip leading trunk zeros for comparison (e.g. 09876543210 vs 9876543210).
        val inNoZero = inDigits.trimStart('0')
        val cfgNoZero = cfgDigits.trimStart('0')
        if (inNoZero.isNotEmpty() && inNoZero == cfgNoZero) return true

        // Compare full national number suffix when both numbers are long enough (>= 7 digits)
        // and one carries a country code or leading zero that the other omits.
        val minLen = minOf(inNoZero.length, cfgNoZero.length)
        if (minLen >= 7) {
            val compareLen = minOf(minLen, 10)
            // Guard against matching two different country codes of equal length with different prefixes
            // only if both explicitly include a leading '+' with different prefixes.
            val bothHavePlus = incoming.trim().startsWith("+") && configured.trim().startsWith("+")
            if (bothHavePlus) {
                return false
            }
            if (inNoZero.endsWith(cfgNoZero) || cfgNoZero.endsWith(inNoZero)) {
                return true
            }
            if (compareLen == 10 && inNoZero.takeLast(10) == cfgNoZero.takeLast(10)) {
                // Ensure the shorter one isn't longer than 10 digits with a conflicting prefix.
                val inExtra = inNoZero.dropLast(10)
                val cfgExtra = cfgNoZero.dropLast(10)
                if (inExtra.isEmpty() || cfgExtra.isEmpty()) {
                    return true
                }
            }
        }

        return false
    }

    /**
     * Checks whether forwarding from [matchedSender] to [receiverNumber] would create a loop.
     */
    fun wouldLoop(matchedSender: String, receiverNumber: String): Boolean {
        return matches(matchedSender, receiverNumber)
    }
}
