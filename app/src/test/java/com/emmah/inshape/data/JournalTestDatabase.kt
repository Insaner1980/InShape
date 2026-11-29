package com.emmah.inshape.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.emmah.inshape.testContext
import java.time.Clock
import java.time.Instant
import java.time.ZoneId

fun createTestDatabase(): JournalDatabase = Room.inMemoryDatabaseBuilder(
    ApplicationProvider.getApplicationContext<Context>(),
    JournalDatabase::class.java
).allowMainThreadQueries().build()

internal fun createTestRepository(db: JournalDatabase): JournalRepository = JournalRepository(
    db,
    Clock.fixed(Instant.parse("2026-11-13T08:42:00Z"), ZoneId.of("Europe/Helsinki")),
    testContext()
)
