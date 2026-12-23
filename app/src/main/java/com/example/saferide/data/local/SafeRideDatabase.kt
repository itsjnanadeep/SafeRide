package com.example.saferide.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.execSQL

/**
 * Explicit Room migration registry for [SafeRideDatabase].
 * Destructive migrations are never permitted so persisted rider history survives schema upgrades.
 */
object SafeRideMigrations {

    internal val MIGRATION_1_2_STATEMENTS = listOf(
        """
        CREATE TABLE IF NOT EXISTS `ride_route_points` (
            `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
            `rideId` TEXT NOT NULL,
            `latitude` REAL NOT NULL,
            `longitude` REAL NOT NULL,
            `timestampMillis` INTEGER NOT NULL,
            `accuracyMeters` REAL NOT NULL,
            `speedMetersPerSecond` REAL,
            FOREIGN KEY(`rideId`) REFERENCES `rides`(`rideId`) ON UPDATE NO ACTION ON DELETE CASCADE
        )
        """.trimIndent(),
        """
        CREATE INDEX IF NOT EXISTS `index_ride_route_points_rideId_timestampMillis`
        ON `ride_route_points` (`rideId`, `timestampMillis`)
        """.trimIndent()
    )

    val MIGRATION_1_2 = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            MIGRATION_1_2_STATEMENTS.forEach { sql -> db.execSQL(sql) }
        }

        override fun migrate(connection: SQLiteConnection) {
            MIGRATION_1_2_STATEMENTS.forEach { sql -> connection.execSQL(sql) }
        }
    }

    internal val MIGRATION_2_3_STATEMENTS = listOf(
        """
        CREATE TABLE IF NOT EXISTS `pending_community_observations` (
            `observationId` TEXT NOT NULL,
            `ownerUid` TEXT NOT NULL,
            `contributorRef` TEXT NOT NULL,
            `rideRef` TEXT NOT NULL,
            `latitude` REAL NOT NULL,
            `longitude` REAL NOT NULL,
            `gpsAccuracyMeters` REAL NOT NULL,
            `speedMetersPerSecond` REAL,
            `travelBearingDegrees` REAL,
            `isDirectionReliable` INTEGER NOT NULL,
            `timestampMillis` INTEGER NOT NULL,
            `eventType` TEXT NOT NULL,
            `severity` TEXT NOT NULL,
            `confidenceLevel` TEXT NOT NULL,
            `confidenceScore` REAL NOT NULL,
            `peakLinearAccelerationMps2` REAL NOT NULL,
            `source` TEXT NOT NULL,
            `verificationStatus` TEXT NOT NULL,
            `syncState` TEXT NOT NULL,
            `retryCount` INTEGER NOT NULL,
            `lastAttemptMillis` INTEGER,
            `lastError` TEXT,
            `createdAtMillis` INTEGER NOT NULL,
            PRIMARY KEY(`observationId`)
        )
        """.trimIndent(),
        """
        CREATE INDEX IF NOT EXISTS `index_pending_community_observations_ownerUid_syncState`
        ON `pending_community_observations` (`ownerUid`, `syncState`)
        """.trimIndent(),
        """
        CREATE INDEX IF NOT EXISTS `index_pending_community_observations_timestampMillis`
        ON `pending_community_observations` (`timestampMillis`)
        """.trimIndent(),
        """
        CREATE TABLE IF NOT EXISTS `cached_community_hazards` (
            `communityHazardId` TEXT NOT NULL,
            `latitude` REAL NOT NULL,
            `longitude` REAL NOT NULL,
            `eventCategory` TEXT NOT NULL,
            `severity` TEXT NOT NULL,
            `confidenceScore` REAL NOT NULL,
            `lifecycleStatus` TEXT NOT NULL,
            `independentContributorCount` INTEGER NOT NULL,
            `independentRideCount` INTEGER NOT NULL,
            `observationCount` INTEGER NOT NULL,
            `repairReportCount` INTEGER NOT NULL,
            `falsePositiveReportCount` INTEGER NOT NULL,
            `firstObservedMillis` INTEGER NOT NULL,
            `lastObservedMillis` INTEGER NOT NULL,
            `updatedAtMillis` INTEGER NOT NULL,
            `evidenceSummary` TEXT NOT NULL,
            `matchesCsvHazardId` TEXT,
            `travelBearingDegrees` REAL,
            `sourceLabel` TEXT NOT NULL,
            PRIMARY KEY(`communityHazardId`)
        )
        """.trimIndent(),
        """
        CREATE INDEX IF NOT EXISTS `index_cached_community_hazards_lifecycleStatus`
        ON `cached_community_hazards` (`lifecycleStatus`)
        """.trimIndent(),
        """
        CREATE INDEX IF NOT EXISTS `index_cached_community_hazards_updatedAtMillis`
        ON `cached_community_hazards` (`updatedAtMillis`)
        """.trimIndent(),
        """
        CREATE TABLE IF NOT EXISTS `pending_hazard_feedback` (
            `feedbackId` TEXT NOT NULL,
            `communityHazardId` TEXT NOT NULL,
            `ownerUid` TEXT NOT NULL,
            `contributorRef` TEXT NOT NULL,
            `feedbackType` TEXT NOT NULL,
            `note` TEXT,
            `timestampMillis` INTEGER NOT NULL,
            `syncState` TEXT NOT NULL,
            `retryCount` INTEGER NOT NULL,
            `lastError` TEXT,
            PRIMARY KEY(`feedbackId`)
        )
        """.trimIndent(),
        """
        CREATE INDEX IF NOT EXISTS `index_pending_hazard_feedback_ownerUid_syncState`
        ON `pending_hazard_feedback` (`ownerUid`, `syncState`)
        """.trimIndent(),
        """
        CREATE TABLE IF NOT EXISTS `community_sync_metadata` (
            `id` TEXT NOT NULL,
            `lastSyncedUpdatedAtMillis` INTEGER NOT NULL,
            `lastSyncAttemptMillis` INTEGER NOT NULL,
            `lastSyncSucceeded` INTEGER NOT NULL,
            `lastError` TEXT,
            PRIMARY KEY(`id`)
        )
        """.trimIndent()
    )

    val MIGRATION_2_3 = object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) {
            MIGRATION_2_3_STATEMENTS.forEach { sql -> db.execSQL(sql) }
        }

        override fun migrate(connection: SQLiteConnection) {
            MIGRATION_2_3_STATEMENTS.forEach { sql -> connection.execSQL(sql) }
        }
    }

    val ALL_MIGRATIONS: Array<Migration> = arrayOf(MIGRATION_1_2, MIGRATION_2_3)
}

