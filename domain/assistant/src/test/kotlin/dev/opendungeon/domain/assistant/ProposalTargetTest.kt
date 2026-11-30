package dev.opendungeon.domain.assistant

import dev.opendungeon.domain.story.BeatId
import dev.opendungeon.domain.story.Character
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.LoreCard
import dev.opendungeon.domain.story.LoreId
import dev.opendungeon.domain.story.LoreKind
import kotlin.test.Test
import kotlin.test.assertEquals

/** Every change names the part of the story it lands in and the item it touches, the way the panel labels it. */
class ProposalTargetTest {

    private val keeper = Character(CharacterId("c1"), role = "the lighthouse keeper", name = "Ines")
    private val mill = LoreCard(LoreId("m1"), LoreKind.Place, "The mill", "Burned down last winter.")
    private val bell = LoreCard(LoreId("b1"), LoreKind.Thing, "The bell", "Rings at low tide.")

    private fun target(change: Change) = Proposal(ProposalId(1), change).target

    @Test
    fun `people are named, or called by their role when they have no name`() {
        assertEquals(Target(StoryPart.People, "Ines", Target.Action.Add), target(Change.AddPerson(keeper)))
        val unnamed = keeper.copy(name = " ")
        assertEquals(
            Target(StoryPart.People, "the lighthouse keeper", Target.Action.Edit),
            target(Change.EditPerson(unnamed, unnamed.copy(wants = "the sea"))),
        )
    }

    @Test
    fun `places are their own part, other cards are lore`() {
        assertEquals(Target(StoryPart.Places, "The mill", Target.Action.Add), target(Change.AddLore(mill)))
        assertEquals(Target(StoryPart.Lore, "The bell", Target.Action.Remove), target(Change.RemoveLore(bell)))
        assertEquals(
            Target(StoryPart.Places, "The bell", Target.Action.Edit),
            target(Change.EditLore(bell, bell.copy(kind = LoreKind.Place))),
        )
    }

    @Test
    fun `beats are edited without an item name`() {
        assertEquals(
            Target(StoryPart.Beats, null, Target.Action.Edit),
            target(Change.RewriteBeat(BeatId("b1"), "Before.", "After.")),
        )
    }
}
