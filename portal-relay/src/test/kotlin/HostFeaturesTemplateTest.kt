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
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * NF5 H0 (docs/SHOW_BEFORE_COMPUTE.md I8): each Keliver line's host templates declare their host
 * features in one file, the line's own (scripts/templates/production-host/src/line-<line>/kotlin/
 * HostFeatures.kt, the same for the Android and iOS hosts, compiled into this test by portal-relay's
 * build.gradle), with names from Keliver's one list (keliver-compose's KeliverHostFeatures). The
 * host code reads only that declaration, and only the line's own KeliverLine.kt hands it to
 * Treehouse. Declaring a feature on one line never changes another line's host (review of #316, M2).
 */
@OptIn(ExperimentalKeliverHostFeaturesApi::class)
class HostFeaturesTemplateTest {
  private val templates = File("../scripts/templates")

  /** Each line's declaration, as its hosts compile it. */
  private val declared: Map<String, Set<String>> = mapOf(
    "0.4" to hostline_0_4.HostFeatures.implemented,
    "0.5" to hostline_0_5.HostFeatures.implemented,
  )

  /** The lines of keliver-runtime-line.sh's table. */
  private val tableLines: List<String> by lazy {
    val table = File("../scripts/keliver-runtime-line.sh").readText()
    Regex("""(?m)^LINE\s+(.+)$""").find(table)!!.groupValues[1].trim().split(Regex("""\s+"""))
  }

  @Test
  fun everyLineOfTheTableHasItsDeclaration() {
    assertTrue("0.4" in tableLines && "0.5" in tableLines, "the table's lines: $tableLines")
    assertEquals(tableLines.toSet(), declared.keys, "portal-relay's build.gradle (hostLineTestSource) compiles another set of lines")
  }

  /** The 0.4 line's Treehouse hands a guest no host features, so its hosts declare none. */
  @Test
  fun theOldLineDeclaresNone() {
    assertEquals(emptySet(), declared.getValue("0.4"))
  }

  /**
   * The HTTP service's level 2 and storage, both ways: a line declares `keliver.hostHttp@2` and `keliver.hostStorage@1`, and
   * advertises the capabilities, exactly when BOTH its hosts serve every field and bind storage. What the Android host does with
   * the fields is run by OkHttpHostHttpLevel2Test and SqlHostStorageTest, what the iOS host does by its simulator tests.
   */
  @Test
  fun theHttpLevelAndStorageAreDeclaredExactlyWhereBothHostsServeThem() {
    assertEquals(dev.keliver.capabilities.HOST_HTTP_FEATURE_2, KeliverHostFeatures.HOST_HTTP_2)
    val src = File(templates, "production-host/src")
    fun text(path: String) = File(src, path).readText()
    val http = listOf("OkHttpHostHttp", "IosHttp").all { name ->
      val edits = text("line-0.5/patches/$name.kt.edits")
      listOf("request.servingRefusal(maxBodyBytes)", "request.queryPairs()", "repeatedHeaders", "request.bodyBytes()", "request.responseOf(")
        .all { it in edits }
    }
    val hosts = listOf("KeliverHost", "MainViewController").map { text("line-0.5/patches/$it.kt.edits") }
    val storage = hosts.all { "zipline.bind<dev.keliver.storage.HostStorage>(dev.keliver.storage.HOST_STORAGE_SERVICE, " in it }
    val names = declared.getValue("0.5")
    assertEquals(http, KeliverHostFeatures.HOST_HTTP_2 in names, "the HTTP fields are served by both hosts: $http")
    assertEquals(storage, KeliverHostFeatures.HOST_STORAGE_1 in names, "both hosts bind storage: $storage")
    assertTrue(http && storage)
    for (edits in hosts) {
      assertTrue("HOST_HTTP_CAPABILITY_2" in edits && "HOST_STORAGE_CAPABILITY" in edits, "a host does not advertise what it serves")
      assertTrue("zipline.bind<HostHttpProvider>(dev.keliver.http.HOST_HTTP_SERVICE, " in edits, "the service's name comes from the library")
    }
    // The SQL service has a feature too, and both shared hosts bind it whatever the settings say.
    val shared = listOf("production-host/src/main/kotlin/KeliverHost.kt", "ios-host/src/iosMain/kotlin/MainViewController.kt").map { File(templates, it).readText() }
    assertTrue(shared.all { Regex("""(?m)^\s+zipline\.bind<HostSqlDriver>\("HostSqlDriver", """).containsMatchIn(it) })
    assertTrue("keliver.hostSql@1" in names)
    // HostHttp alone depends on a setting, the API base: what is handed to the guest follows the very condition it is bound on.
    val (android, ios) = shared
    assertTrue("        if (apiBase != null) {\n          val hostHttp = " in android && "KeliverSpec<PortalPresenter>(httpBound = apiBase != null) {" in hosts[0])
    assertTrue("      if (http != null) zipline.bind<HostHttpProvider>(" in ios && "KeliverSpec<PortalPresenter>(httpBound = http != null) {" in hosts[1])
    // The 0.4 line's libraries have none of it.
    assertFalse(File(src, "line-0.4/patches").exists())
    assertFalse(File(src, "line-0.4/kotlin/SqlHostStorage.kt").exists())
  }

