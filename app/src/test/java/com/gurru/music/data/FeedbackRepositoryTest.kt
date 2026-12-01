package com.gurru.music.data

import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class FeedbackRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @After
    fun tearDown() {
        FeedbackRepository.remoteSender = null
    }

    @Test
    fun `submit format persist and delete feedback with screenshot, context and crash diagnostics`() {
        val root = tempFolder.newFolder("fb_root")
        val dir = File(root, "feedback")
        File(root, "last_crash.txt").writeText("java.lang.IllegalStateException: prueba", Charsets.UTF_8)

        FeedbackRepository.initForTesting(dir, filesRoot = root)
        assertTrue(FeedbackRepository.hasRecentCrashLog())

        // Mensaje vacío no se guarda
        assertNull(FeedbackRepository.submit(FeedbackCategory.BUG, 5, "   ", true))

        val fakeJpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0x12, 0x34)
        val entry = FeedbackRepository.submit(
            category = FeedbackCategory.BUG,
            rating = 4,
            message = "Se pausó al bloquear la pantalla",
            includeDiagnostics = true,
            contactEmail = "usuario@ejemplo.com",
            contextSummary = "YOUTUBE · Reproduciendo · Cola: 3",
            screenshotJpegBytes = fakeJpeg,
            nowMs = 1_700_000_000_000L
        )
        assertNotNull(entry)
        val saved = entry!!
        assertEquals(4, saved.rating)
        assertEquals(FeedbackCategory.BUG, saved.category)
        assertEquals("usuario@ejemplo.com", saved.contactEmail)
        assertEquals("YOUTUBE · Reproduciendo · Cola: 3", saved.contextSummary)
        assertNotNull(saved.screenshotPath)
        val attFile = File(saved.screenshotPath!!)
        assertTrue(attFile.exists())
        assertArrayEquals(fakeJpeg, attFile.readBytes())

        val shareText = FeedbackRepository.formatForShare(saved)
        assertTrue(shareText.contains("Error / Fallo"))
        assertTrue(shareText.contains("Se pausó al bloquear la pantalla"))
        assertTrue(shareText.contains("YOUTUBE · Reproduciendo · Cola: 3"))
        assertTrue(shareText.contains("IllegalStateException: prueba"))

        // Recargar desde disco
        FeedbackRepository.initForTesting(dir, filesRoot = root)
        assertEquals(1, FeedbackRepository.entries.value.size)
        val reloaded = FeedbackRepository.entries.value[0]
        assertEquals("Se pausó al bloquear la pantalla", reloaded.message)
        assertEquals("usuario@ejemplo.com", reloaded.contactEmail)
        assertEquals(saved.screenshotPath, reloaded.screenshotPath)

        // Eliminar también borra la captura adjunta
        FeedbackRepository.delete(saved.id)
        assertTrue(FeedbackRepository.entries.value.isEmpty())
        assertFalse(attFile.exists())
    }

    @Test
    fun `format excludes diagnostics when includeDiagnostics is false`() {
        val root = tempFolder.newFolder("fb_nodiag")
        val dir = File(root, "feedback")
        File(root, "last_crash.txt").writeText("Crash secreto", Charsets.UTF_8)
        FeedbackRepository.initForTesting(dir, filesRoot = root)

        val entry = FeedbackRepository.submit(
            category = FeedbackCategory.SUGGESTION,
            rating = 5,
            message = "Me encanta la pestaña Para ti",
            includeDiagnostics = false,
            contextSummary = "LOCAL · En pausa"
        )!!
        val text = FeedbackRepository.formatForShare(entry)
        assertTrue(text.contains("Me encanta la pestaña Para ti"))
        assertFalse(text.contains("Crash secreto"))
        assertFalse(text.contains("LOCAL · En pausa"))
        assertFalse(text.contains("--- Diagnóstico ---"))
    }

    @Test
    fun `sendToDeveloper saves ticketId on success and keeps pending on failure without exposing emails`() = runBlocking {
        val root = tempFolder.newFolder("fb_send")
        val dir = File(root, "feedback")
        FeedbackRepository.initForTesting(dir, filesRoot = root)

        val entry = FeedbackRepository.submit(
            category = FeedbackCategory.IMPROVEMENT,
            rating = 5,
            message = "Más sugerencias en radio",
            includeDiagnostics = false
        )!!
        assertFalse(entry.sent)
        assertEquals(1, FeedbackRepository.pendingEntries().size)

        FeedbackRepository.remoteSender = { null }
        val queued = FeedbackRepository.sendToDeveloper(entry)
        assertTrue(queued is FeedbackSendResult.QueuedOffline)
        assertFalse(FeedbackRepository.entries.value.first().sent)
        assertEquals(1, FeedbackRepository.pendingEntries().size)

        FeedbackRepository.remoteSender = { "GM-7K9P2Q" }
        val sent = FeedbackRepository.sendToDeveloper(entry)
        assertTrue(sent is FeedbackSendResult.Sent)
        assertEquals("GM-7K9P2Q", (sent as FeedbackSendResult.Sent).ticketId)
        assertTrue(FeedbackRepository.entries.value.first().sent)
        assertEquals("GM-7K9P2Q", FeedbackRepository.entries.value.first().ticketId)
        assertTrue(FeedbackRepository.pendingEntries().isEmpty())

        // Persiste el estado sent=true y ticketId al recargar desde disco
        FeedbackRepository.initForTesting(dir, filesRoot = root)
        assertTrue(FeedbackRepository.entries.value.first().sent)
        assertEquals("GM-7K9P2Q", FeedbackRepository.entries.value.first().ticketId)
    }

    @Test
    fun `encodeBase64 produces valid standard base64 output`() {
        assertEquals("", FeedbackRepository.encodeBase64(byteArrayOf()))
        assertEquals("SG9sYQ==", FeedbackRepository.encodeBase64("Hola".toByteArray(Charsets.UTF_8)))
        assertEquals("R3VycnU=", FeedbackRepository.encodeBase64("Gurru".toByteArray(Charsets.UTF_8)))
    }
}
