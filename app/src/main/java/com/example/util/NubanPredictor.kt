package com.example.util

import com.example.data.repository.NigerianBankOption

/**
 * CBN NUBAN check-digit predictor for real-time OPay-style smart bank detection.
 *
 * Implements:
 * - Standard 3-digit CBN Commercial Bank check digit:
 *   12-digit seed = [3-digit bank code] + [first 9 digits of NUBAN]
 *   weights = [3, 7, 3, 3, 7, 3, 3, 7, 3, 3, 7, 3]
 *   checkDigit = (10 - (sum % 10)) % 10
 * - CBN Revised NUBAN (2020) 5-digit / 6-digit OFI/PSB check digit:
 *   15-digit seed = [6-digit code ("9" + 5-digit code, or 6-digit code)] + [first 9 digits of NUBAN]
 *   weights = [3, 7, 3, 3, 7, 3, 3, 7, 3, 3, 7, 3, 3, 7, 3]
 *   checkDigit = (10 - (sum % 10)) % 10
 */
object NubanPredictor {

    val NUBAN_WEIGHTS_12 = intArrayOf(3, 7, 3, 3, 7, 3, 3, 7, 3, 3, 7, 3)
    val NUBAN_WEIGHTS_15 = intArrayOf(3, 7, 3, 3, 7, 3, 3, 7, 3, 3, 7, 3, 3, 7, 3)

    private val POPULAR_BANK_CODES_ORDER = listOf(
        "100004", // OPay (Paycom - Flutterwave)
        "999992", // OPay (CBN/NIP)
        "100033", // PalmPay (Flutterwave)
        "999991", // PalmPay (CBN/NIP)
        "50515",  // Moniepoint MFB
        "090405", // Moniepoint MFB (alt NIP code)
        "50211",  // Kuda Bank
        "090267", // Kuda MFB (alt code)
        "058",    // GTBank
        "044",    // Access Bank
        "033",    // UBA
        "057",    // Zenith Bank
        "011",    // First Bank
        "070",    // Fidelity Bank
        "214",    // FCMB
        "232",    // Sterling Bank
        "032",    // Union Bank
        "035",    // Wema Bank
        "076",    // Polaris Bank
        "221",    // Stanbic IBTC
        "050",    // Ecobank
        "101",    // Providus Bank
        "082",    // Keystone Bank
        "301",    // Jaiz Bank
        "090110", // VFD MFB
        "565",    // Carbon
        "50171",  // FairMoney MFB
        "090551", // FairMoney MFB (alt NIP code)
        "120003", // MTN MoMo PSB
        "120001"  // 9PSB
    )

    private val ALTERNATE_NUBAN_CODES: Map<String, List<String>> = mapOf(
        "100004" to listOf("999992"),
        "999992" to listOf("100004"),
        "100033" to listOf("999991"),
        "999991" to listOf("100033"),
        "50515" to listOf("090405"),
        "090405" to listOf("50515"),
        "50211" to listOf("090267"),
        "090267" to listOf("50211"),
        "50126" to listOf("100002"),
        "100002" to listOf("50126"),
        "50171" to listOf("090551"),
        "090551" to listOf("50171")
    )

    private val POPULAR_KEYWORDS_ORDER = listOf(
        "opay",
        "paycom",
        "palmpay",
        "moniepoint",
        "kuda",
        "gtbank",
        "guaranty trust",
        "access",
        "uba",
        "united bank for africa",
        "zenith",
        "first bank",
        "fidelity",
        "fcmb",
        "sterling",
        "union",
        "wema",
        "polaris",
        "stanbic",
        "ecobank"
    )

