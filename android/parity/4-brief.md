# Phase 4 · Add a game · the Brief (draft Dec 5 2026)

Phase 3 (Home, the rail and widgets) is built and checked (android-v55); this goes out once you've approved it on the
phone. Nothing of Phase 4 is built, not even the Map, until the owner answers this. The Map then runs in a new chat with
"ultracode" in the owner's message (L170). Web inventory (web v327): the Add tab (`#p-add` 3321-3374) and its three steps
with a live preview (the wizard 13937), search (`searchRawg` 4785, `fill` 4813, the ＋ quick add from v183), the Steam
link box (`steamPanel` / `bindSteam` 7698, wired for Add at 12559), the cover upload and colour (`f-file` 5129,
`swatchRow` 4852, `colourFrom` 4891), Add to queue (`#f-save` 5140); after the add, the quiet fill-ins: art
(`sgdbFillOne` 4699, the stores through `extend("sgdbTop")` 21807 / `artStores` 21739), screenshots (22817), hours
(23446), the description (`autoAbout` 7520 / `rawgLookup` 7540) and the colour from the cover (`colJob` 26912, v294).
Discover and the suggestions preview (`dcRun` 22496, `dcPaint` 22519, `gpOpen` 22401, `sgAdd` 22297, swipe `sgSwipe`
22319), share to add (`shName` 22535, `shOpen` 22546, `share_target` in manifest.webmanifest), the New look of the
screen (v195 style 17037, `S.addStyle`), 4K / HD badges (`picQ` 7620), and from Settings › Games database (6845):
Fill missing art for every game (`sgdbBulk` 4725), Refresh scores, dates and tags (`#s-refresh` 7127), Dates that look
wrong (`suspectDates`). The plan counts about 3 build chats; each piece below reaches the phone as its own update.

Pictures sent with this (web app at 412 = folded, 859 = unfolded; the last one is today's Android app):
`p4-add-find-412.png` (Add as it opens: the picked-for-you card, the search bar), `p4-add-hits-412.png` (search results
as picture cards, each with its plus), `p4-add-look-412.png` (step 2: cover, upload, colour), `p4-add-details-412.png`
(step 3: date, hours, where is it, platforms, genres, hype), `p4-discover-412.png` (a picked game's preview: store
screenshots, the full story, Add / Not for me), `p4-settings-db-412.png` (Games database: Fill missing art, Refresh),
`p4-add-859.png` (Add unfolded, the preview card beside the steps), `p4-android-add-412.png` (Android's Add today: a
placeholder, plus the card a shared link shows).

Already on the phone, reused, not rebuilt:
- Edit › Look's pictures (android-v31): `data/Art.kt` + `data/ArtNet.kt` (SteamGridDB through the helper, the stores'
  `/art`, RAWG screenshots, Auto-pick, Browse and choose with sharpest first and the 4K / HD / Low badge), and
  `ui/EditSheet.kt`'s `ArtGroup` / `PickTile` / `UploadBtn` / `Swatches` / `DatePick` / `PlatGroup` / `GenreGroup`;
  `ui/EditPics.kt` (colour from a picture, the photo picker upload).
- RAWG: `data/Lookup.kt` (is it really this game, `mergeTags`), `data/Similar.kt` (`same` / `have` / `nope`: names with
  numbers, "already in your games", "not for me"), `data/Screenshots.kt`, `data/Hours.kt`; the key from the backup.
- Share in (android-v8): `kit/Share.kt`'s `SharedName` (the web's `shName`), `Links.shared`, `Route.Add`, and
  `ui/Pages.kt`'s `SharedCard`, which today only names the game. Add buttons: the rail's, Home's (android-v46/v48).

Already decided (Decisions):
- Until switch day a game you add goes into the practice copy (`data/Practice.kt` gets a key for new games, as it has
  one for deleted ones): it shows on the Queue, Home and its page at once, with the thin "Practice copy" line, and is
  gone when the app reopens. Looking things up (search, art, screenshots, hours) only reads, so it all works now.
- The hub figure is not ported (Nov 10): the Steam link box fills the cover, backdrop and logo, never the figure, and
  its "autofit" sizes (preview-only sliders, not ported Nov 10) are left out.
- The camera and the Chrome link drop are new (picked Oct 23): built in this phase, Android only.
- House style: black theme, drawn icons in the menu style, no emoji anywhere (the web's sparkle on the picked-for-you
  card, its plus on a result and the controller on the empty preview become drawn icons).

## The pieces (each one comes to the phone as its own update)
1. **Search and the three steps.** Find (search the games database, results as picture cards with date, hours and
   critic score; a plus on a card adds it straight away, a tap on the card fills the steps), Look (cover link or
   upload, colour), Details (release date and how sure it is, hours, competitive (never finishes), where is it,
   platforms, genres, hype), with the live preview card (beside the steps unfolded) and Back / Next / Add to queue.
   The Steam link box: paste a store link and it fills the pictures. Adding opens the Queue with the new game seated by
   its hype. Try: type a few letters of a game, tap the plus on one, see it on the Queue.
