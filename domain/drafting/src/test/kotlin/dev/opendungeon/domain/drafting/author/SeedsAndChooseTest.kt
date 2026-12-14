package dev.opendungeon.domain.drafting.author

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SeedsAndChooseTest {

    @Test
    fun `seeds are drawn without repeats, dormant ones twice as likely as recent ones`() {
        val world = situation(
            people = listOf(person("Ada", recent = true)),
            threads = listOf(thread("The torn logbook")),
            planted = listOf(detail("A missing wick", recent = true)),
        )
        // Weights 1, 2, 1: a roll of 1 lands on the dormant thread, then 1 of the remaining 1, 1 on the wick.
        val drawn = Seeds.draw(world, rolls(1, 1), count = 2)

        assertEquals(listOf("The torn logbook", "A missing wick"), drawn.map { it.text.substringBefore(" (") })
    }

    @Test
    fun `a situation with fewer seeds than asked gives every one it has, and none when it has none`() {
        val world = situation(planted = listOf(detail("A missing wick")))

        assertEquals(1, Seeds.draw(world, rolls(0), count = 4).size)
        assertTrue(Seeds.draw(situation(), rolls(), count = 4).isEmpty())
    }

    @Test
    fun `only ideas that pass every check are told, the better ones likelier`() {
        val ideas = listOf(idea("The lamp dies"), idea("A stranger knocks"), idea("The cat brings a gift"))
        val verdicts = listOf(
            verdict(1, surprise = 4, hindsight = 5),
            verdict(2, surprise = 5, hindsight = 5, grounded = false),
            verdict(3, surprise = 2, hindsight = 3),
        )
        // Passing: idea 1 weighs 20 squared, idea 3 weighs 6 squared, so 400 then 36.
        assertEquals("The lamp dies", Choose.of(ideas, verdicts, rolls(399)).happens)
        assertEquals("The cat brings a gift", Choose.of(ideas, verdicts, rolls(400)).happens)
    }

    @Test
    fun `an idea that turns the world toward you, or makes someone act out of character, is never told`() {
        val ideas = listOf(idea("The cat hunts at your door"), idea("The neighbour reads your mail"))
        val verdicts = listOf(
            verdict(1, surprise = 5, hindsight = 5, leavesYouFree = false),
            verdict(2, surprise = 1, hindsight = 1),
        )

        assertEquals("The neighbour reads your mail", Choose.of(ideas, verdicts, rolls(0)).happens)
        val outOfCharacter = listOf(verdict(1, inCharacter = false), verdict(2))
        assertEquals("The neighbour reads your mail", Choose.of(ideas, outOfCharacter, rolls(0)).happens)
    }

    @Test
    fun `with nothing passing, the best grounded idea is told, else the best of all, without a roll`() {
        val ideas = listOf(idea("One"), idea("Two"), idea("Three"))
        val groundedTwo = listOf(
            verdict(1, surprise = 5, hindsight = 5, grounded = false),
            verdict(2, surprise = 2, hindsight = 2, leavesYouFree = false),
            verdict(3, surprise = 1, hindsight = 1, inCharacter = false),
        )
        assertEquals("Two", Choose.of(ideas, groundedTwo, rolls()).happens)

        val noneGrounded = groundedTwo.map { it.copy(grounded = false) }
        assertEquals("One", Choose.of(ideas, noneGrounded, rolls()).happens)
    }

    @Test
    fun `an idea the editor skipped is never told while another passes`() {
        val ideas = listOf(idea("Skipped"), idea("Judged"))

        assertEquals("Judged", Choose.of(ideas, listOf(verdict(2, surprise = 1, hindsight = 1)), rolls(0)).happens)
    }
}