  /**
   * The HTTP service's level 3, both ways: a line declares `keliver.hostHttp@3` exactly when BOTH its hosts count a request's
   * bytes, and the gate of a held app passes the call on. A host that only inherited the call would do the request and report
   * nothing, with a guest that believes it is told. What the hosts report is run by OkHttpHostHttpProgressTest and its iOS twin.
   */
  @Test
  fun theHttpProgressLevelIsDeclaredExactlyWhereBothHostsCount() {
    assertEquals(dev.keliver.capabilities.HOST_HTTP_FEATURE_3, KeliverHostFeatures.HOST_HTTP_3)
    val patches = File(templates, "production-host/src/line-0.5/patches")
    fun text(name: String) = File(patches, "$name.kt.edits").readText()
    val counted = listOf("OkHttpHostHttp", "IosHttp").all { "listener.reporting { counter -> " in text(it) } &&
      "return delegate.executeWithProgress(request, listener)" in text("CallGates")
    assertEquals(counted, KeliverHostFeatures.HOST_HTTP_3 in declared.getValue("0.5"), "both hosts count: $counted")
    assertTrue(counted)
  }

  /**
   * NF5 B3b, both ways: a line declares `keliver.hostSignals@1` exactly when its host feeds all three kinds (touch is
   * `TreehouseContent`'s own observer; memory and front or background are the line's), on BOTH platforms; and the 0.4 line,
   * whose libraries have no `HostSignals`, names none of it.
   */
  @Test
  fun hostSignalsAreDeclaredExactlyWhereAllThreeAreFed() {
    val src = File(templates, "production-host/src")
    fun text(path: String) = File(src, path).readText()
    val line = text("line-0.5/kotlin/KeliverLine.kt")
    val android = text("line-0.5/android/KeliverPlatformSignals.kt")
    val ios = text("line-0.5/ios/KeliverPlatformSignals.kt")
    val front = "KeliverHostSignals(treehouseApp.hostSignals)" in line && "signals.appInFront(true)" in line && "signals.appInFront(false)" in line &&
      "Lifecycle.Event.ON_START" in line && "Lifecycle.Event.ON_STOP" in line
    val memory = "PlatformMemorySignals(signals)" in line &&
      ("signals.onTrimMemory(level)" in android && "signals.lowMemoryReader" in android && "sdkInt >= 34" in android) &&
      ("UIApplicationDidReceiveMemoryWarningNotification" in ios && "signals.memoryPressure()" in ios)
    val touch = "observeHostInput" in File("../keliver-treehouse-host-composeui/src/commonMain/kotlin/dev/keliver/treehouse/composeui/TreehouseContent.kt").readText()
    assertEquals(front && memory && touch, "keliver.hostSignals@1" in declared.getValue("0.5"), "front=$front memory=$memory touch=$touch")
    assertTrue(front && memory && touch, "front=$front memory=$memory touch=$touch")
    for (f in listOf("line-0.4/kotlin/KeliverLine.kt", "line-0.4/kotlin/HostFeatures.kt")) {
      assertFalse("HostSignals" in text(f) || "hostSignals" in text(f), "the 0.4 line's $f names the host signals")
    }
    assertFalse(File(src, "line-0.4/android").exists() && File(src, "line-0.4/android/KeliverPlatformSignals.kt").exists())
  }

  /**
   * The 0.5 line declares `keliver.backGesture@1`, and `TreehouseContent` forwards the gesture on BOTH platforms (each end's behaviour
   * is tested in keliver-treehouse-host-composeui and keliver-treehouse-host). The 0.4 line's libraries have none of it.
   */
  @Test
  fun theBackGestureIsDeclaredWhereBothPlatformsForwardIt() {
    val content = File("../keliver-treehouse-host-composeui/src")
    val android = File(content, "androidMain/kotlin/dev/keliver/treehouse/composeui/TreehouseContent.android.kt").readText()
    val ios = File(content, "iosMain/kotlin/dev/keliver/treehouse/composeui/BackGesture.kt").readText()
    assertTrue("guest.handleOnBackProgressed(" in android && "guest.handleOnBackCancelled()" in android)
    assertTrue("callbacks.progressed(" in ios && "callbacks.cancelled()" in ios)
    assertTrue(KeliverHostFeatures.BACK_GESTURE_1 in declared.getValue("0.5"))
    assertFalse(KeliverHostFeatures.BACK_GESTURE_1 in declared.getValue("0.4"))
  }

  /**
   * `keliver.systemBars@1` needs libraries of 0.5.1: a host on 0.5.0, scaffolded from the same templates, must neither declare it nor name
   * what its libraries do not have. The scaffolders pick the files by the app's version.
   */
  @Test
  fun theSystemBarsAreDeclaredOnlyWithLibrariesThatHaveThem() {
    assertTrue(KeliverHostFeatures.SYSTEM_BARS_1 in declared.getValue("0.5"))
    assertFalse(KeliverHostFeatures.SYSTEM_BARS_1 in declared.getValue("0.4"))
    val line = File(templates, "production-host/src/line-0.5")
    assertFalse(KeliverHostFeatures.SYSTEM_BARS_1 in File(line, "groups/no-guest-bars-level.kt").readText())
    val naming = line.walk().filter { it.isFile && "GuestSystemBars" in it.readText() }.map { it.name }.toList()
    assertEquals(listOf("guest-bars.kt"), naming, "files that name the 0.5.1 API")
    for (scaffolder in listOf("keliver-new-production-host.sh", "keliver-new-ios-host.sh")) {
      assertTrue("keliver_version_at_least \"\$KELIVER_VERSION\" 0.5.1" in File("../scripts/$scaffolder").readText(), scaffolder)
    }
  }

