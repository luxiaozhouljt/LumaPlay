package com.github.tvbox.osc.data

import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.CRC32
import java.util.zip.CheckedInputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/** 只在应用创建的临时目录操作，外部文件名不参与路径拼接。 */
internal class BackupArchive(private val dir: File) {
    val settings = File(dir, "hawk")
    val database = File(dir, "sqlite")
    private val limits = mapOf(settings to 8L * 1024 * 1024, database to 128L * 1024 * 1024)

    fun write(open: () -> OutputStream) {
        for ((file, limit) in limits) require(file.isFile && file.canRead() && file.length() in 1..limit)
        ZipOutputStream(open().buffered()).use { zip ->
            for (file in limits.keys) {
                zip.putNextEntry(ZipEntry(file.name))
                file.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }

    fun read(input: InputStream) {
        val archive = File(dir, "backup.zip")
        try {
            unpack(input, archive)
        } finally {
            archive.delete()
        }
    }

    private fun unpack(input: InputStream, archive: File) {
        copy(input, archive, 140L * 1024 * 1024)
        ZipFile(archive).use { zip ->
            require(zip.size() == limits.size)
            for ((file, limit) in limits) {
                val entry = requireNotNull(zip.getEntry(file.name))
                require(entry.size in 1..limit)
                val crc = CRC32()
                copy(CheckedInputStream(zip.getInputStream(entry), crc), file, limit)
                require(file.length() == entry.size && crc.value == entry.crc)
            }
        }
    }

    fun readLegacy(open: (String) -> InputStream) {
        for ((file, limit) in limits) copy(open(file.name), file, limit)
    }

    private fun copy(input: InputStream, file: File, limit: Long) {
        input.use { source ->
            file.outputStream().use { output ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                var total = 0L
                while (true) {
                    val count = source.read(buffer)
                    if (count < 0) break
                    total += count
                    require(count > 0 && total <= limit)
                    output.write(buffer, 0, count)
                }
                require(total > 0)
            }
        }
    }
}
