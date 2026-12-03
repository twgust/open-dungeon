package dev.opendungeon.core.database

import androidx.room.DeleteColumn
import androidx.room.migration.AutoMigrationSpec

/**
 * Version 12: the creation wizard's choices go, now that version 11 read them into each story's and draft's plot
 * essentials: the genres, twist, tone, setting and premise, a draft's step and opening, and whether a draft's cast
 * member was offered or written and is in the story.
 */
@DeleteColumn.Entries(
    DeleteColumn(tableName = "story", columnName = "genres"),
    DeleteColumn(tableName = "story", columnName = "twist_text"),
    DeleteColumn(tableName = "story", columnName = "twist_own"),
    DeleteColumn(tableName = "story", columnName = "tone_text"),
    DeleteColumn(tableName = "story", columnName = "tone_own"),
    DeleteColumn(tableName = "story", columnName = "setting_text"),
    DeleteColumn(tableName = "story", columnName = "setting_own"),
    DeleteColumn(tableName = "story", columnName = "premise_text"),
    DeleteColumn(tableName = "story", columnName = "premise_own"),
    DeleteColumn(tableName = "story_draft", columnName = "step"),
    DeleteColumn(tableName = "story_draft", columnName = "genres"),
    DeleteColumn(tableName = "story_draft", columnName = "twist_text"),
    DeleteColumn(tableName = "story_draft", columnName = "twist_own"),
    DeleteColumn(tableName = "story_draft", columnName = "tone_text"),
    DeleteColumn(tableName = "story_draft", columnName = "tone_own"),
    DeleteColumn(tableName = "story_draft", columnName = "setting_text"),
    DeleteColumn(tableName = "story_draft", columnName = "setting_own"),
    DeleteColumn(tableName = "story_draft", columnName = "premise_text"),
    DeleteColumn(tableName = "story_draft", columnName = "premise_own"),
    DeleteColumn(tableName = "story_draft", columnName = "opening"),
    DeleteColumn(tableName = "draft_character", columnName = "origin"),
    DeleteColumn(tableName = "draft_character", columnName = "in_story"),
)
internal class WizardMigration : AutoMigrationSpec