  /** Names outside `keliver.` are an app's own; Keliver neither defines nor checks them. */
  @Test
  fun everyKeliverNameALineDeclaresIsOneKeliverDefines() {
    for ((line, names) in declared) {
      for (name in names.filter { it.startsWith("keliver.") }) {
        // MS4-23: a generated-API level (`keliver.compose.<key>@<level>`) is Keliver's by form, not listed.
        if (KeliverHostFeatures.isComposeLevel(name)) continue
        assertTrue(name in KeliverHostFeatures.all, "the $line line's hosts declare $name, which KeliverHostFeatures does not define")
      }
    }
  }

  /**
   * NF5 B4f, both ways: the 0.5 line declares `keliver.nav.reveal@1` exactly when its host does all of it, on BOTH platforms
   * (the container's own part is Keliver's library; the line gives it the counts, the back on Android and the screen reader's
   * change on iOS), and the 0.4 line, whose libraries have no reveal, names none of it.
   */
  @Test
  fun theRevealIsDeclaredExactlyWhereTheHostDoesAllOfIt() {
    val src = File(templates, "production-host/src")
    fun text(path: String) = File(src, path).readText()
    val line = text("line-0.5/kotlin/KeliverLine.kt")
    val reveal = text("line-0.5/kotlin/KeliverReveal.kt")
    val android = text("line-0.5/android/KeliverPlatformReveal.kt")
    val ios = text("line-0.5/ios/KeliverPlatformReveal.kt")
    val wired = "KeliverRevealHost(backEnabled) {" in line
    val counts = "onReport = KeliverRevealCounts::record" in reveal && "ProvideRevealReports(" in reveal
    val drawn = "afterBindDraw = { platformScreenChanged() }" in reveal &&
      "UIAccessibilityScreenChangedNotification" in ios && "UIAccessibilityPostNotification(" in ios
    // The reveal's own local, and NOT NF1's host back: no template provides LocalHostBackDispatcher (comments aside).
    val back = "LocalRevealBackDispatcher provides (if (enabled) host else null)" in android && "LocalOnBackPressedDispatcherOwner" in android &&
      "override fun onBackPressed() = delegate.onBackPressed()" in android
    for (f in listOf("android/KeliverPlatformReveal.kt", "ios/KeliverPlatformReveal.kt", "kotlin/KeliverReveal.kt", "kotlin/KeliverLine.kt")) {
      assertFalse("LocalHostBackDispatcher provides" in withoutComments(text("line-0.5/$f")), "$f turns NF1's host back on")
    }
    val all = wired && counts && drawn && back
    val reveal1 = KeliverHostFeatures.NAV_REVEAL_1
    assertEquals(all, reveal1 in declared.getValue("0.5"), "wired=$wired counts=$counts drawn=$drawn back=$back")
    assertTrue(all, "wired=$wired counts=$counts drawn=$drawn back=$back")
    // What it requires is declared by the same line (missingRequirements also holds it, below), and the groups variant says the same.
    assertTrue(KeliverHostFeatures.NAV_RETAINED_CONTAINER_2 in declared.getValue("0.5"))
    assertEquals(declared.getValue("0.5").contains(reveal1), reveal1 in hostline_0_5_groups.HostFeatures.implemented)
    // The 0.4 line: no declaration and no file of the reveal in its output (its scaffold is byte-identical).
    assertFalse(reveal1 in declared.getValue("0.4"))
    assertFalse(File(src, "line-0.4/kotlin/KeliverReveal.kt").exists())
    assertFalse("Reveal" in text("line-0.4/kotlin/KeliverLine.kt") || "reveal" in text("line-0.4/kotlin/HostFeatures.kt"))
    // A release build builds no mark text: the notiming files say the marks are a constant false (a report is one lookup and one
    // increment), the timing files say true, and the shared KeliverTiming files, which the 0.4 line's scaffold is hashed with, are
    // not touched for it.
    for (platform in listOf("android", "ios")) {
      assertTrue("const val PLATFORM_REVEAL_MARKS: Boolean = false" in text("line-0.5/$platform-notiming/KeliverRevealMarks.kt"), platform)
      assertTrue("const val PLATFORM_REVEAL_MARKS: Boolean = true" in text("line-0.5/$platform-timing/KeliverRevealMarks.kt"), platform)
      assertFalse("PLATFORM_REVEAL_MARKS" in text("line-0.5/$platform/KeliverPlatformReveal.kt").lines().filterNot { it.trimStart().startsWith("//") }.joinToString("\n"), platform)
    }
    assertTrue("if (PLATFORM_REVEAL_MARKS) ::platformRevealMark else null" in reveal, "the mark hook is null where there are no marks")
    // Both scaffolders copy the line's reveal file only where it exists.
    for (script in listOf("keliver-new-production-host.sh", "keliver-new-ios-host.sh")) {
      assertTrue("""if [ -f "${'$'}LINE_SRC/KeliverReveal.kt" ]; then""" in File("../scripts/$script").readText(), script)
    }
  }

