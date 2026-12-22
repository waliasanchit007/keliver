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

import dev.keliver.portal.Bind
import dev.keliver.portal.ComponentEventSpec
import dev.keliver.portal.ComponentRegistry
import dev.keliver.portal.ComponentSlotSpec
import dev.keliver.portal.ComponentSpec
import dev.keliver.portal.EmptyComponentRegistry
import dev.keliver.portal.MapComponentRegistry
import dev.keliver.portal.PropChoice
import dev.keliver.portal.PropKind
import dev.keliver.portal.PropSpec
import dev.keliver.portal.WidgetNode
import dev.keliver.portal.compose.render.CanvasComponent
import dev.keliver.portal.compose.render.ExperimentalRecipeExpansions
import dev.keliver.portal.compose.render.RecipeExpansions
import dev.keliver.portal.deserializeTree
import dev.keliver.portal.document.DocJson
import dev.keliver.portal.document.DocNode
import dev.keliver.portal.isColorParamName
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * C3: the editor's project-scoped component registry, parsed from `/components`.
 * Shared by the palette, property panel, and the preview expander hook (set in
 * Main). Reassigned whenever the project's registry changes (SSE/poll or reload).
 */
internal var editorComponents: ComponentRegistry = EmptyComponentRegistry
  private set

internal fun setEditorComponents(reg: ComponentRegistry) {
  editorComponents = reg
}

/**
 * MS4-30 follow-up: the Compose-shaped components' bodies as the relay read them (`docBody` in `/components`), what the
 * generated canvas expands an instance into. Reassigned with the registry.
 */
internal var editorComponentBodies: Map<String, DocNode.Widget> = emptyMap()
  private set

internal fun setEditorComponentBodies(bodies: Map<String, DocNode.Widget>) {
  editorComponentBodies = bodies
}

/** The `docBody` of each component in a `/components` response (those of Compose-shaped code), by name. */
internal fun parseComponentBodies(json: String, report: (String) -> Unit = { println("component bodies: $it") }): Map<String, DocNode.Widget> {
  val entries = runCatching { Json.parseToJsonElement(json).jsonArray }.getOrElse {
    report("/components is not a JSON array: no component bodies (${it.message?.take(80)})")
    return emptyMap()
  }
  return buildMap {
    for (el in entries) {
      // One malformed entry costs that component its body (it is drawn as a placeholder), not every other component's.
      runCatching {
        val o = el.jsonObject
        val doc = o["docBody"] ?: return@runCatching
        val root = DocJson.decodeFromString(DocNode.serializer(), doc.toString()) as? DocNode.Widget ?: return@runCatching
        put(o.getValue("name").jsonPrimitive.content, root)
      }.onFailure { report("a component's docBody is not read (${it::class.simpleName}: ${it.message?.take(80)}); it is drawn as a placeholder") }
    }
  }
}

/**
 * [name] as the generated canvas draws an app component, or null when it is none. Expandable when the relay sent its
 * body; otherwise the canvas draws a placeholder with the registry's diagnostic (an opaque body, a cycle) or, for a
 * component the relay sent no Compose body for, the plain fact.
 */
internal fun canvasComponentOf(
  name: String,
  registry: ComponentRegistry = editorComponents,
  bodies: Map<String, DocNode.Widget> = editorComponentBodies,
): CanvasComponent? {
  val spec = registry.spec(name) ?: return null
  val events = spec.events.mapTo(HashSet()) { it.name }
  val slots = spec.slots.mapTo(LinkedHashSet()) { it.name }
  // U83: a migration recipe's body is the host's Compose code, which no relay reads: the canvas evaluates it (RecipeExpansions),
  // only when the component IS the known recipe (package, parameter types, fingerprint); an edited one says so in its box.
  val recipe = if (bodies[name] == null) {
    RecipeExpansions.resolve(name, spec.packageName, spec.paramTypes, spec.fingerprint, spec.diagnostic)
  } else {
    null
  }
  return EditorCanvasComponent(
    name = name,
    body = bodies[name],
    params = spec.paramTypes.keys.filterTo(LinkedHashSet()) { it !in events && it !in slots && it != "modifier" },
    events = events,
    defaults = spec.defaults,
    slots = slots,
    reason = (recipe?.reason ?: spec.diagnostic) ?: "its definition is not read from Compose code",
    expand = recipe?.expand,
  )
}

/** A registry component as the generated canvas draws it ([CanvasComponent]; the canvas's published type is the interface). */
private class EditorCanvasComponent(
  override val name: String,
  override val body: DocNode.Widget?,
  override val params: Set<String>,
  override val events: Set<String>,
  override val defaults: Map<String, Any?>,
  override val slots: Set<String>,
  override val reason: String?,
  override val expand: ((Map<String, Any?>) -> DocNode.Widget?)? = null,
) : CanvasComponent

