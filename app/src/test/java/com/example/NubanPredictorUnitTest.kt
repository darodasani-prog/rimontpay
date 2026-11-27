package com.example

import com.example.data.repository.NIGERIAN_CBN_BANKS
import com.example.util.NubanPredictor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NubanPredictorUnitTest {

    private fun computeCheckDigitFor3DigitBank(bankCode: String, firstNineDigits: String): Int {
        val seed = bankCode + firstNineDigits
        val weights = intArrayOf(3, 7, 3, 3, 7, 3, 3, 7, 3, 3, 7, 3)
        var sum = 0
        for (i in weights.indices) {
            sum += seed[i].digitToInt() * weights[i]
        }
        return (10 - (sum % 10)) % 10
    }

    @Test
    fun isValidNuban_verifiesStandard3DigitCbnCheckDigit() {
        val firstNine = "012345678"
        val gtbCheck = computeCheckDigitFor3DigitBank("058", firstNine)
        val validGtbAccount = firstNine + gtbCheck
        val wrongCheck = (gtbCheck + 1) % 10
        val invalidGtbAccount = firstNine + wrongCheck

        assertTrue(NubanPredictor.isValidNuban(validGtbAccount, "058"))
        assertFalse(NubanPredictor.isValidNuban(invalidGtbAccount, "058"))
        assertFalse(NubanPredictor.isValidNuban("12345", "058"))
        assertFalse(NubanPredictor.isValidNuban("123456789a", "058"))
    }

    @Test
    fun predictMatchingBanks_includesMatchingCbnBankAndPrioritizesPopular() {
        val firstNine = "204060801"
        val accessCheck = computeCheckDigitFor3DigitBank("044", firstNine)
        val accessAccount = firstNine + accessCheck

        val matches = NubanPredictor.predictMatchingBanks(
            accountNumber = accessAccount,
            availableBanks = NIGERIAN_CBN_BANKS,
            maxResults = 10
        )

        assertTrue(matches.any { it.code == "044" })
    }

    @Test
    fun predictMatchingBanks_returnsEmptyForIncompleteAccountNumber() {
        assertTrue(NubanPredictor.predictMatchingBanks("012345678", NIGERIAN_CBN_BANKS).isEmpty())
        assertTrue(NubanPredictor.predictMatchingBanks("", NIGERIAN_CBN_BANKS).isEmpty())
    }

    @Test
    fun nigerianCbnBanksFallback_containsMajorCommercialAndFintechBanksWithoutDuplicates() {
        val codes = NIGERIAN_CBN_BANKS.map { it.code }
        assertEquals(codes.size, codes.distinct().size)

        val requiredCodes = listOf("100004", "100033", "50515", "50211", "058", "044", "033", "057", "011")
        requiredCodes.forEach { code ->
            assertTrue("Missing bank code $code", codes.contains(code))
        }
    }

    @Test
    fun predictMatchingBanks_supportsPhoneWalletsAndCbnFlutterwaveAliases() {
        val phoneDerivedWallet = "8031234567"
        val walletMatches = NubanPredictor.predictMatchingBanks(
            accountNumber = phoneDerivedWallet,
            availableBanks = NIGERIAN_CBN_BANKS,
            maxResults = 6
        )
        assertTrue(walletMatches.any { it.code == "100004" })
        assertTrue(walletMatches.any { it.code == "100033" })

        val firstNine = "204060801"
        val seed = "090405$firstNine"
        val weights = NubanPredictor.NUBAN_WEIGHTS_15
        var sum = 0
        for (i in weights.indices) {
            sum += seed[i].digitToInt() * weights[i]
        }
        val checkDigit = (10 - (sum % 10)) % 10
        val moniepointNipAccount = "$firstNine$checkDigit"

        assertTrue(NubanPredictor.isValidNubanWithAliases(moniepointNipAccount, "50515"))
        assertTrue(NubanPredictor.isValidNubanWithAliases(moniepointNipAccount, "090405"))
    }
}
