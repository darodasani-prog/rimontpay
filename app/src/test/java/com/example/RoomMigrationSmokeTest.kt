package com.example

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.platform.app.InstrumentationRegistry
import com.example.data.AppDatabase
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Migration testing infrastructure smoke test.
 * Verifies that MigrationTestHelper can locate the exported Room schema JSON
 * and successfully instantiate a Version 3 SQLite database.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RoomMigrationSmokeTest {

    private val testDbName = "migration-smoke-test"

    @get:Rule
    val helper: MigrationTestHelper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        AppDatabase::class.java,
        emptyList(),
        FrameworkSQLiteOpenHelperFactory()
    )

    @Test
    fun testVersion3DatabaseCanBeCreatedFromExportedSchema() {
        // Create database from authentic Version 3 schema
        val db = helper.createDatabase(testDbName, 3)
        assertNotNull("Database created from v3 schema should not be null", db)

        // Verify that all 7 expected Version 3 tables are present
        val cursor = db.query("SELECT name FROM sqlite_master WHERE type='table'")
        val tableNames = mutableSetOf<String>()
        while (cursor.moveToNext()) {
            tableNames.add(cursor.getString(0))
        }
        cursor.close()

        val expectedTables = listOf(
            "user_profile",
            "wallet",
            "transactions",
            "biller_plans",
            "secure_auth",
            "notifications",
            "notification_preferences"
        )

        for (table in expectedTables) {
            assertTrue("Expected table '$table' must exist in v3 database schema", tableNames.contains(table))
        }

        db.close()
    }
}
