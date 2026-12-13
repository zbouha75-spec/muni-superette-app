package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [ProductEntity::class, SaleEntity::class, SaleItemEntity::class],
    version = 1,
    exportSchema = false
)
abstract class MiniSuperetteDatabase : RoomDatabase() {
    abstract fun productDao(): ProductDao
    abstract fun saleDao(): SaleDao

    companion object {
        @Volatile
        private var INSTANCE: MiniSuperetteDatabase? = null

        fun getInstance(context: Context): MiniSuperetteDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    MiniSuperetteDatabase::class.java,
                    "mini_superette.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
