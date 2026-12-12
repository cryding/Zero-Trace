package com.zerotrace.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        IdentityEntity::class,
        PeerEntity::class,
        MessageEntity::class,
        GroupEntity::class,
        FileTransferEntity::class,
        BootstrapNodeEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class ZeroTraceDatabase : RoomDatabase() {
    abstract fun identityDao(): IdentityDao
    abstract fun peerDao(): PeerDao
    abstract fun messageDao(): MessageDao
    abstract fun groupDao(): GroupDao
    abstract fun fileTransferDao(): FileTransferDao
    abstract fun bootstrapNodeDao(): BootstrapNodeDao

    companion object {
        const val DB_NAME = "zero_trace_encrypted_local.db"

        fun create(context: Context): ZeroTraceDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                ZeroTraceDatabase::class.java,
                DB_NAME
            ).fallbackToDestructiveMigration(true).build()
        }
    }
}
