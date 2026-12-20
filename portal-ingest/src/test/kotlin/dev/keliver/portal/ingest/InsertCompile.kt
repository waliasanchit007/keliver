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
package dev.keliver.portal.ingest

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream
import java.nio.file.Files
import org.jetbrains.kotlin.cli.jvm.K2JVMCompiler

/**
 * MS4-30: compiles Kotlin the editor wrote (one `S.kt`) against the product groups' guest API, with the compiler flags of
 * keliver-compose-google-samples' probe. Returns the compiler's output when it fails, null when the file compiles.
 */
internal object InsertCompile {
  private val classpath = System.getProperty("dev.keliver.portal.insertCompile.classpath") ?: error("insertCompile.classpath is not set")
  private val plugin = System.getProperty("dev.keliver.portal.insertCompile.plugin") ?: error("insertCompile.plugin is not set")

  fun errors(source: String): String? = errors(mapOf("S.kt" to source))

  /** [sources] (file name → text) compiled together, for a screen that calls a component declared in another file and package. */
  fun errors(sources: Map<String, String>): String? {
    val dir = Files.createTempDirectory("insert-compile").toFile()
    try {
      val files = sources.map { (name, text) -> File(dir, name).also { it.writeText(text) }.path }
      val out = ByteArrayOutputStream()
      val exit = K2JVMCompiler().exec(
        PrintStream(out),
        *files.toTypedArray(),
        "-d",
        File(dir, "classes").path,
        "-classpath",
        classpath,
        "-no-stdlib",
        "-no-reflect",
        "-nowarn",
        "-jvm-target",
        "17",
        "-Xplugin=$plugin",
      )
      return if (exit.code == 0) null else out.toString()
    } finally {
      dir.deleteRecursively()
    }
  }
}
