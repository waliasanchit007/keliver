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

/**
 * KNOWN_BUGS U67's open half: a wire field an existing entry gains later is one an older bundle never sends. A newer
 * host that admits that bundle must still be able to build the modifier or the widget, so the field needs a default:
 *
 *  - a modifier is a data class read with `decodeFromJsonElement`: a property without `= default` throws
 *    `MissingFieldException` when the bundle omits it ([modifierProps] says which have one);
 *  - a widget property that was never set stays `null` in the host's renderer, which then takes Compose's default
 *    (a Compose default exists, or the wire type is nullable): a Compose parameter that is required AND not nullable
 *    has nothing to fall back on.
 *
 * [newWireFieldsWithoutDefault] is the generator's check (it runs after the plan, before the lock is written);
 * [wireFieldsWithoutDefaultSince] lists the fields a lock already has, for the record (they are accepted: their
 * level shipped, or the freeze reset covers it).
 */
fun newWireFieldsWithoutDefault(old: Lock, plans: List<Plan>): List<String> =
  defaultlessFields(plans, old.widgets, old.modifiers) { entry, name -> entry.wire != null && name !in entry.wire }
    .map { "$it: a new wire field of an existing entry has no default, so an older bundle (which never sends it) breaks a newer host; give it a Compose default or keep it off the wire (a new overload is a new key)" }

/**
 * The 9 modifier fields that joined the wire after their entry's level with no default, by name: the `animateItem` modifiers'
 * `fadeInSpec`, `placementSpec` and `fadeOutSpec` (MS4-20c, core level 31). They are harmless because F1's channel reset leaves
 * no bundle below core level 31 (design §45.1), not because a lock reset covers them. The check names them so that any other
 * late field, whenever it was recorded, is refused (a hand edit of the lock's `wire` map does not get past it).
 */
val ACCEPTED_LATE_FIELDS: List<String> = listOf("GenLazyItemScopeAnimateItem1", "GenLazyGridItemScopeAnimateItem1", "GenLazyStaggeredGridItemScopeAnimateItem1")
  .flatMap { entry -> listOf("fadeInSpec", "placementSpec", "fadeOutSpec").map { "($entry) field $it" } }

/** The fields of [lock]'s entries that joined the wire after the entry's own level, and have no default. */
fun wireFieldsWithoutDefaultSince(lock: Lock, plans: List<Plan>): List<String> =
  defaultlessFields(plans, lock.widgets, lock.modifiers) { entry, name -> (entry.wire?.get(name) ?: entry.since) > entry.since }

private fun defaultlessFields(
  plans: List<Plan>,
  widgets: Map<String, LockEntry>,
  modifiers: Map<String, LockEntry>,
  isNew: (LockEntry, String) -> Boolean,
): List<String> = buildList {
  for (p in plans.filterIsInstance<Plan.Generated>()) {
    if (p.hidden) continue
    val isWidget = p.decl.kind == DeclKind.WIDGET
    val entry = (if (isWidget) widgets else modifiers)[p.decl.key] ?: continue
    val props = if (isWidget) emptyList() else modifierProps(p)
    val wire = wireNames(p.params)
    for (c in p.params) {
      val n = c.param.name
      if (n !in wire || !isNew(entry, n)) continue
      val missing = if (isWidget) {
        widgetFieldHasNoFallback(c)
      } else {
        props.any { (name, _, default) -> (name == n || name == "${n}IsDefault") && default == null }
      }
      if (missing) add("${if (isWidget) "widget" else "modifier"} ${p.decl.key} (${entry.name}) field $n")
    }
  }
}

/** A modifier's schema properties: value parameters (a case-2 one also gets `…IsDefault`), and an event's handle. */
internal fun modifierProps(m: Plan.Generated): List<Triple<String, String, String?>> = buildList {
  for (c in m.params) {
    val p = c.param
    when (c.kind) {
      ParamKind.VALUE -> {
        // Design §46: a `String?` or `Role?` whose Compose default is `null` crosses as a non-null value and `…IsDefault` (true: Compose's null):
        // Redwood's modifier serializers cannot take a nullable property. An older bundle omits both: the flag's `= true` is the null.
        if (TypeMap.modifierNullableNull(m.decl, p)) {
          add(Triple(p.name, TypeMap.wireType(p.type, false), TypeMap.nullableModifierDefault(p.type)))
          add(Triple("${p.name}IsDefault", "kotlin.Boolean", "true"))
          continue
        }
        // A `true`/`false` literal, or `null` of a nullable parameter whose Compose default is `null` (an older bundle's omission is then `null`, as Compose has it).
        val literal = when {
          c.defaultCase != DefaultCase.LITERAL -> null
          p.defaultText in setOf("true", "false") -> p.defaultText
          p.type.nullable && p.defaultText == "null" -> "null"
          else -> null
        }
        // Design §46: an `indication` an older bundle does not send is Compose's `null` (no ripple), "" on the wire.
        add(Triple(p.name, TypeMap.wireType(p.type, literal == "null"), if (p.type.fq == TypeMap.INDICATION) "\"\"" else literal))
        if (c.defaultCase == DefaultCase.EXPRESSION) add(Triple("${p.name}IsDefault", "kotlin.Boolean", null))
      }
      ParamKind.EVENT -> if (p.type.nullable && m.params.count { it.kind == ParamKind.EVENT } > 1) {
        // Design §46: an optional event (`combinedClickable`'s `onLongClick`): a handle, and a flag that says there is none (an older bundle sends neither).
        add(Triple(p.name, "kotlin.Int", "0"))
        add(Triple("${p.name}IsDefault", "kotlin.Boolean", "true"))
      } else {
        add(Triple(p.name, "kotlin.Int", null))
      }
      else -> {}
    }
  }
}

/** A widget's renderer reads a property that was never set as null; a VALUE with no Compose default and a non-null wire type cannot. */
private fun widgetFieldHasNoFallback(c: Classified): Boolean {
  if (c.kind != ParamKind.VALUE) return false
  val t = c.param.type
  if (t.fq in TypeMap.actionBinding || TypeMap.perFrameOf(t) != null || t.fq in TypeMap.remoteState) return false
  return !t.nullable && c.defaultCase == DefaultCase.NONE && !c.explicitNull
}
