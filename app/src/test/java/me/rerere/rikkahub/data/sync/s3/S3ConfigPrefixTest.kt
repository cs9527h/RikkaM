package me.rerere.rikkahub.data.sync.s3

import org.junit.Assert.assertEquals
import org.junit.Test

class S3ConfigPrefixTest {

    @Test
    fun `default prefix keeps the historical rikkahub_backups bucket layout`() {
        assertEquals("rikkahub_backups/", S3Config().backupPrefix())
    }

    @Test
    fun `custom path is normalized with a trailing slash`() {
        assertEquals("team-a/", S3Config(path = "team-a").backupPrefix())
        assertEquals("team-a/", S3Config(path = "team-a/").backupPrefix())
        assertEquals("team-a/", S3Config(path = "/team-a/").backupPrefix())
    }

    @Test
    fun `blank path places archives at the bucket root`() {
        assertEquals("", S3Config(path = "").backupPrefix())
        assertEquals("", S3Config(path = "   ").backupPrefix())
        assertEquals("", S3Config(path = "/").backupPrefix())
    }
}
