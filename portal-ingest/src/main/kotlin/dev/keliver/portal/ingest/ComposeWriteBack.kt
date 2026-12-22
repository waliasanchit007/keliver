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
import dev.keliver.portal.kotlinStringLiteral
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtLambdaArgument
import org.jetbrains.kotlin.psi.KtPsiFactory
import org.jetbrains.kotlin.psi.KtValueArgument
import org.jetbrains.kotlin.psi.psiUtil.collectDescendantsOfType

/**
 * ED0 spike (docs/ED0_SPIKE.md): surgical write-back of a Compose node's arguments and modifier
 * list. Every change is a text splice of the smallest piece that changed — an argument's value
 * expression, one argument added or removed, one modifier element added or removed — so the rest
 * of the call keeps its bytes: names, positions, formatting, comments. A changed value is spelled
 * canonically ([ComposeValues.spell]); an unchanged one is never re-spelled.
 *
 * Not surgical here (the caller reports why): a modifier list that changes by more than one
 * element, removing a positional argument that a later positional argument follows, a template's
 * or a conditional's new value, a slot added or removed, removing an argument with a comment beside
 * it, and an edit that leaves a call with no arguments whose overload is then ambiguous.
 */
internal object ComposeWriteBack {
  /** NF5 B2: set by [WriteBack.attempt] while it merges a screen that takes a kind's nullable route; read by [Speller]. */
  val routeScreen = ThreadLocal<Boolean?>()

  sealed interface Result {
    /** Written in place; [imports] are what the new text names. */
    class Ok(val imports: Set<String>) : Result
    class No(val why: String) : Result
  }

  /**
   * Edits [call] (a node of [entry]) from [parsed]'s arguments and modifiers to [target]'s.
   * [overloads] are [entry]'s and its siblings': a call left with no arguments must still bind to
   * [entry] (`padding(horizontal, vertical)` emptied binds to itself, #2; `padding(start, top, end, bottom)` emptied binds to #2 and is refused).
   */
  fun editArguments(
    call: KtCallExpression,
    entry: ComposeCatalog.Entry,
    parsed: DocNode.Widget,
    target: DocNode.Widget,
    catalog: ComposeCatalog,
    bindingsParam: String?,
    factory: KtPsiFactory,
    overloads: List<ComposeCatalog.Entry> = listOf(entry),
    /** NF5 B2: whether [call] stands in a kind's data branch, when the caller knows (a copy of a call has no place of its own). */
    dataBranch: Boolean? = null,
  ): Result {
    val imports = LinkedHashSet<String>()
    val spell = Speller(bindingsParam, imports)
    spell.dataBranch = dataBranch ?: (spell.nullableRoute && bindingsParam != null && KindSyntax.inDataBranch(call, bindingsParam))
    spell.indexScope = indexNamesAround(call)
    spell.lambdaParams = lambdaParamsAround(call, catalog)
    spell.memberFields = call.containingFile.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtProperty>()
      .filter { it.isMember }.mapNotNull { it.name }.toSet()
    // 1. The modifier list (the modifier argument's expression, in place).
    if (!WriteBack.sameModifiers(parsed.modifiers, target.modifiers)) {
      val arg = binding(call, entry)["modifier"]
      // A call the entry did not bind has no arguments here: adding a `modifier` would be a second one.
      if (arg == null && call.valueArguments.any { it.getArgumentName()?.asName?.asString() == "modifier" }) {
        return Result.No("the call's `modifier` argument is not bound by `${entry.name}`'s signature")
      }
      if (arg == null) {
        val text = spell.chain(target.modifiers, catalog) ?: return Result.No(spell.why!!)
        val r = editList(call, entry, mapOf("modifier" to Change.Add(text)), factory)
        if (r != null) return Result.No(r)
      } else if (target.modifiers.isEmpty() && parsed.props[dev.keliver.portal.COMPONENT_FORWARDS_MODIFIER_PROP] == null) {
        // The last element went: the argument goes too, as the inverse of adding it to a call with none.
        editList(call, entry, mapOf("modifier" to Change.Remove), factory)?.let { return Result.No(it) }
      } else {
        val expr = arg.getArgumentExpression()!!
        val text = editChain(expr, parsed.modifiers, target.modifiers, catalog, spell, factory) ?: return Result.No(spell.why!!)
        if (text != expr.text) expr.replace(factory.createExpression(text))
      }
    }
    // 2. The arguments: values in place, then one pass over the argument list for adds/removes.
    val args = binding(call, entry)
    val changes = LinkedHashMap<String, Change>()
    for (name in (parsed.props.keys + target.props.keys).distinct()) {
      val old = parsed.props[name]
      val new = target.props[name]
      if (old == new) continue
      val p = entry.param(name) ?: return Result.No("`${entry.name}` has no parameter `$name`")
      changes[name] = when {
        // A required argument cannot be left out (unbinding `Text(b.title)` back to nothing): refused here, by name, rather than by
        // the read-back check's "would not read as the document" (MS4-30: the editor's unbind on a required row).
        new == null && p.required ->
          return Result.No("`$name` is a required argument of `${entry.name}`: it cannot be removed or unbound to nothing (give it a value instead)")
        new == null -> Change.Remove
        else -> {
          val text = templateText(args[name]?.getArgumentExpression(), old, new, spell)
            ?: spell.value(p, new) ?: return Result.No(spell.why!!)
          if (old == null) Change.Add(text) else Change.Replace(text)
        }
      }
    }
    // A trailing lambda (an event) is outside the argument list: replaced in place.
    for ((name, c) in changes.entries.toList()) {
      val a = args[name] as? KtLambdaArgument ?: continue
      if (c !is Change.Replace) return Result.No("`$name` is a trailing lambda: it is replaced, not added or removed, in the ED0 spike")
      a.getArgumentExpression()!!.replace(factory.createExpression(c.text))
      changes.remove(name)
    }
    if (changes.isNotEmpty()) editList(call, entry, changes, factory)?.let { return Result.No(it) }
    if (call.valueArguments.isEmpty() && overloads.size > 1) {
      ComposeSyntax.emptyCallBindsTo(call, overloads, entry)?.let { return Result.No("the edit would leave `${call.text}`: $it") }
    }
    return Result.Ok(imports)
  }

