package com.photocast.tv.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface PhotoSourceDao {
    @Query("SELECT * FROM photo_sources ORDER BY id ASC")
    fun observeAll(): Flow<List<PhotoSourceEntity>>

    @Query("SELECT * FROM photo_sources ORDER BY id ASC")
    suspend fun getAll(): List<PhotoSourceEntity>

    @Query("SELECT * FROM photo_sources WHERE id = :id")
    suspend fun getById(id: Long): PhotoSourceEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(source: PhotoSourceEntity): Long

    @Update
    suspend fun update(source: PhotoSourceEntity)

    @Query("UPDATE photo_sources SET isEnabled = :enabled WHERE id = :id")
    suspend fun setEnabled(id: Long, enabled: Boolean)

    @Query("UPDATE photo_sources SET photoCount = :count, lastScannedAt = :scannedAt, lastError = :error WHERE id = :id")
    suspend fun updateScanStatus(id: Long, count: Int, scannedAt: Long, error: String?)

    @Query("DELETE FROM photo_sources WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface CachedPhotoDao {
    @Query(
        """
        SELECT cp.* FROM cached_photos cp
        INNER JOIN photo_sources ps ON cp.sourceId = ps.id
        WHERE ps.isEnabled = 1
          AND cp.uriOrPath NOT IN (SELECT uriOrPath FROM hidden_photos)
        ORDER BY cp.folderKey ASC, cp.fileName ASC
        """
    )
    fun observeActivePhotos(): Flow<List<CachedPhotoEntity>>

    @Query(
        """
        SELECT cp.* FROM cached_photos cp
        INNER JOIN photo_sources ps ON cp.sourceId = ps.id
        WHERE ps.isEnabled = 1
          AND cp.uriOrPath NOT IN (SELECT uriOrPath FROM hidden_photos)
        ORDER BY cp.folderKey ASC, cp.fileName ASC
        """
    )
    suspend fun getActivePhotos(): List<CachedPhotoEntity>

    @Query("SELECT COUNT(*) FROM cached_photos")
    fun observeTotalCount(): Flow<Int>

    @Query("DELETE FROM cached_photos WHERE sourceId = :sourceId")
    suspend fun deleteBySourceId(sourceId: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(photos: List<CachedPhotoEntity>)

    @Transaction
    suspend fun replacePhotosForSource(sourceId: Long, photos: List<CachedPhotoEntity>) {
        deleteBySourceId(sourceId)
        // Batch inserts to keep SQLite bind parameter limits safe on huge libraries.
        photos.chunked(500).forEach { chunk ->
            insertAll(chunk)
        }
    }
}

@Dao
interface HiddenPhotoDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun hide(photo: HiddenPhotoEntity)

    @Query("DELETE FROM hidden_photos")
    suspend fun clearAll()

    @Query("SELECT COUNT(*) FROM hidden_photos")
    fun observeCount(): Flow<Int>
}

@Dao
interface MusicLinkDao {
    @Query("SELECT * FROM music_links ORDER BY isStarter ASC, addedAt DESC")
    fun observeAll(): Flow<List<MusicLinkEntity>>

    @Query("SELECT COUNT(*) FROM music_links")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(link: MusicLinkEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(links: List<MusicLinkEntity>)

    @Query("DELETE FROM music_links WHERE id = :id")
    suspend fun deleteById(id: Long)
}
