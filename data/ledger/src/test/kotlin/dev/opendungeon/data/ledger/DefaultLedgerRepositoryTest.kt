package dev.opendungeon.data.ledger

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.cash.turbine.test
import dev.opendungeon.core.database.OpenDungeonDatabase
import dev.opendungeon.core.database.play.StoryEntity
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.model.StorageError
import dev.opendungeon.domain.ledger.Audience
import dev.opendungeon.domain.ledger.Certainty
import dev.opendungeon.domain.ledger.Fact
import dev.opendungeon.domain.ledger.FactId
import dev.opendungeon.domain.ledger.How
import dev.opendungeon.domain.ledger.LedgerOp
import dev.opendungeon.domain.ledger.Moment
import dev.opendungeon.domain.ledger.OpId
import dev.opendungeon.domain.ledger.Perception
import dev.opendungeon.domain.ledger.PerceptionId
import dev.opendungeon.domain.ledger.Source
import dev.opendungeon.domain.ledger.StoryTime
import dev.opendungeon.domain.story.BeatId
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.LoreId
import dev.opendungeon.domain.story.StoryId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertEquals
import kotlin.test.assertIs

@RunWith(RobolectricTestRunner::class)
class DefaultLedgerRepositoryTest {

    private val database = Room.inMemoryDatabaseBuilder(
        ApplicationProvider.getApplicationContext<Context>(),
        OpenDungeonDatabase::class.java,
    ).allowMainThreadQueries().build()

    private val repository = DefaultLedgerRepository(database.ledgerDao())

    private val story = StoryId("linden")
    private val dawn = BeatId("dawn")
    private val noon = BeatId("noon")
    private val you = CharacterId("alex")
    private val helga = CharacterId("helga")

    @Before
    fun stories() = runTest {
        for (id in listOf(story.value, "other")) {
            database.storyDao().upsertStory(
                StoryEntity(
                    id = id,
                    title = null,
                    genres = emptyList(),
                    twist = null,
                    tone = null,
                    setting = null,
                    premise = null,
                    limitDesire = "close",
                    limitViolence = "felt",
                    limitNote = null,
                    guide = null,
                    unsentTurn = "",
                    composerKind = null,
                    composerText = null,
                    composerBeatId = null,
                    updatedAt = 0,
                ),
            )
        }
    }

    @After
    fun close() = database.close()

    @Test
    fun `every kind of op reads back exactly as written, in the order written`() = runTest {
        val ops = listOf(
            LedgerOp.Scene(OpId("1"), Source.Scraper(dawn), dawn, StoryTime("Sunday, dawn"), setOf(helga), "12:345"),
            LedgerOp.Scene(OpId("2"), Source.Scraper(noon), noon, null, emptySet()),
            LedgerOp.Establish(OpId("3"), Source.Scraper(dawn), girl),
            LedgerOp.Establish(
                OpId("4"),
                Source.Creation,
                Fact(FactId("fair"), "The fair was Saturday", concerns = setOf(LoreId("square"), LoreId("fair"))),
            ),
            LedgerOp.Perceive(OpId("5"), Source.Scraper(dawn), told),
            LedgerOp.Perceive(
                OpId("6"),
                Source.Assistant,
                Perception(PerceptionId("p2"), girl.id, you, Moment.Start, How.FromTheStart),
            ),
            LedgerOp.Perceive(
                OpId("7"),
                Source.Player,
                Perception(PerceptionId("p3"), girl.id, you, Moment.At(dawn), How.Told(null)),
            ),
            LedgerOp.Amend(OpId("8"), Source.Player, girl.id, "a tall girl", "Body"),
            LedgerOp.Amend(OpId("9"), Source.Player, FactId("fair"), "The fair was Friday", null),
            LedgerOp.Redate(OpId("10"), Source.Player, girl.id, Moment.Start),
            LedgerOp.Redate(OpId("11"), Source.Player, girl.id, Moment.At(noon)),
            LedgerOp.Retract(OpId("12"), Source.Player, FactId("fair")),
            LedgerOp.Unperceive(OpId("13"), Source.Player, PerceptionId("p1")),
            LedgerOp.Confirm(OpId("14"), Source.Player, PerceptionId("p1")),
            LedgerOp.Meet(OpId("15"), Source.Scraper(noon), noon, CharacterId("lina"), "Lina", "the neighbour's niece"),
            LedgerOp.Meet(OpId("16"), Source.Scraper(noon), noon, CharacterId("guard"), null, "a guard"),
            LedgerOp.Dismiss(OpId("17"), Source.Player, OpId("9")),
            LedgerOp.Withdraw(OpId("18"), Source.Player, OpId("12")),
            LedgerOp.Establish(
                OpId("19"),
                Source.Player,
                Fact(FactId("thief"), "Lina is the thief", setOf(CharacterId("lina")), untrue = true),
            ),
            LedgerOp.Pin(OpId("20"), Source.Player, FactId("thief"), helga, pinned = true),
            LedgerOp.Pin(OpId("21"), Source.Player, girl.id, you, pinned = false),
        )

        assertEquals(Outcome.Success(Unit), repository.append(story, ops.take(5)))
        assertEquals(Outcome.Success(Unit), repository.append(story, ops.drop(5)))

        assertEquals(ops, repository.log(story).first())
        assertEquals(emptyList(), repository.log(StoryId("other")).first(), "a log is its story's own")
    }

