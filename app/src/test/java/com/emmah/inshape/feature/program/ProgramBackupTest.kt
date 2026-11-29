package com.emmah.inshape.feature.program

import com.emmah.inshape.data.Exercise
import com.emmah.inshape.data.JournalSnapshot
import com.emmah.inshape.data.ProgramDayOverride
import com.emmah.inshape.data.ProgramEnrollment
import com.emmah.inshape.data.ProgramExerciseLink
import com.emmah.inshape.data.SessionItem
import com.emmah.inshape.data.SessionSet
import com.emmah.inshape.data.WorkoutEntity
import com.emmah.inshape.data.newId
import com.emmah.inshape.transfer.BackupArchive
import com.emmah.inshape.transfer.BackupEntry
import com.emmah.inshape.transfer.BackupManifest
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class ProgramBackupTest {
    @Test fun acceptsARealVersionOneArchiveWithNoProgramData() {
        readLegacyArchive(1)
    }

    @Test fun acceptsVersionTwoArchiveWithOriginalProgramCounts() {
        readLegacyArchive(2)
    }

    @Test fun acceptsVersionThreeArchiveWithProgramDayCounts() {
        readLegacyArchive(3)
    }

    @Test fun restoresVersionFourWithRetiredMemoryRecords() {
        readLegacyArchive(4)
    }

    private fun readLegacyArchive(version: Int) {
        val exerciseId = newId()
        val equipmentId = newId()
        val links = if (version >= 2) ""","programLinks":[{"catalogExerciseId":"leg_press","exerciseId":"$exerciseId"}]""" else ""
        val memories = if (version == 4) {
            ""","assistantMemories":[{"id":"${newId()}","kind":"reminder","exerciseId":"$exerciseId","text":"Seat 4","revision":1}]"""
        } else {
            ""
        }
        val payload = mapOf(
            "journal.json" to
                """{"workouts":[],"items":[],"sets":[],"checkIns":[],"observations":[],""" +
                """"drafts":[],"healthStates":[],"pendingDeletions":[]$links$memories}""",
            "library.json" to
                """{"exercises":[{"id":"$exerciseId","name":"Original","equipmentId":"$equipmentId"}],""" +
                """"photos":[],"routines":[],"routineItems":[]}""",
            "preferences.json" to "{}"
        ).mapValues { it.value.encodeToByteArray() }
        val counts = mapOf(
            "workouts" to 0, "items" to 0, "sets" to 0, "checkIns" to 0,
            "observations" to 0, "drafts" to 0, "healthStates" to 0, "pendingDeletions" to 0,
            "exercises" to 1, "photos" to 0, "routines" to 0, "routineItems" to 0
        )
        val versionCounts = counts +
            if (version >=
                2
            ) {
                mapOf("programEnrollment" to 0, "programLinks" to 1, "assistantMemories" to (if (version == 4) 1 else 0))
            } else {
                emptyMap()
            }
        val manifestCounts = versionCounts + if (version >= 3) mapOf("programDayOverrides" to 0) else emptyMap()
        val entries = payload.mapValues { (_, bytes) ->
            val sha = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
            BackupEntry(bytes.size.toLong(), sha)
        }
        val manifest = BackupManifest(version, "2026-11-20T12:00:00Z", "1.0", manifestCounts, entries)
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            val manifestAndPayload = mapOf("manifest.json" to Json.encodeToString(manifest).encodeToByteArray()) + payload
            manifestAndPayload.forEach { (name, content) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(content)
                zip.closeEntry()
            }
        }
        val storage = Files.createTempDirectory("inshape-v1-backup-test").toFile()
        try {
            val restored = BackupArchive.read(bytes.toByteArray().inputStream(), storage) {}
            assertEquals(version, restored.manifest.formatVersion)
            assertEquals(emptyList<ProgramDayOverride>(), restored.data.programDayOverrides)
            val expectedLinks = if (version >= 2) listOf(ProgramExerciseLink("leg_press", exerciseId)) else emptyList()
            assertEquals(expectedLinks, restored.data.programLinks)
            assertEquals(equipmentId, restored.data.exercises.single().equipmentId)
            assertNull(restored.data.programEnrollment)
        } finally {
            storage.deleteRecursively()
        }
    }

    @Test fun roundTripsCustomDayWithMachineLinks() {
        val exercise = Exercise(name = "Personal machine")
        val time = "2026-11-20T12:00:00Z"
        val active = WorkoutEntity(journalDate = "2026-11-20", zoneId = "UTC", createdAt = time, modifiedAt = time)
        val timed = active.copy(id = newId(), state = "COMPLETED", activeKey = null, durationSeconds = 20, timedVisit = true)
        val item = SessionItem(
            workoutId = active.id,
            exerciseId = exercise.id,
            equipmentId = exercise.equipmentId,
            name = exercise.name,
            category = exercise.category,
            basis = exercise.basis
        )
        val set = SessionSet(itemId = item.id, rawReps = "10", repsEntered = true, rawLoad = "20", suggestedLoad = "20")
        val original = JournalSnapshot(
            exercises = listOf(exercise),
            workouts = listOf(active, timed),
            items = listOf(item),
            sets = listOf(set),
            programEnrollment = ProgramEnrollment(programId = "rauhallinen-aloitus", catalogVersion = 1, baselineDate = "2026-11-20"),
            programLinks = listOf(ProgramExerciseLink("leg_press", exercise.id)),
            programDayOverrides = listOf(customDay(exercise))
        )
        val storage = Files.createTempDirectory("inshape-backup-test").toFile()
        try {
            val bytes = ByteArrayOutputStream()
            BackupArchive.write(original, { error("No fixture photos") }, bytes, "2026-11-20T12:00:00Z", "test")
            val restored = BackupArchive.read(bytes.toByteArray().inputStream(), storage) {}
            assertEquals(5, restored.manifest.formatVersion)
            assertNull(restored.manifest.counts["assistantMemories"])
            assertEquals(1, restored.manifest.counts["programDayOverrides"])
            assertEquals(original.programDayOverrides, restored.data.programDayOverrides)
            assertEquals(original.programEnrollment, restored.data.programEnrollment)
            assertEquals(original.programLinks, restored.data.programLinks)
            assertEquals(set, restored.data.active?.items?.single()?.sets?.single())
            assertEquals(true, restored.data.history.single().qualifiesForAttendance)
        } finally {
            storage.deleteRecursively()
        }
    }

    @Test fun rejectsBrokenPersonalDays() {
        val exercise = Exercise(name = "Personal machine")
        val original = customDay(exercise)
        val day = original.day
        val slot = day.exercises.single()
        val invalidDays = listOf(
            listOf(original, original),
            listOf(original.copy(day = day.copy(exercises = emptyList()))),
            listOf(original.copy(day = day.copy(exercises = listOf(slot, slot)))),
            listOf(original.copy(day = day.copy(exercises = listOf(slot.copy(target = ProgramReps(8, 7, false)))))),
            listOf(original.copy(day = day.copy(miniExerciseIds = listOf("missing")))),
            listOf(customDay(Exercise(name = "Missing exercise")))
        )
        invalidDays.forEach { days ->
            val snapshot = JournalSnapshot(exercises = listOf(exercise), programDayOverrides = days)
            assertThrows(IllegalArgumentException::class.java) {
                BackupArchive.write(snapshot, { error("No photos") }, ByteArrayOutputStream(), "2026-11-20T12:00:00Z", "test")
            }
        }
    }

    private fun customDay(exercise: Exercise): ProgramDayOverride {
        val key = "local_${exercise.id}"
        val slot = ProgramSlot(key, exercise.name, "", 2, ProgramReps(8, 12, false), 60, false, false, emptyList(), "")
        return ProgramDayOverride(1, "rauhallinen-aloitus", "A", ProgramDay("A", "A", listOf(key), listOf(slot)))
    }
}
