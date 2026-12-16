package com.healthplus.app.ui.navigation

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The navigation graph refuses a route registered twice, and only at app start (a crash the compiler cannot see).
 * This reads AppGraph.kt and checks each fixed route is registered once.
 */
class AppGraphRoutesTest {
    @Test
    fun `every fixed route is registered once`() {
        val file = listOf("src/main/java/com/healthplus/app/ui/navigation/AppGraph.kt", "app/src/main/java/com/healthplus/app/ui/navigation/AppGraph.kt")
            .map(::File).first { it.exists() }
        val routes = Regex("""fragment<[\w.]+>\(\s*(Routes\.[A-Z_]+)\s*\)""").findAll(file.readText()).map { it.groupValues[1] }.toList()
        val twice = routes.groupBy { it }.filterValues { it.size > 1 }.keys
        assertTrue("registered more than once: $twice", twice.isEmpty())
        assertTrue("no routes found", routes.size > 20)
    }
}
