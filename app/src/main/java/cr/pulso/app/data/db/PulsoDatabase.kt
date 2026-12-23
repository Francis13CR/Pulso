package cr.pulso.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        WorkoutTemplateEntity::class,
        WorkoutBlockEntity::class,
        SessionEntity::class,
        SessionStepEntity::class,
        TrackPointEntity::class,
    ],
    version = 3,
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
                instance ?: builder(context, DATABASE_NAME).build().also { instance = it }
            }

        internal fun builder(context: Context, name: String): RoomDatabase.Builder<PulsoDatabase> =
            Room.databaseBuilder(context.applicationContext, PulsoDatabase::class.java, name)
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3)

        /** Adds the running cadence of each track point; older points simply have none. */
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `track_points` ADD COLUMN `cadence` INTEGER")
            }
        }

        /**
         * Treadmill sessions: they keep their belt speed and their points have no position. SQLite
         * cannot drop a NOT NULL constraint, so the points table is rebuilt with every row copied.
         */
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `sessions` ADD COLUMN `treadmillSpeedKmh` REAL")
                db.execSQL(
                    "CREATE TABLE `track_points_new` (`sessionId` TEXT NOT NULL, `idx` INTEGER NOT NULL, " +
                        "`timeMs` INTEGER NOT NULL, `latitude` REAL, `longitude` REAL, `elevationM` REAL, " +
                        "`accuracyM` REAL NOT NULL, `distanceMeters` REAL NOT NULL, " +
                        "`activeTimeMs` INTEGER NOT NULL, `heartRate` INTEGER, `stepIndex` INTEGER, " +
                        "`cadence` INTEGER, PRIMARY KEY(`sessionId`, `idx`), " +
                        "FOREIGN KEY(`sessionId`) REFERENCES `sessions`(`id`) " +
                        "ON UPDATE NO ACTION ON DELETE CASCADE )",
                )
                val columns = "`sessionId`, `idx`, `timeMs`, `latitude`, `longitude`, `elevationM`, " +
                    "`accuracyM`, `distanceMeters`, `activeTimeMs`, `heartRate`, `stepIndex`, `cadence`"
                db.execSQL("INSERT INTO `track_points_new` ($columns) SELECT $columns FROM `track_points`")
                db.execSQL("DROP TABLE `track_points`")
                db.execSQL("ALTER TABLE `track_points_new` RENAME TO `track_points`")
            }
        }
    }
}
