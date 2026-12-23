package com.flowzx.android.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RegionDetectorTest {
    @Test
    fun wordsNotSubstrings() {
        for (n in listOf("Node 1", "Premium", "Santa", "Bonus", "Status", "Cache", "Auto")) assertNull(n, RegionDetector.code(n))
        val cases = mapOf(
            "Russia 01" to "RU", "HK01" to "HK", "us-west" to "US", "[JP] Tokyo" to "JP", "香港 IPLC" to "HK",
            "🇸🇬 Node" to "SG", "UK London" to "GB", "德国 DE2" to "DE", "印尼 1" to "ID", "印度尼西亚" to "ID", "印度 1" to "IN",
            "🇫🇷 US relay" to "FR"
        )
        for ((name, code) in cases) assertEquals(name, code, RegionDetector.code(name))
        assertEquals("🇬🇧 UK", RegionDetector.badge("London"))
    }
}