  /**
   * MS4-29e: the Int index names a lazy block declares around [call]: those in scope at it (the enclosing `items(count) { index -> }`,
   * `itemsIndexed` and pager lambdas' parameters, an implicit `it` of a one-parameter form) and those any such block of its file
   * declares. An `items(list)` item is no index: only a count source (digits, `.size`, `.count()`, or a field the file's Bindings
   * does not type as a list: the recognizer's test is the contract's type, not available here) makes its parameter one.
   */
  private fun intFields(c: KtCallExpression): Set<String> = c.containingFile.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtProperty>()
    .filter { it.typeReference?.text?.trim() == "Int" }.mapNotNull { it.name }.toSet()

  /**
   * MS4-29: the parameter names of the PADDING-slot lambdas around [call] (`Scaffold { innerPadding -> }`; `it` for an implicit one),
   * and only those: a lambda of an `items { row -> }` block declares an item, never the slot's value. The recognizer refuses a slot
   * parameter named like a Bindings field or a class property of its file, so a name here is never also a contract field.
   */
  private fun lambdaParamsAround(call: KtCallExpression, catalog: ComposeCatalog): Set<String> {
    val out = HashSet<String>()
    val hidden = HashSet<String>() // a nearer lambda's own parameter (or implicit `it`) hides an outer slot parameter of that name
    var e: org.jetbrains.kotlin.com.intellij.psi.PsiElement? = call.parent
    while (e != null) {
      if (e is org.jetbrains.kotlin.psi.KtLambdaExpression) {
        val names = e.valueParameters.mapNotNull { it.name?.takeIf { n -> n != "_" } }.ifEmpty { if (e.valueParameters.isEmpty()) listOf("it") else emptyList() }
        if (isPaddingSlotLambda(e, catalog)) out += names.filter { it !in hidden }
        hidden += names
      }
      e = e.parent
    }
    return out
  }

