package com.autonovel.collector.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

enum class JobStatus {
    IDLE,
    RUNNING,
    PAUSED,
    WAITING_NETWORK,
    COMPLETED,
    FAILED
}

@Entity(tableName = "collection_jobs")
data class CollectionJobEntity(
    @PrimaryKey val jobId: String,
    val novelTitle: String,
    val sourceUrl: String,
    val startChapter: Int,
    val endChapter: Int,
    val currentChapter: Int,
    val status: JobStatus,
    val authorizationConfirmed: Boolean,
    val lastMessage: String,
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "collected_chapters",
    foreignKeys = [
        ForeignKey(
            entity = CollectionJobEntity::class,
            parentColumns = ["jobId"],
            childColumns = ["jobId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["jobId", "chapterNumber"], unique = true),
        Index(value = ["jobId"])
    ]
)
data class CollectedChapterEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val jobId: String,
    val chapterNumber: Int,
    val chapterTitle: String,
    val originalText: String,
    val hindiTranslation: String,
    val translationSource: String,
    val collectedAt: Long = System.currentTimeMillis()
)
