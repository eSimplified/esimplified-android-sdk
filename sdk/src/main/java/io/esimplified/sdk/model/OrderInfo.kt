package io.esimplified.sdk.model


import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class OrderInfo(
    val detail: String? = null,
    @SerialName("customer")
    val customer: Customer? = null,
    @SerialName("discount_amount")
    val discountAmount: String? = null,
    @SerialName("discount_code")
    val discountCode: String? = null,
    @SerialName("esim")
    val esim: EsimInfo? = null,
    @SerialName("final_price")
    val finalPrice: String? = null,
    @SerialName("iccid")
    val iccid: String? = null,
    @SerialName("order_type")
    val orderType: String? = null,
    @SerialName("order_uuid")
    val orderUuid: String,
    @SerialName("package_id")
    val packageId: String? = null,
    @SerialName("package_name")
    val packageName: String? = null,
    @SerialName("package_type_id")
    val packageTypeId: Int? = null,
    @SerialName("purchase_country")
    val purchaseCountry: Country? = null,
    @SerialName("purchase_currency")
    val purchaseCurrency: String? = null,
    @SerialName("purchase_date")
    val purchaseDate: String? = null,
    @SerialName("purchase_price")
    val purchasePrice: String? = null,
    @SerialName("qr_code")
    val qrCode: QrCode? = null
)
