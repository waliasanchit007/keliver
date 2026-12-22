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
import dev.keliver.portal.document.UiDocument
import dev.keliver.portal.document.condition
import org.jetbrains.kotlin.psi.KtBlockExpression
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtDestructuringDeclaration
import org.jetbrains.kotlin.psi.KtDotQualifiedExpression
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtIfExpression
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtPsiFactory

/**
 * Surgical write-back (design §4, spike S2): apply a target document onto the
 * CURRENT file text by editing only the PSI that actually changed — prop and
 * modifier edits replace just the call's argument list, child inserts/deletes
 * touch just those statements, a moved node is cut and placed with its exact
 * source text. Comments, formatting, and RawCode elsewhere survive
 * byte-exact. [attempt] says why when the change isn't safely surgical; the
 * merged text is returned only when it reads back as [target] (the safety
 * net — [sameTree]): a surgical result is written only once it is checked.
 */
object WriteBack {
  /** What [attempt] made of a change. */
  sealed interface Outcome {
    /** The file with the change made in place — checked: it reads back as the target. */
    data class Merged(val text: String) : Outcome

    /** Not written surgically, and why (for the write-back status the editor shows). */
    data class NotSurgical(val reason: String) : Outcome
  }

  /** [attempt]'s text, or null when the change is not surgical. */
  fun merge(
    fileText: String,
    target: UiDocument,
    components: dev.keliver.portal.ComponentRegistry = dev.keliver.portal.EmptyComponentRegistry,
    tokens: TokenTable = TokenTable.EMPTY,
    fileName: String = "Screen.kt",
    base: UiDocument? = null,
    asComponent: Boolean = false,
  ): String? = (attempt(fileText, target, components, tokens, fileName, base, asComponent) as? Outcome.Merged)?.text

  fun attempt(
    fileText: String,
    target: UiDocument,
    components: dev.keliver.portal.ComponentRegistry = dev.keliver.portal.EmptyComponentRegistry,
    /** K2: the app's design tokens — the SAME table the document was ingested with. */
    tokens: TokenTable = TokenTable.EMPTY,
    /** The file's name as the token table knows it (a private top-level constant is file-scoped). */
    fileName: String = "Screen.kt",
    /**
     * The document the file was last written from (or ingested as), with the
     * handles [target] shares. When its tree is the file's, every node pairs
     * with its statement only by identity (the same handle): an edit, an
     * insert beside a same-type sibling, a delete and a move are each what
     * they are. A base that is not the file's tree is not merged onto (the
     * file changed since it was read). Null = position and shape decide, and
     * a reorder is not surgical — for callers that know the file; the relay
     * never merges without a base ([ScreenWriter.plan] re-reads the file).
     */
    base: UiDocument? = null,
    /** E14: [fileText]'s component is the document (its parameters read by bare name), not a screen. */
    asComponent: Boolean = false,
  ): Outcome {
    fun no(reason: String) = Outcome.NotSurgical(reason)
    val rec = Recognizer.recognize(fileName, fileText, components, tokens, asComponent)
      ?: return no("the file has no @Composable ${if (asComponent) "component" else "screen"} function the editor can read")
    val file = rec.file ?: return no("the file could not be parsed")
    val factory = PsiEnv.factory
    // The text before the splices edit the PSI in place (file.text is the edited text after them).
    val parsedText = file.text

    // P2b-a: contract drift no longer forces a full regen — ContractWriteBack
    // maintains the Bindings interface as a separate pass after every write.

    val targetRoot = target.root as? DocNode.Widget ?: return no("the document's root is not a widget")
    // MS4-29c: lazy-list structure and scope are checked on the whole document before anything is written (the file stays untouched).
    LazyPlacement.misfit(targetRoot)?.let { return no(it) }
    if (rec.bindingsParam == null && needsBindings(targetRoot)) {
      return no(
        "`${rec.screenName}` takes no bindings parameter, which a bound value, action, condition or list needs " +
          "(add `b: ${rec.screenName}Bindings` to it, and that interface, in code first)",
      )
    }
    val written = LinkedHashSet<String>()
    // A base that is not the file's tree: the file changed since it was read —
    // pairing by position could delete what only the file holds (B1).
    val ids = base?.let { identitiesOf(rec.root, it.root) ?: return no("the file changed since the base document was read") }
    needed.set(written)
    lookup.set(rec.tokenLookup)
    conds.set(rec.condParser)
    bindings.set(rec.bindingsParam)
    ComposeWriteBack.routeScreen.set(rec.nullableRoute)
    why.set(null)
    moves.set(ids?.let { MoveContext(rec, fileName, it, targetRoot) })
    try {
      // Mutable: a replaced statement's handle is re-pointed at its replacement,
      // so a later insert anchored on it never lands relative to dead PSI.
      val ok = try {
        mergeWidget(rec.root, targetRoot, rec.psiByHandle.toMutableMap(), factory, components, parentType = null)
      } catch (e: Exception) {
        bail("the edit could not be spliced into the file (${e.javaClass.simpleName}: ${e.message?.lineSequence()?.firstOrNull()})")
      } catch (e: AssertionError) {
        bail("the edit could not be spliced into the file (${e.message?.lineSequence()?.firstOrNull()})")
      }
      if (!ok) return no(why.get() ?: "the change is not a surgical edit")
    } finally {
      needed.remove()
      lookup.remove()
      conds.remove()
      bindings.remove()
      ComposeWriteBack.routeScreen.remove()
      why.remove()
      moves.remove()
    }
    // K1: text write-back added may name symbols the file never imported
    // (`Margin(all = 6.dp)` → dp, `.width(Dp(…))` → Dp, a new widget call).
    // Each splice reports its imports STRUCTURALLY (exporter / grammar).
    val out = pruneImports(parsedText, ensureImports(file.text, written)).let { afterSpliceForTest.get()?.invoke(it) ?: it }
    // Safety net (K3 review): the surgical text is written only when it reads
    // back as the target — one more parse per write.
    val back = runCatching { Recognizer.recognize(fileName, out, components, tokens, asComponent) }.getOrNull()
      ?: return no("the edited file would no longer read as a screen")
    // NF5 B2: a kind declaration is the author's, whole: an edit that lost, reordered or rewrote one is refused.
    KindSyntax.guard(rec.kinds, back.kinds)?.let { return no(it) }
    if (!sameTree(back.root, targetRoot)) {
      val diff = firstDifference(back.root, targetRoot) ?: "it reads back differently"
      println("write-back: surgical merge of $fileName does not read back as the document: $diff")
      return no("the edited file would not read back as the document: $diff")
    }
    // The parse was of the LF text: a CRLF file is written back CRLF.
    val restored = LineEndings.restore(fileText, out)
      ?: return no("the file mixes CRLF and LF line endings and the edit touches a CRLF line")
    return Outcome.Merged(restored)
  }

  /** Whether [n] reads a screen field or calls a screen action (through the bindings parameter). */
  private fun needsBindings(n: DocNode): Boolean {
    if (n !is DocNode.Widget) return false
    fun screenField(f: String?) = f != null && '.' !in f
    fun value(v: PropValue?): Boolean = when (v) {
      is PropValue.Bind -> screenField(v.field)
      is PropValue.Action -> true
      is PropValue.Conditional -> v.docFields().any(::screenField) || value(v.whenTrue) || value(v.whenFalse)
      is PropValue.Template -> v.parts.any(::value) // K4: a template's / a list's references
      is PropValue.ListOf -> v.items.any(::value)
      is PropValue.Arith, is PropValue.IntDp -> dev.keliver.portal.document.arithOperandsOf(v).any(::value) // K7: an operand
      else -> false
    }
    val own = when (n.type) {
      "Condition" -> n.condition()?.terms?.any { screenField(it.field) } ?: screenField((n.props["field"] as? PropValue.Lit)?.s)
      "Repeat" -> true
      else -> n.props.values.any(::value) || n.modifiers.values.any(::value)
    }
    return own || n.children.any(::needsBindings)
  }

  /** Why the current merge is not surgical (the first reason recorded); per thread, per merge. */
  private val why = ThreadLocal<String?>()

  /** Records [reason] (the first one wins) and answers false: not surgical. */
  private fun bail(reason: String): Boolean {
    if (why.get() == null) why.set(reason)
    return false
  }

  /**
   * Where [a] (what the file would read as) and [b] (the document) first
   * differ, in words — null when they do not.
   */
  internal fun firstDifference(a: DocNode, b: DocNode, path: String = ""): String? {
    fun name(n: DocNode) = when (n) {
      is DocNode.RawCode -> "code `${n.text.trim().replace(Regex("\\s+"), " ").let { if (it.length > 60) it.take(57) + "…" else it }}`"
      is DocNode.Widget -> n.type
    }
    val here = if (path.isEmpty()) name(b) else "$path › ${name(b)}"
    if (a is DocNode.RawCode && b is DocNode.RawCode && !sameTree(a, b) && name(a) == name(b)) {
      // Only whitespace differs: say so, and show it (the names collapse it).
      val x = a.text.trim()
      val y = b.text.trim()
      val at = x.zip(y).indexOfFirst { (p, q) -> p != q }.let { if (it < 0) minOf(x.length, y.length) else it }
      fun snip(t: String) = t.substring(maxOf(0, at - 20)).take(60).replace("\n", "\\n").replace("\t", "\\t")
      return "$here would read back with different whitespace: `${snip(x)}` instead of `${snip(y)}`"
    }
    if (a is DocNode.RawCode || b is DocNode.RawCode || (a as DocNode.Widget).type != (b as DocNode.Widget).type) {
      return if (sameTree(a, b)) null else "$here would read as ${name(a)}"
    }
    if (if (a.type == "Condition") condKey(a) != condKey(b) else a.props != b.props) return "$here: its properties would read differently"
    if (!sameModifiers(a.modifiers, b.modifiers)) return "$here: its modifiers would read differently"
    if (a.explicitId != b.explicitId) return "$here: its id would read differently"
    if (a.children.size != b.children.size) return "$here would have ${a.children.size} children, not ${b.children.size}"
    return a.children.indices.firstNotNullOfOrNull { firstDifference(a.children[it], b.children[it], here) }
  }

  /** Test seam: rewrites a merge's text before it is checked (forces a divergence). Per thread. */
  internal val afterSpliceForTest = ThreadLocal<((String) -> String)?>()

  /**
   * The same document tree, handles aside: widget type, props, modifiers,
   * explicit id and children, in order; RawCode by its text ([sameCode]:
   * trimmed — the recognizer keeps a statement's text without surrounding
   * whitespace — and code-line indentation aside). A
   * Condition's props compare as its condition ([condKey]: an absent `test`
   * is the Boolean one, an absent `negate` is false). Modifiers compare in
   * ORDER too ([sameModifiers]) — `background().padding()` is not
   * `padding().background()`.
   */
  /** The same document ([sameTree], handles aside) with the same contract. */
  fun sameDocument(a: UiDocument, b: UiDocument): Boolean = sameTree(a.root, b.root) && a.contract == b.contract

