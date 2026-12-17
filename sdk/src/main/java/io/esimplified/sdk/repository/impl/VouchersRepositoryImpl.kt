package io.esimplified.sdk.repository.impl

import io.esimplified.sdk.SdkLog
import io.esimplified.sdk.model.GiftCardPreviewRequest
import io.esimplified.sdk.model.GiftCardPreviewResponse
import io.esimplified.sdk.model.GiftCardRedeemRequest
import io.esimplified.sdk.model.GiftCardRedeemResponse
import io.esimplified.sdk.model.VoucherRedeemRequest
import io.esimplified.sdk.model.VoucherRedeemResponse
import io.esimplified.sdk.network.ApiService
import io.esimplified.sdk.repository.VouchersRepository
import io.esimplified.sdk.repository.apiRead

internal class VouchersRepositoryImpl(
    private val apiService: ApiService
) : VouchersRepository {

    // region Vouchers
    override suspend fun redeemVoucher(code: String): VoucherRedeemResponse {
        SdkLog.d("Attempting to redeem a voucher")
        val response = apiRead { apiService.redeemVoucher(VoucherRedeemRequest(voucherCode = code)) }
        SdkLog.d("Voucher redemption returned redeemed=${response.redeemed}")
        return response
    }
    // endregion

    // region Gift cards
    override suspend fun previewGiftCard(pin: String): GiftCardPreviewResponse {
        SdkLog.d("Previewing a gift card")
        val response = apiRead { apiService.previewGiftCard(GiftCardPreviewRequest(pin = pin)) }
        SdkLog.d("Gift card preview returned package ${response.giftCardPackage?.packageTypeId}")
        return response
    }

    override suspend fun redeemGiftCard(request: GiftCardRedeemRequest): GiftCardRedeemResponse {
        SdkLog.d("Redeeming a gift card")
        val response = apiRead { apiService.redeemGiftCard(request) }
        SdkLog.d(
            "Gift card redemption returned redeemed=${response.isRedeemed}" +
                " awaitsEmailVerification=${response.awaitsEmailVerification}"
        )
        return response
    }
    // endregion
}
