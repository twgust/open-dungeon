package dev.opendungeon.tools.continuity.beats

import dev.opendungeon.domain.drafting.CheckLine
import dev.opendungeon.domain.drafting.Cue
import dev.opendungeon.domain.drafting.DraftingModel
import dev.opendungeon.domain.drafting.LineCheck

/** [check], keeping each line it read and what it found among [calls], so a reader sees why a line was written again. */
internal class RecordedCheck(private val check: CheckLine, private val calls: MutableList<BeatCall>) : CheckLine {
    override suspend fun invoke(cue: Cue, line: String, model: DraftingModel): LineCheck {
        val found = check(cue, line, model)
        val name = cue.perspective.self.name ?: cue.perspective.self.role ?: "someone"
        val answer = when (found) {
            LineCheck.Fine -> "fine"
            is LineCheck.Overreaches -> found.claims.joinToString("\n") { "- \"${it.quote}\": ${it.about}" }
        }
        calls += BeatCall("check of $name", line, answer, costUsd = null)
        return found
    }
}
