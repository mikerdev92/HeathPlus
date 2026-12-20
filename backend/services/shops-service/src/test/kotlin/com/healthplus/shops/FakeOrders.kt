package com.healthplus.shops

import com.healthplus.shops.order.ApplyOrderChange
import com.healthplus.shops.order.OrdersClient
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Primary

/*
 * order-service as shops-service's tests see it: it records the approved order changes shops-service forwards. Tests put
 * orders into the read copy directly (or through OrderMoves), as order-service's sync would.
 */
class FakeOrders : OrdersClient {
    /** Approved order changes shops-service forwarded, in order. */
    val applied: MutableList<ApplyOrderChange> = java.util.Collections.synchronizedList(mutableListOf())

    fun reset() = applied.clear()

    override fun applyChange(req: ApplyOrderChange) {
        applied += req
    }
}

@Configuration
class FakeOrdersConfig {
    @Bean
    @Primary
    fun fakeOrders(): FakeOrders = FakeOrders()
}