  internal fun sameTree(a: DocNode, b: DocNode): Boolean = when {
    a is DocNode.RawCode && b is DocNode.RawCode -> sameCode(a.text, b.text)
    a is DocNode.Widget && b is DocNode.Widget ->
      a.type == b.type &&
        (if (a.type == "Condition") condKey(a) == condKey(b) else a.props == b.props) &&
        sameModifiers(a.modifiers, b.modifiers) &&
        a.explicitId == b.explicitId &&
        a.children.size == b.children.size &&
        a.children.indices.all { sameTree(a.children[it], b.children[it]) }
    else -> false
  }

  /**
   * The same code statement: the same text (trimmed), or — S3 — the same
   * lines with only the indentation of code lines different (a multi-line
   * statement moved to another depth is re-indented). A line that starts
   * inside a string literal keeps its leading whitespace: that is content.
   */
  internal fun sameCode(a: String, b: String): Boolean {
    val x = a.trim()
    val y = b.trim()
    if (x == y) return true
    if ('\n' !in x || '\n' !in y || x.count { it == '\n' } != y.count { it == '\n' }) return false
    return codeLines(x) == codeLines(y)
  }

  /** [text]'s lines, code lines without their leading whitespace (lines starting in a string kept whole). */
  private fun codeLines(text: String): List<String> {
    val prefix = "fun __keliverCode() {\n"
    val file = PsiEnv.parse("Code.kt", prefix + text + "\n}")
    val strings = org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil
      .collectElementsOfType(file, org.jetbrains.kotlin.psi.KtStringTemplateExpression::class.java)
      .map { it.textRange.shiftLeft(prefix.length) }
    var offset = 0
    return text.split('\n').map { line ->
      val inString = strings.any { offset > it.startOffset && offset < it.endOffset }
      offset += line.length + 1
      if (inString) line else line.trimStart()
    }
  }

  /**
   * The same modifiers in the same chain order: equal values, and the same
   * modifier NAMES in first-occurrence order (what the exporter and the
   * recognizer write and read). The order of one modifier's own keys
   * (`Border.widthDp`, `Border.colorArgb`) is not chain order and is ignored.
   */
  internal fun sameModifiers(a: Map<String, PropValue>, b: Map<String, PropValue>): Boolean =
    a == b && modifierOrder(a) == modifierOrder(b)

  private fun modifierOrder(m: Map<String, PropValue>): List<String> {
    val heads = m.keys.map { it.substringBefore('.') }.distinct()
    // ED0: a Compose node's elements carry their place in the chain (`3:padding#2`); the map's order is not it.
    return if (heads.isNotEmpty() && heads.all(ComposeSyntax::isElementKey)) heads.sortedBy { it.substringBefore(':').toInt() } else heads
  }

  /** The imports this merge's splices need (for [ensureImports]); per thread, per merge. */
  private val needed = ThreadLocal<MutableSet<String>>()

  /** K2: design-token resolution for the file being merged; per thread, per merge. */
  private val lookup = ThreadLocal<TokenLookup?>()

  /** K3: condition reading for the file being merged; per thread, per merge. */
  private val conds = ThreadLocal<CondParser?>()

  /** The screen's bindings parameter name (null = none, `b` assumed); per thread, per merge. */
  private val bindings = ThreadLocal<String?>()

  /**
   * A condition as the file spells it: a screen field through the file's own
   * bindings parameter (`bindings.open`), an item field as it is. Inserted
   * nodes and changed values spell it the same way ([NodeEmitter]'s
   * `bindingsParam`).
   */
  private fun condText(c: dev.keliver.portal.Cond): String {
    val param = bindings.get() ?: "b"
    return c.kotlin { if ('.' in it || param == COMPONENT_PARAMS) it else "$param.$it" }
  }

  /**
   * K4: a reference inside a template or a list as the file spells it — a
   * screen field through the file's bindings parameter, an item field as it
   * is, a design token by its reference; null for anything else.
   */
  private fun refText(v: PropValue): String? = when (v) {
    is PropValue.Bind -> (bindings.get() ?: "b").let { p -> if ('.' in v.field || p == COMPONENT_PARAMS) v.field else "$p.${v.field}" }
    is PropValue.Token -> v.ref
    else -> null
  }

  /**
   * Each parsed node's handle in [base] — by position, and only when [base]'s
   * tree IS the parsed one ([sameTree]); otherwise null (no identities: the
   * file changed since [base] was written, or the export read back otherwise).
   */
  private fun identitiesOf(parsed: DocNode, base: DocNode): Map<Long, Long>? {
    if (!sameTree(parsed, base)) return null
    val out = HashMap<Long, Long>()
    fun zip(p: DocNode, b: DocNode) {
      out[p.handle.v] = b.handle.v
      if (p is DocNode.Widget && b is DocNode.Widget) p.children.indices.forEach { zip(p.children[it], b.children[it]) }
    }
    zip(parsed, base)
    return out
  }

  private fun need(imports: Set<String>) {
    needed.get()?.addAll(imports)
  }

  /**
   * Adds `import <fq>` for each of [fqs] the file lacks — skipping ones already
   * imported, covered by a star import, in the file's own package, or whose
   * simple name the file already imports from elsewhere (never clash with them).
   * Two of [fqs] that share a simple name from different owners (`x.C`,
   * `q.C`) are both written: the relay's gate and undo/redo refuse such a
   * document before it gets here, and if one is forced past them the result
   * is a loud conflicting-import compile error — never a silent choice of
   * which `C` the references mean (writing neither could let another `C` in
   * scope bind them).
   * Each lands at its sorted position among the imports. Adds only.
   */
  /**
   * Removes the imports this edit left unused: one whose name (its alias, or its simple name) the
   * code of [before] used and the code of [after] no longer mentions anywhere. An import the author
   * already had unused stays, and so does one named like an operator convention (`getValue` for
   * `by`, `plus` for `+`, …), which code uses without naming it. So an edit and its undo give the
   * file back byte for byte. Names are matched as whole words over the code outside the import
   * lines, strings and comments included — when in doubt, the import stays.
   */
  internal fun pruneImports(before: String, after: String): String {
    val importLine = Regex("""^import\s+([\w.`]+?)(\.\*)?(?:\s+as\s+(`?\w+`?))?\s*;?\s*(?://.*|/\*.*)?$""")
    fun code(text: String) = text.lines().filterNot { it.trimStart().startsWith("import ") }.joinToString("\n")
    val beforeCode = code(before)
    val afterCode = code(after)
    fun uses(code: String, name: String) = Regex("""(?<![\w`])`?${Regex.escape(name)}`?(?![\w`])""").containsMatchIn(code)
    val lines = after.lines()
    val kept = lines.filter { line ->
      val m = importLine.matchEntire(line.trim()) ?: return@filter true
      if (m.groupValues[2].isNotEmpty()) return@filter true // a star import
      val name = m.groupValues[3].replace("`", "").ifEmpty { m.groupValues[1].replace("`", "").substringAfterLast('.') }
      name in OPERATOR_CONVENTIONS || !uses(beforeCode, name) || uses(afterCode, name)
    }
    if (kept.size == lines.size) return after
    // Removing the last import also removes the blank line that set the block off.
    val out = kept.toMutableList()
    if (out.none { it.startsWith("import ") } && lines.any { it.startsWith("import ") }) {
      val first = lines.indexOfFirst { it.startsWith("import ") }
      val at = first - (lines.size - out.size).coerceAtMost(0)
      if (at in out.indices && out[at].isBlank() && (at == 0 || out[at - 1].isBlank())) out.removeAt(at)
    }
    return out.joinToString("\n")
  }

  /** Functions code calls through an operator or a language convention, without naming them. */
  private val OPERATOR_CONVENTIONS = setOf(
    "getValue", "setValue", "provideDelegate", "invoke", "get", "set", "contains", "iterator", "next", "hasNext",
    "plus", "minus", "times", "div", "rem", "rangeTo", "rangeUntil", "unaryPlus", "unaryMinus", "not", "inc", "dec",
    "plusAssign", "minusAssign", "timesAssign", "divAssign", "remAssign", "compareTo", "equals",
    "component1", "component2", "component3", "component4", "component5",
  )

  internal fun ensureImports(text: String, fqs: Set<String>): String {
    if (fqs.isEmpty()) return text
    // `import a.b.C`, `import a.b.*`, `import a.b.C as D` — with backticked
    // segments, a trailing `;` and/or a trailing comment.
    val importRe = Regex(
      """^import\s+([\w.`]+?)(\.\*)?(?:\s+as\s+(`?\w+`?))?\s*;?\s*(?://.*|/\*.*)?$""",
      RegexOption.MULTILINE,
    )
    val exact = mutableSetOf<String>()
    val stars = mutableSetOf<String>()
    val simpleNames = mutableSetOf<String>()
    for (m in importRe.findAll(text)) {
      val path = m.groupValues[1].replace("`", "")
      val alias = m.groupValues[3].replace("`", "")
      if (m.groupValues[2].isNotEmpty()) {
        stars += path
      } else {
        exact += path
        simpleNames += alias.ifEmpty { path.substringAfterLast('.') }
      }
    }
    val pkg = Regex("""^package\s+([\w.`]+)""", RegexOption.MULTILINE).find(text)?.groupValues?.get(1)?.replace("`", "")
    val missing = fqs.filter { fq ->
      val owner = fq.substringBeforeLast('.')
      fq !in exact && owner !in stars && owner != pkg && fq.substringAfterLast('.') !in simpleNames
    }.sorted()
    if (missing.isEmpty()) return text
    val lines = text.lines().toMutableList()
    val importIdx = lines.indices.filter { lines[it].startsWith("import ") }
    if (importIdx.isNotEmpty()) {
      for (fq in missing) {
        val line = "import $fq"
        val current = lines.indices.filter { lines[it].startsWith("import ") }
        lines.add(current.firstOrNull { lines[it] > line } ?: (current.last() + 1), line)
      }
      return lines.joinToString("\n")
    }
    // No imports yet: after the package line, else after any @file: annotations
    // (they must stay first), else at the top — set off by blank lines.
    val anchor = lines.indexOfFirst { it.startsWith("package ") }
      .takeIf { it >= 0 }
      ?: lines.indexOfLast { it.trimStart().startsWith("@file:") }.takeIf { it >= 0 }
    val block = missing.map { "import $it" }.toMutableList()
    var at = if (anchor == null) 0 else anchor + 1
    if (anchor != null) {
      if (at < lines.size && lines[at].isBlank()) at++ else block.add(0, "")
    }
    if (at >= lines.size || lines[at].isNotBlank()) block.add("")
    lines.addAll(at, block)
    return lines.joinToString("\n")
  }

