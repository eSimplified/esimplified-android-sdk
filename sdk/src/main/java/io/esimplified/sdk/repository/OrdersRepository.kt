package io.esimplified.sdk.repository

import io.esimplified.sdk.model.OrderHistoryItem
import io.esimplified.sdk.model.OrderDetail
import io.esimplified.sdk.model.OrderSettlement
import io.esimplified.sdk.model.OrdersPage
import io.esimplified.sdk.model.isFulfilled
import io.esimplified.sdk.model.isSettlementFailure
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

interface OrdersRepository {

    // region Reads
    suspend fun getOrderHistory(
        withLoyaltyPoints: Boolean = false,
        forceRefresh: Boolean = false,
        cacheTTL: Duration = ORDERS_LIST_TTL,
    ): List<OrderHistoryItem>

    suspend fun getOrderDetails(
        orderUuid: String,
        forceRefresh: Boolean = false,
        cacheTTL: Duration = ORDER_DETAIL_TTL,
    ): OrderDetail

    suspend fun getOrdersPage(
        limit: Int = ORDERS_PAGE_LIMIT,
        offset: Int = 0,
        withLoyaltyPoints: Boolean = false,
        forceRefresh: Boolean = false,
        cacheTTL: Duration = ORDERS_LIST_TTL,
    ): OrdersPage
    // endregion

    // region Result reads
    suspend fun getOrderHistoryResult(
        withLoyaltyPoints: Boolean = false,
        forceRefresh: Boolean = false,
        cacheTTL: Duration = ORDERS_LIST_TTL,
    ): RepositoryResult<List<OrderHistoryItem>> =
        RepositoryResult(
            getOrderHistory(
                withLoyaltyPoints = withLoyaltyPoints,
                forceRefresh = forceRefresh,
                cacheTTL = cacheTTL,
            )
        )

    suspend fun getOrderDetailsResult(
        orderUuid: String,
        forceRefresh: Boolean = false,
        cacheTTL: Duration = ORDER_DETAIL_TTL,
    ): RepositoryResult<OrderDetail?> =
        RepositoryResult(getOrderDetails(orderUuid, forceRefresh, cacheTTL))

    suspend fun getOrdersPageResult(
        limit: Int = ORDERS_PAGE_LIMIT,
        offset: Int = 0,
        withLoyaltyPoints: Boolean = false,
        forceRefresh: Boolean = false,
        cacheTTL: Duration = ORDERS_LIST_TTL,
    ): RepositoryResult<OrdersPage>
    // endregion

    // region Invoice
    suspend fun getOrderInvoice(orderUuid: String): ByteArray
    // endregion

    // region Settlement
    suspend fun awaitSettlement(
        orderUuid: String,
        interval: Duration = SETTLEMENT_INTERVAL,
        timeout: Duration = SETTLEMENT_TIMEOUT,
    ): OrderSettlement {
        require(interval.isPositive()) { "interval must be positive" }
        val deadline = TimeSource.Monotonic.markNow() + timeout
        while (true) {
            val result = runCatching {
                withTimeoutOrNull(maxOf(-deadline.elapsedNow(), interval)) {
                    getOrderDetailsResult(orderUuid, forceRefresh = true, cacheTTL = Duration.ZERO)
                }
            }.onFailure { if (it is CancellationException) throw it }.getOrNull()
            val order = result?.takeUnless { it.didFail }?.value
            if (order != null) {
                if (order.isSettlementFailure) return OrderSettlement.Failed(order)
                if (order.isFulfilled) return OrderSettlement.Fulfilled(order)
            }
            if (deadline.hasPassedNow()) return OrderSettlement.Pending
            delay(minOf(interval, -deadline.elapsedNow()))
        }
    }
    // endregion

    // region Writes
    suspend fun trackOrder(orderUuid: String)
    // endregion

    // region Cache
    suspend fun invalidateCache() = Unit
    // endregion

    companion object {
        val ORDERS_LIST_TTL: Duration = 600.seconds
        val ORDER_DETAIL_TTL: Duration = 300.seconds
        const val ORDERS_PAGE_LIMIT: Int = 100
        val SETTLEMENT_INTERVAL: Duration = 3.seconds
        val SETTLEMENT_TIMEOUT: Duration = 120.seconds
    }
}
