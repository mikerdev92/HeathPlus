package com.healthplus.shops

import com.azure.messaging.servicebus.ServiceBusClientBuilder
import com.fasterxml.jackson.databind.ObjectMapper
import com.healthplus.shops.events.EventBus
import com.healthplus.shops.events.EventStore
import com.healthplus.shops.events.EventSubject
import com.healthplus.shops.events.NotificationMessage
import com.healthplus.shops.events.ServiceBusEventBus
import com.healthplus.shops.notify.Notifier
import com.healthplus.shops.support.Auditor
import com.healthplus.shops.support.Caller
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.ActiveProfiles
import org.springframework.transaction.support.TransactionTemplate
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The audit trail through a message queue (notifications go to notification-service through the outbox). [QueueStub] stands in for Azure Service Bus: it keeps
 * what is sent and hands it to the listener ([EventStore.receive]) the way the Service Bus processor does.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(EventBusTests.Stub::class)
class EventBusTests {
    @Autowired lateinit var notifier: Notifier
    @Autowired lateinit var auditor: Auditor
    @Autowired lateinit var store: EventStore
    @Autowired lateinit var queue: QueueStub
    @Autowired lateinit var jdbc: JdbcTemplate
    @Autowired lateinit var json: ObjectMapper
    @Autowired lateinit var tx: TransactionTemplate

    class QueueStub : EventBus {
        data class Sent(val subject: String, val id: String, val body: String)
        val sent = CopyOnWriteArrayList<Sent>()
        @Volatile var down = false
        lateinit var deliver: (Sent) -> Unit
        lateinit var json: ObjectMapper

        override fun send(subject: String, eventId: String, body: Any): Boolean {
            if (down) return false
            val s = Sent(subject, eventId, json.writeValueAsString(body))
            sent += s
            deliver(s)
            return true
        }
    }

    @TestConfiguration
    class Stub {
        @Bean fun queueStub(store: EventStore, json: ObjectMapper) = QueueStub().also { q ->
            q.json = json
            q.deliver = { store.receive(it.subject, it.body, json) }
        }
    }

    private val user = 6101L

    @BeforeEach
    fun clean() {
        listOf("outbox_events", "audit_log").forEach { jdbc.execute("DELETE FROM $it") }
        queue.sent.clear()
        queue.down = false
    }

    private fun notices(): List<com.fasterxml.jackson.databind.JsonNode> = jdbc.notices(json).filter { it["userId"]?.asLong() == user }

    /** Sending happens off the request thread: wait for it. */
    private fun waitFor(what: String, check: () -> Boolean) {
        val until = System.currentTimeMillis() + 5_000
        while (!check()) {
            if (System.currentTimeMillis() > until) throw AssertionError("Timed out waiting for $what")
            Thread.sleep(20)
        }
    }

    @Test
    fun `notifications go to notification-service through the outbox, never the queue, and a rollback sends nothing`() {
        tx.executeWithoutResult { notifier.toUser(user, "ORDER_SHIPPED", mapOf("orderNo" to "R1", "shop" to "Shop"), 7) }
        assertEquals(listOf("ORDER_SHIPPED"), notices().map { it["type"].asText() })
        assertTrue(queue.sent.none { it.subject == EventSubject.NOTIFICATION })

        tx.executeWithoutResult { status ->
            notifier.toUser(user, "ORDER_SHIPPED", mapOf("orderNo" to "R2"), 8)
            status.setRollbackOnly()
        }
        assertEquals(1, notices().size)
    }

    @Test
    fun `a notification still on the queue from an older instance is passed on`() {
        val m = NotificationMessage("old-1", "USER", user, null, "ORDER_SHIPPED", null, "9", java.time.Instant.now())
        store.receive(EventSubject.NOTIFICATION, json.writeValueAsString(m), json)
        assertEquals("old-1", notices().single()["eventId"].asText())
    }

    @Test
    fun `when the queue cannot be reached the audit entry is written directly`() {
        queue.down = true
        tx.executeWithoutResult { auditor.record(Caller(user, emptySet()), "TEST_ACTION", "Order", 9, null, "direct") }
        waitFor("the direct audit write") { jdbc.queryForObject("SELECT COUNT(*) FROM audit_log WHERE action = 'TEST_ACTION'", Int::class.java) == 1 }
    }

    @Test
    fun `audit entries go through the queue and are written once`() {
        tx.executeWithoutResult { auditor.record(Caller(user, emptySet()), "TEST_ACTION", "Order", 10, 3L, "through the queue") }
        waitFor("the audit entry") { jdbc.queryForObject("SELECT COUNT(*) FROM audit_log WHERE action = 'TEST_ACTION'", Int::class.java) == 1 }
        val m = queue.sent.single { it.subject == EventSubject.AUDIT }
        store.receive(m.subject, m.body, json)
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM audit_log WHERE action = 'TEST_ACTION'", Int::class.java))
        val row = jdbc.queryForMap("SELECT detail, shop_id, event_id FROM audit_log WHERE action = 'TEST_ACTION'")
        assertEquals("through the queue", row["DETAIL"])
        assertEquals(m.id, row["EVENT_ID"])
    }

    @Test
    fun `the Azure SDK runs on this Spring Boot's libraries and reports an unreachable namespace`() {
        // A namespace nobody listens on: the real Service Bus client must fail fast and say so (false), not throw.
        val sender = ServiceBusClientBuilder()
            .retryOptions(com.azure.core.amqp.AmqpRetryOptions().setMaxRetries(0).setTryTimeout(java.time.Duration.ofSeconds(5)))
            .connectionString("Endpoint=sb://127.0.0.1:1/;SharedAccessKeyName=test;SharedAccessKey=dGVzdA==")
            .sender().topicName("shop-events").buildClient()
        sender.use { s ->
            val bus = ServiceBusEventBus(s, json)
            val m = NotificationMessage("e-1", "USER", user, null, "ORDER_SHIPPED", null, null, Instant.now())
            assertFalse(bus.send(EventSubject.NOTIFICATION, m.eventId, m))
        }
    }
}
