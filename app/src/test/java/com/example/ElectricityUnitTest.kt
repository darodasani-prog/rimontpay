package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.*
import com.example.data.repository.RimontRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ElectricityUnitTest {

    private lateinit var db: AppDatabase
    private lateinit var repository: RimontRepository

    @Before
    fun setUp() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = RimontRepository(db)
        repository.currentUserId = "test-user-id"

        // Seed wallet with ₦20,000 balance
        db.walletDao().insertWallet(
            Wallet(
                userId = "test-user-id",
                balance = 20000.0,
                currency = "₦",
                accountNumber = "1029483012",
                bankName = "Moniepoint MFB"
            )
        )

        // Seed user profile
        db.userProfileDao().insertUserProfile(
            UserProfile(
                userId = "test-user-id",
                fullName = "Babatunde Adeoye",
                phoneNumber = "08012345678",
                email = "babatunde@rimontpay.com",
                referralEarnings = 0.0
            )
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun testMeterVerificationValidIkedc() = runTest {
        val meterNumber = "01928374621"
        val result = repository.verifyElectricityMeter("Ikeja Electric (IKEDC)", meterNumber)
        assertTrue("Meter verification should succeed", result.first)
        assertTrue("Verification should return customer details", result.second.isNotEmpty())
        assertTrue(
            "Details should mention customer name or DISCO",
            result.second.contains("ADEOYE", ignoreCase = true) || result.second.contains("IKEDC", ignoreCase = true)
        )
    }

    @Test
    fun testMeterVerificationInvalidLength() = runTest {
        val shortMeter = "1234"
        val result = repository.verifyElectricityMeter("Ikeja Electric (IKEDC)", shortMeter)
        assertFalse("Meter shorter than 8 digits must fail", result.first)
        assertTrue("Error message must explain length constraint", result.second.contains("8 and 13", ignoreCase = true))
    }

    @Test
    fun testPurchasePrepaidElectricityToken() = runTest {
        val meter = "01928374621"
        val amount = 5000.0
        val provider = "Ikeja Electric (IKEDC)"

        val res = repository.purchaseElectricity(
            provider = provider,
            meterNumber = meter,
            amount = amount,
            phone = "08012345678",
            meterType = "prepaid"
        )

        assertTrue("Electricity purchase should succeed", res.first)
        val ref = res.second.first
        val token = res.second.second

        assertTrue("Reference must start with RP-ELC-", ref.startsWith("RP-ELC-"))
        assertNotNull("Token must not be null", token)
        assertTrue(
            "Token must be formatted into 5 groups of 4 digits (e.g. XXXX-XXXX-XXXX-XXXX-XXXX)",
            token.matches(Regex("^\\d{4}-\\d{4}-\\d{4}-\\d{4}-\\d{4}$"))
        )

        // Wallet balance check: 20000 - 5000 + (2% cashback of 5000 = 100) = 15100
        val wallet = repository.getWalletSnapshot()
        assertNotNull(wallet)
        assertEquals(15100.0, wallet!!.balance, 0.01)

        // Ledger check
        val transactions = db.transactionDao().getAllTransactionsSnapshot("test-user-id")
        val elecTx = transactions.firstOrNull { it.type == "ELECTRICITY" }
        assertNotNull("Electricity transaction must be recorded in ledger", elecTx)
        assertEquals(amount, elecTx!!.amount, 0.01)
        assertEquals(token, elecTx.token)
        assertTrue(elecTx.description.contains(token))
        assertEquals("SUCCESS", elecTx.status)

        // Cashback check
        val cashbackTx = transactions.firstOrNull { it.type == "FUND_WALLET" && it.title.contains("Cashback", ignoreCase = true) }
        assertNotNull("Cashback transaction must be recorded", cashbackTx)
        assertEquals(100.0, cashbackTx!!.amount, 0.01)

        val profile = repository.getUserProfileSnapshot()
        assertNotNull(profile)
        assertEquals(100.0, profile!!.referralEarnings, 0.01)
    }

    @Test
    fun testElectricityInsufficientBalance() = runTest {
        val meter = "01928374621"
        val excessiveAmount = 35000.0 // Wallet has 20,000

        val res = repository.purchaseElectricity(
            provider = "Eko Electric (EKEDC)",
            meterNumber = meter,
            amount = excessiveAmount
        )

        assertFalse("Should fail due to insufficient balance", res.first)
        assertTrue("Error should mention insufficient balance", res.second.first.contains("Insufficient", ignoreCase = true))

        // Balance must remain intact
        val wallet = repository.getWalletSnapshot()
        assertEquals(20000.0, wallet!!.balance, 0.01)
    }

    @Test
    fun testElectricityMinimumAmountBoundary() = runTest {
        val meter = "01928374621"
        val lowAmount = 200.0 // Min is ₦500

        val res = repository.purchaseElectricity(
            provider = "Abuja Electric (AEDC)",
            meterNumber = meter,
            amount = lowAmount
        )

        assertFalse("Should fail below minimum amount", res.first)
        assertTrue("Error should explain ₦500 minimum", res.second.first.contains("500", ignoreCase = true))
    }

    @Test
    fun testElectricityMaximumAmountBoundary() = runTest {
        val meter = "01928374621"
        val overMax = 150000.0 // Max is ₦100,000

        val res = repository.purchaseElectricity(
            provider = "Kano Electric (KEDCO)",
            meterNumber = meter,
            amount = overMax
        )

        assertFalse("Should fail above maximum amount", res.first)
        assertTrue("Error should explain ₦100,000 maximum", res.second.first.contains("100,000", ignoreCase = true))
    }
}
