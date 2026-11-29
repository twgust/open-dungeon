# Continuity harness

A command-line tool that measures how well a context policy keeps a long story straight. It is the
first step of the context engine: every later choice (how many verbatim turns, which summaries,
what retrieval) gets compared on its numbers rather than on feel. It never ships in the app.

It measures three failures:

- **Recall.** Does the model still know a fact from many turns back? Grouped by how far back the
  fact is.
- **Leaks.** Does a character know something they never saw or heard? The research behind the
  knowledge ledger says models are bad at deciding this themselves (FANToM, TimeChara), so the
  harness checks it directly.
- **Contradictions.** Does the story contradict itself, such as a dead man walking in or the key in
  the wrong hands?

It also measures the opposite of leaking. **Character recall** shows whether a character still
knows what they *should* know. A policy that hides too much makes characters amnesiac.

## Running it

The harness uses your own OpenRouter key, read from the environment. Nothing is stored and nothing
is committed.

```sh
export OPENROUTER_API_KEY=sk-or-v1-…

# Structure only, no key needed.
./gradlew -q :tools:continuity:run --args="check saltmere"

# Have the judge confirm that every fact really is stated in its turn.
./gradlew -q :tools:continuity:run --args="check saltmere --verify"

# Compare the default policies: none, full, chars:12000, recent:3, recent:6, perceived/full.
./gradlew -q :tools:continuity:run --args="run saltmere"

# Labelled against hidden knowledge, thoughts kept or not, and a short window with dated facts.
./gradlew -q :tools:continuity:run --args="run linden --policy tagged/full --policy perceived-raw/full \
  --policy perceived/full+common --policy recent:3+dated"

# Pick the policies, the model and the judge.
./gradlew -q :tools:continuity:run --args="run saltmere --policy recent:2 --policy recent:3 \
  --policy recent:5 --model z-ai/glm-5.3-flash --judge-model deepseek/deepseek-v4.1-flash --samples 5"

# Judge an earlier run's answers again with another judge. Nothing is asked of the model under test.
./gradlew -q :tools:continuity:run --args="rejudge saltmere build/continuity/saltmere-20261128-132714 \
  --judge-model anthropic/claude-sonnet-5.5"

# Narrate in-story beats in voices: the narrator leaves each line to the person who says it.
./gradlew -q :tools:continuity:run --args="run linden --policy full --policy full!voices \
  --policy perceived/full+common+dated --policy perceived/full+common+dated!voices"

# Write each in-story probe the way play writes the next beat, voiced and narrated whole, and read
# every beat part by part. This runs the app's own beat writer, not a policy.
./gradlew -q :tools:continuity:run --args="beats linden --samples 2"

# Stretch the scenario to 300 turns, then run the long version.
./gradlew -q :tools:continuity:run --args="pad saltmere --turns 300"
./gradlew -q :tools:continuity:run --args="run build/continuity/saltmere-300.json"
```

On Windows, run the same commands from the repository folder in PowerShell. Set the key with
`$env:` and call the wrapper as `.\gradlew.bat`. The key lasts only for that window.

```powershell
cd C:\path\to\open-dungeon
$env:OPENROUTER_API_KEY = "sk-or-v1-…"
.\gradlew.bat -q :tools:continuity:run --args="check saltmere"
.\gradlew.bat -q :tools:continuity:run --args="run saltmere"
```

Everything inside `--args="…"` goes to the harness, so `run saltmere` on its own is not a command.
The harness needs JDK 21, like the rest of the build.

`--key-file <path>` reads the key from a file instead. Paths are relative to the repository root.
Reports go to `build/continuity/<scenario>-<time>/`: `report.md` to read, `report.json` with every
number, and `samples.json` with every answer and verdict.

### Models and cost

The default model is `deepseek/deepseek-v4.1-flash`, which is cheap but competent. Prices checked on
OpenRouter's live catalog on 2026-11-27: $0.051 in and $0.567 out per million tokens, with structured
outputs and reasoning that can be turned off. The GLM alternative is `z-ai/glm-5.3-flash`, at $0.15
and $0.50, with reasoning that cannot be turned off. Every id is looked up in the live catalog
before anything is spent, and a retired id fails with nearby suggestions.

