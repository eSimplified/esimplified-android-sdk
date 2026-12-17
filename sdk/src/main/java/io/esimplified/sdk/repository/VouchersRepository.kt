package io.esimplified.sdk.repository

import io.esimplified.sdk.model.GiftCardPreviewResponse
import io.esimplified.sdk.model.GiftCardRedeemRequest
import io.esimplified.sdk.model.GiftCardRedeemResponse
import io.esimplified.sdk.model.VoucherRedeemResponse

interface VouchersRepository {
    suspend fun redeemVoucher(code: String): VoucherRedeemResponse
    suspend fun previewGiftCard(pin: String): GiftCardPreviewResponse
    suspend fun redeemGiftCard(request: GiftCardRedeemRequest): GiftCardRedeemResponse
}
