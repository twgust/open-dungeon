# Ensemble mode: implementation plan

A second way to write a story beside the single narrator, chosen per story. After the player's turn, the AI turn is
up to four short slots, each its own streamed request and its own beat, revealed one after another: a character
says one line, a character does one thing, or the narrator says how the attempts turned out. Code decides who
moves, in what order, and how each attempt goes; the models only write.

It answers the complaints it was made for:

| Complaint | Answer |
| --- | --- |
| Characters know what the author knows | Each character's request holds only the beats that character perceived, and only its own card's private lines |
| Nothing happens unless the player forces it | Every turn holds at least one character Do: an attempt at something the character wants that changes the scene; code rolls how it goes, and sometimes rolls an interruption |
| Characters ask instead of acting; escalation calms at once | A Do is an act on the world or a person, never a pose or waiting; the prompt carries the character's latest state on, and the dice, not the model, decide whether it works |
| Repetitive tics | A character's own recent actions are in its request, marked as already done; slots are short, so a tic has no room to idle in |
| Purple prose, smells, metaphors | Slots are one line or one or two plain sentences; the outcome narrator reports physical results only |

What it is not: no stored character state, meters or goals to satisfy. The only things code keeps are who was in
the scene for each beat (which is what knowledge is) and the dice it rolled.

## 1. Where it lives

