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
 * A Kotlin type as Compose declares it. [fq] is the classifier with nested classes joined by '.'
 * (`androidx.compose.ui.Alignment.Vertical`); a function type is `kotlin.FunctionN` with its
 * parameter types then its return type in [args], [receiver] for an extension function type.
 */
data class TypeRef(
  val fq: String,
  val nullable: Boolean = false,
  val args: List<TypeRef> = emptyList(),
  val composable: Boolean = false,
  val receiver: TypeRef? = null,
  val suspend: Boolean = false,
) {
  val isFunction: Boolean get() = fq.startsWith("kotlin.Function") || fq.startsWith("kotlin.coroutines.SuspendFunction")
  val functionParams: List<TypeRef> get() = if (isFunction) args.dropLast(1) else emptyList()
  val functionReturn: TypeRef? get() = if (isFunction) args.last() else null
  val simpleName: String get() = fq.substringAfterLast('.')

  /**
   * A function type's argument names as Compose declares them (`(newValue: String) -> Unit`), parallel to [functionParams],
   * null where the declaration names none. Kept out of the constructor so it is not part of equality or [canonical]:
   * a name changes no lock key (MS4-34 slice 2b).
   */
  var functionParamNames: List<String?> = emptyList()

  /** The canonical form used in lock keys: stable, readable, independent of imports. */
  fun canonical(): String = buildString {
    if (isFunction) {
      if (composable) append("@Composable ")
      if (suspend) append("suspend ")
      receiver?.let { append(it.canonical()).append('.') }
      append(functionParams.joinToString(",", "(", ")") { it.canonical() })
      append("->").append(functionReturn!!.canonical())
    } else {
      append(fq)
      if (args.isNotEmpty()) append(args.joinToString(",", "<", ">") { it.canonical() })
    }
  }.let { if (nullable) (if (isFunction) "($it)?" else "$it?") else it }
}

data class ParamInfo(
  val name: String,
  val type: TypeRef,
  val hasDefault: Boolean,
  /** The default expression's source text, from the sources jar. */
  var defaultText: String? = null,
  /**
   * MS4-17f: the host's text where it differs from [defaultText] (a `defaultOverrides` entry's `;host:` part). The host's renderer has no
   * local for a slot (`label`), only its presence flag, so a default that asks "is there a label" says it differently there.
   */
  var hostDefaultText: String? = null,
  /**
   * U86: Compose's default is internal and there is no public text for it (`DropdownMenu`'s `DefaultMenuProperties`): the host leaves the
   * argument out of its call when the guest sent none (a `defaultOverrides` entry's `;host:omit`), so Compose's own default applies.
   */
  var hostOmitsDefault: Boolean = false,
  /** The KDoc's `@param` text for this parameter, first sentence (MS4-10), from the sources jar. */
  var kdoc: String? = null,
)

enum class DeclKind { WIDGET, MODIFIER, SCOPED_MODIFIER }

