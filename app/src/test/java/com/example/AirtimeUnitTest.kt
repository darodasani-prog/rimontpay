package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.*
import com.example.data.network.FlutterwaveBillPaymentRequest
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
class AirtimeUnitTest {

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

        // Seed wallet with ₦10,000 initial balance for airtime testing
        db.walletDao().insertWallet(
            Wallet(
                userId = "test-user-id",
                balance = 10000.0,
                currency = "₦",
                accountNumber = "1029483012",
                bankName = "Moniepoint MFB"
            )
        )

        // Seed user profile
        db.userProfileDao().insertUserProfile(
            UserProfile(
                userId = "test-user-id",
                fullName = "Chinedu Test",
                phoneNumber = "08031234567",
                email = "chinedu@test.com",
                referralEarnings = 0.0
            )
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun testAirtimePurchaseMtnSuccess() = runTest {
        val amount = 1000.0
        val phone = "08031234567"
        val network = "MTN"

        val result = repository.purchaseAirtime(amount, phone, network)
        assertTrue("Airtime purchase should succeed", result.first)
        assertTrue("Reference should be generated", result.second.startsWith("RP-ART-"))

        // Wallet balance: 10000 - 1000 + (2% cashback of 1000 = 20) = 9020
        val wallet = repository.getWalletSnapshot()
        assertNotNull(wallet)
        assertEquals(9020.0, wallet!!.balance, 0.01)

        // Check transaction ledger
        val transactions = db.transactionDao().getAllTransactionsSnapshot("test-user-id")
        val airtimeTx = transactions.firstOrNull { it.type == "AIRTIME" }
        assertNotNull("Airtime transaction must exist in ledger", airtimeTx)
        assertEquals(1000.0, airtimeTx!!.amount, 0.01)
        assertTrue(airtimeTx.title.contains("MTN", ignoreCase = true))
        assertTrue(airtimeTx.description.contains(phone))
        assertEquals("SUCCESS", airtimeTx.status)

        // Check cashback transaction in ledger
        val cashbackTx = transactions.firstOrNull { it.type == "FUND_WALLET" && it.title.contains("Cashback") }
        assertNotNull("Cashback transaction must exist in ledger", cashbackTx)
        assertEquals(20.0, cashbackTx!!.amount, 0.01)
    }

    @Test
    fun testAirtimePurchaseAirtelSuccess() = runTest {
        val amount = 500.0
        val phone = "08021234567"
        val network = "Airtel"

        val result = repository.purchaseAirtime(amount, phone, network)
        assertTrue(result.first)

        val transactions = db.transactionDao().getAllTransactionsSnapshot("test-user-id")
        val airtimeTx = transactions.firstOrNull { it.type == "AIRTIME" }
        assertNotNull(airtimeTx)
        assertTrue(airtimeTx!!.title.contains("Airtel", ignoreCase = true))
        assertEquals(500.0, airtimeTx.amount, 0.01)
    }

    @Test
    fun testAirtimePurchaseGloSuccess() = runTest {
        val amount = 200.0
        val phone = "08051234567"
        val network = "Glo"

        val result = repository.purchaseAirtime(amount, phone, network)
        assertTrue(result.first)

        val transactions = db.transactionDao().getAllTransactionsSnapshot("test-user-id")
        val airtimeTx = transactions.firstOrNull { it.type == "AIRTIME" }
        assertNotNull(airtimeTx)
        assertTrue(airtimeTx!!.title.contains("Glo", ignoreCase = true))
    }

    @Test
    fun testAirtimePurchase9mobileSuccess() = runTest {
        val amount = 300.0
        val phone = "08091234567"
        val network = "9mobile"

        val result = repository.purchaseAirtime(amount, phone, network)
        assertTrue(result.first)

        val transactions = db.transactionDao().getAllTransactionsSnapshot("test-user-id")
        val airtimeTx = transactions.firstOrNull { it.type == "AIRTIME" }
        assertNotNull(airtimeTx)
        assertTrue(airtimeTx!!.title.contains("9mobile", ignoreCase = true))
    }

    @Test
    fun testAirtimeInsufficientBalanceRejection() = runTest {
        // Set low balance
        db.walletDao().updateBalance(100.0, "test-user-id")

        val result = repository.purchaseAirtime(500.0, "08031234567", "MTN")
        assertFalse("Transaction must be rejected on insufficient balance", result.first)
        assertTrue("Error message should mention insufficient balance", result.second.contains("Insufficient balance"))

        // Wallet balance must remain unchanged
        val wallet = repository.getWalletSnapshot()
        assertEquals(100.0, wallet!!.balance, 0.01)
    }

    @Test
    fun testAirtimeInvalidPhoneRejection() = runTest {
        val result = repository.purchaseAirtime(500.0, "12345", "MTN")
        assertFalse("Invalid phone number must be rejected", result.first)
        assertTrue("Error message should mention valid mobile number", result.second.contains("valid Nigerian mobile phone number"))
    }

    @Test
    fun testAirtimeMinimumAmountRejection() = runTest {
        val result = repository.purchaseAirtime(20.0, "08031234567", "MTN")
        assertFalse("Amount below ₦50 must be rejected", result.first)
        assertTrue("Error message should mention minimum ₦50", result.second.contains("Minimum airtime purchase is ₦50.00"))
    }

    @Test
    fun testAirtimeMaximumAmountRejection() = runTest {
        val result = repository.purchaseAirtime(60000.0, "08031234567", "MTN")
        assertFalse("Amount above ₦50,000 must be rejected", result.first)
        assertTrue("Error message should mention maximum limit", result.second.contains("Maximum airtime purchase per transaction is ₦50,000.00"))
    }

    @Test
    fun testFlutterwaveBillPaymentRequestBuilder() {
        val req = FlutterwaveBillPaymentRequest(
            country = "NG",
            customer = "08031234567",
            amount = 1000.0,
            recurrence = "ONCE",
            type = "AIRTIME",
            reference = "RP-ART-12345",
            billerName = "MTN"
        )

        assertEquals("NG", req.country)
        assertEquals("08031234567", req.customer)
        assertEquals(1000.0, req.amount, 0.01)
        assertEquals("ONCE", req.recurrence)
        assertEquals("AIRTIME", req.type)
        assertEquals("RP-ART-12345", req.reference)
        assertEquals("MTN", req.billerName)
    }
}