  /**
   * NF5 B4f review: `NSLog` with a Kotlin String argument CRASHES on Kotlin/Native (its varargs bridge; IosTreehousePlatform.kt:44, the
   * sample's MainViewController). A host line goes through the template's `consoleLine` (stdout, one write). Over the sources, so it
   * cannot come back: no code line of a template or a host library source calls `NSLog(` with anything but one string literal
   * that has no `$` in it.
   */
  @Test
  fun noTemplateOrHostSourceCallsNSLogWithAKotlinString() {
    val roots = listOf(templates, File("../keliver-treehouse-host"), File("../keliver-treehouse-host-composeui"), File("../sample/host-compose"))
    val sources = roots.flatMap { root -> root.walkTopDown().onEnter { it.name != "build" }.filter { it.isFile && it.extension == "kt" }.toList() }
    assertTrue(sources.size > 50, "the walk found only ${sources.size} sources")
    val offenders = sources.flatMap { file ->
      withoutComments(file.readText()).lines().filter { "NSLog(" in it && !Regex("""NSLog\(\s*"[^"$]*"\s*\)""").containsMatchIn(it) }.map { "${file.path}: ${it.trim()}" }
    }
    assertEquals(emptyList(), offenders, "NSLog with a non-literal argument crashes; use consoleLine")
    // The check itself: what it refuses and what it lets through.
    fun bad(line: String) = "NSLog(" in line && !Regex("""NSLog\(\s*"[^"$]*"\s*\)""").containsMatchIn(line)
    assertTrue(bad("""NSLog("KeliverReveal: %s", line)"""))
    assertTrue(bad("""NSLog("x ${'$'}line")"""))
    assertTrue(bad("NSLog(message)"))
    assertFalse(bad("""NSLog("a literal")"""))
  }

  /**
   * A5 review: the cached first frame's host lines (`cachedFrame: <event>`) are a Debug build's only (docs/DEVICE_HOST.md: "A release build
   * logs nothing"). Over the template's sources and patches: a line that writes one names the build gate on the same line, `BuildConfig.DEBUG`
   * (Android), `Platform.isDebugBinary` or `Keliver.showsDeveloperText`, which is that (iOS).
   */
  @Test
  fun everyCachedFrameLogLineOfATemplateIsGatedOnADebugBuild() {
    val lines = templates.walkTopDown().onEnter { it.name != "build" }
      .filter { it.isFile && (it.extension == "kt" || it.extension == "edits" || it.extension == "kts") }
      .flatMap { file -> file.readLines().filter { """"cachedFrame:""" in it }.map { "${file.path}: ${it.trim()}" } }.toList()
    assertTrue(lines.size >= 2, "the walk found ${lines.size} cachedFrame log lines (Android and iOS)")
    fun gated(line: String) = "BuildConfig.DEBUG" in line || "Platform.isDebugBinary" in line || "Keliver.showsDeveloperText" in line
    assertEquals(emptyList(), lines.filterNot(::gated), "a cachedFrame log line outside a Debug gate")
    assertFalse(gated("""{ log("cachedFrame: ${'$'}it") }"""))
    assertTrue(gated("""{ if (kotlin.native.Platform.isDebugBinary) log("cachedFrame: ${'$'}it") }"""))
    assertTrue(gated("""{ if (Keliver.showsDeveloperText) log("cachedFrame: ${'$'}it") }"""))
  }

  /** As a host declaring `keliver.nav.reveal@1` without `keliver.nav.retainedContainer@2` would (design 3.2). */
  @Test
  fun everyFeatureALineDeclaresHasWhatItRequires() {
    for ((line, names) in declared) {
      assertEquals(emptyMap(), KeliverHostFeatures.missingRequirements(names), "the $line line")
    }
  }

  /** The levels the generated groups' own constants give (what a host that ships them declares; MS4-23, design 33). */
  private fun level(key: String, level: Int) = KeliverHostFeatures.compose(key, level)

  /** Core's level and its hand-written extras' level (design 33.2): core's renderers implement both, so a host declares both. */
  private val coreLevels = level(dev.keliver.compose.core.composeui.api.ComposeApi.KEY, dev.keliver.compose.core.composeui.api.ComposeApi.LEVEL) +
    level(dev.keliver.compose.core.composeui.api.ExtrasApi.KEY, dev.keliver.compose.core.composeui.api.ExtrasApi.LEVEL)
  private val coilLevels = level(dev.keliver.compose.coil.composeui.api.ComposeApi.KEY, dev.keliver.compose.coil.composeui.api.ComposeApi.LEVEL)
  private val valuesLevels = level(dev.keliver.calls.composeui.api.ComposeApi.KEY, dev.keliver.calls.composeui.api.ComposeApi.LEVEL)
  private val pickersLevels =
    level(dev.keliver.compose.material3pickers.composeui.api.ComposeApi.KEY, dev.keliver.compose.material3pickers.composeui.api.ComposeApi.LEVEL)
  private val overlaysLevels =
    level(dev.keliver.compose.material3overlays.composeui.api.ComposeApi.KEY, dev.keliver.compose.material3overlays.composeui.api.ComposeApi.LEVEL)

