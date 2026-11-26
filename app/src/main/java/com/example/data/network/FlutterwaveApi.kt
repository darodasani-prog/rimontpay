package com.example.data.network

import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

interface FlutterwaveApi {

    @POST("v3/payments")
    suspend fun initializePayment(
        @Header("Authorization") authHeader: String,
        @Body request: FlutterwavePaymentRequest
    ): Response<FlutterwavePaymentResponse>

    @GET("v3/transactions/verify_by_reference")
    suspend fun verifyTransactionByRef(
        @Header("Authorization") authHeader: String,
        @Query("tx_ref") txRef: String
    ): Response<FlutterwaveVerifyResponse>

    @GET("v3/transactions/{id}/verify")
    suspend fun verifyTransactionById(
        @Header("Authorization") authHeader: String,
        @Path("id") transactionId: Long
    ): Response<FlutterwaveVerifyResponse>

    @POST("v3/accounts/resolve")
    suspend fun resolveAccount(
        @Header("Authorization") authHeader: String,
        @Body request: FlutterwaveResolveAccountRequest
    ): Response<FlutterwaveResolveAccountResponse>

    @POST("v3/virtual-account-numbers")
    suspend fun createVirtualAccount(
        @Header("Authorization") authHeader: String,
        @Body request: FlutterwaveVirtualAccountRequest
    ): Response<FlutterwaveVirtualAccountResponse>

    @POST("v3/bills")
    suspend fun createBillPayment(
        @Header("Authorization") authHeader: String,
        @Body request: FlutterwaveBillPaymentRequest
    ): Response<FlutterwaveBillPaymentResponse>

    @GET("v3/bills/{reference}")
    suspend fun getBillStatus(
        @Header("Authorization") authHeader: String,
        @Path("reference") reference: String
    ): Response<FlutterwaveBillPaymentResponse>
}

