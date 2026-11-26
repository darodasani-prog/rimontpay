package com.example.data.network

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass

@JsonClass(generateAdapter = true)
data class MerchantVerifyRequest(
    @Json(name = "billersCode") val billersCode: String,
    @Json(name = "serviceID") val serviceID: String,
    @Json(name = "type") val type: String? = null
)

@JsonClass(generateAdapter = true)
data class MerchantVerifyContent(
    @Json(name = "Customer_Name") val customerName: String? = null,
    @Json(name = "customer_name") val altCustomerName: String? = null,
    @Json(name = "Meter_Number") val meterNumber: String? = null,
    @Json(name = "meter_number") val altMeterNumber: String? = null,
    @Json(name = "Address") val address: String? = null,
    @Json(name = "District") val district: String? = null,
    @Json(name = "Customer_District") val customerDistrict: String? = null,
    @Json(name = "Account_Number") val accountNumber: String? = null,
    @Json(name = "Customer_Number") val customerNumber: String? = null,
    @Json(name = "Due_Date") val dueDate: String? = null,
    @Json(name = "error") val error: String? = null
) {
    fun getResolvedName(): String {
        return customerName ?: altCustomerName ?: "Verified Account"
    }
}

@JsonClass(generateAdapter = true)
data class MerchantVerifyResponse(
    @Json(name = "code") val code: String? = null,
    @Json(name = "response_description") val responseDescription: String? = null,
    @Json(name = "content") val content: MerchantVerifyContent? = null
)

@JsonClass(generateAdapter = true)
data class PurchaseServiceRequest(
    @Json(name = "request_id") val requestId: String,
    @Json(name = "serviceID") val serviceID: String,
    @Json(name = "billersCode") val billersCode: String? = null,
    @Json(name = "variation_code") val variationCode: String? = null,
    @Json(name = "amount") val amount: Double,
    @Json(name = "phone") val phone: String,
    @Json(name = "subscription_type") val subscriptionType: String? = null
)

@JsonClass(generateAdapter = true)
data class PurchaseServiceResponse(
    @Json(name = "code") val code: String? = null,
    @Json(name = "response_description") val responseDescription: String? = null,
    @Json(name = "requestId") val requestId: String? = null,
    @Json(name = "amount") val amount: Any? = null,
    @Json(name = "transactionId") val transactionId: String? = null,
    @Json(name = "status") val status: String? = null,
    @Json(name = "purchased_code") val token: String? = null,
    @Json(name = "token") val altToken: String? = null,
    @Json(name = "units") val units: String? = null
) {
    fun getEffectiveToken(): String? {
        return token ?: altToken
    }
}

@JsonClass(generateAdapter = true)
data class RequeryRequest(
    @Json(name = "request_id") val requestId: String
)

@JsonClass(generateAdapter = true)
data class RequeryResponse(
    @Json(name = "code") val code: String? = null,
    @Json(name = "response_description") val responseDescription: String? = null,
    @Json(name = "content") val content: Map<String, Any?>? = null
)