  /**
   * MS4-32 R1 and slice 2: a template declares a generated-API level only for a group its widget system renders. The 0.4
   * line renders the legacy root (ComposeUiKeliverMaterialWidgetSystem, through its KeliverLine.kt) and declares none; the
   * 0.5 line renders the generated root, and declares, from each group's own `ComposeApi` constants, core, coil and the
   * values lock, plus pickers and overlays only when the scaffolder shipped them (D4). A group added to the widget system
   * without its declaration fails here.
   */
  @Test
  fun aTemplateDeclaresALevelOnlyForAGroupItShips() {
    fun levelsOf(names: Set<String>) = names.filter { KeliverHostFeatures.isComposeLevel(it) }.toSet()
    assertEquals(emptySet(), levelsOf(declared.getValue("0.4")), "the 0.4 line declares a generated level")
    assertEquals(coreLevels + coilLevels + valuesLevels, levelsOf(declared.getValue("0.5")), "the 0.5 line's default host")
    assertEquals(
      coreLevels + coilLevels + valuesLevels + pickersLevels + overlaysLevels,
      levelsOf(hostline_0_5_groups.HostFeatures.implemented),
      "the 0.5 line's host with --pickers --overlays",
    )
    // The shared host files never name a widget library or a group's constants: only each line's own files do.
    for (shared in listOf(
      "production-host/src/main/kotlin/KeliverScreen.kt",
      "production-host/src/main/kotlin/KeliverHost.kt",
      "ios-host/src/iosMain/kotlin/MainViewController.kt",
    )) {
      val text = File(templates, shared).readText()
      assertFalse("keliverComposeWidgetSystem" in text, "$shared chooses the widget system: it belongs in a line's KeliverLine.kt")
      assertFalse(".composeui.api.ComposeApi" in text, "$shared reads a group's ComposeApi: declare it in HostFeatures.kt")
    }
    // KeliverLine.kt (the widget system) and HostFeatures.kt (the declaration) agree, line by line.
    val old = File(templates, "production-host/src/line-0.4/kotlin/KeliverLine.kt").readText()
    assertFalse("keliverComposeWidgetSystem" in old)
    val current = File(templates, "production-host/src/line-0.5/kotlin/KeliverLine.kt").readText()
    assertTrue("keliverComposeWidgetSystem(" in current, "the 0.5 line renders the generated root")
    assertTrue(
      "if (OWNS_COIL_SINGLETON && imageLoader != null) SingletonImageLoader.setUnsafe(imageLoader)" in current &&
        "private val OWNS_COIL_SINGLETON: Boolean = @@OWNS_COIL_SINGLETON@@" in current,
      "only a host that owns its process (not --embed) sets Coil's singleton (M1 of the slice 2 review)",
    )
    assertFalse(".composeui.api.ComposeApi" in current, "a line's KeliverLine.kt reads no ComposeApi: HostFeatures.kt declares")
    assertFalse("dev.keliver.material" in current, "the 0.5 line carries no legacy keliver-material (Q17 (iii))")
    val declaration = File(templates, "production-host/src/line-0.5/kotlin/HostFeatures.kt").readText()
    // Each group the widget system is handed has its declaration (core is always the root's; coil, pickers, overlays by name).
    assertTrue("ComposeUiKeliverComposeCoilWidgetFactory(imageLoader)" in current && "KeliverHostFeatures.compose(CoilApi.KEY, CoilApi.LEVEL)" in declaration)
    assertTrue("material3Pickers = pickersFactory()" in current && "pickersLevels()" in declaration)
    assertTrue("material3Overlays = overlaysFactory()" in current && "overlaysLevels()" in declaration)
    assertTrue("KeliverHostFeatures.compose(CoreApi.KEY, CoreApi.LEVEL)" in declaration)
    // MS4-23 (design 33.2): core's extras level comes from core's own host constants, beside core's level.
    assertTrue("KeliverHostFeatures.compose(CoreExtrasApi.KEY, CoreExtrasApi.LEVEL)" in declaration)
    assertTrue("import dev.keliver.compose.core.composeui.api.ExtrasApi as CoreExtrasApi" in declaration)
    for ((line, names) in declared + ("0.5 groups" to hostline_0_5_groups.HostFeatures.implemented)) {
      val keys = names.filter { KeliverHostFeatures.isComposeLevel(it) }.map { it.removePrefix(KeliverHostFeatures.COMPOSE_PREFIX).substringBefore('@') }.toSet()
      assertEquals("10" in keys, "extras" in keys, "the $line line declares core's level without its extras level, or the other way round")
    }
    assertTrue("KeliverHostFeatures.compose(ValuesApi.KEY, ValuesApi.LEVEL)" in declaration)
    // D1: the 0.4 line renders the legacy schema, the 0.5 line the generated API only; the host code reads this checkout's line.
    assertTrue(hostline_0_4.HostFeatures.servesLegacySchema)
    assertFalse(hostline_0_5.HostFeatures.servesLegacySchema)
    assertFalse(hostline_0_5_groups.HostFeatures.servesLegacySchema)
    assertEquals(hostline_0_4.HostFeatures.servesLegacySchema, hosttemplate.HostFeatures.servesLegacySchema)
  }

