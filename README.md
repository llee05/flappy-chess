# Flappy Chess

A desktop and browser libGDX chess game controlled by two flying birds.

![Pixel-art board, animated birds, and retro HUD](docs/pixel-art.png)

## Run and develop

Building requires a Java 17 JDK and Node.js 22+ for the browser-free unit tests.
Running the desktop version also requires a
graphical desktop and OpenGL support. Java 17 and the Linux graphics libraries
were already installed on the development machine.
The checked-in Gradle wrapper downloads Gradle and all Java/native dependencies;
no global Gradle, Maven, JavaFX, or Android SDK installation is needed.

```sh
cd /home/amicablepigeon/Projects/flappy-chess
./gradlew :lwjgl3:run
```

On Windows, use `gradlew.bat` instead of `./gradlew`.

```sh
./gradlew build                 # Compile, test, and package desktop + browser
./gradlew :core:test            # Run game logic/input tests without a display
./gradlew :lwjgl3:installDist   # Create a launcher and dependency directory
./gradlew :lwjgl3:run --args=--smoke-test  # Render 30 frames, then exit
```

The installed launcher is `lwjgl3/build/install/flappy-chess/bin/flappy-chess`.
ZIP/TAR distributions are in `lwjgl3/build/distributions/`. They include assets
and dependencies but require Java 17. Tests are reported at
`core/build/reports/tests/test/index.html`.

In IntelliJ IDEA, open this directory as a Gradle project, select JDK 17 for the
project and Gradle JVM, and use the shared **Flappy Chess** run configuration.
In VS Code, install the workspace's recommended Java/Gradle extensions and use
the supplied run/debug configuration or build/run tasks. Linux desktop is the
validated desktop target; browser play is validated in Chromium.

## Browser and online play

The browser version supports solo play, local play on one device, online random
matchmaking, and invite-link rooms over WebRTC. Players need a touch screen or
keyboard and a WebGL-capable browser, with no Java installation. The desktop
launcher supports solo, local play, and Flight School.

### Mobile play

Open the same browser game on a phone or tablet. Touch devices and narrow windows
automatically show a square board with readable clocks and controls outside it.
Portrait puts the clocks above the board and the controls below it. Landscape
phones keep the board at full height, with the clocks, Lobby, Sound and lesson
on the left and the pads on the right. The layout respects display cutouts and
the browser's changing toolbar height.

Hold **◀ / ▶** to steer, tap **Flap** once per flap, and tap **Pick / drop** to
carry a piece or deliver it to a legal destination. You can steer and flap with
multiple fingers at once. **Pick / drop** never sits beside **Flap**, so a
missed flap does not drop a piece. Tap **Dash** for a short horizontal burst. White flaps up; Black flaps down. Solo and online games use
one pad for your bird, including when colors swap. Local games and Flight School
show a pad for each player.

The in-match HUD shows the two clocks, Lobby and Sound controls, and the current
Flight School instruction. Promotion and result choices still
use temporary touch dialogs; a dialog ignores a touch that began before it
appeared or lands in its first moment, so a flapping finger cannot press
**Play again** by accident. Controls do not zoom on double tap or select text. Clocks keep running while the page is unfocused.
Interrupted touches, screen rotation, and focus loss release held controls; they
do not pause clocks.

Chromium phone and tablet emulation is covered by the browser checks below.
Gameplay feel and browser-specific behavior should also be assessed on physical
Android and iOS devices before a mobile release.

### Online matchmaking and rooms

To play a random opponent online:

1. Open the game and choose **Play** to find a random online match.
2. Wait in the matchmaking queue while the game claims or joins an open signaling
   slot, or choose **Cancel search** to return to the lobby. **Invite a friend
   instead** leaves the queue and creates a private room in one step.
3. When two players are paired, either player may be assigned White (host) or
   Black (guest) with a standard five-minute clock and no increment; the clock
   starts when both boards are ready.

To play a friend with a private invite link:

1. Open the game, choose **Challenge a Friend**, then **Create a room**. The room
   card shows your clock and each waiting state: waiting for your friend, friend
   connecting, and both players ready.
