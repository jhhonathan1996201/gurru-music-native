package com.gurru.music.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.Normalizer

/* Normaliza un nombre (artista o título) para comparar: minúsculas,
   sin acentos, sin signos y con espacios simples. Así "Belanova" ==
   "Belanova" y "Los Ángeles Azules" == "Los Angeles Azules". */
fun normalizeForMatch(text: String): String {
    val noAccents = Normalizer.normalize(text, Normalizer.Form.NFD)
        .replace("\\p{Mn}+".toRegex(), "")
    return noAccents.lowercase()
        .replace("[^a-z0-9 ]".toRegex(), " ")
        .split(" ").filter { it.isNotBlank() }.joinToString(" ")
}

/* Álbum de un artista (YouTube Music y/o iTunes). */
data class ArtistAlbum(
    val collectionId: Long,
    val name: String,
    val artistName: String,
    val artworkUrl: String?,
    val year: Int,
    val trackCount: Int,
    val browseId: String? = null
)

/* Fase 4: página del artista.
   - Top 10: canciones del artista desde YouTube Music (InnerTube, igual
     que la búsqueda), verificando que cada resultado sea del artista
     pedido por el nombre del artista, no por el canal que subió el video.
   - Álbumes: de la API de iTunes (sin llave).
   - Canciones de un álbum: de iTunes lookup, resueltas en YouTube Music
     buscando "<artista> <canción>" (como en la app de Capacitor). */
object ArtistRepository {

    /* Top 10 oficial del artista: obtiene las canciones más escuchadas de YouTube Music
       (emisora algorítmica y estantería de canciones más escuchadas) y complementa con iTunes. */
    suspend fun getTopSongs(artistName: String): List<YoutubeSearchResult> = withContext(Dispatchers.IO) {
        val name = artistName.trim()
        if (name.isEmpty()) return@withContext emptyList()
        YoutubeRepository.getArtistTopSongs(name)
    }

    /* Datos oficiales del artista (foto HD, oyentes mensuales/suscriptores, browseId). */
    suspend fun getArtistCard(artistName: String): ArtistCardData? = withContext(Dispatchers.IO) {
        val name = artistName.trim()
        if (name.isEmpty()) return@withContext null
        YoutubeRepository.getArtistInfo(name)
    }

    /* Obtiene el top de canciones de iTunes (ordenadas por popularidad) y resuelve
       cada una en YouTube Music para tener su videoId y stream directo. */
    suspend fun getTopSongsFromItunes(artistName: String): List<YoutubeSearchResult> = withContext(Dispatchers.IO) {
        val name = artistName.trim()
        if (name.isEmpty()) return@withContext emptyList()
        val titles = try {
            val term = URLEncoder.encode(name, "UTF-8")
            val urlStr = "https://itunes.apple.com/search?term=$term&entity=song&limit=15&country=US&lang=es"
            val json = JSONObject(getHttp(urlStr))
            val arr = json.optJSONArray("results") ?: return@withContext emptyList()
            val normName = normalizeForMatch(name)
            val list = mutableListOf<String>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val artist = o.optString("artistName", "")
                val a = normalizeForMatch(artist)
                if (a.isBlank()) continue
                if (a != normName && !a.contains(normName) && !normName.contains(a)) continue
                val t = o.optString("trackName", "").trim()
                if (t.isNotBlank() && !list.contains(t)) list.add(t)
            }
            list.take(10)
        } catch (_: Exception) {
            emptyList()
        }

