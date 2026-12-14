package me.rerere.ai.provider

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

/**
 * 额度值断言：查询时间不同的同一份余额/用量，在语义上是两次快照，
 * 不能直接 data class equals；这里只比较业务值。
 */
fun assertQuotaValueEquals(expected: ProviderQuota, actual: ProviderQuota?) {
    when (expected) {
        is ProviderQuota.Balance -> {
            assertTrue("expected Balance but was $actual", actual is ProviderQuota.Balance)
            assertEquals(expected.value, (actual as ProviderQuota.Balance).value)
        }

        is ProviderQuota.UsageLimits -> {
            assertTrue("expected UsageLimits but was $actual", actual is ProviderQuota.UsageLimits)
            actual as ProviderQuota.UsageLimits
            assertEquals(expected.windows, actual.windows)
            assertEquals(expected.limitReached, actual.limitReached)
        }
    }
}
