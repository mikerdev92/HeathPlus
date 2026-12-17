package com.healthplus.app.data.session

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.security.SecureRandom

/** The sealing used for tokens on Android 4.4–5.1. */
class SealedBoxTest {
    private val keys = ByteArray(SealedBox.KEYS_SIZE).also { SecureRandom().nextBytes(it) }
    private val token = "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiI2NyJ9.c2lnbmF0dXJl".toByteArray()

    @Test
    fun `sealed tokens open with the same keys`() {
        val sealed = SealedBox(keys).seal(token)
        assertArrayEquals(token, SealedBox(keys).open(sealed))
        assertNotEquals(sealed, SealedBox(keys).seal(token)) // a fresh IV each time
        assertNotEquals(-1, sealed.indexOf(':'))
    }

    @Test
    fun `changed values and other keys are refused`() {
        val sealed = SealedBox(keys).seal(token)
        val flipped = sealed.substring(0, 40) + (if (sealed[40] == '0') '1' else '0') + sealed.substring(41)
        assertNull(SealedBox(keys).open(flipped))
        assertNull(SealedBox(ByteArray(SealedBox.KEYS_SIZE)).open(sealed))
        assertNull(SealedBox(keys).open("not:sealed"))
        assertNull(SealedBox(keys).open("zz:00:00"))
    }

    @Test
    fun `plain tokens from older versions are recognised`() {
        assert(!TokenCipher.isSealed(String(token)))
        assert(TokenCipher.isSealed("k1:abc:def") && TokenCipher.isSealed("k0:00:00:00"))
    }
}
