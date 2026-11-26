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
class CableTVUnitTest {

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

        // Seed wallet with ₦25,000 balance
        db.walletDao().insertWallet(
            Wallet(
                userId = "test-user-id",
                balance = 25000.0,
                currency = "₦",
                accountNumber = "1029483012",
                bankName = "Moniepoint MFB"
            )
        )

        // Seed user profile
        db.userProfileDao().insertUserProfile(
            UserProfile(
                userId = "test-user-id",
                fullName = "Chukwuemeka Obi",
                phoneNumber = "08123456789",
                email = "obi@rimontpay.com",
                referralEarnings = 0.0
            )
        )

        // Seed plans
        repository.ensureBillerPlansSeeded()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun testEnsureCablePlansSeeded() = runTest {
        val plans = db.billerPlanDao().getPlansByTypeSnapshot("CABLE")
        assertTrue("Cable plans must be seeded", plans.isNotEmpty())

        val providers = plans.map { it.providerName }.distinct()
        assertTrue("DSTV plans must exist", providers.contains("DSTV"))
        assertTrue("GOtv plans must exist", providers.contains("GOtv"))
        assertTrue("StarTimes plans must exist", providers.contains("StarTimes"))
    }

    @Test
    fun testSmartcardVerificationValid() = runTest {
        val smartcard = "1029384756"
        val result = repository.verifyCableSmartcard("DSTV", smartcard)
        assertTrue("Smartcard verification should succeed", result.first)
        assertTrue("Should return customer name", result.second.isNotEmpty())
    }

    @Test
    fun testSmartcardVerificationInvalidLength() = runTest {
        val shortCard = "12345"
        val result = repository.verifyCableSmartcard("DSTV", shortCard)
        assertFalse("Smartcard with < 8 digits must fail", result.first)
        assertTrue("Error should mention 8 digits", result.second.contains("8 digits", ignoreCase = true))
    }

    @Test
    fun testDstvSubscriptionPurchase() = runTest {
        val plan = BillerPlan("C_DSTV_2", "CABLE", "DSTV", "DSTV Yanga (Renew/Upgrade)", 3500.0, "1 Month")
        val smartcard = "1029384756"

        val result = repository.purchaseCableTV(plan, smartcard)
        assertTrue("Cable purchase should succeed", result.first)
        assertTrue("Reference should be generated", result.second.startsWith("RP-CAB-"))

        // Wallet check: 25000 - 3500 + (2% cashback of 3500 = 70) = 21570
        val wallet = repository.getWalletSnapshot()
        assertNotNull(wallet)
        assertEquals(21570.0, wallet!!.balance, 0.01)

        // Ledger check
        val transactions = db.transactionDao().getAllTransactionsSnapshot("test-user-id")
        val cableTx = transactions.firstOrNull { it.type == "CABLE" }
        assertNotNull("Cable transaction must be recorded in ledger", cableTx)
        assertEquals(3500.0, cableTx!!.amount, 0.01)
        assertTrue(cableTx.title.contains("DSTV", ignoreCase = true))
        assertTrue(cableTx.description.contains(smartcard))
        assertEquals("SUCCESS", cableTx.status)

        // Cashback check
        val cashbackTx = transactions.firstOrNull { it.type == "FUND_WALLET" && it.title.contains("Cashback", ignoreCase = true) }
        assertNotNull("Cashback transaction must be recorded", cashbackTx)
        assertEquals(70.0, cashbackTx!!.amount, 0.01)
    }

    @Test
    fun testGotvSubscriptionPurchase() = runTest {
        val plan = BillerPlan("C_GOTV_2", "CABLE", "GOtv", "GOtv Max (Renew/Upgrade)", 4850.0, "1 Month")
        val smartcard = "2039485716"

        val result = repository.purchaseCableTV(plan, smartcard)
        assertTrue("GOtv purchase should succeed", result.first)
        assertTrue("Reference should start with RP-CAB-", result.second.startsWith("RP-CAB-"))

        // Wallet check: 25000 - 4850 + (2% cashback of 4850 = 97) = 20247
        val wallet = repository.getWalletSnapshot()
        assertNotNull(wallet)
        assertEquals(20247.0, wallet!!.balance, 0.01)
    }

    @Test
    fun testCableInsufficientBalance() = runTest {
        val expensivePlan = BillerPlan("C_DSTV_EXP", "CABLE", "DSTV", "DSTV Premium", 37000.0, "1 Month")
        val smartcard = "1029384756"

        val result = repository.purchaseCableTV(expensivePlan, smartcard)
        assertFalse("Purchase should fail with insufficient balance", result.first)
        assertTrue("Error should mention insufficient balance", result.second.contains("Insufficient", ignoreCase = true))

        // Balance remains 25000
        val wallet = repository.getWalletSnapshot()
        assertEquals(25000.0, wallet!!.balance, 0.01)
    }
}
