Checked at web APP_V 327 (index.html, Dec 15 2026). Read: the Brief (`4-brief.md`, every suggestion taken Dec 15: 1c, 2b, 3a, 4a, 5 New only), the two maps (`1-add.md`, `2-discover-share-camera-db.md`), the plan's Decisions (to Dec 15) and "Until switch day the app is a practice copy", Phase 3's critic for the format, Android `data/Practice.kt`, `data/Games.kt` (the build and the newer-backup drop), `data/ArtNet.kt`, `data/Art.kt`, `data/Similar.kt`, `data/Lookup.kt`, `data/Edit.kt` (`collect`), `data/Hours.kt`, `data/Screenshots.kt`, `data/Shx.kt`, `kit/Share.kt`, `Links.kt`, `ui/Root.kt`, `ui/Pages.kt`, `ui/EditSheet.kt` (its private parts), `ui/Similar.kt`, `ui/Settings.kt`, `ui/Nexi.kt`, `ui/OpenText.kt`, `ui/Shell.kt`, `update/Updater.kt`, `widget/Widgets.kt`, `app/build.gradle.kts`, `AndroidManifest.xml`, manifest.webmanifest, and index.html by grep/ranges. Line numbers are index.html at 327 unless a file is named. Map fixes made here are marked "fixed in the map".

# 1. Spot checks

## Confirmed (29)

