# Inventory reference app — behavioural expectations

Written **before** any device run, and committed before the evidence that checks
them. `ci/drive.py` asserts exactly these, on the view hierarchy the device
reports (`uiautomator dump`). A screenshot is not the evidence: on the headless
CI emulator `screencap` returns black frames.

The data is `logic/InventoryState.kt`'s `SeedInventory`: eight items, fixed, with
no backend and no credentials. Low stock means `quantity <= reorderAt`, so at
launch two items are low: *Filter beans* (4, reorder at 5) and *Whole milk*
(9, reorder at 10).

## The list screen (`screens/inventory.kt`)

| id | action | expected on screen |
|---|---|---|
| E1 | launch | title `Inventory`; `8 items · 2 low on stock`; a row `Espresso beans, dark roast 1kg` with `BEAN-001 · 12 on hand` |
| E2 | type `bean` in the search field | `2 of 8 items match "bean"`; rows *Espresso beans* and *Filter beans*; **no** *Oat milk* row |
| E3 | replace the query with `zzz` | `0 of 8 items match "zzz"`; the empty state `No items match "zzz".` and a `Clear search` button; **no** item rows |
| E4 | tap `Clear search` | `8 items · 2 low on stock` again; the empty state is gone |

## The item screen (`screens/item.kt`)

| id | action | expected on screen |
|---|---|---|
| E5 | tap the *Espresso beans* row | `BEAN-001 · Aisle 1`; `On hand: 12`; `No adjustments yet`; **no** low-stock warning |
| E6 | tap `Add 1` three times, reading the screen after **each** tap | `On hand: 13`, then `14`, then `15`; then `3 adjustments: +1, +1, +1 (net +3)` |
| E7 | tap `Remove 1` ten times, reading after each | `14` … `5`, one step per tap; the warning `Low stock — reorder at 5` is absent at 6 and present at 5 |
| E8 | tap `Receive 10` | `On hand: 15`; the warning is gone |
| E9 | tap `Back to inventory` | the list again; the *Espresso beans* row now reads `BEAN-001 · 15 on hand`; still `8 items · 2 low on stock` |
| E10 | open *Filter beans*, tap `Remove 1` five times | `On hand: 3`, `2`, `1`, `0`, then **still** `0`; the warning shows throughout; history `4 adjustments: -1, -1, -1, -1 (net -4)` — the fifth tap changes nothing and records nothing |

E6, E7 and E10 are the repeated-update checks: each tap is observed, not only
the final state.

## The layout edit (D14)

| id | action | expected |
|---|---|---|
| D1 | `/doc` for both screens | zero `RawCode` nodes |
| D2 | `SetProp` via the relay's `/ops`: title text `Inventory` → `Stockroom`, `fontSize` 28 → 30 | `screens/inventory.kt` changes on exactly those two lines; `Compiled_inventory.kt` appears; **every file under `logic/` is byte-identical** |
| D3 | rebuild and run | the device shows `Stockroom` and no longer shows `Inventory` as the title; E1–E4's behaviour is unchanged |

## Production OTA (app-owned disposable keys)

| id | action | expected |
|---|---|---|
| P1 | build the production host with this app's public key embedded | the APK carries `assets/keliver/portal_ed25519.pub`, equal to the store's `keys/ed25519.pub`; `BuildConfig.DEV_ONLY` is false |
| P2 | publish v1 (title `Inventory`), launch the host with `--es mode prod` | the host logs that it verifies manifests with `portal-ed25519`; v1 loads (`codeLoadSuccess`); `Inventory` on screen |
| P3 | in production, tap `Add 1` three times on *Espresso beans* | `13`, `14`, `15` — the presenter runs from the signed bundle |
| P4 | apply the D2 edit, publish v2, relaunch | `Stockroom` on screen: the second signed version changed what the user sees |
| P5 | a copy of the app with its OWN store (so its own key) publishes a bundle titled `Foreign build`; the host, data cleared, fetches it | `codeLoadFailed` naming the signature; `Foreign build` never appears |
| P6 | the original relay again, host relaunched | `Stockroom` loads again, still verified |

## The cached first frame (NF5 A5; local-maven, by hand: `nf5_cached`)

