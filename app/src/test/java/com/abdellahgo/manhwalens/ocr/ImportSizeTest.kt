package com.abdellahgo.manhwalens.ocr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ImportSizeTest {
    @Test
    fun keepsNarrowStripAtNativeResolutionWithinBudget() {
        assertEquals(640 to 6400, importSize(640, 6400))
    }

    @Test
    fun keepsOrdinaryImagesWithinExistingLimit() {
        assertEquals(3200 to 2400, importSize(4800, 3600))
    }

    @Test
    fun capsLargeStripsBySideAndArea() {
        val (width, height) = importSize(1300, 20_000)
        assertTrue(height <= 9600)
        assertTrue(width * height <= 5_010_000)
        assertTrue(height > 3200)
    }
}
