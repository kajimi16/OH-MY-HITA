package com.stupidtree.hitax.market

import com.stupidtree.hita.resolver.CapabilityId
import com.stupidtree.hita.resolver.LockedHost
import com.stupidtree.hita.resolver.LockedPlugin
import com.stupidtree.hita.resolver.Lockfile
import com.stupidtree.hita.resolver.PluginId
import com.stupidtree.hita.resolver.PluginType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LockfileStoreTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val host = LockedHost(api = 15, apiAbi = "abi-15")

    private fun sampleLock(version: String) = Lockfile(
        host = host,
        plugins = mapOf(
            PluginId("com.core.eas") to LockedPlugin(
                id = PluginId("com.core.eas"),
                version = version,
                type = PluginType.DEX,
                sha256 = "a".repeat(64),
                entryClass = "com.core.eas.EasPlugin",
                provides = setOf(CapabilityId("hita.core.eas")),
            ),
        ),
        providerOf = mapOf(CapabilityId("hita.core.eas") to PluginId("com.core.eas")),
    )

    @Test
    fun emptyDirReadsAsEmpty() {
        val store = LockfileStore(tmp.newFolder("plugin-state"))
        assertEquals(LockfileStore.ReadResult.Empty, store.read())
    }

    @Test
    fun writeRotatesPreviousLockToBackupAndReadsAtomically() {
        val store = LockfileStore(tmp.newFolder("plugin-state"))
        val sha1 = store.write(sampleLock("0.3.0"))
        assertFalse(store.backupFile.exists())

        val sha2 = store.write(sampleLock("0.3.5"))
        assertTrue(sha1 != sha2)
        assertTrue(store.lockFile.isFile)
        assertTrue(store.backupFile.isFile)

        val read = store.read() as LockfileStore.ReadResult.Ok
        assertFalse(read.restoredFromBackup)
        assertEquals("0.3.5", read.lockfile.plugins[PluginId("com.core.eas")]?.version)
        assertEquals(sha2, read.sha256)
    }

    @Test
    fun corruptPrimaryRestoresFromBackup() {
        val store = LockfileStore(tmp.newFolder("plugin-state"))
        store.write(sampleLock("0.3.0"))
        store.write(sampleLock("0.3.5"))

        store.lockFile.writeText("{corrupted!!!")
        val read = store.read() as LockfileStore.ReadResult.Ok
        assertTrue(read.restoredFromBackup)
        assertEquals("0.3.0", read.lockfile.plugins[PluginId("com.core.eas")]?.version)

        // 主文件应已被修复回合法备份
        val secondRead = store.read() as LockfileStore.ReadResult.Ok
        assertFalse(secondRead.restoredFromBackup)
        assertEquals("0.3.0", secondRead.lockfile.plugins[PluginId("com.core.eas")]?.version)
    }
}
