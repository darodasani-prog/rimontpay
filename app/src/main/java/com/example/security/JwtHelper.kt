package com.example.security

import android.util.Base64
import org.json.JSONObject
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

object JwtHelper {

    fun generateToken(subject: String, claims: Map<String, Any>, expiryMillis: Long, secret: String): String {
        val iat = System.currentTimeMillis() / 1000
        val exp = iat + (expiryMillis / 1000)

        val headerJson = JSONObject().apply {
            put("alg", "HS256")
            put("typ", "JWT")
        }

        val payloadJson = JSONObject().apply {
            put("sub", subject)
            put("iat", iat)
            put("exp", exp)
            claims.forEach { (key, value) ->
                put(key, value)
            }
        }

        val headerBase64 = encodeBase64(headerJson.toString())
        val payloadBase64 = encodeBase64(payloadJson.toString())

        val unsignedToken = "$headerBase64.$payloadBase64"
        val signature = signHmacSHA256(unsignedToken, secret)

        return "$unsignedToken.$signature"
    }

    fun verifyAndParse(token: String, secret: String): Map<String, Any>? {
        return try {
            val parts = token.split(".")
            if (parts.size != 3) return null

            val unsignedToken = "${parts[0]}.${parts[1]}"
            val expectedSignature = signHmacSHA256(unsignedToken, secret)
            if (expectedSignature != parts[2]) return null // Invalid signature

            val payloadString = decodeBase64(parts[1]) ?: return null
            val json = JSONObject(payloadString)

            val exp = json.optLong("exp", 0)
            if (exp > 0 && exp < (System.currentTimeMillis() / 1000)) {
                return null // Token expired
            }

            val map = mutableMapOf<String, Any>()
            val keys = json.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                map[key] = json.get(key)
            }
            map
        } catch (e: Exception) {
            null
        }
    }

    private fun encodeBase64(input: String): String {
        return Base64.encodeToString(input.toByteArray(), Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING).trim()
    }

    private fun decodeBase64(input: String): String? {
        return try {
            String(Base64.decode(input, Base64.URL_SAFE or Base64.NO_WRAP))
        } catch (e: Exception) {
            null
        }
    }

    private fun signHmacSHA256(data: String, secret: String): String {
        val sha256HMAC = Mac.getInstance("HmacSHA256")
        val secretKey = SecretKeySpec(secret.toByteArray(), "HmacSHA256")
        sha256HMAC.init(secretKey)
        val hash = sha256HMAC.doFinal(data.toByteArray())
        return Base64.encodeToString(hash, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING).trim()
    }
}
