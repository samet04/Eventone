package com.example.equalizer

import com.example.equalizer.data.Versions
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VersionsTest {
    @Test
    fun `numeric parts are compared as numbers`() {
        assertTrue(Versions.isNewer("1.10", "1.9"))
        assertTrue(Versions.isNewer("2.0", "1.9.9"))
        assertTrue(Versions.isNewer("1.0.1", "1.0"))
        assertFalse(Versions.isNewer("1.9", "1.10"))
    }

    @Test
    fun `equal versions are not an update`() {
        assertFalse(Versions.isNewer("1.0", "1.0"))
        assertFalse(Versions.isNewer("1.0.0", "1.0"))
        assertFalse(Versions.isNewer("v1.0", "1.0"))
    }

    @Test
    fun `tags without a version are ignored`() {
        assertFalse(Versions.isNewer("latest", "1.0"))
        assertFalse(Versions.isNewer("", "1.0"))
        assertFalse(Versions.isNewer("99999999999999999999999", "1.0"))
    }
}