| # | Claim (map) | Where |
|---|---|---|
| C1 | Add's markup, labels, placeholders, hidden `#f-save`, the empty preview line (1-add §0, §3-5) | 3321-3375 |
| C2 | Draft defaults: confirmed, hype 7, `PALETTE[0]`, upcoming, critic 0 | 3792, 3783 |
| C3 | Search: empty does nothing, the no-key line, one GET `page_size=8` (no `search_precise`, no debounce), 401 / "RAWG said N", the none and "Tap ＋" lines, Enter = Search | 4785-4811 |
| C4 | Result card: `shortDate` + 4-digit year (a past year twice), ~Nh, MC, two genres; plus = `fill` + save | 4799-4805, 7916-7923 |
| C5 | `fill`: cover box and `bg` = RAWG's backdrop, platforms mapped (4), critic, `rawgId`, `mergeTags(mapGenres, tags)`, state/status rules, the "released <year>" line; hype, colour, desc, Competitive, Steam picks untouched | 4813-4848 |
| C6 | Hours emptied after a pick; typed hours = `hrsSrc: "me"` | 23463, 23457-23459 |
| C7 | Wizard heads, Back hidden on 1, "Add to queue" on 3, the empty-title line, pills jump unchecked, `go(1)` 60 ms after a save | 13937-13975 |
| C8 | New look: 5 px pills "N · Name", heading 24/700 left, pill search bar, 2 columns (3 from 900), 16:10 cards, 34 px plus, preview 16:11 r26 | 17041-17081 |
| C9 | Two columns from 760, preview sticky at 16 | 1855-1869 |
| C10 | Save: every field, Competitive → 0 h, `syncPlayed`, tenth at exactly 10, the reset and what it leaves, seat, `pnQuiet` 5 s, Queue, toast, `beep("add")`, `sgdbFillOne`, `autoAbout` +1.5 s | 5140-5177 |
| C11 | `uid` 7 base-36 chars; `added` = UTC date | 4182, 5144 |
| C12 | `seatByHype` counts every other game with hype ≥ (ties below), renumbers all | 7403-7409 |
| C13 | Steam box: id rule, helper first (`want: ["st"]`), 6 files × 2 hosts, the lines, Use all, Figure chip | 7595-7612, 7698-7765, 12559-12567 |
| C14 | Sharpest of the top five; fill only empty art/hero/img; stores fill gaps (portrait covers, backdrop at 1.5×) | 4687-4710, 21807-21820 |
| C15 | `autoAbout`: every game without a description, 350 ms, an error stops unmarked, 1500 chars | 7520-7539 |
| C16 | Shots +3 s, hours +2.5 s (`!g.hl`), colour 2.5 s after a save; `colourAuto`, 3 strikes, skips hidden / open Edit | 22817, 23446, 26882-26938 |
| C17 | `stSync`: once a day, 15 s after start, 25 / 8 per call, 6 calls | 20138-20160 |
| C18 | `sgAdd`: library first, no-key toast, `.6`, the "different game" report, `simAdd`, "Steam fans:" 90, Steam tags, about 1200 | 22297-22315, 13531 |
| C19 | `sgNope`: cap 300, out of the pool | 22316-22317 |
| C20 | `sgSwipe`: ignores buttons/links/shots, 10 / 12 / 90 px, `dx/40`, stamps `dx/90`, 260 ms back, 240 ms out, no calm check | 22319-22335 |
| C21 | Deck: z 97, scrim .66, 620 wide, 92vh, .42 s, centred from 760, Esc/arrows, 7 lines + Read more | 22205-22241, 22401-22493 |
| C22 | `gpLoad` 10/12/15/12 s, store order (Nintendo first), RAWG to 5, next warmed at 900 ms | 22393-22468 |
| C23 | `gpDecide`/`gpStep`: owned only steps, last closes after 700 ms, the two entrances, only `gpStep` checks calm | 22470-22480 |
| C24 | `dcRun`: gates, 20 h, stamped first, seeds (first 5), weights, 24, "Fits A and B", fresh ≥ 3; 50 s / 20 s triggers | 22496-22531 |
| C25 | The card: first child of step 1, no plural rule, two seed titles, the "Nothing new" toast | 22518-22525 |
| C26 | `shName`/`shOpen`/1600 ms; Android's `SharedName` faithful; `Links.shared`'s `?:` lets an empty subject win | 22535-22553; Share.kt 72-85; Links.kt 55 |
| C27 | Fill missing art (list, 250 ms, resets `artCleared`/`bgOff`), Refresh (no pause, overwrites dates), `suspectDates`/`clearBadDate` | 4725-4743, 7106-7154, 8588-8592 |
| C28 | EditSheet's parts `private` at the cited lines; `ArtNet.stores` sends no `want`, caches `title|st|`; `Similar.find` writes nothing; `say(text)` only; `Edit.collect` forces tba; `RAIL_FROM` 620 | EditSheet.kt 335-1120; ArtNet.kt 58-72; Similar.kt 281; Nexi.kt 204; Edit.kt ~366; Shell.kt 107 |
| C29 | No CameraX / ML Kit, no `abiFilters`; WorkManager already in (Updater, widgets) | app/build.gradle.kts 131-150; Updater.kt 158 |

## Wrong or misleading (8)

| # | Map says | What the code does |
|---|---|---|
| W1 | 2-discover §5.5: a deck add's `fill` sets hours = RAWG `playtime` | `extend("fill")` (23463) empties it again: hours are empty and HowLongToBeat fills them. **Fixed in the map.** |
| W2 | 2-discover §5.5: "Not set by `fill`: hype and colour" | Also `colourHand`/`colourOf`, the "Why you want it" box, the Competitive chip and the Steam box's `form.art`/`hero`/`steamId`: a deck add takes them all from the Add form, and the save then empties the owner's half-typed form (5160-5166). **Fixed in the map.** |
| W3 | 2-discover §9: a Steam link with no slug "falls through to step 5" | To step 4 (the words; 22541-22544), keeping the id when a name comes out there. **Fixed in the map.** |
| W4 | 1-add §10: the colour job is "debounced, one timer" | `colJobSoon` (26911) keeps a timer already armed: the first save's 2.5 s wins, later saves don't push it back. **Fixed in the map.** |
| W5 | 1-add §3 / 2-discover §5.2: Android says "Add your RAWG key in Settings first." | Android can't take a typed key (2-discover §12: read from the backup). New words in both maps (X5). **Fixed in the maps.** |
| W6 | 2-discover §12: Settings' cards are Backup, Sounds, Taskbar, Reel, Build | `ReportCard` too (Settings.kt 401). **Fixed in the map.** |
| W7 | 2-discover §0: `fill` 4813-4844, `#f-save` 5140-5176 | 4813-4848 and 5140-5177. **Fixed in the map.** |
| W8 | 2-discover §11-§13: `titleMatch` scores "X" vs "X 3" "about .92" | It's (n−1)/n for an n-character name: at .9 only from 10 characters; and Refresh's `sure` also needs `!old` (7569), so the trap bites games already out or played with no `rawgId`. **Fixed in the map.** |

