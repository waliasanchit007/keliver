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
import dev.keliver.portal.ComponentEventSpec
import dev.keliver.portal.ComponentRegistry
import dev.keliver.portal.ComponentSlotSpec
import dev.keliver.portal.ComponentSpec
import dev.keliver.portal.EmptyComponentRegistry
import dev.keliver.portal.MapComponentRegistry
import dev.keliver.portal.PropSpec
import dev.keliver.portal.document.DocJson
import dev.keliver.portal.document.DocNode
import dev.keliver.portal.ingest.Recognizer
import dev.keliver.portal.ingest.TokenTable
import dev.keliver.portal.serializeTree
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * C1: per-project component registries (project isolation, thread-safe). Each
 * project holds an immutable [ComponentRegistry] snapshot rebuilt whenever any
 * of its component files changes. Rebuild is a deterministic two-pass parse
 * (pass 1 discovers names; pass 2 resolves nested component calls) plus cycle
 * detection, so the result never depends on file-event ordering.
 */
object Components {
  private val byProject = ConcurrentHashMap<String, ComponentRegistry>()
  private val versions = ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicLong>()

  fun registry(project: String): ComponentRegistry = byProject[project] ?: EmptyComponentRegistry

  /** How many times [project]'s definitions have changed — sent with change events, so editors redraw instances. */
  fun version(project: String): Long = versions[project]?.get() ?: 0L

  /**
   * MS4-30 follow-up: each project's Compose-shaped component bodies as the recognizer read them (the generated canvas
   * draws an instance by expanding this tree; [ComponentSpec.body] is the legacy projection of it and loses Compose
   * values). Only transparent components of Compose-shaped code have one.
   */
  private val docBodiesByProject = ConcurrentHashMap<String, Map<String, DocNode.Widget>>()

  private fun publish(project: String, reg: ComponentRegistry?, docs: Map<String, DocNode.Widget> = emptyMap()) {
    val old = registry(project)
    val next = reg ?: EmptyComponentRegistry
    val oldDocs = docBodiesByProject[project].orEmpty()
    val same = old.names() == next.names() && next.names().all { old.spec(it) == next.spec(it) } && oldDocs == docs
    docBodiesByProject[project] = docs
    if (reg == null) byProject.remove(project) else byProject[project] = reg
    if (!same) versions.getOrPut(project) { java.util.concurrent.atomic.AtomicLong() }.incrementAndGet()
  }

  /**
   * Rebuild [project]'s registry from all .kt files in [dir]. Returns the new
   * registry. [tokens] (K2) lets component bodies reference design tokens.
   */
  fun rebuild(
    project: String,
    dir: File,
    tokens: TokenTable = TokenTable.EMPTY,
    /** K2: a file's identity for token visibility (the relay passes repo-relative paths). */
    fileId: (File) -> String = { it.name },
  ): ComponentRegistry {
    val files = (dir.listFiles { f -> f.name.endsWith(".kt") } ?: emptyArray())
      .sortedBy { it.name } // deterministic order
    if (files.isEmpty()) {
      publish(project, null)
      return EmptyComponentRegistry
    }
    // Pass 1: names only (nested calls may RawCode here — we just need the set).
    val firstPass = files.mapNotNull {
      runCatching { Recognizer.recognizeComponent(fileId(it), it.readText(), tokens = tokens) }.getOrNull()?.spec
    }
    val skeleton = MapComponentRegistry(firstPass)
    // Pass 2: full recognition with all names known → nested calls resolve.
    val specs = LinkedHashMap<String, ComponentSpec>()
    val roots = LinkedHashMap<String, DocNode.Widget>()
    for (f in files) {
      val rc = runCatching { Recognizer.recognizeComponent(fileId(f), f.readText(), skeleton, tokens) }.getOrNull() ?: continue
      specs[rc.spec.name] = rc.spec
      rc.root?.takeIf { rc.spec.transparent && isComposeShaped(it) }?.let { roots[rc.spec.name] = it }
    }
    val withCycles = flagCycles(specs)
    val reg = MapComponentRegistry(withCycles.values)
    publish(project, reg, roots.filterKeys { withCycles[it]?.transparent == true })
    return reg
  }

