/*
 * Copyright (C) 2026 Keliver contributors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
import dev.keliver.http.HOST_HTTP_SERVICE
import dev.keliver.storage.HOST_STORAGE_SERVICE
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The names an installed 0.5 host keeps on the phone or answers a guest by (docs/COMPATIBILITY_RULES.md, "Names an installed host keeps"),
 * read from the hosts as the scaffolders write them: the templates with the 0.5 line's edits. Each literal is written out here on purpose:
 * a renamed one compiles and passes everywhere else, and an app updated to it no longer finds its own data, or its guest the service.
 */
class HostPermanentNamesTest {
  private val templates = File("../scripts/templates")
  private val android = "production-host/src/main/kotlin"
  private val ios = "ios-host/src/iosMain/kotlin"
  private val androidHost by lazy { host("$android/KeliverHost.kt") + host("$android/LastGoodStore.kt") }
  private val iosHost by lazy { host("$ios/MainViewController.kt") }
  private val rules by lazy { File("../docs/COMPATIBILITY_RULES.md").readText() }

  /** A template as a 0.5 host has it: with its edits applied, as scripts/keliver-line-edits.py does. */
  private fun host(path: String): String {
    val source = File(templates, path)
    val edits = File(templates, "production-host/src/line-0.5/patches/${source.name}.edits")
    if (!edits.exists()) return source.readText()
    return Regex("""(?ms)^@@@FIND\n(.*?)\n@@@WITH\n(.*?)\n@@@END$""").findAll(edits.readText()).fold(source.readText()) { text, block ->
      val (old, new) = block.destructured
      assertEquals(2, text.split(old).size, "${edits.name}: not exactly once in $path: $old")
      text.replace(old, new)
    }
  }

  private fun library(path: String) = File("..", path).readText()

  /** Every one of [literals] is in [text], and [names], what the page calls them, in its table. */
  private fun holds(where: String, text: String, vararg literals: String, names: Iterable<String> = emptyList()) {
    for (literal in literals) {
      assertTrue(literal in text, "$where no longer has <$literal>: installed apps have data, or guests, under the old name ($PAGE)")
    }
    for (name in names) assertTrue("`$name`" in rules, "$PAGE does not name `$name`")
  }

  @Test
  fun theServicesAGuestFindsByName() {
    assertEquals("HostHttp" to "storage", HOST_HTTP_SERVICE to HOST_STORAGE_SERVICE, PAGE)
    for ((where, text) in listOf("the Android host" to androidHost, "the iOS host" to iosHost)) {
      holds(
        where,
        text,
        """bind<HostSqlDriver>("HostSqlDriver",""",
        "bind<HostHttpProvider>(dev.keliver.http.HOST_HTTP_SERVICE,",
        "bind<dev.keliver.storage.HostStorage>(dev.keliver.storage.HOST_STORAGE_SERVICE,",
        """zipline.take("PortalPresenter")""",
        names = listOf("HostSqlDriver", "HostHttp", "storage", "PortalPresenter"),
      )
    }
  }

  /** An app's bridge named `storage`, which a 0.4 host allowed, is refused with the way to keep its values, and the guide has that way. */
  @Test
  fun aBridgeNamedStorageIsToldHowToKeepItsValues() {
    val title = "An app that bound its own storage"
    for (path in listOf("$android/BundleIndex.kt", "$ios/BundleIndex.kt")) {
      holds(path, host(path), "require(b.name != dev.keliver.storage.HOST_STORAGE_SERVICE)", """docs/DEVICE_HOST.md, \"$title\"""")
    }
    assertTrue("**$title" in File("../docs/DEVICE_HOST.md").readText(), "docs/DEVICE_HOST.md has no \"$title\"")
  }

