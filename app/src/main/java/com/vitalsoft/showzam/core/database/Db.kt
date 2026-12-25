package com.vitalsoft.showzam.core.database

import android.content.Context
import androidx.room.*
import com.vitalsoft.showzam.core.KeyValueStore
import kotlinx.coroutines.flow.Flow

/** One identification event. Repeats share productionKey so unique totals are not inflated. */
@Entity(tableName = "discoveries", indices = [Index("productionKey")])
data class Discovery(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val productionKey: String,
    val imdbId: String,
    val tmdbId: Long?,
    val type: String,
    val season: Int?,
    val episode: Int?,
    val title: String,
    val year: Int?,
    val genres: String,
    val posterPath: String?,
    val discoveredAt: Long,
    val provider: String,
    val score: Double?,
    val country: String,
)

@Entity(tableName = "favorites")
data class Favorite(
    @PrimaryKey val productionKey: String,
    val imdbId: String,
    val tmdbId: Long?,
    val type: String,
    val season: Int?,
    val episode: Int?,
    val title: String,
    val year: Int?,
    val posterPath: String?,
    val knownSeasons: Int?,
    val addedAt: Long,
)

@Entity(tableName = "kv")
data class Entry(@PrimaryKey val name: String, val value: String)

@Entity(tableName = "outbox")
data class OutboxEvent(
    @PrimaryKey val eventId: String,
    val type: String,
    val timestamp: Long,
    val metadata: String,
    val attempts: Int = 0,
    val nextAttemptAt: Long = 0,
)

@Dao
interface HistoryDao {
    /** Latest event for each unique production. */
    @Query("SELECT * FROM discoveries WHERE id IN (SELECT MAX(id) FROM discoveries GROUP BY productionKey) ORDER BY discoveredAt DESC")
    fun unique(): Flow<List<Discovery>>

    @Query("SELECT * FROM discoveries ORDER BY discoveredAt DESC LIMIT 1")
    suspend fun latest(): Discovery?

    @Query("SELECT * FROM discoveries ORDER BY discoveredAt DESC")
    suspend fun all(): List<Discovery>

    @Query("SELECT COUNT(DISTINCT productionKey) FROM discoveries WHERE discoveredAt >= :since")
    suspend fun uniqueSince(since: Long): Int

    @Insert suspend fun insert(d: Discovery)
    @Query("DELETE FROM discoveries WHERE productionKey = :key") suspend fun delete(key: String)
    @Query("DELETE FROM discoveries") suspend fun clear()

    @Query("SELECT * FROM favorites ORDER BY addedAt DESC") fun favorites(): Flow<List<Favorite>>
    @Query("SELECT * FROM favorites") suspend fun favoriteList(): List<Favorite>
    @Query("SELECT COUNT(*) FROM favorites WHERE productionKey = :key") fun isFavorite(key: String): Flow<Int>
    @Upsert suspend fun save(f: Favorite)
    @Query("DELETE FROM favorites WHERE productionKey = :key") suspend fun unfavorite(key: String)
    @Query("DELETE FROM favorites") suspend fun clearFavorites()
}

@Dao
interface KvDao {
    @Query("SELECT value FROM kv WHERE name = :name") suspend fun get(name: String): String?
    @Upsert suspend fun put(entry: Entry)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertIfAbsent(entry: Entry)
    @Query("DELETE FROM kv WHERE name LIKE :prefix || '%'") suspend fun deletePrefix(prefix: String)
}

@Dao
interface OutboxDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun add(e: OutboxEvent)
    @Query("SELECT * FROM outbox WHERE nextAttemptAt <= :now ORDER BY timestamp LIMIT 20") suspend fun due(now: Long): List<OutboxEvent>
    @Query("DELETE FROM outbox WHERE eventId IN (:ids)") suspend fun remove(ids: List<String>)
    @Upsert suspend fun update(events: List<OutboxEvent>)
    @Query("DELETE FROM outbox") suspend fun clear()
    @Query("DELETE FROM outbox WHERE eventId NOT IN (SELECT eventId FROM outbox ORDER BY timestamp DESC LIMIT 200)") suspend fun trim()
}

@Database(entities = [Discovery::class, Favorite::class, Entry::class, OutboxEvent::class], version = 1, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun history(): HistoryDao
    abstract fun kv(): KvDao
    abstract fun outbox(): OutboxDao

    companion object {
        fun create(context: Context) = Room.databaseBuilder(context, AppDatabase::class.java, "showzam.db")
            .fallbackToDestructiveMigrationOnDowngrade(true)
            .build()
    }
}

class RoomKeyValueStore(private val dao: KvDao) : KeyValueStore {
    override suspend fun get(key: String) = dao.get(key)
    override suspend fun put(key: String, value: String) = dao.put(Entry(key, value))
    override suspend fun putIfAbsent(key: String, value: String): String {
        dao.insertIfAbsent(Entry(key, value))
        return dao.get(key) ?: value
    }
}
