package com.healthplus.app.data.remote

import com.healthplus.app.core.ApiResult
import com.healthplus.app.data.remote.shop.enumOr
import com.healthplus.app.data.remote.shop.enumOrNull
import com.healthplus.app.data.remote.shop.zip
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncedTest {
    private val offline = ApiResult.Failure(ApiResult.Kind.NETWORK)

    @Test
    fun `fresh load replaces the value and marks data loaded`() = runBlocking {
        val s = Synced(emptyList<Int>()) { Loaded(listOf(1, 2), false, 0L, null) }
        s.refresh().join()
        assertEquals(listOf(1, 2), s.current)
        assertEquals(1, s.version.value)
        assertTrue(s.status.value.hasData)
        assertNull(s.status.value.savedAt)
        assertFalse(s.status.value.loading)
    }

    @Test
    fun `saved copy shows when it was saved`() = runBlocking {
        val s = Synced(0) { Loaded(7, true, 1234L, offline) }
        s.refresh().join()
        assertEquals(7, s.current)
        assertEquals(1234L, s.status.value.savedAt)
        assertEquals(offline, s.status.value.failure)
    }

    @Test
    fun `failure with nothing saved keeps the value and reports it`() = runBlocking {
        var calls = 0
        val s = Synced("start") { calls++; Loaded<String>(null, false, 0L, offline) }
        s.refresh().join()
        assertEquals("start", s.current)
        assertEquals(0, s.version.value)
        assertFalse(s.status.value.hasData)
        assertEquals(offline, s.status.value.failure)
        // A getter does not retry a failed load by itself (Retry does).
        s.loadIfNeeded()
        assertEquals(1, calls)
    }

    @Test
    fun `successful write reloads this area and the others it affects`() = runBlocking {
        var a = 0
        var b = 0
        val first = Synced(0) { Loaded(++a, false, 0L, null) }
        val second = Synced(0) { Loaded(++b, false, 0L, null) }
        first.refresh().join()
        second.refresh().join()
        val r = first.write(second) { ApiEnvelope(true, "ok") }
        assertEquals(ApiResult.Success("ok"), r)
        assertEquals(2, first.current)
        assertEquals(2, second.current)
    }

    @Test
    fun `refused write changes nothing`() = runBlocking {
        var a = 0
        val s = Synced(0) { Loaded(++a, false, 0L, null) }
        s.refresh().join()
        val r = s.write { ApiEnvelope<String>(false, null, ApiErrorDto("OVERLAP", "taken")) }
        assertEquals("OVERLAP", (r as ApiResult.Failure).code)
        assertEquals(1, s.current)
    }

    @Test
    fun `load status keeps hasData after a later failure`() {
        val l = LoadStatus()
        assertEquals(listOf(1), l.track(Loaded(listOf(1), false, 0L, null)))
        assertNull(l.track(Loaded<List<Int>>(null, false, 0L, offline)))
        assertTrue(l.status.value.hasData)
        assertEquals(offline, l.status.value.failure)
    }

    @Test
    fun `zip needs both values and keeps the first failure`() {
        val ok = Loaded(1, false, 0L, null)
        val saved = Loaded("x", true, 50L, offline)
        val both = ok.zip(saved)
        assertEquals(1 to "x", both.data)
        assertTrue(both.fromCache)
        assertEquals(50L, both.savedAt)
        assertNull(ok.zip(Loaded<String>(null, false, 0L, offline)).data)
    }

    private enum class Colour { RED, BLUE }

    @Test
    fun `unknown enum names fall back`() {
        assertEquals(Colour.BLUE, enumOr("BLUE", Colour.RED))
        assertEquals(Colour.RED, enumOr("GREEN", Colour.RED))
        assertNull(enumOrNull<Colour>(null))
    }
}
