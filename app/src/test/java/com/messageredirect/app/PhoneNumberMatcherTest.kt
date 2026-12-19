package com.messageredirect.app.logic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneNumberMatcherTest {

    @Test
    fun matchesExactPhoneNumberWithFormatting() {
        assertTrue(PhoneNumberMatcher.matches("+91 98765 43210", "+919876543210"))
        assertTrue(PhoneNumberMatcher.matches("(555) 123-4567", "555.123.4567"))
    }

    @Test
    fun matchesCountryCodeAndTrunkZeroVariants() {
        assertTrue(PhoneNumberMatcher.matches("+919876543210", "9876543210"))
        assertTrue(PhoneNumberMatcher.matches("09876543210", "9876543210"))
        assertTrue(PhoneNumberMatcher.matches("9876543210", "+91 98765-43210"))
    }

    @Test
    fun doesNotMatchDifferentPhoneNumbers() {
        assertFalse(PhoneNumberMatcher.matches("+919876543210", "+919876543211"))
        assertFalse(PhoneNumberMatcher.matches("+15551234567", "+445551234567"))
        assertFalse(PhoneNumberMatcher.matches("12345", "54321"))
    }

    @Test
    fun matchesAlphanumericSenderIdsCaseInsensitively() {
        assertTrue(PhoneNumberMatcher.matches("vk-hdfcbk", "VK-HDFCBK"))
        assertTrue(PhoneNumberMatcher.matches("AD-HDFCBK", "HDFCBK"))
        assertTrue(PhoneNumberMatcher.matches("AD-HDFCBK-S", "HDFCBK"))
        assertTrue(PhoneNumberMatcher.matches("VK-HDFCBK-T", "HDFCBK"))
        assertTrue(PhoneNumberMatcher.matches("JM-HDFCBK-P", "AX-HDFCBK"))
        assertTrue(PhoneNumberMatcher.matches("VM-HDFCBK-G", "HDFCBK-G"))
        assertFalse(PhoneNumberMatcher.matches("AD-ICICIB-S", "HDFCBK"))
        assertFalse(PhoneNumberMatcher.matches("AD-ICICIB", "HDFCBK"))
    }

    @Test
    fun detectsLoopsAndBlankInputs() {
        assertFalse(PhoneNumberMatcher.matches("", "9876543210"))
        assertFalse(PhoneNumberMatcher.matches("9876543210", ""))
        assertTrue(PhoneNumberMatcher.wouldLoop("+91 98765 43210", "9876543210"))
        assertFalse(PhoneNumberMatcher.wouldLoop("+91 98765 43210", "+91 99887 76655"))
    }

    @Test
    fun formatsForwardedMessageWithAndWithoutHeader() {
        assertEquals(
            "[From: +919876543210]\nHello world",
            SmsForwardFormatter.format("Hello world  ", "+919876543210", includeSenderHeader = true)
        )
        assertEquals(
            "Hello world",
            SmsForwardFormatter.format("Hello world", "+919876543210", includeSenderHeader = false)
        )
    }

    @Test
    fun validatesSenderAndReceiverInputs() {
        assertTrue(PhoneNumberMatcher.isValidSender("+91 98765 43210"))
        assertTrue(PhoneNumberMatcher.isValidSender("HDFCBK"))
        assertTrue(PhoneNumberMatcher.isValidSender("VK-HDFCBK"))
        assertFalse(PhoneNumberMatcher.isValidSender("A"))
        assertFalse(PhoneNumberMatcher.isValidSender("   "))

        assertTrue(PhoneNumberMatcher.isValidPhoneNumber("+91 99887 76655"))
        assertFalse(PhoneNumberMatcher.isValidPhoneNumber("HDFCBK"))
        assertFalse(PhoneNumberMatcher.isValidPhoneNumber("12"))
    }

    @Test
    fun producesCanonicalDeduplicationKeys() {
        assertEquals(
            PhoneNumberMatcher.canonicalSenderKey("+91 98765 43210"),
            PhoneNumberMatcher.canonicalSenderKey("9876543210")
        )
        assertEquals(
            PhoneNumberMatcher.canonicalSenderKey("AD-HDFCBK-S"),
            PhoneNumberMatcher.canonicalSenderKey("HDFCBK")
        )
    }
}
