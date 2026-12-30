package com.kazuma.music.master

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * 사용자가 직접 만드는 재생목록.
 * - playlists: 재생목록 이름과 만든 시각
 * - playlist_tracks: 재생목록에 담긴 곡 (재생목록 이름 + 곡 URI 가 짝)
 * 라이브러리(Room)에 같이 저장돼 앱을 껐다 켜도 그대로 남는다.
 */
@Entity(tableName = "playlists")
data class Playlist(
    @PrimaryKey val name: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "playlist_tracks", primaryKeys = ["playlistName", "uri"])
data class PlaylistTrack(
    val playlistName: String,
    val uri: String,
    val title: String,
    val addedAt: Long = System.currentTimeMillis()
)

@Dao
interface PlaylistDao {
    @Query("SELECT * FROM playlists ORDER BY createdAt ASC")
    fun observePlaylists(): Flow<List<Playlist>>

    @Query("SELECT * FROM playlist_tracks WHERE playlistName = :name ORDER BY addedAt ASC")
    fun observeTracks(name: String): Flow<List<PlaylistTrack>>

    @Query("SELECT * FROM playlist_tracks")
    fun observeAllTracks(): Flow<List<PlaylistTrack>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertPlaylist(playlist: Playlist)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun addTrack(track: PlaylistTrack)

    @Query("DELETE FROM playlist_tracks WHERE playlistName = :name AND uri = :uri")
    suspend fun removeTrack(name: String, uri: String)

    @Query("DELETE FROM playlist_tracks WHERE playlistName = :name")
    suspend fun clearTracks(name: String)

    @Query("DELETE FROM playlists WHERE name = :name")
    suspend fun deletePlaylist(name: String)
}