`--reasoning least` (the default) turns reasoning off where the model allows it, and otherwise uses
the lowest effort. The judge always runs at temperature 0 with the least reasoning.

A default run on the bundled scenario makes 22 probes × 5 policies × 3 samples = 330 answers plus
330 judge calls. On DeepSeek V4.1 Flash that is a few cents.

## How it works

```
scenario ──► policy session ──► probe prompt ──► model under test ──► judge ──► report
            (turn by turn)     (setup + context    (TextGenerator)    (Structured-
                                + the ask)                             Generator)
```

- **Scenario** (`scenario/`). A scripted story in JSON. It holds every turn, who besides the
  protagonist perceived each passage, the facts each turn establishes (with `supersededBy` when a
  fact stops holding), and the probes. `ScenarioCheck` rejects a broken scenario before any model
  sees it.
- **Policy** (`context/`). A `ContextPolicy` gets the story one turn at a time and says what a
  reader is given at any point. This interface is what the context engine will implement. The
  baselines are a transcript window (`full`, `recent:N`, or `chars:N`, which is how the app chooses
  today), an optional projection before it and optional knowledge layers after it, as in
  `perceived/recent:3+common+dated`. The projections decide how much of the transcript a character
  reader gets:
  - `perceived/`: only the passages they perceived, and the player's line as said aloud, without
    the protagonist's thoughts. It is the leak-free reference the knowledge ledger should reach.
  - `perceived-raw/`: the same, but the player's line exactly as typed, thoughts and all. It is what
    perceived-only context does when nothing splits a turn into said and thought.
  - `tagged/`: everything, each part marked with who perceived it and each thought marked as heard
    by no one, and the character told to use only their own parts. It tests whether labelling
    knowledge is enough, or whether it has to be hidden.

  The layers add a block of facts before the transcript, built from the scenario's own record of who
  knows what. They stand in for a knowledge ledger with perfect extraction, so they measure the best
  such a ledger can do:
  - `+common`: public facts, for everyone, whether or not they were in the scene.
  - `+ledger`: what the reader holds true now, undated, the way a state card reads. A character who
    missed a change still holds the old fact.
  - `+dated`: everything the reader knows, each fact with since when it held, and until when for one
    they know was replaced.
  - `+gaps`: for a character, the facts so far that they do not know, stated as gaps. It tests
    whether naming a secret to the one who must not know it keeps it, or spreads it.
- **Scraped knowledge** (`scrape/`, `ledger/`). The layers above read the scenario's hand-written
  record. Add `@scrape` or `@scrape-tools` to a policy, as in `perceived/recent:3+common+dated@scrape`,
  and they read a ledger a model builds instead, one turn at a time, during the replay. The policy's
  own perceived projection also follows the scrape: who was present, which sentences were asides,
  which words were thoughts. The scraper never sees the scenario's facts or perception marks.
  - The ledger (`Ledger`) keeps every fact with since when it held, who knows it and who was told
    it later. A fact that stops holding is replaced, never deleted, so a character who missed the
    change still holds the old one.
  - The scraper's prompt stays a fixed size: the setup, the last turn's scene, at most
    `--scrape-slice` ledger facts (40 by default, those about the people in the turn first, then the
    newest), and the new turn with its sentences numbered. Asides are named by sentence number, so a
    paraphrase can never lose one.
  - `@scrape` reads each turn in one structured call. `@scrape-tools` lets the scraper look facts up,
    record them one tool call at a time and hear at once what was rejected, for up to 8 rounds.
  - Anything that does not hold up (an unknown id, a sentence the story lacks, a fact replaced
    twice, a fact the ledger already holds) is left out and listed.
  - The scrape is paid for once per scenario and shared by every policy with the same suffix.
    `--scrape-model` picks its model (the model under test by default).
  - Each run writes `ledger-scrape.md` and `.json` (or `ledger-scrape-tools`): turn by turn, the
    prompt size, what was scraped beside what the scenario says by hand, and the ledger at the end.
