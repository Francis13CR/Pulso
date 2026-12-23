package cr.pulso.app.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import cr.pulso.app.data.db.PulsoDatabase
import cr.pulso.app.data.db.TrackPointEntity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Opens a database created with the exact version 1 schema of installed apps. */
@RunWith(RobolectricTestRunner::class)
class DatabaseMigrationTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @After
    fun tearDown() {
        context.deleteDatabase(DB_NAME)
    }

    @Test
    fun versionOneKeepsItsSessionsAndGainsCadence() = migrateFrom(1)

    @Test
    fun versionTwoKeepsItsSessionsAndAcceptsPointsWithoutPosition() = migrateFrom(2)

    private fun migrateFrom(fromVersion: Int) {
        val file = context.getDatabasePath(DB_NAME).apply { parentFile?.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(file, null).use { old ->
            VERSION_1_SCHEMA.forEach(old::execSQL)
            old.execSQL(
                "INSERT INTO sessions (id, mode, title, status, startedAtMs, activeTimeMs, pausedMs, " +
                    "distanceMeters, avgHr, uploadStatus, lastUpdatedAtMs) " +
                    "VALUES ('s1', 'FREE', 'Tirada', 'FINISHED', 1000, 60000, 0, 200.5, 150, 'UPLOADED', 2000)",
            )
            old.execSQL("INSERT INTO workout_templates (name) VALUES ('VO2')")
            old.execSQL(
                "INSERT INTO track_points VALUES ('s1', 0, 1000, 9.9, -84.1, 1100.0, 4.0, 0.0, 0, 140, NULL)",
            )
            if (fromVersion == 2) old.execSQL("ALTER TABLE `track_points` ADD COLUMN `cadence` INTEGER")
            old.version = fromVersion
        }

        val db = PulsoDatabase.builder(context, DB_NAME).allowMainThreadQueries().build()
        try {
            runBlocking {
                val dao = db.sessionDao()
                assertEquals("Tirada", dao.getSession("s1")?.title)
                assertEquals(1, db.templateDao().countTemplates())
                val point = dao.getTrackPoints("s1").single()
                assertEquals(140, point.heartRate)
                assertNull(point.cadence)
                assertEquals(9.9, point.latitude!!, 0.0)
                assertNull(dao.getSession("s1")?.treadmillSpeedKmh)

                dao.insertTrackPoints(listOf(point.copy(idx = 1, cadence = 172)))
                assertEquals(listOf(null, 172), dao.getTrackPoints("s1").map(TrackPointEntity::cadence))
                dao.insertTrackPoints(listOf(point.copy(idx = 2, latitude = null, longitude = null)))
                assertNull(dao.getTrackPoints("s1").last().latitude)
                // The rebuilt table must still be cleaned up with its session.
                dao.deleteSession("s1")
                assertEquals(0, dao.countTrackPoints("s1"))
            }
            assertEquals(3, db.openHelper.readableDatabase.version)
        } finally {
            db.close()
        }
    }

    private companion object {
        const val DB_NAME = "migration-test.db"
        val VERSION_1_SCHEMA = listOf(
            "CREATE TABLE `workout_templates` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL)",
            "CREATE TABLE `workout_blocks` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `templateId` INTEGER NOT NULL, `order` INTEGER NOT NULL, `type` TEXT NOT NULL, `measure` TEXT NOT NULL, `value` INTEGER NOT NULL, `repeats` INTEGER NOT NULL, `restEnabled` INTEGER NOT NULL, `restMeasure` TEXT NOT NULL, `restValue` INTEGER NOT NULL, `targetType` TEXT NOT NULL, `targetLow` INTEGER NOT NULL, `targetHigh` INTEGER NOT NULL, `hrCheckLow` INTEGER, `hrCheckHigh` INTEGER, FOREIGN KEY(`templateId`) REFERENCES `workout_templates`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
            "CREATE INDEX `index_workout_blocks_templateId` ON `workout_blocks` (`templateId`)",
            "CREATE TABLE `sessions` (`id` TEXT NOT NULL, `mode` TEXT NOT NULL, `title` TEXT NOT NULL, `status` TEXT NOT NULL, `startedAtMs` INTEGER NOT NULL, `endedAtMs` INTEGER, `activeTimeMs` INTEGER NOT NULL, `pausedMs` INTEGER NOT NULL, `distanceMeters` REAL NOT NULL, `avgPaceSecPerKm` INTEGER, `avgHr` INTEGER, `maxHr` INTEGER, `freeGoalsJson` TEXT, `goalsResultJson` TEXT, `splitsJson` TEXT, `checkpointJson` TEXT, `summaryJson` TEXT, `completedAllSteps` INTEGER, `uploadStatus` TEXT NOT NULL, `stravaActivityId` INTEGER, `uploadError` TEXT, `tcxPath` TEXT, `lastUpdatedAtMs` INTEGER NOT NULL, PRIMARY KEY(`id`))",
            "CREATE TABLE `session_steps` (`sessionId` TEXT NOT NULL, `stepIndex` INTEGER NOT NULL, `specJson` TEXT NOT NULL, `resultJson` TEXT, PRIMARY KEY(`sessionId`, `stepIndex`), FOREIGN KEY(`sessionId`) REFERENCES `sessions`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
            "CREATE TABLE `track_points` (`sessionId` TEXT NOT NULL, `idx` INTEGER NOT NULL, `timeMs` INTEGER NOT NULL, `latitude` REAL NOT NULL, `longitude` REAL NOT NULL, `elevationM` REAL, `accuracyM` REAL NOT NULL, `distanceMeters` REAL NOT NULL, `activeTimeMs` INTEGER NOT NULL, `heartRate` INTEGER, `stepIndex` INTEGER, PRIMARY KEY(`sessionId`, `idx`), FOREIGN KEY(`sessionId`) REFERENCES `sessions`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
    }
}
