package com.prismwall.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.prismwall.app.domain.model.MediaType
import com.prismwall.app.domain.model.RuleType
import com.prismwall.app.domain.model.ScaleMode
import com.prismwall.app.domain.model.ScreenPosture
import com.prismwall.app.domain.model.ScreenTarget
import com.prismwall.app.domain.model.WidgetActionType

class PrismWallConverters {
    @TypeConverter fun fromMediaType(v: MediaType): String = v.name
    @TypeConverter fun toMediaType(v: String): MediaType = runCatching { MediaType.valueOf(v) }.getOrDefault(MediaType.IMAGE)

    @TypeConverter fun fromScaleMode(v: ScaleMode?): String? = v?.name
    @TypeConverter fun toScaleMode(v: String?): ScaleMode? = v?.let { runCatching { ScaleMode.valueOf(it) }.getOrNull() }

    @TypeConverter fun fromScreenTarget(v: ScreenTarget): String = v.name
    @TypeConverter fun toScreenTarget(v: String): ScreenTarget = runCatching { ScreenTarget.valueOf(v) }.getOrDefault(ScreenTarget.ALL)

    @TypeConverter fun fromScreenPosture(v: ScreenPosture): String = v.name
    @TypeConverter fun toScreenPosture(v: String): ScreenPosture = runCatching { ScreenPosture.valueOf(v) }.getOrDefault(ScreenPosture.EXPANDED_MAIN)

    @TypeConverter fun fromRuleType(v: RuleType): String = v.name
    @TypeConverter fun toRuleType(v: String): RuleType = runCatching { RuleType.valueOf(v) }.getOrDefault(RuleType.TIME)

    @TypeConverter fun fromWidgetAction(v: WidgetActionType): String = v.name
    @TypeConverter fun toWidgetAction(v: String): WidgetActionType = runCatching { WidgetActionType.valueOf(v) }.getOrDefault(WidgetActionType.NEXT_WALLPAPER)
}

@Database(
    entities = [
        AlbumEntity::class,
        WallpaperItemEntity::class,
        WatchedFolderEntity::class,
        RuleEntity::class,
        WidgetConfigEntity::class,
        PlaybackHistoryEntity::class
    ],
    version = 2,
    exportSchema = false
)
@TypeConverters(PrismWallConverters::class)
abstract class PrismWallDatabase : RoomDatabase() {
    abstract fun albumDao(): AlbumDao
    abstract fun wallpaperItemDao(): WallpaperItemDao
    abstract fun watchedFolderDao(): WatchedFolderDao
    abstract fun ruleDao(): RuleDao
    abstract fun widgetConfigDao(): WidgetConfigDao
    abstract fun playbackHistoryDao(): PlaybackHistoryDao

    companion object {
        @Volatile
        private var INSTANCE: PrismWallDatabase? = null

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE wallpaper_items ADD COLUMN screenTarget TEXT NOT NULL DEFAULT 'ALL'")
                db.execSQL("ALTER TABLE wallpaper_items ADD COLUMN coverCrop TEXT")
                db.execSQL("ALTER TABLE wallpaper_items ADD COLUMN mainCrop TEXT")
            }
        }

        fun getInstance(context: Context): PrismWallDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    PrismWallDatabase::class.java,
                    "prismwall.db"
                )
                    .addMigrations(MIGRATION_1_2)
                    .fallbackToDestructiveMigration()
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
