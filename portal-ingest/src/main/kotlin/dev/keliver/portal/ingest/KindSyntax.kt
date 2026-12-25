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

import org.jetbrains.kotlin.com.intellij.psi.PsiElement
import org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtDotQualifiedExpression
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtIfExpression
import org.jetbrains.kotlin.psi.KtLambdaExpression
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtProperty

/**
 * NF5 B2 (S9): a kind declaration in a screen file, `val OrderKind = KeliverNavKind.simple(…) { route -> OrderScreen(route) }`
 * (docs/nf5-b2/DESIGN.md 1.2), read as the top-level construct it is. The editor edits the screen the content lambda
 * calls ([contentFunction]); every other argument of the declaration is kept as written, and the write-back refuses an edit
 * that would change the declaration ([KindSyntax.guard]).
 */
internal data class KindDeclaration(
  /** The declared property (`OrderKind`). */
  val property: String,
  /** The argument names in the order written (`id`, `match`, …): a reorder is a change. */
  val arguments: List<String>,
  /** The `id` argument when it is a plain string literal. */
  val id: String?,
  /**
   * The composable the content lambda is ONE call of, whatever its arguments (`{ route -> F(route) }`, `{ F(it) }`,
   * `{ route -> F(route?.userId) }`); null when the content is not such a call ([why] says). It is the screen only when the file
   * declares it ([KindSyntax.screenKind]).
   */
  val contentFunction: String?,
  /** The content lambda's parameter: `route`, or `it` when it names none. */
  val routeParam: String? = null,
  /** The call's arguments as written, `(name or null, text)` in order, without a trailing lambda. */
  val callArguments: List<Pair<String?, String>> = emptyList(),
  /** Why the content is not a call of a screen the editor reads, or null. */
  val why: String?,
  /** The declaration's source text, as written (the write-back keeps it byte for byte). */
  val text: String,
) {
  /** Whether the call passes the route whole, as the argument that binds [screen]'s FIRST parameter. */
  fun passesRouteWhole(screen: KtNamedFunction): Boolean {
    val first = screen.valueParameters.firstOrNull()?.name ?: return false
    return callArguments.withIndex().any { (i, a) ->
      a.second == routeParam && (if (a.first == null) i == 0 else a.first == first)
    }
  }
}

/** NF5 B2: the kind declarations the recognized file makes at its top level, kept as written by write-back. */
internal val Recognized.kinds: List<KindDeclaration> get() = file?.let(KindSyntax::declarations).orEmpty()

internal object KindSyntax {
  /** The kind declarations a file makes at its top level, in order. */
  /**
   * The kind names [file] itself makes visible: its own declarations and its imports (an alias counts under its alias). A row
   * marked `revealsPrepared(Name)` written into [file] compiles only when `Name` is one of them (the opt-in import and
   * `@OptIn` of the kind's own API are the author's, as for any other use).
   */
  fun visibleNames(file: KtFile): Set<String> =
    declarations(file).map { it.property }.toSet() +
      file.importDirectives.mapNotNull { d -> d.aliasName ?: d.importedFqName?.shortName()?.asString() }

  fun declarations(file: KtFile): List<KindDeclaration> = file.declarations.filterIsInstance<KtProperty>().mapNotNull(::declaration)

  private fun declaration(p: KtProperty): KindDeclaration? {
    val name = p.name ?: return null
    val init = p.initializer ?: return null
    val call = (init as? KtDotQualifiedExpression)?.let { q ->
      if (q.receiverExpression.text != "KeliverNavKind") return null
      q.selectorExpression as? KtCallExpression
    } ?: return null
    if (call.calleeExpression?.text != "simple") return null
    val args = call.valueArguments.filter { it.getArgumentName() != null }.mapNotNull { it.getArgumentName()?.asName?.asString() }
    val id = call.valueArguments.firstOrNull { it.getArgumentName()?.asName?.asString() == "id" }
      ?.getArgumentExpression()?.text?.trim()
      ?.let { dev.keliver.portal.parseKotlinStringLiteral(it) }
    val lambda = call.lambdaArguments.singleOrNull()?.getLambdaExpression()
    val content = contentCall(lambda)
    return KindDeclaration(name, args, id, content.function, content.param, content.args, content.why, p.text)
  }

  private class Content(
    val function: String?,
    val param: String?,
    val args: List<Pair<String?, String>>,
    val why: String?,
  )

