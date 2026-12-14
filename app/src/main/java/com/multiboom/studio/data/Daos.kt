package com.multiboom.studio.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface SeriesDao {
    @Query("SELECT * FROM series ORDER BY updatedAt DESC") fun observeAll(): Flow<List<Series>>
    @Query("SELECT * FROM series WHERE id = :id") fun observe(id: Long): Flow<Series?>
    @Query("SELECT * FROM series WHERE id = :id") suspend fun get(id: Long): Series?
    @Query("SELECT * FROM series") suspend fun getAll(): List<Series>
    @Insert suspend fun insert(s: Series): Long
    @Update suspend fun update(s: Series)
    @Delete suspend fun delete(s: Series)
}

@Dao
interface CharacterDao {
    @Query("SELECT * FROM characters WHERE seriesId = :seriesId ORDER BY id") fun observeBySeries(seriesId: Long): Flow<List<CharacterEntity>>
    @Query("SELECT * FROM characters ORDER BY name") fun observeAll(): Flow<List<CharacterEntity>>
    @Query("SELECT * FROM characters WHERE seriesId = :seriesId ORDER BY id") suspend fun bySeries(seriesId: Long): List<CharacterEntity>
    @Query("SELECT * FROM characters WHERE id = :id") suspend fun get(id: Long): CharacterEntity?
    @Insert suspend fun insert(c: CharacterEntity): Long
    @Update suspend fun update(c: CharacterEntity)
    @Delete suspend fun delete(c: CharacterEntity)
}

@Dao
interface LocationDao {
    @Query("SELECT * FROM locations WHERE seriesId = :seriesId ORDER BY id") fun observeBySeries(seriesId: Long): Flow<List<LocationEntity>>
    @Query("SELECT * FROM locations ORDER BY name") fun observeAll(): Flow<List<LocationEntity>>
    @Query("SELECT * FROM locations WHERE seriesId = :seriesId ORDER BY id") suspend fun bySeries(seriesId: Long): List<LocationEntity>
    @Query("SELECT * FROM locations WHERE id = :id") suspend fun get(id: Long): LocationEntity?
    @Insert suspend fun insert(l: LocationEntity): Long
    @Update suspend fun update(l: LocationEntity)
    @Delete suspend fun delete(l: LocationEntity)
}

@Dao
interface EpisodeDao {
    @Query("SELECT * FROM episodes WHERE seriesId = :seriesId ORDER BY season, number") fun observeBySeries(seriesId: Long): Flow<List<Episode>>
    @Query("SELECT * FROM episodes WHERE releaseDate IS NOT NULL ORDER BY releaseDate") fun observeScheduled(): Flow<List<Episode>>
    @Query("SELECT * FROM episodes WHERE seriesId = :seriesId ORDER BY season, number") suspend fun bySeries(seriesId: Long): List<Episode>
    @Query("SELECT * FROM episodes WHERE id = :id") fun observe(id: Long): Flow<Episode?>
    @Query("SELECT * FROM episodes WHERE id = :id") suspend fun get(id: Long): Episode?
    @Query("SELECT COALESCE(MAX(number), 0) FROM episodes WHERE seriesId = :seriesId AND season = :season") suspend fun maxNumber(seriesId: Long, season: Int): Int
    @Insert suspend fun insert(e: Episode): Long
    @Update suspend fun update(e: Episode)
    @Delete suspend fun delete(e: Episode)
}

@Dao
interface SceneDao {
    @Query("SELECT * FROM scenes WHERE episodeId = :episodeId ORDER BY orderIndex") fun observeByEpisode(episodeId: Long): Flow<List<Scene>>
    @Query("SELECT * FROM scenes WHERE episodeId = :episodeId ORDER BY orderIndex") suspend fun byEpisode(episodeId: Long): List<Scene>
    @Query("SELECT * FROM scenes WHERE id = :id") fun observe(id: Long): Flow<Scene?>
    @Query("SELECT * FROM scenes WHERE id = :id") suspend fun get(id: Long): Scene?
    @Query("DELETE FROM scenes WHERE episodeId = :episodeId") suspend fun deleteByEpisode(episodeId: Long)
    @Insert suspend fun insert(s: Scene): Long
    @Update suspend fun update(s: Scene)
    @Update suspend fun updateAll(s: List<Scene>)
    @Delete suspend fun delete(s: Scene)
}

@Dao
interface DialogueDao {
    @Query("SELECT * FROM dialogue WHERE sceneId = :sceneId ORDER BY orderIndex") fun observeByScene(sceneId: Long): Flow<List<DialogueLine>>
    @Query("SELECT * FROM dialogue WHERE sceneId = :sceneId ORDER BY orderIndex") suspend fun byScene(sceneId: Long): List<DialogueLine>
    @Query("SELECT d.* FROM dialogue d JOIN scenes s ON d.sceneId = s.id WHERE s.episodeId = :episodeId ORDER BY s.orderIndex, d.orderIndex") fun observeByEpisode(episodeId: Long): Flow<List<DialogueLine>>
    @Query("DELETE FROM dialogue WHERE sceneId = :sceneId") suspend fun deleteByScene(sceneId: Long)
    @Insert suspend fun insert(d: DialogueLine): Long
    @Insert suspend fun insertAll(d: List<DialogueLine>)
    @Update suspend fun update(d: DialogueLine)
    @Delete suspend fun delete(d: DialogueLine)
}

@Dao
interface JobDao {
    @Query("SELECT * FROM jobs ORDER BY createdAt DESC LIMIT 300") fun observeAll(): Flow<List<GenerationJob>>
    @Query("SELECT * FROM jobs WHERE episodeId = :episodeId ORDER BY createdAt DESC") fun observeByEpisode(episodeId: Long): Flow<List<GenerationJob>>
    @Query("SELECT * FROM jobs WHERE status IN ('QUEUED','RUNNING') ORDER BY createdAt DESC") fun observeActive(): Flow<List<GenerationJob>>
    @Query("SELECT * FROM jobs WHERE id = :id") suspend fun get(id: Long): GenerationJob?
    @Query("SELECT * FROM jobs WHERE status IN ('QUEUED','RUNNING') ORDER BY createdAt") suspend fun active(): List<GenerationJob>
    @Insert suspend fun insert(j: GenerationJob): Long
    @Update suspend fun update(j: GenerationJob)
    @Query("DELETE FROM jobs WHERE status IN ('DONE','CANCELLED')") suspend fun clearFinished()
}

@Dao
interface CostDao {
    @Query("SELECT * FROM costs ORDER BY createdAt DESC") fun observeAll(): Flow<List<CostEntry>>
    @Query("SELECT COALESCE(SUM(estimatedUsd), 0) FROM costs") fun observeTotal(): Flow<Double>
    @Insert suspend fun insert(c: CostEntry): Long
}

@Dao
interface VideoDao {
    @Query("SELECT * FROM videos ORDER BY createdAt DESC") fun observeAll(): Flow<List<VideoExport>>
    @Query("SELECT * FROM videos WHERE episodeId = :episodeId ORDER BY createdAt DESC") fun observeByEpisode(episodeId: Long): Flow<List<VideoExport>>
    @Query("SELECT * FROM videos WHERE id = :id") suspend fun get(id: Long): VideoExport?
    @Insert suspend fun insert(v: VideoExport): Long
    @Delete suspend fun delete(v: VideoExport)
}
