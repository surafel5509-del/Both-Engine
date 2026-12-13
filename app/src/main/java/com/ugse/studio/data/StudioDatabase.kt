package com.ugse.studio.data

import android.content.Context
import androidx.room.ColumnInfo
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

/**
 * Project index. The project *content* lives in the bundle on disk
 * (see [com.ugse.studio.core.ProjectStore]); Room only stores the fields the
 * dashboard sorts/filters by, so the list screen never parses every project.
 */
@Entity(tableName = "projects")
data class ProjectEntity(
    @PrimaryKey val id: String,
    val name: String,
    val kind: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "modified_at") val modifiedAt: Long,
    @ColumnInfo(name = "last_opened_at") val lastOpenedAt: Long,
    @ColumnInfo(name = "scene_count") val sceneCount: Int,
    @ColumnInfo(name = "asset_count") val assetCount: Int,
    @ColumnInfo(name = "thumbnail_path") val thumbnailPath: String?,
    val favorite: Boolean = false,
    @ColumnInfo(name = "total_bytes") val totalBytes: Long = 0
)

@Entity(tableName = "builds")
data class BuildRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "project_id") val projectId: String,
    @ColumnInfo(name = "started_at") val startedAt: Long,
    @ColumnInfo(name = "finished_at") val finishedAt: Long,
    val type: String,
    val variant: String,
    val success: Boolean,
    @ColumnInfo(name = "output_path") val outputPath: String?,
    val message: String
)

@Entity(tableName = "shop_installs")
data class StoreInstallEntity(
    @PrimaryKey val assetPackId: String,
    val name: String,
    val category: String,
    @ColumnInfo(name = "installed_at") val installedAt: Long,
    @ColumnInfo(name = "project_id") val projectId: String
)

@Dao
interface ProjectDao {
    @Query("SELECT * FROM projects ORDER BY favorite DESC, last_opened_at DESC")
    fun observeAll(): Flow<List<ProjectEntity>>

    @Query("SELECT * FROM projects ORDER BY last_opened_at DESC LIMIT :limit")
    fun observeRecent(limit: Int = 6): Flow<List<ProjectEntity>>

    @Query("SELECT * FROM projects ORDER BY last_opened_at DESC LIMIT :limit")
    suspend fun recent(limit: Int = 6): List<ProjectEntity>

    @Query("SELECT * FROM projects WHERE id = :id")
    suspend fun byId(id: String): ProjectEntity?

    @Query("SELECT * FROM projects WHERE id = :id")
    fun observeById(id: String): Flow<ProjectEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(project: ProjectEntity)

    @Query("UPDATE projects SET favorite = :favorite WHERE id = :id")
    suspend fun setFavorite(id: String, favorite: Boolean)

    @Query("DELETE FROM projects WHERE id = :id")
    suspend fun delete(id: String)

    @Query("SELECT COUNT(*) FROM projects")
    suspend fun count(): Int
}

@Dao
interface BuildDao {
    @Insert
    suspend fun insert(record: BuildRecordEntity): Long

    @Query("SELECT * FROM builds WHERE project_id = :projectId ORDER BY started_at DESC LIMIT 50")
    fun observeFor(projectId: String): Flow<List<BuildRecordEntity>>

    @Query("SELECT * FROM builds ORDER BY started_at DESC LIMIT 100")
    fun observeAll(): Flow<List<BuildRecordEntity>>

    @Query("SELECT * FROM builds WHERE project_id = :projectId ORDER BY started_at DESC LIMIT 50")
    suspend fun forProject(projectId: String): List<BuildRecordEntity>

    @Query("DELETE FROM builds WHERE project_id = :projectId")
    suspend fun clear(projectId: String)
}

@Dao
interface StoreInstallDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: StoreInstallEntity)

    @Query("SELECT * FROM shop_installs ORDER BY installed_at DESC")
    fun observeAll(): Flow<List<StoreInstallEntity>>

    @Query("SELECT * FROM shop_installs WHERE assetPackId = :id")
    suspend fun byId(id: String): StoreInstallEntity?

    @Query("DELETE FROM shop_installs WHERE assetPackId = :id")
    suspend fun delete(id: String)
}

@Database(
    entities = [ProjectEntity::class, BuildRecordEntity::class, StoreInstallEntity::class],
    version = 1,
    exportSchema = true
)
abstract class StudioDatabase : RoomDatabase() {
    abstract fun projectDao(): ProjectDao
    abstract fun buildDao(): BuildDao
    abstract fun storeInstallDao(): StoreInstallDao

    companion object {
        @Volatile private var instance: StudioDatabase? = null

        fun get(context: Context): StudioDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext,
                StudioDatabase::class.java,
                "ugse-studio.db"
            )
                .fallbackToDestructiveMigration() // index only: content is on disk
                .build()
                .also { instance = it }
        }
    }
}