  /** True = merged surgically; false = not surgical ([bail] says why). */
  private fun mergeWidget(
    parsed: DocNode,
    target: DocNode,
    psi: MutableMap<Long, KtExpression>,
    factory: KtPsiFactory,
    components: dev.keliver.portal.ComponentRegistry,
    /** The layout parent scoped modifiers resolve against (see Recognizer.parseModifierChain). */
    parentType: String?,
  ): Boolean {
    // Type/shape mismatch at a matched position → not surgical.
    if (parsed::class != target::class) return bail("a node changed between code and widget")

    if (parsed is DocNode.RawCode && target is DocNode.RawCode) {
      // The same code re-indented (S3: moved to another depth) is not rewritten.
      if (!sameCode(parsed.text, target.text)) {
        val stmt = psi[parsed.handle.v] ?: return bail("the code's statement was not found")
        // One statement, parsed in a block (it may be a declaration, which is no expression).
        val replacement = statementOf(factory, target.text)
          ?: return bail("the new code is not exactly one Kotlin statement")
        val replaced = stmt.replace(replacement)
        (replaced as? KtExpression)?.let { psi[parsed.handle.v] = it }
      }
      return true
    }
    parsed as DocNode.Widget
    target as DocNode.Widget
    // MS4-30 slice 3 (U71): a body of several statements is read under a made-up root, which is not in the source. Its
    // children are the body's statements; it has no call, so it takes no arguments.
    if (parsed.synthetic) {
      if (target.type != parsed.type || target.props.isNotEmpty() || target.modifiers.isNotEmpty() || target.explicitId != null) {
        return bail("the body's root is made up by the editor around its ${parsed.children.size} statements and is not in the source: it takes no arguments (edit its children)")
      }
      val body = psi[parsed.handle.v] as? KtBlockExpression ?: return bail("the function's body was not found")
      // A component's derived `val` locals are not the root's children (the recognizer leaves them out): a statement placed at
      // the first position goes AFTER the leading locals, never above them (a condition reads them).
      val statements = body.statements
      val firstNode = statements.indexOfFirst { !(it is KtProperty || it is KtDestructuringDeclaration) }
      val laterLocal = firstNode >= 0 && statements.drop(firstNode).any { it is KtProperty || it is KtDestructuringDeclaration }
      val floor = if (firstNode > 0) {
        statements[firstNode - 1]
      } else if (firstNode < 0) {
        statements.lastOrNull()
      } else {
        null
      }
      return mergeChildren(
        parsed.children, target.children, body, psi, factory, components, parentType = null,
        floor = floor, floorRefusal = if (laterLocal) "a derived `val` local is declared below the body's first statement, so where a statement goes at the top is not safe to choose (move it below the local, or edit the source)" else null,
      )
    }
    if (parsed.type != target.type) return bail("a ${parsed.type} became a ${target.type}")

    // ED0: only generated nodes need the catalog; legacy writes must not load it.
    // MS4-32 3b: an app component's guest (`dev.keliver.legacy.recipes.StyledText#100`) is in the catalog too, but
    // not under `dev.keliver.compose.`; a generated type always carries its `#tag`, a legacy one never does.
    if (parsed.type.startsWith("dev.keliver.compose.") || '#' in parsed.type) {
      val catalog = ComposeIngest.catalog()
      catalog.widget(parsed.type)?.let { return mergeCompose(parsed, target, it, catalog, psi, factory, components) }
    }

    // MS4-30: an app component's instance that holds a Compose value or a Compose modifier chain is edited as a generated
    // widget is, through an entry made from the component's signature.
    if (AppComponentEntry.routes(parsed) || AppComponentEntry.routes(target)) {
      components.spec(parsed.type)?.let { spec ->
        val entry = AppComponentEntry.entry(spec)
        // An edit is spliced by the arguments the call binds to: a call the entry cannot bind (a parameter type it has no kind for)
        // is refused with the bind's reason, never edited as if it had no such argument (a second `modifier = …`).
        val call = psi[parsed.handle.v] as? KtCallExpression
        if (call != null && (parsed.props != target.props || !sameModifiers(parsed.modifiers, target.modifiers))) {
          (ComposeSyntax.bind(call, listOf(entry)) { _, _ -> null } as? ComposeSyntax.Bound.No)?.let { return bail(it.why) }
        }
        return mergeCompose(parsed, target, entry, ComposeIngest.catalog(), psi, factory, components)
      }
    }

    // MS4-29c: an `item { }` / `items(…) { }` block of a lazy list: its statements merge like any block's.
    if (parsed.type.startsWith("lazy:")) return mergeLazyBlock(parsed, target, psi, factory, components)
    if (parsed.type == "Condition") return mergeCondition(parsed, target, psi, factory, components, parentType)
    // M5 logic nodes (forEach): props change → full regen (bail); else recurse children.
    if (parsed.type == "Repeat") {
      if (parsed.props != target.props) return bail("a forEach's list or item name changed")
      val block = logicBlock(psi[parsed.handle.v]) ?: return bail("the forEach's block was not found")
      return mergeChildren(parsed.children, target.children, block, psi, factory, components, parentType)
    }

    val call = psi[parsed.handle.v] as? KtCallExpression ?: return bail("the ${parsed.type} call was not found")

    // Props / modifiers changed. P0 trust gate: prefer replacing ONLY the
    // changed arguments' VALUE expressions — that is byte-exact for everything
    // the user didn't touch (indentation, spacing, one-line vs multi-line).
    // Prop add/remove or modifier changes fall back to a whole-list replace,
    // re-indented to the call's depth (and kept single-line if the source was).
    if (parsed.props != target.props || !sameModifiers(parsed.modifiers, target.modifiers)) {
      if (!editArgumentValues(call, parsed, target, factory, components, parentType)) {
        // `Column { … }` has no argument list: its first arguments get one, after the name (the
        // block stays as the author wrote it).
        if (call.valueArgumentList == null) return addArgumentList(call, target, factory, components, parentType)
        val oldList = call.valueArgumentList ?: return false
        val emitted = NodeEmitter.statement(target.copy(children = emptyList()), indentOf(call), components, parentType, bindings.get())
        var callText = emitted.text
        if ('\n' !in oldList.text) callText = collapseCall(callText, factory)
        // An argument whose value did not change keeps the author's text (`onClick = b::go` is not
        // re-spelled `{ b.go() }`), so an edit and its undo give the file back byte for byte.
        fun untouched(name: String): Boolean =
          if (name == "modifier") {
            sameModifiers(parsed.modifiers, target.modifiers)
          } else {
            parsed.props[name] != null &&
              parsed.props[name] == target.props[name] &&
              (parsed.props.keys + target.props.keys).filter { it.startsWith("$name.") }.all { parsed.props[it] == target.props[it] }
          }
        val newCall = factory.createExpression(keepArgumentOrder(oldList, callText, factory, ::untouched)) as? KtCallExpression ?: return false
        val newList = newCall.valueArgumentList ?: return false
        oldList.replace(newList)
        // No arguments left before a trailing block: `Column { … }`, not `Column() { … }`.
        call.valueArgumentList?.takeIf { it.arguments.isEmpty() && call.lambdaArguments.isNotEmpty() }?.delete()
        need(emitted.imports)
      }
    }

    // Children.
    if (parsed.children.isEmpty() && target.children.isEmpty()) return true
    val block = call.lambdaArguments.firstOrNull()
      ?.getLambdaExpression()?.bodyExpression as? KtBlockExpression
      // No lambda in the file → only OK if no children are wanted.
      ?: return target.children.isEmpty() || bail("${target.type} has no `{ … }` block in the file to put children in")

    return mergeChildren(parsed.children, target.children, block, psi, factory, components, parsed.type)
  }

  /**
   * ED0: a Compose node — its arguments and modifier list by [ComposeWriteBack]'s splices, then its
   * children: a single content slot's statements, or each `slot:<name>` node's in its lambda.
   */
  private fun mergeCompose(
    parsed: DocNode.Widget,
    target: DocNode.Widget,
    entry: ComposeCatalog.Entry,
    catalog: ComposeCatalog,
    psi: MutableMap<Long, KtExpression>,
    factory: KtPsiFactory,
    components: dev.keliver.portal.ComponentRegistry,
  ): Boolean {
    val call = psi[parsed.handle.v] as? KtCallExpression ?: return bail("the ${entry.name} call was not found")
    if (parsed.props != target.props || !sameModifiers(parsed.modifiers, target.modifiers)) {
      when (val r = ComposeWriteBack.editArguments(call, entry, parsed, target, catalog, bindings.get(), factory, catalog.widgetOverloads(entry.guest))) {
        is ComposeWriteBack.Result.Ok -> need(r.imports)
        is ComposeWriteBack.Result.No -> return bail(r.why)
      }
    }
    if (parsed.children.isEmpty() && target.children.isEmpty()) return true
    if (isPageLambdaType(entry.type)) {
      // MS4-29d: a pager's one content lambda is its one `lazy:page` child (MS4-29e: a carousel's too).
      val p = parsed.children.singleOrNull() as? DocNode.Widget
      val t = target.children.singleOrNull() as? DocNode.Widget
      if (p?.type != "lazy:page" || t?.type != "lazy:page") return bail("a ${entry.name} holds exactly one page block; adding or removing it is not written here (change it in the source)")
      return mergeLazyBlock(p, t, psi, factory, components)
    }
    entry.params.firstOrNull { it.kind == LAZY_CONTENT && isLazyListType(entry.type) }?.let { content ->
      val block = ComposeWriteBack.binding(call, entry)[content.name]?.let(ComposeSyntax::lambdaOf)?.bodyExpression
        ?: return bail("${entry.name}'s `${content.name}` block was not found")
      return mergeChildren(parsed.children, target.children, block, psi, factory, components, parsed.type)
    }
    val single = entry.singleContentSlot
    if (single != null) {
      val block = ComposeWriteBack.binding(call, entry)[single.name]?.let(ComposeSyntax::lambdaOf)?.bodyExpression
        ?: return bail("${entry.name}'s `${single.name}` block was not found")
      return mergeChildren(parsed.children, target.children, block, psi, factory, components, parsed.type)
    }
    if (parsed.children.map { (it as? DocNode.Widget)?.type } != target.children.map { (it as? DocNode.Widget)?.type }) {
      return bail("adding or removing a slot of ${entry.name} is not written surgically in the ED0 spike")
    }
    for ((p, t) in parsed.children.zip(target.children)) {
      p as DocNode.Widget
      t as DocNode.Widget
      val lambda = psi[p.handle.v] as? org.jetbrains.kotlin.psi.KtLambdaExpression ?: return bail("the ${p.type} lambda was not found")
      val block = lambda.bodyExpression ?: return bail("the ${p.type} lambda has no body")
      if (!mergeChildren(p.children, t.children, block, psi, factory, components, "${parsed.type}/${p.type.removePrefix("slot:")}")) return false
    }
    return true
  }