data class DeclInfo(
  /** The spec from the config, as written. */
  val spec: String,
  val pkg: String,
  val name: String,
  /** A scope interface (`RowScope`) for a member modifier, else null. */
  val owner: String?,
  val receiver: TypeRef?,
  val params: List<ParamInfo>,
  val returns: TypeRef,
  val isInline: Boolean,
  var isComposable: Boolean = false,
  var kdoc: String? = null,
  /** Simple name → fully qualified name, from the source file's imports. */
  var imports: Map<String, String> = emptyMap(),
  var sourcePath: String? = null,
  /** Compose's `@Deprecated` level (`WARNING`, `ERROR`, `HIDDEN`) on this declaration, or null. */
  var deprecation: String? = null,
  var deprecationMessage: String? = null,
  /**
   * Compose's opt-in markers on this declaration (`androidx.compose.material3.ExperimentalMaterial3Api`):
   * a caller must opt in to them (MS4-10), fully qualified: through the file's imports, else the
   * declaration's own package. Detected by naming convention (`Experimental*Api` on the function).
   */
  var optIns: List<String> = emptyList(),
) {
  /** Kept in the jar for binary compatibility only: callers cannot see it (design §3). */
  val isHidden: Boolean get() = deprecation == "HIDDEN"

  val kind: DeclKind
    get() = when {
      returns.fq == MODIFIER && owner != null -> DeclKind.SCOPED_MODIFIER
      returns.fq == MODIFIER -> DeclKind.MODIFIER
      else -> DeclKind.WIDGET
    }

  /** The lock key: package, owner, name and the full parameter list with types. */
  val key: String
    get() = buildString {
      append(pkg).append('/')
      owner?.let { append(it).append('#') }
      widgetReceiver?.let { append(it.simpleName).append('.') }
      objectOwner?.let { append(it).append('.') }
      append(name)
      append(params.joinToString(",", "(", ")") { "${it.name}:${it.type.canonical()}" })
    }

  /**
   * A widget that is an extension of a scope (`ColumnScope.AnimatedVisibility`, Gate B-e): its stub
   * is an extension of the guest's scope, and its renderer calls the receiver-less overload with
   * this overload's defaults (in Compose those overloads differ only in their default arguments).
   */
  val widgetReceiver: TypeRef? get() = receiver?.takeIf { returns.fq != MODIFIER && objectOwner == null }

  /** The object's fully qualified name for an object-member widget, else null. */
  val objectOwnerFq: String? get() = objectOwner?.let { "$pkg.$it" }

  /**
   * MS4-17b (design §31): set by [ApiReader.find] when this widget extends a scope and Compose has no receiver-less
   * overload with the same parameters (`SingleChoiceSegmentedButtonRowScope.SegmentedButton`, `RowScope.NavigationBarItem`,
   * `TooltipScope.PlainTooltip`), unlike `ColumnScope.AnimatedVisibility`, whose plain overload the renderer calls.
   */
  var needsScope: Boolean = false

  /**
   * MS4-17h (design §40): the widget is a MEMBER of its scope class (`ExposedDropdownMenuBoxScope.ExposedDropdownMenu`; the spec
   * `pkg.Scope#name(…)`), not an extension of it: the guest declares it in the scope's mirror, so a call needs no import, and the
   * host calls it on the real scope as a member. [receiver] is the scope.
   */
  var isScopeMember: Boolean = false

  /**
   * MS4-18 remainder (design §32): the simple name of the `object` this widget is a composable MEMBER of
   * (`PullToRefreshDefaults.Indicator`, spec `pkg.PullToRefreshDefaults#Indicator(…)`), or null. The guest declares the member in an
   * object of the same name (so a call reads as Compose's), and the host calls `Owner.name(…)`.
   */
  var objectOwner: String? = null

  /** The scope whose real host object the renderer is called on (§31), or null for every other declaration. */
  val scopeReceiver: TypeRef? get() = widgetReceiver?.takeIf { needsScope }

  /** The guest's package for this declaration: `dev.keliver.` + the package without `androidx.`. */
  val mirrorPkg: String get() = mirrorPackage(pkg)
}

const val MODIFIER = "androidx.compose.ui.Modifier"

fun mirrorPackage(pkg: String): String = "dev.keliver." + pkg.removePrefix("androidx.")

fun mirrorFq(fq: String): String = when {
  fq.startsWith("kotlin.") -> fq
  // A companion member of the recorded `DrawScope` (`DrawScope.Companion.DefaultFilterQuality`, a copied default): the screen's
  // `DrawScope` is a typealias of the generated interface, and an import cannot go through an alias, so the import names the interface.
  fq.startsWith("androidx.compose.ui.graphics.drawscope.DrawScope.Companion.") ->
    "dev.keliver.calls.compose.ui.graphics.drawscope.DrawScope.Companion." + fq.removePrefix("androidx.compose.ui.graphics.drawscope.DrawScope.Companion.")
  else -> {
    // Split the package from the (possibly nested) class name: package segments start lower case.
    val parts = fq.split('.')
    val firstClass = parts.indexOfFirst { it.first().isUpperCase() }.let { if (it < 0) parts.size - 1 else it }
    mirrorPackage(parts.take(firstClass).joinToString(".")) + "." + parts.drop(firstClass).joinToString(".")
  }
}

/** The package of a (possibly nested) class name. */
fun packageOf(fq: String): String {
  val parts = fq.split('.')
  val firstClass = parts.indexOfFirst { it.first().isUpperCase() }.let { if (it < 0) parts.size - 1 else it }
  return parts.take(firstClass).joinToString(".")
}
