package com.github.tvbox.osc.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class BackupArchiveTest {
    @get:Rule val temp = TemporaryFolder()

    private fun archive() = BackupArchive(temp.newFolder())

    @Test fun backupRoundTripAndLegacyFolder() {
        val source = archive()
        source.readLegacy { ByteArrayInputStream(it.toByteArray()) }
        val output = ByteArrayOutputStream()
        source.write { output }
        val copy = archive()
        copy.read(ByteArrayInputStream(output.toByteArray()))
        assertEquals("hawk", copy.settings.readText())
        assertEquals("sqlite", copy.database.readText())
        val truncated = output.toByteArray().copyOf(output.size() - 8)
        assertThrows(Exception::class.java) { archive().read(ByteArrayInputStream(truncated)) }
    }

    @Test fun rejectEmptyMissingUnexpectedOrOversizedData() {
        val incomplete = archive()
        incomplete.settings.writeText("settings")
        assertThrows(IllegalArgumentException::class.java) { incomplete.write { error("Opened output too early") } }
        assertThrows(Exception::class.java) { archive().read(ByteArrayInputStream(byteArrayOf())) }
        assertThrows(Exception::class.java) { archive().readLegacy { ByteArrayInputStream(byteArrayOf()) } }
        assertThrows(Exception::class.java) { archive().readLegacy { ByteArrayInputStream(ByteArray(8388609)) } }
        for (entries in listOf(listOf("hawk"), listOf("hawk", "../sqlite"), listOf("hawk", "sqlite", "extra"))) {
            val output = ByteArrayOutputStream()
            ZipOutputStream(output).use { zip ->
                for (name in entries) {
                    zip.putNextEntry(ZipEntry(name))
                    zip.write(1)
                    zip.closeEntry()
                }
            }
            assertThrows(Exception::class.java) { archive().read(ByteArrayInputStream(output.toByteArray())) }
            assertFalse(File(temp.root, "sqlite").exists())
        }
    }
}