  /**
   * MS4-29c: a lazy list's `item { }`, `items(list) { }` or `itemsIndexed(list) { }` block. Its list, `key`, `contentType` and the
   * item's names are code the author wrote and the editor keeps: a change to one is not written (it is refused, with the reason). The
   * block's statements merge as any block's do.
   */
  private fun mergeLazyBlock(
    parsed: DocNode.Widget,
    target: DocNode.Widget,
    psi: MutableMap<Long, KtExpression>,
    factory: KtPsiFactory,
    components: dev.keliver.portal.ComponentRegistry,
  ): Boolean {
    if (parsed.props != target.props) return bail("the list, key or item name of a `${parsed.type.removePrefix("lazy:")}` block is code the editor keeps as written (change it in the source)")
    if (parsed.children.isEmpty() && target.children.isEmpty()) return true
    if (parsed.type == "lazy:page") {
      val page = psi[parsed.handle.v] as? org.jetbrains.kotlin.psi.KtLambdaExpression ?: return bail("the page content lambda was not found")
      val body = page.bodyExpression ?: return bail("the page content lambda has no body")
      return mergeChildren(parsed.children, target.children, body, psi, factory, components, parsed.type)
    }
    val call = psi[parsed.handle.v] as? KtCallExpression ?: return bail("the `${parsed.type.removePrefix("lazy:")}` call was not found")
    val lambda = call.lambdaArguments.firstOrNull()?.getLambdaExpression()
      ?: call.valueArguments.firstOrNull { it.getArgumentName()?.asName?.asString().let { n -> n == "itemContent" || n == "content" } }
        ?.let(ComposeSyntax::lambdaOf)
    val block = lambda?.bodyExpression ?: return bail("the `${parsed.type.removePrefix("lazy:")}` block has no `{ … }` body in the file")
    return mergeChildren(parsed.children, target.children, block, psi, factory, components, parsed.type)
  }

  /** [call] (`Column { … }`) given [target]'s arguments in a new list after its name, on one line when short. */
  private fun addArgumentList(
    call: KtCallExpression,
    target: DocNode.Widget,
    factory: KtPsiFactory,
    components: dev.keliver.portal.ComponentRegistry,
    parentType: String?,
  ): Boolean {
    val emitted = NodeEmitter.statement(target.copy(children = emptyList()), indentOf(call), components, parentType, bindings.get())
    val multiLine = (factory.createExpression(emitted.text) as? KtCallExpression)?.valueArgumentList ?: return false
    if (multiLine.arguments.isEmpty()) return true // nothing to add: the call stays `Column { … }`
    val oneLine = "(" + multiLine.arguments.joinToString(", ") { it.text } + ")"
    val newList = if (indentOf(call).length + call.calleeExpression!!.textLength + oneLine.length <= 100 && '\n' !in oneLine) {
      (factory.createExpression("X$oneLine") as KtCallExpression).valueArgumentList!!
    } else {
      multiLine
    }
    call.addAfter(newList, call.typeArgumentList ?: call.calleeExpression ?: return false)
    need(emitted.imports)
    return true
  }

  /**
   * [callText] (a whole-list re-emission, in the exporter's canonical order) with its named
   * arguments in the order [oldList] had them: the arguments the author kept stay where they were,
   * and new ones follow, in the emitter's order. Each argument keeps its emitted slot's formatting;
   * only which argument sits in which slot changes — and an argument [untouched] by the edit is
   * the author's own text. Unchanged when an argument is positional.
   */
  private fun keepArgumentOrder(
    oldList: org.jetbrains.kotlin.psi.KtValueArgumentList,
    callText: String,
    factory: KtPsiFactory,
    untouched: (String) -> Boolean = { false },
  ): String {
    val call = factory.createExpression(callText) as? KtCallExpression ?: return callText
    val args = call.valueArgumentList?.arguments ?: return callText
    val oldNames = oldList.arguments.map { it.getArgumentName()?.asName?.asString() ?: return callText }
    val names = args.map { it.getArgumentName()?.asName?.asString() ?: return callText }
    val rank = oldNames.withIndex().associate { (i, n) -> n to i }
    val oldByName = oldList.arguments.associateBy { it.getArgumentName()!!.asName.asString() }
    val ordered = args.withIndex().sortedWith(compareBy({ rank[names[it.index]] ?: Int.MAX_VALUE }, { it.index })).map { it.value }
    fun textOf(a: org.jetbrains.kotlin.psi.KtValueArgument): String {
      val name = a.getArgumentName()?.asName?.asString()
      return name?.let { n -> oldByName[n]?.takeIf { untouched(n) }?.text } ?: a.text
    }
    if (ordered == args && ordered.all { textOf(it) == it.text }) return callText
    // Replace slot by slot from the end, so earlier offsets stay valid.
    val base = call.textRange.startOffset
    var out = callText
    for (i in args.indices.reversed()) {
      val r = args[i].textRange
      out = out.substring(0, r.startOffset - base) + textOf(ordered[i]) + out.substring(r.endOffset - base)
    }
    return out
  }

  /**
   * K3: a `Condition` (`if (c) { … } else { … }`). A changed condition
   * rewrites only the condition's text; each branch merges like any children
   * block. Adding an `else` inserts just ` else {\n<indent>}` after the then
   * block (its children then go in as inserts); removing one deletes just the
   * text from the `else` keyword through its block's `}`. The `if` itself is
   * never replaced — its PSI stays valid as an anchor for its siblings.
   */
  private fun mergeCondition(
    parsed: DocNode.Widget,
    target: DocNode.Widget,
    psi: MutableMap<Long, KtExpression>,
    factory: KtPsiFactory,
    components: dev.keliver.portal.ComponentRegistry,
    parentType: String?,
  ): Boolean {
    val ifExpr = psi[parsed.handle.v] as? KtIfExpression ?: return false
    val isElse = { n: DocNode -> n is DocNode.Widget && n.type == dev.keliver.portal.ELSE_TYPE }
    val parsedElse = parsed.children.firstOrNull(isElse) as DocNode.Widget?
    val targetElse = target.children.firstOrNull(isElse) as DocNode.Widget?
    if (parsed.props != target.props) {
      val cond = target.condition() ?: return false
      val condition = ifExpr.condition ?: return false
      // K6: only the terms that changed, when the shape (term count, join) is the same.
      val text = parsed.condition()?.let { old -> CondSyntax.rewrite(condition.text, old, cond, ::condText) } ?: condText(cond)
      if (text != condition.text) condition.replace(factory.createExpression(text))
      need(CondSyntax.imports(cond))
    }
    val thenBlock = ifExpr.then as? KtBlockExpression ?: return false
    // Else first: it sits after the then block, so its edits move no offset the then block needs.
    when {
      parsedElse != null && targetElse != null -> {
        val elseBlock = ifExpr.`else` as? KtBlockExpression ?: return false
        if (!mergeChildren(parsedElse.children, targetElse.children, elseBlock, psi, factory, components, parentType)) return false
      }
      parsedElse != null -> if (!removeElse(ifExpr)) return false
      targetElse != null -> {
        val elseBlock = addElse(ifExpr, factory) ?: return false
        if (!mergeChildren(emptyList(), targetElse.children, elseBlock, psi, factory, components, parentType)) return false
      }
    }
    return mergeChildren(
      parsed.children.filterNot(isElse),
      target.children.filterNot(isElse),
      thenBlock,
      psi,
      factory,
      components,
      parentType,
    )
  }

  /** Deletes `else { … }` (and the whitespace before `else`) from [ifExpr]; nothing else moves. */
  private fun removeElse(ifExpr: KtIfExpression): Boolean {
    val keyword = ifExpr.elseKeyword ?: return false
    val body = ifExpr.`else`?.parent?.takeIf { it.parent == ifExpr } ?: return false
    val first = keyword.prevSibling?.takeIf { it is org.jetbrains.kotlin.com.intellij.psi.PsiWhiteSpace } ?: keyword
    ifExpr.node.removeRange(first.node, body.node.treeNext)
    return true
  }

  /** Appends ` else {\n<indent>}` to [ifExpr] (which has no else); returns the new else block. */
  private fun addElse(ifExpr: KtIfExpression, factory: KtPsiFactory): KtBlockExpression? {
    if (ifExpr.elseKeyword != null) return null
    val thenBody = ifExpr.then?.parent?.takeIf { it.parent == ifExpr } ?: return null
    val template = factory.createExpression("if (x) {\n} else {\n${indentOf(ifExpr)}}") as? KtIfExpression ?: return null
    val keyword = template.elseKeyword ?: return null
    val body = template.`else`?.parent ?: return null
    val first = keyword.prevSibling ?: return null
    ifExpr.node.addChildren(first.node, body.node.treeNext, thenBody.node.treeNext)
    return ifExpr.`else` as? KtBlockExpression
  }

  private fun mergeChildren(
    parsedChildren: List<DocNode>,
    targetChildren: List<DocNode>,
    block: KtBlockExpression,
    psi: MutableMap<Long, KtExpression>,
    factory: KtPsiFactory,
    components: dev.keliver.portal.ComponentRegistry,
    parentType: String?,
    /** The statement a node placed at the first position goes after (the last leading `val` local), or null. */
    floor: KtExpression? = null,
    /** Set when a placement at the first position is not safe in this body's shape: the reason to refuse with. */
    floorRefusal: String? = null,
  ): Boolean {
    moves.get()?.let { return mergeChildrenById(it, parsedChildren, targetChildren, block, psi, factory, components, parentType, floor, floorRefusal) }
    // No identities: greedy in-order match by shape; require matched parsed
    // indices strictly increasing (else it's a reorder → not surgical).
    val consumed = BooleanArray(parsedChildren.size)
    val matchOf = arrayOfNulls<Int>(targetChildren.size) // targetIdx -> parsedIdx
    var lastParsed = -1
    for ((ti, tc) in targetChildren.withIndex()) {
      var pi = -1
      for (i in parsedChildren.indices) {
        if (consumed[i]) continue
        if (sameShape(parsedChildren[i], tc)) {
          pi = i
          break
        }
      }
      if (pi >= 0) {
        if (pi < lastParsed) return bail("children were reordered, and which node is which is not known (no base document)")
        consumed[pi] = true
        matchOf[ti] = pi
        lastParsed = pi
      }
    }
    pairEditedConditions(parsedChildren, targetChildren, consumed, matchOf)

    // Recurse matched pairs first (prop/child edits within kept nodes).
    for ((ti, tc) in targetChildren.withIndex()) {
      val pi = matchOf[ti] ?: continue
      if (!mergeWidget(parsedChildren[pi], tc, psi, factory, components, parentType)) return false
    }

    // Deletes: parsed children never matched.
    for (i in parsedChildren.indices) {
      if (!consumed[i]) {
        val stmt = psi[parsedChildren[i].handle.v] ?: return bail("a deleted node's statement was not found")
        deleteStatement(stmt)
      }
    }

    // Inserts: each target child with no match goes right after the statement
    // before it in the TARGET — a kept one, or the one just inserted — so a run
    // of inserts after one kept sibling (or at the block start) keeps its order.
    var previous: KtExpression? = floor
    for ((ti, tc) in targetChildren.withIndex()) {
      val pi = matchOf[ti]
      if (pi == null && ti == 0 && floorRefusal != null) return bail(floorRefusal)
      previous = if (pi != null) {
        psi[parsedChildren[pi].handle.v] ?: return bail("a kept node's statement was not found")
      } else {
        insertStatement(block, tc, previous, factory, components, parentType) ?: return bail("a new ${label(tc)} could not be inserted")
      }
    }
    return true
  }