  /** Whether [lambda] is the argument of a call's slot whose metadata says it takes the PaddingValues (`slotArg == "padding"`). */
  private fun isPaddingSlotLambda(lambda: org.jetbrains.kotlin.psi.KtLambdaExpression, catalog: ComposeCatalog): Boolean {
    val arg = lambda.parent?.let { if (it is KtLambdaArgument) it else it.parent as? KtValueArgument } ?: return false
    val outer = arg.parent?.let { if (it is KtCallExpression) it else it.parent as? KtCallExpression } ?: return false
    val callee = outer.calleeExpression?.text ?: return false
    return catalog.widgetsNamed(callee).any { entry ->
      binding(outer, entry).any { (name, a) -> a === arg && entry.param(name)?.slotArg == "padding" }
    }
  }

  private fun indexNamesAround(call: KtCallExpression): Pair<Set<String>, Set<String>> {
    fun declared(c: KtCallExpression): Pair<List<String>, Boolean> {
      val callee = c.calleeExpression?.text.orEmpty()
      val lambda = c.lambdaArguments.firstOrNull()?.getLambdaExpression()
        ?: c.valueArguments.lastOrNull()?.getArgumentExpression() as? org.jetbrains.kotlin.psi.KtLambdaExpression
        ?: return emptyList<String>() to false
      val params = lambda.valueParameters.mapNotNull { it.name }.filter { it != "_" }
      return when {
        callee == "itemsIndexed" -> listOfNotNull(lambda.valueParameters.firstOrNull()?.name?.takeIf { it != "_" }) to true
        callee == "items" -> {
          val source = c.valueArguments.firstOrNull()?.getArgumentExpression()?.text.orEmpty()
          val names = params.take(1).ifEmpty { listOf("it") }
          when {
            Regex("^\\d+$").matches(source) || Regex("\\.(size|count\\(\\))$").containsMatchIn(source) -> names to true
            // A field source: a count when the file declares a property of that name as an Int (the contract's own test).
            Regex("^[A-Za-z_][A-Za-z0-9_]*(\\.[A-Za-z_][A-Za-z0-9_]*)?$").matches(source) -> names to intFields(c).contains(source.substringAfterLast('.'))
            else -> emptyList<String>() to false
          }
        }
        callee.endsWith("Pager") || callee.endsWith("Carousel") -> params.take(1).ifEmpty { listOf("it") } to true
        else -> emptyList<String>() to false
      }
    }
    val inScope = HashSet<String>()
    var e: org.jetbrains.kotlin.com.intellij.psi.PsiElement? = call.parent
    while (e != null) {
      if (e is org.jetbrains.kotlin.psi.KtLambdaExpression) {
        val owner = generateSequence(e.parent) { it.parent }.firstOrNull { it is KtCallExpression } as? KtCallExpression
        if (owner != null) inScope += declared(owner).first
      }
      e = e.parent
    }
    val inFile = HashSet<String>()
    call.containingFile.accept(object : org.jetbrains.kotlin.psi.KtTreeVisitorVoid() {
      override fun visitCallExpression(expression: KtCallExpression) {
        declared(expression).let { (names, sure) -> if (sure) inFile += names }
        super.visitCallExpression(expression)
      }
    })
    inFile.remove("it")
    return inScope to inFile
  }

