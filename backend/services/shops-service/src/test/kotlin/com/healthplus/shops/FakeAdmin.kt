package com.healthplus.shops

import com.healthplus.shops.admin.AuditBatch
import com.healthplus.shops.admin.AuditClient
import com.healthplus.shops.settings.SettingsClient
import com.healthplus.shops.settings.SettingsView
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Primary

/** admin-service in tests: the platform settings a test sets, and the audit entries forwarded to it. */
class FakeAdmin : SettingsClient, AuditClient {
    override fun current(): SettingsView = settings

    override fun entries(batch: AuditBatch): Map<String, Int> {
        received += batch.entries
        return mapOf("written" to batch.entries.size)
    }

    companion object {
        @Volatile var settings = SettingsView()
        val received = java.util.concurrent.CopyOnWriteArrayList<com.healthplus.shops.admin.AuditRecord>()

        /** The defaults: no maintenance, 24 processing hours. */
        fun reset() {
            settings = SettingsView()
        }
    }
}

@Configuration
class FakeAdminConfig {
    @Bean
    @Primary
    fun fakeAdmin(): FakeAdmin = FakeAdmin()
}
