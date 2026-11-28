package com.gurru.music.dj

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CacheAnalisisTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `guardar y leer conserva el analisis`() {
        val dir = tempFolder.newFolder("dj_cache")
        CacheAnalisis.initForTesting(dir)
        val analisis = AnalisisCancion(
            trackId = "local-1",
            bpm = 122.5f,
            primerGolpeMs = 130f,
            confianza = 0.8f,
            duracionSec = 213.0
        )
        CacheAnalisis.guardar(analisis)
        val leido = CacheAnalisis.obtener("local-1")
        assertEquals(122.5f, leido?.bpm ?: 0f, 0.001f)
        assertEquals(130f, leido?.primerGolpeMs ?: 0f, 0.001f)
        assertEquals(0.8f, leido?.confianza ?: 0f, 0.001f)
        assertEquals(213.0, leido?.duracionSec ?: 0.0, 0.001)
    }

    @Test
    fun `un id desconocido devuelve null`() {
        val dir = tempFolder.newFolder("dj_cache_vacio")
        CacheAnalisis.initForTesting(dir)
        assertNull(CacheAnalisis.obtener("local-999"))
    }

    @Test
    fun `el analisis sobrevive al reiniciar el cache desde disco`() {
        val dir = tempFolder.newFolder("dj_cache_persist")
        CacheAnalisis.initForTesting(dir)
        CacheAnalisis.guardar(
            AnalisisCancion("local-2", 98f, 0f, 0.7f, 180.0)
        )
        /* Se vuelve a cargar desde el mismo directorio. */
        CacheAnalisis.initForTesting(dir)
        assertEquals(98f, CacheAnalisis.obtener("local-2")?.bpm ?: 0f, 0.001f)
    }
}
