package io.github.jiraiya_hh.epiinfosieben.collect

import org.junit.Assert.assertEquals
import org.junit.Test

class WifiTest {
    @Test
    fun `reads the base's address from its code`() {
        val place = "http://192.168.1.48:8085/f/5ae8bc76da64/"
        assertEquals(place, Wifi.read("http://192.168.1.48:8085/f/5ae8bc76da64/"))
        assertEquals(place, Wifi.read(" http://192.168.1.48:8085/f/5ae8bc76da64\n"))
        // from the page, when a camera scanned the code
        assertEquals(place, Wifi.read("sieben://192.168.1.48:8085/f/5ae8bc76da64/"))
    }

    @Test
    fun `any other code is not a base`() {
        listOf(
            "",
            "eJxLSS1OLsosKMnMzwMAGgsEdQ==",
            "http://192.168.1.48:8085/",
            "http://example.org/f/5ae8bc76da64/more",
            "http://name@example.org/f/5ae8bc76da64/",
            "file:///f/5ae8bc76da64/"
        ).forEach { assertEquals(null, Wifi.read(it)) }
    }
}
