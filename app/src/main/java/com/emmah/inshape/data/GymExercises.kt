package com.emmah.inshape.data

import java.util.UUID

private fun gymExercise(name: String, equipment: String = name, timed: Boolean = false) = Exercise(
    id = UUID.nameUUIDFromBytes("inshape:exercise:$name".encodeToByteArray()).toString(),
    name = name,
    equipmentId = UUID.nameUUIDFromBytes("inshape:equipment:$equipment".encodeToByteArray()).toString(),
    equipmentName = equipment,
    category = if (timed) "Warm-up" else "Machine",
    basis = if (timed) "duration" else "kg"
)

internal val gymExercises = listOf(
    gymExercise("Juoksumatto", timed = true),
    gymExercise("Crosstrainer", timed = true),
    gymExercise("Dippipunnerruslaite"),
    gymExercise("Vartalon kiertolaite"),
    gymExercise("Reiden lähennys", "Reiden lähennys ja loitonnus"),
    gymExercise("Reiden loitonnus", "Reiden lähennys ja loitonnus"),
    gymExercise("Pystypunnerrus laitteessa", "Pystypunnerruslaite"),
    gymExercise("Alataljasoutu", "Alataljalaite"),
    gymExercise("Rintaprässi"),
    gymExercise("Rintaprässi 2")
)