  /**
   * Children by IDENTITY ([MoveContext]: the base document is the file's
   * tree). A target child is the parsed child with its handle (kept), a node
   * the file holds elsewhere (moved here), or new (inserted). Of the kept
   * ones, the longest run already in target order stays put; every other is
   * moved: cut with its exact source text (its own leading comment lines and
   * same-line trailing comment) and placed after the target sibling before
   * it, as an insert is. A parsed child the target holds nowhere is deleted;
   * one it holds elsewhere is cut here (and placed there).
   */
  private fun mergeChildrenById(
    m: MoveContext,
    parsedChildren: List<DocNode>,
    targetChildren: List<DocNode>,
    block: KtBlockExpression,
    psi: MutableMap<Long, KtExpression>,
    factory: KtPsiFactory,
    components: dev.keliver.portal.ComponentRegistry,
    parentType: String?,
    floor: KtExpression? = null,
    floorRefusal: String? = null,
  ): Boolean {
    val here = HashMap<Long, Int>() // base handle -> index in parsedChildren
    parsedChildren.forEachIndexed { i, p -> m.ids[p.handle.v]?.let { here[it] = i } }
    val matchOf = arrayOfNulls<Int>(targetChildren.size)
    targetChildren.forEachIndexed { ti, tc -> matchOf[ti] = here[tc.handle.v] }
    val stays = longestIncreasing(matchOf)
    val kept = BooleanArray(parsedChildren.size)
    stays.forEach { ti -> kept[matchOf[ti]!!] = true }

    // Kept nodes first (edits inside them).
    for (ti in stays) {
      if (!mergeWidget(parsedChildren[matchOf[ti]!!], targetChildren[ti], psi, factory, components, parentType)) return false
    }
    // Leaving nodes: moved (elsewhere, or later in this block) are cut with their comments; the rest deleted.
    for (i in parsedChildren.indices) {
      if (kept[i]) continue
      val h = parsedChildren[i].handle.v
      val stmt = m.oldLoc[h] ?: psi[h] ?: return bail("a removed node's statement was not found")
      val baseHandle = m.ids[parsedChildren[i].handle.v]
      if (baseHandle != null && baseHandle in m.targetHandles) {
        if (!cutStatement(stmt)) return bail("a moved ${label(parsedChildren[i])} does not stand on lines of its own")
      } else {
        deleteStatement(stmt)
      }
    }
    // Then every target child in order, anchored on the one before it.
    var previous: KtExpression? = floor
    val stayed = stays.toHashSet()
    for ((ti, tc) in targetChildren.withIndex()) {
      if (ti == 0 && ti !in stayed && floorRefusal != null) return bail(floorRefusal)
      previous = when {
        ti in stayed -> psi[parsedChildren[matchOf[ti]!!].handle.v] ?: return bail("a kept node's statement was not found")
        tc.handle.v in m.parsedByBase -> {
          val source = m.parsedByBase.getValue(tc.handle.v)
          val placed = placeMoved(m, block, source, previous, psi, factory) ?: return bail("a moved ${label(tc)} could not be placed")
          if (!mergeWidget(source, tc, psi, factory, components, parentType)) return false
          psi[source.handle.v] ?: placed
        }
        // MS4-30 slice 3: a new `item { }` block may take nodes moved into it (the undo of moving a block's last statement out
        // and dropping the emptied block): the empty block first, then its children as any block's.
        tc is DocNode.Widget && tc.type == LAZY_ITEM -> {
          val placed = insertItemBlock(block, tc.copy(children = emptyList()), previous, factory, components)
            ?: return bail("a new ${label(tc)} could not be inserted")
          val inner = placed.lambdaArguments.firstOrNull()?.getLambdaExpression()?.bodyExpression ?: return bail("a new ${label(tc)} has no block")
          if (!mergeChildren(emptyList(), tc.children, inner, psi, factory, components, LAZY_ITEM)) return false
          placed
        }
        else -> {
          if (m.holdsKnown(tc)) return bail("a new ${label(tc)} holds a node moved into it")
          insertStatement(block, tc, previous, factory, components, parentType) ?: return bail("a new ${label(tc)} could not be inserted")
        }
      }
    }
    return true
  }

  private fun label(n: DocNode) = when (n) {
    is DocNode.RawCode -> "code statement"
    is DocNode.Widget -> n.type
  }

  /** Indices of [matchOf] (non-null) forming the longest strictly increasing run (ties: the earliest). */
  private fun longestIncreasing(matchOf: Array<Int?>): List<Int> {
    val idx = matchOf.indices.filter { matchOf[it] != null }
    if (idx.isEmpty()) return emptyList()
    val len = IntArray(idx.size) { 1 }
    val prev = IntArray(idx.size) { -1 }
    for (j in idx.indices) {
      for (i in 0 until j) {
        if (matchOf[idx[i]]!! < matchOf[idx[j]]!! && len[i] + 1 > len[j]) {
          len[j] = len[i] + 1
          prev[j] = i
        }
      }
    }
    var best = len.indices.maxByOrNull { len[it] }!!
    // maxByOrNull keeps the first maximum: prefer the run ending earliest.
    val out = ArrayList<Int>()
    while (best >= 0) {
      out += idx[best]
      best = prev[best]
    }
    return out.reversed()
  }

  /**
   * One merge's identity context: parsed handle -> base handle ([ids]), the
   * parsed node each base handle is ([parsedByBase]), every handle the target
   * holds, and the file's text as parsed (a moved node is placed with ITS
   * text, taken before any splice).
   */
  private class MoveContext(rec: Recognized, private val fileName: String, val ids: Map<Long, Long>, target: DocNode) {
    val parsedByBase: Map<Long, DocNode> = HashMap<Long, DocNode>().also { out ->
      fun walk(n: DocNode) {
        ids[n.handle.v]?.let { out[it] = n }
        if (n is DocNode.Widget) n.children.forEach(::walk)
      }
      walk(rec.root)
    }
    val targetHandles: Set<Long> = HashSet<Long>().also { out ->
      fun walk(n: DocNode) {
        out += n.handle.v
        if (n is DocNode.Widget) n.children.forEach(::walk)
      }
      walk(target)
    }
    private val text: String = rec.file!!.text
    private val ranges: Map<Long, org.jetbrains.kotlin.com.intellij.openapi.util.TextRange> =
      rec.psiByHandle.mapValues { it.value.textRange }
    private val classes: Map<Long, Class<*>> = rec.psiByHandle.mapValues { it.value.javaClass }
    private val pristine: KtFile by lazy { PsiEnv.parse(fileName, text) }

    /**
     * Where a node stands at its OLD place when that is not its `psi` entry:
     * a moved node's `psi` is its new statement, but its old one is still to
     * be cut — and a node inside a moved copy stands in that copy until its
     * own block is merged.
     */
    val oldLoc = HashMap<Long, KtExpression>()

    /** Nodes already placed at their new position (their `psi` is final). */
    val placed = HashSet<Long>()

    /** Whether [n]'s subtree (below it) holds a node the file already has. */
    fun holdsKnown(n: DocNode): Boolean = n is DocNode.Widget && n.children.any { it.handle.v in parsedByBase || holdsKnown(it) }

    /** [node]'s statement as the file had it, with its comments and its subtree's offsets in it. */
    fun source(node: DocNode): MovedSource? {
      val range = ranges[node.handle.v] ?: return null
      // The statement: the deepest expression spanning exactly [range] that stands
      // in a block. (Up from the first leaf: the only statement of a lambda body
      // spans what its block spans, so the block itself is not it.)
      val stmt = generateSequence(pristine.findElementAt(range.startOffset)) { it.parent }
        .takeWhile { it.textRange.startOffset == range.startOffset && it.textRange.endOffset <= range.endOffset }
        .firstOrNull { it.textRange == range && it is KtExpression && it.parent is KtBlockExpression } as? KtExpression
        ?: return null
      // Each subtree node's place among the statement's expressions in pre-order:
      // re-indenting changes only whitespace, so the copy's structure is the same.
      val order = expressionsOf(stmt)
      val inner = ArrayList<Pair<Long, Int>>()
      var lost = false
      fun walk(n: DocNode) {
        ranges[n.handle.v]?.let { r ->
          val at = order.indexOfFirst { it.textRange == r && it.javaClass == classes[n.handle.v] }
          if (at >= 0) inner += n.handle.v to at else lost = true
        }
        if (n is DocNode.Widget) n.children.forEach(::walk)
      }
      walk(node)
      if (lost) return null
      // Line starts inside a string or a comment are content, not indentation.
      val base = stmt.textRange.startOffset
      val keep = (
        org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil.collectElementsOfType(stmt, org.jetbrains.kotlin.psi.KtStringTemplateExpression::class.java) +
          org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil.collectElementsOfType(stmt, org.jetbrains.kotlin.com.intellij.psi.PsiComment::class.java)
        )
        .map { it.textRange.shiftLeft(base) }
      return MovedSource(
        text = stmt.text,
        indent = lineIndent(text, range.startOffset),
        leading = leadingComments(stmt).map { it.text },
        trailing = trailingComment(stmt)?.text,
        inner = inner,
        content = keep,
      )
    }
  }

  /** [root] and every expression in it, in source (pre-)order. */
  private fun expressionsOf(root: org.jetbrains.kotlin.com.intellij.psi.PsiElement): List<KtExpression> {
    val out = ArrayList<KtExpression>()
    fun walk(e: org.jetbrains.kotlin.com.intellij.psi.PsiElement) {
      if (e is KtExpression) out += e
      var c = e.firstChild
      while (c != null) {
        walk(c)
        c = c.nextSibling
      }
    }
    walk(root)
    return out
  }

