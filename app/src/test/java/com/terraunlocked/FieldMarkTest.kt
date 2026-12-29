package com.terraunlocked

import org.junit.Assert.assertEquals
import org.junit.Test

class FieldMarkTest {
    @Test fun marksOfEarlierVersionsKeepAMeaning() {
        assertEquals(FieldMark.VISITED, FieldMark.of("⚑", "CHECKPOINT"))
        assertEquals(FieldMark.VISITED, FieldMark.of("◆", "CHECKPOINT"))
        assertEquals(FieldMark.NOTE, FieldMark.of("◆", "MEMORY"))
        assertEquals(FieldMark.PHOTO, FieldMark.of("▣", "PHOTO"))
        assertEquals(FieldMark.VOICE, FieldMark.of("●", "VOICE"))
        assertEquals(FieldMark.VIDEO, FieldMark.of("▶", "VIDEO"))
        assertEquals(FieldMark.WORTH, FieldMark.of("★", "POI"))
        for (old in listOf("◆", "▲", "⌖", "", "anything")) assertEquals(FieldMark.PLACE, FieldMark.of(old, "POI"))
    }

    @Test fun chosenSignSurvivesSaving() {
        assertEquals(6, FieldMark.choices.size)
        assertEquals(6, FieldMark.choices.map { it.icon }.toSet().size)
        for (mark in FieldMark.choices) for (kind in listOf("POI", "PHOTO", "MEMORY")) assertEquals(mark, FieldMark.of(mark.icon, kind))
    }
}
