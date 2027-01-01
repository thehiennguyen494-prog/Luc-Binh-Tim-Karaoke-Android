package com.nhacsong.karaoke.model

import java.util.UUID

enum class SourceType {
    LOCAL_VIDEO,
    YOUTUBE
}

data class Song(
    val id: String,
    val title: String,
    val artist: String,
    val sourceType: SourceType,
    val uri: String,
    val thumbnail: String = "",
    val duration: String = "",
    val sourceLabel: String = "Bộ nhớ"
)

data class QueueItem(
    val queueId: String = UUID.randomUUID().toString(),
    val song: Song,
    val addedBy: String = "Khách"
)

data class RemoteSnapshot(
    val roomCode: String,
    val hostConnected: Boolean,
    val autoplayUnlocked: Boolean,
    val isPlaying: Boolean,
    val currentItem: QueueItem?,
    val queue: List<QueueItem>,
    val localSongs: List<Song>,
    val hostUrl: String,
    val guestUrl: String
)