  /** A moved statement's source: its text, its line's indent, its comments, its subtree's places in it. */
  private class MovedSource(
    val text: String,
    val indent: String,
    val leading: List<String>,
    val trailing: String?,
    /** Subtree handle -> index in [expressionsOf] the statement. */
    val inner: List<Pair<Long, Int>>,
    /** Ranges (in [text]) of strings and comments, whose lines are never re-indented. */
    val content: List<org.jetbrains.kotlin.com.intellij.openapi.util.TextRange>,
  ) {
    /** [text] with each line after the first moved from [indent] to [to] depth (strings and comments untouched). */
    fun at(to: String): String {
      if (to == indent) return text
      val out = StringBuilder()
      var offset = 0
      text.split('\n').forEachIndexed { i, line ->
        if (i > 0) out.append('\n')
        val inContent = content.any { offset > it.startOffset && offset < it.endOffset }
        out.append(if (i > 0 && !inContent && line.startsWith(indent)) to + line.removePrefix(indent) else line)
        offset += line.length + 1
      }
      return out.toString()
    }
  }

  private fun lineIndent(text: String, offset: Int): String {
    val lineStart = text.lastIndexOf('\n', offset - 1) + 1
    return text.substring(lineStart, offset).takeWhile { it == ' ' || it == '\t' }
  }

  /** The per-merge identity context ([MoveContext]); null = no identities. Per thread. */
  private val moves = ThreadLocal<MoveContext?>()

  /**
   * The comments directly above [stmt] on lines of their own (no blank line
   * between), in source order — they belong to it and move with it.
   */
  private fun leadingComments(stmt: org.jetbrains.kotlin.com.intellij.psi.PsiElement): List<org.jetbrains.kotlin.com.intellij.psi.PsiComment> {
    val out = ArrayList<org.jetbrains.kotlin.com.intellij.psi.PsiComment>()
    var cur: org.jetbrains.kotlin.com.intellij.psi.PsiElement = stmt
    while (true) {
      val ws = cur.prevSibling
      val c = when {
        ws is org.jetbrains.kotlin.com.intellij.psi.PsiWhiteSpace && ws.text.count { it == '\n' } == 1 -> ws.prevSibling
        else -> null
      } as? org.jetbrains.kotlin.com.intellij.psi.PsiComment ?: break
      // The comment must start its own line (not trail the statement before it,
      // nor the `{` of a lambda whose body starts with it — S-b).
      if (!startsItsLine(c)) break
      out.add(0, c)
      cur = c
    }
    return out
  }

  /** The comment after [stmt] on its own line (`A() // why`), if any. */
  private fun trailingComment(stmt: org.jetbrains.kotlin.com.intellij.psi.PsiElement): org.jetbrains.kotlin.com.intellij.psi.PsiComment? {
    val ws = stmt.nextSibling
    val c = if (ws is org.jetbrains.kotlin.com.intellij.psi.PsiWhiteSpace && '\n' !in ws.text) ws.nextSibling else ws
    return c as? org.jetbrains.kotlin.com.intellij.psi.PsiComment
  }

  /**
   * Removes [stmt] with its own comments and the line break before them, so
   * the lines it stood on are gone (blank lines around it: one stays where
   * there were blank lines on both sides, and a blank line above it stays). False when it shares a line with other
   * code (it is not cut).
   */
  private fun cutStatement(stmt: KtExpression): Boolean {
    val parent = stmt.parent
    val leading = leadingComments(stmt)
    val first: org.jetbrains.kotlin.com.intellij.psi.PsiElement = leading.firstOrNull() ?: stmt
    val last: org.jetbrains.kotlin.com.intellij.psi.PsiElement = trailingComment(stmt) ?: stmt
    val prev = first.prevSibling
    val next = last.nextSibling
    val startsLine = prev == null || (prev is org.jetbrains.kotlin.com.intellij.psi.PsiWhiteSpace && '\n' in prev.text)
    val endsLine = next == null || (next is org.jetbrains.kotlin.com.intellij.psi.PsiWhiteSpace && '\n' in next.text)
    if (!startsLine || !endsLine) return false
    // A blank line above it and none below, with more of the block after it: the
    // blank line stays (it sets off what is above — a section header — from
    // what follows); the line break below goes instead.
    val newlines = { e: org.jetbrains.kotlin.com.intellij.psi.PsiElement? -> e?.text?.count { it == '\n' } ?: 0 }
    val followed = next?.nextSibling?.let { it.node.elementType != org.jetbrains.kotlin.lexer.KtTokens.RBRACE } == true
    when {
      prev != null && newlines(prev) >= 2 && newlines(next) == 1 && followed -> parent.node.removeRange(first.node, next!!.node.treeNext)
      prev != null -> parent.node.removeRange(prev.node, last.node.treeNext)
      next != null -> parent.node.removeRange(first.node, next.node.treeNext)
      else -> {
        parent.node.removeRange(first.node, last.node.treeNext)
        // The only statement of a lambda body: its line break lives outside the block.
        (parent.prevSibling as? org.jetbrains.kotlin.com.intellij.psi.PsiWhiteSpace)?.let { it.parent.node.removeChild(it.node) }
      }
    }
    return true
  }

  /**
   * Places [source]'s statement (as the file had it, with its comments) in
   * [block] after [after] (null = first), re-indented to its new depth, and
   * re-points [psi] at the new statement and everything in it.
   */
  private fun placeMoved(
    m: MoveContext,
    block: KtBlockExpression,
    source: DocNode,
    after: KtExpression?,
    psi: MutableMap<Long, KtExpression>,
    factory: KtPsiFactory,
  ): KtExpression? {
    val src = m.source(source) ?: return null
    val inserted = place(block, after, factory) { indent -> statementOf(factory, src.at(indent)) } ?: return null
    val order = expressionsOf(inserted)
    for ((h, at) in src.inner) {
      val e = order.getOrNull(at) ?: return null
      if (h == source.handle.v) {
        // Its old statement is cut where it stood: remember it before psi moves on.
        if (h !in m.oldLoc) psi[h]?.let { m.oldLoc[h] = it }
        psi[h] = e
        m.placed += h
      } else {
        m.oldLoc[h] = e // inside the copy: that is where it now stands
        if (h !in m.placed) psi[h] = e
      }
    }
    val indent = indentOf(inserted)
    // Comments: the leading ones above it, the trailing one after it on its line.
    for (c in src.leading) {
      block.addBefore(factory.createComment(c), inserted)
      block.addBefore(factory.createWhiteSpace("\n$indent"), inserted)
    }
    src.trailing?.let { t ->
      val comment = block.addAfter(factory.createComment(t), inserted)
      block.addBefore(factory.createWhiteSpace(" "), comment)
    }
    return inserted
  }

  /**
   * Same node for in-order matching: the same widget type — and, for a K3
   * `Condition`, the same condition (a Condition with another condition is
   * another `if`, inserted beside it, never a rewrite of it). Else-ness may
   * differ: adding/removing the else branch merges surgically.
   */
  private fun sameShape(a: DocNode, b: DocNode): Boolean = when {
    a is DocNode.Widget && b is DocNode.Widget ->
      a.type == b.type && (a.type != "Condition" || condKey(a) == condKey(b))
    a is DocNode.RawCode && b is DocNode.RawCode -> true
    else -> false
  }

  /**
   * A Condition's (field, test, negate), normalized: an absent (or empty)
   * test is the Boolean one, an absent negate is false. A test name this
   * build does not know compares by its wire string — two different unknown
   * tests are different conditions.
   */
  private fun condKey(w: DocNode.Widget): Any =
    // K6: every term and the join; a condition this build cannot read compares by its props.
    w.condition() ?: w.props.filterKeys { dev.keliver.portal.isConditionKey(it) }

  private fun isCondition(n: DocNode) = n is DocNode.Widget && n.type == "Condition"

  /**
   * K3, WITHOUT identities (no `base`, or a base that is not the file's tree):
   * a Condition whose CONDITION was edited matches no parsed `if` by
   * [sameShape]. Between two kept neighbours (a "gap"), when the unmatched
   * Conditions on both sides are equally many they are taken to be the same
   * nodes, in order — the edit stays a surgical condition rewrite. Any other
   * gap (a new Condition, or an insert and an edit together) leaves them
   * unmatched: inserts and deletes. Position is all this knows, so a delete
   * plus an unrelated insert in one gap pairs as an edit (the deleted `if`'s
   * comments stay, under the new condition), and an edit to a deleted
   * neighbour's condition keeps that neighbour's `if`. The text compiles and
   * reads back as the target either way; with identities (the relay always
   * passes its base) neither happens.
   */
  private fun pairEditedConditions(
    parsedChildren: List<DocNode>,
    targetChildren: List<DocNode>,
    consumed: BooleanArray,
    matchOf: Array<Int?>,
  ) {
    var ti = 0
    var pi = 0
    while (ti <= targetChildren.size) {
      // The gap ends at the next matched target (or the end); its parsed side ends at that match.
      val tEnd = (ti until targetChildren.size).firstOrNull { matchOf[it] != null } ?: targetChildren.size
      val pEnd = if (tEnd < targetChildren.size) matchOf[tEnd]!! else parsedChildren.size
      val ts = (ti until tEnd).filter { isCondition(targetChildren[it]) }
      val ps = (pi until pEnd).filter { !consumed[it] && isCondition(parsedChildren[it]) }
      if (ts.isNotEmpty() && ts.size == ps.size) {
        ts.zip(ps).forEach { (t, p) ->
          matchOf[t] = p
          consumed[p] = true
        }
      }
      ti = tEnd + 1
      pi = pEnd + 1
    }
  }

  /** The children block of a logic node's PSI (if-then block / forEach lambda body). */
  private fun logicBlock(expr: KtExpression?): KtBlockExpression? = when (expr) {
    is KtIfExpression -> expr.then as? KtBlockExpression
    is KtDotQualifiedExpression ->
      (expr.selectorExpression as? KtCallExpression)?.lambdaArguments?.firstOrNull()
        ?.getLambdaExpression()?.bodyExpression as? KtBlockExpression
    else -> null
  }

  private fun insertStatement(
    block: KtBlockExpression,
    node: DocNode,
    after: KtExpression?,
    factory: KtPsiFactory,
    components: dev.keliver.portal.ComponentRegistry,
    parentType: String?,
  ): KtExpression? {
    if (node is DocNode.Widget && node.type == LAZY_ITEM) return insertItemBlock(block, node, after, factory, components)
    return insertWidgetStatement(block, node, after, factory, components, parentType)
  }

  /**
   * MS4-30 slice 3: a new `item { }` block of a lazy list (the inspector's "add item block"): the block on lines of its own at
   * its siblings' depth, then its statements inside it. Its `key` and `contentType` are code the author writes: a new block
   * has none.
   */
  private fun insertItemBlock(
    block: KtBlockExpression,
    node: DocNode.Widget,
    after: KtExpression?,
    factory: KtPsiFactory,
    components: dev.keliver.portal.ComponentRegistry,
  ): KtCallExpression? {
    if (node.props.isNotEmpty() || node.modifiers.isNotEmpty()) {
      bail("a new `item { }` block is written without a key or content type (add them in the source)")
      return null
    }
    val placed = place(block, after, factory) { indent -> statementOf(factory, "item {\n$indent}") } as? KtCallExpression ?: return null
    val inner = placed.lambdaArguments.firstOrNull()?.getLambdaExpression()?.bodyExpression ?: return null
    var previous: KtExpression? = null
    for (child in node.children) previous = insertStatement(inner, child, previous, factory, components, LAZY_ITEM) ?: return null
    return placed
  }

