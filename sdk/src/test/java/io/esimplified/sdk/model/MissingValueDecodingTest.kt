package io.esimplified.sdk.model

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class MissingValueDecodingTest {

    private val productionJson = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        coerceInputValues = true
    }

    // region eSIM list
    @Test
    fun `an eSIM list decodes when one package has no date_created_epoch`() {
        val payload = """
            [
                {
                    "iccid": "8910-first",
                    "esim_name": "First eSIM",
                    "package_details": [
                        {"status": "ACTIVE", "package_id": "pkg-1", "package_country_name": "Australia"}
                    ]
                },
                {
                    "iccid": "8910-second",
                    "esim_name": "Second eSIM",
                    "package_details": [
                        {"status": "ACTIVE", "package_id": "pkg-2", "date_created_epoch": 1735689600}
                    ]
                }
            ]
        """.trimIndent()

        val esims = productionJson.decodeFromString<List<AssignedEsim>>(payload)

        assertEquals(2, esims.size)
        assertNull(esims[0].packages.single().dateCreatedEpoch)
        assertEquals("pkg-1", esims[0].packages.single().packageID)
        assertEquals(1735689600L, esims[1].packages.single().dateCreatedEpoch)
    }

    @Test
    fun `PackageDetail decodes a null date_created_epoch as null`() {
        val detail = productionJson.decodeFromString<PackageDetail>(
            """{"status": "ACTIVE", "date_created_epoch": null}""",
        )

        assertNull(detail.dateCreatedEpoch)
        assertEquals("ACTIVE", detail.status)
    }
    // endregion

    // region Packages
    @Test
    fun `PackagePlan decodes without price data_GB and validity_days`() {
        val plan = productionJson.decodeFromString<PackagePlan>(
            """{"name": "1 GB / 7 Days", "package_type_id": 42}""",
        )

        assertEquals(42L, plan.packageTypeId)
        assertNull(plan.price)
        assertNull(plan.data)
        assertNull(plan.validityDays)
        assertNull(plan.priceValue)
        assertNull(plan.purchasePrice)
        assertNull(plan.purchasePriceValue)
        assertFalse(plan.isFreePurchase)
        assertFalse(plan.isUnlimited)
        assertFalse(plan.hasDiscount)
    }

    @Test
    fun `PackagePlan decodes null price data_GB and validity_days as null`() {
        val plan = productionJson.decodeFromString<PackagePlan>(
            """{"package_type_id": 42, "price": null, "data_GB": null, "validity_days": null}""",
        )

        assertNull(plan.price)
        assertNull(plan.data)
        assertNull(plan.validityDays)
    }

    @Test
    fun `a package list decodes when one plan has no price`() {
        val payload = """
            [
                {"name": "No price", "package_type_id": 1, "data_GB": 1.0, "validity_days": 7},
                {"name": "Priced", "package_type_id": 2, "price": "9.99", "data_GB": -1, "validity_days": 30}
            ]
        """.trimIndent()

        val plans = productionJson.decodeFromString<List<PackagePlan>>(payload)

        assertEquals(2, plans.size)
        assertNull(plans[0].priceValue)
        assertEquals(9.99, plans[1].priceValue!!, 0.0001)
        assertEquals(true, plans[1].isUnlimited)
    }
    // endregion

    // region Orders
    @Test
    fun `OrderDetail decodes without its money and package values`() {
        val detail = productionJson.decodeFromString<OrderDetail>(
            """{"order_status": "COMPLETE", "package_name": "1 GB / 7 Days"}""",
        )

        assertEquals("COMPLETE", detail.orderStatus)
        assertNull(detail.customerId)
        assertNull(detail.discountAmount)
        assertNull(detail.finalPrice)
        assertNull(detail.orderNumber)
        assertNull(detail.packageDataSize)
        assertNull(detail.packageTypeId)
        assertNull(detail.packageValidity)
        assertNull(detail.price)
        assertNull(detail.discountAmountValue)
        assertNull(detail.finalPriceValue)
        assertNull(detail.priceValue)
    }

    @Test
    fun `OrderDetail decodes a null money value as null`() {
        val detail = productionJson.decodeFromString<OrderDetail>(
            """{"final_price": null, "purchase_price": "9.99", "discount_amount": 0}""",
        )

        assertNull(detail.finalPrice)
        assertNull(detail.finalPriceValue)
        assertEquals(9.99, detail.priceValue!!, 0.0001)
        assertEquals(0.0, detail.discountAmountValue!!, 0.0)
    }

    @Test
    fun `an order history page decodes when one row has no prices or numbers`() {
        val payload = """
            [
                {"order_uuid": "uuid-1", "package_name": "1 GB / 7 Days"},
                {
                    "order_uuid": "uuid-2",
                    "order_number": 1002,
                    "final_price": "9.99",
                    "purchase_price": "9.99",
                    "discount_amount": "0.00",
                    "package_type_id": 42
                }
            ]
        """.trimIndent()

        val orders = productionJson.decodeFromString<List<OrderHistoryItem>>(payload)

        assertEquals(2, orders.size)
        assertEquals("uuid-1", orders[0].orderUUID)
        assertNull(orders[0].orderNumber)
        assertNull(orders[0].finalPrice)
        assertNull(orders[0].purchasePrice)
        assertNull(orders[0].discountAmount)
        assertNull(orders[0].packageTypeId)
        assertEquals(1002, orders[1].orderNumber)
        assertEquals("9.99", orders[1].finalPrice)
    }

    @Test
    fun `OrderInfo decodes with only its order_uuid`() {
        val info = productionJson.decodeFromString<OrderInfo>("""{"order_uuid": "uuid-1"}""")

        assertEquals("uuid-1", info.orderUuid)
        assertNull(info.customer)
        assertNull(info.discountAmount)
        assertNull(info.discountCode)
        assertNull(info.esim)
        assertNull(info.finalPrice)
        assertNull(info.iccid)
        assertNull(info.orderType)
        assertNull(info.packageId)
        assertNull(info.packageName)
        assertNull(info.packageTypeId)
        assertNull(info.purchaseCountry)
        assertNull(info.purchaseCurrency)
        assertNull(info.purchaseDate)
        assertNull(info.purchasePrice)
        assertNull(info.qrCode)
    }

    @Test
    fun `QrCode decodes without its image values`() {
        val qrCode = productionJson.decodeFromString<QrCode>("{}")

        assertNull(qrCode.imageBase64)
        assertNull(qrCode.imageUrl)
    }
    // endregion

    // region Gift cards
    @Test
    fun `GiftCardPreviewResponse decodes without a package`() {
        assertNull(productionJson.decodeFromString<GiftCardPreviewResponse>("{}").giftCardPackage)
    }

    @Test
    fun `GiftCardPackage decodes without a package_type_id`() {
        val response = productionJson.decodeFromString<GiftCardPreviewResponse>(
            """{"package": {"name": "France 3 GB 30 Days"}}""",
        )

        assertEquals("France 3 GB 30 Days", response.giftCardPackage?.name)
        assertNull(response.giftCardPackage?.packageTypeId)
    }
    // endregion

    // region Loyalty
    @Test
    fun `KredsQuoteResponse decodes without pricing`() {
        val quote = productionJson.decodeFromString<KredsQuoteResponse>("""{"package_type_id": 42}""")

        assertEquals(42, quote.packageTypeId)
        assertNull(quote.pricing)
    }

    @Test
    fun `KredsQuotePricing decodes without order_currency`() {
        val quote = productionJson.decodeFromString<KredsQuoteResponse>("""{"pricing": {}}""")

        assertNull(quote.pricing?.orderCurrency)
    }

    @Test
    fun `Kreds quote totals and amounts decode as null when missing`() {
        val payload = """
            {
                "pricing": {
                    "order_currency": {"subtotal": "9.99"},
                    "usd": {"subtotal": "9.99"},
                    "preferred_currency": {}
                },
                "points": {"applied_value": {"currency": {"symbol": "$", "iso": "USD"}}}
            }
        """.trimIndent()

        val quote = productionJson.decodeFromString<KredsQuoteResponse>(payload)

        assertEquals("9.99", quote.pricing?.orderCurrency?.subtotal)
        assertNull(quote.pricing?.orderCurrency?.total)
        assertNull(quote.pricing?.usd?.total)
        assertNull(quote.pricing?.preferredCurrency?.total)
        assertNull(quote.points.appliedValue?.amount)
        assertEquals("USD", quote.points.appliedValue?.currency?.isoCode)
    }

    @Test
    fun `MokafaaOtpInitiateResponse decodes without session_id and expires_at`() {
        val response = productionJson.decodeFromString<MokafaaOtpInitiateResponse>(
            """{"masked_phone_number": "+9665****123"}""",
        )

        assertEquals("+9665****123", response.maskedPhoneNumber)
        assertNull(response.sessionId)
        assertNull(response.expiresAt)
    }
    // endregion

    // region Payments
    @Test
    fun `PaymentMethodSetupIntent decodes without a client_secret`() {
        val intent = productionJson.decodeFromString<PaymentMethodSetupIntent>("""{"customer_id": "cus_123"}""")

        assertEquals("cus_123", intent.customerId)
        assertNull(intent.clientSecret)
    }
    // endregion
}
