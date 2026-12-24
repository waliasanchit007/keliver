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
package dev.keliver.portal.migrate

import java.io.File
import kotlin.system.exitProcess

private const val USAGE = """keliver-migrate: rewrite legacy keliver-material / RedwoodLayout / RedwoodLazyLayout screens to the generated Compose API.

usage: keliver-migrate [--write] [--accept-rawcode] [--recipes-package <pkg>] <screen.kt | directory> ...
       keliver-migrate --list-members <keliver checkout>

  Without --write the converted source goes to stdout and the report to stderr. With --write each file is rewritten
  in place. A file or directory argument is searched for .kt files.
  --accept-rawcode also converts what compiles but that the portal's recognizer reads as RawCode today (a refreshable
  LazyList, as the RefreshableLazyColumn recipe); without it the tool reports that, so its output never breaks D14's
  0-RawCode bar. (Overflow.Scroll, LazyColumn/LazyRow and animateContentSize() convert without it since MS4-29c.)
  --recipes-package is the package the app copied the recipes into (default legacy.recipes): a recipe's call keeps
  its name and its import becomes dev.keliver.<pkg>.<Recipe>, the app group's guest stub.
  Exit status: 0 = everything converted, 2 = some calls were REPORTED and left as written (convert them by hand),
  1 = usage or I/O error. The tool never guesses: a call it cannot convert exactly is left as it was and reported.
  A Jetpack Compose file is not converted: it is reported (exit 2), see docs/MOVING_A_COMPOSE_SCREEN.md.
  --list-members prints the members of the three legacy schemas, read from the checkout's schema sources."""

fun main(args: Array<String>) {
  if (args.isEmpty() || args.any { it == "-h" || it == "--help" }) {
    println(USAGE)
    exitProcess(if (args.isEmpty()) 1 else 0)
  }
  if (args[0] == "--list-members") {
    val root = File(
      args.getOrNull(1) ?: run {
        System.err.println("--list-members needs a checkout directory")
        exitProcess(1)
      },
    )
    for ((schema, members) in LegacySchemas.members(root)) println("$schema: ${members.size}\n  ${members.joinToString(", ")}")
    return
  }
  val write = "--write" in args
  val optionAt = args.indexOf("--recipes-package")
  val recipesPackage = if (optionAt >= 0) {
    args.getOrNull(optionAt + 1) ?: run {
      System.err.println("--recipes-package needs a package name")
      exitProcess(1)
    }
  } else {
    null
  }
  val paths = args.filterIndexed { i, a -> !a.startsWith("--") && !(optionAt >= 0 && i == optionAt + 1) }
  val files = paths.flatMap { p ->
    val f = File(p)
    when {
      f.isDirectory -> f.walkTopDown().filter { it.isFile && it.extension == "kt" }.sortedBy { it.path }.toList()
      f.isFile -> listOf(f)
      else -> {
        System.err.println("no such file or directory: $p")
        exitProcess(1)
      }
    }
  }
  val migrator = Migrator(recipesPackage = recipesPackage, allowRawCode = "--accept-rawcode" in args)
  var reported = 0
  var rewrote = false
  for (f in files) {
    val before = f.readText()
    val outcome = migrator.convert(f.path, before)
    if (outcome.source != before) rewrote = true
    reported += outcome.reported.size
    System.err.println("${f.path}: ${outcome.convertedCount} converted, ${outcome.reported.size} reported")
    outcome.findings.forEach { System.err.println("  $it") }
    if (write) {
      if (outcome.source != before) f.writeText(outcome.source)
    } else {
      print(outcome.source)
    }
  }
  edgeToEdgeNote(rewrote)?.let(System.err::println)
  exitProcess(if (reported == 0) 0 else 2)
}

/** The one line about the move from a 0.4 host, printed once when any screen was rewritten (null otherwise). */
internal fun edgeToEdgeNote(rewrote: Boolean): String? = if (!rewrote) {
  null
} else {
  "note: a 0.5 host is edge to edge (a 0.4 host padded the root): give each screen's root Modifier.safeDrawingPadding() " +
    "or in a Scaffold Modifier.padding(innerPadding).consumeWindowInsets(innerPadding).imePadding(), or set keliver.padRoot=true (iOS PAD_ROOT) in the host (docs/ADOPTER_NOTES_0.5.0.md)."
}