  /**
   * MS4-29e: a String argument that is, or was, a template over a lazy block's index: only the template parts that changed are
   * rewritten (a kept `$index` or `${page + 1}` keeps its bytes), else the template is spelled whole. A part this edit adds is
   * spelled as [Speller.bindText] spells a binding (a bare name where the old source read none: an edit that inserts a new reference is
   * canonical, not surgical). Null when neither value is a template (the caller spells it).
   */
  private fun templateText(oldExpr: KtExpression?, old: PropValue?, new: PropValue, spell: Speller): String? {
    if (old !is PropValue.Template && new !is PropValue.Template) return null
    val newParts = TemplateSyntax.partsOf(new) ?: return null
    val oldParts = TemplateSyntax.partsOf(old)
    // The source of each reference the old template read, so an unchanged or moved reference keeps its spelling.
    val sources = HashMap<PropValue, String>()
    val source = oldExpr as? org.jetbrains.kotlin.psi.KtStringTemplateExpression
    val sourceParts = source?.let(TemplateSyntax::sourceParts)
    if (oldParts != null && sourceParts != null && sourceParts.size == oldParts.size) {
      oldParts.forEachIndexed { i, part -> sourceParts[i].ref?.let { sources.putIfAbsent(part, it.text.trim()) } }
    }
    fun part(v: PropValue): String? = sources[v] ?: when (v) {
      is PropValue.Bind ->
        if (spell.isRouteField(v.field)) spell.no("a template over a field of a kind's route is code: the editor does not write one") else spell.bindText(v.field)
      is PropValue.Arith -> indexArithText(v) { it } // only an index is an arithmetic operand: its bare name
      else -> null
    }
    if (oldExpr != null && oldParts != null) {
      TemplateSyntax.surgical(oldExpr.text, oldParts, newParts, ::part)?.let { return it }
    }
    return TemplateSyntax.canonical(newParts, ::part)
  }

  /** A template's arithmetic part as source: `index + 1`; null for a shape outside Int `+ - * / %` over Int literals and bindings. */
  private fun indexArithText(v: PropValue.Arith, ref: (String) -> String): String? {
    fun core(x: PropValue): Any? = when {
      x is PropValue.Arith -> dev.keliver.portal.ArithOp.fromSymbol(x.op)?.let { dev.keliver.portal.Arith(it, core(x.left), core(x.right)) }
      x is PropValue.Lit && x.tag == "i" -> x.i
      x is PropValue.Bind -> dev.keliver.portal.Bind(x.field)
      else -> null
    }
    return core(v)?.let { dev.keliver.portal.arithKotlin(it, ref) }
  }

  /** One argument's change. */
  private sealed interface Change {
    class Replace(val text: String) : Change
    class Add(val text: String) : Change
    data object Remove : Change
  }

  /** [call]'s arguments by parameter, as the recogniser bound them. */
  fun binding(call: KtCallExpression, entry: ComposeCatalog.Entry): Map<String, KtValueArgument> =
    (ComposeSyntax.bind(call, listOf(entry)) { _, _ -> null } as? ComposeSyntax.Bound.Ok)?.binding?.args.orEmpty()

