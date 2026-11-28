package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        RelayEndpointEntity::class,
        DispatchMessageEntity::class,
        AttachedSourceEntity::class,
        InspectionHistoryEntity::class,
        ProtocolSpecEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class CoreLensDatabase : RoomDatabase() {
    abstract fun relayEndpointDao(): RelayEndpointDao
    abstract fun dispatchMessageDao(): DispatchMessageDao
    abstract fun attachedSourceDao(): AttachedSourceDao
    abstract fun inspectionHistoryDao(): InspectionHistoryDao
    abstract fun protocolSpecDao(): ProtocolSpecDao

    companion object {
        @Volatile
        private var INSTANCE: CoreLensDatabase? = null

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `protocol_specs` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `specKind` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `tickerOrEcosystem` TEXT NOT NULL,
                        `familyOrEncoding` TEXT NOT NULL,
                        `chainIdOrInterface` TEXT NOT NULL,
                        `addressEncoding` TEXT NOT NULL,
                        `rpcDialect` TEXT NOT NULL,
                        `probeMethod` TEXT NOT NULL,
                        `probeParamsJson` TEXT NOT NULL,
                        `blockTimeTarget` TEXT NOT NULL,
                        `notes` TEXT NOT NULL,
                        `updatedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        fun getInstance(context: Context): CoreLensDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    CoreLensDatabase::class.java,
                    "corelens_local.db"
                )
                    .addMigrations(MIGRATION_1_2)
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
