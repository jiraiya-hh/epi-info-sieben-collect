package org.odk.collect.shared.files

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.odk.collect.shared.TempFiles
import org.odk.collect.shared.files.FileExt.saveToFile
import java.io.IOException
import java.io.InputStream

class SaveToFileTest {
    private val dir = TempFiles.createTempDir()
    private val file = dir.resolve("record.xml")

    @Test
    fun `replaces what was there and leaves nothing beside it`() {
        file.writeText("old and longer")
        file.saveToFile("new".byteInputStream())
        assertEquals("new", file.readText())
        assertEquals(listOf("record.xml"), dir.list()!!.toList())
    }

    @Test
    fun `keeps the old text when the disk is full`() {
        file.writeText("old")
        val full = object : InputStream() {
            var given = 0
            override fun read() = if (given++ < 3) 'n'.code else throw IOException("No space left")
        }
        assertThrows(IOException::class.java) { file.saveToFile(full) }
        assertEquals("old", file.readText())
        assertEquals(listOf("record.xml"), dir.list()!!.toList())
    }
}
