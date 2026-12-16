package com.example.equalizer

import com.example.equalizer.data.AutoEqCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoEqCatalogTest {
    private val index = """
        # Index
        - [Sennheiser HD 600](./oratory1990/over-ear/Sennheiser%20HD%20600) by oratory1990
        - [Sennheiser HD 600](./Rtings/over-ear/Sennheiser%20HD%20600) by Rtings
        - [Sennheiser HD 650](./crinacle/GRAS%2043AG-7%20over-ear/Sennheiser%20HD%20650) by crinacle on GRAS 43AG-7
        - [Apple AirPods Pro (2nd generation)](./Rtings/in-ear/Apple%20AirPods%20Pro%20(2nd%20generation)) by Rtings
        - [Evil](./../../etc) by nobody
        Some other line
    """.trimIndent()

    private val entries = AutoEqCatalog.parseIndex(index)

    @Test
    fun `index lines become entries and unsafe paths are dropped`() {
        assertEquals(4, entries.size)
        val hd650 = entries[2]
        assertEquals("Sennheiser HD 650", hd650.name)
        assertEquals("crinacle/GRAS%2043AG-7%20over-ear/Sennheiser%20HD%20650", hd650.path)
        assertEquals("crinacle on GRAS 43AG-7", hd650.source)
        assertEquals("Apple%20AirPods%20Pro%20(2nd%20generation)", entries[3].path.substringAfterLast('/'))
    }

    @Test
    fun `search matches all words and prefers oratory1990`() {
        val results = AutoEqCatalog.search(entries, "hd 600 sennheiser")
        assertEquals(listOf("oratory1990", "Rtings"), results.map { it.source })
    }

    @Test
    fun `matches at word starts come before matches inside words`() {
        val list = AutoEqCatalog.parseIndex(
            """
            - [Denon AH-D600](./Innerfidelity/over-ear/Denon%20AH-D600) by Innerfidelity
            - [Sennheiser HD 600](./oratory1990/over-ear/Sennheiser%20HD%20600) by oratory1990
            """.trimIndent(),
        )
        assertEquals(
            listOf("Sennheiser HD 600", "Denon AH-D600"),
            AutoEqCatalog.search(list, "hd600").map { it.name },
        )
    }

    @Test
    fun `search ignores spacing and punctuation`() {
        assertEquals(2, AutoEqCatalog.search(entries, "HD600").size)
        assertEquals(1, AutoEqCatalog.search(entries, "airpods pro 2nd").size)
        assertTrue(AutoEqCatalog.search(entries, "  ").isEmpty())
    }

    @Test
    fun `names starting with the query come first`() {
        val results = AutoEqCatalog.search(entries, "sennheiser")
        assertEquals("Sennheiser HD 600", results.first().name)
        assertEquals(3, results.size)
    }
}
