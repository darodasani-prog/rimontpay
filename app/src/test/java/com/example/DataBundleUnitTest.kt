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
class DataBundleUnitTest {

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

        // Seed wallet with ₦10,000 initial balance for data bundle tests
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

        // Seed default biller plans
        repository.ensureBillerPlansSeeded()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun testEnsureBillerPlansSeeded() = runTest {
        val plans = db.billerPlanDao().getPlansByTypeSnapshot("DATA")
        assertTrue("Data plans must be pre-populated", plans.isNotEmpty())

        val networks = plans.map { it.providerName }.distinct()
        assertTrue("MTN plans must exist", networks.contains("MTN"))
        assertTrue("Airtel plans must exist", networks.contains("Airtel"))
        assertTrue("Glo plans must exist", networks.contains("Glo"))
        assertTrue("9mobile plans must exist", networks.contains("9mobile"))
    }

    @Test
    fun testMtnDataBundlePurchase() = runTest {
        val plan = BillerPlan("D_MTN_1", "DATA", "MTN", "MTN 1.5GB (Monthly)", 1200.0, "30 Days")
        val phone = "08031234567"

        val result = repository.purchaseDataBundle(plan, phone)
        assertTrue("Data purchase should succeed", result.first)
        assertTrue("Reference should be generated", result.second.startsWith("RP-DAT-"))

        // Wallet: 10000 - 1200 + (2% cashback of 1200 = 24) = 8824
        val wallet = repository.getWalletSnapshot()
        assertNotNull(wallet)
        assertEquals(8824.0, wallet!!.balance, 0.01)

        // Ledger check
        val transactions = db.transactionDao().getAllTransactionsSnapshot("test-user-id")
        val dataTx = transactions.firstOrNull { it.type == "DATA" }
        assertNotNull("Data transaction must be in ledger", dataTx)
        assertEquals(1200.0, dataTx!!.amount, 0.01)
        assertTrue(dataTx.title.contains("MTN", ignoreCase = true))
        assertTrue(dataTx.description.contains(phone))
        assertEquals("SUCCESS", dataTx.status)

        // Cashback check
        val cashbackTx = transactions.firstOrNull { it.type == "FUND_WALLET" && it.title.contains("Cashback") }
        assertNotNull("Cashback transaction must exist in ledger", cashbackTx)
        assertEquals(24.0, cashbackTx!!.amount, 0.01)
    }

    @Test
    fun testAirtelDataBundlePurchase() = runTest {
        val plan = BillerPlan("D_AIR_2", "DATA", "Airtel", "Airtel 5GB (Monthly)", 2500.0, "30 Days")
        val phone = "08021234567"

        val result = repository.purchaseDataBundle(plan, phone)
        assertTrue(result.first)

        val transactions = db.transactionDao().getAllTransactionsSnapshot("test-user-id")
        val dataTx = transactions.firstOrNull { it.type == "DATA" }
        assertNotNull(dataTx)
        assertTrue(dataTx!!.title.contains("Airtel", ignoreCase = true))
        assertEquals(2500.0, dataTx.amount, 0.01)
    }

    @Test
    fun testGloDataBundlePurchase() = runTest {
        val plan = BillerPlan("D_GLO_1", "DATA", "Glo", "Glo 2.5GB (Monthly)", 1000.0, "30 Days")
        val phone = "08051234567"

        val result = repository.purchaseDataBundle(plan, phone)
        assertTrue(result.first)

        val transactions = db.transactionDao().getAllTransactionsSnapshot("test-user-id")
        val dataTx = transactions.firstOrNull { it.type == "DATA" }
        assertNotNull(dataTx)
        assertTrue(dataTx!!.title.contains("Glo", ignoreCase = true))
        assertEquals(1000.0, dataTx.amount, 0.01)
    }

    @Test
    fun test9mobileDataBundlePurchase() = runTest {
        val plan = BillerPlan("D_9MO_1", "DATA", "9mobile", "9mobile 1.5GB (Monthly)", 1000.0, "30 Days")
        val phone = "08091234567"

        val result = repository.purchaseDataBundle(plan, phone)
        assertTrue(result.first)

        val transactions = db.transactionDao().getAllTransactionsSnapshot("test-user-id")
        val dataTx = transactions.firstOrNull { it.type == "DATA" }
        assertNotNull(dataTx)
        assertTrue(dataTx!!.title.contains("9mobile", ignoreCase = true))
    }

    @Test
    fun testDailyDataBundlePurchase() = runTest {
        val plan = BillerPlan("D_MTN_1D", "DATA", "MTN", "MTN 1GB (Daily)", 350.0, "1 Day")
        val phone = "08031234567"

        val result = repository.purchaseDataBundle(plan, phone)
        assertTrue(result.first)

        val wallet = repository.getWalletSnapshot()
        // 10000 - 350 + (350 * 0.02 = 7) = 9657
        assertEquals(9657.0, wallet!!.balance, 0.01)
    }

    @Test
    fun testDataBundleInsufficientBalanceRejection() = runTest {
        // Set low balance
        db.walletDao().updateBalance(200.0, "test-user-id")

        val plan = BillerPlan("D_MTN_1", "DATA", "MTN", "MTN 1.5GB (Monthly)", 1200.0, "30 Days")
        val result = repository.purchaseDataBundle(plan, "08031234567")
        assertFalse("Insufficient balance must be rejected", result.first)
        assertTrue("Error should mention insufficient balance", result.second.contains("Insufficient wallet balance"))

        val wallet = repository.getWalletSnapshot()
        assertEquals(200.0, wallet!!.balance, 0.01)
    }

    @Test
    fun testDataBundleInvalidPhoneRejection() = runTest {
        val plan = BillerPlan("D_MTN_1", "DATA", "MTN", "MTN 1.5GB (Monthly)", 1200.0, "30 Days")
        val result = repository.purchaseDataBundle(plan, "123")
        assertFalse("Invalid phone number must be rejected", result.first)
        assertTrue("Error should mention valid Nigerian mobile number", result.second.contains("valid Nigerian mobile phone number"))
    }
}
