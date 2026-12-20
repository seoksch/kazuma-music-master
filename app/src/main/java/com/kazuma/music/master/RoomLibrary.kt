package com.kazuma.music.master

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "library_tracks")
data class LibraryTrack(
    @PrimaryKey val uri: String,
        val title: String,
            val durationMs: Long = 0L,
            )

            @Dao
            interface LibraryTrackDao {
                  @Query("SELECT * FROM library_tracks ORDER BY title COLLATE NOCASE")
                      fun observeAll(): Flow<List<LibraryTrack>>

                  @Insert(onConflict = OnConflictStrategy.REPLACE)
                  suspend fun upsert(track: LibraryTrack)

                  @Query("DELETE FROM library_tracks WHERE uri = :uri")
                  suspend fun delete(uri: String)
              }

@Database(entities = [LibraryTrack::class], version = 1, exportSchema = false)
abstract class KazumaDatabase : RoomDatabase() {
      abstract fun libraryTrackDao(): LibraryTrackDao

      companion object {
                @Volatile private var instance: KazumaDatabase? = null

                fun getInstance(context: Context): KazumaDatabase =
                    instance ?: synchronized(this) {
                                      instance ?: Room.databaseBuilder(
                                                            context.applicationContext,
                                                            KazumaDatabase::class.java,
                                                            "kazuma_music.db",
                                                        ).build().also { instance = it }
                                  }
            }
  }
