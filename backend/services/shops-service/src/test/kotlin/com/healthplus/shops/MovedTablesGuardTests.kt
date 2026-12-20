package com.healthplus.shops

import com.healthplus.shops.support.MovedTablesGuard
import org.flywaydb.core.api.FlywayException
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertDoesNotThrow
import org.junit.jupiter.api.assertThrows
import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** V32 must not drop tables whose data was never moved (an existing database deployed without the move scripts). */
class MovedTablesGuardTests {
    private fun db(name: String): Connection = DriverManager.getConnection("jdbc:h2:mem:$name;MODE=Oracle", "sa", "")

    private fun Connection.run(vararg sql: String) = createStatement().use { s -> sql.forEach { s.execute(it) } }

    @Test
    fun `a database whose old tables hold rows stops until the move is confirmed`() = db("guard_rows").use { c ->
        c.run("CREATE TABLE \"flyway_schema_history\" (\"version\" VARCHAR(50))", "INSERT INTO \"flyway_schema_history\" VALUES ('31')",
            "CREATE TABLE ads (id NUMBER(19))", "INSERT INTO ads VALUES (1)", "CREATE TABLE faq_items (id NUMBER(19))")
        val e = assertThrows<FlywayException> { MovedTablesGuard(confirmed = false).check(c) }
        assertTrue("ads" in e.message!! && "faq_items" !in e.message!! && "SHOP_OLD_TABLES_MOVED" in e.message!!)
        assertDoesNotThrow { MovedTablesGuard(confirmed = true).check(c) }
    }

    @Test
    fun `a new database, empty old tables or one where V32 already ran pass without confirmation`() {
        db("guard_new").use { c -> assertDoesNotThrow { MovedTablesGuard(confirmed = false).check(c) } }
        db("guard_empty").use { c ->
            c.run("CREATE TABLE \"flyway_schema_history\" (\"version\" VARCHAR(50))", "CREATE TABLE ads (id NUMBER(19))")
            assertDoesNotThrow { MovedTablesGuard(confirmed = false).check(c) }
        }
        db("guard_done").use { c ->
            c.run("CREATE TABLE \"flyway_schema_history\" (\"version\" VARCHAR(50))", "INSERT INTO \"flyway_schema_history\" VALUES ('32')",
                "CREATE TABLE ads (id NUMBER(19))", "INSERT INTO ads VALUES (1)")
            assertDoesNotThrow { MovedTablesGuard(confirmed = false).check(c) }
        }
    }

    @Test
    fun `the guard checks exactly the tables V32 drops`() {
        val v32 = File("src/main/resources/db/migration/V32__drop_moved_tables.sql").readText()
        val dropped = Regex("""DROP TABLE (\w+)""").findAll(v32).map { it.groupValues[1] }.toSet()
        assertEquals(dropped, MovedTablesGuard.MOVED_TABLES.toSet())
        assertEquals(MovedTablesGuard.DROP_VERSION, "32")
    }
}