## The mappers' open points, settled
- **1-add Q3 (Steam tags for a new game).** The approved piece 3 lists Steam's tags among what fills in within a minute: one `/steam` call for the new game ~6 s after the add (title, plus the Steam id if known), then the daily `stSync`.
- **1-add Q5 (added date).** A plain bug (a 1 AM add in the UAE reads "added yesterday"): the local date (`JsDate.todayLocal`).
- **1-add Q6 (Pictures: Fast).** The plan replaces the web's light copies with Coil's sizing: no chips.
- **1-add Q7 (a typed Steam id).** Save it once valid (the Brief: "paste a store link and it fills the pictures").
- **1-add Q1, Q2 (leftovers).** Hype is owner question 3; the rest are plain bugs (below). **1-add Q4 / 2-discover Q1:** owner question 1.
- **2-discover Q2:** owner question 4. **Q3 (Latin only):** Latin now. **Q4, Q8:** stay where you are after a deck or drop add (the web's tab switch is a side effect of reusing `#f-save`); the toast stays.
- **2-discover Q5 (Refresh's gate).** A plain bug of the v236 kind: add `Similar.same >= .9` to `sure`. **Q6:** no switch for the weekly pass (2b: "runs on its own"); Settings shows its last run. **Q7:** yes, a bare link's name by one read-only GET, or answer 4a rarely works.
## Plain bugs: fixed on Android without asking (say so in LOG)
The year printed twice on results; "1 games picked for you"; the stale "Data tab", "local file", "tap Save" words; the UTC added date; critic, colour, `colourHand`, `colourOf`, status and state carried into the next game; a deck add taking and then wiping the Add form (M2); two copies from a second tap during a slow resolve (M1); Use all of these added again on every Find (M4); Fill missing art undoing "No logo" / "No backdrop" (2-discover §12 trap 1); Refresh's number trap (above); `suspectDates`' UTC compare; `Links.shared`'s empty subject; the swipe's turn and overshoot under calm; a Discover gather stamped while offline (M9).

# 2. Missing (in neither map)
- **M1 · One add at a time.** The plus is gone once the hits clear, but the deck's Add/right swipe and Similar's ＋ await `sgResolve` (up to 10 s) before `sgHave` can see the new game: a second tap makes a second copy (22348, 22472). Android: a busy flag per suggestion, the button off at once (Oct 26 rule: no write counts twice).
- **M2 · The deck never touches the Add form.** One `Add.build(fields, now)` serves the form, the plus, the deck, Similar, share, drop and the camera; the deck builds from its RAWG record plus defaults and leaves the form's draft (and its step) alone.
- **M3 · The quiet fill knows the Steam id.** On the web `artStores(title)` reads the Steam id and Switch 2 flag of the open Edit sheet (`artStId` 21735, `sw2` 21741): on Add both are empty, so the stores are searched by name even after the Steam box. Android passes the new game's `steamId` and a Switch 2 from its platforms.
- **M4 · Steam box leftovers.** "Use all of these" is inserted after the message on every Find (`msg.after(all)` 7748, never removed), and the message and button survive a save (5163-5164 clear only the box and grid). Android: one button; the whole box clears on an add.
- **M5 · Calm.** The step slide (`lxstep`) runs even with the app's calm (only the system's reduced motion stops it, 2038): with `LocalCalm` the steps switch at once and the preview's picture doesn't fade.
- **M6 · Widths on the owner's phone.** The results sit in the left column and go to 3 only from 900 px: **2 columns at both 412 and 859**. Unfolded the preview is the right column (`minmax(260px, 42%)`) and stays in view while the steps scroll. The deck: a bottom sheet at 412, centred at 859.
- **M7 · Broken pictures.** The preview's `<img>` has no fallback (13956): a wrong link shows a broken picture. Android's PicBox ground. Result and fan pictures hide but keep their place (4801, 22523).
- **M8 · The story keeps its paragraphs** (`white-space: pre-line`, 22231): `OpenText` gets the text with its line breaks.
- **M9 · Discover offline.** `dcRun` never checks the network and stamps `dcAt` first (22499): an offline launch spends 20 h finding nothing. Stamp only when online. Each gather can also cost 5 AI asks and up to 60 RAWG searches (12 checks per seed, 13514): keep the 30-day / 14-day answers (owner question 1 decides where).
- **M10 · No backup opened yet (NoCode).** Search, art and the deck read fine, but there's no library to add to: Add to queue / the plus / the deck's Add off with "Open your games first" (2-discover §9 says it for share only).
- **M11 · Order inside the practice copy.** An added game is gone when a newer backup arrives (Games.kt 292-294 drops `Practice.KEYS`): put the new key in `KEYS` so it behaves like every other practice change, and say so in the piece's what's-new line.
- **M12 · TalkBack.** Copy the web's labels: "Add <name> now", "Custom colour", "Colour from the game's art", "Game preview", "Previous" / "Next", "Close", "Trailer", "<name>: see more"; the ADD/NOPE stamps and the fan hidden from it.
- **M13 · ML Kit's size on this build.** `app/build.gradle.kts` has no `abiFilters`, so the bundled model ships native code for every ABI (several times the 4 MB). Keep arm64-v8a (the phone) and x86_64 (the CI emulator's release walk), measure the APK, raise the size budget with the reason, and check the library's 16 KB page alignment (the plan's CI check).
- **M14 · What's new.** Each piece's `whatsnew.txt` block: the search bar, a result's plus, the Look step's Browse, a filled-in row, the picked-for-you card, a share, Settings' Games database card, the camera button.
- **M15 · Similar's own words.** ui/Similar.kt's comment says Add and Not for me "wait for switch day": the Brief's piece 4 brings them now (into the practice copy, X3); bring back the web's hint line with them.
- **M16 · Order of the build.** `sgAdd` calls `stApply` (Steam tags first in genres): port `stApply`/`ST_GENERIC`/`ST_BROAD` with piece 3, before the deck.

