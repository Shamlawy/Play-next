# Phase 4 piece 7 (android-v63): what the review found, all fixed (Dec 22)

One review helper read `5233a24` on Dec 22 (read only, nothing run). Every finding is from reading the code; each now has its fix and a test (docs/LOG.md android-v63). Paths are under `android/app/src/main/java/io/github/shamlawy/playnext/`.

- [x] **1. A logo or cover you took out is filled again**, though the card says it won't be. `data/ArtFill.kt` `gaps()` trusts `artCleared`, which only lives on the open draft: nothing stores it on a game (web `collectEdit` neither). `imgCleared` isn't checked at all. The tests hand-write the flag. Fix: `Edit.save` writes `artCleared` / `imgCleared` (true on remove, gone on a new pick) and `gaps()` checks both. Removals made on the web can't be told from "never had one": soften "or took out" in `MissingPictures()` for logo and cover.
- [x] **2. Offline with 1 to 4 games left it says "Nothing to fill: every game has its pictures."** `data/ArtPass.kt` `run()`, `line()`, `week()` (which also stamps `art:wk:at`). Fix: `Out` carries the list's size and the misses; "list not empty, none answered" counts as stopped; "Nothing to fill" only for an empty list.
- [x] **3. Clear on a date keeps `rawgOk`**, so the next Refresh takes RAWG's first hit with no name check (`data/Facts.kt` `sure`, `clear`). Fix: `clear()` sets `rawgOk` false; `sure()` honours it only with a `rawgId`; `put()` skips a game whose title or `rawgId` changed since it was asked.
- [x] **4. Found pictures are lost if Android kills the app mid-run**: they are written once, in `finally`. Fix: `Pictures.add` every 10 games, `redo()` once at the end.
- [x] **5. A practice delete drops that game's kept pictures** (`keep()` takes its ids from the practised library). Fix: the backup copy's ids plus the practice-added ones.
- [x] **6. Refresh dates a TBA game but leaves `status: "tba"`**, so Strip, Story and Reviews skip it (`Facts.write()`; the web too). Fix: write `status = "confirmed"` with the date, as `Edit.kt` does.
- [x] **7. "Use a different code" doesn't stop Facts or a running pass** (`Games.forget()`). Fix: keep each `Job`; `Facts.drop()` cancels and clears; `ArtPass.drop()` cancels too.
- [x] **8. "Last check" is wrong after an interrupted weekly run.** Fix: write `AT` and a running `N` with each partial save (goes with 4).
- [x] **Small:** the final line of `LookLine` (`ui/Settings.kt`) should be a polite live region; not each step.

From the full run on `5233a24` (728 tests, 0 failed, 5 skipped; lint 0 errors) and its shots:

- [x] **compose-check fails:** `WrongDatesCard.lib: Library` is compared by identity (228, 227 listed). Pass it the list it shows (an immutable one) instead of the library.
- [x] **An older bug, not from this piece:** the unfolded rail's live captions are cut at the foot ("6d left", "until out", "up next" in settings-859.png, the same on main). `ui/RailLive.kt`: give the caption its full line height. Then a check that a Text's own height is never clipped, so the next one is caught.

A second review of the fixes caught three more, also fixed: a Save that changed nothing wrote a mark on a game whose logo the web's bulk fill had put in; Edit's Pull still trusted a "yes, that's the game" whose match is gone; two of the new tests passed without their fix.