@Database(
    entities = [
        RideEntity::class,
        RoadConditionEventEntity::class,
        RideRoutePointEntity::class,
        PendingCommunityObservationEntity::class,
        CachedCommunityHazardEntity::class,
        PendingHazardFeedbackEntity::class,
        CommunitySyncMetadataEntity::class
    ],
    version = 3,
    exportSchema = true
)
@TypeConverters(SafeRideTypeConverters::class)
abstract class SafeRideDatabase : RoomDatabase() {
    abstract fun rideDao(): RideDao
    abstract fun roadConditionEventDao(): RoadConditionEventDao
    abstract fun rideRoutePointDao(): RideRoutePointDao
    abstract fun pendingCommunityObservationDao(): PendingCommunityObservationDao
    abstract fun cachedCommunityHazardDao(): CachedCommunityHazardDao
    abstract fun pendingHazardFeedbackDao(): PendingHazardFeedbackDao
    abstract fun communitySyncMetadataDao(): CommunitySyncMetadataDao

    companion object {
        const val DATABASE_NAME = "saferide_local.db"

        fun buildPersistent(context: Context): SafeRideDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                SafeRideDatabase::class.java,
                DATABASE_NAME
            )
                .addMigrations(*SafeRideMigrations.ALL_MIGRATIONS)
                .build()
        }
    }
}