        if (titles.isEmpty()) return@withContext emptyList()
        coroutineScope {
            val jobs = titles.map { title ->
                async { resolveAlbumTrack(title, name) }
            }
            jobs.awaitAll().filterNotNull()
        }
    }

    /* Álbumes del artista: combina YouTube Music (discografía completa con "Ver todo")
       y iTunes Artist Lookup (limit=200) para mostrar todos los álbumes sin truncar. */
    suspend fun getAlbums(artistName: String, browseId: String? = null): List<ArtistAlbum> = withContext(Dispatchers.IO) {
        val name = artistName.trim()
        if (name.isEmpty()) return@withContext emptyList()

        coroutineScope {
            val ytDeferred = async {
                try {
                    YoutubeRepository.getArtistAlbums(name, browseId)
                } catch (_: Exception) {
                    emptyList()
                }
            }
            val itunesDeferred = async {
                getAlbumsFromItunes(name)
            }

            val ytAlbums = ytDeferred.await()
            val itunesAlbums = itunesDeferred.await()

            val merged = LinkedHashMap<String, ArtistAlbum>()
            for (album in ytAlbums) {
                val key = normalizeForMatch(album.name)
                if (key.isNotBlank() && !merged.containsKey(key)) {
                    merged[key] = album
                }
            }
            for (album in itunesAlbums) {
                val key = normalizeForMatch(album.name)
                if (key.isBlank()) continue
                val existing = merged[key]
                if (existing == null) {
                    merged[key] = album
                } else {
                    merged[key] = existing.copy(
                        collectionId = if (existing.collectionId > 0L) existing.collectionId else album.collectionId,
                        artworkUrl = existing.artworkUrl ?: album.artworkUrl,
                        year = if (existing.year > 0) existing.year else album.year,
                        trackCount = if (existing.trackCount > 0) existing.trackCount else album.trackCount
                    )
                }
            }

            merged.values.sortedWith(
                compareByDescending<ArtistAlbum> { it.year > 0 }
                    .thenByDescending { it.year }
                    .thenBy { it.name.lowercase() }
            )
        }
    }

    private fun getAlbumsFromItunes(name: String): List<ArtistAlbum> {
        val normName = normalizeForMatch(name)
        val collected = mutableListOf<ArtistAlbum>()

        // 1. Buscar artistId exacto en iTunes (MX y US) y hacer lookup de hasta 200 álbumes
        val artistId = findItunesArtistId(name, "MX") ?: findItunesArtistId(name, "US")
        if (artistId != null) {
            for (country in listOf("MX", "US")) {
                try {
                    val urlStr = "https://itunes.apple.com/lookup?id=$artistId&entity=album&limit=200&country=$country&lang=es"
                    val json = JSONObject(getHttp(urlStr))
                    val arr = json.optJSONArray("results") ?: continue
                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        if (o.optString("wrapperType") != "collection") continue
                        val artist = o.optString("artistName", "")
                        val a = normalizeForMatch(artist)
                        if (a == "various artists" || a == "varios artistas") continue
                        val collectionId = o.optLong("collectionId", 0L)
                        if (collectionId == 0L) continue
                        val collName = o.optString("collectionName", "").trim()
                        if (collName.isBlank()) continue
                        val art100 = o.optString("artworkUrl100", "")
                        val artwork = if (art100.isBlank()) null else art100.replace("100x100bb", "600x600bb")
                        val release = o.optString("releaseDate", "")
                        val year = release.take(4).toIntOrNull() ?: 0
                        val trackCount = o.optInt("trackCount", 0)
                        collected.add(ArtistAlbum(collectionId, collName, artist, artwork, year, trackCount))
                    }
                    if (collected.isNotEmpty()) break
                } catch (_: Exception) {
                }
            }
        }

        // 2. Complemento por búsqueda directa si lookup no encontró resultados
        if (collected.isEmpty()) {
            try {
                val term = URLEncoder.encode(name, "UTF-8")
                val urlStr = "https://itunes.apple.com/search?term=$term&entity=album&limit=100&country=US&lang=es"
                val json = JSONObject(getHttp(urlStr))
                val arr = json.optJSONArray("results")
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        val artist = o.optString("artistName", "")
                        val a = normalizeForMatch(artist)
                        if (a.isBlank()) continue
                        if (a != normName && !a.contains(normName) && !normName.contains(a)) continue
                        val collectionId = o.optLong("collectionId", 0L)
                        if (collectionId == 0L) continue
                        val collName = o.optString("collectionName", "").trim()
                        if (collName.isBlank()) continue
                        val art100 = o.optString("artworkUrl100", "")
                        val artwork = if (art100.isBlank()) null else art100.replace("100x100bb", "600x600bb")
                        val release = o.optString("releaseDate", "")
                        val year = release.take(4).toIntOrNull() ?: 0
                        val trackCount = o.optInt("trackCount", 0)
                        collected.add(ArtistAlbum(collectionId, collName, artist, artwork, year, trackCount))
                    }
                }
            } catch (_: Exception) {
            }
        }

        return collected.distinctBy { normalizeForMatch(it.name) }
    }

    private fun findItunesArtistId(name: String, country: String): Long? {
        return try {
            val term = URLEncoder.encode(name, "UTF-8")
            val urlStr = "https://itunes.apple.com/search?term=$term&entity=musicArtist&limit=5&country=$country&lang=es"
            val json = JSONObject(getHttp(urlStr))
            val arr = json.optJSONArray("results") ?: return null
            val normName = normalizeForMatch(name)
            var fallbackId: Long? = null
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val id = o.optLong("artistId", 0L)
                if (id <= 0L) continue
                val aName = normalizeForMatch(o.optString("artistName", ""))
                if (aName == normName) return id
                if (fallbackId == null && (aName.contains(normName) || normName.contains(aName))) {
                    fallbackId = id
                }
            }
            fallbackId
        } catch (_: Exception) {
            null
        }
    }

    /* Canciones de un álbum: si el álbum trae browseId de YouTube Music, carga
       directamente su lista oficial en 1 llamada; si no, usa iTunes lookup
       y resuelve cada canción en YouTube Music. */
    suspend fun getAlbumTracks(album: ArtistAlbum, artistName: String): List<YoutubeSearchResult> = withContext(Dispatchers.IO) {
        if (!album.browseId.isNullOrBlank()) {
            val ytTracks = YoutubeRepository.getAlbumTracksFromYoutube(
                albumBrowseId = album.browseId,
                albumName = album.name,
                artistName = artistName.ifBlank { album.artistName },
                artworkUrl = album.artworkUrl
            )
            if (ytTracks.isNotEmpty()) return@withContext ytTracks
        }

        val titles = if (album.collectionId > 0L) {
            try {
                val urlStr = "https://itunes.apple.com/lookup?id=${album.collectionId}&entity=song"
                val json = JSONObject(getHttp(urlStr))
                val arr = json.optJSONArray("results") ?: return@withContext emptyList()
                val list = mutableListOf<String>()
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    if (o.optString("wrapperType") != "track") continue
                    if (o.optString("kind") != "song") continue
                    val t = o.optString("trackName", "").trim()
                    if (t.isNotBlank()) list.add(t)
                }
                list
            } catch (_: Exception) {
                emptyList()
            }
        } else {
            emptyList()
        }

        if (titles.isEmpty()) {
            return@withContext YoutubeRepository.searchSongs("$artistName ${album.name}")
                .map { it.copy(album = it.album.ifBlank { album.name }) }
        }

        coroutineScope {
            val jobs = titles.map { title ->
                async {
                    resolveAlbumTrack(title, artistName)?.copy(
                        album = album.name,
                        thumbnailUrl = album.artworkUrl
                    )
                }
            }
            jobs.awaitAll().filterNotNull()
        }
    }

    /* Resuelve una canción de un álbum en YouTube Music. Prefiere el
       resultado cuyo título coincide y es del artista pedido; si no hay
       coincidencia de título, uno del artista; si no, el primero. */
    private suspend fun resolveAlbumTrack(title: String, artistName: String): YoutubeSearchResult? {
        return try {
            val results = YoutubeRepository.searchSongs("$artistName $title")
            if (results.isEmpty()) return null
            val normTitle = normalizeForMatch(title)
            val normArtist = normalizeForMatch(artistName)
            results.firstOrNull { r ->
                val t = normalizeForMatch(r.title)
                val a = normalizeForMatch(r.artist)
                (t == normTitle || t.contains(normTitle) || normTitle.contains(t)) &&
                    (a == normArtist || a.contains(normArtist))
            } ?: results.firstOrNull { r ->
                val a = normalizeForMatch(r.artist)
                a == normArtist || a.contains(normArtist)
            } ?: results.firstOrNull()
        } catch (_: Exception) {
            null
        }
    }

    /* GET simple a una URL (para iTunes). Devuelve el cuerpo como texto. */
    private fun getHttp(urlStr: String): String {
        val url = URL(urlStr)
        val conn = url.openConnection() as HttpURLConnection
        return try {
            conn.connectTimeout = 10_000
            conn.readTimeout = 10_000
            conn.setRequestProperty("User-Agent", "GurruMusic/1.0 (Android)")
            conn.setRequestProperty("Accept", "application/json")
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else (conn.errorStream ?: conn.inputStream)
            stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }
}
