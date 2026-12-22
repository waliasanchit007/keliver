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

import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtDotQualifiedExpression
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtLambdaExpression
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtProperty

/**
 * NF5 B2 (S9): a kind declaration in a screen file, `val OrderKind = KeliverNavKind.simple(…) { route -> OrderScreen(route) }`
 * (docs/nf5-b2/DESIGN.md 1.2), read as the top-level construct it is. The editor edits the screen the content lambda
 * calls ([contentFunction]); every other argument of the declaration is kept as written, and the write-back refuses an edit
 * that would change the declaration ([KindSyntax.guard]).
 */
data class KindDeclaration(
  /** The declared property (`OrderKind`). */
  val property: String,
  /** The argument names in the order written (`id`, `match`, …): a reorder is a change. */
  val arguments: List<String>,
  /** The `id` argument when it is a plain string literal. */
  val id: String?,
  /** The `@Composable` the content lambda calls with its parameter and nothing else; null when it is not that shape ([why] says). */
  val contentFunction: String?,
  /** Why the content is not a screen the editor reads, or null. */
  val why: String?,
  /** The declaration's source text, as written (the write-back keeps it byte for byte). */
  internal val text: String,
)

internal object KindSyntax {
  /** The kind declarations a file makes at its top level, in order. */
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
    val (fn, why) = contentCall(lambda)
    return KindDeclaration(name, args, id, fn, why, p.text)
  }

  /** `{ route -> F(route) }`: the one shape the editor reads; any other content stays code, and says why. */
  private fun contentCall(lambda: KtLambdaExpression?): Pair<String?, String?> {
    if (lambda == null) return null to "the kind has no content lambda"
    val param = lambda.valueParameters.singleOrNull()?.name
      ?: return null to "the content lambda does not name its route parameter (`{ route -> OrderScreen(route) }`)"
    val st = lambda.bodyExpression?.statements?.singleOrNull()
      ?: return null to "the content is not one call of a screen composable (`{ $param -> OrderScreen($param) }`): it stays code"
    val call = st as? KtCallExpression
      ?: return null to "the content is not one call of a screen composable (`{ $param -> OrderScreen($param) }`): it stays code"
    val callee = call.calleeExpression?.text
    val onlyRoute = call.valueArguments.singleOrNull()?.let { it.getArgumentName() == null && it.getArgumentExpression()?.text?.trim() == param } == true
    if (callee == null || !onlyRoute || call.lambdaArguments.isNotEmpty()) {
      return null to "the content calls `${st.text.take(60)}`: the editor reads a screen that takes the route itself (`$param -> $callee($param)`)"
    }
    return callee to null
  }

  /** The `@Composable` function the file's kind content names, when the file declares it. */
  fun contentScreen(file: KtFile): KtNamedFunction? {
    val names = declarations(file).mapNotNull { it.contentFunction }
    return names.firstNotNullOfOrNull { n ->
      file.declarations.filterIsInstance<KtNamedFunction>().firstOrNull { f -> f.name == n && f.isComposable() }
    }
  }

  fun KtNamedFunction.isComposable(): Boolean = annotationEntries.any { it.shortName?.asString() == "Composable" }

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