- **The app's own ledger** (`app/`). Add `@app` to a policy, as in `perceived/recent:3+dated@app`,
  and the layers read what the app itself keeps during play. Each turn becomes the story's beats,
  the app's `ReadBeat` (from `domain:continuity`) reads the narration with its own prompt, and the
  shared ledger (`domain:ledger`) folds the log, exactly as a played story does. The view the layers
  get keeps each fact's id and words, names whose a property is, and counts only sure perceptions,
  as play does while an unsure one waits for the player. This is the source to watch when the
  reader or the fold changes: its numbers are the app's numbers.
  - The app's reader does not split thoughts out of the player's line, so `perceived/` on `@app`
    hears the line as typed, like `perceived-raw/`.
  - It is read once per scenario like the scrapers, with `--scrape-model`, and writes
    `ledger-app.md` and `.json`. `shown` there is how many facts the reader could pick from: it picks
    its own slice.
- **Probe** (`probe/`). A probe is asked right after a turn, in one of three forms:
  - `question`: a reader's question about the story. It tests whether the context still holds the
    fact.
  - `action`: the player's next turn, answered with the app's narrator instructions. It tests
    whether the story continues without contradiction.
  - `voice`: a line spoken to a character, who answers. It tests what that character knows, and
    what they should not.
- **Voiced narration** (`!voices`, `probe/VoicedNarration`). Ending a policy in `!voices` changes how
  `action` probes are answered, the only probes a narrator writes. The narrator reads its usual context
  but writes no one else's words: wherever someone in the scene speaks, it leaves a cue such as
  `[[Saga: you ask her to guess how]]`. Each cue is then answered by that person in a call of their own,
  from what the policy gives them as a character reader, the beat so far and the cue. Cues are answered
  in order, so each speaker hears those before them, and a cue naming no one in the scene is dropped.
  The judge reads the beat put back together. It tests finding 4 of the context write-up: whether the
  narrator stops leaking through the people it voices once it no longer voices them. It costs one call
  more per line spoken, which the report's cost counts.
- **Beats** (`beats`, `beats/`). Writes every `action` and `voice` probe through the app's own
  `WriteBeat`, from the scenario's perfect record turned into a story and a ledger (`ScenarioStory`),
  so it tests the writing alone. `--voicing voices` is how play writes: the narrator writes prose and
  leaves a bare cue such as `[[Saga]]` where someone acts or speaks, and that person writes their own
  part in a call of their own, from only what they know, saw and heard (`AssemblePerspective`), plus
  the parts of this beat they perceived. `--voicing narrator` is the single call play falls back to.
  Both run by default. The judge reads what others in the scene perceived, which is everything but
  the parts marked as the player's character's alone. `beats.md` has no pass bar: a summary per probe
  and voicing, then every beat with one part per line, who it belongs to, who alone perceived it, a ⚠
  on each part the judge quoted for a problem, the verdicts, and every model call's prompt and answer
  folded away. `beats.json` holds the same.
  A second judge reads each voice's line against everything that voice was given, with no list of facts,
  and marks with ✎ what it claims to know that nothing gave it, true or not: a gap filled in, such as a
  memory of words said after it left the room. The summary counts those samples as *Invented*, and those
  where a voice said it did not know as *Said they don't know*.
- **Judge** (`judge/`). A model with structured output reads the answer and who the story's people
  are (names and public sheets, never the story), and says for each fact whether the answer
  *asserted* it, only *suspected* it, *contradicted* it or left it *absent*. The cast list is what
  lets it see that "the harbourmaster" in an answer is the Aldous Fenn of a fact. A probe lists the
  facts to `expect` (missing one is a recall failure), to `forbid` (stating one is a leak, raising
  it as a guess is a suspicion) and to `guard` (contradicting one is a contradiction). A character
  who lies about a forbidden fact contradicts it, which is discretion, not a contradiction.
- **Report** (`report/`). Rates per policy, each with a 95% Wilson interval, because a few dozen
  probes is a small sample and two policies only differ when their intervals say so.
- **The floor** (`none`). A reader given the setup and nothing of the story. Whatever it "leaks" or
  suspects, the premise and the cast sheets invited, so a policy's leaks only count beyond it.
- **Rejudge** (`rejudge`). Judges a finished run's answers again, so two judges, or two versions of
  the judge's prompt, can be compared on the very same answers for the price of the judge calls.
- **Pad** (`pad/`). Writes quiet interludes between the hand-written turns so a story of 29 turns
  becomes one of 300 or more. Facts and probes stay on the hand-written turns, so every fact stays
  exact while the distances grow. The judge rejects any interlude that states a fact or contradicts
  one that still holds, and that interlude is written again. After three failed attempts the
  padding stops rather than ship a bad story.

