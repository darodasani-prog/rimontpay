package com.example.data.network

import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.Header
import retrofit2.http.POST

interface VtpassApi {

    @POST("merchant-verify")
    suspend fun verifyMerchant(
        @Header("api-key") apiKey: String,
        @Header("secret-key") secretKey: String,
        @Body request: MerchantVerifyRequest
    ): Response<MerchantVerifyResponse>

    @POST("pay")
    suspend fun purchaseService(
        @Header("api-key") apiKey: String,
        @Header("secret-key") secretKey: String,
        @Body request: PurchaseServiceRequest
    ): Response<PurchaseServiceResponse>

    @POST("requery")
    suspend fun requery(
        @Header("api-key") apiKey: String,
        @Header("secret-key") secretKey: String,
        @Body request: RequeryRequest
    ): Response<RequeryResponse>
}
