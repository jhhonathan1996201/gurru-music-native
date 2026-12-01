package com.gurru.music.data

import kotlinx.coroutines.runBlocking
import org.junit.After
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
    fun `submit format persist and delete feedback with optional crash diagnostics`() {
        val root = tempFolder.newFolder("fb_root")
        val dir = File(root, "feedback")
        File(root, "last_crash.txt").writeText("java.lang.IllegalStateException: prueba", Charsets.UTF_8)

        FeedbackRepository.initForTesting(dir, filesRoot = root)
        assertTrue(FeedbackRepository.hasRecentCrashLog())

        // Mensaje vacío no se guarda
        assertNull(FeedbackRepository.submit(FeedbackCategory.BUG, 5, "   ", true))

        val entry = FeedbackRepository.submit(
            category = FeedbackCategory.BUG,
            rating = 4,
            message = "Se pausó al bloquear la pantalla",
            includeDiagnostics = true,
            nowMs = 1_700_000_000_000L
        )
        assertNotNull(entry)
        val saved = entry!!
        assertEquals(4, saved.rating)
        assertEquals(FeedbackCategory.BUG, saved.category)

        val shareText = FeedbackRepository.formatForShare(saved)
        assertTrue(shareText.contains("Error / Fallo"))
        assertTrue(shareText.contains("Se pausó al bloquear la pantalla"))
        assertTrue(shareText.contains("IllegalStateException: prueba"))

        // Recargar desde disco
        FeedbackRepository.initForTesting(dir, filesRoot = root)
        assertEquals(1, FeedbackRepository.entries.value.size)
        assertEquals("Se pausó al bloquear la pantalla", FeedbackRepository.entries.value[0].message)

        FeedbackRepository.delete(saved.id)
        assertTrue(FeedbackRepository.entries.value.isEmpty())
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
            includeDiagnostics = false
        )!!
        val text = FeedbackRepository.formatForShare(entry)
        assertTrue(text.contains("Me encanta la pestaña Para ti"))
        assertFalse(text.contains("Crash secreto"))
        assertFalse(text.contains("--- Diagnóstico ---"))
        assertFalse(text.contains("@gmail.com"))
    }

    @Test
    fun `sendToDeveloper decodes hidden recipient, marks sent on success, and hides email on failure`() = runBlocking {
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

        var capturedRecipient = ""
        FeedbackRepository.remoteSender = { _, recipient ->
            capturedRecipient = recipient
            false
        }
        val failed = FeedbackRepository.sendToDeveloper(entry)
        assertTrue(failed is FeedbackSendResult.Failed)
        val failMsg = (failed as FeedbackSendResult.Failed).userMessage
        assertFalse(failMsg.contains("@gmail.com"))
        assertFalse(FeedbackRepository.entries.value.first().sent)

        FeedbackRepository.remoteSender = { _, recipient ->
            capturedRecipient = recipient
            true
        }
        val sent = FeedbackRepository.sendToDeveloper(entry)
        assertTrue(sent is FeedbackSendResult.Sent)
        assertEquals("jhhhhonathan.1996.20@gmail.com", capturedRecipient)
        assertTrue(FeedbackRepository.entries.value.first().sent)

        // Persiste el estado sent=true al recargar desde disco
        FeedbackRepository.initForTesting(dir, filesRoot = root)
        assertTrue(FeedbackRepository.entries.value.first().sent)
    }
}
