package com.example

import com.example.util.P2pIdentifierKind
import com.example.util.P2pIdentifierUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class P2pInstantTransferUnitTest {

    @Test
    fun deriveFallbackRimontAccountNumber_usesNigerianPhoneWithoutLeadingZero() {
        assertEquals("8012345678", P2pIdentifierUtils.deriveFallbackRimontAccountNumber("08012345678", "user-1"))
        assertEquals("8012345678", P2pIdentifierUtils.deriveFallbackRimontAccountNumber("+2348012345678", "user-1"))
        assertEquals("8123456789", P2pIdentifierUtils.deriveFallbackRimontAccountNumber("2348123456789", "user-2"))
    }

    @Test
    fun deriveFallbackRimontAccountNumber_generatesDeterministic10DigitsWithoutPhone() {
        val acctA1 = P2pIdentifierUtils.deriveFallbackRimontAccountNumber(null, "11111111-2222-3333-4444-555555555555")
        val acctA2 = P2pIdentifierUtils.deriveFallbackRimontAccountNumber("", "11111111-2222-3333-4444-555555555555")
        val acctB = P2pIdentifierUtils.deriveFallbackRimontAccountNumber(null, "99999999-2222-3333-4444-555555555555")

        assertEquals(10, acctA1.length)
        assertTrue(acctA1.all { it.isDigit() })
        assertEquals(acctA1, acctA2)
        assertTrue(acctA1 != acctB)
    }

    @Test
    fun classifyAndNormalizeIdentifiers_handlesAllFourSupportedTypes() {
        assertEquals(P2pIdentifierKind.ACCOUNT_NUMBER, P2pIdentifierUtils.classifyIdentifier("8012345678"))
        assertTrue(P2pIdentifierUtils.isLookupReady("8012345678"))
        assertEquals("8012345678", P2pIdentifierUtils.normalizeIdentifierForLookup("8012345678"))

        assertEquals(P2pIdentifierKind.PHONE, P2pIdentifierUtils.classifyIdentifier("08012345678"))
        assertTrue(P2pIdentifierUtils.isLookupReady("08012345678"))
        assertEquals("+2348012345678", P2pIdentifierUtils.normalizeIdentifierForLookup("08012345678"))

        assertEquals(P2pIdentifierKind.EMAIL, P2pIdentifierUtils.classifyIdentifier("Ada.Pay@Example.COM"))
        assertTrue(P2pIdentifierUtils.isLookupReady("Ada.Pay@Example.COM"))
        assertEquals("ada.pay@example.com", P2pIdentifierUtils.normalizeIdentifierForLookup("Ada.Pay@Example.COM"))

        assertEquals(P2pIdentifierKind.USERNAME, P2pIdentifierUtils.classifyIdentifier("@Adekunle_Pay"))
        assertTrue(P2pIdentifierUtils.isLookupReady("@Adekunle_Pay"))
        assertEquals("@adekunle_pay", P2pIdentifierUtils.normalizeIdentifierForLookup("@Adekunle_Pay"))
    }

    @Test
    fun isLookupReady_rejectsIncompleteInputs() {
        assertFalse(P2pIdentifierUtils.isLookupReady(""))
        assertFalse(P2pIdentifierUtils.isLookupReady("80123"))
        assertFalse(P2pIdentifierUtils.isLookupReady("@ab"))
        assertFalse(P2pIdentifierUtils.isLookupReady("invalid@"))
    }

    @Test
    fun normalizeUsernameTag_validatesFormat() {
        assertEquals("tunde_01", P2pIdentifierUtils.normalizeUsernameTag("@Tunde_01"))
        assertEquals("chidi_pay", P2pIdentifierUtils.normalizeUsernameTag("chidi_pay"))
        assertNull(P2pIdentifierUtils.normalizeUsernameTag("@a"))
        assertNull(P2pIdentifierUtils.normalizeUsernameTag("@bad-tag!"))
    }

    @Test
    fun isSelfIdentifier_blocksAllOwnIdentifiers() {
        assertTrue(
            P2pIdentifierUtils.isSelfIdentifier(
                rawIdentifier = "8012345678",
                ownUserId = "uid-1",
                ownAccountNumber = "8012345678",
                ownUsernameTag = "ada_pay",
                ownPhone = "+2348012345678",
                ownEmail = "ada@rimontpay.com"
            )
        )
        assertTrue(
            P2pIdentifierUtils.isSelfIdentifier(
                rawIdentifier = "@ADA_PAY",
                ownUserId = "uid-1",
                ownAccountNumber = "8012345678",
                ownUsernameTag = "ada_pay",
                ownPhone = "+2348012345678",
                ownEmail = "ada@rimontpay.com"
            )
        )
        assertTrue(
            P2pIdentifierUtils.isSelfIdentifier(
                rawIdentifier = "08012345678",
                ownUserId = "uid-1",
                ownAccountNumber = "8012345678",
                ownUsernameTag = "ada_pay",
                ownPhone = "+2348012345678",
                ownEmail = "ada@rimontpay.com"
            )
        )
        assertTrue(
            P2pIdentifierUtils.isSelfIdentifier(
                rawIdentifier = "ADA@RIMONTPAY.COM",
                ownUserId = "uid-1",
                ownAccountNumber = "8012345678",
                ownUsernameTag = "ada_pay",
                ownPhone = "+2348012345678",
                ownEmail = "ada@rimontpay.com"
            )
        )
        assertFalse(
            P2pIdentifierUtils.isSelfIdentifier(
                rawIdentifier = "8099999999",
                ownUserId = "uid-1",
                ownAccountNumber = "8012345678",
                ownUsernameTag = "ada_pay",
                ownPhone = "+2348012345678",
                ownEmail = "ada@rimontpay.com"
            )
        )
    }

    @Test
    fun formatReceiptShareText_formatsP2pTransferReceiptCleanly() {
        val text = P2pIdentifierUtils.formatReceiptShareText(
            title = "RimontPay Transfer Successful",
            description = "₦5,000.00 sent instantly to Chidi Okafor (8098765432)",
            amount = 5000.0,
            reference = "RP-P2P-ABCD1234EFGH",
            type = "P2P_TRANSFER",
            fee = 0.0
        )
        assertNotNull(text)
        assertTrue(text.contains("RimontPay Transfer Receipt"))
        assertTrue(text.contains("₦5,000.00"))
        assertTrue(text.contains("₦0.00"))
        assertTrue(text.contains("RP-P2P-ABCD1234EFGH"))
        assertTrue(text.contains("Chidi Okafor"))
    }

    @Test
    fun calculateBankTransferFee_matchesAuthoritativeSchedule() {
        assertEquals(0.0, P2pIdentifierUtils.calculateBankTransferFee(0.0), 0.001)
        assertEquals(0.0, P2pIdentifierUtils.calculateBankTransferFee(50.0), 0.001)
        assertEquals(15.0, P2pIdentifierUtils.calculateBankTransferFee(100.0), 0.001)
        assertEquals(15.0, P2pIdentifierUtils.calculateBankTransferFee(5000.0), 0.001)
        assertEquals(15.0, P2pIdentifierUtils.calculateBankTransferFee(5000.01), 0.001)
        assertEquals(15.0, P2pIdentifierUtils.calculateBankTransferFee(25000.0), 0.001)
        assertEquals(15.0, P2pIdentifierUtils.calculateBankTransferFee(100000.0), 0.001)
    }
}