# 3. Contradictions to settle
- **X1 · The practice key.** 1-add §7: `Practice.ADDED` "pn:add", a list laid before the edits; 2-discover §5.8: "pn:added", `{id: game}` at the end, plus `added.json`. Settled: **one key `pn:add`, an array of whole games in add order, appended after the backup's games (the web pushes last), laid before `GAMES` and `GONE`** so later edits, the seat's `ord` and a delete apply; in `KEYS`; ids into `CHANGED`. Added games are not kept in a file: the Brief says "gone when the app reopens".
- **X2 · Two add paths.** 2-discover §5: the deck's add "IS the form's save"; 1-add: a draft holder. Settled by M2: one builder, the deck never reads or clears the form.
- **X3 · What lasts until switch day.** 1-add §10: in memory, the weekly pass a no-op; 2-discover §14: kept files for art, facts, the pool, "not for me" and deck adds. Added games and edits reset (X1). The rest is owner question 1; the build goes on in memory until the owner answers, with the kept layer behind one small interface so it slots in.
- **X4 · One art filler.** 1-add §13 names `Add.fillMissingArt(g)`, 2-discover §12/§14 a bulk writer and `ArtWorker`. Settled: one `data/ArtFill.kt` (`one(g)`: `ArtNet.auto` with the game's Steam id; writes only empty fields; skips the logo when `artCleared`, the backdrop when `bgOff`) used by the quiet fill, the Settings button and the weekly worker.
- **X5 · No RAWG key.** 1-add says "in Settings", 2-discover §12 says the key is read-only from the backup. Settled: "No RAWG key in your backup yet: add it in the web app's Settings, then check for a newer copy." everywhere (search, deck add, Refresh).
- **X6 · Settings shape.** 1-add §11/§13 says a "Games database" group; Android's Settings is flat cards until Phase 7. Settled: `GamesDatabaseCard` (key line, Genres from Steam, Fill missing art + the weekly line, Refresh, then Dates that look wrong when there are some) and `ExtraFeaturesCard` (Discover on/off) as 2-discover §12 says.
- **X7 · Build count.** Brief: 7 pieces; the plan's row says about 3 build chats; 1-add has 3, 2-discover 6. Settled in §5 (8), and the plan's Phase 4 row gets the number.

# 4. Owner questions
Send each with a picture (the web's Add at 412: `p4-add-hits-412.png`, `p4-discover-412.png`) and these words.

1. **What the app remembers before switch day.** Tonight you swipe "not for me" on a game in the picked-for-you deck, and the weekly check finds a logo for an old game. Tomorrow you open Play next again.
   - a. It forgets, like every other practice change: that game can come back in your picks, the picked-for-you card stays empty until the next gather (up to a day), and the weekly check finds the same pictures again every week.
   - b. It keeps just these three on the phone (your "not for me" list, your picks, the pictures it found), never in your backup; on switch day they join your games. Games you add and your edits still reset as now. **(suggested)**
2. **The picture a searched game gets.** You search a game and tap its plus. Today the web uses the database's wide screenshot as the game's box art, so its Queue row shows a squeezed screenshot until you change it, and the real box art never fills in by itself.
   - a. As the web.
   - b. Leave the box art empty so the real box (SteamGridDB or the store) fills it a few seconds later; the screenshot stays as its backdrop and on the add preview meanwhile. **(suggested)**
3. **Hype after an add.** You add a game at hype 9, then swipe three picks into your Queue. Today all three get hype 9 too, so they sit near the top.
   - a. Keep your last hype, as the web.
   - b. Every new game starts at 7 unless you set it on that game (the form keeps what you set until you add). **(suggested)**
4. **The camera's reader.** It reads the box on the phone; the picture and the name never go to Google. Google's library does send Google anonymous counts of how often it's used, and it adds about 4 MB to the app.
   - a. Use it, and the first time you open the camera one line says so. **(suggested)**
   - b. A reader with nothing from Google: bigger, slower, and worse on fancy logo lettering.
   - c. No camera.

# 5. Build pieces (each its own Android release; read only the sections named)

| # | Build chat (est.) | Does · Android files | Read | Tests | You try |
|---|---|---|---|---|---|
| 1 | Search and the three steps (2-3 h) | Lift Edit's Look/Details parts to `internal` over an `Edit.Draft` on a blank `Game` (no fork, L277); `ui/Add.kt` (the bar, heading, Back/Next/Add, `#f-msg`, the preview card, results with the plus, Title / Why you want it, Look's link + upload + swatches, Details' 9 controls, the Steam box); `data/Add.kt` (`search`, `Hit`, `fill`, `mapGenres`, `smallLine`, `build`, `uid`, `seat`); `Practice` `pn:add`; the add → Queue with its card open; `Pages.kt`'s placeholder and `SharedCard` replaced (a share pre-fills the search); the card's slot above the bar | 1-add §0-8, §12-14; W5, M1, M2, M4-M7, M10-M12, M14, X1, X2, X5; owner Q2, Q3 | JVM: `fill`, `build`, `seat` (ties, every `ord`), `mapGenres`, `smallLine`, golden against the web's own `fill`/`seatByHype`; Robolectric + Roborazzi at 412 and 859: steps 1-3, results, the empty and filled preview | Type a few letters, tap a plus: it's on the Queue, seated by hype; fill the three steps by hand |
| 2 | The pictures, while adding (1-2 h) | Look gets Auto-pick all, Browse and choose (badges, sources), the sparkle colour over the same draft; `ArtNet.stores` gains `want` (in the cache key) | 1-add §9, §12, §13 | JVM: `want` in the body and key; shots of Look with picks at 412/859 | Browse and choose, pick a 4K backdrop, then the colour from the cover |
| 3 | What fills in by itself (2 h) | `data/ArtFill.kt` (X4), `autoAbout`, `colJob` (strikes in Store prefs), hours/shots at +2.5/+3 s, `stApply`/`stSync` + the new game's own `/steam` call, Genres from Steam in a first `GamesDatabaseCard` | 1-add §10-11, §13; M3, M16, X4, X6 | JVM: only-empty writes, `artCleared`/`bgOff` respected, `stApply` golden; a Robolectric run with the fake helper | Add a game with only its name; watch its row and page fill in |
| 4 | The deck and Similar's cards (3 h) | `Suggestion`, `Resolve` (by-name shots + full record), the deck (swipe, stamps, ‹ ›, OpenText, Trailer, Not for me), `sgAdd` through `Add.build`, Similar's ＋ / tap / swipe, the "different game" report (shape only) | 2-discover §1, §4-6, §8; W1, W2, M1, M2, M8, M15, X2, X3 | JVM: resolve at .6, have at .9, the 300 cap; shots of the deck at 412 (sheet) and 859 (centred), calm | Open a game's Similar, swipe one in and one away |
| 5 | Discover (2 h) | `Discover.gather` (seeds, weights, 24, stamp only online), the card on Add, `ExtraFeaturesCard`, the kept layer if Q1 is b | 2-discover §2-3, §7, §14 (files); M9, X3, X6; owner Q1 | JVM: weights, dedupe, replace, plural; card shots | Open the picked-for-you card, swipe three |
| 6 | Share and drop a link (2 h) | The deck on a share (wait for the library), `LinkName`, the `Links.shared` fix, the drop target + veil on Root, the probe log of the first drops; pictures dropped wait for piece 8 | 2-discover §9-10 | JVM: `LinkName`, the empty-subject case; a Robolectric drop event | Share a trailer from YouTube; unfolded, drag a store link from Chrome |
| 7 | Games database + the weekly pass (2.5 h) | The rest of `GamesDatabaseCard` (Fill missing art, Refresh with the numbers gate, Dates that look wrong), `ArtWorker` (7 days, flex 2, network, battery), the library read without the app | 2-discover §12-14; W8, X4, X6; owner Q1 | JVM: the lists, counts and lines; worker test with WorkManager's test helper; card shots | Fill missing art, read "filled N pictures"; clear a wrong date |
| 8 | The camera (3 h) | Manifest + permission, CameraX + ML Kit (arm64 + x86_64), `data/Camera.kt` rules, `ui/CameraSheet.kt`, the strip, the first-use line, dropped pictures through the same reader | 2-discover §10 (pictures), §11; M13; owner Q4 | JVM: candidates, sure / not sure, OCR misreads; shots of its three states; the release walk never opens it | Point it at a box on your shelf and at a screenshot on the TV |

Order: 1 → 2 → 3 → 4 → 5 → 6 → 7 → 8 (2 can follow 3; 4 needs 1's builder and 3's `stApply`; 7 needs 3's `ArtFill`; 8 needs 4's deck). Then the Perfect check in a fresh chat and "Approve Phase 4 on your phone". The plan's Phase 4 row says 8 build chats.
