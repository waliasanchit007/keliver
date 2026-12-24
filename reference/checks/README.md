# reference/checks: the phone session's app

One small app that a person opens on a phone and works through. Its guest (`app/src/jsMain/kotlin/screens`) is
ordinary Compose as an app author writes it: a menu, and one screen per row below. Each screen shows its own
counters (the longest frame gap, dropped frames, clicks, sent texts, the position reported last) and says
`PASS` or `FAIL` where the app can judge by itself, so you only read. Other lines say what only your eyes can
judge. Nothing here starts a relay or touches a phone by itself.

It is built from **this checkout**: its libraries go into a disposable Maven repository, and its app, hosts and
bundles come from this checkout's scaffolders (the reference app's local-maven route). The menu shows the
commit it was built from. Screens whose API is not in `main` yet are listed at the bottom of the menu
(`waits for #…`); their sources are in [`waiting/`](waiting/README.md).

## Build

Commit first (the library version is the HEAD commit). Then, from the checkout:

```sh
bash reference/checks/build.sh          # android and ios; or: build.sh android | build.sh ios
```

You get, in `reference/checks/build/`:

| File | What |
|---|---|
| `checks.apk` | the R8 release-like APK, `dev.keliver.sample`, debug-signed, reads `https://127.0.0.1:8497` |
| `Checks.app` | the iOS app, `dev.keliver.local.checks`, reads `http://<this Mac>:8497` |
| `site/` | the signed bundles: `v1` and `v2` (the menu's label), and the index that is served |

The iOS build is for the simulator unless `KELIVER_IOS_TEAM=<10-character team id>` is set (then a signed
iPhone build). `KELIVER_IOS_SERVER_HOST=<address>` overrides the Mac's `en0` address. After you change a
library, delete `reference/checks/build` first.

## Serve

```sh
bash reference/checks/serve.sh            # Android: https://127.0.0.1:8497 (and /api/*, used by the Http screen)
bash reference/checks/serve.sh --lan      # iPhone: plain http on this Mac's address
bash reference/checks/serve.sh v2         # publish v2 while a server runs (v1 puts v1 back)
bash reference/checks/serve.sh --bad-cert # a certificate the app does not trust (the Http screen)
```

Offline = stop the server. Timeout = the screen's "Request that times out" button.

## Before you start

- `adb uninstall dev.keliver.sample` before every install: the app refuses a bundle older than one it has run,
  so v1 after v2 is refused.
- The `Slow (300 ms)` switch is at the top of the menu. While it is on, every change in the typing fields, the drag
  box and the slider blocks the guest for 300 ms, and an item's details arrive 300 ms later.
- In the sheet's scroll rows, reset the frame counts with
  `adb shell dumpsys gfxinfo dev.keliver.sample reset` before, and read `adb shell dumpsys gfxinfo
  dev.keliver.sample` after. The app's own counters are the same idea and are on the screen.
- Settings changes (keyboards, TalkBack, VoiceOver, RTL) need the owner's yes.

## Android (A0 to A7)

| | Do | Read |
|---|---|---|
| A0 | `adb uninstall dev.keliver.sample; adb install reference/checks/build/checks.apk; adb reverse tcp:8497 tcp:8497`, then `serve.sh` in another terminal, then open the app | the menu shows the commit you built |
| A1 | **Scroll**: Plain, then Reports, then Reports with `Slow` on. In each: reset gfxinfo, 10 flings, read gfxinfo | Reports' janky frames are at most Plain's + 5; the screen's longest gap and dropped frames |
| A2 | On Reports: fling, stop it with a finger, tap a row. 10 times | the row you tapped is the one the screen says; `clicks` goes up once per tap |
| A3 | **Drag and slider**: drag back to the mark 5 times; drag the slider end to end | the position line and the slider's verdict |
| A4 | **List with a slow item**: open, back, open, fling (record with `adb shell screenrecord /sdcard/list.mp4`) | it opens with no blank frame; the slow item shows `Loading` then its content; the list keeps its place after back |
| A5 | **Http**: 1, 5 and 10 MiB, get and post; press back during the last one; then stop the server (offline), "Request that times out", and `serve.sh --bad-cert` | each row is `PASS`; longest frame gap at most 700 ms; `adb shell dumpsys meminfo dev.keliver.sample` settles |
| A6 | **Typing**: the 12 steps below, then again with `Slow` on | the screen's `PASS` / `FAIL` lines |
| A7 | **Swap**: note the version, `serve.sh v2`, leave the screen and come back, with a field focused | the version turns to v2; no crash, no stuck keyboard |

Then **Sheets, dialogs and tabs** (every button once; back closes the top thing, the tab's `BackHandler` takes back
once), **Close** (`Discard?` appears once, `Stay` keeps what you typed) and **Links** (a web link opens the
browser and you can come back).

## Typing: the 12 steps (#585's script)

Each step, normally and then with `Slow` on. Steps that need a `TextFieldValue` field (6 and 12 with a caret in
the middle) wait for #585: the String field here is what `main` has, so a caret may jump there, and
step 11's refused characters may merge. Record what you see.

1. Chat field 1: `hello`, keyboard Send, `you` at once: one `hello` sent, the field reads `you`. Also the Send
   button and the StateFlow field.
2. Slow chat: double-tap Send. Record it (a known limit).
3. Autocorrect `helo ` then Send at once: the corrected word once, the field empty.
4. A Hindi word, Send, the next word at once.
5. iPhone only: Japanese Romaji and Kana, steps 1 and 4.
6. Ten digits fast: `98765-43210`, caret at the end.
7. Filtering field: `12a3` becomes `123`.
8. Middle of the long text ("Step 8"): type, delete and drag the caret: no jump.
9. Tap the chip, then type ` please`: `Yes please`.
10. Type, then tap outside: the final text is validated.
11. Refusing field: `12a34`, then `12a3b4`: `1234` both times.
12. Eight digits fast into the phone field, then tap between the 2nd and 3rd: the caret stays when the dash
    appears.

## iPhone (I0 to I10)

Build with `KELIVER_IOS_TEAM=…`, serve with `serve.sh --lan`, then:

| | Do | Read |
|---|---|---|
| I0 | `xcrun devicectl device install app --device <id> reference/checks/build/Checks.app`; trust the profile; open; allow Local Network | the menu (the chooser shows `Checks` and `Native list`) |
| I1 | **List**: edge swipe back 10 times; then the same in `Native list` | the two feel the same |
| I2 | Swipe from the edge on the pager, slider, tabs, and with right-to-left set on the phone | the page wins at the edge, the control elsewhere |
| I3 | Swipe back with a dialog, then a sheet, open (**Sheets, dialogs and tabs**) | the dialog or sheet goes first; the page stays |
| I4 | **Close**: type, then swipe: `Discard?`, press `Stay` | the screen and its text stay |
| I5 | A2 and A3, and flings on Reports | as on Android |
| I6 | The typing steps | as above |
| I7 | A5 (Http) | as on Android |
| I8 | Stop the Mac server, kill the app, open it | the last version runs |
| I9 | **Links**: a web link | Safari opens and you can return |
| I10 | `bash scripts/keliver-gateb-ios-device.sh --device <id> --bundle-id dev.keliver.local.phonerun --team-file FILE --runs 10` | the script's table (it installs its own app) |

## Keyboards and screen readers (needs the owner's yes)

Hindi: step 4. Japanese: steps 1 and 4. TalkBack and VoiceOver: on **List with a slow item** the `Loading`
item and the Dismiss button, and on **Swap**: each control is read once, in order.

## Proof without a phone

`./gradlew :keliver-nav-testing:test` opens every screen once and works the ones that can be driven without a
finger (`keliver-nav-testing/src/test/kotlin/checks/ChecksAppTest.kt`). It reads this app's sources, not a
build of the hosts. `bash scripts/keliver-checks-serve-selftest.sh` runs the server against a made-up build
folder (needs port 8497 free).
