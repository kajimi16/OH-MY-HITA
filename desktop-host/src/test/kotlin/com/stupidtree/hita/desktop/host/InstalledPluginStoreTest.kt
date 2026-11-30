package com.stupidtree.hita.desktop.host

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class InstalledPluginStoreTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun concurrentWritesUseUniqueTempFilesAndLeaveValidJson() {
        val dir = temp.newFolder("plugins")
        val store = InstalledPluginStore(File(dir, "installed.json"))
        val threads = 8
        val start = CountDownLatch(1)
        val executor = Executors.newFixedThreadPool(threads)
        try {
            val futures = (0 until threads).map { index ->
                executor.submit<Unit> {
                    start.await(5, TimeUnit.SECONDS)
                    store.write(
                        listOf(
                            InstalledPluginRecord(
                                id = "com.example.$index",
                                version = "1.0.$index",
                                entryClass = "com.example.Entry$index",
                            ),
                        ),
                    )
                }
            }
            start.countDown()
            futures.forEach { it.get(10, TimeUnit.SECONDS) }

            val records = store.read()
            assertEquals(1, records.size)
            val tempFiles = dir.listFiles { file ->
                file.name.startsWith("installed.json.") && file.name.endsWith(".tmp")
            }.orEmpty()
            assertTrue(tempFiles.isEmpty())
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun corruptStoreIsBackedUpAndReported() {
        val dir = temp.newFolder("plugins")
        val file = File(dir, "installed.json")
        file.writeText("{not-json")
        val store = InstalledPluginStore(file)

        val error = assertThrows(CorruptInstalledStoreException::class.java) {
            store.read()
        }
        assertNotNull(error.backup)
        assertTrue(error.backup!!.isFile)
        assertFalse(file.exists())
        assertTrue(error.message!!.contains("installed.json 损坏"))
    }
}