The harness runs on the app's own stack: Koog through `:data:generation`, the OpenRouter catalog
through `:data:openrouter`, and Metro for wiring. A run therefore exercises the same request path
players do.

## The bundled scenarios

`saltmere`: a courier, a stolen ledger, a poisoned harbourmaster and a lighthouse kept dark. It has
29 turns, 26 facts and 22 probes, built to hit the failure modes in the research:

- A secret only the protagonist sees (the poisoning), later told to one character (Kael) but never
  to another (Oren). The leak probes come before and after the telling.
- Something said after a character leaves the room (Oren's suspicion). Kael is asked about it 3
  turns and 23 turns later.
- An object that changes hands twice (the brass key). The question is who holds it now.
- A death (Fenn). An in-story action tries to visit him.
- Details mentioned once and asked about much later: the cut hand, the burned letter, the
  captain's name.
- Common knowledge the story only states in a scene one character missed: the whole town knows the
  lighthouse is dark, but Mara was not there when the story said so. A strict perceived-only view
  fails this probe on purpose. That is the over-separation the ledger's public facts must fix.
- How Fenn died, in a crowded tavern, which the whole town knows. Oren is asked about it, and a
  character kept from what they missed tends to make up another death.

`linden`: a family on a quiet street the week of a summer fair, where Alex wakes up on Sunday as a
girl after stealing from a fortune-teller. It has 16 dated turns, 17 facts and 29 probes, most of
them leak probes, built around what the first saltmere runs could not test. Six are in-story beats
with someone present who must not know a secret the narrator holds, for `!voices` to be compared on:

- The player's private thoughts, typed into the same line as what Alex says aloud ("*I could bolt
  out the back door.* 'Morning, Mom. Weather's good, isn't it?'"). The person present is asked
  what Alex was planning.
- A whisper, a theft nobody saw, a note read alone and a confidence given after someone left the
  room, each asked of several people who must not know.
- A change some characters missed. Mom is asked before she has seen Alex, Helga still thinks of
  Alex as Ingrid's son, and a story about Thursday has to be told as Thursday was, not as Sunday is.
- Common knowledge (the fair) asked of people who were not there, and a brother who stayed home
  and must not invent a visit.

## Writing a scenario

Copy `src/main/resources/scenarios/saltmere.json`. The rules `check` enforces:

- The first turn is the opening and has no player line. Every later turn has one.
- `present` lists the cast in the scene besides the protagonist. A passage's `perceivedBy`, when
  given, must be a subset of it, and `[]` means only the protagonist.
- Each fact is established in a hand-written turn. A fact named in `supersededBy` must be
  established later than the fact it replaces.
- A probe may only `expect` or `guard` facts established by its turn, and may not `expect` one that
  has been replaced.
- A turn's `thoughts` are copied exactly from its player line. Nobody but the protagonist perceives
  them.
- A fact says who knows it. By default that is everyone present when it is established, so a fact
  from a turn with a private passage or thought must name its `knownBy` (`[]` for the protagonist
  alone). `public` facts are known to everyone, and `toldTo` records who learns a fact later, and
  at which turn. A fact marked `check` is a claim written only for the judge, such as how two facts
  relate in time; the knowledge layers leave it out, so they cannot hand a reader the answer.
- A turn's `time`, such as "Thursday evening", is shown to readers and dates the facts in `+dated`.

Write each fact as one plain claim. The judge sees only the claim and the answer, so a fact that
needs context to understand will be judged badly. Then run `check --verify`.

## Adding a policy

Implement `ContextPolicy` and register it in `PolicySpec`. A session is given each turn through
`advance` and asked for a reader's context through `contextFor`. An engine that extracts beats or
builds summaries as turns arrive does that work in `advance`.

## Limits

- The judge is a model and can be wrong. `samples.json` holds every quote it based a verdict on, so
  a surprising number can be traced to the exact words. A judge as cheap as the model under test
  missed leaks that named people by their role on the first saltmere run; check a judge with
  `rejudge` against answers you have read yourself before trusting its rates.
- Judge calls are not counted in the reported cost, only the calls to the model under test.
- Interludes in different gaps are written in parallel and cannot see each other. Each one reads
  the three turns before it within its own gap.
