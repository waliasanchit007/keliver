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
package dev.keliver.compose.generator

import java.io.File

// The agent guide's sections on an app of plain screens, and the hand-written modifiers of a group's page (Llms.kt calls both).

/** One hand-written modifier or function: `Modifier.testTag(tag: String)` in `dev.keliver.compose.ui.platform`. */
class HandWritten(val pkg: String, val name: String, val signature: String) {
  /** Each parameter's type as written, without its default, by name. */
  val parameters: Map<String, String> = splitParameters(signature.substringAfter('(').substringBeforeLast(')')).associate { p ->
    p.substringBefore(':').trim() to p.substringAfter(':').substringBeforeLast(" = ").trim()
  }
}

/** The parameters of a list, split at its top-level commas. */
internal fun splitParameters(list: String): List<String> {
  val out = mutableListOf<String>()
  var depth = 0
  var from = 0
  for ((i, c) in list.withIndex()) {
    when {
      c == '(' || c == '<' || c == '{' -> depth++
      c == ')' || c == '}' || (c == '>' && list.getOrNull(i - 1) != '-') -> depth--
      c == ',' && depth == 0 -> {
        out += list.substring(from, i)
        from = i + 1
      }
    }
  }
  out += list.substring(from)
  return out.filter { ':' in it }
}

private val handWrittenFun = Regex(
  "^public (?:inline )?fun (?:<[^>]*> )?((?:Modifier|LazyListScope|LazyGridScope|LazyStaggeredGridScope)\\.)?([A-Za-z]\\w*)\\(",
)

/** Packages of the core guest library that no screen imports from. */
private val handWrittenPlumbing = setOf("internal", "extras")

/**
 * What a screen calls that is written by hand under [root] (files named `Generated*` are the catalog's own): the extensions
 * of `Modifier` and of a lazy layout's scope, and the composable functions. An error (`@Deprecated`) and the generated API's
 * own entry points are left out. Read from the sources, so a new one is on the page at the next generation.
 */
internal fun scanHandWritten(root: File): List<HandWritten> {
  val out = mutableListOf<HandWritten>()
  val files = root.walkTopDown().filter { it.isFile && it.name.endsWith(".kt") && !it.name.startsWith("Generated") }.sortedBy { it.path }
  for (f in files) {
    val lines = f.readLines()
    val pkg = lines.firstOrNull { it.startsWith("package ") }?.removePrefix("package ")?.trim() ?: continue
    if (pkg.split('.').any { it in handWrittenPlumbing }) continue
    val annotations = mutableListOf<String>()
    for ((i, line) in lines.withIndex()) {
      // An annotation on its own line applies to the next declaration; a blank or indented line, or a comment, is neither.
      if (line.startsWith("@")) annotations += line
      if (line.isEmpty() || !line[0].isLetter()) continue
      val m = handWrittenFun.find(line)
      if (m != null && annotations.none { it.startsWith("@Deprecated") || internalMarker.containsMatchIn(it) }) {
        val (receiver, name) = m.destructured
        val composable = annotations.any { it.startsWith("@Composable") }
        // `rememberLazyWindow` and its like are the lazy layouts' own.
        val wanted = receiver.isNotEmpty() || (composable && !(name.startsWith("remember") && name.endsWith("Window")))
        if (wanted) out += HandWritten(pkg, name, "$receiver$name(${parameterList(lines.drop(i).joinToString("\n"))})")
      }
      annotations.clear()
    }
  }
  return out
}

/** The text between a declaration's first `(` and its closing one, on one line; a default that names a private constant is `…`. */
internal fun parameterList(declaration: String): String {
  val open = declaration.indexOf('(')
  var depth = 0
  val close = (open until declaration.length).first { i ->
    when (declaration[i]) {
      '(' -> depth++
      ')' -> depth--
    }
    depth == 0
  }
  return declaration.substring(open + 1, close).replace(Regex("\\s+"), " ").trim().removeSuffix(",")
    .replace(Regex("= No[A-Z]\\w*"), "= …").replace("crossinline ", "").replace("noinline ", "")
}

internal fun StringBuilder.handWrittenSection(handWritten: Collection<HandWritten>) {
  if (handWritten.isEmpty()) return
  append("## More modifiers and functions\n\n")
  append("Gestures, focus, drawing, semantics, a lazy list's `items` and more, also with Compose's names and parameters. ")
  append("Drag something with `Modifier.draggable(rememberDraggableState { delta -> … }, Orientation.Vertical)`. ")
  append("The visual editor does not offer them; a screen written by hand may call every one.\n\n")
  for ((pkg, inPackage) in handWritten.groupBy { it.pkg }.toSortedMap()) {
    append("### `import ").append(pkg).append(".*`\n\n")
    inPackage.map { "- `${it.signature}`\n" }.distinct().sorted().forEach { append(it) }
    append('\n')
  }
}