  /**
   * The content lambda is ONE call of a composable (any arguments, named ones and a trailing lambda too): that function is the
   * kind's screen. Any other content (several statements, an inline `Column { … }`, a dotted call) stays code and says why.
   */
  private fun contentCall(lambda: KtLambdaExpression?): Content {
    fun no(why: String) = Content(null, null, emptyList(), why)
    if (lambda == null) return no("the kind has no content lambda")
    if (lambda.valueParameters.size > 1) return no("the content lambda takes one parameter, the route")
    val param = lambda.valueParameters.singleOrNull()?.name ?: "it"
    val st = lambda.bodyExpression?.statements?.singleOrNull()
      ?: return no("the content is not one call of a screen composable (`{ $param -> OrderScreen($param) }`): it stays code")
    val call = st as? KtCallExpression
      ?: return no("the content is not one call of a screen composable (`{ $param -> OrderScreen($param) }`): it stays code")
    val callee = (call.calleeExpression as? KtNameReferenceExpression)?.getReferencedName()
      ?: return no("the content calls `${st.text.take(60)}`, which is not a plain composable name")
    val args = call.valueArgumentList?.arguments.orEmpty().map { it.getArgumentName()?.asName?.asString() to (it.getArgumentExpression()?.text?.trim() ?: "") }
    return Content(callee, param, args, null)
  }

  /** The kind and `@Composable` it calls, when the file declares that composable: the first kind that does. */
  fun screenKind(file: KtFile): Pair<KindDeclaration, KtNamedFunction>? = declarations(file).firstNotNullOfOrNull { k ->
    val n = k.contentFunction ?: return@firstNotNullOfOrNull null
    file.declarations.filterIsInstance<KtNamedFunction>().firstOrNull { f -> f.name == n && f.isComposable() }?.let { k to it }
  }

  /**
   * The screen of a file that declares a kind: the composable its content is a call of. Null when no kind's content is such a
   * call of a function the file declares: the editor then shows NO screen for the file (the content composes inline code or
   * calls a screen elsewhere, so the first `@Composable` would be a guess at best).
   */
  fun contentScreen(file: KtFile): KtNamedFunction? = screenKind(file)?.second

  /** Why [file], which declares kinds, has no screen the editor reads; null when it has one or declares no kind. */
  fun noScreenWhy(file: KtFile): String? {
    val kinds = declarations(file)
    if (kinds.isEmpty() || screenKind(file) != null) return null
    return kinds.joinToString("; ") { k ->
      k.why ?: "`${k.property}`'s content calls `${k.contentFunction}`, which this file does not declare as a @Composable"
    }
  }

  /**
   * Whether [e] stands in the DATA branch of a test of [route] (`if (route == null) … else { HERE }`, or the first branch of
   * `if (route != null) { HERE }`): the one place where the smart-cast `route.x` compiles, and so the one place it is read and
   * written. Everywhere else a bound field is `route?.x ?: ""`. The reader and the writer both ask this of the same PSI.
   */
  fun inDataBranch(e: PsiElement, route: String): Boolean {
    var p: PsiElement? = e.parent
    while (p != null && p !is KtNamedFunction && p !is KtFile) {
      if (p is KtIfExpression) {
        val c = p.condition?.text?.filterNot { it.isWhitespace() }
        val data = when (c) {
          "$route==null" -> p.`else`
          "$route!=null" -> p.then
          else -> null
        }
        if (data != null && PsiTreeUtil.isAncestor(data, e, false)) return true
      }
      p = p.parent
    }
    return false
  }

  fun KtNamedFunction.isComposable(): Boolean = annotationEntries.any { it.shortName?.asString() == "Composable" }

  /** The top-level `@Composable` functions a file is read for: without its previews (`@Preview`, `@PreviewLightDark`, …), unless it has nothing else. */
  fun KtFile.composables(): List<KtNamedFunction> {
    val all = declarations.filterIsInstance<KtNamedFunction>().filter { it.isComposable() }
    return all.filter { f -> f.annotationEntries.none { it.shortName?.asString().orEmpty().startsWith("Preview") } }.ifEmpty { all }
  }

  /**
   * Null when [after] declares the kinds [before] declared, each as written and in the same order; else why not. A
   * write-back that lost, reordered or rewrote a declaration is refused: its other arguments are the author's.
   */
  fun guard(before: List<KindDeclaration>, after: List<KindDeclaration>): String? {
    if (before.isEmpty() && after.isEmpty()) return null
    if (before.map { it.property } != after.map { it.property }) {
      return "the edit would drop or reorder a kind declaration (${before.joinToString { it.property }} became ${after.joinToString { it.property }})"
    }
    before.zip(after).forEach { (b, a) ->
      if (b.arguments != a.arguments) return "the edit would reorder or change the arguments of the kind `${b.property}`"
      if (b.text != a.text) return "the edit would change the kind declaration `${b.property}`"
    }
    return null
  }
}
