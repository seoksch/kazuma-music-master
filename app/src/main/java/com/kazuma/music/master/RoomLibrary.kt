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
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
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

@Database(entities = [LibraryTrack::class, Playlist::class, PlaylistTrack::class], version = 2, exportSchema = false)
abstract class KazumaDatabase : RoomDatabase() {
      abstract fun libraryTrackDao(): LibraryTrackDao

            abstract fun playlistDao(): PlaylistDao

      companion object {
                @Volatile private var instance: KazumaDatabase? = null

                /** v1.3.0(DB 버전 1)의 라이브러리를 그대로 두고 재생목록 테이블 두 개만 더한다. */
                private val MIGRATION_1_2 = object : Migration(1, 2) {
                          override fun migrate(db: SupportSQLiteDatabase) {
                                        db.execSQL("CREATE TABLE IF NOT EXISTS `playlists` (`name` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, PRIMARY KEY(`name`))")
                                        db.execSQL("CREATE TABLE IF NOT EXISTS `playlist_tracks` (`playlistName` TEXT NOT NULL, `uri` TEXT NOT NULL, `title` TEXT NOT NULL, `addedAt` INTEGER NOT NULL, PRIMARY KEY(`playlistName`, `uri`))")
                                    }
                      }

                fun getInstance(context: Context): KazumaDatabase =
                    instance ?: synchronized(this) {
                                      instance ?: Room.databaseBuilder(
                                                            context.applicationContext,
                                                            KazumaDatabase::class.java,
                                                            "kazuma_music.db",
                                                        ).addMigrations(MIGRATION_1_2).build().also { instance = it }
                                  }
            }
  }