2. Choose **Share invite** to send the invite through your device's share sheet.
   Without one, the invite text and link are copied; without clipboard
   permission, the link is selected for copying by hand. **Copy room link**
   copies only the link. Keep the page open.
3. Your friend opens the link and taps **Join friend** on the invitation card;
   **Not now** returns to the full lobby. The join field also accepts a bare room
   code, any invite link, or a pasted invite message. The creator plays
   White and the guest plays Black in round one; the clock starts when both boards are ready.

Online, either keyboard layout controls your own bird: A/D or Left/Right,
Space or Up, S or Down to dash, and E or Enter. Your opponent controls their own bird. Chess moves,
legal targets, carried pieces, promotion, clocks, and results synchronize from
the host. After game over, the result screen shows the result, its reason, the
move count, the series score from your side, and both players' rematch choices.
Both players choose **R / Again** to keep colors or **X / Swap** to exchange
colors, and each sees what the other chose. Both must choose the same option to
start the next round. Scores follow players: one point for a win, half a point for a draw.
Local series use the same choices; Player 1 keeps A/D, Space, S, E even when Black,
and Player 2 keeps the arrow keys and Enter. Disconnection freezes
the match and offers a return to the lobby. The dialog says why: the opponent
left, stayed in another tab or app too long, the network route failed, or this
tab was in the background when the match ended. There is no match recovery or host
migration. While connecting, before a match starts, a friend whose connection
fails retries twice and the room creator keeps the room open for them. Host flight and clocks continue from a monotonic timer when rendering
stops in a hidden tab, including ordinary one-second background timer throttling.
If the host stops running for more than three seconds (for example, mobile app
suspension), flight pauses and both players see **Host interrupted**. The guest
shows this notice when host snapshots stop arriving. On the host's return, a
two-second recovery notice gives both players time to release controls; old held
inputs are discarded and flight resumes automatically. Clocks continue throughout,
including the suspended interval, and can expire normally. The board shows when
your opponent switches to another tab or app. After four seconds without a
reply, the connection badge reads **UNSTABLE** and a countdown shows when the
match will end; a connection silent for more than twenty seconds still ends the match. A suspended device can only
update its own display when the browser runs again.

The host is trusted to run the rules and clock, so rooms are intended for
friends rather than ranked competitive play. Guest movement is predicted
locally and reconciled with host snapshots; the opponent's movement is smoothed.

Build and serve locally using the Java 17 JDK:

```sh
./gradlew :web:run
# Open http://localhost:8080; Ctrl+C stops the server.
./gradlew :web:run -PwebPort=8088  # Optional alternate port
./gradlew :web:dist               # Build static files without starting a server
```

The distribution is `web/build/dist/`. Serve the entire directory over HTTP;
opening `index.html` directly with `file://` will not load browser assets.
The start screen shows both players' controls. Arrow keys and Space are captured
by the game, and losing focus releases held input. Clocks continue while the
game is unfocused. Press Escape to leave the match and return to the menu.

Browser checks require Node.js 22+ and an installed Chromium or Chrome:

```sh
./gradlew :web:browserTest
npm ci --prefix web --ignore-scripts  # Install the test-only local PeerServer
./gradlew :web:peerTest
# If your executable is named google-chrome:
CHROME_BIN=google-chrome ./gradlew :web:browserTest
```

`./gradlew :web:networkTest` runs the lobby, online readiness, presentation, and
HTTP header unit checks using Node.js, without Chromium or a signaling server.
They also run in the normal `check` and `build` tasks; HTTP header checks use
the Java 17 JDK.