2. **The pictures, while adding.** The Look step gets Edit's Auto-pick and Browse and choose (SteamGridDB, Steam,
   Xbox, PlayStation, Nintendo, RAWG screenshots, sharpest first with 4K / HD badges), and the colour from the cover.
   Try: Browse and choose, pick a 4K backdrop, then the colour from the cover.
3. **What fills in by itself after you add.** Missing logo, backdrop and cover (SteamGridDB, then the stores), the
   colour from the cover, screenshots, hours to beat, the description, Steam's tags: question 2. Try: add a game with
   only its name and watch its row and page fill in within a minute.
4. **Discover and the preview.** Once a day Nexi gathers games like your top three and what you're playing; Add shows
   them as a card ("N games picked for you"), which opens a deck: big store screenshots, the full story, platforms,
   genres, critic score, why it was picked, Trailer; swipe right to add, left for "not for me" (never suggested
   again), arrows to the next. Similar's cards on a game page get the same preview and Add (they waited for this
   phase). Try: open the picked-for-you card and swipe three games.
5. **Share and drag a link in.** Share a Steam, PlayStation, Nintendo, Xbox or YouTube link (or a name) from any app:
   the game's preview opens with Add. New: with Chrome and Play next side by side (split screen, unfolded), drag a link
   or a picture from Chrome onto Play next: question 4. Try: share a trailer from YouTube; drag a store link across.
6. **The camera (new).** Point the phone at a game box or a screenshot and it reads the name (on the phone itself,
   nothing uploaded): question 1. Try: point it at a box on your shelf and at a screenshot on the TV.
7. **Keeping every game's facts fresh.** Fill missing art for every game, Refresh scores, dates and tags (only games
   RAWG really matches), and Dates that look wrong (an upcoming game whose date has passed; clear it in one tap). On
   the web these sit in Settings › Games database; here they come early, in that group of Android's Settings. Try:
   Fill missing art and read the "filled N pictures" line.

Then the check (Perfect, in a fresh chat: L262) and "Approve Phase 4 on your phone".

## Add's switches today (web)
- **Add screen style** (Settings › Look of the app): New (search bar like Home's, picture-card results, the preview
  as a player card) or Classic (plain list and form): question 5.
- **Discover** on / off (Settings › Extra features): off hides the picked-for-you card and stops the daily gathering.
- **Genres from Steam** on / off (Games database): Steam's own tags first on every game on Steam.
- **Pictures:** Always full quality (4K) or Fast (light copy first). The RAWG key comes from your backup (Phase 0).
The usage counts weren't read for this draft, so there are no "never tapped" hints this time.

## Questions
1. **The camera.** You're in a shop holding the box of "Starfall Tactics", or a friend's TV shows "Lantern Road".
   You open the camera from Add. What should happen?
   - a. Point it: as soon as it's sure of the name, the game's preview opens with Add, no button to press.
   - b. Take the photo, then pick from up to three games it thinks it is.
   - c. Both: sure of the name, the preview opens by itself; not sure, it shows the three matches (suggested).
2. **Pictures by themselves.** Today you add "Starfall Tactics" and a few seconds later its logo, backdrop and cover
   appear by themselves (only the empty ones), and the colour follows the cover. Older games missing a picture wait
   for you to tap "Fill missing art for every game" in Settings.
   - a. The same: new games fill by themselves, older ones on the button.
   - b. Also once a week, by itself, every game still missing a picture gets checked again (SteamGridDB adds art all
     the time), and the button stays for "now" (suggested: it runs on its own).
3. **Add as it opens.** You tap Add with nothing in mind. First thing on screen:
   - a. As the web: the "12 games picked for you" card on top, the search bar under it, the keyboard down until you
     tap it (suggested).
   - b. The search bar with the keyboard already up, the picked-for-you card under it.
   - c. The camera button big in the middle, search and picks under it.
4. **Dragging a link in.** Unfolded, Chrome on the left showing a store page, Play next on the right. You drag the
   page's link across. Where can you drop it?
   - a. Anywhere on Play next: the game's preview opens with Add, whatever screen you're on (suggested).
   - b. Only onto the Add tab, which shows a "drop it here" box while you drag.
5. **Add's Classic look.** The web lets Add be the New look (picture cards, the player-card preview) or Classic (a
   plain list and a form). Bring over New only, the way On deck's Classic was left out on Nov 2 (suggested), or both
   with the switch?

## Answered (Dec 15, the owner: "Yes, all suggested")
1c (camera: sure opens the preview, unsure shows three matches) · 2b (new games fill by themselves, plus a weekly pass over every game still missing a picture; the button stays) · 3a (as the web: picked-for-you card on top, keyboard down) · 4a (drop a link anywhere) · 5 New only (Classic stays on the web).

