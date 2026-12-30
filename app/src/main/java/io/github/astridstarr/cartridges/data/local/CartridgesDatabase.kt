// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.astridstarr.cartridges.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [GameEntity::class],
    version = 5,
    exportSchema = true
)
@TypeConverters(Converters::class)
abstract class CartridgesDatabase : RoomDatabase() {
    abstract fun gameDao(): GameDao

    companion object {
        const val DATABASE_NAME = "cartridges.db"

        /**
         * Explicit 1 -> 2 migration: drops the removed Steam review and
         * HowLongToBeat columns and adds the IGDB time-to-beat, related/similar
         * game, and user completion-time columns without losing library rows.
         */
        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `games_new` (
                        `id` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `igdbId` INTEGER,
                        `steamAppId` INTEGER,
                        `summary` TEXT,
                        `coverUrl` TEXT,
                        `screenshotUrls` TEXT NOT NULL,
                        `releaseYear` INTEGER,
                        `genres` TEXT NOT NULL,
                        `platforms` TEXT NOT NULL,
                        `developers` TEXT NOT NULL,
                        `publishers` TEXT NOT NULL,
                        `igdbRating` REAL,
                        `protonDbTier` TEXT,
                        `protonDbUpdatedAt` INTEGER,
                        `userStatus` TEXT NOT NULL,
                        `userRating` REAL,
                        `userNotes` TEXT,
                        `isPinned` INTEGER NOT NULL,
                        `timeToBeat` TEXT,
                        `relatedGames` TEXT NOT NULL,
                        `similarGames` TEXT NOT NULL,
                        `userCompletionHours` REAL,
                        `addedAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT INTO `games_new` (
                        `id`, `title`, `igdbId`, `steamAppId`, `summary`, `coverUrl`,
                        `screenshotUrls`, `releaseYear`, `genres`, `platforms`,
                        `developers`, `publishers`, `igdbRating`, `protonDbTier`,
                        `protonDbUpdatedAt`, `userStatus`, `userRating`, `userNotes`,
                        `isPinned`, `timeToBeat`, `relatedGames`, `similarGames`,
                        `userCompletionHours`, `addedAt`, `updatedAt`
                    )
                    SELECT
                        `id`, `title`, `igdbId`, `steamAppId`, `summary`, `coverUrl`,
                        `screenshotUrls`, `releaseYear`, `genres`, `platforms`,
                        `developers`, `publishers`, `igdbRating`, `protonDbTier`,
                        `protonDbUpdatedAt`, `userStatus`, `userRating`, `userNotes`,
                        `isPinned`, NULL, '[]', '[]', NULL, `addedAt`, `updatedAt`
                    FROM `games`
                    """.trimIndent()
                )
                db.execSQL("DROP TABLE `games`")
                db.execSQL("ALTER TABLE `games_new` RENAME TO `games`")
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_games_steamAppId` ON `games` (`steamAppId`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_games_userStatus` ON `games` (`userStatus`)"
                )
            }
        }

        /**
         * Additive 2 -> 3 migration: stores the exact release date epoch
         * seconds so the detail header can display day/month/year precision.
         */
        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `games` ADD COLUMN `releaseDateEpochSec` INTEGER")
            }
        }

        /**
         * Additive 3 -> 4 migration: stores IGDB trailers/videos as JSON.
         */
        val MIGRATION_3_4: Migration = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `games` ADD COLUMN `videos` TEXT NOT NULL DEFAULT '[]'")
            }
        }

        /**
         * Additive 4 -> 5 migration: stores the canonical IGDB URL for sharing.
         */
        val MIGRATION_4_5: Migration = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `games` ADD COLUMN `igdbUrl` TEXT")
            }
        }

        @Volatile
        private var INSTANCE: CartridgesDatabase? = null

        fun getInstance(context: Context): CartridgesDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    CartridgesDatabase::class.java,
                    DATABASE_NAME
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
