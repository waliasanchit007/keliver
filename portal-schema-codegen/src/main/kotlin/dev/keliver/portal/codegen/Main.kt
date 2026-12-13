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
package dev.keliver.portal.codegen

import dev.keliver.tooling.schema.FqType
import dev.keliver.tooling.schema.ProtocolSchemaSet
import dev.keliver.tooling.schema.parseProtocolSchema
import java.io.File
import kotlin.system.exitProcess

internal class Args(argv: Array<String>) {
  private val map = argv.toList().chunked(2).filter { it.size == 2 }.associate { it[0] to it[1] }
  val check: Boolean = argv.contains("--check")
  val materialSources = File(map.getValue("--material-sources"))
  val layoutSources = File(map.getValue("--layout-sources"))
  val classpath: List<File> = map.getValue("--classpath").split(File.pathSeparator).map(::File)
  /** MS4-53: portal-legacy-catalog's commonMain (portal-core holds no generated file). */
  val outLegacyCatalog = File(map.getValue("--out-legacy-catalog"))
  val outRender = File(map.getValue("--out-render"))
}

internal fun parseSchemas(args: Args): Pair<ProtocolSchemaSet, ProtocolSchemaSet> {
  val javaHome = File(System.getProperty("java.home"))
  val material = parseProtocolSchema(
    javaHome,
    listOf(args.materialSources),
    args.classpath,
    FqType(listOf("dev.keliver.material", "KeliverMaterial")),
  )
  val layout = parseProtocolSchema(
    javaHome,
    listOf(args.layoutSources),
    args.classpath,
    FqType(listOf("dev.keliver.layout", "RedwoodLayout")),
  )
  return material to layout
}

fun main(argv: Array<String>) {
  val args = Args(argv)
  // E8: KDoc-listed codes ("0 start, 1 center") — read before the FIR parse, which drops KDoc.
  val materialDocs = readPropDocs(args.materialSources)
  val layoutDocs = readPropDocs(args.layoutSources)
  val (material, layout) = parseSchemas(args)
  // E8: the layout enums' names, from the value classes on the schema classpath.
  val enums = layoutEnumChoices(Thread.currentThread().contextClassLoader)

  // simple name -> plan; layout wins collisions (matches existing tree semantics).
  val plans = mutableMapOf<String, WidgetPlan>()
  for (w in material.schema.widgets) {
    plans[w.type.names.last()] = planWidget("dev.keliver.material.compose", "Material", w).withChoices(materialDocs, enums)
  }
  for (w in layout.schema.widgets) {
    val name = w.type.names.last()
    if (name in plans) println("collision: '$name' defined in material too — layout wins")
    plans[name] = planWidget("dev.keliver.layout.compose", "Layout", w).withChoices(layoutDocs, enums)
  }
  val includes = plans.values.filterIsInstance<WidgetPlan.Include>()
  val excluded = plans.values.filterIsInstance<WidgetPlan.Exclude>()

  // Material's modifiers are top-level extensions; layout's are SCOPED (members
  // of RowScope/ColumnScope/BoxScope) and carry their scopes. A scoped name that
  // collides with an unscoped one (layout Size vs material Size) is renamed.
  val mods = disambiguateModifiers(
    (
      material.schema.modifiers.map { Triple(it, "dev.keliver.material.compose", materialDocs) } +
        layout.schema.modifiers.map { Triple(it, "dev.keliver.layout.compose", layoutDocs) }
      ).mapNotNull { (m, pkg, docs) -> planModifier(pkg, m)?.withChoices(m.type.names.last(), docs, enums) },
  )

  // P3-11: portal-INTERNAL modifiers render in the preview (RenderNode) but are
  // invisible to users — not in the palette/prop-panel (catalog) and never
  // written to files (exporter). SelectionTag maps canvas geometry -> handles.
  val internalMods = setOf("SelectionTag")
  val userMods = mods.filterNot { it.name in internalMods }

  val outputs = mapOf(
    File(args.outLegacyCatalog, "dev/keliver/portal/GeneratedCatalog.kt") to emitCatalog(includes, userMods),
    File(args.outLegacyCatalog, "dev/keliver/portal/GeneratedExporter.kt") to emitExporter(includes, userMods),
    File(args.outRender, "dev/keliver/portal/render/GeneratedRenderNode.kt") to emitRenderNode(includes, mods),
  )

  println("included=${includes.size} excluded=${excluded.size} modifiers=${mods.size}")
  excluded.sortedBy { it.name }.forEach { println("  excluded ${it.name}: ${it.reason}") }
  includes.filter { it.skippedProps.isNotEmpty() }.sortedBy { it.name }.forEach {
    println("  ${it.name}: skipped props ${it.skippedProps}")
  }

  if (args.check) {
    val stale = outputs.filter { (f, content) -> !f.exists() || f.readText() != content }
    if (stale.isNotEmpty()) {
      stale.keys.forEach { println("STALE: $it") }
      println("Run ./gradlew :portal-schema-codegen:generatePortalCode and commit the result.")
      exitProcess(1)
    }
    println("generated portal code is up to date")
  } else {
    outputs.forEach { (f, content) ->
      f.parentFile.mkdirs()
      f.writeText(content)
      println("wrote $f")
    }
  }
}