  /**
   * Applies [changes] to [call]'s parenthesised argument list as text: a replaced value is only its
   * expression's range; an added argument is named and goes last (before a trailing lambda, which
   * is outside the list), on its own line when the list puts each argument on one; a removed
   * argument takes its separator with it. Null = done, else why not.
   */
  private fun editList(call: KtCallExpression, entry: ComposeCatalog.Entry, changes: Map<String, Change>, factory: KtPsiFactory): String? {
    val args = binding(call, entry)
    val list = call.valueArgumentList
    if (list == null) {
      val adds = changes.entries.map { (n, c) -> (c as? Change.Add)?.let { "$n = ${it.text}" } ?: return "`$n` is not in the call" }
      call.addAfter(factory.createCallArguments("(${adds.joinToString(", ")})"), call.typeArgumentList ?: call.calleeExpression!!)
      return null
    }
    val base = list.textRange.startOffset
    val text = StringBuilder(list.text)
    val inList = list.arguments
    // Edits as (start, end, replacement) relative to the list, applied from the end.
    val edits = mutableListOf<Triple<Int, Int, String>>()
    val multiLine = inList.isNotEmpty() && inList.all { startsLine(list.text, it.textRange.startOffset - base) }
    val removed = sortedMapOf<Int, String>()
    for ((name, c) in changes) {
      when (c) {
        is Change.Replace -> {
          val e = args[name]?.getArgumentExpression() ?: return "`$name` is not in the call"
          edits += Triple(e.textRange.startOffset - base, e.textRange.endOffset - base, c.text)
        }
        Change.Remove -> {
          val a = args[name] ?: return "`$name` is not in the call"
          val i = inList.indexOf(a)
          if (a.getArgumentName() == null && inList.drop(i + 1).any { it.getArgumentName() == null && inList.indexOf(it) !in removed }) {
            return "removing the positional `$name` would shift the positional arguments after it"
          }
          removed[i] = name
        }
        is Change.Add -> {}
      }
    }
    // Consecutive removed arguments go as one piece (their separators would otherwise overlap).
    val ranges = inList.map { it.textRange.startOffset - base to it.textRange.endOffset - base }
    for (run in runs(removed.keys.toList())) {
      val r = removal(list.text, ranges, run.first(), run.last(), multiLine)
      // A comment beside an argument would go with it: refused, not guessed where it belongs.
      var around = list.text.substring(r.first, r.second)
      for (k in run) around = around.replaceFirst(inList[k].text, "")
      if ("/*" in around || "//" in around) {
        return "a comment beside ${run.joinToString { "`${removed[it]}`" }} would go with it (not written surgically in the ED0 spike)"
      }
      edits += r
    }
    val adds = changes.entries.filter { it.value is Change.Add }.map { (n, c) -> "$n = ${(c as Change.Add).text}" }
    if (adds.isNotEmpty()) {
      val close = list.text.length - 1 // the `)`
      if (inList.isEmpty()) {
        edits += Triple(1, close, adds.joinToString(", "))
      } else if (multiLine) {
        val indent = lineIndent(list.text, inList.last().textRange.startOffset - base)
        val lastEnd = inList.last().textRange.endOffset - base
        val trailingComma = list.text.substring(lastEnd, close).trimStart().startsWith(",")
        val at = if (trailingComma) list.text.indexOf(',', lastEnd) + 1 else lastEnd
        val body = adds.joinToString("") { "\n$indent$it," }.let { if (trailingComma) it else it.removeSuffix(",") }
        edits += Triple(at, at, if (trailingComma) body else ",$body")
      } else {
        val lastEnd = inList.last().textRange.endOffset - base
        edits += Triple(lastEnd, lastEnd, adds.joinToString("") { ", $it" })
      }
    }
    for ((s, e, r) in edits.sortedByDescending { it.first }) text.replace(s, e, r)
    val newList = factory.createCallArguments(text.toString())
    list.replace(newList)
    // No arguments left before a trailing block: `Column { … }`, not `Column() { … }`.
    call.valueArgumentList?.takeIf { it.arguments.isEmpty() && call.lambdaArguments.isNotEmpty() }?.delete()
    return null
  }

  /** [sorted] indices grouped into runs of consecutive ones. */
  private fun runs(sorted: List<Int>): List<List<Int>> {
    val out = mutableListOf<MutableList<Int>>()
    for (i in sorted) if (out.lastOrNull()?.last() == i - 1) out.last() += i else out += mutableListOf(i)
    return out
  }

  /** The range of arguments [i]..[j] of [ranges] (in the list's [text]) with their separators, for removal. */
  private fun removal(text: String, ranges: List<Pair<Int, Int>>, i: Int, j: Int, multiLine: Boolean): Triple<Int, Int, String> {
    val s = ranges[i].first
    val e = ranges[j].second
    if (i == 0 && j == ranges.lastIndex) return Triple(1, text.length - 1, "") // every argument: `()`
    if (multiLine) {
      val lineStart = text.lastIndexOf('\n', s - 1) + 1
      var end = e
      if (text.substring(end).trimStart(' ').startsWith(",")) end = text.indexOf(',', end) + 1
      val nl = text.indexOf('\n', end)
      if (j == ranges.lastIndex && !text.substring(e).trimStart(' ').startsWith(",")) {
        // The argument before the run loses its comma along with the run's lines.
        val comma = text.indexOf(',', ranges[i - 1].second)
        return Triple(comma, if (nl < 0) end else nl, "")
      }
      return Triple(lineStart, if (nl < 0) end else nl + 1, "")
    }
    return if (i > 0) Triple(ranges[i - 1].second, e, "") else Triple(s, ranges[j + 1].first, "")
  }

