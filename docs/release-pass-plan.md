# Release pass plan

This is the contract for the public-release pass: four workers branch from the
coordinator branch `fm/fc-01-coordinator`, commit locally, and one integration
job merges them and opens a single pull request. It covers accessibility,
retention, multiplayer usability and the quality of the existing game.

Every worker reads `AGENTS.md` first. Its gameplay and timing invariants still
apply: physics tuning, chess legality (chesslib, standard online chess rules,
including a draw when time runs out against insufficient material), clocks,
input ownership, and the host-authoritative online model. Nobody changes chess
rules, flight physics or clock accounting in this pass. A worker who finds a bug
in one of those areas fixes it only if it is inside their owned files, adds a
regression test, and mentions it in their report.

Global rules for all workers:

- Keep the game a static site. Do not add paid services, accounts, ranked
  matchmaking, analytics, a backend, or new runtime dependencies. PeerJS
  signaling and the vendored client stay as they are.
- Reuse existing systems: `GameSession` input and physics, `FlightSchool`
  drills, `GameFeedback` events, `MatchSeries` scores, the lobby scroll and
  menu art, `PixelFont`, and the browser test harness in `web/test/browser.mjs`.
  Do not build a second tutorial, a second lobby or a second test harness.
- Keep the pixel-art style described under "Layout and pixel-art constraints".
- All player-facing text goes through the content catalog (see "Player-facing
  text"). Existing shipped text counts as approved writing: move it verbatim.
  To reword an existing string, stop and report `needs-decision` with the old
  and the proposed text.
- Follow the commit guidance in `AGENTS.md`: small focused commits, no generated
  `build/` output, no co-author trailers.
- Run the suites that cover the files you change. Record each result at
  `/home/amicablepigeon/Projects/firstmate/data/test-baselines/flappy-chess/<sha>.md`,
  and reuse a recorded result for the same commit instead of rerunning it. Run
  browser tests headless.

## Shared foundation (already on the coordinator branch)

These exist before any worker starts, so no worker needs to create them:

| Piece | Location | Purpose |
| --- | --- | --- |
| Content catalog | `content/GameContent`, `assets/content/*.properties` | One UTF-8 key/value catalog per namespace, shared by Java and browser code. `FlightSchoolContent` now reads the `flight-school` namespace through it. |
| Browser catalog | `content/ContentScript`, generated `content.js`, `webapp/text.js` | `BuildWeb` writes every namespace to `content.js`. `window.FlappyText` reads it in lobby scripts. |
| Progress identifiers | `model/Medal`, `model/Achievement`, `model/BirdSkin` | Stable ids for medals, achievements and cosmetic skins. |
| Medal targets | `controller/FlightTargets` | Silver and gold times for each scored drill. The values are provisional: Worker 4 calibrates them. |
| Progress record | `controller/ProgressStore`, `controller/ProgressStorage` | Versioned device-local progress, the migration from the existing records, monotonic medals, and achievements. |
| Browser progress storage | `web/BrowserProgressStorage` | Keeps the progress record in its own `localStorage` key, so the lobby can read it. |
| Flight School hook | `FlightSchool.Result`, `FlightSchool.Listener`, `setListener` | Reports each finished lesson, drill or whole course once, with its score, to one listener. `Listener.note` can add a line to a finished scored summary. Nothing listens yet. |

The foundation does not change behavior. Nothing records progress, shows
medals or draws skins until Worker 4 connects these pieces.

## Baseline test status

These results are for `62b2cda` and for the coordinator foundation. They are
recorded in `/home/amicablepigeon/Projects/firstmate/data/test-baselines/flappy-chess/`.

- `:core:test` and `:web:networkTest` pass.
- `:web:peerTest` passes, but random matchmaking failed once with a timeout at
  "pairing waiting third player as WHITE", and the rerun passed.
- `:web:browserTest` passes in GitHub Actions. On local Chromium 155 it fails
  every time in `web/test/mobile.mjs`, with a timeout in the touch-lesson
  flight helper ("flying to E3 or E4", or "D6 or D5"). The desktop smoke,
  history and solo checks pass. This is a test-timing problem that existed
  before this pass, and Worker 1 owns it.

## Shared data formats

### Player-facing text

- Catalog files live at `assets/content/<namespace>.properties`. Each one is
  UTF-8 `key=value` text with `#` comments, and `\n` marks a line break.
  Placeholders are `{name}`, filled by `GameContent.format`.
  Do not use other `.properties` escapes or line continuations.
- Namespaces and their owners: `flight-school` (W2), `onboarding` (W2),
  `network` (W1), `mobile` (W1), `lobby` (W3), `match` (W3), `progress` (W4).
  Only a namespace's owner edits its file. Any worker may read any key.
- Java: `new GameContent("lobby").get("share.invite")`, or the `format` method
  with parameters. A missing key throws an exception, so tests catch typos.
- Browser: `FlappyText.get('lobby', 'share.invite', { link })`. A missing key
  returns `lobby:share.invite` and logs a console warning, so the page still
  works. Static HTML can use `data-text="lobby:share.invite"`, and
  `FlappyText.apply(root)` fills those elements. Each worker moves the existing
  hardcoded strings in the code it changes into the catalog, word for word.
  Strings in code that nobody touches can stay where they are for this pass.
- `ContentCatalogTest` checks that every namespace parses, and that
  every key a browser script references with a literal `FlappyText.get` call,
  or a `data-text` attribute, exists in the catalog. Workers extend it as they
  add keys.

### Local save and progression records

Existing records are frozen. They are never renamed, rewritten or deleted:

| Record | Desktop | Browser |
| --- | --- | --- |
| Personal bests | Preferences `flappy-chess-settings`, key `flight-school.v1.<DRILL>.<SIDE>.millis` (long) | The same, stored by gdx-teavm as `pref:flappy-chess:flappy-chess-settings:flight-school.v1.<DRILL>.<SIDE>.millisl` |
| Sound (in-game toggle) | Preferences `flappy-chess-settings`, key used by `FeedbackAudio` | `localStorage['flappy-chess-sound']` (`"true"` or `"false"`) |
| Time control | n/a | `localStorage['flappy-chess-time-control']` (`{minutes, increment}`) |
| Solo opponent | n/a | `localStorage['flappy-chess-solo']` (`{side, chess, flight, levelNames}`) |

`FlightBests` stays the source of truth for personal bests. Records with `<DRILL>`
in `DASH, WEIGHT, RECOVERY, DEFEND, COURSE` and `<SIDE>` in `WHITE, BLACK` must
keep loading. Never rename an existing `FlightSchool.Drill` constant. New drills
are appended to the enum and stay unscored in this pass (`canScore()` is
false), so the medal set does not change.

New progress record, schema 1. It is owned by `ProgressStore`, and only Java
writes it:

- Desktop: Preferences `flappy-chess-settings`, string key `progress.v1`.
- Browser: `localStorage['flappy-chess-progress']`, written through
  `BrowserProgressStorage`. It is not stored under the gdx-teavm `pref:`
  prefix, because `WebPreferences.flush` deletes and rewrites every key under
  its prefix.
- JSON format:

```json
{"schema":1,"medals":{"DASH.WHITE":"SILVER","COURSE.BLACK":"GOLD"},"achievements":["FIRST_FLIGHT","FIRST_MEDAL"]}
```

- Medal keys are `<DRILL>.<SIDE>`. Values are `Medal` names. Medals never go
  down. The medal shown is the higher of the stored medal and one derived from
  the existing personal best. A best counts as at least bronze, and as silver if
  it is within the silver target. Gold needs a clean run, so it only comes from a
  recorded run.
- Migration from schema 0 (no record, but personal bests may exist): the first
  load builds the medals derived from personal bests in memory. Nothing is
  written until progress is actually recorded. Then schema 1 is saved and the
  old keys are left untouched.
- Unknown medal keys, unknown achievement ids and unknown top-level fields are
  kept when the record is saved again. If the record has a schema newer than 1,
  the store is read-only for that visit, so newer progress is never
  overwritten. A corrupt record counts as empty and is replaced on the next
  write. If storage is unavailable, progress lasts for the current visit and
  play continues.
- Equipped skin: a lobby preference, separate from the progress record. In the
  browser it is `localStorage['flappy-chess-skin']`, a `BirdSkin` name owned by
  the lobby script. On desktop it is Preferences `flappy-chess-settings`, key
  `skin.equipped`. `ProgressStore.resolveSkin(id)` returns `CLASSIC` for
  unknown or locked skins.

### Medal, achievement and personal-best identifiers

- `Medal`: `NONE < BRONZE < SILVER < GOLD`. Bronze means completing a scored
  run. Silver means finishing within `FlightTargets.silverMillis(drill)`. Gold
  means finishing within `goldMillis(drill)` with no missed drops and no
  avoidable bumps. Medals apply to the scored drills `DASH, WEIGHT, RECOVERY,
  DEFEND, COURSE`, separately for each gravity direction.
- Personal bests keep their existing `FlightBests` key, one per drill and side.
- `Achievement` ids are stored by enum name. Ids are only ever added, never
  renamed or removed:

| Id | Condition | Unlocks |
| --- | --- | --- |
| `FIRST_FLIGHT` | Complete the two-bird pawn lesson | `SCARF` |
| `FIRST_MEDAL` | Earn any medal | `GOGGLES` |
| `BOTH_GRAVITIES` | Earn a medal on one drill with both White and Black gravity | `FEATHER` |
| `COURSE_GRADUATE` | Complete the scored combined course | `CAP` |
| `CLEAN_COURSE` | Complete the scored combined course with no missed drops or avoidable bumps | `LAUREL` |
| `GOLD_SET` | Gold on all four single drills (either gravity) | `CROWN` |
| `ONLINE_MATCH` | Finish an online match, by result or rematch, against a friend or a random opponent | `BOWTIE` |

### Bird-skin identifiers (cosmetic only)

- `BirdSkin`: `CLASSIC` (always unlocked), `SCARF`, `GOGGLES`, `FEATHER`, `CAP`,
  `LAUREL`, `CROWN`, `BOWTIE`. Names come from the `progress` content keys
  `skin.<ID>.name`.
- A skin is a small accessory drawn inside the existing 16x16 bird sprite cell,
  using colors from the existing palette. The bird body keeps its side colors:
  gold for White and blue for Black. A skin never changes the 50x50 hitbox, the
  sprite scale, physics, input, timing, sounds that carry information, or what
  another player can see about state. It adds no trails or particles that hide
  the board.
- Skins are drawn only for birds controlled on this device: your bird in solo,
  online and Flight School, and the Player 1 bird in local play. The opponent's
  bird is always `CLASSIC`. Skins are not sent over the network, and the wire
  protocol does not change for them.
- Fresh profiles and every browser test default to `CLASSIC`. The smoke tests
  find the White bird by its exact highlight color (`#ffe5a1`), so accessories
  must not use that color.

### Room, invite and share formats

- A room id is `flappychess-` followed by 32 lowercase hex digits
  (`crypto.randomUUID()` without dashes). This does not change.
- The canonical invite is the page URL without its hash, plus `#room=<id>`, for
  example `https://flappychess.meme/#room=flappychess-0123…`. The join field
  keeps accepting a bare id, any URL whose hash contains `room=`, and old
  `llee05.github.io/flappy-chess/` links, which redirect. Extra hash parameters
  may be added after `room` only if they are informational, for example
  `&tc=5+0`. The joiner ignores unknown parameters and still takes settings
  from the host. URLs stay relative to the page, so the game works below a
  repository path.
- Invite sharing: `navigator.share({title, text, url})` where available,
  otherwise copy `text` and `url` to the clipboard, otherwise select the link
  field. The text comes from `lobby:share.invite.*`.
- Result sharing: plain text from `lobby:share.result.*` with `{outcome}`,
  `{reason}`, `{moves}`, `{score}` and `{mode}`, plus the site root URL. It never
  includes room ids, names or PGN in a URL. Downloading a PGN through the
  existing web `exportPgn` interop is allowed. If it becomes a visible control,
  update the matching `AGENTS.md` sentence.
- No player names or identifiers leave the device, apart from the room id that
  PeerJS signaling already uses.

## Representative screens

Support, test and screenshot these sizes, given as CSS pixels at their usual
device pixel ratio:

| Class | Portrait | Landscape |
| --- | --- | --- |
| Small phone | 320x568 (DPR 2), 360x640 (DPR 3) | 568x320, 640x360 |
| Standard phone | 375x667, 390x844 (DPR 3) | 667x375, 844x390 |
| Large phone | 412x915, 430x932 (DPR 3) | 915x412, 932x430 |
| Tablet | 768x1024, 820x1180 (DPR 2) | 1024x768, 1180x820 |
| Desktop | n/a | 1280x720, 1366x768, 1920x1080, plus a narrow 700x900 window, which uses the mobile layout |

Existing browser checks already cover 320x568, 390x844, 667x375, 844x390 and
768x1024. Worker 1 adds the rest to `web/test/mobile.mjs`.

## Layout and pixel-art constraints

- Touch targets are at least 44x44 CSS px. Hold controls (steer, flap, dash)
  aim for 48 px. Separate controls are at least 8 px apart. Pick/drop is never
  next to Flap on the same thumb path, which prevents accidental drops.
- Everything stays inside `env(safe-area-inset-*)`, with no horizontal page
  scroll, at every listed size. The board is square and fully visible. The
  board canvas scales with nearest-neighbor filtering, and model coordinates
  never change.
- Lobby and HUD text uses the Lobby Pixel font at 12 CSS px or larger. Chess
  glyphs use the bundled Noto Sans Symbols 2 subset. Add no new font families
  and no web-font requests. Regenerate the font subsets with
  `tools/subset-web-fonts.py` if new glyphs are needed.
- Colors come from the palette tokens in `style.css` (`--ink`, `--cream`,
  `--gold`, `--crimson`, `--slate`) and the renderer's existing `Color`
  constants. No gradients, blur, glass effects or rounded "app" cards. Use the
  existing stepped bevel, parchment scroll and outline styles.
- New art is original SVG or PNG pixel art under `web/src/main/webapp/art`,
  drawn with `image-rendering: pixelated`, plus notes in `art/README.md`.
  Existing art files are not replaced.
- `prefers-reduced-motion` disables any new animation. Every new control can be
  reached by keyboard with visible focus, and has an accessible name. Live
  status text goes to the existing `aria-live` outputs.

## Worker 1: mobile, networking and reliability

Size: large.

Deliverables:

1. A layout audit at every listed size, in portrait and landscape, for the
   lobby, local, solo, Flight School, online play, promotion and result. Fix
   overlap, clipping, unreachable controls and scrolling problems in the touch
   HUD, the touch pads, the mobile dialog and the lobby's mobile rules.
2. Better touch response and accidental-input prevention: control placement and
   spacing within the constraints above, no double-tap zoom, no text selection
   or long-press callouts on controls, and a short guard so a result or
   promotion dialog that appears under a held finger ignores that touch. Keep
   multi-touch, single-press flaps, cancellation and focus release.
3. A multiplayer reliability investigation, with a written finding for each
   item in the commit messages and report: disconnect paths, snapshot
   synchronization, background-tab and visibility behavior on host and guest,
   and invalid or stuck states. Examples of stuck states are a promotion while
   disconnected, a rematch request during a disconnect, and a stale epoch after
   a rematch. Fix what is reproducible.
4. Clearer connection feedback: show a weak or unstable connection before it
   fails, give specific failure reasons, and make the failure dialog accurate.
   Add recovery where it is practical without match migration. For example,
   re-establish PeerJS signaling while the data channel lives, and retry while
   connecting before the match starts. Mid-match reconnect stays unsupported
   unless it is cheap and fully tested, because `AGENTS.md` lists it as
   unsupported.
5. Move connection and mobile strings to the `network` and `mobile` namespaces,
   word for word.
6. Make the existing browser checks reliable on local Chromium, as described
   under "Baseline test status". Fix the timing in the touch-lesson flight
   helper and in random matchmaking pairing without weakening what they check.

Acceptance: every listed size passes the mobile checks, with no overlap,
everything within the safe area, targets of 44 px or more, and no horizontal
scroll. The peer test covers a guest whose tab is hidden and shown again, a
host interruption and recovery, a disconnect during promotion and during a
rematch request, and the new connection-quality feedback. Gameplay invariants
are unchanged.

Tests added: the extended size matrix and an accidental-touch check in
`web/test/mobile.mjs`. Visibility, background and stuck-state cases in
`web/test/peer.mjs`. Unit cases in `PeerMatchTest` and `GameSessionTest`.
Connection presentation cases in `presentation.test.mjs` and
`network.test.mjs`.

## Worker 2: onboarding and Flight School

Size: medium.

Deliverables:

1. A first-time path. A new visitor sees one clear recommendation to start
   Flight School, based on whether `FIRST_FLIGHT` is in the progress record.
   Experienced visitors keep one-tap access to every mode. There is no forced
   tutorial and no modal on return visits.
2. Concise interactive lessons inside the existing `FlightSchool`, never a
   parallel tutorial. Cover flying in both gravity directions, carrying and
   dropping (the existing pawn lesson), dashing (the existing dash drill),
   weight differences (the existing heavy-cargo drill, with copy that compares
   pawn and queen handling), and legal chess moves. For legal moves, add a
   short, unscored lesson with chesslib legality and the existing legal-target
   diamonds. It has one move for each piece type and teaches how each piece
   moves to players who are new to chess. Experienced players can skip it. New
   lessons are appended to `Drill`, stay unscored, and take their text from the
   `flight-school` or `onboarding` namespace.
3. A smoother move from Flight School into real matches. After the pawn lesson,
   offer clear next steps: play the computer at an easy level, play locally, or
   invite a friend. Each one goes through the existing launch paths. On desktop,
   `Enter` still starts a regular match.
4. Control help that suits both experienced and new chess players: show the
   controls for the active input (keyboard or touch) with the existing
   `controls.*` text, and add a one-line "how chess pieces move" link to the
   legal-moves lesson.

Acceptance: a fresh profile reaches a finished pawn lesson and a started match
with no dead ends, on desktop and at 390x844. Every lesson can be retried and
uses normal physics and input. The existing lesson wording is unchanged unless
a reworded string is approved. Personal-best records still load.

Tests added: lesson stage and legality cases in `FlightSchoolTest` and
`FlightDrillsTest`. Lobby recommendation cases (fresh and returning) in a new
`web/test/onboarding.test.mjs`. Browser flows in `web/test/flight.mjs`.

## Worker 3: multiplayer and social experience

Size: large.

Deliverables:

1. A shorter route to a friend match: fewer clicks from opening the site to a
   room link, a prominent "Join friend" action when an invite link opens the
   page, and clear waiting states (waiting for friend, friend connecting, both
   ready).
2. Invite sharing with the share format above. Use the native share sheet where
   available, with the copy fallback, and give clear copied or shared feedback.
3. Better rematches and post-game screens on desktop and mobile. Show both
   rematch choices and the series score clearly, show what the other player
   chose, and keep the existing R/X agreement rules. The post-game screen shows
   the result, the reason, the move count and the series score, with Share
   result and the existing Play again and Swap colors actions.
4. Result sharing with the share format above, plus an optional PGN download
   through the existing web interop.
5. Lobby feedback: accurate status lines for searching, creating, joining,
   cancelled and failed. Move lobby and match-result strings to the `lobby` and
   `match` namespaces, word for word.

Acceptance: a first-time visitor can create a room, share it, and have a second
browser join and finish a match. The share fallbacks work without
`navigator.share` and without clipboard permission. Rematch agreement and
swapping are unchanged. Old invite links and bare room codes still join.

Tests added: invite parsing, share-payload and lobby-state cases in
`network.test.mjs`. A post-game share and rematch flow in a new
`web/test/social.mjs`, called from `peer.mjs`. Result-text cases for local and
solo play in `history.mjs`. Rematch-presentation cases in `MatchSeriesTest`
and `PeerMatchTest`.

## Worker 4: progression and cosmetic rewards

Size: medium.

Deliverables:

1. Medals and personal bests in Flight School. Implement a
   `FlightSchool.Listener` with `ProgressStore`, and connect it in
   `FlappyChessGame`. Show the medal earned and the next target in the result
   panel through the progress-note hook, on desktop and in the touch dialog.
   Show a new personal best clearly.
2. Calibrated, achievable targets. Measure real completion times (manual play
   plus the existing `BirdPilot` where it helps), then set `FlightTargets` so
   that silver is a comfortable clean run and gold is a tidy, fast run. Record
   the measurements in the report.
3. The achievement rules from the table above, evaluated after each recorded
   Flight School result and after finished matches. `ONLINE_MATCH` is recorded
   by one additive call from `PeerGame`.
4. Cosmetic skin unlocks: draw the seven accessories in `PixelSprites`, add a
   skin picker to the lobby settings (locked skins show their achievement
   condition), apply the equipped skin following the drawing rules above, and
   give the lobby a summary of medals and achievements. The lobby reads
   `flappy-chess-progress`.
5. Compatibility: existing personal bests show the medals they earn
   immediately, the migration writes nothing until progress is recorded, and
   newer, corrupt or unavailable records never block play.

Acceptance: skins never change physics, hitboxes or input (a test runs the same
input with every skin and gets identical motion). Medals never decrease. A
profile that has only schema-0 bests sees the right medals. All existing
`FlightScoringTest` cases still pass.

Tests added: rule, medal and migration cases in `ProgressStoreTest` and a new
`ProgressRulesTest`. A skin-neutrality test. Progress-note cases in
`FlightScoringTest`. A lobby skin-picker and summary test in a new
`web/test/progress.test.mjs`. A browser check that a pre-seeded record shows
its medals and lets the player equip an unlocked skin.

## File ownership and dependencies

"Owner" means the only worker who may restructure or reword the file. "Additive"
means other workers may only add new lines, keys, methods or blocks, at the
places listed, without editing existing lines. Frozen files change only to fix a
bug found in the pass, made by the owner of the nearest area, with a test.

| File or area | Owner | Additive by | Notes |
| --- | --- | --- | --- |
| `model/Birb`, `ChessGameModel`, `ChessClock`, `MatchSettings`, `SoloSettings` | frozen | none | Physics, rules and clocks do not change |
| `controller/GameSession`, `BirbController`, `ChessController`, `GameAction`, `GameFeedback` | W1 | W3 (read-only getters), W4 (read-only getters) | Input, focus and invalid-state fixes |
| `controller/PeerMatch`, `PeerProtocol`, `SessionSnapshot` | W1 | W3: only the rematch methods `requestRematch*` and the rematch lines of `status()` | Only W1 changes the wire format or `VERSION` |
| `controller/MatchSeries`, `LocalMatch` | W3 | none | |
| `controller/GameRecord`, `PostgameReview` | W3 | none | |
| `controller/FlightSchool`, `FlightRun` | W2 | W4: new read-only getters at the end of `FlightSchool` | W2 keeps calling the `Listener` and the progress note |
| `controller/FlightBests` | W4 | none | The key format is frozen |
| `controller/ProgressStore`, `ProgressStorage`, `FlightTargets`, `model/Medal`, `Achievement`, `BirdSkin`, `web/BrowserProgressStorage` | W4 | W2, W3: read only | Ids are append-only |
| `controller/MatchSetup`, `MatchSetupInput` | W2 | W4: one optional "bird skin" row | |
| `controller/AiOpponent`, `StockfishEngine`, `ChessSearch`, `ChessEngine`, `UciProcess`, `BirdPilot` | frozen | none | Tests may use `BirdPilot` |
| `content/GameContent`, `ContentScript`, `FlightSchoolContent` | frozen API | anyone: new helpers | |
| `assets/content/<namespace>.properties` | namespace owner (see "Player-facing text") | none | |
| `view/GameRenderer` | W2 (structure, `render` dispatch, `schoolOverlay`, `drawPanelText`, `lessonText`, `schoolKeyAt`, `setupOverlay`) | W3: `overlay`, `isPlayAgainAt`, `isSwapAt`. W4: `drawBird`, `drawBirdSprite`, plus a new `setBirdSkins`. W1: `resize`, `setBoardOnly` | Each worker edits only its own methods and may add new private members |
| `view/PixelSprites` | W4 | none | |
| `view/PixelFont` | frozen | anyone: new glyphs | |
| `view/ActionFeedback`, `FeedbackAudio`, `ChessBoardView` | W1 | none | |
| `FlappyChessGame` | W2 | W3: post-game actions. W4: progress listener and skin wiring | |
| `lwjgl3/Lwjgl3Launcher` | W2 | none | |
| `web/WebLauncher` | W3 | W2: Flight School to match paths. W4: skin and progress pass-through. W1: lifecycle and visibility | Each `describe*` bridge belongs to the owner of its DOM output |
| `web/PeerGame`, `PeerNetwork` | W1 | W3: post-game and rematch presentation. W4: one `ONLINE_MATCH` call | |
| `web/MobileControls`, `webapp/mobile.js` | W1 | W2: Flight School fields. W3: result-dialog share action | |
| `webapp/network.js` | W3 (lobby, rooms, invites, matchmaking UI, `install`, status text) | W1: only `fail`, `handleMatchData`, the `close` and `error` handlers in `attach` and the search candidates, `bind`, `send`, `renderStatus`, `renderHealth`, `interruption`, `leave` | W1 may add `connection.js` for new connection UI |
| `webapp/index.html` | W3 (lobby markup) | W1: owns `#game-shell`, `#network-bar` and `#connection-failure`. W2: one onboarding element in the menu card. W3: buttons in `#mobile-result`. W4: `#progress-panel` in `#lobby-details`. Everyone: their own `<script>` tag before `game.js` | |
| `webapp/style.css` | W3 (lobby rules), W1 (mobile, HUD, touch, dialog and media-query rules) | W2, W4: new blocks appended under their own heading comment | |
| `webapp/settings.js` | W3 | none | W4 puts the skin picker in a new `progress.js`. W2 puts onboarding in a new `onboarding.js` |
| `webapp/text.js`, generated `content.js` | frozen | none | |
| `webapp/startup.js`, `menu-flights.js`, `peer-config.js`, `vendor/`, `stockfish/` | frozen | W3: new button ids in `startup.js` | No backend or signaling changes |
| `webapp/art/` | frozen existing files | anyone: new files | |
| `web/test/browser.mjs`, `smoke.mjs`, `mobile.mjs`, `touch.mjs`, `peer.mjs`, `presentation.test.mjs` | W1 | anyone: new helpers in `browser.mjs`, one import and call line in `smoke.mjs` or `peer.mjs` for each new module | |
| `web/test/flight.mjs` | W2 | none | |
| `web/test/history.mjs`, `network.test.mjs` | W3 | W1: connection cases in `network.test.mjs` | |
| `web/test/solo.mjs`, `server.test.mjs`, `dom-fixture.mjs` | frozen | anyone: new fixture helpers | |
| `core/src/test/...` | owner of the class under test | anyone: new test files | |
| `README.md` | the topic owner for each section: Mobile play and connection paragraphs (W1), Flight School (W2), Online matchmaking and rooms and Play (W3), a new Progression subsection (W4) | | |
| `AGENTS.md` | integration | anyone: corrections to facts their own change made wrong | |
| `.github/workflows/pages.yml`, `build.gradle` files, `gradle.properties` | integration | none | Hook new tests into existing tasks instead |
| `tools/generate-sounds.py`, `assets/sounds` | frozen | W4: one optional medal sound | |

Start order:

- W1, W2, W3 and W4 can all start immediately from `fm/fc-01-coordinator`. The
  boundaries above make parallel work safe. W1 and W3 split `network.js`,
  `index.html`, `style.css`, `PeerMatch` and `PeerGame` by region. W2 and W4
  split Flight School through the `FlightSchool.Listener` hook and the separate
  `progress` namespace.
- The integration job merges in this order: W1, W3, W2, W4. W1 goes first
  because it may change the protocol and owns the shared test harness. W3 builds
  on `network.js` and `PeerMatch` after W1's reliability work. W4 connects its
  hook after W2's Flight School changes. If W1 bumps `PeerProtocol.VERSION`,
  that is the final protocol version, and W3 must not bump it again.
- A worker who needs to edit outside their boundary reports `needs-decision`
  instead of making the edit.

## Integration verification plan

The integration job (fc-06) merges the branches in the order above and resolves
conflicts according to the ownership table. Then it runs:

1. `./gradlew build` (core tests, `:web:networkTest`, desktop packaging and the
   production `:web:dist`).
2. `./gradlew :web:browserTest`, headless Chromium with `CHROME_BIN` if needed.
3. `npm ci --prefix web --ignore-scripts`, then `./gradlew :web:peerTest`.
4. `./gradlew :lwjgl3:run --args=--smoke-test` when a display is available
   (open it only on an empty workspace 6 or higher, then close it). Report it as
   not run otherwise.
5. A production web build check: serve `web/build/dist` with `:web:run`,
   confirm relative asset paths below `/flappy-chess/`, check that
   `content.js` is present, and compare the size of the distribution with the
   coordinator baseline. Note any growth over 5%.
6. A genuine first-time-player session with fresh browser profiles, one desktop
   and one phone-sized (390x844 touch): open the site, follow the first-time
   recommendation through the pawn lesson, return to the lobby, create a room,
   share and join it from the second profile, play to a finished result, use a
   rematch, and share the result. Record every friction point.
7. Before and after screenshots. The before set is in
   `/home/amicablepigeon/Projects/firstmate/data/captain-files/flappy-release/before/`.
   Capture the after set at the same sizes and screens into `.../after/`, with a
   short comparison note.
8. A check that `CLASSIC` skin defaults, frozen record keys and old invite
   links still work from a profile seeded with pre-pass data.

Record each suite result at `/home/amicablepigeon/Projects/firstmate/data/test-baselines/flappy-chess/<sha>.md`.
A failing test is investigated and fixed, never skipped or weakened. Any
failure that remains is reported with the test name, the cause if known, and
what was attempted.
