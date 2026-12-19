package livecricket.livecrickettv.cricketstreaming.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        AppEntity::class,
        AdEntity::class,
        StreamingEntity::class,
        TournamentEntity::class,
        EventEntity::class,
        HighlightEntity::class,
        LinkEntity::class,
        ScoreEntity::class,
        MatchEntity::class,
        PendingEventSyncEntity::class,
        EventSyncMetaEntity::class
    ],

    version = 10,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun appDao(): AppDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getDatabase(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "cricket_database"
                )
                    .fallbackToDestructiveMigration()
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
