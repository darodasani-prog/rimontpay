package com.example.data.network

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass

@JsonClass(generateAdapter = true)
data class FlutterwaveCustomer(
    @Json(name = "email") val email: String,
    @Json(name = "phonenumber") val phonenumber: String? = null,
    @Json(name = "name") val name: String? = null
)

@JsonClass(generateAdapter = true)
data class FlutterwaveCustomizations(
    @Json(name = "title") val title: String = "RimontPay Wallet Funding",
    @Json(name = "description") val description: String = "Add funds to RimontPay wallet",
    @Json(name = "logo") val logo: String = "https://rimontpay.com/assets/logo.png"
)

@JsonClass(generateAdapter = true)
data class FlutterwavePaymentRequest(
    @Json(name = "tx_ref") val txRef: String,
    @Json(name = "amount") val amount: Double,
    @Json(name = "currency") val currency: String = "NGN",
    @Json(name = "redirect_url") val redirectUrl: String = "https://rimontpay.com/payment/callback",
    @Json(name = "payment_options") val paymentOptions: String = "card,banktransfer,ussd,account",
    @Json(name = "customer") val customer: FlutterwaveCustomer,
    @Json(name = "customizations") val customizations: FlutterwaveCustomizations = FlutterwaveCustomizations()
)

@JsonClass(generateAdapter = true)
data class FlutterwavePaymentData(
    @Json(name = "link") val link: String
)

@JsonClass(generateAdapter = true)
data class FlutterwavePaymentResponse(
    @Json(name = "status") val status: String,
    @Json(name = "message") val message: String,
    @Json(name = "data") val data: FlutterwavePaymentData?
)

@JsonClass(generateAdapter = true)
data class FlutterwaveVerifyData(
    @Json(name = "id") val id: Long? = null,
    @Json(name = "tx_ref") val txRef: String? = null,
    @Json(name = "flw_ref") val flwRef: String? = null,
    @Json(name = "amount") val amount: Double? = null,
    @Json(name = "currency") val currency: String? = null,
    @Json(name = "charged_amount") val chargedAmount: Double? = null,
    @Json(name = "status") val status: String? = null, // "successful", "failed"
    @Json(name = "payment_type") val paymentType: String? = null,
    @Json(name = "processor_response") val processorResponse: String? = null
)

@JsonClass(generateAdapter = true)
data class FlutterwaveVerifyResponse(
    @Json(name = "status") val status: String,
    @Json(name = "message") val message: String,
    @Json(name = "data") val data: FlutterwaveVerifyData?
)

@JsonClass(generateAdapter = true)
data class FlutterwaveResolveAccountRequest(
    @Json(name = "account_number") val accountNumber: String,
    @Json(name = "account_bank") val accountBank: String
)

@JsonClass(generateAdapter = true)
data class FlutterwaveResolveAccountData(
    @Json(name = "account_number") val accountNumber: String,
    @Json(name = "account_name") val accountName: String
)

@JsonClass(generateAdapter = true)
data class FlutterwaveResolveAccountResponse(
    @Json(name = "status") val status: String,
    @Json(name = "message") val message: String,
    @Json(name = "data") val data: FlutterwaveResolveAccountData?
)

@JsonClass(generateAdapter = true)
data class FlutterwaveVirtualAccountRequest(
    @Json(name = "email") val email: String,
    @Json(name = "is_permanent") val isPermanent: Boolean = true,
    @Json(name = "bvn") val bvn: String,
    @Json(name = "tx_ref") val txRef: String,
    @Json(name = "phonenumber") val phonenumber: String,
    @Json(name = "firstname") val firstname: String,
    @Json(name = "lastname") val lastname: String,
    @Json(name = "narration") val narration: String = "RimontPay Wallet Virtual Account"
)

@JsonClass(generateAdapter = true)
data class FlutterwaveVirtualAccountData(
    @Json(name = "response_code") val responseCode: String? = null,
    @Json(name = "response_message") val responseMessage: String? = null,
    @Json(name = "order_ref") val orderRef: String? = null,
    @Json(name = "account_number") val accountNumber: String? = null,
    @Json(name = "bank_name") val bankName: String? = null,
    @Json(name = "flw_ref") val flwRef: String? = null,
    @Json(name = "created_at") val createdAt: String? = null
)

@JsonClass(generateAdapter = true)
data class FlutterwaveVirtualAccountResponse(
    @Json(name = "status") val status: String,
    @Json(name = "message") val message: String,
    @Json(name = "data") val data: FlutterwaveVirtualAccountData?
)

@JsonClass(generateAdapter = true)
data class FlutterwaveBillPaymentRequest(
    @Json(name = "country") val country: String = "NG",
    @Json(name = "customer") val customer: String,
    @Json(name = "amount") val amount: Double,
    @Json(name = "recurrence") val recurrence: String = "ONCE",
    @Json(name = "type") val type: String = "AIRTIME",
    @Json(name = "reference") val reference: String,
    @Json(name = "biller_name") val billerName: String? = null,
    @Json(name = "callback_url") val callbackUrl: String? = null
)

@JsonClass(generateAdapter = true)
data class FlutterwaveBillPaymentData(
    @Json(name = "phone_number") val phoneNumber: String? = null,
    @Json(name = "amount") val amount: Double? = null,
    @Json(name = "network") val network: String? = null,
    @Json(name = "flw_ref") val flwRef: String? = null,
    @Json(name = "tx_ref") val txRef: String? = null,
    @Json(name = "reference") val reference: String? = null,
    @Json(name = "fee") val fee: Double? = null,
    @Json(name = "status") val status: String? = null
)

@JsonClass(generateAdapter = true)
data class FlutterwaveBillPaymentResponse(
    @Json(name = "status") val status: String,
    @Json(name = "message") val message: String,
    @Json(name = "data") val data: FlutterwaveBillPaymentData? = null
)