| Concern | Place |
| --- | --- |
| Toggle | `StoryStyle.staging: Staging { Narrator, Ensemble }` in `domain/story`; persisted with the style |
| What an ensemble beat is | `Beat.cue: Cue?` in `domain/story` (see §4) |
| Who is in the scene for the next turn | `Unsent.scene: Set<CharacterId>?` (the player's override), else carried from the latest cue, else seeded (§3) |
| Turn scheduling and dice | `PlanTurn` use case, `dev.opendungeon.domain.drafting.ensemble` (pure, takes a `Random`) |
| Who perceived what | `Perceived` (pure) in the same package |
| Slot prompts and writing | `WriteMove` in the same package; `DefaultWriteBeat` hands a cue'd ask to it, so `WriteBeat` stays the one contract play calls |
| Running the turn slot by slot | `DefaultPlaySession` (the play interactor): sequencing, keeping each slot, stop, failure, undo. Rules stay in `PlanTurn`/`WriteMove`; the ViewModel is untouched beyond new intents |
| Storage | Room v14: `story_beat.cue` (JSON column), `story.style_staging`, `story.unsent_scene`; backup and sync bodies gain the same optional fields |
| UI | Settings sheet gets a two-way choice; the turn box at rest gets the scene row in ensemble mode; the page labels a line's speaker |

## 2. One turn, end to end

1. The player sends a turn, or presses forward with none.
   - In ensemble mode a sent **Do** is kept as a beat and does **not** start the AI turn: the field stays open and
     switches to **Say**, so the player can add a line as its own message. Send on the empty Say field reads
     Continue and starts the AI turn. A sent Say, Think or Story starts the AI turn at once. Forward always does.
   - The player's beats get a cue: `Cue(by = Player, act = Do|Say|Think|Story, scene = roster)`.
2. `PlanTurn(story, lead, random)` returns the slots: a list of `Cue`s with dice already rolled (§5).
3. The session writes slot 1: `WriteBeat(story, BeatAsk.Next(guide, lead, cue = slot), model)`. It streams into a
   new beat at the page's end.
4. When it completes, the beat is kept (saved, one undo step) and slot 2 starts on the story as it now stands, so it
   sees slot 1. A minimum gap of 600 ms from slot start to next slot start keeps the reveal readable when a model
   answers instantly; no other delay is added.
5. After the last slot the turn is over: forward, retry, versions and rewind work on the last beat as today.

The direction (guide) for the next beat is used by every slot of the turn, then cleared, as today. The author's
note goes into every slot. The narrator's ways on (hold forward): Something happens puts an Outcome first with a
forced interruption, then characters react; Describe scene and Time passes are one narrator slot alone.

## 3. Who is in the scene

The roster is the cast members (never the player's character, who is always there) who act and perceive this turn.

- **Carried**: the `scene` of the latest beat that has a cue.
- **Seeded** when no beat has a cue yet (a story switched to ensemble, or begun in it): cast members whose triggers
  (or first name, as story cards do) appear in the last four beats, at most three of them, most recently named first.
- **The player's override**: in ensemble mode the turn box at rest shows one row of the cast's names: present in ink,
  absent faded. Tapping a name moves them in or out. The override is `Unsent.scene` and is cleared once a turn uses it,
  since the turn's beats then record it. Rewind and undo bring back the roster the remaining beats recorded.
- A character brought in later knows nothing from before they arrived, by construction (§6).

No model is asked who is present: presence is never guessed from prose, which models do badly.

## 4. Persisted shapes

```kotlin
/** What an ensemble beat is: whose it is, what kind of act, who was there to perceive it, and the dice. */
data class Cue(val by: Actor, val act: Act, val scene: Set<CharacterId>, val rolls: List<Roll> = emptyList())

sealed interface Actor { data object Narrator; data object Player; data class Person(val id: CharacterId) }

enum class Act { Say, Do, Think, Story, Outcome }  // Think and Story only for the player

/** How one attempt went, as code rolled it, for an Outcome; Interruption has no actor. */
data class Roll(val by: Actor?, val result: Result) { enum class Result { Success, Partial, Failure, Interruption } }
```

- A slot beat is `Beat.Kind.Narration` (so retry, versions and cost work unchanged); a player beat stays `Kind.Turn`.
- The cue belongs to the beat, not to a version: retries keep it (same actor, act, scene and rolls) and edits keep
  it (the player rewords what Skippa said; Skippa still said it).
- A Say slot's text is the spoken words only, in quotes. Do and Outcome are prose.
- `ActionText.of` renders a Say slot as `Skippa says, "…"` so the single narrator reads an ensemble stretch
  naturally if the player switches back.

## 5. Scheduling and dice (`PlanTurn`)

Inputs: the roster, the beats since the last Outcome (attempts still unresolved), the previous AI turn's slot pattern,
the lead, and a `Random` (injected; tests pass a seeded one).

1. **Unresolved attempts** are the Do beats (player's and characters') after the latest Outcome. If any exist, the turn
   **opens with an Outcome** that resolves them.
2. **Character slots**: a pool of a Say and a Do for each roster member. At least one Do is always drawn (when there is
   anyone), every member gets at least one slot while room allows, and the rest is drawn at random. Total slots,
   Outcome included, is 3 or 4 at random, never more than the pool allows; with nobody present the turn is one Outcome.
3. **Order** is shuffled. A character's Say and Do may come in either order.
4. **Closing Outcome**: when the turn did not open with one and holds a character Do, it ends on an Outcome half the
   time (resolving those Dos now); otherwise they are resolved by the next turn's opening Outcome.
5. **Variety**: if the drawn pattern (actor and act, in order) equals the previous turn's, it is drawn again once.
6. **Dice** for each attempt an Outcome resolves: Success 40%, Partial 35%, Failure 25%. Each Outcome also rolls an
   **Interruption** at 15% (forced for Something happens, and for an Outcome with nothing to resolve). Rolls are stored
   on the Outcome's cue, so a retry rewrites the prose of the same result: retrying does not re-roll the dice.

The numbers are named constants in one place, to tune after play.

## 6. Knowledge (`Perceived`)

A beat is perceived by:

| Beat | Perceived by |
| --- | --- |
| Cue'd beat, act Think | nobody but the player's character |
| Any other cue'd beat | its `scene`, plus its actor |
| Uncued beat (opening, single-narrator beats, older turns) | everyone, except a Think turn, which is nobody's |

A character's slot sees, oldest first, only beats it perceived, back from the newest as whole beats while they fit
its history budget. A character never sees another person's card beyond what anyone can see of them: name, role and
looks. It sees its own whole card, secret included. The narrator's Outcome sees every beat but the player's thoughts.

## 7. Slot prompts (`WriteMove`)

Ensemble mode has its own complete set of prompts, narrator included, in its own `EnsemblePrompts` object: nothing
is shared with the single narrator's `AssembleContext`, its pacing line, its lead lines or its default instructions.
It also renders the story for its slots with its own `EnsembleText`, not the single narrator's `ActionText`, so either
can change without touching the other. Only the mechanical helpers are shared: token counting, the stream cut, the
trigger match.

Short prompts; no reasoning; a hard length per slot, ended as it streams by the existing `BeatEnd` cut,
and a token cap only where reasoning is off (a cap would be spent on reasoning otherwise).

| Slot | Words, cut at | Tokens (reasoning off) |
| --- | --- | --- |
| Say | 4 to 30 | 90 |
| Do | 8 to 40 | 110 |
| Outcome | 20 to 70 | 170 |

Tuning: the story model's tuning, with reasoning `Off` where the model allows it, else the lowest effort it lists.

**Character system prompt** (Say and Do share it, then one act-specific line):

> You are {Name} in a story told one short move at a time. You know only what is written here: what you saw, heard
> and were told. Anything you were not there for, you do not know. You understand the situation only as {Name} would,
> at {Name}'s age and nature, and you act on that understanding, mistakes included. Feelings carry on from the last
> moment you were in; nothing calms down unless something calmed it. Plain words. No smells, no metaphors, no
> weather.

- Say: *Write only what {Name} says aloud next: one line, in quotes, under 30 words. No narration, no actions.*
- Do: *Write only what {Name} does next, in one or two sentences, present tense, starting with "{Name}". It is an
  attempt to get something {Name} wants right now, and it changes the scene: {Name} moves, takes, opens, blocks, hits,
  leaves, calls out. Not a look, a pose, a feeling or waiting. Write the attempt, not whether it works. Do something
  different from what {Name} did lately.*

**Character user message**: their card; the others present (name, role, looks); the plot essentials and limits;
lore cards whose triggers appear in what they perceived; `What {Name} saw and heard, oldest first:` (the perceived
beats, rendered by `EnsembleText` with every speaker named); the author's note and the direction; then *{Name}'s
next line:* or *What {Name} does now:*.

**Outcome system prompt**:

> You narrate only what happens as a result of what was just attempted, in one to three plain sentences. The dice
> already decided each result; write it exactly so. Physical results only: who ends up where, what breaks, opens,
> falls or is caught. Nobody speaks. Do not decide what "you" do or feel. Nothing undoes itself. No smells, no
> metaphors, no weather.

**Outcome user message**: the essentials and limits; triggered lore; the story so far (everything but thoughts);
the author's note and direction; then `How it went:` one line per roll, e.g. *Skippa yanks your pant leg down:
partly. It works, but at a cost or not all the way.*; and with an interruption: *Then something from outside breaks
in: an arrival, a noise, an accident, grown out of what the story has set up.*

The story's own AI instructions stay the single narrator's: they are written for whole beats and would fight the
slot lengths.

## 8. Streaming, stop and cancel

- Each slot is a `Run` like today's; its preview streams into a new beat at the page's end. The status line reads
  Writing as today.
- **Stop** keeps what the current slot wrote so far (as today) and **drops the rest of the turn**. Forward starts a
  fresh turn, whose opening Outcome resolves any Do left unresolved.
- **Leaving** while a slot writes asks first, as today; leaving drops the slot and the rest of the turn. Slots
  already kept stay.

## 9. Rewind, undo, retry, edit

- Every slot is kept as its own change: undo and rewind take back **one slot at a time**, and redo brings it back.
- Retry (and the version arrows) rewrite the **last slot** with its cue unchanged, so a retried Outcome keeps its roll.
- Editing a slot keeps its cue. Deleting it removes it and its knowledge with it.

## 10. Errors partway through a turn

Slots before the failure are kept. The failure shows as today, and **Try again continues the turn**: it rewrites the
failed slot and then the slots after it, from the plan held in the session. Putting the failure away drops the rest
of the plan. A plan is never stored: if the app dies mid-turn, the kept slots stand and forward starts a new turn.

## 11. UI

- **Settings sheet**: one more two-way choice, *Narrator* / *Cast*, beside length and context. Length does not apply
  in Cast mode and is hidden there.
- **Scene row** (Cast mode only): at rest, above the acts, the cast's names in one scrolling row, present in ink and
  absent faded; a tap moves one in or out. No caption.
- **Speaker**: a Say slot shows the speaker's name in small capitals before the quoted line. Do and Outcome need none:
  a Do starts with the name, and an Outcome is the narrator's prose.

## 12. Tests

- `PlanTurn`: seeded randomness; at least one Do; at most one Do and one Say per character; 3 to 4 slots; opening
  Outcome exactly when attempts are unresolved; variety redraw; rolls recorded; nobody present.
- `Perceived`: absent characters miss beats; thoughts are nobody's; uncued beats are everyone's; actor perceives own.
- `WriteMove`: prompt goldens for Say, Do and Outcome on Skippa; secret only in its owner's request; reasoning off and
  caps; cut at the window.
- Play session: a Do keeps the field open as Say; a turn writes its slots in order, each kept and undoable alone;
  stop drops the rest; failure then try again continues; rewind brings back the recorded roster.
- Storage and backup: cue, staging and scene survive a round trip; migration 13 → 14.
