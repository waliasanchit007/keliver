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
import java.io.File

/** What a publish reads of the app's screens: the files it checks, and the members they still leave TODO(portal). */
internal class PublishGate(
  /** False when the active screen's file is gone and no file in any screens directory declares a screen. */
  val hasScreen: Boolean,
  /** The active screen's file; when that is gone, every `.kt` under the screens directories. */
  val files: List<File>,
  val unimplemented: List<String>,
)

/**
 * Publishing compiles the whole app, so it needs no particular screen: the starter's `home.kt` may be renamed or
 * deleted while `active` still names it. While [active] exists it alone is checked, as before. When it is gone,
 * every Kotlin file under [screensDirs] is: a contract may sit in a file that declares no screen.
 */
internal fun publishGate(active: File, screensDirs: List<File>): PublishGate {
  val activeExists = active.isFile
  val files = if (activeExists) {
    listOf(active)
  } else {
    screensDirs.distinct().flatMap { dir ->
      dir.walkTopDown().filter { it.isFile && it.name.endsWith(".kt") }.sortedBy { it.path }.toList()
    }
  }
  return PublishGate(
    hasScreen = activeExists || files.any { declaredScreenFunction(it) != null },
    files = files,
    unimplemented = files.flatMap { file ->
      val members = dev.keliver.portal.ingest.ContractWriteBack.unimplementedMembers(file.readText())
      // Of several files, say which.
      if (activeExists) members else members.map { "${file.name}: $it" }
    },
  )
}
