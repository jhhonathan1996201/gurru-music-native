package com.gurru.music.data

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

/* Escritor ligero de etiquetas ID3v2.3 (TIT2, TPE1, TALB y APIC) para
   archivos .mp3 existentes sin re-codificar el audio. */
object Mp3MetadataTagger {

    fun writeTags(
        inputFile: File,
        outputFile: File,
        title: String,
        artist: String,
        album: String,
        coverBytes: ByteArray?
    ): Boolean {
        if (!inputFile.exists() || inputFile.length() < 10L) return false
        return try {
            val framesOut = ByteArrayOutputStream()
            if (title.isNotBlank()) writeTextFrame(framesOut, "TIT2", title)
            if (artist.isNotBlank()) writeTextFrame(framesOut, "TPE1", artist)
            if (album.isNotBlank()) writeTextFrame(framesOut, "TALB", album)
            if (coverBytes != null && coverBytes.isNotEmpty()) {
                writeApicFrame(framesOut, coverBytes)
            }
            val framesBytes = framesOut.toByteArray()

            FileInputStream(inputFile).use { input ->
                val header = ByteArray(10)
                val read = input.read(header)
                val skipExtra: Long
                val writePrefixHeader: ByteArray?
                if (read == 10 &&
                    header[0] == 'I'.code.toByte() &&
                    header[1] == 'D'.code.toByte() &&
                    header[2] == '3'.code.toByte()
                ) {
                    val existingSize = readSyncsafeInt(header, 6).toLong()
                    val hasFooter = (header[5].toInt() and 0x10) != 0
                    skipExtra = existingSize + (if (hasFooter) 10L else 0L)
                    writePrefixHeader = null
                } else {
                    skipExtra = 0L
                    writePrefixHeader = if (read > 0) header.copyOf(read) else null
                }

                if (skipExtra > 0L) {
                    var remaining = skipExtra
                    val discard = ByteArray(8192)
                    while (remaining > 0L) {
                        val n = input.read(discard, 0, minOf(discard.size.toLong(), remaining).toInt())
                        if (n <= 0) break
                        remaining -= n.toLong()
                    }
                }

                FileOutputStream(outputFile).use { out ->
                    // Cabecera ID3v2.3 (versión 3.0, sin banderas)
                    out.write(byteArrayOf('I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(), 3, 0, 0))
                    out.write(encodeSyncsafeInt(framesBytes.size))
                    out.write(framesBytes)

                    if (writePrefixHeader != null) {
                        out.write(writePrefixHeader)
                    }
                    val buf = ByteArray(64 * 1024)
                    var n: Int
                    while (input.read(buf).also { n = it } != -1) {
                        out.write(buf, 0, n)
                    }
                    out.flush()
                }
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun writeTextFrame(out: ByteArrayOutputStream, frameId: String, value: String) {
        val textBytes = value.toByteArray(Charsets.UTF_16LE)
        val payload = ByteArrayOutputStream(3 + textBytes.size)
        // Encoding 0x01 = UTF-16 con BOM FF FE (máxima compatibilidad con ID3v2.3 y Android MediaStore)
        payload.write(0x01)
        payload.write(0xFF)
        payload.write(0xFE)
        payload.write(textBytes)
        writeFrame(out, frameId, payload.toByteArray())
    }

    private fun writeApicFrame(out: ByteArrayOutputStream, imageBytes: ByteArray) {
        val isPng = imageBytes.size >= 4 &&
            imageBytes[0] == 0x89.toByte() &&
            imageBytes[1] == 0x50.toByte() &&
            imageBytes[2] == 0x4E.toByte() &&
            imageBytes[3] == 0x47.toByte()
        val mime = if (isPng) "image/png" else "image/jpeg"
        val mimeBytes = mime.toByteArray(Charsets.ISO_8859_1)

        val payload = ByteArrayOutputStream(4 + mimeBytes.size + imageBytes.size)
        payload.write(0x00) // Text encoding ISO-8859-1
        payload.write(mimeBytes)
        payload.write(0x00) // Fin de MIME
        payload.write(0x03) // Cover (front)
        payload.write(0x00) // Descripción vacía
        payload.write(imageBytes)
        writeFrame(out, "APIC", payload.toByteArray())
    }

    private fun writeFrame(out: ByteArrayOutputStream, frameId: String, payload: ByteArray) {
        out.write(frameId.toByteArray(Charsets.ISO_8859_1), 0, 4)
        out.write(encodeBigEndianInt(payload.size))
        out.write(0)
        out.write(0)
        out.write(payload)
    }

    private fun readSyncsafeInt(bytes: ByteArray, offset: Int): Int {
        return ((bytes[offset].toInt() and 0x7F) shl 21) or
            ((bytes[offset + 1].toInt() and 0x7F) shl 14) or
            ((bytes[offset + 2].toInt() and 0x7F) shl 7) or
            (bytes[offset + 3].toInt() and 0x7F)
    }

    private fun encodeSyncsafeInt(value: Int): ByteArray {
        return byteArrayOf(
            ((value shr 21) and 0x7F).toByte(),
            ((value shr 14) and 0x7F).toByte(),
            ((value shr 7) and 0x7F).toByte(),
            (value and 0x7F).toByte()
        )
    }

    private fun encodeBigEndianInt(value: Int): ByteArray {
        return byteArrayOf(
            ((value shr 24) and 0xFF).toByte(),
            ((value shr 16) and 0xFF).toByte(),
            ((value shr 8) and 0xFF).toByte(),
            (value and 0xFF).toByte()
        )
    }
}
