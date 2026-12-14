package me.rerere.ai.provider

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import kotlin.time.Instant

class ProviderQuotaSnapshotTest {
    @Test
    fun `same balance fetched at different times is a new snapshot`() {
        val first = ProviderQuota.Balance("$1.00", Instant.parse("2026-12-13T08:00:00Z"))
        val second = ProviderQuota.Balance("$1.00", Instant.parse("2026-12-14T08:00:00Z"))

        // 不能让 StateFlow / Compose 把第二次查询当成旧值吞掉
        assertNotEquals(first, second)
        assertEquals(first.value, second.value)
        assertNotEquals(first.hashCode(), second.hashCode())
    }

    @Test
    fun `same usage fetched at different times is a new snapshot`() {
        val first = ProviderQuota.UsageLimits(
            windows = listOf(UsageWindow(40.0, 300, null)),
            limitReached = false,
            fetchedAt = Instant.parse("2026-12-13T08:00:00Z"),
        )
        val second = first.copy(fetchedAt = Instant.parse("2026-12-13T08:02:00Z"))

        assertNotEquals(first, second)
        assertEquals(first.windows, second.windows)
    }

    @Test
    fun `quota value comparison ignores only the timestamp when explicitly asked`() {
        val first = ProviderQuota.Balance("$1.00", Instant.parse("2026-12-13T08:00:00Z"))
        val second = ProviderQuota.Balance("$1.00", Instant.parse("2026-12-14T08:00:00Z"))

        assertQuotaValueEquals(first, second)
    }
}