    fun isValidNuban(accountNumber: String, bankCode: String): Boolean {
        val cleanAccount = accountNumber.trim()
        val cleanCode = bankCode.trim()
        if (cleanAccount.length != 10 || !cleanAccount.all { it.isDigit() }) return false
        if (cleanCode.isEmpty() || !cleanCode.all { it.isDigit() }) return false

        val serial = cleanAccount.substring(0, 9)
        val expectedCheckDigit = cleanAccount[9].digitToInt()

        val (seed, weights) = when (cleanCode.length) {
            3 -> (cleanCode + serial) to NUBAN_WEIGHTS_12
            5 -> ("9$cleanCode$serial") to NUBAN_WEIGHTS_15
            6 -> (cleanCode + serial) to NUBAN_WEIGHTS_15
            1, 2 -> (cleanCode.padStart(3, '0') + serial) to NUBAN_WEIGHTS_12
            4 -> (cleanCode.padStart(6, '0') + serial) to NUBAN_WEIGHTS_15
            else -> {
                val sixDigit = cleanCode.takeLast(6)
                (sixDigit + serial) to NUBAN_WEIGHTS_15
            }
        }

        if (seed.length != weights.size) return false

        var sum = 0
        for (i in weights.indices) {
            sum += seed[i].digitToInt() * weights[i]
        }
        val computedCheckDigit = (10 - (sum % 10)) % 10
        return computedCheckDigit == expectedCheckDigit
    }

    fun isValidNubanWithAliases(accountNumber: String, bankCode: String): Boolean {
        val cleanCode = bankCode.trim()
        if (isValidNuban(accountNumber, cleanCode)) return true
        val alternates = ALTERNATE_NUBAN_CODES[cleanCode].orEmpty()
        return alternates.any { altCode -> isValidNuban(accountNumber, altCode) }
    }

    fun popularityScore(bank: NigerianBankOption): Int {
        val codeIdx = POPULAR_BANK_CODES_ORDER.indexOf(bank.code.trim())
        if (codeIdx >= 0) return codeIdx

        val lowerName = bank.name.lowercase()
        val keywordIdx = POPULAR_KEYWORDS_ORDER.indexOfFirst { lowerName.contains(it) }
        if (keywordIdx >= 0) return POPULAR_BANK_CODES_ORDER.size + keywordIdx

        return Int.MAX_VALUE
    }

    fun predictMatchingBanks(
        accountNumber: String,
        availableBanks: List<NigerianBankOption>,
        maxResults: Int = 6
    ): List<NigerianBankOption> {
        val cleanAccount = accountNumber.trim()
        if (cleanAccount.length != 10 || !cleanAccount.all { it.isDigit() }) {
            return emptyList()
        }

        val uniqueBanks = availableBanks.distinctBy { it.code.trim() }
        val matches = uniqueBanks
            .filter { isValidNubanWithAliases(cleanAccount, it.code) }
            .sortedWith(
                compareBy<NigerianBankOption> { popularityScore(it) }
                    .thenBy { it.name.lowercase() }
            )
            .toMutableList()

        // Nigerian fintech wallet accounts (OPay / PalmPay) commonly mirror 10-digit phone numbers
        // (70x, 80x, 81x, 90x, 91x) that bypass traditional DMB NUBAN check digits.
        val isPhoneDerivedWallet = cleanAccount.startsWith("70") ||
            cleanAccount.startsWith("80") ||
            cleanAccount.startsWith("81") ||
            cleanAccount.startsWith("90") ||
            cleanAccount.startsWith("91")

        if (isPhoneDerivedWallet) {
            val walletFintechs = uniqueBanks.filter { bank ->
                val lower = bank.name.lowercase()
                bank.code == "100004" || bank.code == "100033" ||
                    bank.code == "999992" || bank.code == "999991" ||
                    lower.contains("opay") || lower.contains("paycom") || lower.contains("palmpay")
            }.sortedBy { popularityScore(it) }

            walletFintechs.reversed().forEach { fintech ->
                if (matches.none { it.code == fintech.code }) {
                    matches.add(0, fintech)
                }
            }
        }

        return matches.take(maxResults)
    }

    fun popularBanks(
        availableBanks: List<NigerianBankOption>,
        limit: Int = 8
    ): List<NigerianBankOption> {
        return availableBanks
            .distinctBy { it.code.trim() }
            .sortedWith(
                compareBy<NigerianBankOption> { popularityScore(it) }
                    .thenBy { it.name.lowercase() }
            )
            .take(limit)
    }
}
