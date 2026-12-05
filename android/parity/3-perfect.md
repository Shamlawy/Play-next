# Phase 3 · Check (Dec 5 2026)

The lighter check, as Phase 2's (the owner: "keep working and be faster"): two read-only review helpers on the Phase 3
code (Home, the rail's strip, Pick for me's reveal, the opening reel, the widgets, the Queue's price tags), no skeptics;
each finding was read in the code before fixing. A: bugs + touch + back + widgets (opus). B: speed + look + Android
basics (sonnet). Neither found anything high.

## Fixed in android-v55 (same release)

1. **A1 medium** A newer copy of your games restarting the Queue's price pass mid-call threw the helper's answers away,
   and those games stayed stamped as asked for an hour. A cancelled pass now gives its batch's stamps back
   (`PriceTags.refresh`, `mid`).
2. **A2 medium** A widget drew one picture for the biggest shape the launcher lists and `centerCrop` cut it into the
   others (portrait/landscape, folded/unfolded): the headline strap, Countdown's number or the first letters went.
   Now one face per listed shape (`RemoteViews(Map<SizeF, RemoteViews>)`, `Widgets.shaped`/`shapes`, at most 4, sharing
   the 2 MP budget; WidgetShapesTest).
3. **A3 / B4 low-medium** A widget update from the launcher or the clock could outlast a receiver's 10 s (7 s waiting for
   the copy, then up to 4 s a picture): it now waits 3 s for the copy and stops at 8 s; an undrawn widget keeps its face.
4. **A4 low-medium** A double tap on the dice broke the reveal unseen (its second finger landed as it started), and a
   quick second tap ended the opening reel it had just started: the reveal ignores a finger in its first 250 ms, the
   reel a lift within 300 ms of the tap that started it.
5. **A5 low** A cold start with the copy not open yet (a key hiccup) redrew every widget as "set up": only no restore
   code, or a widget being placed or resized, draws the setup face now.
6. **A6 low** The reveal's empty layer ate taps and back for up to ~200 ms after the last shard had gone: it ends with
   the last shard (the fixed 850 ms `FLIGHT` is gone).
7. **A7 / B3 low** The Countdown tile woke every second off the screen and under a game page (and redrew its four boxes):
   it ticks only while it shows and catches up on return. Home's face no longer blinks under a game page.
8. **A8 low** Customise › Home's switches held what they last sent until the copy matched it, so a failed write left them
   stuck: any newer copy ends it.
9. **B5 low** The price pass bumped `PriceTags.v` per 5-game batch, redrawing every price row up to 12 times: once per 3
   batches and at the end.

10. **Found by Android speed on the PR** The widgets' clock receiver (android-v54) listened even with no widget placed,
    so a time-zone change (an emulator sets one right after boot) started the app; the cold-start benchmark found the
    app already running. It is off in the manifest now and `Widgets.arm` turns it on only while a widget is placed.

## Left (for a later fix chat)

- B1: small touch targets (the dice 40dp, the donut's Plan 34dp, the ticket button ~40dp, the stack dots, the year
  bars). Compose already widens a clickable's touch area to 48dp when no neighbour is hit, so taps land; an
  accessibility scanner would still flag them.
- B2: the opening reel allocates its points, columns and lists every frame (idea M99, open).
- B6: Home is made on Main for a moment after the midnight flip, before the day build lands; `HomeMade` keeps the last
  copy in a static.
- B7: `ReelDraw.pen` keeps the last Canvas after the reel; `ReelMusic` prepares its local WAV on Main.
- B8, a taste call: "→" in two of More for you's buttons is a font glyph, not a drawn arrow.
- B9: small per-draw allocations in rarely redrawn spots (the year bars' Path, the reveal tag's Matrix, Draw's Regex).
- The rail strip worked out on Main each minute (idea M96, open).

## Checked and fine

The reveal opens its page once on every path and back breaks it without closing what's under it; the reel plays only on
a cold launch with no link and stops its music on leaving; pagers and the Playing now row keep their swipes to
themselves; 0, 1 or no dated games are guarded; widget PendingIntents are immutable with unique request codes, the day's
job re-arms itself and is cancelled with the last widget; animated values are read in graphicsLayer/drawBehind, the orb
and the strip stop when hidden or calm; no emoji icons, no press scale, no raw hex beyond white.
