package com.gurru.music.data

/* Modelos para la pantalla de Inicio (estilo YouTube Music) y la
   importación de playlists desde YouTube / YouTube Music. */

data class ImportedYoutubePlaylist(
    val playlistId: String,
    val title: String,
    val thumbnailUrl: String?,
    val tracks: List<YoutubeSearchResult>
)

data class YoutubeMoodChip(
    val title: String,
    val params: String
)

data class YoutubeCardItem(
    val title: String,
    val subtitle: String,
    val thumbnailUrl: String?,
    val videoId: String? = null,
    val browseId: String? = null,
    val isWide: Boolean = false
)

data class YoutubeMoodSection(
    val title: String,
    val songs: List<YoutubeSearchResult> = emptyList(),
    val cards: List<YoutubeCardItem> = emptyList()
)

data class YoutubeHomeFeed(
    val chips: List<YoutubeMoodChip> = emptyList(),
    val quickPicks: List<YoutubeSearchResult> = emptyList(),
    val trending: List<YoutubeSearchResult> = emptyList(),
    val communityPlaylists: List<YoutubeCardItem> = emptyList(),
    val newReleases: List<YoutubeCardItem> = emptyList(),
    val newVideos: List<YoutubeCardItem> = emptyList(),
    val moodSections: List<YoutubeMoodSection> = emptyList()
)
