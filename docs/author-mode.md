# Author mode

A third way to tell a story, beside the single narrator and the cast. Each beat is decided before it is written:
what happens is chosen among ideas grown from what the story has established, then a narrator writes only that.

## The goal

A good beat surprises first and explains itself afterwards. The player wonders what will happen, or how it could
happen, and once it has, they can trace it back: "oh, it must be because of that". The story's state is the canvas,
not the content: it is what a surprise is painted on, never a simulation to step through.

Between two ways to fail:

- **Archetype autopilot.** One narrator, asked for the next beat, writes the most typical next beat. It is also the
  world, every character, the camera, the pacing and the author at once, with one view of everything, so whatever
  nobody decided it fills from habit, and in a second-person story habit says everything is about "you". The
  symptoms are the ones play showed: strangers who fixate on the player, events framed as something "you" saw from
  rooms away, convenient facts invented on the spot, a thread the player cannot decline, the same beat on every retry.
- **Stateful nothingness.** A world stepped by rules alone is consistent and dull: nothing is shaped to surprise.

## One beat, end to end

| Step | Who | Reads | Thinks | Decides |
| --- | --- | --- | --- | --- |
| 1. Read | a model, structured, read ahead while the player reads and types | essentials, every card with its secrets, chronicle and the latest story | no | the situation: where "you" are and what reaches "you" there; everyone who matters, present or implied, with what they want, what they themselves know of "you" and what they are doing; the open threads and how the player treated each; what was set up and has not mattered yet; what is recent; and the developments most stories would bring next |
| 2. Seeds | code | the situation | | four established things to grow the beat from, dormant ones twice as likely as recent ones |
| 3. Imagine | a model per seed, in parallel, structured | the world, the situation, the expected developments, the player's ask, one seed | no | two ideas each: how the world answers the attempt, what happens, the chain it follows from, who acts and why from their own view, what "you" perceive, what stays unexplained |
| 4. Judge | a model, structured | everything step 3 read, and every idea | at the model's lightest effort | for each idea: grounded, in character, leaves "you" free; surprise and hindsight from 1 to 5 |
| 5. Choose | code | the verdicts | | the idea told: drawn among those passing all three checks, weighted by (surprise × hindsight)² |
| 6. Narrate | the story model, streaming | the player's instructions, essentials, cards the plan or latest beats name (secrets removed), 1,500 tokens of latest story, the plan last | as tuned | the prose |

Why each split:

- **Code draws the seeds and the idea.** A model asked what matters most picks the same thing each time; a draw
  makes each telling of the beat grow from somewhere else, so writing a beat again gives another idea that passed,
  not the same idea reworded. The verdicts decide what may be told; chance decides which of that is.
- **Ideas are imagined without reasoning, judged with a little.** Reasoning makes choices safer and is good at
  checking; at a high effort it cost tens of seconds a request, which play could not bear.
- **The situation is read ahead.** It depends on the story alone, never on what the player asks of the beat, so play
  asks for it as soon as a beat is kept, and the beat after the player's turn starts from it: the turn is in the story
  the planners read. A beat written again reuses it too. A story edited since is read again.
- **The expected developments are named, then avoided.** Asking for "creativity" moves style, not events; naming the
  obvious moves gives the author something concrete to steer clear of, and the editor a yardstick for surprise.
- **Every idea carries its cause.** Hindsight is checked against the established story before anything is written,
  and a convenient new fact fails the idea.
- **People act from their own view.** The situation records what each person knows of "you"; ideas must justify
  every actor from their own wants and knowledge; the editor fails an idea that bends the world toward "you".
- **The narrator only tells.** It reads the plan and enough story to carry the voice, not the planners' world, so it
  has nothing to fill in from habit. A secret reaches it only through the plan. What "you" do not perceive is told
  plainly, never as something "you" saw or heard, and never turned toward "you" as something to act on.

A beat written again sends every version the player turned down, and their reason, to the planners. Direction, the
lead (something happens, describe the scene, time passes) and the author's note reach every step.

## Where it lives

| Concern | Place |
| --- | --- |
| Toggle | `Staging.Authored` in `domain/story`; stored as `authored` in `story.style_staging` and in backups |
| Pipeline | `WriteAuthored` in `domain/drafting/author`; `DefaultWriteBeat` hands it every beat of an authored story |
| Prompts | `AuthorPrompts`; payloads in `Payloads.kt`; numbers in `AuthorRules` |
| Draws | `Seeds` and `Choose`, pure, on the `Chance` ensemble mode already uses |
| UI | the settings sheet's staging row gains *Author*; length applies as for the narrator |

Nothing new is stored: the situation is read fresh for every beat, so rewind, undo, edits and retries need nothing.

## Known gaps

- Only the narration's cost is counted in the story's spend: structured requests do not report usage yet.
- Nothing streams while the beat is planned: with the situation read ahead, the author's requests (in parallel) and
  the editor's still come before the first word.
- Offscreen life is read, not kept: what someone was doing off the page is re-read from the story each beat.
