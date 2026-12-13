package com.cutedog.app.life

import org.junit.Assert.*
import org.junit.Test

class ItemSpotTest {
    private val passport = ItemSpot("p", "护照", "衣柜第二层的蓝袋子", true, 12)
    private val cable = ItemSpot("c", "USB 线", "书桌抽屉 A1", false, 8)
    private val rows = listOf(passport, cable)

    @Test fun searchNamePlaceOrBothWhileKeepingRecentOrder() {
        assertEquals(rows, ItemSpot.search(rows, "   "))
        assertEquals(listOf(passport), ItemSpot.search(rows, "护照"))
        assertEquals(listOf(passport), ItemSpot.search(rows, "蓝袋子　 护照"))
        assertEquals(listOf(cable), ItemSpot.search(rows, "ｕｓｂ A１"))
        assertEquals(listOf(cable), ItemSpot.search(rows, "抽屉"))
        assertTrue(ItemSpot.search(rows, "抽屉 护照").isEmpty())
    }

    @Test fun imageSubsamplingCapsBothDimensions() {
        assertEquals(1, itemSample(520, 1000, 1440))
        assertEquals(4, itemSample(4032, 3024, 1440))
        assertEquals(8, itemSample(720, 1440, 192))
        assertEquals(2, itemSample(1441, 700, 1440))
        assertThrows(IllegalArgumentException::class.java) { itemSample(-1, 0, 192) }
    }
}
