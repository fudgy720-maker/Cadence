package com.example.data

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
import com.example.model.AudioSourceType
import com.example.model.Beatmap
import com.example.model.HighScoreRecord
import com.example.parser.OsuParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import java.util.concurrent.ConcurrentHashMap

@Entity(tableName = "high_scores")
data class HighScoreEntity(
    @PrimaryKey val beatmapId: String,
    val score: Int,
    val accuracy: Double,
    val maxCombo: Int,
    val grade: String,
    val modsCsv: String,
    val timestamp: Long,
)

@Entity(tableName = "saved_charts")
data class SavedChartEntity(
    @PrimaryKey val id: String,
    val title: String,
    val artist: String,
    val keyCount: Int,
    val chartJson: String,
    val audioPath: String?,
    val videoPath: String?,
    val backgroundPath: String?,
    val youtubeVideoId: String?,
    val sourceType: String,
    val createdAt: Long,
)

@Dao
interface HighScoreDao {
    @Query("SELECT * FROM high_scores ORDER BY timestamp DESC")
    fun observeAll(): Flow<List<HighScoreEntity>>

    @Query("SELECT * FROM high_scores WHERE beatmapId = :id LIMIT 1")
    suspend fun getById(id: String): HighScoreEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: HighScoreEntity)
}

@Dao
interface SavedChartDao {
    @Query("SELECT * FROM saved_charts ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<SavedChartEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: SavedChartEntity)

    @Query("DELETE FROM saved_charts WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Database(
    entities = [HighScoreEntity::class, SavedChartEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun highScoreDao(): HighScoreDao
    abstract fun savedChartDao(): SavedChartDao

    companion object {
        @Volatile private var instance: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext,
                AppDatabase::class.java,
                "cadence_local.db",
            ).fallbackToDestructiveMigration(true).build().also { instance = it }
        }
    }
}

class LocalScoreRepository(
    private val highScoreDao: HighScoreDao,
    private val savedChartDao: SavedChartDao,
) {
    val highScores: Flow<Map<String, HighScoreRecord>> = highScoreDao.observeAll().map { list ->
        list.associate { e ->
            e.beatmapId to HighScoreRecord(
                beatmapId = e.beatmapId,
                score = e.score,
                accuracy = e.accuracy,
                maxCombo = e.maxCombo,
                grade = e.grade,
                modsCsv = e.modsCsv,
                timestamp = e.timestamp,
            )
        }
    }

    private val chartCache = ConcurrentHashMap<String, Pair<Int, Beatmap>>()

    val customCharts: Flow<List<Beatmap>> = savedChartDao.observeAll().map { list ->
        val aliveIds = HashSet<String>(list.size)
        val parsed = list.mapNotNull { entity ->
            aliveIds.add(entity.id)
            val hash = entity.chartJson.hashCode() * 31 + (entity.audioPath?.hashCode() ?: 0)
            val cached = chartCache[entity.id]
            val base = if (cached != null && cached.first == hash) {
                cached.second
            } else {
                val decoded = OsuParser.importChartJson(entity.chartJson, entity.audioPath) ?: return@mapNotNull null
                chartCache[entity.id] = hash to decoded
                decoded
            }
            base.copy(
                id = entity.id,
                audioPath = entity.audioPath,
                videoPath = entity.videoPath,
                backgroundImagePath = entity.backgroundPath,
                youtubeVideoId = entity.youtubeVideoId,
                audioSourceType = runCatching { AudioSourceType.valueOf(entity.sourceType) }
                    .getOrDefault(AudioSourceType.SYNTH_DEMO),
                isCustomChart = true,
            )
        }
        chartCache.keys.retainAll(aliveIds)
        parsed
    }.flowOn(Dispatchers.Default)

    suspend fun saveHighScoreIfBetter(record: HighScoreRecord): Boolean {
        val existing = highScoreDao.getById(record.beatmapId)
        val isBetter = existing == null || record.score > existing.score
        if (isBetter) {
            highScoreDao.upsert(
                HighScoreEntity(
                    beatmapId = record.beatmapId,
                    score = record.score,
                    accuracy = record.accuracy,
                    maxCombo = record.maxCombo,
                    grade = record.grade,
                    modsCsv = record.modsCsv,
                    timestamp = record.timestamp,
                )
            )
        }
        return isBetter
    }

    suspend fun saveCustomChart(beatmap: Beatmap) {
        val json = OsuParser.exportChartJson(beatmap)
        savedChartDao.upsert(
            SavedChartEntity(
                id = beatmap.id,
                title = beatmap.title,
                artist = beatmap.artist,
                keyCount = beatmap.keyCount,
                chartJson = json,
                audioPath = beatmap.audioPath,
                videoPath = beatmap.videoPath,
                backgroundPath = beatmap.backgroundImagePath,
                youtubeVideoId = beatmap.youtubeVideoId,
                sourceType = beatmap.audioSourceType.name,
                createdAt = System.currentTimeMillis(),
            )
        )
    }

    suspend fun deleteCustomChart(id: String) {
        savedChartDao.deleteById(id)
    }
}
