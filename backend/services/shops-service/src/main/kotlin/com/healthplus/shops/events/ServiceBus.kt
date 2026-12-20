package com.healthplus.shops.events

import com.azure.core.amqp.AmqpRetryOptions
import com.azure.core.util.BinaryData
import com.azure.identity.DefaultAzureCredentialBuilder
import com.azure.messaging.servicebus.ServiceBusClientBuilder
import com.azure.messaging.servicebus.ServiceBusMessage
import com.azure.messaging.servicebus.ServiceBusProcessorClient
import com.azure.messaging.servicebus.ServiceBusSenderClient
import com.fasterxml.jackson.databind.ObjectMapper
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.time.Duration

/** Sends to the topic; every shops-service instance reads the same subscription (competing consumers). */
class ServiceBusEventBus(private val sender: ServiceBusSenderClient, private val json: ObjectMapper) : EventBus {
    private val log = LoggerFactory.getLogger(javaClass)

    override fun send(subject: String, eventId: String, body: Any): Boolean = try {
        sender.sendMessage(
            ServiceBusMessage(BinaryData.fromBytes(json.writeValueAsBytes(body)))
                // Same id twice within the topic's duplicate-detection window is dropped by Service Bus.
                .setMessageId(eventId)
                .setSubject(subject)
                .setContentType("application/json"),
        )
        true
    } catch (e: Exception) {
        log.warn("Service Bus send failed ({} {}); writing directly", subject, eventId, e)
        false
    }
}

/**
 * Azure Service Bus, only when a namespace (managed identity, on Azure) or a connection string (anywhere else) is
 * set. Without either, notifications and the audit trail are written straight to the database.
 */
@Configuration
@ConditionalOnExpression("'\${healthplus.service-bus.namespace:}' != '' or '\${healthplus.service-bus.connection-string:}' != ''")
class ServiceBusConfig(
    @Value("\${healthplus.service-bus.namespace:}") private val namespace: String,
    @Value("\${healthplus.service-bus.connection-string:}") private val connectionString: String,
    @Value("\${healthplus.service-bus.topic:shop-events}") private val topic: String,
    @Value("\${healthplus.service-bus.subscription:shops-service}") private val subscription: String,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    private fun builder(): ServiceBusClientBuilder {
        val b = ServiceBusClientBuilder().retryOptions(AmqpRetryOptions().setMaxRetries(2).setTryTimeout(Duration.ofSeconds(10)))
        return if (connectionString.isNotBlank()) b.connectionString(connectionString)
        else b.fullyQualifiedNamespace(namespace).credential(DefaultAzureCredentialBuilder().build())
    }

    @Bean(destroyMethod = "close")
    fun serviceBusSender(): ServiceBusSenderClient = builder().sender().topicName(topic).buildClient()

    @Bean
    fun eventBus(sender: ServiceBusSenderClient, json: ObjectMapper): EventBus = ServiceBusEventBus(sender, json)

    /** Writes what arrives; a failure abandons the message, Service Bus delivers it again (then dead-letters it). */
    @Bean(initMethod = "start", destroyMethod = "close")
    fun serviceBusProcessor(store: EventStore, json: ObjectMapper): ServiceBusProcessorClient =
        builder().processor().topicName(topic).subscriptionName(subscription)
            .maxConcurrentCalls(4)
            .processMessage { ctx -> store.receive(ctx.message.subject.orEmpty(), ctx.message.body.toString(), json) }
            .processError { ctx -> log.warn("Service Bus receive error ({})", ctx.errorSource, ctx.exception) }
            .buildProcessorClient()
}
