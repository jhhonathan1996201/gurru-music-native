package com.gurru.music.data

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class YoutubePlaylistImportTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `extractPlaylistId supports full URLs, shared text, direct IDs and rejects invalid`() {
        assertEquals(
            "PL4fGSI1pDJn6jXS_Tv_N9B8Z0HTRVJE0m",
            YoutubeRepository.extractPlaylistId("https://www.youtube.com/playlist?list=PL4fGSI1pDJn6jXS_Tv_N9B8Z0HTRVJE0m")
        )
        assertEquals(
            "PLf4vhSlczzw4s6w2HFWyQed_LcHA5E27g",
            YoutubeRepository.extractPlaylistId("https://music.youtube.com/playlist?list=PLf4vhSlczzw4s6w2HFWyQed_LcHA5E27g&si=abc123")
        )
        assertEquals(
            "PLAbCdEfGhIjKlMnOpQrStUvWxYz",
            YoutubeRepository.extractPlaylistId("Escucha mi playlist https://youtu.be/dQw4w9WgXcQ?list=PLAbCdEfGhIjKlMnOpQrStUvWxYz en YouTube")
        )
        assertEquals(
            "PL1234567890ABCDEF",
            YoutubeRepository.extractPlaylistId("VLPL1234567890ABCDEF")
        )
        assertEquals(
            "OLAK5uy_k1234567890",
            YoutubeRepository.extractPlaylistId("OLAK5uy_k1234567890")
        )

        assertNull(YoutubeRepository.extractPlaylistId(""))
        assertNull(YoutubeRepository.extractPlaylistId("   "))
        assertNull(YoutubeRepository.extractPlaylistId("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
    }

    @Test
    fun `parseMusicPlaylistPage extracts title, tracks and continuation token`() {
        val root = JSONObject().apply {
            put("contents", JSONObject().apply {
                put("twoColumnBrowseResultsRenderer", JSONObject().apply {
                    put("tabs", JSONArray().put(JSONObject().apply {
                        put("tabRenderer", JSONObject().apply {
                            put("content", JSONObject().apply {
                                put("sectionListRenderer", JSONObject().apply {
                                    put("contents", JSONArray().put(JSONObject().apply {
                                        put("musicResponsiveHeaderRenderer", JSONObject().apply {
                                            put("title", runs("Mis Rolitas Favoritas"))
                                        })
                                    }))
                                })
                            })
                        })
                    }))
                    put("secondaryContents", JSONObject().apply {
                        put("sectionListRenderer", JSONObject().apply {
                            put("contents", JSONArray().put(JSONObject().apply {
                                put("musicPlaylistShelfRenderer", JSONObject().apply {
                                    put("contents", JSONArray().apply {
                                        put(musicRow("vid_001", "Primera Canción", "Artista Uno", "3:20", "https://lh3.googleusercontent.com/a=w120-h120"))
                                        put(musicRow("vid_002", "Segunda Canción", "Artista Dos", "4:05", "https://lh3.googleusercontent.com/b=w120-h120"))
                                        put(JSONObject().apply {
                                            put("continuationItemRenderer", JSONObject().apply {
                                                put("continuationEndpoint", JSONObject().apply {
                                                    put("continuationCommand", JSONObject().put("token", "CONT_TOKEN_PAGE_2"))
                                                })
                                            })
                                        })
                                    })
                                })
                            }))
                        })
                    })
                })
            })
        }

        val (title, tracks, nextToken) = YoutubeRepository.parseMusicPlaylistPage(root)
        assertEquals("Mis Rolitas Favoritas", title)
        assertEquals(2, tracks.size)
        assertEquals("vid_001", tracks[0].videoId)
        assertEquals("Primera Canción", tracks[0].title)
        assertEquals("Artista Uno", tracks[0].artist)
        assertEquals(200.0, tracks[0].durationSec, 0.01)
        assertEquals("https://lh3.googleusercontent.com/a=w544-h544-l90-rj", tracks[0].thumbnailUrl)
        assertEquals("CONT_TOKEN_PAGE_2", nextToken)
    }

    @Test
    fun `parseWebPlaylistPage extracts title, tracks and continuation token`() {
        val root = JSONObject().apply {
            put("header", JSONObject().apply {
                put("playlistHeaderRenderer", JSONObject().apply {
                    put("title", JSONObject().put("runs", JSONArray().put(JSONObject().put("text", "Playlist Web"))))
                })
            })
            put("contents", JSONObject().apply {
                put("twoColumnBrowseResultsRenderer", JSONObject().apply {
                    put("tabs", JSONArray().put(JSONObject().apply {
                        put("tabRenderer", JSONObject().apply {
                            put("content", JSONObject().apply {
                                put("sectionListRenderer", JSONObject().apply {
                                    put("contents", JSONArray().put(JSONObject().apply {
                                        put("itemSectionRenderer", JSONObject().apply {
                                            put("contents", JSONArray().put(JSONObject().apply {
                                                put("playlistVideoListRenderer", JSONObject().apply {
                                                    put("contents", JSONArray().apply {
                                                        put(JSONObject().apply {
                                                            put("playlistVideoRenderer", JSONObject().apply {
                                                                put("videoId", "web_v1")
                                                                put("title", runs("Rolón Web"))
                                                                put("shortBylineText", runs("Banda X - Topic"))
                                                                put("lengthSeconds", "215")
                                                                put("thumbnail", JSONObject().apply {
                                                                    put("thumbnails", JSONArray().put(JSONObject().put("url", "https://i.ytimg.com/vi/web_v1/hqdefault.jpg")))
                                                                })
                                                            })
                                                        })
                                                        put(JSONObject().apply {
                                                            put("continuationItemRenderer", JSONObject().apply {
                                                                put("continuationEndpoint", JSONObject().apply {
                                                                    put("continuationCommand", JSONObject().put("token", "WEB_NEXT_1"))
                                                                })
                                                            })
                                                        })
                                                    })
                                                })
                                            }))
                                        })
                                    }))
                                })
                            })
                        })
                    }))
                })
            })
        }

        val (title, tracks, nextToken) = YoutubeRepository.parseWebPlaylistPage(root)
        assertEquals("Playlist Web", title)
        assertEquals(1, tracks.size)
        assertEquals("web_v1", tracks[0].videoId)
        assertEquals("Rolón Web", tracks[0].title)
        assertEquals("Banda X", tracks[0].artist)
        assertEquals(215.0, tracks[0].durationSec, 0.01)
        assertEquals("WEB_NEXT_1", nextToken)
    }

    @Test
    fun `importYoutubePlaylist deduplicates tracks preserves order and persists`() {
        val dir = tempFolder.newFolder("pl_import")
        PlaylistRepository.initForTesting(dir)

        val tracks = listOf(
            YoutubeSearchResult("v1", "Track 1", "Art 1", 180.0, "https://img/1.jpg"),
            YoutubeSearchResult("v2", "Track 2", "Art 2", 200.0, "https://img/2.jpg"),
            YoutubeSearchResult("v1", "Track 1 Dup", "Art 1", 180.0, "https://img/1.jpg"),
            YoutubeSearchResult("", "Blank", "None", 0.0, null)
        )

        val imported = PlaylistRepository.importYoutubePlaylist("  Rock desde YT  ", tracks)
        assertNotNull(imported)
        assertEquals("Rock desde YT", imported!!.name)
        assertEquals(listOf("v1", "v2"), imported.tracks.map { it.videoId })

        PlaylistRepository.initForTesting(dir)
        val reloaded = PlaylistRepository.youtubePlaylists.value.firstOrNull { it.id == imported.id }
        assertNotNull(reloaded)
        assertEquals(listOf("v1", "v2"), reloaded!!.tracks.map { it.videoId })
    }

    private fun runs(text: String) = JSONObject().put(
        "runs",
        JSONArray().put(JSONObject().put("text", text))
    )

    private fun musicRow(
        videoId: String,
        title: String,
        artist: String,
        duration: String,
        thumbUrl: String
    ) = JSONObject().apply {
        put("musicResponsiveListItemRenderer", JSONObject().apply {
            put("playlistItemData", JSONObject().put("videoId", videoId))
            put("flexColumns", JSONArray().apply {
                put(JSONObject().put("musicResponsiveListItemFlexColumnRenderer", JSONObject().put("text", runs(title))))
                put(JSONObject().put("musicResponsiveListItemFlexColumnRenderer", JSONObject().put(
                    "text",
                    JSONObject().put("runs", JSONArray().apply {
                        put(JSONObject().put("text", artist))
                        put(JSONObject().put("text", " • "))
                        put(JSONObject().put("text", duration))
                    })
                )))
            })
            put("thumbnail", JSONObject().put(
                "musicThumbnailRenderer",
                JSONObject().put("thumbnail", JSONObject().put("thumbnails", JSONArray().put(JSONObject().put("url", thumbUrl))))
            ))
        })
    }
}
