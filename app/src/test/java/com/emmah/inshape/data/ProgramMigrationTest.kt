package com.emmah.inshape.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.emmah.inshape.demo.DemoFixtures
import com.emmah.inshape.feature.music.MusicDatabase
import com.emmah.inshape.feature.music.musicMigration1To2
import com.emmah.inshape.feature.music.musicMigration2To3
import com.emmah.inshape.feature.program.ProgramCatalog
import java.io.File
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ProgramMigrationTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test fun opensARealV1JournalAndKeepsLegacyValues() = runBlocking {
        val name = "journal-migration-${newId()}"
        createLegacyDatabase(name, "com.emmah.inshape.data.JournalDatabase", 1) { legacy ->
            legacy.execSQL(
                "INSERT INTO Exercise VALUES(?, ?, '', 'Machine', '', 'Gym', 0, 0, '', '', ?, '', 'kg', '[]', '[]', '[]')",
                arrayOf("old-exercise", "Legacy leg press", "actual-machine")
            )
            legacy.execSQL(
                "INSERT INTO EditorDraft VALUES('finish:fixture', 'finish', '{}', '2026-11-20T08:00:00Z', 1)"
            )
            legacy.execSQL(
                "INSERT INTO WorkoutEntity(id,title,kind,state,journalDate,zoneId,durationSource,timingNeedsReview,timingConfirmed," +
                    "note,revision,createdAt,modifiedAt) VALUES('old-workout','Legacy','LIVE','COMPLETED','2026-11-20','UTC'," +
                    "'UNKNOWN',0,0,'',1,'2026-11-20T08:00:00Z','2026-11-20T08:00:00Z')"
            )
            legacy.execSQL(
                "INSERT INTO SessionItem(id,workoutId,exerciseId,equipmentId,name,equipmentName,category,basis,setup,position," +
                    "disposition,note,discomfort,mode) VALUES('old-item','old-workout','old-exercise','actual-machine','Leg press',''," +
                    "'Machine','kg','',0,'DONE','',0,'SETS')"
            )
            legacy.execSQL(
                "INSERT INTO SessionSet VALUES('old-set', 'old-item', 0, '35', 12, '42,5', '12', '42.5', 12, '2026-11-20T08:00:00Z')"
            )
        }
        val db = Room.databaseBuilder(context, JournalDatabase::class.java, name)
            .addMigrations(
                journalMigration1To2,
                journalMigration2To3,
                journalMigration3To4,
                journalMigration4To5,
                journalMigration5To6,
                journalMigration6To7
            ).build()
        try {
            val dao = db.journal()
            assertEquals("actual-machine", dao.exercises().single().equipmentId)
            assertEquals("{}", dao.drafts().single().payload)
            assertEquals("42.5", dao.sets().single().load)
            assertEquals("42,5", dao.sets().single().rawLoad)
            assertNull(dao.sets().single().plannedReps)
            assertNull(dao.programEnrollment())
        } finally {
            db.close()
            context.deleteDatabase(name)
        }
    }

    @Test fun renamesOnlyUneditedDemoDefaultsInAV2Journal() = runBlocking {
        val name = "exercise-name-migration-${newId()}"
        val bike = DemoFixtures.id("Lämmittelypyörä")
        val chestPress = DemoFixtures.id("Rintapunnerruslaite")
        val pulldown = DemoFixtures.id("Ylätalja kuminauhalla")
        val custom = newId()
        val original = mapOf(
            bike to "Lämmittelypyörä",
            chestPress to "Oma rintapunnerrus",
            pulldown to "Ylätalja kuminauhalla",
            custom to "Rintapunnerruslaite"
        )
        createLegacyDatabase(name, "com.emmah.inshape.data.JournalDatabase", 2) { legacy ->
            for ((id, exerciseName) in original) {
                legacy.execSQL(
                    "INSERT INTO Exercise VALUES(?, ?, '', 'Machine', '', 'Gym', 0, 0, '', '', ?, '', 'kg', '[]', '[]', '[]')",
                    arrayOf(id, exerciseName, "equipment-$id")
                )
            }
            legacy.execSQL("INSERT INTO ProgramEnrollment VALUES(1, 'saved-id', 'program', 1, '2026-11-20', 3, 1)")
            legacy.execSQL("INSERT INTO ProgramExerciseLink VALUES('machine_chest_press', ?)", arrayOf(custom))
        }
        val db = Room.databaseBuilder(context, JournalDatabase::class.java, name)
            .addMigrations(
                journalMigration2To3,
                journalMigration3To4,
                journalMigration4To5,
                journalMigration5To6,
                journalMigration6To7
            ).build()
        try {
            val dao = db.journal()
            val exercises = dao.exercises()
            assertEquals(
                original + mapOf(bike to "Kuntopyörä", pulldown to "Alasveto kuminauhalla"),
                exercises.associate { it.id to it.name }
            )
            assertEquals(original.keys.associateWith { "equipment-$it" }, exercises.associate { it.id to it.equipmentId })
            assertEquals(ProgramEnrollment(1, "saved-id", "program", 1, "2026-11-20", 3, 1), dao.programEnrollment())
            assertEquals(emptyList<ProgramDayOverride>(), dao.programDayOverrides())
            assertEquals(custom, dao.programLinks().single().exerciseId)
        } finally {
            db.close()
            context.deleteDatabase(name)
        }
    }

    @Test fun migratesPopulatedVersionFour() = runBlocking {
        val name = "v4-${newId().take(8)}"
        val time = "2026-11-20T08:00:00Z"
        createLegacyDatabase(name, "com.emmah.inshape.data.JournalDatabase", 4) { legacy ->
            legacy.execSQL(
                "INSERT INTO Exercise VALUES('exercise','Leg press','','Machine','','Gym',0,0,'','','equipment','','kg','[]','[]','[]')"
            )
            listOf("legacy-note", "recorded", "active").forEach { id ->
                legacy.execSQL(
                    "INSERT INTO WorkoutEntity(id,title,kind,state,activeKey,journalDate,zoneId,durationSeconds,durationSource," +
                        "timingNeedsReview,timingConfirmed,note,revision,createdAt,modifiedAt) VALUES(?,'Gym','LIVE',?,?," +
                        "'2026-11-20','UTC',1800,'MANUAL',0,0,'Original note',1,?,?)",
                    arrayOf<Any?>(id, if (id == "active") "ACTIVE" else "COMPLETED", 1.takeIf { id == "active" }, time, time)
                )
            }
            listOf("recorded", "active").forEach { id ->
                legacy.execSQL(
                    "INSERT INTO SessionItem(id,workoutId,exerciseId,equipmentId,name,equipmentName,category,basis,setup,position," +
                        "disposition,note,discomfort,mode) " +
                        "VALUES(?,?,'exercise','equipment','Leg press','','Machine','kg','',0,?,'',0,'SETS')",
                    arrayOf("$id-item", id, if (id == "active") "PLANNED" else "DONE")
                )
                legacy.execSQL(
                    "INSERT INTO SessionSet(id,itemId,position,suggestedLoad,suggestedReps,rawLoad,rawReps,load,reps,completedAt) " +
                        "VALUES(?,?,0,'20',12,'20','12',?,?,?)",
                    arrayOf<Any?>(
                        "$id-set",
                        "$id-item",
                        "20".takeIf { id == "recorded" },
                        12.takeIf { id == "recorded" },
                        time.takeIf { id == "recorded" }
                    )
                )
            }
            val catalog = ProgramCatalog.read(context.assets.open("programs/beginner_fi_v1.json").bufferedReader().use { it.readText() })
            val day = catalog.programs.first().sessions.first()
            legacy.execSQL(
                "INSERT INTO ProgramDayOverride VALUES(1,'fixture',?,?)",
                arrayOf(day.id, Json.encodeToString(day))
            )
        }
        val db = Room.databaseBuilder(
            context,
            JournalDatabase::class.java,
            name
        ).addMigrations(journalMigration4To5, journalMigration5To6, journalMigration6To7).build()
        try {
            val dao = db.journal()
            val workouts = dao.workouts()
            assertEquals(false, workouts.first { it.id == "legacy-note" }.timedVisit)
            assertEquals("Original note", workouts.first { it.id == "legacy-note" }.note)
            val sets = dao.sets()
            assertEquals(time, sets.first { it.id == "recorded-set" }.completedAt)
            val active = sets.first { it.id == "active-set" }
            assertEquals("20", active.rawLoad)
            assertEquals(false, active.loadEntered)
            assertEquals(false, active.repsEntered)
            assertEquals("fixture", dao.programDayOverrides().single().programId)
        } finally {
            db.close()
            context.deleteDatabase(name)
        }
    }

    @Test fun removesAssistantTablesFromVersionFiveAndKeepsWorkouts() = runBlocking {
        val name = "v5-${newId()}"
        createLegacyDatabase(name, "com.emmah.inshape.data.JournalDatabase", 5) { legacy ->
            legacy.execSQL("INSERT INTO AssistantDraft VALUES('workout','draft','Review text',NULL)")
            legacy.execSQL("INSERT INTO AssistantReceipt VALUES('receipt','digest','workout','[]')")
            legacy.execSQL("INSERT INTO AssistantMemory VALUES('memory','preference',NULL,'Review note',NULL,NULL,1)")
            legacy.execSQL(
                "INSERT INTO WorkoutEntity(id,title,kind,state,journalDate,zoneId,durationSeconds,durationSource," +
                    "timingNeedsReview,timingConfirmed,note,revision,createdAt,modifiedAt,timedVisit) " +
                    "VALUES('workout','Gym','LIVE','COMPLETED','2026-11-20','UTC',20,'MANUAL'," +
                    "0,0,'Saved workout',1,'2026-11-20T08:00:00Z','2026-11-20T08:00:00Z',1)"
            )
        }
        val db = Room.databaseBuilder(
            context,
            JournalDatabase::class.java,
            name
        ).addMigrations(journalMigration5To6, journalMigration6To7).build()
        try {
            assertEquals("Saved workout", db.journal().workouts().single().note)
            assertEquals(true, db.journal().workouts().single().timedVisit)
            db.openHelper.readableDatabase.query("SELECT name FROM sqlite_master WHERE type = 'table' AND name LIKE 'Assistant%'")
                .use { assertEquals(0, it.count) }
        } finally {
            db.close()
            context.deleteDatabase(name)
        }
    }

    @Test fun installedVersionSixSwitchesArchivedEnrollmentOnlyOnce() = runBlocking {
        val name = "v6-${newId()}"
        val archived = ProgramEnrollment(1, newId(), "tasapainoinen-perusohjelma", 1, "2026-11-20", 3, 1)
        createLegacyDatabase(name, "com.emmah.inshape.data.JournalDatabase", 6) { legacy ->
            legacy.execSQL(
                "INSERT INTO ProgramEnrollment VALUES(1, ?, ?, 1, ?, 3, 1)",
                arrayOf(archived.id, archived.programId, archived.baselineDate)
            )
        }
        val db = Room.databaseBuilder(context, JournalDatabase::class.java, name).addMigrations(journalMigration6To7).build()
        try {
            val migrated = requireNotNull(db.journal().programEnrollment())
            assertEquals("rauhallinen-aloitus", migrated.programId)
            assertEquals(0, migrated.nextDayIndex)
            db.journal().put(archived)
        } finally {
            db.close()
        }
        val reopened = Room.databaseBuilder(context, JournalDatabase::class.java, name).build()
        try {
            assertEquals(archived, reopened.journal().programEnrollment())
        } finally {
            reopened.close()
            context.deleteDatabase(name)
        }
    }

    @Test fun opensARealV1MusicCatalogAndKeepsThePlaylistOrder() = runBlocking {
        verifyMusicMigration(1)
    }

    @Test fun removesPlaylistDraftMetadataAndKeepsSavedPlaylists() = runBlocking {
        verifyMusicMigration(2)
    }

    private suspend fun verifyMusicMigration(version: Int) {
        val name = "music-migration-${newId()}"
        createLegacyDatabase(name, "com.emmah.inshape.feature.music.MusicDatabase", version) { legacy ->
            legacy.execSQL("INSERT INTO MusicSource VALUES(0, 'content://fixture/music')")
            legacy.execSQL(
                "INSERT INTO MusicTrack(id,tree,uri,title,artist,durationMs,available) " +
                    "VALUES('track','content://fixture/music','content://fixture/song','Name','Artist',3000,1)"
            )
            legacy.execSQL("INSERT INTO MusicPlaylist VALUES('playlist', 'Playlist')")
            legacy.execSQL("INSERT INTO MusicMembership VALUES('playlist', 'track', 0)")
            if (version == 2) {
                legacy.execSQL("UPDATE MusicTrack SET energy='calm' WHERE id='track'")
                legacy.execSQL("INSERT INTO PlaylistReceipt VALUES('receipt','digest','playlist')")
                legacy.execSQL("INSERT INTO ListeningEvent VALUES('event','track','workout','2026-11-20T08:00:00Z',10000)")
            }
        }
        val db = Room.databaseBuilder(
            context,
            MusicDatabase::class.java,
            name
        ).addMigrations(musicMigration1To2, musicMigration2To3).build()
        try {
            assertEquals(listOf("track"), db.playlists().trackIds("playlist"))
            assertEquals(3000L, db.music().tracks().single().durationMs)
            assertEquals("calm".takeIf { version == 2 }, db.music().tracks().single().energy)
            db.openHelper.readableDatabase.query(
                "SELECT name FROM sqlite_master WHERE type = 'table' AND name IN ('PlaylistReceipt', 'ListeningEvent')"
            ).use { assertEquals(0, it.count) }
        } finally {
            db.close()
            context.deleteDatabase(name)
        }
    }

    private fun createLegacyDatabase(name: String, schemaDirectory: String, version: Int, populate: (SQLiteDatabase) -> Unit) {
        val schema = File("schemas/$schemaDirectory/$version.json")
        require(schema.isFile) { "Run this test from the app module." }
        val definition = Json.parseToJsonElement(schema.readText()) as JsonObject
        val database = definition.getValue("database") as JsonObject
        val target = context.getDatabasePath(name)
        require(target.parentFile?.let { it.isDirectory || it.mkdirs() } == true)
        SQLiteDatabase.openOrCreateDatabase(target, null).use { db ->
            (database.getValue("entities") as JsonArray).forEach { element ->
                val entity = element as JsonObject
                val table = entity.getValue("tableName").jsonPrimitive.content
                fun statement(field: JsonObject) {
                    db.execSQL(field.getValue("createSql").jsonPrimitive.content.replace("\${TABLE_NAME}", table))
                }
                statement(entity)
                (entity["indices"] as? JsonArray).orEmpty().forEach { statement(it as JsonObject) }
            }
            (database.getValue("setupQueries") as JsonArray).forEach { db.execSQL(it.jsonPrimitive.content) }
            db.version = version
            populate(db)
        }
    }
}
