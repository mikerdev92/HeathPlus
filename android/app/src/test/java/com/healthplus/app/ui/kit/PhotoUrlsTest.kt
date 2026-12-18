package com.healthplus.app.ui.kit

import org.junit.Assert.assertEquals
import org.junit.Test

class PhotoUrlsTest {
    @Test
    fun `size query is added only on shop media URLs`() {
        val media = "http://127.0.0.1:8080/api/shop/media/upload-1.png"
        assertEquals("$media?size=s", sizedMediaUrl(media, PhotoSize.SMALL))
        assertEquals("$media?size=m", sizedMediaUrl(media, PhotoSize.MEDIUM))
        assertEquals(media, sizedMediaUrl(media, PhotoSize.LARGE))
        assertEquals("https://cdn.example/a.jpg", sizedMediaUrl("https://cdn.example/a.jpg", PhotoSize.SMALL))
        assertEquals("$media?x=1&size=s", sizedMediaUrl("$media?x=1", PhotoSize.SMALL))
    }
}
