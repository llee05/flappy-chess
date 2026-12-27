# Flappy Chess refinement pass

Branch all six workers from the committed tip of `fm/fr-01-coordinator`.
The common starting point is GitHub `main` at `be823bfcef336551176de4d2e3f1a78beaeba4e1`, verified on 2026-12-27 against [the merged release pass](https://github.com/llee05/flappy-chess/pull/38).
Read [AGENTS.md](../AGENTS.md), [README.md](../README.md) and the [previous release contract](release-pass-plan.md) for the shipped behavior.
This document replaces the earlier worker numbers and ownership assignments.

Refine existing features only.
Keep flying, opposed gravity, physical deliveries, standard chess, original artwork, palette and pixel scale.
No new modes, cosmetics, achievements, abilities, progression, accounts, backend, paid services or runtime dependencies.
Use existing systems throughout.
Only fr-08 integrates and submits one reviewed change.
The coordinator adds measurement code under test paths and documentation only.
No production interface needs to change before work starts.

## Carryover from the merged release

The final corrective section and remaining-concerns list take precedence over the earlier provisional plan.
There were no review or comment threads with additional requirements.

| Open concern | Owner and reproduction | Done when |
| --- | --- | --- |
| Online phone bar shows P1/P2 and keyboard keys | W3 owns the result on screen. W2 supplies device-appropriate status from `PeerMatch.status` through `PeerGame.presentNetwork`. Both 568×320 peers showed the key string truncated beside the role badge. | On touch, both roles and both colors show appropriate status without keyboard or player-number instructions. Keep role, connection health, slow, away, recovery and rematch information. Verify desktop keyboard guidance still works. |
| Share result and Save PGN need scrolling | W3. Let a 1+0 online game expire with both players deciding. The local dialog fit, while the online score and votes caused 23 CSS px of overflow on **each** peer at 568×320. The dialog ended at y=310 and both action boxes at 318.19. | All four choices are fully visible, tappable and separated at scroll position zero on both peers, including after votes and swaps, with and without safe areas. Share fallback and PGN still work. |
| Native desktop skin persistence on Start was unverified | W5. A setup selection test does not exercise `startConfiguredMatch`, preferences flush and process restart. | Choose an unlocked nonclassic skin, start by keyboard and mouse in separate runs, verify the rendered bird, rematch, close, relaunch against the same isolated preferences and check setup and play again. Also check returning to Classic. |

Retain the fixes the release already made.
W2 covers pre-start retries, visible card feedback, replacement dials, repeated start until answered, third-player waiting and missing first packets.
W3 protects first-screen Play, the touch guard, nonrepeating result copy and touch lesson timing.
W4 protects nine-line desktop summaries.
W5 covers correct fresh/returning prompts, the existing setup picker and real progress after the lesson.
W6 covers denied or malformed storage and neighboring valid records.
Preserve the updated search wording, all share fallbacks, existing suite assertions and the corrected test sequencing.
A historical passing run or an old test timeout is not evidence about a new build.

## Shared baseline

Measured before any behavior change on the above main tree with test-only observers.
Raw outputs and 22 PNGs are in `/home/amicablepigeon/Projects/firstmate/data/captain-files/flappy-refinement/before/`.
See `index.md`, `core.txt` and `measurements.json` there.
Run heavy steps serially with at least 4 GiB available before each, including simulations and browser captures.
Record results in `/home/amicablepigeon/Projects/firstmate/data/test-baselines/flappy-chess/<full-sha>.md` and reuse a matching suite result for that commit.
Compare like-for-like runs and report noise, misses, outliers and regressions.
These observations do not replace any acceptance threshold.
Never weaken a test, timing bound, safety margin, medal requirement or quality check to make a regression pass.

### Flight and selection

Run `./gradlew :core:test` and read `system-out` in `core/build/test-results/test/TEST-com.example.flappychess.controller.{FlightMeasurementsTest,FlightTargetsCalibrationTest,PeerMatchTest}.xml`.
The coordinator foundation passed 297 core and 98 browser-free tests, with no skips.
`FlightMeasurementsTest` issues normal input at 60 Hz on untimed sessions and uses the existing bird controller for isolated weight trials.
Each tick in a sweep starts a separate attempt.
These are scripted windows, not estimates of human error rates.

| Probe | Observed on main |
| --- | --- |
| Unsteered E at ticks 0 through 60 from spawn | 29/61 select e2, 32/61 reach the king at e1. A delayed pickup can succeed on the wrong piece. |
| Pick e2 immediately, flap once and press E at ticks 0 through 90 | 55/91 e3 deliveries, 36 origin cancellations, 0 illegal drops retaining cargo in this window. Test off-file illegal drops separately. |
| Land on e1, hold D for 42 ± 6 steps, coast to rest and pick g1 | 13/13 correct. Mean absolute horizontal center error 11.88 px. |
| Same, release at 60 ± 6 steps near the target center | 1/13 correct. Mean absolute error 68.00 px. Late releases overshoot. |
| Release at cruise / at end of a dash after 30 steering steps | Coast in logical px. Empty 68.20 / 136.61, pawn 66.84 / 133.87, knight or bishop 62.74 / 125.66, rook 58.63 / 117.45, queen 54.53 / 109.24, king 51.79 / 103.77. |
| Both birds flap every 18 steps, White carrying e2 | One forced return, no chess move, 4 frozen steps and 28 total steps through recovery (about 467 ms). |

Keep the center-based 100 px cells, 50 px birds, mirrored tuning, bounds and 60 Hz step.
The shipped empty targets are 216 px/s travel, about 100 px per flap in 0.7 s and 252 px/s terminal fall.
The burst lasts 10 steps with 108 steps of cooldown from activation.
Coasting is also predicted by `BirdPilot` and replayed by `PeerMatch`.
Test both when changing flight.

### Flight School

`FlightTargetsCalibrationTest` runs the existing clean, no-reaction-delay input route with `BirdPilot` and an injected monotonic clock.
Both gravities completed with zero missed drops and zero avoidable bumps.
Use the measured times below in preference to older estimates in comments.

| Scored run | White ms | Black ms | Gold ms | Silver ms |
| --- | ---: | ---: | ---: | ---: |
| Dash | 650 | 650 | 1500 | 2500 |
| Weight | 2266 | 2266 | 6000 | 10000 |
| Recovery | 1316 | 1316 | 4000 | 7000 |
| Defend | 1000 | 1000 | 3000 | 5000 |
| Course | 5233 | 5233 | 15000 | 25000 |

This demonstrates reachability.
W5 must also record actual manual attempts, including misses, failures and retries, before drawing conclusions about difficulty.
Keep the existing calibration checks for gold headroom, silver margin and course totals.
Bronze rewards completion, gold requires a clean run, and the required recovery collision remains free.

### Connections and synchronization

A local test PeerServer and the vendored PeerJS client carried real WebRTC traffic with no external ICE servers.
Two side-by-side 568×320 pages ran inside **one** headless Chromium process group, sharing an origin and profile.
One connection of each kind is a reference point only.
The second entrant's click starts each interval, excluding their page navigation.
The open milestone is both pages reporting an open channel, readiness is both reporting game ready.

| Path | Both open | Both ready | Mismatched FEN samples | Max displayed active clock gap |
| --- | ---: | ---: | ---: | ---: |
| Friend room, 1+0 | 374 ms | 5570 ms | 0/120 | 1 second |
| Random, 5+0 | 3813 ms | 8220 ms | 0/120 | 0 seconds |

The invite became available in 143 ms.
The 120 animation-frame samples per connection cover the idle opening only.
Whole-second labels may straddle a tick.
On the friend channel all eight host pickup/cancel transitions reached both summaries in 24.2–63.4 ms, median 35.25 ms.
One sample saw unequal carriers for one frame.
The test signaling process ended late in this round while the established data channel stayed open.
Both peers still agreed on the timeout, score and simultaneous swap into round two.
No persistent divergence was seen in these samples.
Separate browser profiles, network stress and completed games remain integration checks.

`PeerMatchTest` adds repeatable subsecond measurements with independent clock origins, guest steering and one flap.
It samples the active clock after the command begins for fixed delays, and throughout joint play for jitter.

| Injected one-way delay | Reported RTT ms | Maximum absolute clock gap ms | Final guest-bird x gap px |
| --- | ---: | ---: | ---: |
| 0 ms | 17 | 9 | 0 |
| 100 ms | 200 | 0 | 0 |
| 300 ms | 600 | 0 | 0 |
| 1000 ms | 2000 | 0 | 0 |
| Repeating 180, 240, 160, 260, 200, 220 ms | variable | 42 | 0 |

The zero-delay case includes the simulation tick.
The fixed-delay runs had zero maximum positive guest clock lead.
Immediate displacement inside receive was zero in all five traces.
That metric excludes later per-update smoothing.
Check delayed boundary drops, promotions and history explicitly even when final x agrees.

### Browser performance and response

The baseline used a clean temporary preview compiled from main with the normal `BuildWeb` configuration and copied webapp, served below `/flappy-chess/` by `previewServer`.
Linux, JDK 17.0.21, Node 26.7.0, Chromium 155.0.8059.84, headless SwiftShader, precise heap reporting, no CPU or network throttling.
The machine was shared.
Use the same browser flags, sizes and sampling order in the evidence note.
No result here measures physical hardware latency, native LWJGL startup, GPU memory or public signaling.

Run `chrome-devtools-axi eval "$(cat web/test/measure-local.js)"` at a ready, newly loaded lobby.
It starts local play.
Collect three navigations per size in the same isolated browser, with the result at full precision saved outside the repository.
The first desktop launch used the default five minutes.
The remaining performance samples used one minute, all with no increment.
The table gives medians of three runs, with slow intervals counted across all three.
Start means the local click to the first rendered history FEN update.
Asset span covers the first request start through the final response end under `assets/`.
Each run saw 29 such resources totaling 600,309 encoded body bytes and 2,073,497 bytes across all resource entries.
This excludes the navigation document and on-demand solo engine.

| CSS size and DPR | Navigation to DOMContentLoaded | Start | Asset span | JS heap MB at lobby / board / end | RAF median / p95 | Intervals over 25 ms |
| --- | ---: | ---: | ---: | --- | --- | ---: |
| 1280×720, 1 | 340 ms | 4097 ms | 1470 ms | 20.37 / 15.56 / 14.92 | 16.7 / 33.3 ms | 41/360 |
| 390×844, 3 | 454 ms | 4303 ms | 1887 ms | 6.69 / 10.83 / 23.91 | 16.7 / 33.4 ms | 136/360 |

Heap values are snapshots in decimal MB subject to collection and prior navigations.
Animation intervals are the first 120 requestAnimationFrame intervals after the board update.
Neither implies a leak or a steady frame rate.

At 568×320 DPR 2 let the birds settle on the back ranks in a fresh 1+0 local game.
Run `chrome-devtools-axi eval "$(cat web/test/measure-input.js)"` three times, avoiding the low-time warning during sampling.
Use a fresh match for a repeat if necessary.
The probe alternates synthetic keyboard and touch-pointer input in balanced groups on the same viewport, measuring event timestamp to changed action feedback.
Each path produced 24 pickups and 24 cancellations with no missing or unexpected feedback.
Keyboard median / p95 was 10.45 / 17.1 ms and touch-pointer was 8.30 / 17.1 ms.
Count missing or unexpected messages separately, check the console for errors and retain all trials.
The small difference does not establish a faster device.
Use `touch.mjs` with real Chromium contacts for browser acceptance and report physical devices separately.

## Shared contracts

- Keep `PeerProtocol.VERSION` at 11, the bounded JSON and reliable ordered channel, host time controls, ready handshake, monotonic sequence and epoch checks, and existing links including old hashes and bare codes. Exercise main against the candidate in both roles. Report any proposed incompatibility, including changed field semantics or queue partition, to firstmate **before** implementing it. Mixed physics can also affect prediction. Check for visible corrections even when decoding succeeds.
- The host alone advances both birds, rules, clocks and results. A guest predicts movement only. Keep focus release local, host and guest visibility behavior, interruption and recovery notices, bounded retries before play, and a frozen match on disconnect. No migration, unagreed rematch or reconnect into an ended round.
- Keep the fixed 60 Hz step and catch-up cap separate from the monotonic chess clock. Charge the mover through promotion and focus loss. Add increment once after a completed legal move. Untimed replicas stay untimed. Use chesslib and the existing standard online chess policy, including a draw on timeout if the opponent lacks mating material. No custom rule variants.
- Keep the [saved data contract](release-pass-plan.md#local-save-and-progression-records), including `flappy-chess-settings`, `flight-school.v1.<DRILL>.<SIDE>.millis` and its browser prefix and type suffix, `progress.v1`, `skin.equipped`, `flappy-chess-progress`, `flappy-chess-skin`, sound, time and solo choices. Preserve schema 1, enum names, unknown fields and IDs, read-only newer records and lazy old-best migration. Never downgrade earned medals, unlocks or bests, including values derived from old records. Isolate corrupt entries and keep play available with storage blocked. Never clear a player's real profile.
- Reuse `FlightSchool.Listener`, `FlightRun`, `FlightTargets`, `ProgressRules`, `ProgressStore`, `BirdSkins`, the numbered `GameFeedback` stream, `MatchSeries`, `FlappySocial` and the existing browser harness. No second input, scoring, storage, lobby, rendering or signaling system. No additions to the set of rewards. Skins remain local, with no effect on hitboxes, flight, timing, rules or network traffic.
- Keep all player-facing writing in `assets/content/*.properties` via `GameContent`, generated `content.js` and `FlappyText`. Move any touched hardcoded copy verbatim. Prefer showing the appropriate existing catalog variant or removing duplicate presentation. Submit old and proposed wording for explicit approval before replacing approved text. Do not edit generated output. Preserve licenses, attribution and the original art and fonts.
- Each worker supplies focused commits, a failing-before reproduction where applicable, new behavioral tests, comparable measurements, evidence paths, limitations and commands with results. Report an out-of-area fix to its owner through firstmate. Preserve all current assertions and gates. Diagnose failures before rerunning. Intentional changes to expected behavior need a documented reason and equivalent or stronger coverage.

## Worker 1 - flight controls and feel (fr-02, large)

**Deliver.** Play both gravities on keyboard and touch. Trace acceleration, braking, reversal, dash release, weight changes and what square the center actually occupies on pickup or drop.
Distinguish a late press, an intentional cancel, a repeated event, a missed target and a forced bump.
Inspect glancing and swept contact, wall separation, recoil, hit stop, stun, cooldown and return.
Change only demonstrated sources of friction.
Keep momentum, the skill of steering and the existing weight order.
No snapping, automatic delivery or extra actions.

**Accept.** Compare both g1 releases, pawn timing sweeps, every load and repeated manual routes before and after.
A precision fix should improve the problematic case without losing the early approach or valid deliveries.
Preserve mirrored travel, one flap or dash per press, edge clamps, ownership, promotion locks, invalid-drop carry and single collision recovery.
Report a justified no-change decision if tuning harms those controls.

**Add tests.** Extend `BirbTest`, `DashWeightTest`, `BirbControllerTest`, `DashSessionTest` and `GameSessionTest` where relevant for boundary steps, repeated or interrupted presses, opposing keys, frame-rate independence, loaded bumps and recovery.
Run `:core:test` including AI and delayed peer replay.
Give W3 the failing input sequence for any browser event defect and retest it with real touch.

## Worker 2 - online reliability (fr-03, large)

**Deliver.** Stress old and new invites, failed dials and replacement, random pairing, cancellation, waiting third entrants, simultaneous offers and departure.
Exercise jitter, delayed and duplicated commands, lost initial start, hidden and suspended pages on each side, and signaling loss with a healthy channel.
Measure host/guest timing, corrections, move history, scores and terminal results.
Carry W3's mobile status requirement through the existing status producer and bridge using device context.
Keep slow and interrupted states distinct from ordinary role guidance.
Never parse rendered English to infer state.

**Accept.** Start only after both are ready, charge clocks once, reject stale input and preserve guest ownership through swaps.
Require agreement on promotion, flag fall including insufficient material, simultaneous matching and conflicting votes, interrupted votes and disconnects.
A matching vote starts one new epoch, conflicting votes start none.
Record first-attempt success, retries, connection distributions and persistent versus transient differences.
Keep the existing three-second interruption, two-second recovery, four-second warning and twenty-second heartbeat behavior under test.

**Add tests.** Extend `PeerMatchTest` and browser-free `network.test.mjs` for ordering, clock boundaries and retry state.
Exercise `retry.mjs`, `reliability.mjs`, `social.mjs` and `peer.mjs` with real channels, both roles, repeated runs and CPU load when safe.
Use only local signaling and preserve failure diagnostics and cleanup.

## Worker 3 - mobile layout and responsive UI (fr-04, large)

**Deliver.** Own both mobile carryovers end to end, coordinating ordinary status selection with W2.
Audit fresh and returning lobbies, settings, level and skin pickers, invite/search states, all modes, Flight School instructions and summaries, promotion, connection notices, results and sharing.
Improve board use and thumb placement without changing model coordinates.
Check focus order, accessible names, orientation and interrupted contacts.

**Accept.** Use the entire matrix below.
Keep Play on the first screen, no horizontal page scroll, unclipped status, square board area, safe insets, 12 px or larger pixel text, at least 44×44 targets, 8 px gaps and separation of Pick/drop from Flap.
Aim for 48 px on hold controls.
Keep the 450 ms dialog guard and reject fingers already down.
Keep both directions of multitouch, cancellation, no repeat and correct pad ownership after swaps.
Long secondary content may scroll only where necessary.
Measure actual board bounds separately from canvas height.

**Add tests.** Extend `layoutProblems` and `checkLayoutMatrix` in `mobile.mjs`, with `touchControls` and `presentation.test.mjs`.
Check each result button against all clipping ancestors and the safe viewport **before scrolling**, including votes and longer scores.
The current scrolling-parent exception alone misses the defect.
Test the online bar in normal and degraded states, both roles and desktop.
Give W2 an additive helper for peer coverage.

## Worker 4 - visual and sound feedback (fr-05, medium)

**Deliver.** Compare the menu, setup, board, school and result overlays.
Refine existing bird frames, carried sprite offsets, marker contrast, selection, legal diamonds, capture corners, last move, check, pickup, invalid drop, return, collision, stun and promotion.
Use the existing effects, timing and optional sound samples.
Keep coordinates and corners legible both under birds and at board edges.
Retain the 800×400 nearest-filtered raster, logical pick positions, palette and sprite scale.

**Accept.** Side-by-side captures at both desktop and touch scales show the piece, active square and legal choices clearly.
No alteration of input, status duration in game logic or hitboxes.
Preserve nine-line scored summaries above the portrait, reduced motion, silent play, one sound per numbered event, resource disposal, and the highlight colors the flight tests track.
Review W3's CSS results and send layout issues to W3.

**Add tests.** Extend `ActionFeedbackTest`, `PixelSpritesTest` and `GameRendererInputTest` for duplicate snapshots, event expiry, placement, frame and skin bounds and overlay alignment.
Compare paused frames in normal and reduced motion, verify mute and unavailable audio, and exercise graphical smoke and browser gameplay as part of validation.

## Worker 5 - onboarding, Flight School and progress (fr-06, large)

**Deliver.** Play the complete fresh path, returning path, pawn and six-piece lessons, all four drills and the course.
Remove redundant presentation without overwriting approved writing.
Check next steps, retries and gravity changes.
Compare clean pilot runs with first-try and practiced keyboard and touch attempts.
Record times and errors per gravity, including failed runs.
Keep thresholds unless evidence supports a change that preserves all existing awards and calibration requirements.
Recheck on integrated physics before finalizing any threshold proposal.

**Accept.** Verify all seven existing pairs against [the exact rules](release-pass-plan.md#medal-achievement-and-personal-best-identifiers).
Check FIRST_FLIGHT/SCARF, FIRST_MEDAL/GOGGLES, BOTH_GRAVITIES/FEATHER, COURSE_GRADUATE/CAP, CLEAN_COURSE/LAUREL, GOLD_SET/CROWN and ONLINE_MATCH/BOWTIE, including negative cases, locked fallback, equip, reload and swap.
Test both sides of every saved best and medal, no writes during migration, practice and failure isolation, and no lost records.
Prove native Start, rematch and process restart as described above with an isolated preferences directory.
A 30-frame smoke launch alone cannot exercise this path.

**Add tests.** Extend `FlightSchoolTest`, `FlightDrillsTest`, `FlightScoringTest`, `ProgressRulesTest`, `ProgressStoreTest`, `MatchSetupInputTest` and the lobby onboarding and progress tests where applicable.
Cover real persistence across two game instances plus an interactive native run.
Exercise `flight.mjs` and `progress.mjs` with pre-seeded and empty profiles.

## Worker 6 - performance, stability and compatibility (fr-07, large)

**Deliver.** Profile the baseline first, including Java allocations and browser resource timing, heap, frame gaps, input latency and long histories.
Inspect repeated `WebLauncher.describeHistory` work, HUD writes, board copies and search allocations as hypotheses.
Give W4 rendering findings with a measured reproduction.
Use the same preview and launch paths, plus native LWJGL and lower-performance hardware where available.
Label CPU throttling as emulation.
Audit startup and preferences when data is missing, unreadable, denied, null, throwing or unwritable.

**Accept.** Show a measured improvement for any optimization, preserve rendered and observed state, optional resources and startup below a repository path.
No clock, simulation, AI difficulty or rules changes for speed.
Verify all eight chess levels independently of all three reaction speeds, asynchronous UCI settings and cancellation, bounded fallback, legal physical delivery and frozen game over.
Verify checkmate, stalemate, repetition, half-move counter, promotion, en passant, castling, timeout and possible-mate material including lone king and K+N versus K+N.
Correct only demonstrated deviations from standard play.
Check storage recovery leaves valid neighbors and future data untouched.

**Add tests.** Extend `AiOpponentTest`, `StockfishEngineTest`, `ChessGameModelTest` and `ChessClockTest`, with new isolated cases for adjudication and optional storage.
Exercise `storage.mjs`, `solo.mjs` and browser-free preference and startup checks.
Compare initial and repeated frames and report environment, raw samples and variance.
Do not install machine-specific speed limits in CI.

## File ownership and dependencies

All six workers may **start immediately** on separate branches from the same coordinator tip.
None needs another worker's branch first.
Schedule heavy runs in waves as memory allows.
There is no need to stack branches.
Only cross-branch verification waits for the combined build.

| Worker | Size | Start | Combined check |
| --- | --- | --- | --- |
| W1 flight | Large | Now | W2 prediction and W6 pilot |
| W2 networking | Large | Now | W3 layout. W2 adds both-role touch-status tests on its branch. |
| W3 mobile | Large | Now | Verify W2's status change alongside W3's clipping and visibility tests. |
| W4 feedback | Medium | Now | W3 resizing and W5 summary lengths |
| W5 school | Large | Now | Recheck times with W1 flight and saves with W6 storage recovery. |
| W6 stability | Large | Now | Profile W4 rendering and W5 progress on the integrated build. |

This is the complete allowlist for restructuring existing files.
Java names denote their `.java` files in the packages in AGENTS.md.
Web scripts, styles and markup are under `web/src/main/webapp`, browser tests under `web/test`, and catalogs under `assets/content`.
Each row has one owner.
A nonowner may only add the specific new block listed in the last column, without changing existing lines, signatures or imports outside that block.
An empty grant means read-only for everyone else.
Send other changes to the owner.
New tests and small private helpers in the owned area are allowed.
Do not fork shared implementations.

| Existing files | Sole owner | Additive only for others or handoff |
| --- | --- | --- |
| `model/Birb`, `BirbController`, `GameAction`, `ChessController`, `LocalMatch` | W1 | W6 sends AI ownership issues to W1. No rules edits here. |
| `GameSession` | W1 | W2 may add a distinct replica helper at the end. W1 applies any required edits to existing input, clock or replica methods. W6 owns rule findings. |
| `PeerMatch`, `PeerProtocol`, `SessionSnapshot`, `MatchSeries`, `Postgame`, `PeerGame`, `PeerNetwork` | W2 | W3 gives W2 the touch-status cases. W2 owns the status branch and its Java wiring. W5 requests online recording changes through W2. |
| `network.js`, `connection.js`, `social.js`, `network.properties`, `match.properties` | W2 | Keep the DOM contract with W3. Preserve status for alerts and both rematch choices. |
| `index.html`, `style.css`, `mobile.js`, `MobileControls`, `mobile.properties`, `lobby.properties` | W3 | W2, W4 and W5 send layout requirements to W3. W1 owns feel, W3 owns pointer lifetimes, mapping and geometry. Existing bridge and DOM names stay usable. |
| `GameRenderer`, `PixelSprites`, `PixelFont`, `ActionFeedback`, `FeedbackAudio`, `ChessBoardView`, `GameFeedback`, `menu-flights.js` | W4 | W5 sends summary and preview cases, W6 sends allocation findings. W4 keeps square mapping and feedback event IDs stable. W3 owns all CSS. |
| `FlappyChessGame`, `MatchSetup`, `MatchSetupInput`, `FlightSchool`, `FlightRun`, `FlightTargets`, `FlightBests`, `FlightSchoolContent` | W5 | W1 and W6 send lifecycle findings to W5. W4 owns setup and school drawing. W5 alone may propose target adjustments. |
| `ProgressRules`, `ProgressStore`, `ProgressStorage`, `BirdSkins`, `WebProgress`, `BrowserProgressStorage`, `onboarding.js`, `progress.js`, `flight-school.properties`, `onboarding.properties`, `progress.properties` | W5 | W6 owns the storage audit and provides corrupt and denied-store fixtures. W5 fixes progression-specific defects here. |
| `ChessGameModel`, `ChessClock`, `AiOpponent`, `ChessEngine`, `ChessSearch`, `StockfishEngine`, `UciProcess`, `BirdPilot`, `BrowserStockfishProcess` | W6 | Keep pilot inputs physical. W1 shares flight findings. W2 checks timeout and promotion replication. |
| `WebLauncher`, `BrowserPreferences`, `BuildWeb`, `Lwjgl3Launcher`, `startup.js`, `settings.js` | W6 | W5 may append an isolated school helper to `WebLauncher`. W6 alone changes existing lifecycle and per-frame calls. Preserve setup, mode routing, storage keys, assets and signals. |
| Java tests for an owned class | Same owner as class | Other workers may add separate test classes. For combined coverage, `GameSessionTest`, `DashSessionTest` and `DashWeightTest` belong to W1, `GameFeedbackTest` to W4, `SkinNeutralityTest` and school tests to W5. |
| `peer.mjs`, `retry.mjs`, `reliability.mjs`, `social.mjs`, `network.test.mjs`, `social.test.mjs`, `history.mjs` | W2 | W3 may add one import and call to a new layout check in `peer.mjs`. W5 uses `progress.mjs`. |
| `mobile.mjs`, `touch.mjs`, `presentation.test.mjs` | W3 | W1 may append a distinct exported touch comparison helper. W3 connects it. |
| `flight.mjs`, `progress.mjs`, `onboarding.test.mjs`, `progress.test.mjs` | W5 | Preserve flight helper exports and agreed sprite detection with W4. |
| `solo.mjs`, `storage.mjs`, `server.test.mjs` | W6 | W5 supplies progress fixtures. |
| `browser.mjs`, `dom-fixture.mjs`, `smoke.mjs`, `text.test.mjs`, `ContentCatalogTest` | fr-08 | All workers may append a distinct helper or test case and add one import and invocation per new module in `smoke.mjs`. No edits to existing assertions or waits. |
| `README.md`, `AGENTS.md`, build files, workflows and this plan | fr-08 | Workers report documentation deltas for integration. Only correct factual errors in AGENTS.md. No build or workflow changes planned. |

Freeze the baseline probes and measurement scenarios, including the existing calibration and peer traces.
Add tests alongside them.
All unlisted files stay unchanged, including protocol identifiers, reward enums, `SoloSettings`, `MatchSettings`, catalog loaders, peer configuration, vendor code, art, fonts, audio assets and generators.
Tune existing sound feedback in the view layer.
If an otherwise necessary change crosses an ownership or compatibility boundary, route it through firstmate.

## Integration verification plan

**fr-08** reviews worker measurements and focused diffs, then combines W1, W2, W3, W4, W5 and W6 in that order.
This is a merge order only.
Resolve overlapping test imports and calls explicitly.
Review W1 flight against W2 prediction and W6 pilot, W2 status against W3 presentation, W3 layouts against W4 art, W5 calibration against W1 physics, and W5 persistence against W6 startup.
Recalculate any proposed target changes on the combined tree.
Check no player-visible strings escaped the catalog and no approved writing changed without permission.

### Automated checks

1. On the combined SHA use the checked-in wrapper from the repository root, Java 17, Node 22+ and Chromium.
   Check the suite log for this exact commit.
   Gate each heavy command on available memory and run one at a time.
   Use `--no-daemon --no-parallel --max-workers=2` when resources are limited.
2. Run `./gradlew build :web:networkTest`, then `./gradlew :web:browserTest` with `CHROME_BIN` if needed.
   Check the static output under `/flappy-chess/`, relative script and asset URLs, `content.js`, WebGL, optional sound and the on-demand engine.
   Compare file and requested-byte totals separately.
3. Run `npm ci --prefix web --ignore-scripts --no-audit --no-fund` followed by `./gradlew :web:peerTest` with local signaling and actual independent Chromium profiles.
   Retain browser logs, the first failure and the exact reproduction.
   Repeat the stressed cases independently of a clean suite.
4. Run `./gradlew :lwjgl3:run --args=--smoke-test` and verify 30 rendered frames and exit.
   Prefer a private headless display.
   Use the designated empty-workspace launcher for any visible native run on an unused Hyprland workspace numbered at least 6, without switching views.
   Close owned windows and processes afterward.
5. Run the same baseline traces and probes on the combined build.
   Report before and after distributions, denominators and deltas, missing hardware coverage, remaining issues and reproduction steps.
   Keep timed failures visible and fix causes.
   Do not extend a timeout, skip a case, soften an assertion or retune a target to obtain green checks.

### Responsive matrix and evidence

Use `LAYOUT_SIZES` in `web/test/mobile.mjs` as the source of dimensions, DPR and touch mode.
Each paired entry below includes the transpose.

| Type | CSS pixels | DPR |
| --- | --- | --- |
| Phones, both orientations | 320×568, 375×667, 412×915 | 2 |
| Phones, both orientations | 360×640, 390×844, 430×932 | 3 |
| Tablets, both orientations | 768×1024, 820×1180 | 2 |
| Desktop windows, listed orientations only | 1280×720, 1366×768, 1920×1080, 700×900 narrow | 1 |

Check all 20 sizes and document results per screen, including **568×320** and **390×844**.
Cover both visitor states, secondary menus and waiting cards, local, solo, online, school, promotion and all result states.
Repeat phone checks with the harness's safe-area overrides and with zero insets.
Include focus release, rotation mid-touch, held-finger guard, cancellation and two independent contacts.
Verify no clipping against the dialog's own visible rectangle even when the parent can scroll.

Save matching after captures in `/home/amicablepigeon/Projects/firstmate/data/captain-files/flappy-refinement/after/`.
Repeat the before set of fresh lobby, local gameplay, pawn lesson and timeout result at 1280×720, 700×900, 390×844, 844×390 and 568×320, plus both 568×320 online roles during play and results.
Use the same scale and initial scroll position and compare the images visually.
Include board size, control bounds, overlap, text, animation state and WebGL errors in the notes.

### Manual release rehearsal

1. Use fresh isolated desktop and touch profiles.
   Follow the recommendation, deliver e2 to e3 or e4 and d7 to d6 or d5, retry, take each next step from a completed lesson and revisit the lobby.
   Try the chess-moves lesson, switch gravity and complete and retry each scored drill and the course.
   Reopen with a returning profile and separately with legacy bests, a future schema and unavailable storage.
   Check unlocks, bests, no destructive writes and native skin persistence after a full restart.
2. Finish games **from the standard start** locally, against the computer and online in two real browsers.
   Use normal bird controls, make legal moves with both sides and reach an adjudicated result in each.
   Record moves, result, clocks, score and exported PGN.
   For a repeatable cooperative mate fly f2-f3, e7-e5, g2-g4, d8-h4.
   Play the solo game through to its own genuine result.
   A seeded endgame or an idle timeout alone cannot establish full-match coverage.
3. Create and share a friend invitation, join in the second profile, exercise bare and old links plus share denial, then repeat pairing through random search including a waiting third player.
   Compare host and guest move, carrier, clock and result after each delivery.
   Test simultaneous keep and swap, conflicting choices, held input across a new epoch, and another move after swapping.
   Verify both share and PGN, with no room code or identity in result sharing.
4. Separately use the existing test-position path for promotion, lost focus, flag fall with and without opponent mating material, checkmate and draws.
   Delay guest input near a square boundary, hide and suspend each peer, interrupt promotion and voting, cut signaling and the data channel independently, and verify messages, freeze and clean return to lobby.
   Repeat with main and candidate alternating as host.
5. Play on keyboard and actual touch hardware where available.
   Try both approach timings, rapid reversals, dash, light and heavy cargo, bump recovery and edges.
   Inspect markers and sound in normal, muted and reduced-motion play.
   Record native and mobile hardware not exercised.

Only the integration job submits the single reviewed pull request with measurements, limitations, manual instructions and evidence.
Inspect GitHub Actions on its latest pushed SHA, diagnose failed jobs and confirm required checks pass before recommending merge.
