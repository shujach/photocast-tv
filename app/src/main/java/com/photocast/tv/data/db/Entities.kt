package com.photocast.tv.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

enum class SourceType {
    LOCAL_USB,
    SAF_URI,
    SMB_LAN
}

enum class PlayMode(val label: String, val description: String) {
    RANDOM_MIX(
        "Random Mix",
        "Each next photo comes from a random subfolder so small folders aren't drowned out, with no recent repeats."
    ),
    SHUFFLE(
        "Shuffle",
        "Plays every photo across all enabled folders once in random order, then reshuffles."
    ),
    SEQUENTIAL(
        "Sequential",
        "Plays folder by folder in sorted order."
    )
}

enum class TransitionType(val label: String) {
    FADE("Fade"),
    SLIDE("Slide"),
    SLOW_ZOOM("Slow Zoom")
}

enum class ScaleMode(val label: String) {
    FIT("Fit"),
    FILL("Fill")
}

enum class PlayerCorner(val label: String) {
    BOTTOM_RIGHT("Bottom Right"),
    BOTTOM_LEFT("Bottom Left"),
    TOP_RIGHT("Top Right"),
    TOP_LEFT("Top Left");

    fun next(): PlayerCorner {
        val all = entries
        return all[(ordinal + 1) % all.size]
    }
}

enum class PlayerSize(val label: String, val widthDp: Int, val heightDp: Int) {
    MINI("Compact", 184, 116),
    SMALL("Small", 212, 134),
    MEDIUM("Medium", 248, 156);

    fun next(): PlayerSize {
        val all = entries
        return all[(ordinal + 1) % all.size]
    }
}

@Entity(tableName = "photo_sources")
data class PhotoSourceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val type: SourceType,
    val location: String,
    val smbHost: String = "",
    val smbShare: String = "",
    val smbSubPath: String = "",
    val smbUsername: String = "",
    val smbDomain: String = "",
    val isEnabled: Boolean = true,
    val photoCount: Int = 0,
    val lastScannedAt: Long = 0L,
    val lastError: String? = null
)

@Entity(
    tableName = "cached_photos",
    foreignKeys = [
        ForeignKey(
            entity = PhotoSourceEntity::class,
            parentColumns = ["id"],
            childColumns = ["sourceId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["sourceId"]),
        Index(value = ["folderKey"]),
        Index(value = ["uriOrPath"], unique = true)
    ]
)
data class CachedPhotoEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sourceId: Long,
    val folderKey: String,
    val folderDisplayName: String,
    val uriOrPath: String,
    val fileName: String,
    val lastModified: Long = 0L
)

@Entity(tableName = "hidden_photos")
data class HiddenPhotoEntity(
    @PrimaryKey val uriOrPath: String,
    val hiddenAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "music_links")
data class MusicLinkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val originalUrl: String,
    val videoId: String? = null,
    val playlistId: String? = null,
    val isPlaylist: Boolean = false,
    val thumbnailUrl: String = "",
    val category: String = "Saved",
    val addedAt: Long = System.currentTimeMillis(),
    val isStarter: Boolean = false
)
