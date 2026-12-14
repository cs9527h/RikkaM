package me.rerere.rikkahub.ui.components.ai

import java.time.ZoneId
import kotlin.time.Instant
import me.rerere.ai.provider.ProviderQuota
import me.rerere.rikkahub.utils.SimpleCache
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ProviderQuotaTextTest {
    private val zone = ZoneId.of("Asia/Shanghai")

    @Test
    fun `same day timestamp shows only the clock`() {
        val fetched = Instant.parse("2026-12-14T06:30:00Z") // 14:30 CST
        val now = Instant.parse("2026-12-14T08:00:00Z")

        assertEquals("14:30", fetched.quotaTimeLabel(now = now, zone = zone))
    }

    @Test
    fun `cross day timestamp keeps the date so a stale quota is visible`() {
        val fetched = Instant.parse("2026-12-13T06:30:00Z") // 12-13 14:30 CST
        val now = Instant.parse("2026-12-14T08:00:00Z")

        assertEquals("12-13 14:30", fetched.quotaTimeLabel(now = now, zone = zone))
    }

    @Test
    fun `cache keeps a quota for two minutes then expires`() {
        var clock = 1_000L
        val cache = SimpleCache<String, ProviderQuota>(
            expireAfterWriteMillis = ProviderQuotaCachePolicy.TTL_MILLIS,
            maximumSize = ProviderQuotaCachePolicy.MAX_ENTRIES,
            now = { clock },
        )
        val first = ProviderQuota.Balance("$1.00", Instant.fromEpochMilliseconds(clock))

        cache.put("provider", first)
        assertNotNull(cache.getIfPresent("provider"))

        clock += ProviderQuotaCachePolicy.TTL_MILLIS
        assertNotNull(cache.getIfPresent("provider"))

        clock += 1
        assertNull(cache.getIfPresent("provider"))
    }

    @Test
    fun `expired cache allows a new snapshot of the same balance to surface`() {
        var clock = 1_000L
        val cache = SimpleCache<String, ProviderQuota>(
            expireAfterWriteMillis = ProviderQuotaCachePolicy.TTL_MILLIS,
            maximumSize = ProviderQuotaCachePolicy.MAX_ENTRIES,
            now = { clock },
        )
        val first = ProviderQuota.Balance("$1.00", Instant.fromEpochMilliseconds(clock))
        cache.put("provider", first)

        clock += ProviderQuotaCachePolicy.TTL_MILLIS + 1
        assertNull(cache.getIfPresent("provider"))

        val second = ProviderQuota.Balance("$1.00", Instant.fromEpochMilliseconds(clock))
        cache.put("provider", second)
        val cached = cache.getIfPresent("provider") as ProviderQuota.Balance
        assertEquals(second.fetchedAt, cached.fetchedAt)
    }
}