The local-play smoke check uses Chromium's DevTools protocol without npm
dependencies. It loads the game under `/flappy-chess/`, exercises pickup/drop,
keyboard input, coasting after focus loss, resizing, WebGL, and returning to the
start screen. Mobile checks use real touch events and check the lobby, local,
solo and online screens at every release size (phones in both orientations with
notch insets, tablets and desktop windows) for overlap, clipping, safe areas,
horizontal scrolling and 44px targets. They also verify simultaneous steering/flapping, single-press flaps, cancelled
touches, focus release, legal delivery, setup, results, and color swaps.
The peer check uses a local signaling server and real WebRTC data
channels between a desktop host and a touch-controlled phone guest, verifies
random matchmaking (pairing two players while a third continues searching, plus
cancelling a search), exercises moves from both players, rejects a
third player from an active invite room, and verifies disconnect and missing-room feedback.
Reliability checks emulate background and frozen tabs on either side, a
promotion and a rematch request interrupted by a departing player, and the
connection warnings. It does not
contact public signaling or TURN services. Screenshots are saved under
`web/build/reports/browser/`. Browser checks are separate tasks and both run in CI.

### Connection services

The vendored [PeerJS](https://peerjs.com/client/getting-started) client uses
PeerServer Cloud for room discovery/signaling and its default STUN/TURN servers
for NAT traversal. Match traffic uses an encrypted WebRTC data channel between
players, relayed through TURN when a direct connection is unavailable. The
static game therefore runs on GitHub Pages without your own match server, but
online connections depend on these external services and the players' networks.
No camera or microphone is used.

Site owners can edit `web/src/main/webapp/peer-config.js` before building to
configure their own [PeerServer](https://github.com/peers/peerjs-server) and ICE
servers. Both players must use the same signaling service. For example:

```js
window.FLAPPY_PEER_OPTIONS = {
  host: 'signal.example.com', port: 443, path: '/peerjs', secure: true,
  config: { iceServers: [
    { urls: 'stun:stun.example.com:3478' },
    { urls: 'turn:turn.example.com:3478', username: 'issued-user', credential: 'issued-token' }
  ] }
};
```

These values are public browser configuration. For production TURN credentials,
use a service that issues short-lived tokens rather than embedding a private
permanent secret. HTTPS is required on deployed sites; localhost HTTP is suitable
for development. A localhost invite works on the same machine; share the
deployed address, https://flappychess.meme, when inviting someone elsewhere.

## Publish on GitHub Pages

The [Pages workflow](.github/workflows/pages.yml) builds and tests pull requests.
Pushes to `main` also publish the browser distribution after the tests pass.

1. In the GitHub repository, open **Settings → Pages**.
2. Under **Build and deployment**, set **Source** to **GitHub Actions**.
3. Push these commits to `main`, or run **Build and publish browser game** from
   the repository's **Actions** tab after the workflow has been pushed.

The game publishes at <https://flappychess.meme>; the deployment job reports
the URL too. The custom domain is set in the repository under **Settings →
Pages**, with Cloudflare DNS-only records pointing the domain at GitHub Pages;
old `https://llee05.github.io/flappy-chess/` links, including `#room=` invite
links, redirect there. The build uses relative asset URLs so it works both at
a project-site path such as `/flappy-chess/` and at the domain root. The
workflow publishes static files and requires no application server or extra
secrets. GitHub Pages serves both local and online modes. PeerJS handles
signaling and WebRTC handles match traffic separately from static hosting.

If a push replaces the game with the README, check **Settings → Pages → Build
and deployment → Source** and select **GitHub Actions**. **Deploy from a branch**
runs GitHub's built-in Jekyll publisher against repository files, which can
replace the compiled game. A successful manual game deployment does not change
that setting. The game workflow checks the publishing source before deploying
and reports the settings link if it needs changing. Once the source is correct,
pushes to `main` deploy automatically after checks pass; allow the workflow to
finish before visiting the updated game.

## Play

Choose a time per side and a bonus per completed move in the browser lobby.
Choices range from one to sixty minutes, with increments up to sixty seconds,
or **Untimed practice** with no clock. The default is five minutes with no bonus.
The online room creator chooses the time control for both players, while random
matchmaking uses the five-minute default, and rematches
keep the match's time control. The browser remembers your last choice. Flight School starts in untimed practice.

The desktop opens a **New match** setup screen. Use **Up/Down** or **Tab** to
select an option, **Left/Right** or **Space** to change it, and **Enter** to start.
The highlighted choice shows keyboard focus. You can also click choices and **Start**.
The **Skin** row previews the classic bird and each skin you have unlocked; starting
the match saves the choice. Match setup cannot be reopened during play.

For solo play in the browser, choose **VS AI**, then pick a chess level; the game
starts straight away. The picker preselects your last level, and **Back** or
Escape returns to the menu. The level, your color and flying skill are also in
**Settings → Solo opponent**, which stays in sync with the picker. Both keyboard layouts control your bird. The computer
must fly to a piece, pick it up and deliver it through the same physics and
legal-move checks as a human. The browser runs a separately bundled,
single-threaded Stockfish 19 WebAssembly engine in a Web Worker. Choose from
eight chess levels, weakest to strongest: Egg, Hatchling, Sparrow, Pigeon,
Raven, Hawk, Eagle, and Phoenix (full-strength Stockfish). Flying skill changes reaction speed and flap spacing, while gravity,
acceleration and speed remain identical. Thinking and flying both use clock
time. Rematches keep the difficulty settings, and **X** swaps your color with
the computer while preserving the series score. If the browser engine cannot
load, returns an invalid move, or times out, play continues with the bounded
built-in search, a **Backup AI** badge appears, and the accessible solo status
reports `FALLBACK`. The desktop version uses that built-in search for all eight
mapped levels and does not bundle a native Stockfish executable.

The browser distribution adds about 1.84 MB for the Stockfish JavaScript loader,
WebAssembly engine, and GPLv3 licence. Stockfish remains a separate UCI program;
its exact build, checksums, licence, and corresponding-source links are documented
in [`web/src/main/webapp/stockfish/README.md`](web/src/main/webapp/stockfish/README.md).

Choose **Flight School** in the browser for an untimed lesson. Fly to White's E2 pawn, pick it up, and
deliver it to E3 or E4, then practice Black's reversed gravity with D7 to D6 or
D5. The lesson highlights the target pawn and allows retries and cancelled
pickups. After both deliveries, the lesson offers a first real match:
**Enter** or **Play local** starts a regular local match, **C** or **Computer (easy)**
opens a solo match against the easiest chess and flying levels, and **I** or
**Invite a friend** returns to the lobby with **Create a room** ready. The computer
and friend matches start from the lobby's own controls, and the easy choice is not
saved over your solo settings. **R** repeats the lesson.

Until the pawn lesson is recorded as finished (the `FIRST_FLIGHT` achievement in
the local progress record), the lobby shows a short **New to Flappy Chess?** card
with **Start Flight School** and the controls for the input you are using. It is
never a modal, and every mode stays one tap away. Returning players see only the
**How chess pieces move** link, which opens the chess moves lesson below.

Flight School also has four independent skill drills. **Tab / Next drill** cycles
between the pawn lesson, dash timing, heavy cargo, bump recovery, defending a
delivery, the combined course, and the chess moves lesson. **1–7** select them
directly on a keyboard. **R / Retry** instantly resets
the current exercise, including after a missed target or a ram. **F / Flip gravity**
restarts a drill with the other bird. Either keyboard layout controls the training
bird; touch drills use one control pad. The pawn lesson keeps its two-player controls.

- **Dash timing:** cross the highlighted D1 (White) or D8 (Black) square during an
  active dash. Crossing without a dash, or passing the target, ends the attempt.
- **Heavy cargo:** pick up the rook at D2 / D7 and legally deliver it to F2 / F7,
  then repeat with a queen. Both use their normal match weight and flap strength;
  the instructions compare a light pawn with a heavy queen.
- **Bump recovery:** a real ram knocks the carried pawn back to D2 / D7. Recover
  after the stun, pick it up again, and deliver to D3 / D6.
- **Defend the delivery:** keep the pawn carried, evade the incoming leftward ram,
  then deliver to D3 / D6 once the instruction confirms the ram has passed.

The drills start untimed and use ordinary match physics, collisions, and legal
moves. **T / Start scored run** opts the current drill into scoring; **T / Untimed
practice** switches back. Scoring starts on entry or retry, continues through focus
loss, and freezes on success or failure. The result shows elapsed time, clean
deliveries, missed drops, and avoidable bumps. A delivery is clean if no illegal or
wrong-target drop or avoidable bump spoiled it since the previous delivery.
Cancelling a pickup is free. The recovery drill's required cargo-dropping impact
is also free; other impacts count. Mistakes do not add artificial seconds.

**6** or **Next drill** after Defend selects a short **combined course**: dash,
rook and queen, recovery, then defend. Each leg starts automatically and keeps
the same gravity direction. In scored mode its timer and counts carry across all
four legs; **R / Retry** restarts the whole course with one press or tap.

**7** or **Next drill** after the course selects the unscored **chess moves**
lesson for players new to chess: one legal move each with a pawn, knight, bishop,
rook, queen and king. The instruction explains how the piece moves; pick it up
and the board's legal-target diamonds (and red corners for captures) show every
square chesslib allows. Illegal drops keep the piece carried, and each legal move
starts the next piece. **F** flips it to Black's side and gravity, and **R**
starts again from the pawn. Experienced players can skip it entirely.

The fastest successful scored run is saved locally for each drill/course and
gravity direction, separately from other exercises. Failed and practice runs do
not replace records. Desktop and browser use the existing device preferences;
records are not shared online. If storage is unavailable, records last for the
current visit. The original two-bird pawn lesson remains untimed.

Their marked targets and result screens show the success or retry condition.
The desktop can launch the same school directly:

```sh
./gradlew :lwjgl3:run --args=--flight-school
```

Pickups and deliveries have small pixel bursts and a brief piece animation;
captures get a larger gold burst. Invalid drops flash the destination, with legal
targets left visible. Quiet sound
effects accompany flaps, pickups, deliveries, captures, midair bumps, invalid actions, check,
and the first 30-second warning for each player. **M** toggles sound. **Escape** returns to the browser lobby or exits on desktop;
touch players can use **Lobby** and **Sound** in the match header. Setup, help,
review, and export shortcuts are unavailable during play. Board feedback remains visible.

The previous move's origin and destination stay highlighted on the board. Move,
capture, and PGN data are still recorded by the game, but the HUD
does not expose the move log or review actions.

Every finished browser round shows the result, its reason, the move count and the
series score. **Play again** and **Swap colors** start the next round, **Share
result** shares a plain-text summary with a link to the game (through the share
sheet, the clipboard, or selected text), and **Save PGN** downloads the game.
Shared results never include room codes or names.

Dash bursts horizontally for ten physics steps, with a 1.8-second cooldown from activation.
Hold a direction to choose it, or dash in your current travel/facing direction.
The small bar below each bird fills when dash is ready. Dashing rams hit harder;
bumps end the burst. Stun and promotion block dash.
Carried pawns stay light; knights/bishops, rooks, queens and kings progressively
slow horizontal travel and flap strength while increasing gravity and fall speed.
Delivery, cancellation and bump drops restore normal flight.

Both birds move continuously, with opposite gravity. Fly the active player's
bird over a piece, pick it up, then carry it to a highlighted legal destination.
The bird's center determines its board square. Dropping back on the original
square cancels the pickup; an illegal destination keeps the piece carried.
Ramming the other bird in midair triggers a brief impact freeze, screen shake
(in the browser, disabled when reduced motion is preferred), feather bursts,
and layered bump audio; knocking a carrying bird loose adds a bigger shockwave,
circling stun stars, a `DROPPED!` callout, and returns the piece in a visible
arc back to its starting square without completing a move.

In local play, layouts stay with players after color swaps. In solo and online
play, either layout controls your own bird.

| Action | Player 1 (starts White) | Player 2 (starts Black) |
| --- | --- | --- |
| Move left/right | A / D | Left / Right |
| Flap against gravity | Space | Up |
| Dash | S | Down |
| Pick up / drop | E | Enter |

Promotion: **Q** queen, **R** rook, **B** bishop, **N** knight.
After a game ends, **R / Again** keeps colors and **X / Swap** swaps them.
Timed matches charge the active player's clock during promotion and while the
window is unfocused. The bonus is added only when a legal move is complete,
including the promotion choice. Invalid drops and cancelled pickups add no time.

Automatic material draws and timeout results use the same possible-mate material
policy: K+N versus K+N remains playable, while a lone king cannot win on time.

### Progression and bird skins

Each finished scored Flight School drill or course earns a medal for its gravity
direction: **bronze** for finishing, **silver** for beating the silver time, and
**gold** for beating the faster gold time with no missed drops or avoidable bumps.
Medals never go down. The result names the medal earned and the next target.

| Drill | Silver | Gold |
| --- | --- | --- |
| Dash timing | 2.50s | 1.50s |
| Heavy cargo | 10.00s | 6.00s |
| Bump recovery | 7.00s | 4.00s |
| Defend the delivery | 5.00s | 3.00s |
| Combined course | 25.00s | 15.00s |

Gold allows two to three times the fastest clean run a frame-perfect pilot manages,
and silver allows a comfortable run with time to think. Personal bests saved before
medals existed count at once: any best is at least bronze, and a best within the
silver time is silver. Gold needs a recorded clean run.

Achievements unlock optional bird skins: finish the pawn lesson (Scarf), earn any medal
(Goggles), earn a medal on one drill with both gravities (Feather), finish the scored
course (Cap), finish it cleanly (Laurel), earn gold on all four drills (Crown), and
finish an online match (Bowtie). Choose a skin in the browser lobby's **Settings**,
which also lists your medals and what each locked skin needs, or in the desktop's
**New match** setup screen. Skins are cosmetic: they
only change the look of the bird you control (your bird in solo, Flight School and
online play, and Player 1's bird in local play). They never change physics, hitboxes,
input or timing, and they are never sent to the other player.

Progress stays on this device, with no account. The browser keeps it in
`localStorage` (`flappy-chess-progress`, plus `flappy-chess-skin` for the chosen
skin); the desktop uses the same preferences as the sound setting, where
`skin.equipped` names a skin. Older personal-best records are never rewritten, and a
record from a newer version of the game is shown but not changed.

## Project layout

- `core/src/main/java/com/example/flappychess/model`: tuned bird physics,
  chess rules, and clock models, with the package renamed.
- `core/.../controller`: adapted input and chess controllers plus `GameSession`.
- `core/.../controller/FlightSchool`: untimed deliveries, four optionally scored skill drills, and a combined course for both gravity directions.
- `assets/content/flight-school.properties`: shared Flight School copy for the native and browser presentations.
- `model/MatchSettings` and `controller/MatchSetup`: bounded time controls and local setup choices.
- `controller/MatchSeries` and `LocalMatch`: player identities, scores, color swaps and local input ownership.
- `model/SoloSettings`, `controller/ChessSearch`, `BirdPilot` and `AiOpponent`:
  independent chess/flight levels, incremental search and normal-input AI delivery.
- `core/.../controller/GameFeedback`: bounded presentation events shared with online peers.
- `core/.../controller/GameRecord` and `PostgameReview`: exact moves, PGN export,
  and a separate board for postgame navigation.
- `core/.../controller/PeerMatch`: host/guest input ownership, snapshots,
  heartbeat, prediction, disconnects, and rematch agreement; no browser dependency.
- `core/.../view`: board presentation state and libGDX drawing.
- `lwjgl3`: desktop launcher and distribution configuration.
- `web`: TeaVM browser launcher, WebRTC room lobby, static build, local server,
  and browser checks. `web/package.json` is only needed for multiplayer tests.
- `assets`: retained original images and licensed fonts.
- `core/src/test`: migrated model/controller tests and new session/coordinate tests.

The libGDX loop uses a fixed 60 Hz physics step and a real-time chess clock.
Birds travel horizontally at up to 216 logical pixels/second, easing into motion
and coasting about 70 pixels after releasing a movement key at full speed.
Falling is capped at 252 pixels/second for a gentler glide. A flap climbs
about one square (100 pixels), reaching its peak in about 0.7 seconds. Movement
tuning lives in `Birb`; its constants use pixels per physics step, not per frame.
The board scales with the window while retaining its original 800x800 logical
coordinates. Focus loss releases held controls. GPU resources are disposed on exit.
The pixel-art presentation frames cream-and-sage board squares with three
hanging parchment scrolls against a bright layered sky. A continuous wooden
rod, crimson leather straps, suspension birds, tassels, shield pennants, and
mountain castles share the browser menu's palette and ornaments. Gold identifies
the white bird; blue identifies the black bird. Slate clock faces retain active
turn indicators, segmented time bars, and low-time warnings. Square coordinates, legal destination diamonds,
capture brackets, and a coral check warning keep the board readable. The active
clock changes to a warning color in the final 30 seconds.

The desktop setup and browser main menu use an original procedural pixel sky.
Distant clouds sit behind flying birds; nearer clouds cover the distant birds,
while foreground birds fly over both cloud layers. The browser respects reduced
motion for the menu flights.

The browser menu's parchment scroll, suspension birds, ribbon illustrations,
and utility icons are original SVG pixel art (about 20 KB in total). Mode names
and utility labels are native HTML text in the Lobby Pixel font, with visible
keyboard focus and a crossed-out speaker when muted. On phones the utility
labels stack below their icons; shorter viewports can scroll the menu. See
[`web/src/main/webapp/art/README.md`](web/src/main/webapp/art/README.md) for asset
editing notes.

`PixelSprites` loads the outlined chess atlas and builds the animated bird atlas;
`PixelFont` builds its small lettering atlas at startup. The original scroll
scenery is an 800x400 nearest-filtered PNG (about 17 KB); regenerate it with
`python3 tools/generate-game-art.py` (requires `rsvg-convert`). It reuses the
menu's editable SVG ornaments and adds original scrolls, clouds, and landscapes.
An 800x400 framebuffer is scaled with nearest
filtering inside the 1600x800 logical fit viewport, keeping the pixel grid
consistent as the window resizes. Visual pixel snapping does not affect bird
physics or the coordinates used for pickup/drop.
The original JavaFX views, FXML placeholder, and JavaFX-specific view tests were
replaced; this port has no JavaFX or FXGL dependency. Sound effects use small,
original synthesized WAV assets. Regenerate them with
`python3 tools/generate-sounds.py`; the game also runs without an audio device.

Versions: Java 17, Gradle 9.1.0 (checksum-verified wrapper), libGDX 1.14.2,
gdx-teavm 1.6.2, chesslib 1.3.6, JUnit 5.12.1. Dependencies resolve from Maven Central, with
JitPack restricted to chesslib's group. Version settings are in
`gradle.properties` and the wrapper configuration.

See [AGENTS.md](AGENTS.md) for architecture, gameplay invariants, and contributor
validation guidance.

Reference: [libGDX development setup](https://libgdx.com/wiki/start/setup) and
[project structure/setup](https://libgdx.com/wiki/start/project-generation).

## Attribution

The original `wings.png`, `bird.jpeg`, and `background.png` images are retained
as assets; the pixel-art renderer uses its own code-defined artwork.
Noto Sans Symbols 2 remains bundled under the SIL Open Font License; see
`assets/fonts/OFL.txt`. No new license is assigned to the original game or images.
Liberation Sans remains bundled under the SIL Open Font License;
see `assets/fonts/Liberation-LICENSE.txt` for its copyright and license.
The browser lobby uses small WOFF2 subsets of Liberation Mono Bold (renamed
Lobby Pixel, as its Reserved Font Name requires) and Noto Sans Symbols 2 in
`web/src/main/webapp/fonts`, with both licenses; rebuild them with
`python3 tools/subset-web-fonts.py` (requires `fonttools` and `brotli`).
PeerJS 1.5.5 is vendored under the MIT License; see
`web/src/main/webapp/vendor/PeerJS-LICENSE.txt` and the adjacent provenance note.
Sound effects are original synthesized tones with no third-party samples; see
`assets/sounds/README.md` and `tools/generate-sounds.py`.