  private fun insertWidgetStatement(
    block: KtBlockExpression,
    node: DocNode,
    after: KtExpression?,
    factory: KtPsiFactory,
    components: dev.keliver.portal.ComponentRegistry,
    parentType: String?,
  ): KtExpression? = place(block, after, factory) { indent ->
    // NF5 B2: a bound field of a kind's route is spelled for the place the statement goes to.
    val dataBranch = ComposeWriteBack.routeScreen.get() == true && bindings.get()?.let { KindSyntax.inDataBranch(block, it) } == true
    val visibleKinds = (block.containingFile as? org.jetbrains.kotlin.psi.KtFile)?.let(KindSyntax::visibleNames)
    // MS4-30: a generated widget is written whole from the editor metadata (the legacy exporter does not know it).
    if (node is DocNode.Widget && node.type.startsWith("dev.keliver.compose.")) {
      val catalog = ComposeIngest.catalog()
      if (catalog.widget(node.type) != null) {
        return@place when (val r = ComposeEmitter.statement(node, indent, catalog, bindings.get(), dataBranch = dataBranch, visibleKinds = visibleKinds)) {
          is ComposeEmitter.Result.Ok -> {
            need(r.imports)
            statementOf(factory, r.text)
          }
          is ComposeEmitter.Result.No -> {
            bail(r.why)
            null
          }
        }
      }
    }
    // MS4-30: an app component's instance that holds a Compose value or a Compose modifier chain is written like a generated
    // widget's call, from the component's signature (the legacy exporter writes neither a Compose argument nor a modifier).
    // On a generated screen (the parent is a generated widget or a lazy item block) every component goes this way: the legacy
    // exporter writes a scalar-only one as a multi-line call, not as the generated widgets' one-line call.
    val onGeneratedScreen = parentType == LAZY_ITEM || parentType?.startsWith("dev.keliver.compose.") == true
    if (node is DocNode.Widget && components.spec(node.type) != null && (onGeneratedScreen || AppComponentEntry.routes(node))) {
      val routed = AppComponentEntry.routes(node)
      when (val r = ComposeEmitter.statement(node, indent, ComposeIngest.catalog(), bindings.get(), components, dataBranch, visibleKinds)) {
        is ComposeEmitter.Result.Ok -> {
          need(r.imports)
          return@place statementOf(factory, r.text)
        }
        is ComposeEmitter.Result.No -> {
          // The generated speller does not write every argument the legacy exporter does (a template, a token, a conditional,
          // arithmetic): a scalar-only instance it refuses falls back to the legacy emitter below, as before.
          if (routed) {
            bail(r.why)
            return@place null
          }
        }
      }
    }
    // P0 indent fix: the statement text is emitted re-indented to the destination depth.
    val emitted = NodeEmitter.statement(node, indent, components, parentType, bindings.get(), compact = true)
    need(emitted.imports)
    // The generated emitter imports the component's own name; a call it refused and this one wrote still needs it.
    if (node is DocNode.Widget && onGeneratedScreen) {
      components.spec(node.type)?.let { c -> c.packageName?.let { need(setOf("$it.${c.name}")) } }
    }
    statementOf(factory, emitted.text)
  }

  /**
   * Adds the statement [make] builds (given its line's indent) to [block]:
   * after [after] — and after its same-line trailing comment — or, with no
   * [after], first: at the top of the block, above any comments there (the
   * first statement's own, a section header), or after the comments of a
   * block that has only comments. A comment on the `{` line itself stays
   * there; the statement goes on the line below it.
   * Every placement carries "\n" + the destination indent.
   */
  private fun place(
    block: KtBlockExpression,
    after: KtExpression?,
    factory: KtPsiFactory,
    make: (indent: String) -> KtExpression?,
  ): KtExpression? {
    openOneLineBlock(block, factory)
    if (after != null) {
      val indent = indentOf(after)
      val stmt = make(indent) ?: return null
      // Statement first, then the whitespace before it: in an `if` block the
      // whitespace before `}` is inside the block, and a new whitespace leaf
      // added next to it merges with it (the statement then landed after `}`).
      val inserted = block.addAfter(stmt, trailingComment(after) ?: after)
      block.addBefore(factory.createWhiteSpace("\n$indent"), inserted)
      return inserted as? KtExpression
    }
    val first = block.statements.firstOrNull()
    if (first != null) {
      // At the very top of the block: right after `{` and its line break, at the
      // depth of the block's first line — above every comment there (its own,
      // and a section header set off by a blank line), never glued to one.
      // A comment on the `{` line (`Column { // header`) stays there (S-b).
      val top = generateSequence(block.lBrace?.nextSibling ?: block.firstChild) { it.nextSibling }
        .firstOrNull { it !is org.jetbrains.kotlin.com.intellij.psi.PsiWhiteSpace && !(it is org.jetbrains.kotlin.com.intellij.psi.PsiComment && !startsItsLine(it)) }
        ?: first
      val indent = indentOf(top)
      val stmt = make(indent) ?: return null
      // Raw tree inserts: PSI addBefore re-anchors next to comments and merges
      // whitespace (the statement landed on the `{` line, or after a comment).
      val inserted = rawAddBefore(block, stmt, top)
      rawAddBefore(block, factory.createWhiteSpace("\n$indent"), top)
      return inserted as? KtExpression
    }
    val lastComment = generateSequence(block.lastChild) { it.prevSibling }
      .firstOrNull { it is org.jetbrains.kotlin.com.intellij.psi.PsiComment && startsItsLine(it) }
    if (lastComment != null) {
      val indent = indentOf(lastComment)
      val stmt = make(indent) ?: return null
      val inserted = block.addAfter(stmt, lastComment)
      block.addBefore(factory.createWhiteSpace("\n$indent"), inserted)
      return inserted as? KtExpression
    }
    // An inline lambda block starts at the `{`, so indentOf(block) is empty:
    // the text before it also contains the component call. Derive the closing
    // brace indentation from that owning call instead.
    val braceIndent = block.text.substringAfterLast('\n')
      .takeWhile { it == ' ' || it == '\t' }
      .takeIf { '\n' in block.text }
      // The line the call starts on (`b.rows.forEach { row ->` starts after `b.rows.`).
      ?: owningCall(block)?.let(::lineLeadingIndent)
      ?: lineLeadingIndent(block)
    val indent = "$braceIndent  "
    val stmt = make(indent) ?: return null
    // A comment on the `{` line (`Row { // later`) stays there: the statement goes on the next line (S-b).
    val braceComment = generateSequence(block.lBrace?.nextSibling ?: block.firstChild) { it.nextSibling }
      .takeWhile {
        (it is org.jetbrains.kotlin.com.intellij.psi.PsiWhiteSpace && '\n' !in it.text) ||
          (it is org.jetbrains.kotlin.com.intellij.psi.PsiComment && !startsItsLine(it))
      }
      .lastOrNull { it is org.jetbrains.kotlin.com.intellij.psi.PsiComment }
    if (braceComment != null) {
      // Raw tree inserts (PSI addAfter adds a line break of its own): comment, "\n" + indent, the statement, then
      // the line break before `}` that follows the comment.
      val after = braceComment.nextSibling
      val inserted = if (after != null) rawAddBefore(block, stmt, after) else block.addAfter(stmt, braceComment)
      rawAddBefore(block, factory.createWhiteSpace("\n$indent"), inserted)
      // A lambda body's last line break lives outside the block.
      val below = inserted.nextSibling ?: block.nextSibling
      if (below !is org.jetbrains.kotlin.com.intellij.psi.PsiWhiteSpace || '\n' !in below.text) {
        block.addAfter(factory.createWhiteSpace("\n$braceIndent"), inserted)
      }
      return inserted as? KtExpression
    }
    val inserted = block.addAfter(stmt, block.lBrace)
    val leading = factory.createWhiteSpace("\n$indent")
    val trailing = factory.createWhiteSpace("\n$braceIndent")
    // Lambda-body whitespace lives beside the body node in Kotlin PSI, not
    // necessarily beside its first statement, so walk to the preceding leaf.
    val previous = org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil.prevLeaf(inserted)
    if (previous is org.jetbrains.kotlin.com.intellij.psi.PsiWhiteSpace) {
      previous.replace(leading)
    } else {
      block.addBefore(leading, inserted)
    }
    val next = inserted.nextSibling
    if (next is org.jetbrains.kotlin.com.intellij.psi.PsiWhiteSpace) {
      next.replace(trailing)
    } else {
      block.addAfter(trailing, inserted)
    }
    return inserted as? KtExpression
  }

