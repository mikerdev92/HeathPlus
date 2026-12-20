package com.healthplus.shops

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import org.springframework.jdbc.core.JdbcTemplate

/** Notifications waiting in the outbox for notification-service (which keeps the inbox), oldest first. */
fun JdbcTemplate.notices(json: ObjectMapper): List<JsonNode> =
    queryForList("SELECT body FROM outbox_events WHERE event_type = 'NOTIFICATION' ORDER BY id", String::class.java).map { json.readTree(it) }
