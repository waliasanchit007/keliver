# reference/checks: the phone session's app

One small app that a person opens on a phone and works through. Its guest (`app/src/jsMain/kotlin/screens`) is
ordinary Compose as an app author writes it: a menu, and one screen per row below, **the menu in the order you walk
them**. Nothing here starts a relay or touches a phone by itself.

A line says `PASS` or `FAIL` only where the app can know the truth (bytes that arrived, the error a request got).
What a field shows, what a list shows, what moved on screen, it cannot see: those lines say `look, …` and what to
compare. A `look` line turns to `FAIL` when what reached the app is already wrong.

It is built from **this checkout**: its libraries go into a disposable Maven repository, and its app, hosts and
bundles come from this checkout's scaffolders (the reference app's local-maven route). The menu shows the
commit it was built from. Screens whose API is not in `main` yet are listed at the bottom of the menu
(`waits for #…`); their sources are in [`waiting/`](waiting/README.md).

## Build

Commit first: the library version is the HEAD commit, and the script refuses uncommitted changes. From the checkout:

```sh
bash reference/checks/build.sh            # Android only
bash reference/checks/build.sh ios        # iOS only
bash reference/checks/build.sh all        # both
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

Both apps always open their Keliver screen with the route `checks://app`: today a screen opened without a route
has no way to close itself, and the Close row needs it.

## Serve

```sh
bash reference/checks/serve.sh            # Android: https://127.0.0.1:8497 (and /api/*, used by the Http screen)
bash reference/checks/serve.sh --lan      # iPhone: plain http on this Mac's address
bash reference/checks/serve.sh v2         # publish v2 while a server runs (v1 puts v1 back)
bash reference/checks/serve.sh --bad-cert # a certificate the app does not trust (stop the other server first)
```

## Run on an Android emulator

From the checkout, with one emulator running (`adb devices` names it; `emulator-5554` here):

```sh
bash reference/checks/build.sh android
bash reference/checks/serve.sh                      # in a terminal of its own; leave it running
adb -s emulator-5554 uninstall dev.keliver.sample   # says Failure if it was not installed
adb -s emulator-5554 install reference/checks/build/checks.apk
adb -s emulator-5554 reverse tcp:8497 tcp:8497
adb -s emulator-5554 shell monkey -p dev.keliver.sample -c android.intent.category.LAUNCHER 1
```

On an iOS simulator: `build.sh ios`, `serve.sh --lan`, then
`xcrun simctl install booted reference/checks/build/Checks.app` and
`xcrun simctl launch booted dev.keliver.local.checks`.

## Before you start

- Uninstall before every install: the app refuses a bundle older than one it has run, so v1 after v2 is refused.
- The `Slow (300 ms)` switch is at the top of the menu. While it is on, every change in the typing fields, the drag
  box and the slider blocks the guest for 300 ms, and an item's details arrive 300 ms later.
- In the scroll rows, reset the frame counts with `adb shell dumpsys gfxinfo dev.keliver.sample reset` before, and
  read `adb shell dumpsys gfxinfo dev.keliver.sample` after.
- The app's own `Guest frames` line (on the two Reports screens and Http) counts the **guest's** frames only. It
  does not see the host's: a list that stutters on screen can show no dropped frame, above all on iPhone, where
  there is no gfxinfo. Judge smoothness by eye or with Instruments.
- Settings changes (keyboards, TalkBack, VoiceOver, RTL) need the owner's yes.

## Android (A0 to A7)

| | Do | Read |
|---|---|---|
| A0 | Install, `adb reverse`, open (the commands above) | the menu says `built from commit <the one you built>` |
| A1 | **Scroll: Plain**, then **Scroll: Reports**, then **Scroll: Reports, slow guest**. In each: reset gfxinfo, 10 flings, read gfxinfo | Reports' janky frames are at most Plain's + 5; the position shown when the list stops is the row at the top; note the guest's longest gap |
| A2 | On Reports: fling, stop it with a finger, then tap a row. 10 times | the list stops 10 of 10; the right row opens 10 of 10 |
| A3 | **Drag and slider**: drag the box out and back onto the mark 5 times; drag the slider end to end | the counter reads 0 dp on the mark each time; the slider line says `PASS` and the thumb reaches both ends |
| A4 | **List**: with `adb shell screenrecord /sdcard/Download/a4.mp4` running, open an item, go back, fling at once, 10 times. Then `Open the slow item` | no blank or old frame; the list keeps its place; the slow item shows `Loading`, then its content |
| A5 | **Http**: get and post 1, 5 and 10 MiB; press back during the last one. Then the four request buttons, each as it says (server up, server stopped, the 90 s timeout, `serve.sh --bad-cert`) | every line says `PASS` twice, for the answer and for the gap (at most 700 ms); note the gap and `adb shell dumpsys meminfo dev.keliver.sample` |
| A6 | **Typing**: steps 1–3 and 6–10 below (the others if you have the keyboards), then again with `Slow` on | no `FAIL`, and each field shows what its line says |
| A7 | **Swap**: note the version, `serve.sh v2`, wait 30 s, press Home (leave the **app**, not the screen) and open it again, with the field focused | the label turns to v2 with no blank frame; the field is still usable |