Off in every ordinary run: the host ships `HostFeatures.cachedFrames = false` and the app's screens carry no `Modifier.cachedFrame`. A run started
with `nf5_cached` turns both on in its own work copy for one build (`ci/nf5/android-cached.sh`; its header says what, and that it has not been run on an
emulator by its author), and reads the host's `cachedFrame: <event>` debug lines in order (`ci/nf5/cached_start_log.py`; its test runs on every device leg).

| id | action | expected |
|---|---|---|
| C0 | the host with the switch on (accounts `NONE`) builds, and installs with its data cleared; the marked bundle publishes | build, install and publish succeed |
| C1 | first start at the **stock summary** (`logic/StockSummary.kt`: `Text`, `Column`, `Spacer`; not the list, see below), nothing stored | `cachedFrame: miss:…`, then `cachedFrame: written:<bytes>` with bytes > 0 at the screen's ready; no `failed:` and no `skipped:` line |
| C2 | second start, the same release | `cachedFrame: hit` **before** the first `codeLoadSuccess`; `cachedFrame: shown` **before** the live screen's first frame (`KeliverTiming: first-frame`), by at least 100 ms when both lines carry a time (the row prints the gain); `cachedFrame: handOff:Ready` after the code; no `failed:`, no `loadingHandOff:` line |
| C3 | the app's real start, the **stock list**, as the marked root, on a host with its data cleared | `cachedFrame: miss:…`, then `cachedFrame: skipped:notReplayable:widget:<tag> (StyledText, not @Replayable)`: the host names the widget in words; no `written:` line |

Why the summary and not the list or the item screen: both use `StyledText`, the app's own component (schema tag 100, not `@Replayable`), and the first run on an
emulator (run 51248238383) failed C1 and C2 with `skipped:notReplayable:widget:100000001` for that reason. The rule is right; the row had the wrong screen. The JVM test
compiles a stand-in for `StyledText` (core `Text`), so it records the list and the item screen, which the device never will until the component is `@Replayable`.

`hit` is a read (the loading screen reads the frame under every start mode, even one that forbids drawing it); `shown` is logged once per start
when the frame's composition is COMMITTED (a side effect of the composition, which runs after the change is applied and before the frame is
drawn), so C2's order on `shown` is the proof that a stored frame was composed and committed before the live screen's first
frame, not that it was drawn. (Not before the code: a cached release's code loads in tenths of a second; run 51289328773 had the frame up 8 ms after it and 794 ms before the live screen.) It does not show the pixels (the template's JVM host test does: 0 differing pixels) nor that a user saw them (no screenshot); and under the default `network-first` it proves the table's
"only after the lookup names the frame's own manifest" case, not `parallel`'s loading-screen frame (the unit tests do). The iOS simulator has no
row yet: its host logs the same `cachedFrame:` lines, and `cached_start_log.py` reads them.

**The gain** is the log's time of the `KeliverTiming: first-frame` line minus that of `cachedFrame: shown`. `first-frame` is logged about two
frames after the live content is applied, so the gain is overstated by about two frames, and a frame committed together with the live content
would still show a small one: hence the 100 ms floor. C2 does **not** compare with a start without a frame, so it is not a measure of how much
sooner that start would have drawn.

**Amended 2026-09-30, P1 only.** P1 was written for a production host
compiled from Keliver's source (`portal-device-android`, which has a
`BuildConfig.DEV_ONLY` flag). The production host is now scaffolded by
`keliver-new-production-host.sh` and built from Maven Central; it is
production-only and has no such flag. P1 now reads: *the scaffolded host builds
from Maven Central, embeds `assets/keliver/portal_ed25519.pub` equal to the store's
`keys/ed25519.pub`, and is installed as its own app, not the generic development
host.* P2–P6 are unchanged; one check was added to P2: no empty-URL load attempt
on launch (U28). **Added the same day: P7** — with no bundle server answering,
the production host starts from the last bundle that loaded, verified again
with this app's key, and shows `Stockroom`. (Wording made precise 2026-10-06,
same check: the host looks up the newest bundle first, and only when that fails
starts from the bundle Zipline pinned in its cache.)

Verification is never disabled. The generic development host from the tools
bundle is used for the development route only; it refuses production by design
and is not rebuilt, patched or reconfigured here.