  private fun startsLine(text: String, offset: Int): Boolean = text.substring(text.lastIndexOf('\n', offset - 1) + 1, offset).isBlank() && '\n' in text.substring(0, offset)

  private fun lineIndent(text: String, offset: Int): String = text.substring(text.lastIndexOf('\n', offset - 1) + 1, offset)

  // ── The modifier list ───────────────────────────────────────────────────────────────────────

  /**
   * [expr] (a `Modifier.…` chain read as [old]) rewritten to [new]: each element's changed
   * arguments in place; one element removed or inserted as its own `.name(…)` piece. Null with
   * [Speller.why] when the change is not one of those.
   */
  private fun editChain(
    expr: KtExpression,
    old: Map<String, PropValue>,
    new: Map<String, PropValue>,
    catalog: ComposeCatalog,
    spell: Speller,
    factory: KtPsiFactory,
  ): String? {
    // MS4-30: a component's body may start the chain at its own `modifier` parameter (`modifier.padding(8.dp)`).
    val calls = ComposeSyntax.chain(expr) ?: ComposeSyntax.chain(expr, "modifier") ?: return spell.no("the modifier argument is no longer a `Modifier.…` chain")
    val oe = ComposeSyntax.elements(old)
    val ne = ComposeSyntax.elements(new)
    fun kind(head: String) = head.substringAfter(':')
    val base = expr.textRange.startOffset
    val text = StringBuilder(expr.text)
    when {
      oe.map { kind(it.first) } == ne.map { kind(it.first) } -> {
        // The same elements: edit each element's changed arguments, last first (offsets hold).
        for (i in oe.indices.reversed()) {
          if (oe[i].second == ne[i].second) continue
          val entry = catalog.modifier(kind(oe[i].first)) ?: return spell.no("`${kind(oe[i].first)}` is not a generated modifier")
          val call = calls[i]
          // Its siblings: the same name's overloads in the same scope (a scope's members, or the top-level ones).
          val overloads = catalog.modifiersNamed(entry.name).filter { it.scope == entry.scope }
          val edited = editElementCall(call, entry, oe[i].second, ne[i].second, spell, factory, overloads) ?: return null
          text.replace(call.textRange.startOffset - base, call.textRange.endOffset - base, edited)
        }
      }
      oe.size == ne.size + 1 -> {
        // One element removed: its `.name(…)` piece (and the line break before it) goes.
        val i = oe.indices.firstOrNull { k -> oe.filterIndexed { j, _ -> j != k }.map { kind(it.first) to it.second } == ne.map { kind(it.first) to it.second } }
          ?: return spell.no("the modifier list changed by more than removing one element")
        val call = calls[i]
        val dot = call.parent as org.jetbrains.kotlin.psi.KtDotQualifiedExpression
        text.replace(dot.receiverExpression.textRange.endOffset - base, call.textRange.endOffset - base, "")
      }
      oe.size + 1 == ne.size -> {
        // One element inserted: `.name(…)` after the element before it (or after `Modifier`).
        val i = ne.indices.firstOrNull { k -> ne.filterIndexed { j, _ -> j != k }.map { kind(it.first) to it.second } == oe.map { kind(it.first) to it.second } }
          ?: return spell.no("the modifier list changed by more than inserting one element")
        val entry = catalog.modifier(kind(ne[i].first)) ?: return spell.no("`${kind(ne[i].first)}` is not a generated modifier")
        val piece = spell.element(entry, ne[i].second) ?: return null
        val at = if (i == 0) {
          (if (calls.isEmpty()) expr else (calls[0].parent as org.jetbrains.kotlin.psi.KtDotQualifiedExpression).receiverExpression).textRange.endOffset - base
        } else {
          calls[i - 1].textRange.endOffset - base
        }
        // A chain written one element per line gets the new element on a line of its own.
        val next = calls.getOrNull(i)
        val sep = next?.let { n ->
          val dotStart = (n.parent as org.jetbrains.kotlin.psi.KtDotQualifiedExpression).receiverExpression.textRange.endOffset - base
          text.substring(dotStart, n.textRange.startOffset - base).substringBefore('.')
        } ?: calls.lastOrNull()?.let { l ->
          val dotStart = (l.parent as org.jetbrains.kotlin.psi.KtDotQualifiedExpression).receiverExpression.textRange.endOffset - base
          text.substring(dotStart, l.textRange.startOffset - base).substringBefore('.')
        } ?: ""
        text.insert(at, "$sep.$piece")
      }
      else -> return spell.no("the modifier list changed by more than one element (reordering is not written surgically in the ED0 spike)")
    }
    if (spell.why != null) return null
    return text.toString()
  }