  /** Mark every component on a dependency cycle opaque with a diagnostic (safety net for preview). */
  private fun flagCycles(specs: Map<String, ComponentSpec>): Map<String, ComponentSpec> {
    val onCycle = mutableSetOf<String>()
    val visiting = mutableSetOf<String>()
    val done = mutableSetOf<String>()
    fun dfs(name: String, stack: List<String>) {
      if (name in done) return
      if (name in visiting) {
        // stack contains the cycle members from the first occurrence of name.
        val start = stack.indexOf(name)
        if (start >= 0) onCycle += stack.subList(start, stack.size)
        onCycle += name
        return
      }
      visiting += name
      specs[name]?.dependencies?.forEach { dfs(it, stack + name) }
      visiting -= name
      done += name
    }
    specs.keys.forEach { dfs(it, emptyList()) }
    if (onCycle.isEmpty()) return specs
    return specs.mapValues { (n, s) ->
      if (n in onCycle) {
        s.copy(
          transparent = false,
          body = null,
          diagnostic = dev.keliver.portal.cycleDiagnostic(n),
        )
      } else {
        s
      }
    }
  }

  /** Deterministic JSON for the /components endpoint (editor + preview consume this). */
  fun toJson(project: String): String {
    val reg = registry(project)
    val specs = reg.names().sorted().mapNotNull { reg.spec(it) }
    val sb = StringBuilder("[")
    specs.forEachIndexed { i, s ->
      if (i > 0) sb.append(",")
      sb.append(specJson(project, s))
    }
    sb.append("]")
    return sb.toString()
  }

  private fun specJson(project: String, s: ComponentSpec): String {
    fun str(x: String) = kotlinx.serialization.json.JsonPrimitive(x).toString() // escapes control chars too
    val props = s.props.joinToString(",") { propJson(it) }
    val events = s.events.joinToString(",") { eventJson(it) }
    val slots = s.slots.joinToString(",") { slotJson(it) }
    val defaults = s.defaults.entries.joinToString(",") { (k, v) -> "${str(k)}:${defaultJson(v)}" }
    val deps = s.dependencies.sorted().joinToString(",") { str(it) }
    // K5: the editor needs the parameter types too — without them every
    // component looked like it had no `modifier: Modifier` parameter there.
    val paramTypes = s.paramTypes.entries.joinToString(",") { (k, v) -> "${str(k)}:${str(v)}" }
    val body = s.body?.let { serializeTree(it) } ?: "null"
    val docBody = docBodiesByProject[project]?.get(s.name)?.let { DocJson.encodeToString(DocNode.serializer(), it) }
    return "{" +
      "\"name\":${str(s.name)}," +
      "\"props\":[$props]," +
      "\"events\":[$events]," +
      "\"slots\":[$slots]," +
      "\"defaults\":{$defaults}," +
      "\"paramTypes\":{$paramTypes}," +
      "\"transparent\":${s.transparent}," +
      "\"dependencies\":[$deps]," +
      (s.diagnostic?.let { "\"diagnostic\":${str(it)}," } ?: "") +
      // U83: which definition this is (the editor draws a known migration recipe only for its own package and fingerprint).
      (s.packageName?.let { "\"package\":${str(it)}," } ?: "") +
      (s.fingerprint?.let { "\"fingerprint\":${str(it)}," } ?: "") +
      (docBody?.let { "\"docBody\":$it," } ?: "") +
      "\"body\":$body" +
      "}"
  }

  /** A tree with a Compose node (`<guest fq>#<tag>`): the generated canvas draws it. */
  private fun isComposeShaped(n: DocNode): Boolean = n is DocNode.Widget && ('#' in n.type || n.children.any(::isComposeShaped))

  private fun propJson(p: PropSpec): String =
    "{\"name\":\"${p.name}\",\"kind\":\"${p.kind.name}\",\"label\":\"${p.label}\"}"

  private fun eventJson(e: ComponentEventSpec): String =
    "{\"name\":\"${e.name}\",\"required\":${e.required}" + (e.paramType?.let { ",\"paramType\":\"$it\"" } ?: "") + "}"

  private fun slotJson(s: ComponentSlotSpec): String =
    "{\"name\":\"${s.name}\",\"required\":${s.required}}"

  private fun defaultJson(v: Any?): String = when (v) {
    null -> "null"
    is String -> kotlinx.serialization.json.JsonPrimitive(v).toString()
    is Boolean, is Int, is Double -> v.toString()
    else -> kotlinx.serialization.json.JsonPrimitive(v.toString()).toString() // e.g. a list default
  }
}
