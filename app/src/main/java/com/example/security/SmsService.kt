package com.example.security

import android.util.Base64
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request

interface SmsService {
    suspend fun sendSms(to: String, message: String): Boolean
}

class TwilioSmsService(
    private val accountSid: String,
    private val authToken: String,
    private val senderNumber: String
) : SmsService {

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder().build()
    }

    override suspend fun sendSms(to: String, message: String): Boolean = withContext(Dispatchers.IO) {
        if (accountSid.isEmpty() || accountSid.startsWith("AC") && accountSid.length < 10 || authToken.isEmpty()) {
            Log.w("TwilioSmsService", "Twilio SID/AuthToken are placeholders or empty. REAL SMS delivery is bypassed.")
            return@withContext false
        }

        try {
            val credentials = "$accountSid:$authToken"
            val authHeader = "Basic " + Base64.encodeToString(credentials.toByteArray(), Base64.NO_WRAP)

            val formBody = FormBody.Builder()
                .add("To", to)
                .add("From", senderNumber)
                .add("Body", message)
                .build()

            val request = Request.Builder()
                .url("https://api.twilio.com/2010-04-01/Accounts/$accountSid/Messages.json")
                .header("Authorization", authHeader)
                .post(formBody)
                .build()

            client.newCall(request).execute().use { response ->
                val responseBody = response.body?.string() ?: ""
                Log.d("TwilioSmsService", "Twilio response [${response.code}]: $responseBody")
                response.isSuccessful
            }
        } catch (e: Exception) {
            Log.e("TwilioSmsService", "Error sending SMS to $to", e)
            false
        }
    }
}