  /** One element call's text after its arguments change from [old] to [new]. */
  private fun editElementCall(
    call: KtCallExpression,
    entry: ComposeCatalog.Entry,
    old: Map<String, PropValue>,
    new: Map<String, PropValue>,
    spell: Speller,
    factory: KtPsiFactory,
    overloads: List<ComposeCatalog.Entry>,
  ): String? {
    // Work on a copy: the element is spliced into the chain's text by the caller.
    val copy = factory.createExpression(call.text) as KtCallExpression
    val parsed = DocNode.Widget(dev.keliver.portal.document.Handle(0), entry.type, old)
    val target = DocNode.Widget(dev.keliver.portal.document.Handle(0), entry.type, new)
    return when (val r = editArguments(copy, entry, parsed, target, ComposeCatalog(emptyList(), emptyList()), spell.bindingsParam, factory, overloads, spell.dataBranch)) {
      is Result.Ok -> copy.text.also { spell.imports += r.imports }
      is Result.No -> spell.no(r.why)
    }
  }

  /** Spells values, elements and chains; [why] says what it could not spell. */
  class Speller(val bindingsParam: String?, val imports: MutableSet<String>) {
    var why: String? = null

    /** NF5 B2: the screen takes a kind's nullable route: a bound field has the one spelling of its place. */
    val nullableRoute: Boolean = routeScreen.get() == true

    /** NF5 B2: the node written stands in the route's data branch (`else { HERE }` of `route == null`): see [KindSyntax.inDataBranch]. */
    var dataBranch: Boolean = false

    /**
     * NF5 B4c: the kind names the file written into makes visible, when the caller knows (a NEW node is written there); a
     * `kindref` argument naming another is refused with its reason. Null: not checked (the text is already in its own file).
     */
    var visibleKinds: Set<String>? = null

    /** Whether [field] is a field of a kind's route here (not a slot parameter or an index of a lazy block). */
    fun isRouteField(field: String): Boolean =
      nullableRoute && '.' !in field && field !in lambdaParams && field !in indexScope.first

    fun <T> no(reason: String): T? = null.also { why = reason }

    /** [v] as the argument of [p], or null ([why]). */
    fun value(p: ComposeCatalog.Param, v: PropValue): String? = when (v) {
      is PropValue.Lit -> when (v.tag) {
        "s" -> if (p.kind == HandModifiers.KIND_REF) {
          val name = v.s!!
          if (visibleKinds?.contains(name) == false) {
            return no("`revealsPrepared($name)`: `$name` is neither declared nor imported in this file (add its declaration or import first)")
          }
          name
        } else {
          kotlinStringLiteral(v.s!!)
        }
        "i" -> v.i!!.let { if (it == Int.MAX_VALUE && p.type == "kotlin.Int") "Int.MAX_VALUE" else it.toString() }
        "b" -> v.b!!.toString()
        "d" -> when (p.type) {
          "kotlin.Float" -> floatText(v.d!!) + "f"
          // An app component's Double parameter (MS4-30): written with its decimal point, so it is a Double literal.
          "kotlin.Double" -> v.d!!.toString()
          else -> no("a Double is not a ${p.type}")
        }
        "c" -> try {
          ComposeValues.spell(p.type ?: return no("`${p.name}` has no value type"), v.s!!).also { imports += it.imports }.text
        } catch (e: RuntimeException) {
          no("`${p.name}`: ${e.message}")
        }
        else -> no("a `${v.tag}` literal is not a Compose argument")
      }
      is PropValue.Bind -> when {
        !isRouteField(v.field) -> bindText(v.field)
        // ONE spelling per place (the reader reads no other): in the data branch the smart-cast `route.x`, as the author wrote it.
        dataBranch -> bindText(v.field)
        // Elsewhere the route is `A?`: only a String argument has a shell value the editor can write (`""`).
        p.type == "kotlin.String" -> bindText(v.field)?.let { it.replaceFirst(".", "?.") + " ?: \"\"" }
        else -> no("a field of a kind's route is written only for a String argument (`route?.${v.field} ?: \"\"`); `${p.name}` is not one")
      }
      is PropValue.Action -> {
        val call = "${actionTarget(v.name)}(${v.arg ?: ""})"
        "{ $call }"
      }
      else -> no("a new ${v::class.simpleName} value is not written surgically in the ED0 spike")
    }

