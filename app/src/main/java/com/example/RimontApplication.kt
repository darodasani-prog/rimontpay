package com.example

import android.app.Application
import android.util.Log
import com.example.data.network.RimontSupabaseClient

/**
 * Custom [Application] class for RimontPay.
 *
 * Initializes application-wide singletons with the Android application context,
 * ensuring no Activity contexts are retained and hardware-backed session persistence
 * is initialized at process start.
 */
class RimontApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        Log.d(TAG, "Initializing RimontPay application components")

        // Initialize Supabase Client with application context for encrypted session persistence
        RimontSupabaseClient.initialize(this)
    }

    companion object {
        private const val TAG = "RimontApplication"
    }
}
