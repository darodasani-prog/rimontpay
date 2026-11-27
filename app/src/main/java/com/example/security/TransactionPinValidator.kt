package com.example.security

/**
 * Validates 4-digit RimontPay Transaction PINs and blocks weak or trivial sequences.
 */
object TransactionPinValidator {

    private val WEAK_PINS = setOf(
        "0000", "1111", "2222", "3333", "4444",
        "5555", "6666", "7777", "8888", "9999",
        "0123", "1234", "2345", "3456", "4567", "5678", "6789",
        "9876", "8765", "7654", "6543", "5432", "4321", "3210",
        "1212", "2121", "1010", "2020", "2580", "0852", "1122", "2211"
    )

    sealed interface ValidationResult {
        data object Valid : ValidationResult
        data class Invalid(val message: String) : ValidationResult
    }

    fun isFourDigits(pin: String): Boolean {
        return pin.length == 4 && pin.all { it.isDigit() }
    }

    fun isWeakPin(pin: String): Boolean {
        if (!isFourDigits(pin)) return true
        if (pin in WEAK_PINS) return true
        if (pin.toSet().size == 1) return true

        val digits = pin.map { it.digitToInt() }
        val isAscending = (0 until 3).all { digits[it + 1] - digits[it] == 1 }
        val isDescending = (0 until 3).all { digits[it] - digits[it + 1] == 1 }
        return isAscending || isDescending
    }

    fun validateNewPin(pin: String): ValidationResult {
        val clean = pin.trim()
        if (!isFourDigits(clean)) {
            return ValidationResult.Invalid("Transaction PIN must be exactly 4 digits.")
        }
        if (isWeakPin(clean)) {
            return ValidationResult.Invalid(
                "Avoid simple or repeated digits like 0000 or 1234."
            )
        }
        return ValidationResult.Valid
    }
}
