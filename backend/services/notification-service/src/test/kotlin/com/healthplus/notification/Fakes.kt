package com.healthplus.notification

import com.healthplus.notification.clients.AuditRecord
import com.healthplus.notification.clients.CustomerItemView
import com.healthplus.notification.clients.OrderClient
import com.healthplus.notification.clients.ProductFacts
import com.healthplus.notification.clients.ProductsClient
import com.healthplus.notification.clients.ShopClient
import com.healthplus.notification.clients.ShopInfo
import com.healthplus.notification.clients.ShopName
import com.healthplus.notification.clients.UserClient
import com.healthplus.notification.clients.UserDto
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Primary
import java.time.Instant
import java.time.LocalDate
import java.util.concurrent.CopyOnWriteArrayList

/** shops-service: shops by id (with their owners) and the audit entries it was sent. */
class FakeShop : ShopClient {
    val shops = mutableMapOf<Long, ShopInfo>()
    val audits = CopyOnWriteArrayList<AuditRecord>()

    override fun names(ids: List<Long>) = ids.mapNotNull { shops[it] }.map { ShopName(it.id, it.name) }
    override fun ownedBy(userIds: List<Long>) = shops.values.filter { it.ownerUserId in userIds }
    override fun audit(entry: AuditRecord) { audits += entry }
}

class FakeProducts : ProductsClient {
    val products = mutableMapOf<Long, ProductFacts>()
    override fun snapshots(ids: List<Long>) = ids.map { products[it] ?: ProductFacts(it, deleted = true) }
}

class FakeOrders : OrderClient {
    val items = mutableMapOf<Pair<Long, String>, List<CustomerItemView>>()
    override fun customerItems(shopId: Long, clientName: String) = items[shopId to clientName].orEmpty()

    fun bought(shopId: Long, clientName: String, product: String) {
        items[shopId to clientName] = listOf(CustomerItemView(1, "P1", product, 2, Instant.now(), 1))
    }
}

class FakeUsers : UserClient {
    val names = mutableMapOf<Long, String>()
    override fun get(id: Long) = UserDto(id, names[id] ?: "Wang Fang", LocalDate.now().minusYears(30).minusDays(1))
}

@TestConfiguration
class FakesConfig {
    @Bean @Primary fun fakeShop() = FakeShop()
    @Bean @Primary fun fakeProducts() = FakeProducts()
    @Bean @Primary fun fakeOrders() = FakeOrders()
    @Bean @Primary fun fakeUsers() = FakeUsers()
}
