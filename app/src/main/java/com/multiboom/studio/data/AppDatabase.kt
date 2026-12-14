package com.multiboom.studio.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        Series::class, CharacterEntity::class, LocationEntity::class, Episode::class,
        Scene::class, DialogueLine::class, GenerationJob::class, CostEntry::class, VideoExport::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun series(): SeriesDao
    abstract fun characters(): CharacterDao
    abstract fun locations(): LocationDao
    abstract fun episodes(): EpisodeDao
    abstract fun scenes(): SceneDao
    abstract fun dialogue(): DialogueDao
    abstract fun jobs(): JobDao
    abstract fun costs(): CostDao
    abstract fun videos(): VideoDao

    companion object {
        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "multiboom.db").build()
    }
}