  /**
   * MS4-32 slice 3 (key 100 on the host): an app with components gets, from `keliver-app-components.py`, a host that
   * renders the app root's widget system and declares the app group's level. Those are textual rewrites of the 0.5
   * line's KeliverLine.kt and HostFeatures.kt, so this holds (a) each anchor the script rewrites to appear exactly once,
   * (b) the default host (no components) to declare no key 100 and name no app root, (c) the two app-components templates to
   * pair a group's renderers with its level (the rule above, for the app's own group), and (d) the 0.4 line to have none.
   */
  @Test
  fun anAppWithComponentsDeclaresItsLevelAtTheSeamTheScriptRewrites() {
    val line = File(templates, "production-host/src/line-0.5")
    val keliverLine = File(line, "kotlin/KeliverLine.kt").readText()
    val hostFeatures = File(line, "kotlin/HostFeatures.kt").readText()
    val script = File("../scripts/keliver-app-components.py").readText()
    // (a) The anchors: the script's must_replace targets, as they sit in the templates (Python escapes unfolded).
    val anchors = listOf(
      keliverLine to "  return keliverComposeWidgetSystem(\n    coil = ComposeUiKeliverComposeCoilWidgetFactory(imageLoader),\n" +
        "    material3Pickers = pickersFactory(),\n    material3Overlays = overlaysFactory(),\n  )\n",
      keliverLine to "internal val LINE_HOST_PROTOCOL_FACTORY = KeliverComposeHostProtocol.Factory\n",
      keliverLine to "import dev.keliver.compose.root.protocol.host.KeliverComposeHostProtocol\n",
      keliverLine to "import dev.keliver.compose.root.composeui.keliverComposeWidgetSystem\n",
      keliverLine to "import dev.keliver.compose.coil.composeui.ComposeUiKeliverComposeCoilWidgetFactory\n",
      hostFeatures to "      pickersLevels() +\n      overlaysLevels()\n",
      // M1 of the review: an app root without coil must not declare coil's level, so the script removes this line.
      hostFeatures to "      KeliverHostFeatures.compose(CoilApi.KEY, CoilApi.LEVEL) +\n",
      hostFeatures to "import dev.keliver.compose.coil.composeui.api.ComposeApi as CoilApi\n",
    )
    for ((text, anchor) in anchors) {
      assertEquals(1, text.windowed(anchor.length).count { it == anchor }, "the script rewrites ${anchor.trim().lines().first()}: not exactly one in the template")
      // The same text, as the script spells it (a Python string with \n escapes).
      assertTrue(anchor.trim().lines().first().trim() in script, "keliver-app-components.py no longer names ${anchor.trim().lines().first().trim()}")
    }
    // (b) The default host: no key 100.
    assertFalse("appComponentsLevels" in hostFeatures || "appRootWidgetSystem" in keliverLine, "the default 0.5 host names the app's components")
    assertTrue("if 'coil' not in d['groups']:" in script, "the script must drop coil's level for a root that lists no coil")
    // (c) The app's group: its renderers' file builds the root's widget system; its level file declares the group's own constants.
    val group = File(line, "app-components/AppComponentsGroup.kt").readText()
    val level = File(line, "app-components/AppComponentsLevel.kt").readText()
    assertTrue("internal fun appRootWidgetSystem(imageLoader: ImageLoader?): @@APP_ROOT_NAME@@WidgetSystem<@Composable (Modifier) -> Unit>" in group)
    assertTrue("ComposeUi%sWidgetFactory" in script, "the script wires the app group's renderers into the root's widget system")
    assertTrue("IconRegistry.install(listOf(IconsCore))" in group, "the app root's system installs icons-core as the Keliver root's does")
    assertTrue(
      "KeliverHostFeatures.compose(AppComponentsApi.KEY, AppComponentsApi.LEVEL)" in level &&
        "import @@APP_COMPOSEUI_PACKAGE@@.api.ComposeApi as AppComponentsApi" in level,
      "the app's level is its composeui module's own ComposeApi constants, never a number",
    )
    assertFalse(Regex("""compose\(\s*"?\d""").containsMatchIn(level), "key 100's declaration names a number")
    // (d) The 0.4 line has no app-components wiring.
    assertFalse(File(templates, "production-host/src/line-0.4/app-components").exists())
  }

