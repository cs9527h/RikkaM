package me.rerere.rikkahub.data.extension

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class OptionalExtensionPolicyTest {
    private val manifest = OptionalExtensionManifest(
        id = "demo.ext",
        name = "Demo",
        version = "1.2.0",
        abi = listOf("arm64-v8a"),
        sizeBytes = 1024,
        minAppVersion = "3.0.0",
    )
    private val abis = listOf("arm64-v8a", "x86_64")

    @Test
    fun `compatible manifest passes version and abi checks`() {
        val result = OptionalExtensionPolicy.evaluate(manifest, "3.1.0", abis)
        assertTrue(result.compatible)
        assertTrue(result.reasons.isEmpty())
    }

    @Test
    fun `abi and app version mismatches are reported`() {
        val wrongAbi = OptionalExtensionPolicy.evaluate(
            manifest.copy(abi = listOf("armeabi-v7a")), "3.1.0", abis,
        )
        assertEquals(listOf(ExtensionCompatibility.CompatibilityReason.ABI_NOT_SUPPORTED), wrongAbi.reasons)
        val oldApp = OptionalExtensionPolicy.evaluate(manifest.copy(minAppVersion = "3.2.0"), "3.1.0", abis)
        assertEquals(listOf(ExtensionCompatibility.CompatibilityReason.APP_VERSION_TOO_OLD), oldApp.reasons)
    }

    @Test
    fun `runtime extension is rejected until explicitly approved`() {
        val python = manifest.copy(runtime = OptionalExtensionManifest.RUNTIME_PYTHON)
        val blocked = OptionalExtensionPolicy.evaluate(python, "3.1.0", abis)
        assertFalse(blocked.compatible)
        assertTrue(ExtensionCompatibility.CompatibilityReason.RUNTIME_NOT_APPROVED in blocked.reasons)
        val approved = OptionalExtensionPolicy.evaluate(python, "3.1.0", abis, runtimeApproved = true)
        assertTrue(approved.compatible)
        val unknown = OptionalExtensionPolicy.evaluate(manifest.copy(runtime = "ruby"), "3.1.0", abis, true)
        assertTrue(ExtensionCompatibility.CompatibilityReason.UNKNOWN_RUNTIME in unknown.reasons)
    }

    @Test
    fun `invalid manifest fields are rejected`() {
        val bad = manifest.copy(id = "../escape", version = "v1", sizeBytes = -1, sha256 = "xyz")
        val result = OptionalExtensionPolicy.evaluate(bad, "3.1.0", abis)
        assertFalse(result.compatible)
        assertTrue(ExtensionCompatibility.CompatibilityReason.INVALID_ID in result.reasons)
        assertTrue(ExtensionCompatibility.CompatibilityReason.INVALID_VERSION in result.reasons)
        assertTrue(ExtensionCompatibility.CompatibilityReason.INVALID_SIZE in result.reasons)
        assertTrue(ExtensionCompatibility.CompatibilityReason.INVALID_SHA256 in result.reasons)
    }

    @Test
    fun `capacity check preserves safety reserve`() {
        assertTrue(OptionalExtensionPolicy.checkCapacity(1024, 2 * 1024 * 1024).sufficient)
        assertFalse(OptionalExtensionPolicy.checkCapacity(2 * 1024 * 1024, 2 * 1024 * 1024).sufficient)
        val check = OptionalExtensionPolicy.checkCapacity(500, 1000, reserveBytes = 600)
        assertFalse(check.sufficient)
        assertEquals(500, check.requiredBytes)
        assertEquals(600, check.reserveBytes)
    }

    @Test
    fun `plan install rejects duplicates and space without changing state`() {
        val empty = OptionalExtensionHostState()
        val first = OptionalExtensionPolicy.planInstall(
            manifest, empty, "3.1.0", abis, 10_000_000, nowEpochMs = 100,
        ) as ExtensionInstallOutcome.Installed
        assertEquals(listOf("demo.ext"), first.state.installed.map { it.id })
        val duplicate = OptionalExtensionPolicy.planInstall(
            manifest, first.state, "3.1.0", abis, 10_000_000, nowEpochMs = 200,
        )
        assertEquals(ExtensionInstallOutcome.Rejected(ExtensionInstallOutcome.Reason.ALREADY_INSTALLED), duplicate)
        val noSpace = OptionalExtensionPolicy.planInstall(
            manifest.copy(version = "2.0.0"), first.state, "3.1.0", abis, availableBytes = 1024,
            nowEpochMs = 300,
        )
        assertEquals(ExtensionInstallOutcome.Rejected(ExtensionInstallOutcome.Reason.INSUFFICIENT_SPACE), noSpace)
        val upgraded = OptionalExtensionPolicy.planInstall(
            manifest.copy(version = "2.0.0"), first.state, "3.1.0", abis, 10_000_000, nowEpochMs = 400,
        ) as ExtensionInstallOutcome.Installed
        assertEquals(1, upgraded.state.installed.size)
        assertEquals("2.0.0", upgraded.state.installedVersion("demo.ext"))
    }

    @Test
    fun `manager discovers catalog installs persists and uninstalls`(): Unit = runBlocking {
        val root = Files.createTempDirectory("optional-ext").toFile()
        val catalog = File(root, "catalog/demo.ext").apply { mkdirs() }
        val json = Json { prettyPrint = true }
        File(catalog, OptionalExtensionManager.MANIFEST_FILE)
            .writeText(json.encodeToString(manifest))
        val manager = OptionalExtensionManager(root, "3.1.0", abis, nowEpochMs = { 123 })

        val discovered = manager.discover()
        assertEquals(1, discovered.size)
        assertTrue(discovered.single().compatibility.compatible)
        assertNull(discovered.single().installedVersion)

        val outcome = manager.install(manifest)
        assertTrue(outcome is ExtensionInstallOutcome.Installed)
        assertEquals("1.2.0", manager.state.value.installedVersion("demo.ext"))
        assertTrue(File(root, "installed/demo.ext/manifest.json").isFile)

        val reopened = OptionalExtensionManager(root, "3.1.0", abis)
        assertEquals("1.2.0", reopened.state.value.installedVersion("demo.ext"))
        assertTrue(reopened.uninstall("demo.ext"))
        assertNull(reopened.state.value.installedVersion("demo.ext"))
        assertFalse(File(root, "installed/demo.ext").exists())
        assertFalse(reopened.uninstall("demo.ext"))
        root.deleteRecursively()
        Unit
    }

    @Test
    fun `manager rejects runtime extension in install`(): Unit = runBlocking {
        val root = Files.createTempDirectory("optional-ext-runtime").toFile()
        val manager = OptionalExtensionManager(root, "3.1.0", abis)
        val outcome = manager.install(manifest.copy(runtime = OptionalExtensionManifest.RUNTIME_NODE))
        assertEquals(
            ExtensionInstallOutcome.Rejected(ExtensionInstallOutcome.Reason.RUNTIME_NOT_APPROVED),
            outcome,
        )
        assertTrue(manager.state.value.installed.isEmpty())
        root.deleteRecursively()
        Unit
    }

    @Test
    fun `storage usage separates optional extension bytes from app payload`(): Unit = runBlocking {
        val root = Files.createTempDirectory("optional-ext-usage").toFile()
        val catalog = File(root, "catalog/demo.ext").apply { mkdirs() }
        val json = Json { prettyPrint = true }
        val manifestFile = File(catalog, OptionalExtensionManager.MANIFEST_FILE)
        manifestFile.writeText(json.encodeToString(manifest))
        val manager = OptionalExtensionManager(root, "3.1.0", abis)
        assertTrue(manager.install(manifest) is ExtensionInstallOutcome.Installed)
        val payload = File(root, "installed/demo.ext/payload.bin").apply {
            parentFile?.mkdirs()
            writeBytes(ByteArray(4096))
        }
        val installedManifest = File(root, "installed/demo.ext/manifest.json")
        val expectedBytes = payload.length() + installedManifest.length()
        val usage = manager.storageUsage()
        assertEquals(expectedBytes, usage.installedBytes["demo.ext"])
        assertEquals(expectedBytes, usage.totalBytes - usage.catalogBytes - usage.stateBytes)
        val second = manager.install(manifest.copy(id = "demo.two", version = "1.0.0", sizeBytes = 100))
        assertTrue(second is ExtensionInstallOutcome.Installed)
        val after = manager.storageUsage()
        assertEquals(setOf("demo.ext", "demo.two"), after.installedBytes.keys)
        assertEquals(after.installedBytes.values.sum() + after.catalogBytes + after.stateBytes, after.totalBytes)
        root.deleteRecursively()
        Unit
    }
}
