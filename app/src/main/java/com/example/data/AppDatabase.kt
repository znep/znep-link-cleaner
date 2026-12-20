package com.example.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        CleanedLinkEntity::class,
        NetworkCategoryStatEntity::class,
        NetworkRequestLogEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun cleanedLinkDao(): CleanedLinkDao
    abstract fun networkTelemetryDao(): NetworkTelemetryDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `network_category_stats` (
                        `category` TEXT NOT NULL,
                        `displayName` TEXT NOT NULL,
                        `groupName` TEXT NOT NULL,
                        `totalCount` INTEGER NOT NULL,
                        `successCount` INTEGER NOT NULL,
                        `notFoundCount` INTEGER NOT NULL,
                        `blockedCount` INTEGER NOT NULL,
                        `rateLimitedCount` INTEGER NOT NULL,
                        `errorCount` INTEGER NOT NULL,
                        `totalDurationMs` INTEGER NOT NULL,
                        `lastStatusCode` INTEGER,
                        `lastOutcome` TEXT NOT NULL,
                        `lastNote` TEXT,
                        `lastUpdatedMs` INTEGER NOT NULL,
                        PRIMARY KEY(`category`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `network_request_logs` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `timestampMs` INTEGER NOT NULL,
                        `appVersion` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `method` TEXT NOT NULL,
                        `url` TEXT NOT NULL,
                        `host` TEXT NOT NULL,
                        `statusCode` INTEGER,
                        `outcome` TEXT NOT NULL,
                        `durationMs` INTEGER NOT NULL,
                        `responseBytes` INTEGER NOT NULL,
                        `contentType` TEXT,
                        `locationHeader` TEXT,
                        `note` TEXT,
                        `responsePreview` TEXT
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_network_request_logs_timestampMs` ON `network_request_logs` (`timestampMs`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_network_request_logs_category` ON `network_request_logs` (`category`)"
                )
            }
        }

        fun getDatabase(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "clean_link_db"
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
