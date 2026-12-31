# The 0.4 line's host output, byte for byte

`*.sha256` here are the sha256 of every file the host scaffolders write for a
Keliver **0.4.1** app (the selftests' fixture app `com.example.demo`, their
dummy key, the servers and channel each selftest passes):

| manifest | written by | checked by |
|---|---|---|
| `android.sha256` | `keliver-new-production-host.sh` (`host-android/`) | `keliver-new-production-host-selftest.sh` |
| `android-embed.sha256` | `keliver-new-production-host.sh --embed` (the library module, into an app on AGP 8.12.0) | the same |
| `ios.sha256` | `keliver-new-ios-host.sh` (`host-ios/`) | `keliver-new-ios-host-selftest.sh` |
| `ios-embed.sha256` | `keliver-new-ios-host.sh --embed` | the same |

Not hashed anywhere: `gradlew`, `gradlew.bat` and `gradle/wrapper/gradle-wrapper.jar`.
Only the iOS `--embed` module has them, copied from the app (in the selftest,
this checkout's own wrapper), so they would change with every wrapper bump; the
selftest checks them as copies of the app's instead. The module's
`gradle-wrapper.properties` is the scaffolders' template and stays hashed.

They were recorded from the scaffolders of `77fdf8f81` (PR #299 before its
review fixes, whose 0.4.1 output was compared file by file with `origin/main`'s:
the only differences are template comments that name the 0.5 line), so they
keep the line table (`scripts/keliver-runtime-line.sh`) and every template edit
for a later line from changing what a 0.4.x app's host gets. A deliberate change to the 0.4 line's output rewrites them: run the
selftest with `--write-manifests` after its directory (or `KELIVER_HOST_MANIFEST_WRITE=1`), and say why in the PR.

Changes since:
- `android-embed.sha256`, `./build.gradle`: the template's comment about the 0.5
  line now says Kotlin 2.4.21 (#303 moved the line off 2.4.20). Comment only:
  every other file, and every other line of this one, is unchanged.
- `android-embed.sha256`, `./build.gradle` again: that comment no longer names
  any line's versions; it points to `keliver-runtime-line.sh`'s table instead
  (review of #299, decision 2), so a later change to the table cannot touch
  this manifest. Comment only, as before.
- `ios-embed.sha256`: `gradlew` and `gradle-wrapper.jar` removed (see above).
- All four, deliberately (NF5 H0, docs/SHOW_BEFORE_COMPUTE.md section 9). Why the 0.4 line's
  output moves for a 0.5 change: the host Kotlin is one source for every line, and H0 adds the
  seam that keeps the 0.5 libraries' API out of it from now on: one file per line,
  `production-host/src/line-<line>/kotlin/KeliverLine.kt`. Calling through that seam changes the
  shared files once, on every line. The alternative, keeping the 0.4 output byte-identical, needs
  per-line blocks inside `KeliverHost.kt`, `KeliverScreen.kt` and `MainViewController.kt`, which
  every NF5 host PR after this one (A5's start table, session, off switch) would have to extend.
  What a 0.4.x app's host gets now:
  - new: the 0.4 line's own files, `KeliverLine.kt` (no host features handed to Treehouse,
    `TreehouseContent` called as before, without a back gate) and `HostFeatures.kt` (declares
    none, `emptySet()`); `HostFeaturesTest.kt` (in the hosts with JVM tests; it checks the form
    of the names only); `ReleaseIdentity.kt` (and `ReleaseIdentityTest.kt` on Android). The iOS
    host takes `HostFeatures.kt`, `HostFeaturesTest.kt` and `ReleaseIdentity.kt` from the
    Android templates, as it takes `KeliverLine.kt`; the iOS templates keep no copies;
  - changed: `KeliverHost.kt` and `MainViewController.kt` (the spec's base class is
    `KeliverSpec`; the last good bundle's record also carries the loaded release's sequence and
    module digest, and is written with `commit()` on Android and `synchronize()` on iOS, as the
    crash ledger already is) and `KeliverScreen.kt` (the update swap calls
    `KeliverTreehouseContent(backEnabled = !hidden)`, which the 0.4 copy ignores).
  The one behaviour change on the 0.4 line is that record: two more keys, nothing on 0.4 reads
  them, and it is written through before the load is reported. The reference-app and ios-host
  workflows build and run this output on a pull request.
  The host features are declared per line (review of #316, M2): a feature declared later goes
  into `line-0.5/kotlin/HostFeatures.kt` only, so it changes none of these manifests (one
  exception, MS4-04, below: a 0.4 host has no `schemaMismatch` to override, so the shared
  listener and `reportReason` had to move once; the maintainer accepted it, 2026-11-28). Rewritten
  once more in that review round, for `HostFeatures.kt` and `HostFeaturesTest.kt` (above),
  `KeliverLine.kt` (its header names the line's two files) and `KeliverScreen.kt` (a comment that
  now says what back does on each line).
- All four, deliberately (MS4-04, schema-mismatch reports). The feature is declared in
  `line-0.5/kotlin/HostFeatures.kt` and checked in the 0.5 line's own test file
  (`line-0.5/test/kotlin/SchemaMismatchReportsTest.kt`, which no 0.4.x host gets), as H0 set out.
  What it does, though, is a report, and only the host's shared listener and report code can make
  one: no per-line file reaches the host's report function. So three files move, and no file is
  added or removed:
  - `KeliverLine.kt` (the 0.4 line's): a `KeliverEventListener` base class, whose
    `onSchemaMismatch` nothing calls on this line (its Treehouse has no once-per-tag hook);
  - `KeliverHost.kt` and `MainViewController.kt`: the code-load listener extends it and, when it
    is called, reports through the host's report path;
  - `BundleIndex.kt` (both hosts): the `schema-mismatch` outcome and its reason in
    `reportReason`.
  No behaviour changes on the 0.4 line: an unknown tag is ignored silently, as before.
- All four, deliberately (MS4-23, the generated API's compatibility gate, design section 33). The
  gate is in the shared host Kotlin, the same code on every line, as the bridge and engine gates
  are: a per-line copy would put the lookup skip and the load refusal into a 0.4 file and a 0.5
  file to keep in step. Three files move, and none is added or removed:
  - `BundleIndex.kt` (both hosts): `compose` joins the known constraints; the host's levels
    (`composeLevelsOf(HostFeatures.implemented)`), the lookup skip in `admits`, the manifest check
    in `ManifestPinningHttpClient`, and the `compose-missing` reason in `reportReason`;
  - `KeliverHost.kt` and `MainViewController.kt`: the cache-start and fall-back check
    (`AcceptCachedBundle`) reads `keliver.compose` too, and a compose refusal marks the bundle
    unloadable. (The crash rollback's kept copy is checked in `ManifestPinningHttpClient`, above.)
  The behaviour change on the 0.4 line: a 0.4 host declares no generated group
  (`HostFeatures.kt` is `emptySet()`), so it skips and refuses every bundle whose manifest carries
  `keliver.compose`. A bundle built for the 0.4 line has no such field and loads as before; a
  generated-API bundle could not have run on a 0.4 host anyway, and now it is refused before
  it loads, reported as `compose-missing`.
  Recomputed once more when the design section was renumbered (#403 took 32, so the gate's is 33):
  `BundleIndex.kt`'s header comment names it, so its hash moved in all four manifests, and nothing else did.
- All four, MS4-32 R1 (PR #423): the gate for a bundle without `keliver.compose` lives in the same shared
  `BundleIndex.kt` (`HostFacts.legacy`, `manifestComposeProblem(…, legacy)`, `legacyOnlyBundle` (removed again, see the last entry), the `compose-legacy`
  reason), and it reads `HostFeatures.servesLegacySchema`, so the 0.4 line's `HostFeatures.kt` declares it (`true`: a 0.4 host
  renders the legacy schema only). Two files move in each manifest, `BundleIndex.kt` and `HostFeatures.kt`; no behaviour
  changes on the 0.4 line (`true` is the old rule: no field means legacy and is admitted). Recomputed from the selftests'
  own output (only those two lines of each manifest differ).
- All four, MS4-32 slice 1 (PR #427): the seam moves the widget-system and host-protocol choice out of
  the shared host Kotlin into each line's `KeliverLine.kt` (`lineWidgetSystem`,
  `LINE_HOST_PROTOCOL_FACTORY`), and `BundleIndex.kt` gains `cachedManifestProblem`, the one function
  both hosts' cache start (`AcceptCachedBundle`) now calls. Files that move: `KeliverLine.kt` and
  `BundleIndex.kt` in all four; `KeliverHost.kt` and `KeliverScreen.kt` in the two Android manifests;
  `MainViewController.kt` in the two iOS ones. No `build.gradle` changed (the line's `dependencies`
  file fills the same two lines at the same indent) and nothing else moved. No behaviour change on
  the 0.4 line: the same classes are called, and the cache start's checks run in the same order.
- All four, MS4-32 slice 2's fix round (owner decision D1, "removed"): `legacyOnlyBundle` is deleted from the shared
  `BundleIndex.kt` (and one KDoc sentence that named it). It could never return true on a 0.4 host (`legacy` true with
  no declared group means "nothing to limit") and no host renders both schemas, so nothing behaves differently. One
  file moves, `BundleIndex.kt`, one line in each of the four manifests, and nothing else. Recomputed from the
  selftests' own output (`KELIVER_HOST_MANIFEST_WRITE=1`).
- All four, MS4-23's extras key (design §33.2): the shared `BundleIndex.kt`'s key grammar accepts `extras`
  (`COMPOSE_KEY`, `COMPOSE_ITEM`, `composeKeyOk` and their KDoc). One file moves, `BundleIndex.kt`, one line in each of the
  four manifests, and nothing else. No behaviour change on the 0.4 line: it declares no generated level, so it refuses every
  bundle that carries `keliver.compose`, with or without `extras`. Recomputed from the selftest's own output.
- All four, deliberately (the first start, when the server cannot be reached at once): the shared
  `StartPolicy.kt` gains `lookupAgainAfter` and `askAgain` (and `StartPolicyTest.kt` their tests;
  Android also gains `LookupStalledTest.kt`), and on Android `KeliverHost.kt` uses them (a start with
  nothing cached and no kept rollback bundle asks again, at most twice within the lookup's 10 s, after
  a connect or read timeout, a refused or closed connection; never with no active network, never after
  a TLS, cleartext or key refusal; "No bundle" is looked up again when a screen comes back to the
  front) and `KeliverScreen.kt`'s default unavailable screen offers Try again for "No bundle". The 0.4 line
  gets the same behaviour change, because the host Kotlin is one source for every line: a first start
  that used to show "No bundle" after one 5 s connect now tries for the rest of the 10 s it already had.
  The iOS manifests move for `StartPolicy.kt` and `StartPolicyTest.kt` only (iOS does not call it yet).
  Hashes taken from the selftests' own FAIL lines (old and new, file by file); nothing else moved.
- All four, deliberately (iOS first start and background): the shared `StartPolicy.kt`'s `askAgain` is `inline` (so
  iOS's suspending request and `delay` fit it; both copies identical), which moves the Android manifests too. The iOS
  manifests also gain `LookupStall.kt`, `LookupStallTest.kt`, `UrlSessionErrorTest.kt` and `AppBackgroundWatchTest.kt`,
  and move for `IosHttp.kt` (the lookup request keeps NSURLError's code), `MainViewController.kt` (asks again with
  nothing cached; "No bundle" has Try again and looks again on return) and `UiStart.kt` (`AppBackgroundWatch`). A 0.4.x
  app's iOS first start therefore behaves as the Android one does. Rewritten with `KELIVER_HOST_MANIFEST_WRITE=1`.
- All four, deliberately (host security before 0.5.0). Every finding is in host Kotlin that is one source for every
  line, so a 0.4.x app's host gets the same changes:
  - a bundle's downloads are bounded in decoded bytes and in time (`BundleIndex.kt`; Android's new `BundleDownloads.kt`
    and its test, iOS's `IosHttp.kt` and `BundleDownloadTest.kt`);
  - the build's lowest sequence, the signed `keliver.channel` and `keliver.requires` (`BundleIndex.kt`,
    `KeliverHost.kt`, `MainViewController.kt`; the setting in `build.gradle`, `gradle.properties` or
    `keliver.properties`, and `HostConfig.kt`): nothing changes until the app sets a minimum or a bundle carries the
    fields, which every published 0.4.x bundle lacks;
  - `KeliverRoute.from` takes the allowed schemes and web hosts (`KeliverRoute.kt`, its test, `MainActivity.kt`): an app
    that calls it names its own links, or it does not compile;
  - the guest's database is out of backups unless one setting says otherwise, and an existing one is moved
    (`AndroidSqlHost.kt`, the new `GuestDatabase.kt` and its test; `IosSqlHost.kt` and `IosSqlHostTest.kt`);
  - a release log names an exception's class only (`KeliverHost.kt`, `MainViewController.kt`).
  After the security review, in the same files:
  - one deadline for a whole load when a good bundle is cached, 8 MiB for a module and 16 MiB for a load, and an index
    or manifest nested deeper than 64 levels is refused unparsed (this line's kotlinx.serialization 1.9.0 recurses
    without a limit);
  - a release build prints its lowest sequence, warns at 0, and refuses a misspelled property (`build.gradle`);
  - two databases of the guest are logged once and both kept; a release log has a refusal's category and no URL or
    server's answer; a debug build says why a link was dropped, and a host listed with its scheme's own port matches.
  Rewritten with `KELIVER_HOST_MANIFEST_WRITE=1`.
- All four, deliberately (the iOS parity fixes). On both hosts "Not loaded" (offline, with no bundle on the phone) can be
  tried again as "No bundle" already could, and a screen that comes back to the front does so itself: `KeliverHost.kt` and
  `KeliverScreen.kt` on Android, `MainViewController.kt` on iOS. The iOS manifests also gain `ScreenSignals.kt` and
  `ScreenSignalsTest.kt`: the crash marker is cleared by UIKit's background notice too, not only by the lifecycle's. All
  four gain `ScreenClose.kt` (and its test, but for the Android library module, which carries no tests): a guest's second close of
  a screen, or one that arrives after it went, closes nothing. The shared `StartPolicy.kt` gains `loadNotLoadedAgain`, with its tests. A 0.4.x app's host gets all of it, because the host
  Kotlin is one source for every line; the bundle cache's place and the back swipe are the 0.5 libraries' and do not
  reach it. Hashes taken from the selftests' own FAIL lines; nothing else moved.
- All four, deliberately (review of #598): a screen that stayed after its `onClose` can close again. The shared
  `ScreenClose.kt` ignores further closes for a second after `onClose` returned or threw and while the screen is
  stopped, not until the screen is next shown. `ScreenClose.kt` and `ScreenCloseTest.kt` move, `KeliverScreen.kt` in the
  two Android manifests and `MainViewController.kt` in the two iOS ones. Rewritten with `KELIVER_HOST_MANIFEST_WRITE=1`.
- All four, deliberately (end of #592). A debug build can trust the development store's key without changing the
  release's: `build.gradle` (an optional `src/debug/keliver/portal_ed25519.pub`) and `KeliverHost.kt` on Android,
  `HostConfig.kt` (`PORTAL_DEBUG_PUBLIC_KEY_HEX`, empty), `build.gradle` and `MainViewController.kt` on iOS. The
  fall-back to the last good bundle has a deadline of its own (`BundleIndex.kt`, `pinFallback`). Rewritten with
  the selftests' `--write-manifests`.
- All four, deliberately (#592 and #598 landed together). The line "trying again: …" names an exception's class and
  category only in a release build, as the host's other lines do: `StartPolicy.kt`'s `loadNotLoadedAgain` hands over what was
  thrown (`onThrown`) and not a text, so `StartPolicyTest.kt`, `KeliverHost.kt` and `MainViewController.kt` move with it.
  `KeliverTiming.kt` does the same in a Benchmark build. No other behaviour changes. Rewritten with `--write-manifests`.
- `android.sha256`, `ios.sha256` and `ios-embed.sha256`, deliberately (review of #615, finding 5): on iOS a journal that an
  interrupted move left at the guest database's new place no longer stops every later move (`IosSqlHost.kt`), as it never did on
  Android; both have a test for it (`IosSqlHostTest.kt`, `GuestDatabaseTest.kt`, which the Android library module does not carry).
  Rewritten with `--write-manifests`.
- All four, deliberately (review of #620): the guest database's journals are copied to the new place and the old ones are deleted
  after the database has moved, so a host killed between any two steps, or on a full disk, leaves a whole database to whatever starts
  next. `GuestDatabase.kt`, `AndroidSqlHost.kt` (it syncs the folders) and `GuestDatabaseTest.kt` on Android, `IosSqlHost.kt` and
  `IosSqlHostTest.kt` on iOS. Rewritten with `--write-manifests`.
- All four, deliberately (the last two points of #620's review): on Android one host or process moves the guest database and the
  others wait for it (`GuestDatabase.kt`); on both platforms the folders are synced before a start deletes the journals of a move
  that was stopped (`GuestDatabase.kt`, `IosSqlHost.kt`, `IosSqlHostTest.kt`). Rewritten with `--write-manifests`.
- `ios.sha256` and `ios-embed.sha256`, deliberately (#624): a test only. `IosSqlHostTest.kt` makes Apple's SQLite write a part of the
  killed app's open transaction, which it had not. Rewritten with `--write-manifests`.
- All four, deliberately (the hosts' hardening before 0.5.0): the guest's SQL stays in its own database. The new `GuestSql.kt`, the
  same file on both hosts, is called by `AndroidSqlHost.kt` and `IosSqlHost.kt` before a statement runs; its tests are
  `GuestSqlTest.kt` (the Android library module carries none) and, on iOS, `IosSqlHostTest.kt`. A 0.4.x app's host gets it because
  the host Kotlin is one source for every line. Rewritten with `--write-manifests`.
- All four, deliberately (the same hardening): `BundleIndex.kt`, the same file on both hosts, knows the signed `keliver.app` and the `app` item of `keliver.requires`, and `KeliverHost.kt` and `MainViewController.kt` name the refusal. A 0.4.x host carries no name of its own, so it takes every bundle it took before; one that requires `app` it refuses, as it did. Rewritten with `--write-manifests`.
- `ios.sha256` and `ios-embed.sha256`, deliberately (the same hardening): bundle downloads have a URL session of their own (`IosHttp.kt`), which keeps no cookies, credentials or cache and uses none of the app's; the limits and deadlines are as they were. Test: `BundleDownloadTest.kt`. Rewritten with `--write-manifests`.
- All four, deliberately (review of the same hardening): in `GuestSql.kt` white space is read as SQLite reads it. Tests: `GuestSqlTest.kt` (not in the Android library module) and, on iOS, `IosSqlHostTest.kt`. Rewritten with `--write-manifests`.
- All four, deliberately (a guest that is still busy is not healthy). At the end of the crash window a host asks the thread the
  guest runs on to run an empty task, and writes the bundle down as healthy only once it has: `CrashRollback.kt`
  (`healthyOnceItAnswers`) and its test, `KeliverHost.kt` on Android and `MainViewController.kt` on iOS. The limits that end such a
  guest are the 0.5 line's and do not reach it. Rewritten with `--write-manifests`.
- All four, deliberately (review of #654). The shared `BundleIndex.kt` has two more reasons for a report, `no-answer` and `memory-limit`,
  for a guest over one of the 0.5 line's limits; the KDoc of `KeliverHost.kt` and `MainViewController.kt` lists them. A 0.4 host never
  sends them: its library has no such limits. Rewritten with `--write-manifests`.
- All four, deliberately (the security round lands together): the changes above in one tree. Rewritten with `--write-manifests`.
- All four, deliberately (three small refusals and a log line). `GuestSql.kt` refuses `PRAGMA writable_schema`; `ExternalLinkPolicy.kt`
  (Android) refuses an `intent:` link that names neither data nor a package; a release build's log line for a guest that ended says the
  report's reason word beside the exception's class (`guestFailureForLog` in `BundleIndex.kt`, called by `KeliverHost.kt` and
  `MainViewController.kt`). Rewritten with `--write-manifests`.
- All four, deliberately (a guest's query cannot take the app's memory or keep the database). In `GuestSql.kt` one result has a limit and
  a statement can be ended; `AndroidSqlHost.kt` and `IosSqlHost.kt` use both, one statement at a time on Android too, as on iOS. Tests:
  `GuestSqlTest.kt` (not in the Android library module) and, on iOS, `IosSqlHostTest.kt`. Rewritten with `--write-manifests`.
- All four, deliberately (review of the same change). `GuestSql.kt`: one result holds at most 8 Mi characters. `AndroidSqlHost.kt`: a query has the
  columns its table has now. `IosSqlHost.kt`: an argument SQLite does not take fails the call. `StartPolicy.kt`, called by `KeliverHost.kt` and
  `MainViewController.kt`: a stored release that has not run here is asked about first (a 0.4 host records a release as it runs, so it does not meet
  this). Tests: `StartPolicyTest.kt` and, on iOS, `IosSqlHostTest.kt`. Rewritten with `--write-manifests`.
- All four, deliberately (third review of the same change). When crash rollback goes back to the kept release, no other sequence is taken
  from Zipline's cache: `BundleIndex.kt` (`cachedBundleProblem`), asked by `KeliverHost.kt` and `MainViewController.kt`. `CrashRollback.kt` has
  `kept()`, which only the 0.5 line calls. Test: `CrashRollbackTest.kt`. Rewritten with `--write-manifests`.
- All four, deliberately (fourth review of the same change). From Zipline's cache runs only a release that has run here or the one the host
  recorded as its last good one; when the cache hands over another, the recorded one starts from the manifest crash rollback keeps of it, else
  from the server. `BundleIndex.kt` (`cachedBundleProblem`, `keptAsStored`, `serveStored`), used by `KeliverHost.kt` and
  `MainViewController.kt`. A 0.4 host meets it when an update was downloaded and did not run. Test: `BundleIndexTest.kt` in `portal-relay`.
  Rewritten with `--write-manifests`.
- `ios.sha256` and `ios-embed.sha256`, deliberately (the same change): `build.gradle` declares kotlinx-coroutines for `commonMain` too, because
  the shared `GuestSql.kt` uses it. Without it the host built for iOS, but its JVM tests (`jvmTest`) did not compile on the 0.4 line.
- `ios.sha256` and `ios-embed.sha256`, deliberately (the record of the last good release is one value). A process killed while `MainViewController.kt`
  recorded a release could leave its URL without its sequence, and the next start went by the rollback floor alone. The new `LastGoodRecord.kt`
  writes one value, and reads what a host before it wrote until then. Test: `LastGoodRecordTest.kt`. The Android hosts write it in one edit
  already and are unchanged. Rewritten with `--write-manifests`.
- All four, deliberately (a guest has no transaction of its own). `GuestSql.kt` refuses `BEGIN`, `COMMIT`, `END`, `ROLLBACK`, `SAVEPOINT` and
  `RELEASE`, and names `executeBatch`: one left open held Android's only connection for its thread, and on iOS later writes were lost.
  `AndroidSqlHost.kt`: a batch that SQLite undoes itself fails with its statement's error, and one whose commit fails is undone. Tests:
  `GuestSqlTest.kt` (not in the Android library module) and, on iOS, `IosSqlHostTest.kt`. Rewritten with `--write-manifests`.
- All four, deliberately (review of the same change, and what a real iPhone showed). `AndroidSqlHost.kt` asks Android what it takes a statement for:
  its rules are not SQLite's, and it ran its own transaction for some texts that `GuestSql.kt` lets through. `GuestSql.kt` and `IosSqlHost.kt`: iOS
  counts a result in characters, as Android does, no longer in bytes. `LastGoodRecord.kt` (iOS) keeps the URL under the older name too, and
  believes the older names when an older host wrote them later. Tests: `GuestSqlTest.kt` (not in the Android library module), `LastGoodRecordTest.kt`
  and `IosSqlHostTest.kt` on iOS, and `AndroidSqlHostTest.kt` in `portal-relay`. Rewritten with `--write-manifests`.
- All four, deliberately (second review of the same change). `GuestSql.kt`: a comment only, and the one file that moves on iOS. On Android the
  record of the last good release moves from `KeliverHost.kt` to the new `LastGoodStore.kt`: when a host from before the record wrote
  another URL since, what is recorded beside it is another release's and is removed. `AndroidSqlHost.kt`: the refusal of what Android takes for
  a transaction names the comment. Test: `LastGoodStoreTest.kt` (not in the Android library module). Rewritten with `--write-manifests`.
- `android.sha256` and `android-embed.sha256` (third review of the same change). `LastGoodStore.kt`: a comment only, on a record without its URL; `LastGoodStoreTest.kt`:
  a test of it.
- All four, deliberately (fourth security round). `BundleIndex.kt`: the index's sequence for a release is kept with its sha256, and a
  manifest signed for another sequence is refused; `KeliverHost.kt` and `MainViewController.kt` pass it on. `KeliverHost.kt`: a second host in one
  process is refused for another key too (they would share the guest's database), and a debug variant in an app that is not debuggable reads
  the release minimum and keys (`KELIVER_RELEASE_*`, which `build.gradle` writes on both Android hosts). `OkHttpHostHttp.kt` and `IosHttp.kt`:
  a path segment that begins with `..;` or `.;` is refused without a policy too. `MainViewController.kt`: the raised floor is written through.
  `IosSqlHost.kt`: the guest's database and Zipline's cache get a file protection class. iOS `build.gradle`: the checks of `HostConfig.kt`
  read no commented-out line; the iOS app has `PrivacyInfo.xcprivacy` and `EMBED.md` names its entries. Tests: `HostClaimTest.kt` (new, not in
  the Android library module), `RequestPolicyTest.kt`, `IosSqlHostTest.kt`, `ProcessHostHttpTest.kt`, and `BundleIndexTest.kt` in `portal-relay`.
  Rewritten with `--write-manifests`.
- All four, deliberately (emulator run of the fourth security round). `BundleIndex.kt`: the rollback floor is checked before the index's
  sequence, so an old release offered under a new sequence is refused as a rollback again. Test: `BundleIndexTest.kt` in `portal-relay`.
  Rewritten with `--write-manifests`.
- All four, deliberately (the last reviews before 0.5.0). `StartPolicy.kt`: after two starts in a row that ended before their lookup, the
  next asks the server first. `CrashRollback.kt`: a failed update leaves the running release's count alone. `KeliverHost.kt` and
  `MainViewController.kt` use both (they write the count beside the load), and write a floor or a set-aside release that could not be written
  again. `GuestSql.kt`, `AndroidSqlHost.kt` and `IosSqlHost.kt`: the guest's database has a size limit. `AndroidSqlHost.kt`: the refusal of a
  statement that returns rows begins with `HostSqlDriver refused:`. Android only: `ExternalLinkPolicy.kt` checks the address that is finally opened, and a link that cannot be opened is refused; `KeliverHost.kt`
  runs in the app's main process only (`HostApp.kt` asks) and finds the crashed process's exit after the clock was set back. iOS only: `IosHttp.kt` does
  not read the body of the report's answer. Tests: `StartPolicyTest.kt`, `CrashRollbackTest.kt`, `GuestSqlTest.kt` and `HostClaimTest.kt` (none in the
  Android library module), `IosSqlHostTest.kt`, and `AndroidSqlHostTest.kt` in `portal-relay`. Rewritten
  with `--write-manifests`.
- All four, deliberately (review of the same change). `CrashRollback.kt`: how each of Android's exit reasons counts is one function, and an exit
  that is not clearly the user's or the system's leaves an unfinished start counted. `StartPolicy.kt`: that count's record is one class, used by
  `KeliverHost.kt` and `MainViewController.kt`, which record what the lookup answered off the main thread. `KeliverHost.kt`: a write that is tried
  again really writes. `AndroidSqlHost.kt` and `IosSqlHost.kt`: a database that cannot be opened fails the guest's statements, not the start, and
  gets its size limit before the next one runs. Tests: `CrashRollbackTest.kt` and `StartPolicyTest.kt` (not in the Android library module),
  `IosSqlHostTest.kt` on iOS, and `AndroidSqlHostTest.kt` in `portal-relay`. iOS only: `project.pbxproj` and `EMBED.md` ask for an
  8 MB main stack, which an iPhone does not give by itself, and for `ENABLE_DEBUG_DYLIB = NO`, without which a Debug build does not link with it.
  Rewritten with `--write-manifests`.
- All four, deliberately (a rule for a path with an id in it). The new `PathPattern.kt`, the same file on both hosts, reads `{name}` in a
  `RequestPolicy.Rule`; `RequestPolicy.kt` uses it, and a comment in `OkHttpHostHttp.kt` and `IosHttp.kt` says so. A 0.4.x app's host gets it
  because the host Kotlin is one source for every line, and its API calls have the same ids. iOS `build.gradle`: `checkReleaseUrls` reads the
  values of the App Transport Security settings, not their names, and refuses weaker TLS for the host's servers and a file that Xcode could
  change after the check; `EMBED.md` names the opt-out. Tests: `PathPatternTest.kt` and `RequestPolicyTest.kt`
  (not in the Android library module), and `AppHeadersHostHttpTest.kt` on iOS. Rewritten with `--write-manifests`.
