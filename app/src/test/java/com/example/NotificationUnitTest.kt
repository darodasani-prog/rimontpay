package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.*
import com.example.data.repository.RimontRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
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
class NotificationUnitTest {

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

        // Seed wallet with ₦30,000 balance
        db.walletDao().insertWallet(
            Wallet(
                userId = "test-user-id",
                balance = 30000.0,
                currency = "₦",
                accountNumber = "1029483012",
                bankName = "Moniepoint MFB"
            )
        )

        // Seed user profile
        db.userProfileDao().insertUserProfile(
            UserProfile(
                userId = "test-user-id",
                fullName = "Adewale Johnson",
                phoneNumber = "08012345678",
                email = "adewale@rimontpay.com",
                referralEarnings = 0.0
            )
        )

        // Seed default notification preferences
        db.notificationPreferencesDao().savePreferences(
            NotificationPreferences(
                userId = "test-user-id",
                pushEnabled = true,
                emailAlertsEnabled = true,
                smsAlertsEnabled = true,
                transactionAlertsEnabled = true,
                securityAlertsEnabled = true,
                cashbackAlertsEnabled = true
            )
        )

        // Seed biller plans
        repository.ensureBillerPlansSeeded()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun testPreferencesSaveAndRetrieve() = runTest {
        val prefs = repository.getNotificationPreferencesSnapshot()
        assertTrue("Push should be enabled by default", prefs.pushEnabled)
        assertTrue("SMS alerts should be enabled", prefs.smsAlertsEnabled)
        assertTrue("Email alerts should be enabled", prefs.emailAlertsEnabled)

        // Update preferences
        val updated = prefs.copy(smsAlertsEnabled = false)
        repository.updateNotificationPreferences(updated)

        val retrieved = repository.getNotificationPreferencesSnapshot()
        assertFalse("SMS alerts should now be disabled", retrieved.smsAlertsEnabled)
        assertTrue("Push alerts should remain enabled", retrieved.pushEnabled)
    }

    @Test
    fun testPostNotificationAndUnreadCount() = runTest {
        repository.postNotification(
            title = "Security Alert 🔒",
            message = "New login from Android SDK 36 device",
            type = "SECURITY",
            channel = "PUSH"
        )

        val notifications = repository.getAllNotificationsSnapshot()
        assertEquals(1, notifications.size)
        val firstNotif = notifications.first()
        assertEquals("Security Alert 🔒", firstNotif.title)
        assertFalse("Should be unread initially", firstNotif.isRead)

        val unreadCount = db.notificationDao().getUnreadCount("test-user-id").first()
        assertEquals(1, unreadCount)

        // Mark as read
        repository.markNotificationRead(firstNotif.id)
        val updatedCount = db.notificationDao().getUnreadCount("test-user-id").first()
        assertEquals(0, updatedCount)
    }

    @Test
    fun testAirtimePurchaseTriggersTransactionAndCashbackAlerts() = runTest {
        val result = repository.purchaseAirtime(1000.0, "08012345678", "MTN")
        assertTrue("Airtime purchase should succeed", result.first)

        val notifications = repository.getAllNotificationsSnapshot()
        assertTrue("At least two notifications should be generated (Purchase + Cashback)", notifications.size >= 2)

        val airtimeNotif = notifications.firstOrNull { it.type == "TRANSACTION" }
        assertNotNull("Airtime transaction notification must exist", airtimeNotif)
        assertTrue(airtimeNotif!!.title.contains("MTN", ignoreCase = true))
        assertTrue(airtimeNotif.message.contains("1,000.00"))

        val cashbackNotif = notifications.firstOrNull { it.type == "CASHBACK" }
        assertNotNull("Cashback notification must exist", cashbackNotif)
        assertTrue(cashbackNotif!!.title.contains("Cashback", ignoreCase = true))
        assertTrue(cashbackNotif.message.contains("20.00")) // 2% of 1000 = 20
    }

    @Test
    fun testElectricityPurchaseIncludesTokenInNotification() = runTest {
        val result = repository.purchaseElectricity(
            provider = "Ikeja Electric (IKEDC)",
            meterNumber = "01928374621",
            amount = 3000.0,
            meterType = "prepaid"
        )
        assertTrue("Electricity purchase should succeed", result.first)
        val token = result.second.second

        val notifications = repository.getAllNotificationsSnapshot()
        val elecNotif = notifications.firstOrNull { it.type == "TRANSACTION" && it.title.contains("Electricity", ignoreCase = true) }
        assertNotNull("Electricity notification must be recorded", elecNotif)
        assertEquals(token, elecNotif!!.referenceId)
        assertTrue("Notification message must contain token", elecNotif.message.contains(token))
        assertEquals("SMS", elecNotif.channel)
    }

    @Test
    fun testNotificationPreferenceSuppression() = runTest {
        // Disable transaction alerts in preferences
        repository.updateNotificationPreferences(
            NotificationPreferences(
                userId = "test-user-id",
                pushEnabled = true,
                emailAlertsEnabled = true,
                smsAlertsEnabled = true,
                transactionAlertsEnabled = false, // DISABLED
                securityAlertsEnabled = true,
                cashbackAlertsEnabled = false // DISABLED
            )
        )

        // Perform transfer
        val result = repository.performTransfer(
            amount = 5000.0,
            recipientName = "Emeka Okafor",
            recipientDetail = "0123456789 (Access Bank)",
            transferType = "Bank Transfer"
        )
        assertTrue("Transfer should succeed", result.first)

        val notifications = repository.getAllNotificationsSnapshot()
        val txNotif = notifications.firstOrNull { it.type == "TRANSACTION" }
        assertNull("Transaction notification must be suppressed when transactionAlertsEnabled is false", txNotif)

        // But security notifications should still post
        repository.postNotification("Security PIN Changed", "Your transaction PIN was updated", "SECURITY", "PUSH")
        val secNotif = repository.getAllNotificationsSnapshot().firstOrNull { it.type == "SECURITY" }
        assertNotNull("Security notification should still post because securityAlertsEnabled is true", secNotif)
    }

    @Test
    fun testDeleteAndClearNotifications() = runTest {
        repository.postNotification("Notif 1", "Msg 1", "SYSTEM")
        repository.postNotification("Notif 2", "Msg 2", "SYSTEM")

        val list = repository.getAllNotificationsSnapshot()
        assertEquals(2, list.size)

        repository.deleteNotification(list.first().id)
        assertEquals(1, repository.getAllNotificationsSnapshot().size)

        repository.clearAllNotifications()
        assertTrue("All notifications should be cleared", repository.getAllNotificationsSnapshot().isEmpty())
    }
}
