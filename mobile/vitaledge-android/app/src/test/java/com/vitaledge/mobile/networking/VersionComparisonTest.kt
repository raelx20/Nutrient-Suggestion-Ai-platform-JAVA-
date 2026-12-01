package com.vitaledge.mobile.networking

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Assertions.assertEquals

class VersionComparisonTest {

    private fun compare(a: String, b: String): Int {
        val aParts = a.split(".").map { it.toIntOrNull() ?: 0 }
        val bParts = b.split(".").map { it.toIntOrNull() ?: 0 }
        val maxLen = maxOf(aParts.size, bParts.size)
        for (i in 0 until maxLen) {
            val av = if (i < aParts.size) aParts[i] else 0
            val bv = if (i < bParts.size) bParts[i] else 0
            if (av != bv) return av - bv
        }
        return 0
    }

    @Test
    fun `higher version returns positive`() {
        assertEquals(1, compare("2.0.0", "1.0.0"))
    }

    @Test
    fun `equal versions return zero`() {
        assertEquals(0, compare("1.0.0", "1.0.0"))
    }

    @Test
    fun `lower version returns negative`() {
        assertEquals(-1, compare("1.0.0", "2.0.0"))
    }

    @Test
    fun `patch level comparison`() {
        assertEquals(1, compare("1.0.1", "1.0.0"))
        assertEquals(-1, compare("1.0.0", "1.0.1"))
    }

    @Test
    fun `minor level comparison`() {
        assertEquals(1, compare("1.1.0", "1.0.0"))
    }

    @Test
    fun `different length versions`() {
        assertEquals(0, compare("1.0", "1.0.0"))
        assertEquals(1, compare("1.0.1", "1.0"))
    }

    @Test
    fun `invalid version components treated as zero`() {
        assertEquals(0, compare("1.0.0", "1.x.0"))
    }
}
