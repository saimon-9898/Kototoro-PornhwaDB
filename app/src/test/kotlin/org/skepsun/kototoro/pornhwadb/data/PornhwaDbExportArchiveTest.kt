package org.skepsun.kototoro.pornhwadb.data

import java.io.ByteArrayOutputStream
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorOutputStream
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Test

/**
 * The published catalogue is a gzipped tar archive, not bare JSON.
 */
class PornhwaDbExportArchiveTest {

    @Test
    fun `extracts the catalogue JSON from a gzipped tar archive`() {
        val json = """{"schemaVersion":"v3","pornhwa":[]}""".toByteArray()
        val download = tarGzip(
            "README.txt" to "not the catalogue".toByteArray(),
            "pornhwa-export.json" to json,
        )

        assertArrayEquals(json, extractJsonExport(download))
    }

    @Test
    fun `leaves bare JSON untouched`() {
        val json = """{"schemaVersion":"v3","pornhwa":[]}""".toByteArray()

        assertArrayEquals(json, extractJsonExport(json))
    }

    private fun tarGzip(vararg entries: Pair<String, ByteArray>): ByteArray {
        val buffer = ByteArrayOutputStream()
        GzipCompressorOutputStream(buffer).use { gzip ->
            TarArchiveOutputStream(gzip).use { tar ->
                for ((name, content) in entries) {
                    val entry = TarArchiveEntry(name)
                    entry.size = content.size.toLong()
                    tar.putArchiveEntry(entry)
                    tar.write(content)
                    tar.closeArchiveEntry()
                }
                tar.finish()
            }
        }
        return buffer.toByteArray()
    }
}
