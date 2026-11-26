package com.example.data.network

import android.util.Log
import com.example.BuildConfig
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import java.util.concurrent.TimeUnit

object NetworkClient {
    private const val FLUTTERWAVE_BASE_URL = "https://api.flutterwave.com/"
    private const val VTPASS_BASE_URL = "https://sandbox.vtpass.com/api/"

    private val moshi: Moshi by lazy {
        Moshi.Builder()
            .addLast(KotlinJsonAdapterFactory())
            .build()
    }

    private val okHttpClient: OkHttpClient by lazy {
        val logging = HttpLoggingInterceptor { message ->
            Log.d("RimontNetwork", message)
        }.apply {
            level = HttpLoggingInterceptor.Level.BODY
        }

        OkHttpClient.Builder()
            .connectTimeout(25, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(25, TimeUnit.SECONDS)
            .addInterceptor(logging)
            .build()
    }

    val flutterwaveApi: FlutterwaveApi by lazy {
        Retrofit.Builder()
            .baseUrl(FLUTTERWAVE_BASE_URL)
            .client(okHttpClient)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(FlutterwaveApi::class.java)
    }

    val vtpassApi: VtpassApi by lazy {
        Retrofit.Builder()
            .baseUrl(VTPASS_BASE_URL)
            .client(okHttpClient)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(VtpassApi::class.java)
    }

    fun getFlutterwaveSecretKey(): String {
        val key = try { BuildConfig.FLUTTERWAVE_SECRET_KEY } catch (e: Exception) { "" }
        return if (key.isNullOrBlank() || key.startsWith("FLWSECK_TEST-placeholder")) {
            "FLWSECK_TEST-sandbox_rimontpay_live_gateway_integration"
        } else {
            key
        }
    }

    fun getFlutterwavePublicKey(): String = ""

    fun getVtpassApiKey(): String = ""

    fun getVtpassSecretKey(): String {
        val key = try { BuildConfig.VTPASS_SECRET_KEY } catch (e: Exception) { "" }
        return if (key.isNullOrBlank() || key.startsWith("placeholder")) {
            "vtpass_sandbox_secret_key"
        } else {
            key
        }
    }
}