    @Test
    fun `reading a beat again replaces only what was read of it, and forgetting drops it`() = runTest {
        val player = LedgerOp.Retract(OpId("mine"), Source.Player, girl.id)
        repository.append(story, listOf(scraped(dawn, "a"), scraped(noon, "b"), player))

        repository.log(story).test {
            assertEquals(listOf("a", "b", "mine"), awaitItem().map { it.id.value })

            repository.reread(story, dawn, listOf(scraped(dawn, "a2"), scraped(dawn, "a3")))
            assertEquals(listOf("b", "mine", "a2", "a3"), awaitItem().map { it.id.value })

            repository.forget(story, setOf(dawn, noon))
            assertEquals(listOf("mine"), awaitItem().map { it.id.value }, "the player's ops are never forgotten")
        }
    }

    @Test
    fun `a log replaced whole holds only what replaced it`() = runTest {
        repository.append(story, listOf(scraped(dawn, "a"), scraped(noon, "b")))

        assertEquals(Outcome.Success(Unit), repository.replace(story, listOf(scraped(noon, "b"), scraped(dawn, "c"))))

        assertEquals(listOf("b", "c"), repository.log(story).first().map { it.id.value })
    }

    @Test
    fun `an op written twice fails whole, and nothing of the batch is kept`() = runTest {
        repository.append(story, listOf(scraped(dawn, "a")))

        val result = repository.append(story, listOf(scraped(noon, "b"), scraped(noon, "a")))

        assertIs<StorageError.Failed>(assertIs<Outcome.Failure<StorageError>>(result).error)
        assertEquals(listOf("a"), repository.log(story).first().map { it.id.value })
    }

    @Test
    fun `an op that can no longer be read is skipped, and the rest of the log still reads`() = runTest {
        repository.append(story, listOf(scraped(dawn, "a"), scraped(noon, "b")))
        val sql = database.openHelper.writableDatabase
        sql.execSQL("UPDATE ledger_op SET body = '{\"kind\":\"teleport\"}' WHERE id = 'a'")

        assertEquals(listOf("b"), repository.log(story).first().map { it.id.value })
    }

    @Test
    fun `the log goes with its story`() = runTest {
        repository.append(story, listOf(scraped(dawn, "a")))

        database.openHelper.writableDatabase.execSQL("DELETE FROM story WHERE id = '${story.value}'")

        assertEquals(emptyList(), repository.log(story).first())
    }

    private fun scraped(beat: BeatId, id: String) =
        LedgerOp.Scene(OpId(id), Source.Scraper(beat), beat, StoryTime(id), setOf(helga))

    private val girl = Fact(
        id = FactId("girl"),
        text = "a girl",
        about = setOf(you),
        property = "Body",
        since = Moment.At(dawn),
        replaces = FactId("boy"),
        audience = Audience.Visible,
    )

    private val told = Perception(
        id = PerceptionId("p1"),
        fact = girl.id,
        who = helga,
        at = Moment.At(noon),
        how = How.Told(you),
        certainty = Certainty.Unsure,
    )
}