    /** MS4-29e: the index names in scope at the call being edited, and those any lazy block of its file declares (see [indexNamesAround]). */
    var indexScope: Pair<Set<String>, Set<String>> = emptySet<String>() to emptySet()

    /** The properties the file declares in a class or interface (its Bindings): a contract field, whatever a lazy block calls its index. */
    var memberFields: Set<String> = emptySet()

    /**
     * MS4-29: the parameter names of the slot lambdas around the call being written (`{ innerPadding -> }`, `it` for an implicit one),
     * so a bound slot parameter is written as its own bare name, not as a field of the Bindings.
     */
    var lambdaParams: Set<String> = emptySet()

    fun bindText(field: String): String? {
      val (inScope, inFile) = indexScope
      if ('.' !in field && field in lambdaParams) return field
      // A bare index name is written as itself; one that is no index here (its block is elsewhere) would not compile,
      // unless the contract also has a field of that name: outside the block that name is the field (`b.index`).
      if (field in inScope) return field
      if ('.' !in field && field in inFile && field !in memberFields) return no("`$field` is an index of another block, which is not in scope here")
      val param = bindingsParam ?: "b"
      return if ('.' in field || param == COMPONENT_PARAMS) field else "$param.$field"
    }

    private fun actionTarget(name: String): String {
      val param = bindingsParam ?: "b"
      return if (param == COMPONENT_PARAMS) name else "$param.$name"
    }

    private fun floatText(d: Double): String = if (d == d.toLong().toDouble()) d.toLong().toString() else d.toFloat().toString()

    /** One modifier element `name(args)`: required arguments by position, the rest named, an event as a trailing lambda. */
    fun element(entry: ComposeCatalog.Entry, args: Map<String, PropValue>): String? {
      if (entry.scope == null) imports += entry.guest
      val positional = mutableListOf<String>()
      val named = mutableListOf<String>()
      var trailing: String? = null
      for (p in entry.params) {
        val v = args[p.name] ?: continue
        val text = value(p, v) ?: return null
        when {
          (p.kind == "event" || p.kind == "block") && p == entry.params.last() -> trailing = text
          p.required && named.isEmpty() -> positional += text
          else -> named += "${p.name} = $text"
        }
      }
      val list = (positional + named).joinToString(", ")
      return entry.name + (if (list.isEmpty() && trailing != null) "" else "($list)") + (trailing?.let { " $it" } ?: "")
    }

    /** A whole chain `Modifier.a(…).b(…)` for a node that had none. */
    fun chain(mods: Map<String, PropValue>, catalog: ComposeCatalog): String? {
      val parts = ComposeSyntax.elements(mods).map { (head, args) ->
        val entry = catalog.modifier(head.substringAfter(':')) ?: return no("`${head.substringAfter(':')}` is not a generated modifier")
        element(entry, args) ?: return null
      }
      imports += "dev.keliver.compose.ui.Modifier"
      return "Modifier" + parts.joinToString("") { ".$it" }
    }
  }
}
