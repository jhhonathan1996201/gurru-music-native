package com.gurru.music.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File

class Mp4MetadataTaggerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun box(type: String, payload: ByteArray): ByteArray {
        val total = 8 + payload.size
        val out = ByteArray(total)
        out[0] = ((total ushr 24) and 0xFF).toByte()
        out[1] = ((total ushr 16) and 0xFF).toByte()
        out[2] = ((total ushr 8) and 0xFF).toByte()
        out[3] = (total and 0xFF).toByte()
        val tb = type.toByteArray(Charsets.ISO_8859_1)
        System.arraycopy(tb, 0, out, 4, 4)
        System.arraycopy(payload, 0, out, 8, payload.size)
        return out
    }

    private fun int32Bytes(v: Int): ByteArray = byteArrayOf(
        ((v ushr 24) and 0xFF).toByte(),
        ((v ushr 16) and 0xFF).toByte(),
        ((v ushr 8) and 0xFF).toByte(),
        (v and 0xFF).toByte()
    )

    private fun readUInt32(buf: ByteArray, offset: Int): Long =
        ((buf[offset].toLong() and 0xFF) shl 24) or
            ((buf[offset + 1].toLong() and 0xFF) shl 16) or
            ((buf[offset + 2].toLong() and 0xFF) shl 8) or
            (buf[offset + 3].toLong() and 0xFF)

    @Test
    fun `writes title artist album cover and updates stco when moov precedes mdat`() {
        val ftyp = box("ftyp", "M4A \u0000\u0000\u0000\u0000M4A mp42".toByteArray(Charsets.ISO_8859_1))
        val mdatPayload = ByteArray(128) { 0x55 }
        val mdat = box("mdat", mdatPayload)

        // Construir moov mínimo con un stco apuntando al payload dentro de mdat
        val mvhd = box("mvhd", ByteArray(24))
        // Primero medimos moov sin ajustar stco
        fun buildMoov(chunkOffset: Int): ByteArray {
            val stcoBody = ByteArrayOutputStream().apply {
                write(ByteArray(4)) // version/flags
                write(int32Bytes(1)) // entry_count = 1
                write(int32Bytes(chunkOffset))
            }.toByteArray()
            val stco = box("stco", stcoBody)
            val stbl = box("stbl", stco)
            val minf = box("minf", stbl)
            val mdia = box("mdia", minf)
            val trak = box("trak", mdia)
            return box("moov", mvhd + trak)
        }

        val dummyMoov = buildMoov(0)
        val initialChunkOffset = ftyp.size + dummyMoov.size + 8 // inicio de datos dentro de mdat
        val moov = buildMoov(initialChunkOffset)

        val input = tempFolder.newFile("in.m4a")
        val output = tempFolder.newFile("out.m4a")
        input.writeBytes(ftyp + moov + mdat)

        val fakeJpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 1, 2, 3, 4)
        val ok = Mp4MetadataTagger.writeTags(
            inputFile = input,
            outputFile = output,
            title = "Rosa Pastel",
            artist = "Belanova",
            album = "Dulce Beat",
            coverBytes = fakeJpeg
        )
        assertTrue(ok)

        val outBytes = output.readBytes()
        val outText = String(outBytes, Charsets.ISO_8859_1)
        assertTrue(outText.contains("Rosa Pastel"))
        assertTrue(outText.contains("Belanova"))
        assertTrue(outText.contains("Dulce Beat"))
        assertTrue(outText.contains("covr"))

        // Verificar que stco apunta exactamente al byte 0x55 del payload de mdat
        val stcoIdx = outText.indexOf("stco")
        assertTrue(stcoIdx >= 4)
        val updatedChunkOffset = readUInt32(outBytes, stcoIdx + 4 + 8).toInt()
        assertEquals(0x55, outBytes[updatedChunkOffset].toInt() and 0xFF)
    }
}
