package cr.pulso.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        WorkoutTemplateEntity::class,
        WorkoutBlockEntity::class,
        SessionEntity::class,
        SessionStepEntity::class,
        TrackPointEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class PulsoDatabase : RoomDatabase() {

    abstract fun templateDao(): TemplateDao

    abstract fun sessionDao(): SessionDao

    companion object {
        private const val DATABASE_NAME = "pulso.db"

        @Volatile
        private var instance: PulsoDatabase? = null

        fun get(context: Context): PulsoDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    PulsoDatabase::class.java,
                    DATABASE_NAME,
                ).build().also { instance = it }
            }
    }
}