  /** The keys of the preferences (Android) and the user defaults (iOS), ALL of them: a new one is a new row of the table. */
  @Test
  fun theKeysOfTheHostsOwnRecords() {
    val perKey = Regex(""""([A-Za-z0-9.]+)-\$(?:cacheName|\{cacheName\()""")
    fun keys(vararg texts: String) = texts.flatMap { text -> perKey.findAll(text).map { it.groupValues[1] } }.toSet()
    val lastGood = setOf(
      "lastGoodManifestUrl",
      "lastGoodManifestSha256",
      "lastGoodEngine",
      "lastGoodSequence",
      "lastGoodModuleDigest",
    )
    val start = setOf(
      "startPolicyOverride",
      "newestSeenSequence",
      "checkedChannel",
      "startUnfinished",
    )
    val own = lastGood + start
    val crash = setOf("crashLedger", "crashCandidate", "crashLate", "crashHealthy")
    val floor = "highestSequence"
    assertEquals(own + "lastGoodRecordUrl" + floor + crash, keys(androidHost, host("$android/CrashRollback.kt")), "the Android host's keys ($PAGE)")
    // iOS writes its floor's key out (below), and its crash store puts the prefix before crash rollback's own keys and the last good
    // release's: one record there, beside the parts that hosts before it wrote, which it still reads.
    assertEquals(start.map { "keliver.$it" }.toSet(), keys(iosHost), "the iOS host's keys ($PAGE)")
    val iosRecord = host("ios-host/src/commonMain/kotlin/LastGoodRecord.kt")
    assertEquals(lastGood + "lastGoodRecord", keys(iosRecord), "the last good release's keys on iOS ($PAGE)")
    holds("LastGoodRecord.kt", iosRecord, """private const val FORMAT = "1"""", "limit = 6", names = listOf("lastGoodRecord"))
    assertEquals(crash, keys(host("ios-host/src/commonMain/kotlin/CrashRollback.kt")), "crash rollback's keys on iOS ($PAGE)")
    holds(
      "the Android host",
      androidHost,
      """PREFS = "keliver-host"""",
      """INSTALL_ID = "installId"""",
      """WRITTEN_AT = "writtenAt"""",
      names = listOf("lastGoodRecordUrl", "writtenAt"),
    )
    holds(
      "the iOS host",
      iosHost,
      """"keliver.highestSequence-keliver-production-$""",
      """INSTALL_ID = "keliver.installId"""",
      """stringForKey("keliver.${'$'}key")""",
      names = own + crash + floor + listOf("installId", "keliver-host"),
    )
    holds(
      "GuestWipe.kt",
      File(templates, "production-host/src/line-0.5/kotlin/GuestWipe.kt").readText(),
      """GUEST_WIPES = "guestWipes"""",
      """GUEST_WIPE_UNFINISHED = "guestWipeUnfinished"""",
      """GUEST_WIPE_DATABASE_GONE = "guestWipeDatabaseGone"""",
      names = listOf("guestWipes", "guestWipeUnfinished", "guestWipeDatabaseGone"),
    )
  }

  /**
   * The same from the other side: every place where a host reads or writes a preference names its key by one of these, so a key that is
   * written out in the call, or is made without the `-<key>` that the test above looks for, is found too.
   */
  @Test
  fun everyRecordIsUnderOneOfThoseKeys() {
    // On iOS the last good release's are LastGoodRecord.kt's, through crash rollback's store.
    val lastGood = setOf("lastGoodKey", "lastGoodRecordUrlKey", "lastGoodShaKey", "lastGoodEngineKey", "lastGoodSequenceKey", "lastGoodModuleDigestKey")
    val both = setOf("startOverrideKey", "newestSeenKey", "checkedChannelKey", "startUnfinishedKey", "floorKey")
    fun check(where: String, text: String, perKey: Set<String>, access: Regex, helpers: Set<String>, keyOf: Regex) {
      assertEquals(perKey + "INSTALL_ID" + helpers, access.findAll(text).map { it.groupValues[1] }.toSet(), "the keys $where uses ($PAGE)")
      for (name in perKey) {
        val made = Regex("""(?:private|internal) fun $name\([^)]*\) = (.+)""").find(text)?.groupValues?.get(1)
        assertTrue(made != null && keyOf.matches(made), "$where: $name is $made ($PAGE)")
      }
    }
    // Beside those: the functions that take a key (`key`; `mark`, one of the wipe's), the value that makes a commit() write, crash rollback's store (`k`; `keliver.` and its key on iOS), and the wipe's record.
    check(
      "the Android host",
      androidHost,
      lastGood + both,
      Regex("""\b(?:(?:get|put)(?:String|StringSet|Long|Int|Boolean|Float)|(?:string|long)OrNull)\(("[^"]*"|\w+)"""),
      setOf("key", "mark", "k", "WRITTEN_AT", "GUEST_WIPES", "GUEST_WIPE_UNFINISHED", "GUEST_WIPE_DATABASE_GONE"),
      Regex(""""\w+-\${'$'}cacheName""""),
    )
    check(
      "the iOS host",
      iosHost,
      both,
      Regex("""(?:ForKey\(|forKey = )("[^"]*"|\w+)"""),
      setOf("key", "k", "GUEST_WIPES", "GUEST_WIPE_UNFINISHED", "GUEST_WIPE_DATABASE_GONE").map { """"keliver.${'$'}$it"""" }.toSet(),
      Regex(""""keliver\.\w+-(?:\${'$'}cacheName|\${'$'}\{cacheName\(trust\)}|keliver-production-\${'$'}\{publicKeyHex\.lowercase\(\)\.take\(16\)})""""),
    )
    // And no other file of the hosts has a store of its own.
    for ((folder, store, owner) in listOf(Triple(android, "getSharedPreferences(", "KeliverHost.kt"), Triple(ios, "NSUserDefaults.", "MainViewController.kt"))) {
      val holders = File(templates, folder).listFiles()!!.filter { store in it.readText() }.map { it.name }
      assertEquals(listOf(owner), holders, "$folder ($PAGE)")
    }
  }

  /** How the values under those keys are written: a value of an earlier host must still be read. */
  @Test
  fun theFormatsOfCrashRollbacksRecords() {
    for (path in listOf("$android/CrashRollback.kt", "ios-host/src/commonMain/kotlin/CrashRollback.kt")) {
      holds(
        path,
        host(path),
        """"2;${'$'}trial;${'$'}failures;${'$'}{if (running) 1 else 0};${'$'}setAside;${'$'}healthy;${'$'}pid;${'$'}markedAt"""",
        """(p.size == 6 && p[0] == "1") || (p.size == 8 && p[0] == "2")""",
        """"${'$'}sequence\n${'$'}manifestUrl\n${'$'}manifest"""",
      )
    }
  }

  @Test
  fun whereTheDatabaseAndTheBundlesAre() {
    // Both platforms name a key's cache by the key's first 16 hex digits.
    holds("the Android host", androidHost, """"keliver-production-${'$'}{publicKeyHex.lowercase().take(16)}"""", """name = "keliver-production"""")
    holds("the iOS host", iosHost, """"keliver-production-${'$'}{trust.publicKeyHex.lowercase().take(16)}"""", """name = "keliver-production"""")
    holds("$android/AndroidSqlHost.kt", host("$android/AndroidSqlHost.kt"), """noBackupFilesDir, "keliver/portal-app.db"""", """getDatabasePath("portal-app.db")""")
    holds("$ios/IosSqlHost.kt", host("$ios/IosSqlHost.kt"), """NOT_BACKED_UP = "keliver-not-backed-up"""", """fileName: String = "portal-app.db"""")
    val storage = File(templates, "production-host/src/line-0.5/kotlin/SqlHostStorage.kt").readText()
    holds("SqlHostStorage.kt", storage, "keliver_storage (name TEXT NOT NULL PRIMARY KEY, value TEXT NOT NULL)", names = listOf("keliver_storage"))
    val host = "keliver-treehouse-host/src"
    holds("AndroidTreehousePlatform.kt", library("$host/androidMain/kotlin/dev/keliver/treehouse/AndroidTreehousePlatform.kt"), "context.getDir(name, MODE_PRIVATE)")
    holds(
      "IosTreehousePlatform.kt",
      library("$host/iosMain/kotlin/dev/keliver/treehouse/IosTreehousePlatform.kt"),
      "iosZiplineCacheDirectory(name: String): Path = userDirectory(NSApplicationSupportDirectory) / name",
      // Where a 0.4 host kept them: read once, to move them.
      "legacyIosZiplineCacheDirectory(name: String): Path = userDirectory(NSCachesDirectory) / name",
      "directoryMovedOnce(fileSystem, from = legacyIosZiplineCacheDirectory(name), to = iosZiplineCacheDirectory(name))",
      names = listOf("Library/Caches/<key>", "keliver-production"),
    )
    assertTrue("keliver/portal-app.db" in rules && "keliver-not-backed-up/portal-app.db" in rules && "keliver-production-" in rules, PAGE)
  }

  /** The names a manifest's signatures carry, as the hosts look for them and as a publish writes them. */
  @Test
  fun theNamesOfAManifestsSignatures() {
    for (path in listOf("$android/BundleIndex.kt", "$ios/BundleIndex.kt")) {
      holds(
        path,
        host(path),
        """LEGACY_SIGNATURE_NAME = "portal-ed25519"""",
        """"keliver-ed25519-${'$'}{publicKeyHex.lowercase().take(16)}"""",
        names = listOf("portal-ed25519", "keliver-ed25519-<16 hex>"),
      )
    }
    holds("signing.gradle", File(templates, "publish/signing.gradle").readText(), """addEd25519('portal-ed25519',""", """"keliver-ed25519-${'$'}{pub.substring(0, 16)}"""")
  }

  /** The fields a host reads in `index.json`, ALL of them, and what a bundle may require of it: a server's index, once written, stays. */
  @Test
  fun whatAHostReadsInTheIndex() {
    val fields = setOf("format", "entries", "sequence", "channel", "constraints", "widgetVersion", "capabilities", "manifest", "manifestSha256")
    val constraints = listOf("rollout", "minHostVersion", "maxHostVersion", "bridges", "engine", "compose", "requires")
    val requirements = listOf("sequence", "channel", "bridges", "engine", "compose", "app")
    fun quoted(names: List<String>) = names.joinToString { "\"$it\"" }
    for (path in listOf("$android/BundleIndex.kt", "$ios/BundleIndex.kt")) {
      val text = host(path)
      val read = Regex("""\b(?:root|e)\["([^"]+)"]""").findAll(text).map { it.groupValues[1] }.toSet()
      assertEquals(fields, read, "$path ($PAGE)")
      holds(
        path,
        text,
        "KNOWN_CONSTRAINTS = setOf(${quoted(constraints)})",
        "HOST_REQUIREMENTS = setOf(${quoted(requirements)})",
        """setOf("min", "shape")""",
        names = fields + constraints + requirements + listOf("min", "shape", "startPolicy"),
      )
    }
    for (path in listOf("$android/StartPolicy.kt", "ios-host/src/commonMain/kotlin/StartPolicy.kt")) {
      holds(path, host(path), """START_POLICY_INDEX_KEY = "startPolicy"""")
    }
  }

  /** What a 0.5 host tells a guest it can do, ALL of it (with the cached first frame switched on, too): published bundles ask by these names. */
  @Test
  fun theFeaturesAHostDeclares() {
    val declared = setOf(
      "keliver.nav.retainedContainer@2",
      "keliver.nav.reveal@1",
      "keliver.schemaMismatchReports@1",
      "keliver.recordedDraw@1",
      "keliver.focus@1",
      "keliver.animatedContent@1",
      "keliver.sharedTransition@1",
      "keliver.themeSnapshot@1",
      "keliver.hostSignals@1",
      "keliver.hostHttp@2",
      "keliver.hostHttp@3",
      "keliver.hostStorage@1",
      "keliver.hostSql@1",
      "keliver.backGesture@1",
      "keliver.drawnText@1",
      "keliver.cachedFrame@1",
    )
    val (levels, features) = hostline_0_5.HostFeatures.implementedWith(true).partition { Regex("""keliver\.compose\.[a-z0-9]+@\d+""").matches(it) }
    assertEquals(declared, features.toSet(), PAGE)
    assertTrue("keliver.compose.10@1" in levels, "core's levels: $levels")
    holds("the 0.5 host", "", names = declared + "keliver.compose.<group>@N")
  }

  /** The features a host has because Keliver's library is in it, ALL of them: no host file names them, and an app's own declaration cannot drop them. */
  @Test
  fun theFeaturesTheLibraryDeclares() {
    val app = "keliver-treehouse-host/src/commonMain/kotlin/dev/keliver/treehouse/RealTreehouseApp.kt"
    holds(app, library(app), "val libraryFeatures: Set<String> = setOf(KeliverHostFeatures.OWN_PICTURES_1)", names = listOf("keliver.ownPictures@1"))
    holds(
      "KeliverHostFeatures.kt",
      library("keliver-compose/src/commonMain/kotlin/dev/keliver/compose/KeliverHostFeatures.kt"),
      """OWN_PICTURES_1: String = "keliver.ownPictures@1"""",
    )
  }

  /** What Keliver's libraries write: losing one costs a start without a frame, or a screen's typed text, not the app's data. */
  @Test
  fun theSavedFramesAndTheSavedState() {
    val host = "keliver-treehouse-host/src"
    holds("androidFrameStore.kt", library("$host/androidMain/kotlin/dev/keliver/treehouse/androidFrameStore.kt"), """noBackupFilesDir.resolve("keliver-frames")""")
    holds("iosFrameStore.kt", library("$host/iosMain/kotlin/dev/keliver/treehouse/iosFrameStore.kt"), """/ "keliver-frames"""")
    holds("FrameFormat.kt", library("$host/commonMain/kotlin/dev/keliver/treehouse/FrameFormat.kt"), """MAGIC = "KLVF"""", "VERSION: Int = 1", names = listOf("keliver-frames", "KLVF"))
    holds(
      "GuestStateSaver.kt",
      library("keliver-treehouse-host-composeui/src/commonMain/kotlin/dev/keliver/treehouse/composeui/GuestStateSaver.kt"),
      """FORMAT = "keliver-state 1"""",
      """GUEST_STATE_KEY = "dev.keliver.guestState"""",
      names = listOf("keliver-state 1", "dev.keliver.guestState"),
    )
  }

  /** What a host asks a bundle server for, and reads in a manifest's signed metadata: a server that was set up once keeps serving it. */
  @Test
  fun whatAHostAsksAServerAndReadsInAManifest() {
    for ((where, text) in listOf("the Android host" to androidHost, "the iOS host" to iosHost)) {
      holds(where, text, "bundles/index.json", "bundles/latest", "bundles/events", names = listOf("bundles/index.json", "bundles/latest", "bundles/events"))
    }
    val metadata = listOf("sequence", "channel", "requires", "engine", "bridges", "compose", "app")
    for (path in listOf("$android/BundleIndex.kt", "$ios/BundleIndex.kt")) {
      val text = host(path)
      val read = Regex("""_METADATA_KEY = "([^"]+)"""").findAll(text).map { it.groupValues[1] }.toSet()
      assertEquals(metadata.map { "keliver.$it" }.toSet(), read, "$path ($PAGE)")
    }
    for (name in metadata) assertTrue("`keliver.$name`" in rules, "$PAGE does not name `keliver.$name`")
  }

  private companion object {
    const val PAGE = "docs/COMPATIBILITY_RULES.md, \"Names an installed host keeps\""
  }
}