The app looks for a new bundle when it comes back to the front, at most every 30 s.

Then the rest of the menu:

- **Sheets and tabs**: every button once; back closes the top thing; on the Second tab, back goes to First.
- **Close**: type, press back: `Discard?` once; `Stay` keeps what you typed. Then `Close`, `Discard`: the app goes home,
  once. A `FAIL` line on the screen means it did not close.
- **Links**: the web link opens the browser and you can come back.
- **Platform**: each button and text does what the line under it says.

## Typing: the 12 steps (#585's script)

Each step, normally and then with `Slow` on. In a chat, tap its `Clear` button before each step: the chat's line
judges one send. Steps that need a `TextFieldValue` field (6 and 12 with a caret in the middle) wait for #585: the
String field here is what `main` has, so a caret may jump there, and step 11's refused characters may merge.
Record what you see.

1. Chat echo: `hello`, keyboard Send, `you` at once: one `hello` sent, the field reads `you`. Also the Send
   button and the StateFlow chat.
2. Slow app chat: double-tap Send. If it sends twice its line says `FAIL`: a known limit, record it.
3. Autocorrect: `helo ` then Send at once: the corrected word once, the field empty.
4. A Hindi word, Send, the next word at once.
5. iPhone only: Japanese Romaji and Kana, steps 1 and 4.
6. Ten digits fast (`9876543210`): `98765-43210`, caret at the end.
7. Filtering field: `12a3` becomes `123`.
8. Middle of the long text ("Step 8"): type, delete and drag the caret: no jump.
9. Tap the chip, then type ` please`: `Yes please`.
10. Type, then tap outside: the final text is validated.
11. Refusing field: `12a34`: `1234`. Empty it, `12a3b4`: `1234` again.
12. Empty the phone field, eight digits fast (`98765432`), then tap between the 2nd and 3rd: the caret stays when
    the dash appears.

The fields below step 1 (`Upper case`, `At most 10`, the tags) each say what to type.

## iPhone (I0 to I10)

Build with `KELIVER_IOS_TEAM=… bash reference/checks/build.sh ios`, serve with `serve.sh --lan`, then:

| | Do | Read |
|---|---|---|
| I0 | `xcrun devicectl device install app --device <id> reference/checks/build/Checks.app`; trust the profile; open; allow Local Network | the chooser shows `Checks` and `Native list`; the menu names your commit |
| I1 | **List**: edge swipe back 10 times (slow, fast, cancelled half way); then the same swipes from mid-screen | a cancelled one stays, a completed one goes back, every time; the same as in `Native list` |
| I2 | Swipe from the edge on the pager, slider (**Drag and slider**) and tabs (**Sheets and tabs**), and with right-to-left set on the phone | the page wins at the edge, the control elsewhere |
| I3 | **Sheets and tabs**: swipe back with a dialog, then a sheet, open | the dialog or sheet goes first; the page stays; no dimming is left |
| I4 | **Close**: type, swipe back: `Discard?`, `Stay`. Wait 2 s, `Close`, `Stay`. Then tap `Close` while a back animation still runs, `Discard` | the dialog comes back each time; the text stays; the screen closes to the chooser once; nothing freezes |
| I5 | A2 and A3, and 10 flings on Reports | as on Android |
| I6 | Typing steps 1–3 and 6–10 | as above |
| I7 | A5 (**Http**), without the bad certificate: the iPhone app uses plain http | as on Android; memory from Xcode |
| I8 | Stop the Mac server, close the app, open it | the last version runs |
| I9 | **Links**: the web link | Safari opens and you can return |
| I10 | `bash scripts/keliver-gateb-ios-device.sh --device <id> --bundle-id dev.keliver.local.phonerun --team-file FILE --runs 10` | the script's table (it installs its own app) |

## Keyboards and screen readers (needs the owner's yes)

Hindi: step 4. Japanese: steps 1 and 4. TalkBack and VoiceOver: on **List** the `Loading` item and the Dismiss
button, and on **Swap**: each control is read once, in order.

## Proof without a phone

`./gradlew :keliver-nav-testing:test` opens every screen once and works the ones that can be driven without a
finger (`keliver-nav-testing/src/test/kotlin/checks/ChecksAppTest.kt`). It reads this app's sources, not a
build of the hosts. `bash scripts/keliver-checks-serve-selftest.sh` runs the server against a made-up build
folder (needs port 8497 free).
