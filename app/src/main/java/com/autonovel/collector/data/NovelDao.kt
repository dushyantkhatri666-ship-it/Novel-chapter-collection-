package com.autonovel.collector.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface NovelDao {

    @Query("SELECT * FROM collection_jobs ORDER BY updatedAt DESC")
    fun observeAllJobs(): Flow<List<CollectionJobEntity>>

    @Query("SELECT * FROM collection_jobs WHERE jobId = :jobId LIMIT 1")
    suspend fun getJobById(jobId: String): CollectionJobEntity?

    @Query("SELECT * FROM collection_jobs WHERE jobId = :jobId LIMIT 1")
    fun observeJobById(jobId: String): Flow<CollectionJobEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertJob(job: CollectionJobEntity)

    @Update
    suspend fun updateJob(job: CollectionJobEntity)

    // Duplicate prevention: unique index (jobId, chapterNumber) + IGNORE
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertChapterIfNotExists(chapter: CollectedChapterEntity): Long

    @Query("UPDATE collected_chapters SET hindiTranslation = :hindiTranslation, translationSource = :translationSource WHERE jobId = :jobId AND chapterNumber = :chapterNumber")
    suspend fun updateChapterTranslation(jobId: String, chapterNumber: Int, hindiTranslation: String, translationSource: String): Int

    @Query("SELECT EXISTS(SELECT 1 FROM collected_chapters WHERE jobId = :jobId AND chapterNumber = :chapterNumber)")
    suspend fun chapterExists(jobId: String, chapterNumber: Int): Boolean

    @Query("SELECT * FROM collected_chapters WHERE jobId = :jobId ORDER BY chapterNumber ASC")
    suspend fun getChaptersForJob(jobId: String): List<CollectedChapterEntity>

    @Query("SELECT * FROM collected_chapters WHERE jobId = :jobId ORDER BY chapterNumber ASC")
    fun observeChaptersForJob(jobId: String): Flow<List<CollectedChapterEntity>>

    @Query("SELECT COUNT(*) FROM collected_chapters WHERE jobId = :jobId")
    fun observeChapterCount(jobId: String): Flow<Int>

    @Query("SELECT COUNT(*) FROM collected_chapters WHERE jobId = :jobId")
    suspend fun getChapterCount(jobId: String): Int
}
