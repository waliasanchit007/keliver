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
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * MS4-31's gate for the mapping: it enumerates the members of the three legacy schemas FROM THEIR SOURCES (not from
 * the table), fails on a member with no entry and on an entry with no member, and requires every entry to be of a
 * known route. That every `generated` snippet compiles is the module's `compileTestKotlin` (the generated
 * MappingFixture.kt); that every recipe compiles as an app component is `:migration-recipes`' build.
 */
class MappingTest {
  private val root = File(System.getProperty("dev.keliver.migrate.repoRoot") ?: error("dev.keliver.migrate.repoRoot is not set"))
  private val table = MappingTable.load()
  private val members = LegacySchemas.members(root)

  /** The entries the table lists as pending, by key. A new one needs a reason in the table and a line here. */
  private val expectedPending = setOf("RedwoodLazyLayout.RefreshableLazyList")

  @Test fun theThreeSchemasHaveNinetyEightMembers() {
    assertEquals(83, members.getValue("KeliverMaterial").size)
    assertEquals(13, members.getValue("RedwoodLayout").size)
    assertEquals(2, members.getValue("RedwoodLazyLayout").size)
  }

  @Test fun everySchemaMemberHasAnEntry() {
    val missing = members.flatMap { (schema, list) -> list.filter { table[schema, it] == null }.map { "$schema.$it" } }
    assertTrue(missing.isEmpty(), "legacy members with no entry in legacy-members.json: $missing")
  }

  @Test fun everyEntryIsAMember() {
    val keys = members.flatMap { (schema, list) -> list.map { "$schema.$it" } }.toSet()
    val orphans = table.entries.map { it.key }.filter { it !in keys }
    assertTrue(orphans.isEmpty(), "entries for a member no schema declares: $orphans")
    assertEquals(98, table.entries.size)
  }

  @Test fun aSchemaMemberNobodyListedIsNoticed() {
    // `@Widget` or `@Modifier` classes the @Schema list does not name are ignored by codegen: the same set, twice.
    val annotated = LegacySchemas.annotated(root)
    for ((schema, listed) in members) {
      assertEquals(annotated.getValue(schema).toSet(), listed.toSet(), "$schema: @Schema members differ from its annotated classes")
    }
  }

  @Test fun everyEntryHasAKnownKindAndAPlainTarget() {
    for (e in table.entries) {
      assertTrue(e.kind == "widget" || e.kind == "modifier", "${e.key}: kind '${e.kind}'")
      assertTrue(e.rule.isNotBlank(), "${e.key}: no rule text")
      if (e.route == Route.Dropped) {
        assertTrue(e.generated.isEmpty(), "${e.key}: a dropped member has no target")
        assertTrue(e.convert?.flag("dropped") == true, "${e.key}: a dropped member needs convert.dropped")
      } else {
        assertTrue(e.generated.isNotEmpty(), "${e.key}: no target snippet")
      }
      if (e.route == Route.Recipe) assertTrue(e.recipe != null, "${e.key}: a recipe route names no recipe")
      if (e.route != Route.Recipe) assertTrue(e.recipe == null, "${e.key}: only a recipe route names a recipe")
    }
  }

  @Test fun theRouteCountsAre87Generated9Recipes2Dropped() {
    val counts = table.entries.groupingBy { it.route }.eachCount()
    assertEquals(87, counts[Route.Generated])
    assertEquals(9, counts[Route.Recipe]) // 8 compiled + the pending RefreshableLazyColumn
    assertEquals(2, counts[Route.Dropped]) // Reuse, SelectionTag
    assertEquals(setOf("KeliverMaterial.Reuse", "KeliverMaterial.SelectionTag"), table.entries.filter { it.route == Route.Dropped }.map { it.key }.toSet())
  }

  @Test fun theOnlyPendingEntriesAreTheListedOnes() {
    val pending = table.entries.filter { it.pending != null }.map { it.key }.toSet()
    assertEquals(expectedPending, pending, "pending entries are an explicit exception: list each one here, with its reason in the table")
    // A pending entry is a recipe whose source is written but cannot compile yet.
    for (key in pending) assertEquals(Route.Recipe, table.entries.first { it.key == key }.route)
  }

  @Test fun everyRecipeHasASourceInTheRecipesModule() {
    val sources = File(root, "migration-recipes/src/commonMain/kotlin").walkTopDown().filter { it.extension == "kt" }.joinToString("\n") { it.readText() }
    val pendingSources = File(root, "migration-recipes/pending").walkTopDown().filter { it.isFile }.joinToString("\n") { it.readText() }
    for (e in table.entries.filter { it.route == Route.Recipe }) {
      val name = e.recipe!!
      val declared = Regex("""fun $name\(""")
      val where = if (e.pending != null) pendingSources else sources
      assertTrue(declared.containsMatchIn(where), "${e.key}: recipe $name is not declared in ${if (e.pending != null) "migration-recipes/pending" else "migration-recipes/src/commonMain"}")
    }
  }

  /** M7: a positional argument means the schema's parameter of that place; the tool's copy of the order must be the sources'. */
  @Test fun theParameterOrdersAreTheSchemasOwn() {
    val fromSources = LegacySchemas.parameters(root)
    for (e in table.entries) {
      assertEquals(fromSources[e.key], e.params, "${e.key}: legacy-params.json differs from the schema's constructor")
    }
    assertEquals(table.entries.map { it.key }.toSet(), MappingTable.parseParams(MappingTable::class.java.getResourceAsStream(MappingTable.PARAMS_RESOURCE)!!.reader().readText()).keys)
  }

  /** The tool writes `Icons.Filled.<Name>` for these names only: they are the icons-core group's. */
  @Test fun theIconNamesAreTheIconsCoreGroups() {
    val text = File(root, "keliver-compose-generator/icons-core.json").readText()
    val listed = Regex(""""(Filled|AutoMirrored\.Filled)\.([A-Za-z0-9]+)"""").findAll(text).map { it.groupValues[1] to it.groupValues[2] }.toList()
    assertEquals(listed.filter { it.first == "Filled" }.map { it.second }.toSet(), IconNames.FILLED)
    assertEquals(listed.filter { it.first != "Filled" }.map { it.second }.toSet(), IconNames.AUTO_MIRRORED)
  }

  /** A member the tool reports for a stated reason has no `convert`, and a `special` converter exists in the tool. */
  @Test fun reportedEntriesAndSpecialConvertersAreConsistent() {
    val specials = setOf("textField", "outlinedTextField", "listItem", "icon", "chip", "alertDialog")
    for (e in table.entries) {
      if (e.reported != null) assertTrue(e.convert == null, "${e.key}: a member with a reported reason has no convert")
      e.convert?.special?.let { assertTrue(it in specials, "${e.key}: special '$it' is not implemented") }
    }
  }

  @Test fun everyConvertNamesWhatTheToolImplements() {
    for (e in table.entries) {
      val c = e.convert ?: continue
      for (rule in c.args.map { it.rule }.distinct()) {
        assertTrue(rule in ValueRules.NAMES, "${e.key}: convert rule '$rule' is not implemented (known: ${ValueRules.NAMES})")
      }
      assertTrue(
        listOf(c.fn, c.modifier, c.layoutModifier, c.recipe).count { it != null } == 1,
        "${e.key}: convert must name exactly one of fn, modifier, layoutModifier, recipe",
      )
    }
  }
}
