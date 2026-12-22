package com.novafx.player.model

import android.net.Uri

data class VideoItem(
    val id: Long,
    val title: String,
    val uri: Uri,
    val folderName: String,
    val durationMs: Long,
    val sizeBytes: Long,
    val width: Int,
    val height: Int,
    val dateModifiedSec: Long
)

data class VideoFolder(
    val name: String,
    val videos: List<VideoItem>
) {
    val totalSizeBytes: Long get() = videos.sumOf { it.sizeBytes }
}
