package com.emmah.inshape.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

@Immutable
data class InShapeColors(
    val isDark: Boolean,
    val background: Color,
    val surface: Color,
    val surfaceStrong: Color,
    val divider: Color,
    val outline: Color,
    val text: Color,
    val textSecondary: Color,
    val textTertiary: Color,
    val ink: Color,
    val onInk: Color,
    val currentSet: Color,
    val onCurrentSet: Color,
    val error: Color,
    val scrim: Color,
    val fieldBorder: Color,
    val markRing: Color,
    val currentSetText: Color = currentSet
)

val LightColors = InShapeColors(
    false, Color(0xFFF6F4EF), Color(0xFFFFFFFF), Color(0xFFEFEDE7),
    Color(0xFFE3DFD7), Color(0xFF171614), Color(0xFF171614),
    Color(0xFF625F58), Color(0xFF6A6760), Color(0xFF171614),
    Color(0xFFFFFFFF), Color(0xFFE6372D), Color(0xFFFFFFFF), Color(0xFFB3261E), Color(0x520B0B0B),
    fieldBorder = Color(0xFF878078), markRing = Color(0xFF878078), currentSetText = Color(0xFFB02C25)
)
val DarkColors = InShapeColors(
    true, Color(0xFF151412), Color(0xFF242321), Color(0xFF2B2A27),
    Color(0xFF42403C), Color(0xFFF3F0E9), Color(0xFFF3F0E9),
    Color(0xFFBEBAB2), Color(0xFFA49F97), Color(0xFFF3F0E9),
    Color(0xFF151412), Color(0xFFFF7064), Color(0xFF151412), Color(0xFFF2B8B5), Color(0x99000000),
    fieldBorder = Color(0xFF88837B), markRing = Color(0xFF88837B)
)
