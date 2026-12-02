# Open Dungeon

An Android text adventure in the vein of AI Dungeon. Players bring their own OpenRouter key; stories live on
the phone and sync through Firebase (see Sync). See the project roadmap for what comes next.

## Build

Requires JDK 21 and an Android SDK with platform `android-37.2`.

```sh
./gradlew ktlintCheck detekt test lint assembleDebug
```

CI runs the same, and once a week `./gradlew :tools:drift:run` checks OpenRouter's live catalog against the app's DTOs
(`.github/workflows/schema-drift.yml`). `./gradlew ktlintFormat` fixes most style findings; detekt's departures from its
defaults are listed, with reasons, in `config/detekt/detekt.yml`.

## Stack

| Concern | Choice |
| --- | --- |
| Language | Kotlin 2.4, warnings are errors, explicit API mode in JVM modules |
| UI | Jetpack Compose, Material 3, Navigation 3 with a saved back stack and a ViewModel store per entry |
| Architecture | MVI (`core:mvi`): immutable state, intents in, one-off effects out |
| DI | [Metro](https://github.com/ZacSweers/metro) with contribution-based graphs (`@ContributesBinding`, `@ContributesIntoMap`) and `metrox` for ViewModels and constructor-injected Activities |
| Networking | Ktor client (OkHttp engine) + kotlinx.serialization |
| Generation | [Koog](https://github.com/JetBrains/koog), with our own `OpenRouterChatClient` on Koog's OpenAI-compatible base, behind `TextGenerator` / `StructuredGenerator` |
| Storage | Room for drafts, stories in play, the model catalog, the chosen model and tunings (schemas exported to `core/database/schemas`); DataStore for the API key, AES-GCM encrypted with an Android Keystore key |
| Build | Gradle 9, version catalog, convention plugins in `build-logic`; ktlint (with compose-rules) and detekt on every module |
| Tests | JUnit 5, kotlinx-coroutines-test, Turbine, Ktor `MockEngine`, OkHttp `MockWebServer`; Robolectric only for Room |

## Modules

```
app                      Application, Metro AppGraph, MainActivity; binds every data implementation
feature/connect/ui       Connect screen and its thin ViewModel
feature/connect/domain   ConnectInteractor: key validation, chosen model, disconnect     (JVM)
feature/models/ui        Model picker, parameter editor and try screens, thin ViewModels
feature/models/domain    ModelPicker, ModelTuner, TryRun interactors; ParameterSheet     (JVM)
feature/newstory/ui      New story choice, the custom and seeded creation screens, thin ViewModels
feature/newstory/domain  StoryWizard and SeededWizard interactors, one StepPolicy per step, bundled seeds (JVM)
feature/library/ui       Library screen and its thin ViewModel
feature/library/domain   Library interactor: list, rename, delete with undo, background naming; StoryKeeper: backup, restore, sync (JVM)
feature/play/ui          Play screen and its thin ViewModel
feature/play/domain      PlaySession interactor: continue, retry, guide, edit, stop, undo (JVM)
feature/cast/ui          People screens: everyone in a story, one person's card, what they know and when
feature/cast/domain      CastBook interactor: sheets from the ledger, card edits and knowledge corrections (JVM)
data/openrouter          Remote catalog and account repository over the REST client    (JVM)
data/models              Catalog cache, chosen model and tunings over Room (Android)
data/story               StoryDraftRepository and StoryRepository over Room (Android)
data/ledger              LedgerRepository over Room (Android)
data/backup              The backup file's JSON format, and the document the player picked (Android)
data/sync                Firebase Auth and Firestore for sync, and the marks of what is in step (Android)
data/generation          Text and structured generation on Koog, OpenRouterChatClient   (JVM)
domain/openrouter        Catalog, setup and account repositories; test fixtures        (JVM)
domain/story             Drafts, stories and beats, characters, the sentence builder, repositories; test fixtures (JVM)
domain/drafting          Drafting model; seeds; premise, cast, opening, beat, title and seed use cases, prompts, naming traditions and the name guard (JVM)
domain/context           The context engine: what a narrator is given, a short window of beats plus the ledger's dated facts (JVM)
domain/ledger            The story ledger: dated facts, who knows them and since when, folded from an op log (JVM)
domain/continuity        Keeping the ledger while a story is played: each model beat read into it (JVM)
domain/backup            Backing every story up to one file and bringing stories back from it (JVM)
domain/assistant         The assistant beside play: a model with tools that proposes card, lore, setup and beat changes as diffs (JVM)
domain/sync              Keeping the stories in step with the player's cloud account, one backup-format record per story (JVM)
domain/generation        TextGenerator, StructuredGenerator, usage, typed errors        (JVM)
core/designsystem        Paper theme, bundled fonts, pills, dice, cards (Android)
core/ui                  Compose helpers, error messages
core/database            Room database, entities, DAOs (Android)
core/datastore           Encrypted on-device key storage (Android)
core/auth                AccountPicker: asking the system for the account to sign in with; Google via Credential Manager (Android)
core/credentials         ApiKeyStore, the contract core/datastore implements           (JVM)
core/network             OpenRouter REST client and DTOs                                   (JVM)
core/mvi                 MviViewModel base                                                 (JVM)
core/model               Domain types: ApiKey, AccountCredential, AiModel, ModelParameter, Tuning, Outcome, DataError, StorageError (JVM)
tools/continuity         Continuity harness: replays scripted stories through context policies and scores recall,
                         leaks and contradictions against OpenRouter; never shipped, see its README (JVM)
tools/drift              Schema drift check: reads OpenRouter's live catalog through the app's DTOs, run weekly by
                         CI; never shipped, see its README (JVM)
```

Dependencies point downwards only. A repository's interface lives in a `domain` module and its
implementation in the matching `data` module. Features depend on `core` and `domain` modules and on their
own feature's modules, never on `data` modules or on each other; the feature convention plugin fails the
build otherwise. Screens render domain state directly: `compose-stability.conf` declares the domain
models stable, so there are no mirror UI types. Everything that can be pure Kotlin is, so most tests run
on the JVM without Robolectric or an emulator.

### Contracts

Every interface between layers is written so that swapping how something is done changes an implementation, never a
caller:

- Expected failures are values: each contract returns `Outcome<T, E>` with a typed error the UI can say something
  about, and none throws one. Exceptions are for bugs; cancellation is always rethrown.
- Wire and platform details stay below the contract that hides them. HTTP status codes are read in `core/network`
  (`dataErrorOf`), SQLite's in `core/database` (`roomStorage`), Firebase's in `data/sync`, Credential Manager's in
  `core/auth`. Above them there are only domain types.
- How the player signs in is a pair: `AccountPicker` gives an opaque `AccountCredential`, and the `CloudAccount` it pairs
  with reads it. Nothing between them knows it is a Google ID token.
- A screen's rules live in an interactor made per screen (`Factory.create(scope)`) that owns its state and says what
  happened as events; the ViewModel only translates intents into its verbs and its state and events into UI state and
  effects.

## OpenRouter

The network layer follows the current official API, not earlier projects:

- Base URL `https://openrouter.ai/api/v1/`, bearer auth with keys of the form `sk-or-v1-<64 hex>`.
- Attribution headers are `HTTP-Referer` and `X-OpenRouter-Title`.
- Models come from `GET /models/user`, which filters the catalog by the key's provider preferences,
  privacy settings and guardrails. It is paginated (`offset`, `limit` up to 1000, `links.next`).
- Each model's `supported_parameters` is mapped to `ModelParameter`; names the app does not know yet are
  kept as `ModelParameter.Unknown` instead of failing, as the [versioning policy](https://openrouter.ai/docs/api_reference/versioning)
  asks of clients.
- Prices are decimal strings; `"-1"` marks dynamic routers and `"0"` free variants. Both are modelled
  explicitly in `ModelPricing`.
- Key validation uses `GET /key`. Errors use the envelope `{"error": {"code", "message", "metadata"}}`.
- REST and Koog share one base `HttpClient` (`core/network`): the OkHttp engine, attribution headers,
  connect timeout, base URL and JSON settings. Each specialises it with `config {}` for its own timeouts.
- A model whose price cannot be read is kept, as `ModelPricing.Unknown`, rather than dropped.
- Only chat-capable models are offered: a model whose `endpoints` lack `/api/v1/chat/completions` (the
  batch-only `:batch` variants) cannot stream a reply.
- Rankings come from `sort` on `/models/user`; provider detail from `GET /models/{author}/{slug}/endpoints`.
- A tuned value is sent only when the model lists its parameter, and then with
  `provider.require_parameters`. `max_completion_tokens` replaces the deprecated `max_tokens` where listed;
  reasoning goes as the `reasoning` object, else `reasoning_effort`.
- A narrator is given about 20,000 characters of story, window and ledger facts, or less on a model whose
  `context_length` cannot hold that beside the setup and its reply (`ContextBudget`).
- Streaming reads `usage.cost` and reasoning tokens from the final chunk, and a mid-stream `error` object
  as a failure, which Koog's own OpenRouter client drops.

The design of models, parameters and streaming is in [docs/m1-models-and-streaming.md](docs/m1-models-and-streaming.md).

Source of truth: <https://openrouter.ai/openapi.json> and <https://openrouter.ai/docs/llms.txt>.

## Sync

Stories sync with Firestore under your own Google account. Room on the phone stays the source of truth: play never
waits on the cloud, and the library syncs when it opens, when you come back to it from a story, and on **Sync now**.

- Each story is one record in the backup format (`ArchiveCodec.encodeStory`), with its ledger log, stored under
  `users/{uid}/stories/{story}` in parts of 200,000 characters, since a document holds at most 1 MiB.
- A sync compares each story's hash with the hash it had when last in step (`sync_mark`). A story changed on one side
  goes to the other whole. One taken off a phone, or put in its trash, goes to the other phone's trash. One played on
  both phones apart keeps the version played last; the other goes to `users/{uid}/aside/` and is never lost.
- The API key, the chosen models and drafts are not synced.

The repository holds no Firebase project. To turn sync on:

1. Create a Firebase project, add an Android app with package `dev.opendungeon` and your debug SHA-1
   (`./gradlew signingReport`), and enable **Authentication → Google** and **Firestore**.
2. Deploy `firestore.rules`, which lets each account reach only its own `users/{uid}`. To lock the project to your
   account alone, add your uid to the condition as the file says.
3. Add these to `local.properties`, from the Firebase console's project settings and the Google provider's
   "Web client ID":

   ```properties
   firebase.projectId=…
   firebase.applicationId=1:…:android:…
   firebase.apiKey=…
   firebase.webClientId=….apps.googleusercontent.com
   ```

A build without them has no cloud, and the library shows no sync controls.
