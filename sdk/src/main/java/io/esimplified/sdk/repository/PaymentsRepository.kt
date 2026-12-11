package io.esimplified.sdk.repository

import io.esimplified.sdk.model.PaymentMethodSetupIntent
import io.esimplified.sdk.model.DeletePaymentMethodResponse
import io.esimplified.sdk.model.PaymentRequest
import io.esimplified.sdk.model.PaymentResponse
import io.esimplified.sdk.model.SavedPaymentMethod
import io.esimplified.sdk.model.TransactionType

interface PaymentsRepository {
    suspend fun getPaymentIntent(request: PaymentRequest): PaymentResponse

    // region Saved payment methods
    suspend fun getPaymentMethods(discountCode: String? = null): List<SavedPaymentMethod>

    suspend fun deletePaymentMethod(paymentMethodId: String): DeletePaymentMethodResponse

    suspend fun createPaymentMethodSetupIntent(): PaymentMethodSetupIntent

    suspend fun verifyPaymentMethod(
        paymentMethodId: String,
        discountCode: String,
    ): SavedPaymentMethod

    suspend fun payWithStoredPaymentMethod(
        paymentMethodId: String,
        transactionType: TransactionType,
        packageTypeId: Int,
        iccid: String? = null,
        discountCode: String? = null,
    ): PaymentResponse
    // endregion

    // region SmartPay
    suspend fun startSmartPayPayment(
        transactionType: TransactionType,
        packageTypeId: Int,
        iccid: String? = null,
        loyaltyPointsAmount: Double? = null,
        redirectUrl: String,
    ): PaymentResponse
    // endregion
}
