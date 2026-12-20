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

import dev.keliver.portal.ingest.PsiEnv
import java.io.File
import org.jetbrains.kotlin.psi.KtClassLiteralExpression
import org.jetbrains.kotlin.psi.KtClassOrObject
import org.jetbrains.kotlin.psi.KtCollectionLiteralExpression
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtTreeVisitorVoid

/**
 * The members of the three legacy schemas, read from the schemas' SOURCES (not from the mapping table): the
 * class literals of each `@Schema(members = [...])`, which is the list Redwood's codegen generates from.
 * Used by the mapping's test (and `--list-members`), so a member added to a schema without an entry fails.
 */
object LegacySchemas {
  /** The schema interface and the source directory (relative to the repository root) its files are in. */
  val SOURCES: Map<String, String> = linkedMapOf(
    "KeliverMaterial" to "keliver-material-schema/src/main/kotlin",
    "RedwoodLayout" to "keliver-layout-schema/src/main/kotlin",
    "RedwoodLazyLayout" to "keliver-lazylayout-schema/src/main/kotlin",
  )

  /** `schema -> its @Schema members, in declaration order`. */
  fun members(repoRoot: File): Map<String, List<String>> = SOURCES.mapValues { (schema, dir) ->
    val declared = parseAll(File(repoRoot, dir)).flatMap { schemaMembers(it, schema) }
    check(declared.isNotEmpty()) { "no @Schema($schema) found under $dir" }
    check(declared.toSet().size == declared.size) { "$schema lists a member twice: $declared" }
    declared
  }

  /**
   * `schema -> every class or object under its source directory annotated @Widget or @Modifier`: a second
   * reading, so a member the `@Schema` list forgot (codegen silently ignores it) is noticed too.
   */
  fun annotated(repoRoot: File): Map<String, List<String>> = SOURCES.mapValues { (_, dir) ->
    parseAll(File(repoRoot, dir)).flatMap { file ->
      val found = mutableListOf<String>()
      file.accept(object : KtTreeVisitorVoid() {
        override fun visitClassOrObject(classOrObject: KtClassOrObject) {
          val annotated = classOrObject.annotationEntries.any { it.shortName?.asString() in setOf("Widget", "Modifier") }
          if (annotated) classOrObject.name?.let(found::add)
          super.visitClassOrObject(classOrObject)
        }
      })
      found
    }
  }

  /**
   * `"Schema.Member" -> its constructor parameters in declaration order`, `@Children` slots left out (they are the
   * trailing lambda). The order a positional argument of a legacy call means (M7); the table's `legacy-params.json`
   * carries the same lists for the tool, and the mapping test fails when they drift from the sources.
   */
  fun parameters(repoRoot: File): Map<String, List<String>> {
    val out = linkedMapOf<String, List<String>>()
    for ((schema, dir) in SOURCES) {
      for (file in parseAll(File(repoRoot, dir))) {
        file.accept(object : KtTreeVisitorVoid() {
          override fun visitClassOrObject(classOrObject: KtClassOrObject) {
            val annotated = classOrObject.annotationEntries.any { it.shortName?.asString() in setOf("Widget", "Modifier") }
            val name = classOrObject.name
            if (annotated && name != null) {
              out["$schema.$name"] = classOrObject.getPrimaryConstructorParameters()
                .filter { p -> p.annotationEntries.none { it.shortName?.asString() == "Children" } }
                .mapNotNull { it.name }
            }
            super.visitClassOrObject(classOrObject)
          }
        })
      }
    }
    return out
  }

  private fun parseAll(dir: File): List<KtFile> {
    check(dir.isDirectory) { "the legacy schema directory ${dir.path} does not exist (a repository root is required)" }
    return dir.walkTopDown().filter { it.isFile && it.extension == "kt" }.sortedBy { it.path }
      .map { PsiEnv.parse(it.path, it.readText()) }.toList()
  }

  private fun schemaMembers(file: KtFile, schema: String): List<String> {
    val out = mutableListOf<String>()
    file.accept(object : KtTreeVisitorVoid() {
      override fun visitClassOrObject(classOrObject: KtClassOrObject) {
        if (classOrObject.name == schema) {
          val annotation = classOrObject.annotationEntries.firstOrNull { it.shortName?.asString() == "Schema" }
          // `@Schema(members = [...])` (Material) or `@Schema([...])` (the Redwood ones).
          val arg = annotation?.valueArguments?.firstOrNull { it.getArgumentName()?.asName?.asString() in setOf(null, "members") }
          val list = arg?.getArgumentExpression() as? KtCollectionLiteralExpression
          list?.getInnerExpressions()?.forEach {
            val literal = it as? KtClassLiteralExpression ?: error("$schema: a member that is not a class literal: ${it.text}")
            out += literal.receiverExpression!!.text
          }
        }
        super.visitClassOrObject(classOrObject)
      }
    })
    return out
  }
}