  /**
   * Same ARGUMENTS, some values changed → replace just those value exprs.
   *
   * K1: a Margin prop's four wire sides are ONE argument; when only some sides
   * changed, only those sides' value texts inside the `Margin(…)` are
   * rewritten (falling back to the canonical Margin expression when the
   * author's form can't express the change). A modifier change with the same
   * modifier set rewrites only the changed modifiers' arguments inside the
   * chain; an added/removed modifier replaces just the `modifier = …` value.
   * Each edit is offset-based text surgery on one argument expression.
   */
  private fun editArgumentValues(
    call: KtCallExpression,
    parsed: DocNode.Widget,
    target: DocNode.Widget,
    factory: KtPsiFactory,
    components: dev.keliver.portal.ComponentRegistry,
    parentType: String?,
  ): Boolean {
    val margins = dev.keliver.portal.widgetSpec(target.type)
      ?.let { dev.keliver.portal.marginProps(it.props) }.orEmpty()
    fun argName(key: String) = if (key.substringBefore('.') in margins) key.substringBefore('.') else key
    val parsedArgs = parsed.props.keys.groupBy(::argName)
    val targetArgs = target.props.keys.groupBy(::argName)
    if (parsedArgs.keys != targetArgs.keys) return false
    // Canonical values come from the emitter so write-back matches a fresh export.
    val canonical = factory.createExpression(
      NodeEmitter.statementText(target.copy(children = emptyList()), "", components, parentType, bindings.get()),
    ) as? KtCallExpression ?: return false
    val newByName = canonical.valueArguments.associateBy(
      { it.getArgumentName()?.asName?.asString() },
      { it.getArgumentExpression() },
    )
    fun sourceArg(name: String) = call.valueArguments
      .firstOrNull { it.getArgumentName()?.asName?.asString() == name }
      ?.getArgumentExpression() // null = positional/absent arg — not safely surgical here
    val edits = mutableListOf<Pair<KtExpression, String>>()
    val imports = LinkedHashSet<String>()
    for (name in targetArgs.keys) {
      val keys = (parsedArgs.getValue(name) + targetArgs.getValue(name)).distinct()
      if (keys.all { parsed.props[it] == target.props[it] }) continue
      val oldExpr = sourceArg(name) ?: return false
      val canonicalText = newByName[name]?.text
      val oldValue = parsed.props[name]
      val newValue = target.props[name]
      val text = (
        if (name in margins) {
          val sideKeys = dev.keliver.portal.MARGIN_SIDES.map { "$name.$it" }
          MarginSyntax.surgical(oldExpr.text, sideValues(parsed.props, sideKeys), sideValues(target.props, sideKeys), conds.get(), ::condText)
            ?: canonicalText
        } else if (oldValue is dev.keliver.portal.document.PropValue.Conditional &&
          newValue is dev.keliver.portal.document.PropValue.Conditional
        ) {
          // K3: only the changed part — the condition, or one branch.
          ConditionalSyntax.surgical(oldExpr.text, oldValue, newValue, canonicalText, ::condText) ?: canonicalText
        } else if ((oldValue is dev.keliver.portal.document.PropValue.Template || newValue is dev.keliver.portal.document.PropValue.Template) &&
          TemplateSyntax.partsOf(oldValue) != null &&
          TemplateSyntax.partsOf(newValue) != null
        ) {
          // K4: only the template parts that changed; the rest keeps its spelling.
          TemplateSyntax.surgical(oldExpr.text, TemplateSyntax.partsOf(oldValue)!!, TemplateSyntax.partsOf(newValue)!!, ::refText) ?: canonicalText
        } else if (dev.keliver.portal.document.isArithmetic(oldValue) && dev.keliver.portal.document.isArithmetic(newValue)) {
          // K7: only the operands that changed, when the expression keeps its shape; else the whole value.
          ArithSyntax.surgical(oldExpr.text, oldValue!!, newValue!!, ::refText) ?: canonicalText
        } else if (oldValue is dev.keliver.portal.document.PropValue.IntDp && (newValue as? dev.keliver.portal.document.PropValue.Lit)?.d != null) {
          // K7: an Int used as a Dp replaced by a Dp literal keeps the author's Dp spelling.
          MarginSyntax.dpLike(if (oldValue.form == null) "0.dp" else "Dp(0.0)", newValue.d!!)
        } else if ((oldValue is dev.keliver.portal.document.PropValue.ListOf || newValue is dev.keliver.portal.document.PropValue.ListOf) &&
          ListSyntax.itemsOf(oldValue) != null &&
          ListSyntax.itemsOf(newValue) != null
        ) {
          // K4: only the list elements that changed (the list keeps its length), else the whole list.
          ListSyntax.surgical(oldExpr.text, ListSyntax.itemsOf(oldValue)!!, ListSyntax.itemsOf(newValue)!!, ::refText) ?: canonicalText
        } else {
          // A Dp keeps the author's spelling (`16.dp` stays `.dp`, `Dp(16.0)` stays Dp()).
          val v = (newValue as? dev.keliver.portal.document.PropValue.Lit)?.d
          if (v != null && MarginSyntax.parseDp(oldExpr.text) != null) MarginSyntax.dpLike(oldExpr.text, v) else canonicalText
        }
        ) ?: return false
      edits += oldExpr to text
      imports += FragmentImports.value(text)
      // K2: a token written as its reference needs its declaring object (structural).
      keys.forEach { imports += FragmentImports.token(target.props[it]) }
    }
    if (!sameModifiers(parsed.modifiers, target.modifiers)) {
      val oldExpr = sourceArg("modifier") ?: return false
      // K2: the canonical chain may reference a token the FILE cannot resolve yet
      // (its import is added below), so the target's own tokens resolve first.
      val tokens = targetTokens(target.modifiers.values, lookup.get())
      val text = ModifierChain.surgical(
        oldExpr.text,
        parsed.modifiers,
        target.modifiers,
        parentType,
        newByName["modifier"]?.text,
        tokens,
        conds.get(),
        ::condText,
      ) ?: return false
      edits += oldExpr to text
      imports += FragmentImports.chain(text, parentType, tokens, conds.get())
      target.modifiers.values.forEach { imports += FragmentImports.token(it) }
    }
    for ((oldExpr, text) in edits) {
      if (oldExpr.text != text) oldExpr.replace(factory.createExpression(text))
    }
    need(imports)
    return true
  }

  /** A lookup that knows [values]' tokens by their reference first, then the file's own resolution. */
  private fun targetTokens(values: Collection<dev.keliver.portal.document.PropValue>, file: TokenLookup?): TokenLookup {
    val own = values.filterIsInstance<dev.keliver.portal.document.PropValue.Token>().associateBy { it.ref }
    return TokenLookup { t -> own[t.trim()] ?: file?.lookup(t) }
  }

  /** `Foo(\n  a = 1,\n  b = 2,\n)` → `Foo(a = 1, b = 2)` (grammar props never hold raw newlines). */
  private fun collapseCall(text: String, factory: KtPsiFactory): String {
    // Round 5 (L4): from the parsed call — its arguments' own texts, joined, no trailing comma (was
    // `StyledBox(a = 1, b = 2, ) {`). The author's one-line list stays one line however long it
    // gets (review 7: splitting it past a width made its undo give back a different file). Only an
    // argument written over several lines keeps the exporter's one-argument-a-line form.
    val call = factory.createExpression(text) as? KtCallExpression ?: return text
    val args = call.valueArgumentList?.arguments ?: return text
    if (args.isEmpty() || args.any { '\n' in it.text }) return text
    val head = (call.calleeExpression?.text ?: return text) + (call.typeArgumentList?.text ?: "")
    return head + "(" + args.joinToString(", ") { it.text } + ")" + call.lambdaArguments.joinToString("") { " " + it.text }
  }

  /** Leading whitespace of the line [element] starts on (its splice depth). */
  private fun indentOf(element: org.jetbrains.kotlin.com.intellij.psi.PsiElement): String {
    val text = element.containingFile.text
    val off = element.textRange.startOffset
    val lineStart = text.lastIndexOf('\n', off - 1) + 1
    return text.substring(lineStart, off).takeIf { it.isBlank() } ?: ""
  }

  /** Whether nothing but whitespace stands before [element] on its line. */
  private fun startsItsLine(element: org.jetbrains.kotlin.com.intellij.psi.PsiElement): Boolean {
    val text = element.containingFile.text
    val off = element.textRange.startOffset
    val lineStart = text.lastIndexOf('\n', off - 1) + 1
    return text.substring(lineStart, off).isBlank()
  }

  private fun lineLeadingIndent(element: org.jetbrains.kotlin.com.intellij.psi.PsiElement): String {
    val text = element.containingFile.text
    val off = element.textRange.startOffset
    val lineStart = text.lastIndexOf('\n', off - 1) + 1
    return text.substring(lineStart, off).takeWhile { it == ' ' || it == '\t' }
  }

  /** Adds [element] (detached from wherever it was made) to [parent] before [anchor], as is; returns it in place. */
  private fun rawAddBefore(
    parent: org.jetbrains.kotlin.com.intellij.psi.PsiElement,
    element: org.jetbrains.kotlin.com.intellij.psi.PsiElement,
    anchor: org.jetbrains.kotlin.com.intellij.psi.PsiElement,
  ): org.jetbrains.kotlin.com.intellij.psi.PsiElement {
    val node = element.node
    parent.node.addChild(node, anchor.node)
    return node.psi
  }

  /**
   * MS4-30 slice 3 (U70): a block whose first statement stands on its `{` line (`item { Text("A") }`) is opened onto lines of
   * its own before a statement is placed in it: its statements one indent step deeper than the line of its call, its `}` on a
   * line of its own. Without it the new statement took the indent of a line that does not start with it: column 0. Only
   * whitespace changes, so every statement keeps its PSI. (An undo does not close the block onto one line again: the file
   * reads back as the document, but that block's layout keeps its new lines.)
   */
  private fun openOneLineBlock(block: KtBlockExpression, factory: KtPsiFactory) {
    val first = block.statements.firstOrNull() ?: return
    if (startsItsLine(first)) return
    val call = owningCall(block)
    val outer = call?.let(::lineLeadingIndent) ?: lineLeadingIndent(block)
    // One step: the call's indent beyond the line of the block that holds the call (two spaces when that says nothing).
    val holder = call?.let { org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil.getParentOfType(it, KtBlockExpression::class.java) }
    val holderIndent = holder?.let { h -> owningCall(h)?.let(::lineLeadingIndent) ?: (h.parent as? org.jetbrains.kotlin.psi.KtDeclaration)?.let(::lineLeadingIndent) }
    val step = holderIndent?.takeIf { outer.startsWith(it) }?.let { outer.removePrefix(it) }?.takeIf { it.isNotEmpty() } ?: "  "
    val before = org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil.prevLeaf(first)
    if (before is org.jetbrains.kotlin.com.intellij.psi.PsiWhiteSpace) {
      before.replace(factory.createWhiteSpace("\n$outer$step"))
    } else {
      rawAddBefore(block, factory.createWhiteSpace("\n$outer$step"), first)
    }
    val last = block.statements.last()
    val after = org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil.nextLeaf(trailingComment(last) ?: last)
    when {
      after is org.jetbrains.kotlin.com.intellij.psi.PsiWhiteSpace -> if ('\n' !in after.text) after.replace(factory.createWhiteSpace("\n$outer"))
      else -> block.node.addChild(factory.createWhiteSpace("\n$outer").node, null)
    }
  }

  private fun owningCall(block: KtBlockExpression): KtCallExpression? {
    var current = block.parent
    while (current != null && current !is KtCallExpression) current = current.parent
    return current as? KtCallExpression
  }

  private fun deleteStatement(stmt: KtExpression) {
    // Remove the statement (PSI trims surrounding whitespace on delete).
    stmt.delete()
  }

  /**
   * [text] as ONE statement (an expression or a declaration — RawCode may be
   * `val x = …`), or null when it is not exactly one statement with nothing
   * else (a trailing comment is not part of a statement).
   */
  internal fun statementOf(factory: KtPsiFactory, text: String): KtExpression? {
    val block = runCatching { factory.createBlock(text) }.getOrNull() ?: return null
    val stmt = block.statements.singleOrNull() ?: return null
    val others = generateSequence(block.lBrace?.nextSibling) { it.nextSibling }
      .takeWhile { it != block.rBrace }
      .filter { it != stmt && it !is org.jetbrains.kotlin.com.intellij.psi.PsiWhiteSpace }
    if (others.any()) return null
    if (stmt.text != text.trim()) return null
    return stmt
  }
}