/** When a screen needs Style B, and when it does not. */
internal fun StringBuilder.shapeSection() {
  append("**A plain composable screen is fine:** parameters in, callbacks out, `remember` and `LaunchedEffect`, as in the example app below. ")
  append("Data (HTTP, storage, secrets) comes from the host as services, never from the guest itself.\n\n")
  append("**Only a screen that you edit in the portal's visual editor** needs the **Screen / Presenter / Bindings** shape (Style B, the worked screen below). ")
  append("The editor reads and writes back events that are calls on the bindings; in a plain screen it shows the rest as code it does not edit. On a device both run the same.\n\n")
  append("- the **Bindings** are an interface: the properties the screen shows and the functions the user can trigger;\n")
  append("- the **Presenter** is a `@Composable` function that owns the state (`remember`, `LaunchedEffect`) and returns the bindings;\n")
  append("- the **Screen** is a `@Composable` function `(b: Bindings)` that only draws them; an event is a call on the bindings (`onClick = { b.tap() }` or `onValueChange = b::rename`).\n\n")
}

internal fun StringBuilder.appSections(input: LlmsInput) {
  dataSection(input)
  stateSection(input.retentionExample)
  notAJvmSection()
  iconsSection()
  if (input.appExample.isEmpty()) return
  append("### An example app of plain screens\n\n")
  append("Data over HTTP, a sign-in that back does not return to, a search that survives back, prices and dates, going back one screen, ")
  append("and a snackbar shown from a coroutine scope (a sheet's `show()` and `hide()` are called the same way). ")
  append("The build compiles this file (`AgentGuideApp.kt` in `keliver-compose-core-composeui`).\n\n")
  append("```kotlin\n").append(input.appExample).append("\n```\n\n")
  if (input.appTestExample.isNotEmpty()) testSection(input.appTestExample)
}

private fun StringBuilder.dataSection(input: LlmsInput) {
  append("### Data over HTTP\n\n")
  append("The host makes the calls, to your app's base URL. Add `dev.keliver:keliver-http` to the guest (`keliver-new-device-target.sh` does) ")
  append("and take the host's service in `device/Main.kt`, where the bundle starts:\n\n")
  append("```kotlin\n")
  append("import androidx.compose.runtime.getValue\n")
  append("import androidx.compose.runtime.mutableStateOf\n")
  append("import androidx.compose.runtime.setValue\n")
  append("import app.cash.zipline.Zipline\n")
  append("import dev.keliver.http.HostHttpProvider\n")
  append("import dev.keliver.http.KeliverHttp\n\n")
  append("private val repository = ProductsRepository(KeliverHttp(Zipline.get().take<HostHttpProvider>(\"HostHttp\")))\n")
  append("private var products by mutableStateOf(ProductsState(repository))\n\n")
  append("// in AppUi.Show(), in place of HomeRoot(): ShopApp(products, onSignOut = { products = ProductsState(repository) })\n")
  append("```\n\n")
  append("Then `http.get<List<Product>>(\"/products\")`, where `Product` is `@Serializable`, as in the example app. `post`, `put` and `delete` are there too; ")
  append("a status outside 200 to 299 throws `KeliverHttpException`. ")
  append("Give a production host your base URL (`--api-base-url`): without it that host has no HTTP service. ")
  append("The development host never calls a real API. It answers from `portal-fixtures/http/field-researcher.json`, ")
  append("through the relay on port 8077 (`keliver-portal .`); without that file every request fails ")
  append("([what the file holds](${repoDoc(input, "docs/PORTAL_USAGE.md", "PORTAL_USAGE.md")}#deterministic-http-replay)).\n\n")
  append("An answer whose shape differs from your class, such as an object where the class has a list, throws `SerializationException`, ")
  append("and a screen that catches every error the same way then says no more than \"try again\". So read your sample answers with the real classes in a unit test, ")
  append("and log where it failed: the exception's message has the path after `at path: `, up to the end of that line. A field that is missing is in `MissingFieldException.missingFields`; the path is then that of its parent. Do not log the whole message, which also quotes the answer.\n\n")
  if (input.groups.any { it.name == "coil" }) {
    append("Pictures are not HostHttp: `AsyncImage` takes any `https` address by default, and a 0.5 host with a request policy limits which ")
    append("([where a picture may come from](agent/coil.md)).\n\n")
  }
}

