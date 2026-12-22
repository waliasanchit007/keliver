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
@file:OptIn(ExperimentalRecipeExpansions::class)

package dev.keliver.portal.compose.render

import dev.keliver.portal.ingest.ComponentFingerprint
import dev.keliver.portal.ingest.Recognizer
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * U83: the canvas's table for `StyledText` ([RecipeExpansions]) is written against one definition file. The migration tool's
 * `migration-recipes/.../legacy/recipes/StyledText.kt` and the reference app's copy are hashed here with the ingest's
 * [ComponentFingerprint] and compared with [RecipeExpansions.STYLED_TEXT_FINGERPRINT]: edit the recipe (in either place) and this
 * fails, so the table cannot drift from the recipe. Both files are declared inputs of the test task (`build.gradle`). The body test
 * ([RecipeExpansionBodyTest]) then says what the table gets wrong.
 */
class RecipeFingerprintTest {
  private val migration = File(System.getProperty("dev.keliver.portal.recipe.migration"))
  private val reference = File(System.getProperty("dev.keliver.portal.recipe.reference"))

  @Test fun theMigrationToolsRecipeIsTheOneTheTableWasWrittenAgainst() {
    assertEquals(RecipeExpansions.STYLED_TEXT_FINGERPRINT, ComponentFingerprint.of(migration.name, migration.readText()), migration.path)
  }

  @Test fun theReferenceAppsCopyIsTheSameRecipe() {
    assertEquals(RecipeExpansions.STYLED_TEXT_FINGERPRINT, ComponentFingerprint.of(reference.name, reference.readText()), reference.path)
  }

  /** The path the relay takes: the recognizer's spec of each file is the recipe (package, parameter types, fingerprint) and is expanded. */
  @Test fun theRecognizersSpecOfEachCopyIsExpanded() {
    for (file in listOf(migration, reference)) {
      val spec = Recognizer.recognizeComponent(file.name, file.readText())!!.spec
      assertEquals(RecipeExpansions.STYLED_TEXT_FINGERPRINT, spec.fingerprint)
      val resolution = RecipeExpansions.resolve(spec.name, spec.packageName, spec.paramTypes, spec.fingerprint, spec.diagnostic)
      assertNotNull(resolution.expand, "${file.path}: the table's guard accepts the real recipe (package ${spec.packageName}, ${spec.paramTypes})")
    }
  }

  /** An edited copy of the recipe (the font size default, a branch) is not expanded, and its box says so. */
  @Test fun anEditedCopyIsNotExpanded() {
    val original = reference.readText()
    for ((from, to) in listOf("fontSize: Int = 14" to "fontSize: Int = 15", "bold -> FontWeight.Bold" to "bold -> FontWeight.SemiBold")) {
      assert(from in original) { "the edit's target `$from` is in the recipe" }
      val spec = Recognizer.recognizeComponent("StyledText.kt", original.replace(from, to))!!.spec
      val resolution = RecipeExpansions.resolve(spec.name, spec.packageName, spec.paramTypes, spec.fingerprint, spec.diagnostic)
      assertNull(resolution.expand, "`$to`")
      assertEquals("edited: the editor cannot draw it yet", resolution.reason)
    }
    val moved = Recognizer.recognizeComponent("StyledText.kt", original.replace("package legacy.recipes", "package my.app"))!!.spec
    assertNull(RecipeExpansions.resolve(moved.name, moved.packageName, moved.paramTypes, moved.fingerprint, moved.diagnostic).expand, "the same name in another package")
  }
}