/**
 * Bumped when something the canvas draws with changes outside the screen's tree — the
 * registry's definitions (an instance whose component changed) or a font that arrived — so the
 * canvas is drawn again (RenderNode's input, the screen's tree, did not change).
 */
internal val canvasGeneration = androidx.compose.runtime.mutableIntStateOf(0)

/**
 * F8: the named values a component's [param] takes when its body passes it straight to a widget
 * property that has them — `StyledText(textAlign = align)` → Start, Center, End — also through
 * another component it passes the parameter on to. Empty when the parameter is used otherwise.
 */
internal fun forwardedChoices(
  spec: ComponentSpec,
  param: String,
  registry: ComponentRegistry,
  widgetChoices: (type: String, prop: String) -> List<PropChoice>,
  seen: Set<String> = emptySet(),
): List<PropChoice> {
  if (spec.name in seen) return emptyList()
  fun walk(n: WidgetNode): List<PropChoice>? {
    for ((key, value) in n.props) {
      if (value != Bind(param)) continue
      widgetChoices(n.type, key).takeIf { it.isNotEmpty() }?.let { return it }
      registry.spec(n.type)?.let { inner ->
        forwardedChoices(inner, key, registry, widgetChoices, seen + spec.name).takeIf { it.isNotEmpty() }?.let { return it }
      }
    }
    return n.children.firstNotNullOfOrNull(::walk)
  }
  return spec.body?.let(::walk).orEmpty()
}

internal fun parseComponents(json: String): ComponentRegistry = runCatching {
  val arr = Json.parseToJsonElement(json).jsonArray
  val specs = arr.map { el ->
    val o = el.jsonObject
    val props = o["props"]!!.jsonArray.map { p ->
      val po = p.jsonObject
      val name = po["name"]!!.jsonPrimitive.content
      val kind = PropKind.valueOf(po["kind"]!!.jsonPrimitive.content)
      // E10: a colour-named Int param is a colour (as a current relay already sends it).
      PropSpec(name, if (kind == PropKind.Int && isColorParamName(name)) PropKind.Color else kind, po["label"]!!.jsonPrimitive.content)
    }
    val events = o["events"]!!.jsonArray.map { e ->
      val eo = e.jsonObject
      ComponentEventSpec(
        eo["name"]!!.jsonPrimitive.content,
        eo["paramType"]?.jsonPrimitive?.content,
        required = eo["required"]?.jsonPrimitive?.content?.toBooleanStrictOrNull() ?: true,
      )
    }
    val slots = o["slots"]?.jsonArray?.map { s ->
      val so = s.jsonObject
      ComponentSlotSpec(
        so["name"]!!.jsonPrimitive.content,
        required = so["required"]?.jsonPrimitive?.content?.toBooleanStrictOrNull() ?: true,
      )
    }.orEmpty()
    val defaults = o["defaults"]!!.jsonObject.mapValues { (_, v) -> jsonToAny(v.toString()) }
    val bodyEl = o["body"]
    val body = if (bodyEl == null || bodyEl is JsonNull) null else deserializeTree(bodyEl.toString())
    ComponentSpec(
      name = o["name"]!!.jsonPrimitive.content,
      props = props,
      events = events,
      // K5: needed for acceptsModifier (modifier panel + preview expansion).
      // A relay older than K5 sends none: no component then takes modifiers here.
      paramTypes = o["paramTypes"]?.jsonObject?.mapValues { it.value.jsonPrimitive.content }.orEmpty(),
      slots = slots,
      defaults = defaults,
      body = body,
      transparent = o["transparent"]!!.jsonPrimitive.boolean,
      dependencies = o["dependencies"]!!.jsonArray.map { it.jsonPrimitive.content }.toSet(),
      diagnostic = o["diagnostic"]?.jsonPrimitive?.content,
      packageName = o["package"]?.jsonPrimitive?.content,
      fingerprint = o["fingerprint"]?.jsonPrimitive?.content,
    )
  }
  MapComponentRegistry(specs)
}.getOrDefault(EmptyComponentRegistry)

private fun jsonToAny(raw: String): Any? {
  val el = runCatching { Json.parseToJsonElement(raw) }.getOrNull() ?: return raw
  val prim = runCatching { el.jsonPrimitive }.getOrNull() ?: return raw
  if (prim is JsonNull) return null
  if (prim.isString) return prim.content
  prim.intOrNull?.let { return it }
  prim.doubleOrNull?.let { return it }
  return when (prim.content) {
    "true" -> true
    "false" -> false
    else -> prim.content
  }
}