private fun StringBuilder.stateSection(retentionExample: String) {
  append("### Instead of a ViewModel\n\n")
  append("Android's `viewModel()` and Hilt are not in a guest. Write an ordinary class that holds the state, make it once in `device/Main.kt` and pass it down ")
  append("(`ProductsState` in the example app). Read a `Flow` with `collectAsState`. What each kind of state survives:\n\n")
  append("| state in | back from a screen opened over it | rotation (Android) | Android ends the app in the background |\n")
  append("|---|---|---|---|\n")
  append("| `remember` | **lost**; kept with retention | lost | lost |\n")
  append("| `rememberSaveable` | kept | kept | kept |\n")
  append("| the navigation stack (`rememberKeliverNavController`), routes `@Serializable` | kept | kept | kept |\n")
  append("| your class, made in `device/Main.kt` | kept | kept | **lost**: it loads again |\n")
  append("| the host's storage, or your server | kept | kept | kept |\n\n")
  append("When the person swipes the app away, or its activity finishes, `rememberSaveable` and the stack are gone; your class lasts as long as the app's process. ")
  append("A new release of your app starts them clean. ")
  append("`rememberSaveable` keeps `null`, `String`, `Boolean`, `Char`, numbers, enum constants, pairs, triples, lists, sets, maps and arrays of these, ")
  append("and snapshot state holding them (`mutableStateOf`, `mutableIntStateOf`, `mutableStateListOf`, …). A class of your own needs a `Saver`; ")
  append("an enum needs nothing, except a library's enum that your module never names (by a constant or as a type), and the second of two enums with one full name ")
  append("in two modules: the log names it, and a `Saver` keeps it. ")
  append("Over 128 KB, nothing that the screens saved is kept. With accounts, the host calls `session(id)` before every `start()`. ")
  append("On iOS a rotation loses nothing; the end of the process loses `remember`, `rememberSaveable`, the stack and your class.\n\n")
  append("- **Sign-out:** the app keeps running, so replace what holds that person's data, as the example app does with a new `ProductsState`. ")
  append("`remember(user) { … }` above `KeliverNavHost` works too, but loads again after a rotation.\n")
  append("- **A screen that can be open twice:** use `remember(id) { DetailsState(id, repository) }` inside it, with a class of your own. It is freed with the screen ")
  append("(without retention, also while another screen covers it).\n")
  append("- **Without retention (the default)** only the top screen is composed. A covered screen leaves the composition: on back its `LaunchedEffect`s run again, ")
  append("and its data loads again unless a class above it holds it.\n")
  append("- **With retention** the last 2 covered screens stay composed: `remember` is kept, and a `LaunchedEffect` does not run again on back (`LaunchedOnReturn` does). ")
  append("It is opt-in and experimental: add `dev.keliver:keliver-nav-core-frame` to the guest and wrap the app as below. ")
  append("It needs a 0.5 host; on an older one the app works as without it.\n")
  append("- A screen that is popped loses its state either way.\n\n")
  if (retentionExample.isNotEmpty()) append("```kotlin\n").append(retentionExample).append("\n```\n\n")
}

private fun StringBuilder.notAJvmSection() {
  append("### Not a JVM\n\n")
  append("The guest is Kotlin/JS: no `java.*`, `String.format`, `SimpleDateFormat` or `NumberFormat`. Format in Kotlin, as `dollars()` in the example app does: ")
  append("`val cents = (price * 100).roundToLong()`, then `\"$\" + cents / 100 + \".\" + (cents % 100).toString().padStart(2, '0')` (prices of 0 or more). ")
  append("A picked date (UTC milliseconds) is formatted in UTC, as `utcDate()` there does. ")
  append("For a text field that groups digits, write a `VisualTransformation` of your own, as in Compose, and keep the plain digits in the state.\n\n")
}

private fun StringBuilder.iconsSection() {
  append("### Your own icons\n\n")
  append("For an icon that is not on the icons page, put its `ImageVector` file (from Android Studio, Figma or an SVG converter) in the app ")
  append("and change `androidx.compose.` to `dev.keliver.compose.` in its imports, except `androidx.compose.ui.geometry.*` (`Offset`, `Size`, `Rect`) ")
  append("and `androidx.compose.runtime.*`. The visual editor's canvas does not draw it; the device and the compiled preview do.\n\n")
}

private fun StringBuilder.testSection(example: String) {
  append("### Test a screen\n\n")
  append("There is no `createComposeRule` for a guest yet, so a test cannot click through a composed screen. What works today:\n\n")
  append("- **Test the logic with `kotlin.test`:** the functions, the repository with a fake `HostHttpProvider`, and the class that holds the state. ")
  append("Keep what you want to test out of the composable.\n")
  append("- **Check that the screens compile:** `./gradlew compileKotlinJs`.\n")
  append("- **Look at a screen:** an emulator with the development host shows it as it is. The portal (`keliver-portal .`) draws what its editor reads ")
  append("and shows the rest of a plain screen as code; an editor of the app's own (`keliver-new-editor.sh`) can also compile your components into that preview.\n\n")
  append("`keliver-new-device-target.sh` writes `device/Main.kt`, which calls the app's `HomeRoot()` (the one `*Root()` of `logic/`, whatever the screens are called; `--root` chooses among several; ")
  append("an app without one needs exactly one `*Screen` and one `*Presenter`). After it, in the app's `build.gradle`, add `nodejs()` beside `browser()` if it is not there (tools 0.3.20's script also accepts a file that already has it; 0.3.19's refuses one), and beside `jsMain`:\n\n")
  append("```groovy\n")
  append("jsTest {\n  dependencies {\n    implementation 'org.jetbrains.kotlin:kotlin-test'\n")
  append("    implementation 'org.jetbrains.kotlinx:kotlinx-coroutines-test:<the version of kotlinx-coroutines-core>'\n  }\n}\n")
  append("```\n\n")
  append("Put a test in `src/jsTest/kotlin` and run `./gradlew jsNodeTest`, which needs no Chrome (`./gradlew build` still runs the browser tests too, and they do). ")
  append("This one tests the example app, and Keliver's build runs it:\n\n")
  append("```kotlin\n").append(example).append("\n```\n\n")
}
