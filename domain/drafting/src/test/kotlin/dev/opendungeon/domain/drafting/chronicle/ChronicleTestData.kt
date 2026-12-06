package dev.opendungeon.domain.drafting.chronicle

import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.BeatId
import dev.opendungeon.domain.story.TurnMode

internal fun opening(id: String, text: String = "It begins.") = Beat(BeatId(id), Beat.Kind.Opening, text)

internal fun turn(id: String, text: String = "I wait", mode: TurnMode = TurnMode.Do) =
    Beat(BeatId(id), Beat.Kind.Turn, text, mode)

internal fun narration(id: String, text: String = "Nothing happens.") = Beat(BeatId(id), Beat.Kind.Narration, text)