  /** What each line's dependency list names (the scaffolders fill the build files' @@LINE_DEPENDENCIES@@ from it). */
  @Test
  fun eachLinesDependenciesAreItsWidgetLibraries() {
    fun lines(name: String) = File(templates, "production-host/src/$name").readLines()
    assertEquals(
      listOf(
        "implementation 'dev.keliver:keliver-material-composeui:@@KELIVER_VERSION@@'",
        "implementation 'dev.keliver:keliver-material-protocol-host-web:@@KELIVER_VERSION@@'",
      ),
      lines("line-0.4/dependencies"),
    )
    assertFalse(File(templates, "production-host/src/line-0.4/groups").exists(), "the 0.4 line has no optional groups")
    fun keliverLines(name: String) = lines(name).filter { it.startsWith("implementation 'dev.keliver:") }
    fun artifacts(name: String) = keliverLines(name).map { Regex("""implementation 'dev\.keliver:([a-z0-9-]+):@@KELIVER_VERSION@@'""").matchEntire(it)!!.groupValues[1] }
    assertEquals(
      listOf(
        "keliver-compose-root-composeui",
        "keliver-compose-root-protocol-host",
        "keliver-compose-core-composeui",
        "keliver-compose-coil-composeui",
        "keliver-compose-calls-composeui",
        "keliver-compose-icons-core-composeui",
        "keliver-compose",
        "keliver-storage",
        "keliver-widget-composeui",
      ),
      artifacts("line-0.5/dependencies"),
    )
    // MS4-14b: the one library that is not Keliver's is Material 3 (the template's theme), pinned to the build's own version.
    val material3 = Regex("""jetbrains-compose-material3 = \{ module = "org\.jetbrains\.compose\.material3:material3", version = "([^"]+)" \}""")
      .find(File("../gradle/libs.versions.toml").readText())!!.groupValues[1]
    assertEquals(
      listOf("implementation 'org.jetbrains.compose.material3:material3:$material3'"),
      lines("line-0.5/dependencies") - keliverLines("line-0.5/dependencies").toSet(),
    )
    assertEquals(listOf("keliver-compose-material3-pickers-composeui"), artifacts("line-0.5/dependencies-pickers"))
    assertEquals(listOf("keliver-compose-material3-overlays-composeui"), artifacts("line-0.5/dependencies-overlays"))
    // The iOS host's shared source set (it compiles for the JVM target too) reads the constants: the libraries HostFeatures.kt names.
    assertEquals(
      listOf("keliver-compose", "keliver-widget-composeui", "keliver-compose-core-composeui", "keliver-compose-coil-composeui", "keliver-compose-calls-composeui"),
      artifacts("line-0.5/dependencies-common"),
    )
    // Every group file of the line has its default (no-) twin and a level file.
    for (g in listOf("pickers", "overlays")) {
      for (f in listOf("$g.kt", "$g-level.kt", "no-$g.kt", "no-$g-level.kt")) {
        assertTrue(File(templates, "production-host/src/line-0.5/groups/$f").isFile, "no groups/$f")
      }
    }
  }

  /**
   * The host code compiled into these tests (BundleIndex.kt and the rest, package hosttemplate: the same Kotlin on every line)
   * reads the 0.4 line's declaration, the neutral one: a legacy host with no generated group, which the shared code's own
   * tests (lookups, engine and bridge gates, rollback) were written against. The 0.5 line's is held by this class and
   * ComposeGateTest through hostline_0_5.
   */
  @Test
  fun theSharedHostCodeIsTestedAgainstTheNeutralLine() {
    assertEquals(declared.getValue("0.4"), hosttemplate.HostFeatures.implemented)
  }

  /** Every line has its KeliverLine.kt; only lines with host features hand them over. */
  @Test
  fun everyKeliverLineHasItsHostFiles() {
    for (line in tableLines) {
      val file = File(templates, "production-host/src/line-$line/kotlin/KeliverLine.kt")
      assertTrue(file.isFile, "no KeliverLine.kt for the $line line")
      val text = file.readText()
      assertTrue("internal const val KELIVER_LINE = \"$line\"" in text, "$file names another line")
      val spec = if (line == "0.4") "" else "(private val httpBound: Boolean)"
      assertTrue("internal abstract class KeliverSpec<A : AppService>$spec : TreehouseApp.Spec<A>()" in text, file.path)
      assertTrue("internal fun <A : AppService> KeliverTreehouseContent(" in text, file.path)
      // MS4-04: the hosts' code-load listeners extend it on every line.
      assertTrue("internal abstract class KeliverEventListener : EventListener() {" in text, file.path)
      assertTrue(File(templates, "production-host/src/line-$line/kotlin/HostFeatures.kt").isFile, "no HostFeatures.kt for the $line line")
      // MS4-32: the line's widget libraries (eachLinesDependenciesAreItsWidgetLibraries) and the seam.
      assertTrue(File(templates, "production-host/src/line-$line/dependencies").isFile, "no dependency list for the $line line")
      // The 0.5 line's is null when an embedded host shares its app's own loader.
      val loader = if (line == "0.4") "ImageLoader" else "ImageLoader?"
      assertTrue("internal fun lineWidgetSystem(imageLoader: $loader)" in text, file.path)
      assertTrue("internal val LINE_HOST_PROTOCOL_FACTORY =" in text, file.path)
    }
    val old = File(templates, "production-host/src/line-0.4/kotlin/KeliverLine.kt").readText()
    assertFalse("hostFeatures" in old, "the 0.4 line's Treehouse has no host features")
    assertFalse("backEnabled = backEnabled" in old, "the 0.4 line's TreehouseContent has no back gate")
    val current = File(templates, "production-host/src/line-0.5/kotlin/KeliverLine.kt").readText()
    assertTrue("override val hostFeatures: Set<String>\n    get() = HostFeatures.declaredWith(httpBound)" in current)
    assertTrue("backEnabled = backEnabled," in current)
    assertFalse("schemaMismatch" in old, "the 0.4 line's Treehouse names no schema mismatch once per tag")
    assertTrue("if (KeliverHostFeatures.SCHEMA_MISMATCH_REPORTS_1 in HostFeatures.implemented) onSchemaMismatch(" in current)
  }

