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

import dev.keliver.portal.document.DocNode
import dev.keliver.portal.document.PropValue

/** The generated `LazyColumn` / `LazyRow` (a widget type `…foundation.lazy.LazyColumn#<tag>`): the only parents of `lazy:*` blocks. */
internal fun isLazyListType(type: String?): Boolean =
  type?.substringBefore('/')?.substringBefore('#')
    ?.let { it.endsWith(".foundation.lazy.LazyColumn") || it.endsWith(".foundation.lazy.LazyRow") || isLazyGridName(it) || isPagerName(it) } == true

private fun isPagerName(name: String): Boolean = name.endsWith(".foundation.pager.HorizontalPager") || name.endsWith(".foundation.pager.VerticalPager")

/** MS4-29d: the generated `HorizontalPager` / `VerticalPager`, whose one content lambda is a `lazy:page` node. */
internal fun isPagerType(type: String?): Boolean = type?.substringBefore('/')?.substringBefore('#')?.let(::isPagerName) == true

private fun isLazyGridName(name: String): Boolean =
  name.endsWith(".foundation.lazy.grid.LazyVerticalGrid") || name.endsWith(".foundation.lazy.grid.LazyHorizontalGrid")

/** MS4-29d: the generated `LazyVerticalGrid` / `LazyHorizontalGrid`, whose item blocks are in `LazyGridItemScope`. */
internal fun isLazyGridType(type: String?): Boolean = type?.substringBefore('/')?.substringBefore('#')?.let(::isLazyGridName) == true

/**
 * MS4-29c: where a document may put lazy-list nodes, checked before write-back writes anything. A `lazy:*` block belongs directly in a
 * LazyColumn/LazyRow and that holds blocks (or code) only; an item variable (`m` of `items { m -> }`) and a `LazyItemScope` modifier
 * stay inside their item block. Each refusal says what is wrong; the editor's move refuses the same cases (`UiDocument`).
 */
internal object LazyPlacement {
  fun misfit(root: DocNode): String? {
    // The names some items block declares: a read of one outside it is the failure (other `x.y` binds are not this check's).
    val declared = HashSet<String>()
    fun collect(n: DocNode) {
      if (n !is DocNode.Widget) return
      if (n.type == "lazy:items" || n.type == "lazy:itemsIndexed" || n.type == "lazy:page") (n.props["item"] as? PropValue.Lit)?.s?.let { declared += it }
      n.children.forEach(::collect)
    }
    collect(root)
    return walk(root, parentIsLazyList = false, inItem = false, vars = emptySet(), declared = declared)
  }

  private fun walk(n: DocNode, parentIsLazyList: Boolean, inItem: Boolean, vars: Set<String>, declared: Set<String>): String? {
    if (n !is DocNode.Widget) return null
    val lazy = n.type.startsWith("lazy:")
    if (lazy && !parentIsLazyList) return "a `${n.type.removePrefix("lazy:")}` block is outside a LazyColumn/LazyRow's content: it cannot be written there"
    if (parentIsLazyList && !lazy) return "a LazyColumn/LazyRow holds `item { }`, `items(..) { }` and `itemsIndexed(..) { }` blocks only (${n.type} is not one)"
    if (!inItem && n.modifiers.keys.any(::isItemScoped)) {
      return "${n.type} uses a LazyItemScope modifier (fillParentMaxWidth, animateItem) outside an item block"
    }
    fun outside(field: String): String? = field.substringBefore('.', "").takeIf { it in declared && it !in vars }
    fun reads(x: PropValue): String? = when (x) {
      is PropValue.Bind -> outside(x.field)
      is PropValue.Template -> x.parts.firstNotNullOfOrNull(::reads)
      is PropValue.Conditional -> outside(x.field) ?: x.whenTrue?.let(::reads) ?: x.whenFalse?.let(::reads)
      else -> null
    }
    (n.props.values + n.modifiers.values).firstNotNullOfOrNull(::reads)?.let { return "${n.type} reads `$it`, the item of an items block, outside it" }
    // A forEach's item is in scope in its body as an items block's is in its block (the implicit `it` of both included).
    val inner = if (n.type == "lazy:items" || n.type == "lazy:itemsIndexed" || n.type == "lazy:page" || n.type == "Repeat") {
      vars + ((n.props["item"] as? PropValue.Lit)?.s ?: "it")
    } else {
      vars
    }
    val childrenAreBlocks = isLazyListType(n.type)
    return n.children.firstNotNullOfOrNull { c ->
      // A RawCode child of a lazy list is the author's code, kept as written.
      walk(c, childrenAreBlocks, inItem || lazy, inner, declared)
    }
  }

  /** Whether a modifier-map key (`3:fillParentMaxWidth#41`, `3:…#41.arg`) is a generated modifier of `LazyItemScope`. */
  private fun isItemScoped(key: String): Boolean {
    if (!ComposeSyntax.isElementKey(key)) return false
    return ComposeIngest.catalog().modifier(key.substringAfter(':').substringBefore('.'))?.scope.let { it == LAZY_ITEM_SCOPE || it == LAZY_GRID_ITEM_SCOPE }
  }
}
