package dev.gritmark.core

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import dev.gritmark.core.data.GritmarkDatabase
import dev.gritmark.core.data.Migrations
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Every schema version must upgrade to the current one without losing data. */
@RunWith(RobolectricTestRunner::class)
class MigrationTest {
    private val dbName = "migration-test"

    @get:Rule val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), GritmarkDatabase::class.java)

    @Test fun v1ToLatest() {
        helper.createDatabase(dbName, 1).use { db ->
            db.execSQL("INSERT INTO body_weight (id, timestamp, weightKg, note) VALUES (1, 1000, 81.5, NULL)")
        }
        // Opening with Room runs all auto/manual migrations and validates the final schema.
        val room = Room.databaseBuilder(ApplicationProvider.getApplicationContext(), GritmarkDatabase::class.java, dbName)
            .addMigrations(*Migrations.ALL)
            .allowMainThreadQueries()
            .build()
        room.openHelper.writableDatabase.query("SELECT weightKg FROM body_weight WHERE id = 1").use { c ->
            c.moveToFirst(); assertEquals(81.5, c.getDouble(0), 1e-9)
        }
        room.close()
    }

    @Test fun v8ToV9KeepsActivitiesAndAddsWorkouts() {
        helper.createDatabase("$dbName-8", 8).use { db ->
            db.execSQL("INSERT INTO activities (id, type, startedAt, endedAt, movingSeconds, distanceMeters, elevationGainMeters, avgSpeedMps, maxSpeedMps, title, notes, source, isRace) VALUES (1, 'RUN', 1000, 2000, 600, 2000.0, 0.0, 3.3, 4.0, 'Run', '', 'GRITMARK', 1)")
        }
        helper.runMigrationsAndValidate("$dbName-8", 9, true).use { db ->
            db.query("SELECT title, isRace, workoutJson, workoutSkips FROM activities WHERE id = 1").use { c ->
                c.moveToFirst(); assertEquals("Run", c.getString(0)); assertEquals(1, c.getInt(1))
                assertEquals(true, c.isNull(2)); assertEquals(true, c.isNull(3))
            }
            db.execSQL("INSERT INTO run_workouts (name, steps, createdAt) VALUES ('Intervals', '{}', 1)")
        }
    }

    @Test fun v9ToV10AddsMeasurements() {
        helper.createDatabase("$dbName-9", 9).use { db ->
            db.execSQL("INSERT INTO body_weight (id, timestamp, weightKg, note) VALUES (1, 1000, 81.5, NULL)")
        }
        helper.runMigrationsAndValidate("$dbName-9", 10, true).use { db ->
            db.execSQL("INSERT INTO body_measurements (timestamp, waistM, note) VALUES (2000, 0.9, '')")
            db.query("SELECT COUNT(*) FROM body_weight").use { c -> c.moveToFirst(); assertEquals(1, c.getInt(0)) }
        }
    }

    @Test fun v10ToV11AddsTargetWeights() {
        helper.createDatabase("$dbName-10", 10).use { db ->
            db.execSQL("INSERT INTO routines (id, name, notes, sortOrder) VALUES (1, 'A', '', 0)")
            db.execSQL("INSERT INTO exercises (id, name, primaryMuscle, secondaryMuscles, equipment, isCustom, archived) VALUES (1, 'Squat', 'Quads', '', 'Barbell', 0, 0)")
            db.execSQL("INSERT INTO routine_exercises (id, routineId, exerciseId, sortOrder, targetSets, targetRepsMin, targetRepsMax, restSeconds, supersetWithNext, progression) VALUES (1, 1, 1, 0, 3, 5, 5, 180, 0, 'NONE')")
        }
        helper.runMigrationsAndValidate("$dbName-10", 11, true).use { db ->
            db.query("SELECT targetWeightKg, targetPct1Rm FROM routine_exercises WHERE id = 1").use { c ->
                c.moveToFirst(); assertEquals(true, c.isNull(0)); assertEquals(true, c.isNull(1))
            }
            db.execSQL("INSERT INTO routine_set_targets (routineExerciseId, setIndex, repsMin, repsMax, amrap, weightKg, pct1Rm) VALUES (1, 0, 5, 5, 0, 100.0, NULL)")
        }
    }

    @Test fun v11ToV12AddsIndoorFlag() {
        helper.createDatabase("$dbName-11", 11).use { db ->
            db.execSQL("INSERT INTO activities (id, type, startedAt, endedAt, movingSeconds, distanceMeters, elevationGainMeters, avgSpeedMps, maxSpeedMps, title, notes, source, isRace) VALUES (1, 'RUN', 1000, 2000, 600, 2000.0, 0.0, 3.3, 4.0, 'Run', '', 'GRITMARK', 0)")
        }
        helper.runMigrationsAndValidate("$dbName-11", 12, true).use { db ->
            db.query("SELECT indoor FROM activities WHERE id = 1").use { c -> c.moveToFirst(); assertEquals(0, c.getInt(0)) }
        }
    }

    @Test fun v12ToV13AddsWarmupsAndBars() {
        helper.createDatabase("$dbName-12", 12).use { db ->
            db.execSQL("INSERT INTO exercises (id, name, primaryMuscle, secondaryMuscles, equipment, isCustom, archived) VALUES (1, 'Smith squat', 'Quads', '', 'Machine', 1, 0)")
        }
        helper.runMigrationsAndValidate("$dbName-12", 13, true).use { db ->
            db.query("SELECT usesBar, barKg FROM exercises WHERE id = 1").use { c -> c.moveToFirst(); assertEquals(0, c.getInt(0)); assertEquals(true, c.isNull(1)) }
        }
    }

    @Test fun v13ToV14AddsCalendarEventLinks() {
        helper.createDatabase("$dbName-13", 13).use { db ->
            db.execSQL("INSERT INTO training_plans (id, name, startDate, weeks, active, notes) VALUES (1, 'Plan', '2026-12-07', 4, 1, '')")
        }
        helper.runMigrationsAndValidate("$dbName-13", 14, true).use { db ->
            db.query("SELECT COUNT(*) FROM training_plans").use { c -> c.moveToFirst(); assertEquals(1, c.getInt(0)) }
            db.execSQL("INSERT INTO calendar_events (eventId, `key`, calendarId, hash) VALUES (5, '1@2026-12-07', 3, 'ab')")
            db.query("SELECT `key`, calendarId FROM calendar_events WHERE eventId = 5").use { c -> c.moveToFirst(); assertEquals("1@2026-12-07", c.getString(0)); assertEquals(3, c.getInt(1)) }
        }
    }

    @Test fun v14ToV15AddsPlannedRunLength() {
        helper.createDatabase("$dbName-14", 14).use { db ->
            db.execSQL("INSERT INTO training_plans (id, name, startDate, weeks, active, notes) VALUES (1, 'Plan', '2026-12-07', 4, 1, '')")
            db.execSQL("INSERT INTO plan_sessions (id, planId, week, weekday, kind, routineId, runWorkoutId, title, description, sortOrder) VALUES (1, 1, NULL, 2, 'RUN', NULL, NULL, 'Easy', '', 0)")
        }
        helper.runMigrationsAndValidate("$dbName-14", 15, true).use { db ->
            db.query("SELECT title, targetSeconds, targetMeters FROM plan_sessions WHERE id = 1").use { c ->
                c.moveToFirst(); assertEquals("Easy", c.getString(0)); assertEquals(true, c.isNull(1)); assertEquals(true, c.isNull(2))
            }
        }
    }
}