  /**
   * Each Keliver feature a line declares has its behavioural check in that line's own test files
   * (src/line-<line>/test/kotlin/), and the shared HostFeaturesTest.kt, which every line's host
   * gets (and the 0.4.1 manifests hold), names no feature (review of #316, re-review Low 1; MS4-04).
   */
  @Test
  fun everyFeatureALineDeclaresIsCheckedInTheLinesOwnTests() {
    for ((line, names) in declared) {
      val tests = File(templates, "production-host/src/line-$line/test/kotlin").listFiles { f -> f.name.endsWith(".kt") }.orEmpty()
      // MS4-23: the generated-API levels are checked by the gate's own tests (ComposeGateTest), for every line.
      for (name in names.filter { it.startsWith("keliver.") && !KeliverHostFeatures.isComposeLevel(it) }) {
        assertTrue(tests.any { "\"$name\"" in it.readText() }, "the $line line declares $name, and none of its own test files checks it")
      }
    }
    val shared = File(templates, "production-host/src/test/kotlin/HostFeaturesTest.kt").readText()
    for (name in KeliverHostFeatures.all) assertFalse(name in shared, "the shared HostFeaturesTest.kt names $name")
  }

  /**
   * NF5 B2 S10: `keliver.nav.retainedContainer@2` is declared exactly where the host renders the container's entry states
   * (core's `ExtraRetainedEntry.state` and `epoch`, and `ExtraContentEpoch`: B0). Both ways: a host that renders them and does
   * not declare it never gets a kind's entries (keliver-nav checks the feature), and one that declares it without rendering
   * them would be sent states it ignores. [retainedContainer2Problem] is the check; its two failing cases are asserted too, so
   * the check cannot pass by accident. A line renders them when its KeliverLine.kt builds the generated root's widget system
   * (core's renderers); the 0.4 line renders the legacy root.
   */
  @Test
  fun retainedContainerTwoIsDeclaredExactlyWhereTheEntryStatesAreRendered() {
    val rendererClasses = listOf("ComposeUiExtraRetainedEntry", "ComposeUiExtraContentEpoch")
    val libraryRenders = rendererClasses.all { name ->
      val cls = Class.forName("dev.keliver.compose.core.composeui.$name")
      name != "ComposeUiExtraRetainedEntry" || listOf("state", "epoch").all { m -> cls.methods.any { it.name == m && it.parameterCount == 1 } }
    }
    assertTrue(libraryRenders, "core's composeui library no longer renders the entry states and the epoch root")
    for ((line, names) in declared) {
      val keliverLine = withoutComments(File(templates, "production-host/src/line-$line/kotlin/KeliverLine.kt").readText())
      val rendersCore = "keliverComposeWidgetSystem(" in keliverLine
      assertEquals(null, retainedContainer2Problem(KeliverHostFeatures.NAV_RETAINED_CONTAINER_2 in names, rendersCore && libraryRenders), "the $line line")
    }
    // The check's own cases: each wrong way round fails.
    assertTrue(retainedContainer2Problem(declared = true, renders = false) != null, "declared and not rendered must fail")
    assertTrue(retainedContainer2Problem(declared = false, renders = true) != null, "rendered and not declared must fail")
    assertEquals(null, retainedContainer2Problem(declared = true, renders = true))
    assertEquals(null, retainedContainer2Problem(declared = false, renders = false))
    // The 0.4 line stays as it was: no features at all.
    assertEquals(emptySet(), declared.getValue("0.4"))
  }

  /** The code of a Kotlin file: a mention of a name in a comment (a KDoc, a line comment) is not the host building it. */
  private fun withoutComments(source: String): String =
    source.replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "").replace(Regex("//[^\n]*"), "")

  @Test
  fun aMentionInACommentDoesNotCountAsRendering() {
    val commented = "// keliverComposeWidgetSystem(x)\n/* keliverComposeWidgetSystem(y) */\nval a = 1"
    assertFalse("keliverComposeWidgetSystem(" in withoutComments(commented))
    assertTrue("keliverComposeWidgetSystem(" in withoutComments("val w = keliverComposeWidgetSystem(z) // built here"))
  }

  private fun retainedContainer2Problem(declared: Boolean, renders: Boolean): String? = when {
    declared && !renders -> "declares keliver.nav.retainedContainer@2 without rendering the container's entry states"
    renders && !declared -> "renders the container's entry states without declaring keliver.nav.retainedContainer@2"
    else -> null
  }

  /** One declaration per line, and no copy of it (or of the release identity) beside the hosts' shared code (review of #316, Low 1). */
  @Test
  fun theHostsShareTheLinesFilesRatherThanCopies() {
    for (copy in listOf(
      "production-host/src/main/kotlin/HostFeatures.kt",
      "ios-host/src/commonMain/kotlin/HostFeatures.kt",
      "ios-host/src/jvmTest/kotlin/HostFeaturesTest.kt",
      "ios-host/src/iosMain/kotlin/ReleaseIdentity.kt",
    )) {
      assertFalse(File(templates, copy).exists(), "$copy: the scaffolders take this from production-host (its line's files, or main/ and test/)")
    }
  }
}
