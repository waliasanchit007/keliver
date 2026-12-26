# reference/checks: the phone session's app

One small app that a person opens on a phone and works through. Its guest (`app/src/jsMain/kotlin/screens`) is
ordinary Compose as an app author writes it: a menu, and one screen per row below, **the menu in the order you walk
them**. Nothing here starts a relay or touches a phone by itself.

A line says `PASS` or `FAIL` only where the app can know the truth (bytes that arrived, the error a request got).
What a field shows, what a list shows, what moved on screen, it cannot see: those lines say `look, …` and what to
compare. A `look` line turns to `FAIL` when what reached the app is already wrong.

It is built from **this checkout**: its libraries go into a disposable Maven repository, and its app, hosts and
bundles come from this checkout's scaffolders (the reference app's local-maven route). The menu shows the
commit it was built from. What the walk cannot check yet is listed at the bottom of the menu.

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
| `checks.apk` | the R8 release-like APK, `dev.keliver.sample`, debug-signed, reads `https://127.0.0.1:8697` |
| `Checks.app` | the iOS app, `dev.keliver.local.checks`, reads `http://<this Mac>:8697` |
| `site/` | the signed bundles: `v1` and `v2` (the menu's label), and the index that is served |

The iOS build is for the simulator unless `KELIVER_IOS_TEAM=<10-character team id>` is set (then a signed
iPhone build). `KELIVER_IOS_SERVER_HOST=<address>` overrides the Mac's `en0` address. After you change a
library, delete `reference/checks/build` first.

Both apps always open their Keliver screen with the route `checks://app`: today a screen opened without a route
has no way to close itself, and the Close row needs it.

## Serve

```sh
bash reference/checks/serve.sh            # Android: https://127.0.0.1:8697 (and /api/*, used by Http and Upload)
bash reference/checks/serve.sh --lan      # iPhone: plain http on this Mac's address
bash reference/checks/serve.sh v2         # publish v2 while a server runs (v1 puts v1 back)
bash reference/checks/serve.sh --bad-cert # a certificate the app does not trust (stop the other server first)
```

## Run on an Android emulator

From the checkout, with one emulator running (`adb devices` names it; `emulator-5554` here). Take API 34 or newer for
the Back row, and on API 34 turn on "Predictive back animations" in Developer options.

```sh
bash reference/checks/build.sh android
bash reference/checks/serve.sh                      # in a terminal of its own; leave it running
adb -s emulator-5554 uninstall dev.keliver.sample   # says Failure if it was not installed
adb -s emulator-5554 install reference/checks/build/checks.apk
adb -s emulator-5554 reverse tcp:8697 tcp:8697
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

## Android (A0 to A19)

In the menu's order. The minutes are what each row is planned to take, not a measurement: about 32 in all. Rows with a
letter (A8b and the others) came with the last bundle before 0.5.0 and take about 5 of them.

| | Min | Do | Read |
|---|---|---|---|
| A0 | 1 | Install, `adb reverse`, open (the commands above) | the menu says `built from commit <the one you built>` |
| A1 | 3 | **Scroll: Plain**, then **Scroll: Reports**, then **Scroll: Reports, slow guest**. In each: reset gfxinfo, 10 flings, read gfxinfo | Reports' janky frames are at most Plain's + 5; the position shown when the list stops is the row at the top; note the guest's longest gap |
| A2 | 1 | On **Scroll: Reports**: fling, stop it with a finger, then tap a row. 10 times | the list stops 10 of 10; the right row opens 10 of 10 |
| A3 | 1 | **Drag and slider**: drag the box out and back under the grey mark 5 times; drag the slider end to end | the counter reads 0 dp under the mark each time; the slider line says `PASS` and the thumb reaches both ends |
| A4 | 1.5 | **List**: with `adb shell screenrecord /sdcard/Download/a4.mp4` running, open an item, go back, fling at once, 5 times. Then `Open the slow item` | no blank or old frame; the list keeps its place; the slow item shows `Loading`, then its content |
| A5 | 3 | **Http**: get and post 1, 5 and 10 MiB; press back during the last one. Then the four request buttons, each as it says (server up, server stopped, the 90 s timeout, `serve.sh --bad-cert`; start the plain server again after) | every line says `PASS` twice, for the answer and for the gap (at most 700 ms); note the gap and `adb shell dumpsys meminfo dev.keliver.sample` |
| A6 | 0.5 | **Upload with progress**: `Upload 8 MiB`, then `Download 8 MiB` | each bar ends full, with the last count and the number of calls; `PASS` twice |
| A7 | 2.5 | **Typing**: steps 1–3 and 7–10 below (the others if you have the keyboards), then 1–3 and 8 with `Slow` on | no `FAIL`, and each field shows what its line says. With `Slow` on, step 1 may say `FAIL` when letters typed before Send are still waiting (`helloyou`): a known limit, U87 |
| A8 | 1.5 | **Typing: values**: steps 1, 6, 11 and 12 | no `FAIL`; the caret is where each line says |
| A8b | 1 | **Masks**: tap each field and type: 16 digits, then 12, then 12 (`adb shell input text`) | each line shows the digits the app holds, never dots or spaces; the fields show groups of four, the last four only, all dots from the 12th |
| A9 | 1.5 | **Swap**: note the version, `serve.sh v2`, wait 30 s, press Home (leave the **app**, not the screen) and open it again. Then open **Swap** again | after a start from the network the update is applied on return: the menu reads v2, with no blank frame; on Swap the label reads v2 and the field takes text. After a start from the stored copy it is only announced, and applied at the next start |
| A10 | 0.5 | **Sheets and tabs**: every button once; on the Second tab, press back | back closes the top thing; on the Second tab it goes to First |
| A10b | 2 | **Sheets: more**: `Open the draft sheet`; swipe it down, tap the scrim; `Discard`, then close it. Open, `Write a draft`, turn `The other sheet` on, `Discard`, press back. `Delete two`, `Undo` twice. Tap the search field, type, Enter | with a draft the sheet stays, after `Discard` it closes, on the other sheet too (back closes it with a draft as well, as in Compose); the answers name item 1 and then item 2; `Searched:` shows what you typed |
| A11 | 1 | **Windows**: `Open a Dialog`, type; close it. `Open the menu`, pick one. `Toggle a Popup`, then tap outside | the dialog's text goes into the dialog only (no `FAIL`); the menu opens a little to the right of its button; the menu and the popup show over the screen and close |
| A12 | 2.5 | **Back**: the list below | the list below |
| A12b | 1 | **Back: handlers**: `Open the drawer`, press back; turn `Back handler on` off (in the drawer), press back twice. Again on the screen: tap the search field, press back (the keyboard goes), back again; switch off, back twice | switch on: the count goes up and the drawer or search stays; off: back closes it, the next back leaves the screen |
| A12c | 1 | **Shared states**: type in the first field, `Change the field`; `Open the shared drawer`, `Change the sheet`, press back; `Next page`, `Change the pager` | both fields hold the one text; back closes the changed drawer; the changed pager stays on its page |
| A12d | 2.5 | **Back: kept screens**: parts 1 to 4 as the screen says: a drawer and a search bar left open under a second screen, a draft in a dialog and in a sheet, then the same with the back swipe, cancelled first | one press per step; each `Backs taken here` grows as the screen says (a press nothing took shows as no growth); nothing stays half open or dimmed |
| A13 | 0.5 | **Sections**: scroll the list and the grid | a header stays at the top until the next pushes it away; the grid's wide items fill their columns |
| A14 | 0.5 | **Themes**: press each button and chip | the two halves have their own colours; in each button the star has the colour of its words; the counts go up |
| A15 | 0.3 | **Icons and pictures** (right-to-left needs the owner's yes) | both arrows one colour, pointing the same way (left in right-to-left); the flag is sharp |
| A16 | 0.3 | **Links**: the web link | the browser opens and you can come back |
| A17 | 1 | **Platform**: each button and text | each does what the line under it says (the buzz only if the phone's touch vibration is on) |
| A18 | 1 | **Survives a kill**: choose a tab, type, `Count up`, scroll the lines; press Home, `adb shell am kill dev.keliver.sample`, open the app again | the same screen, tab, text, lines and `Kept`; `not kept` reads 0 (that shows the app was ended) |
| A19 | 0.5 | **Close**: type, press back; `Stay`; then `Close`, `Discard` | `Discard?` once; `Stay` keeps what you typed; `Discard` sends the app home, once; no `FAIL` line |

The app looks for a new bundle when it comes back to the front, at most every 30 s.

### A12: what back does

Android 12 and older show no back animation; the rest still holds.

1. On the **menu**, swipe back slowly: the app shrinks, then goes to the background. Open it, repeat and let go early: it stays.
2. **Back**, `Go deeper` twice: swipe back once; then swipe and bring the finger back: the screen stays.
3. From screen 1 (menu under it), two quick swipes: the menu, then the app leaves (on Android 16 the second may do nothing; two
   `keyevent 4` in one adb line are 70 ms apart, faster than a finger, and there the second may do nothing too).
4. `Go deeper` and swipe at once: note whether you stay in the app (the system may go home).
5. Swipe back with each open: `Back dialog`, `Back sheet`, `Back drawer`, the keyboard. Only that one closes, no dimming is left, and `Last back` has no `FAIL`.
6. Repeat 1 to 3 with the navigation bar's Back button and with `adb shell input keyevent 4`.
7. Swipe back while the slow item of **List** appears (on Android 16 it may be ignored), and on A9 just as v2 comes in: nothing breaks.

## Typing: the 12 steps (#585's script)

Each step, normally and then with `Slow` on. In a chat, tap its `Clear` button before each step: the chat's line
judges one send. Steps 6, 11 and 12 are on **Typing: values** (a `TextFieldValue` field, the text and its caret);
the others are on **Typing**. Record what you see.

1. Chat echo: `hello`, keyboard Send, `you` at once: one `hello` sent, the field reads `you`. Also the Send
   button, the StateFlow chat, and `Chat value` on **Typing: values**.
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
12. In the second phone field, eight digits fast (`98765432`), then tap between the 2nd and 3rd: the caret stays
    where you tapped.

The fields below step 1 (`Upper case`, `At most 10`, the tags) each say what to type. Type the tags by hand or with one
`adb shell input keyevent` a letter: `input text 'a,b,c,'` sends them in one burst, which U87 gets wrong.

## iPhone (I0 to I20)

Build with `KELIVER_IOS_TEAM=… bash reference/checks/build.sh ios`, serve with `serve.sh --lan`, then, in the menu's
order:

| | Do | Read |
|---|---|---|
| I0 | `xcrun devicectl device install app --device <id> reference/checks/build/Checks.app`; trust the profile; open; allow Local Network | the chooser shows `Checks` and `Native list`; the menu names your commit |
| I1 | 10 flings on **Scroll: Reports**; fling, stop with a finger, tap a row | as on Android |
| I2 | **Drag and slider**: as A3; then swipe from the edge on the slider | as on Android; the control keeps its drag |
| I3 | **List**: edge swipe back 10 times (slow, fast, cancelled half way); then the same swipes from mid-screen | a cancelled one stays, a completed one goes back, every time. Only a swipe that begins at the edge goes back (`Native list` also takes one from mid-screen on iOS 26 and later). Compose decides by the finger as it lifts: moving on, or still after 0.3 of the width, goes back |
| I4 | **Http**, without the bad certificate (the iPhone app uses plain http) | as on Android; memory from Xcode. A Debug build stops the guest's frames 3 to 4 times as long as a release build does: judge the frame gaps of I1 and I4 with release code |
| I5 | **Upload with progress**: `Upload 8 MiB`, then `Download 8 MiB` | as A6 |
| I6 | **Typing**: steps 1–3 and 7–10 | as above |
| I7 | **Typing: values**: steps 1, 6, 11 and 12 | as above |
| I7b | **Masks**: as A8b | as on Android |
| I8 | **Swap**: `serve.sh v2`, wait 30 s, leave the app and come back; open Swap again | as A9: the menu reads v2, with no blank frame, and the field takes text (the build looks for updates on return: `UPDATES = "on-resume"`) |
| I9 | **Sheets and tabs**: swipe back with a dialog, then a sheet, open; swipe from the edge on the tabs, also with right-to-left set on the phone | a dialog or a sheet stays: Compose on iOS closes neither on the swipe, close them by their own buttons, a tap outside or a swipe down; no dimming is left; the page wins at the edge, the control elsewhere |
| I9b | **Sheets: more**: as A10b, without back: swipe the sheet down and tap the scrim | as on Android |
| I10 | **Windows**: as A11 | as on Android |
| I11 | **Back**: `Go deeper` twice, edge swipes (completed and cancelled); swipe back with the dialog, the sheet, the drawer and the keyboard open | one screen at a time; the dialog and the sheet stay (I9); the drawer closes, also when the swipe was cancelled; with the keyboard open the swipe leaves the screen. All three are Compose's own rules on iOS, the same in an app without Keliver; `Last back` has no `FAIL` from a completed swipe |
| I11b | **Back: handlers**: as A12b, with an edge swipe for back | as on Android |
| I11c | **Shared states**: as A12c, with an edge swipe for back | as on Android |
| I11d | **Back: kept screens**: as A12d, with an edge swipe for back | as on Android |
| I12 | **Sections** | as A13 |
| I13 | **Themes** | as A14 |
| I14 | **Icons and pictures** (right-to-left needs the owner's yes) | as A15 |
| I15 | **Links**: the web link | Safari opens and you can return |
| I16 | **Platform** | each does what the line under it says |
| I17 | **Survives a kill**: choose, type, count, scroll; leave and come back; then end the app from the app switcher and open it | after leaving, all is there; after ending it, the app starts clean (as a Compose Multiplatform app) |
| I18 | **Close**: type, swipe back: `Discard?`, `Stay`. Wait 2 s, `Close`, `Stay`. Then tap `Close` while a back animation still runs, `Discard` | the dialog comes back each time; the text stays; the screen closes to the chooser once; nothing freezes |
| I19 | Stop the Mac server, close the app, open it | the last version runs |
| I20 | `bash scripts/keliver-gateb-ios-device.sh --device <id> --bundle-id dev.keliver.local.phonerun --team-file FILE --runs 10` | the script's table (it installs its own app) |

## Keyboards and screen readers (needs the owner's yes)

Hindi: step 4. Japanese: steps 1 and 4. TalkBack and VoiceOver: on **List** the `Loading` item and the Dismiss
button, and on **Swap**: each control is read once, in order.

## Proof without a phone

`./gradlew :keliver-nav-testing:test` opens every screen once, works the ones that can be driven without a
finger and gives a new guest the saved state of an ended one
(`keliver-nav-testing/src/test/kotlin/checks/ChecksAppTest.kt`). It reads this app's sources, not a build of the
hosts. `bash scripts/keliver-checks-serve-selftest.sh` runs the server against a made-up build folder (needs port
8697 free).
