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
@file:OptIn(CoreEnvironmentDeprecation::class)

package dev.keliver.compose.generator

import java.io.File
import java.util.zip.ZipFile
import org.jetbrains.kotlin.CoreEnvironmentDeprecation
import org.jetbrains.kotlin.cli.create
import org.jetbrains.kotlin.cli.jvm.compiler.EnvironmentConfigFiles
import org.jetbrains.kotlin.cli.jvm.compiler.KotlinCoreEnvironment
import org.jetbrains.kotlin.com.intellij.openapi.util.Disposer
import org.jetbrains.kotlin.config.CompilerConfiguration
import org.jetbrains.kotlin.kdoc.parser.KDocKnownTag
import org.jetbrains.kotlin.psi.KtClassOrObject
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtObjectDeclaration
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtPsiFactory
import org.jetbrains.kotlin.psi.psiUtil.collectDescendantsOfType

/**
 * Reads the sources jars (docs/COMPOSE_GENERATOR_DESIGN.md §1): each parameter's default
 * expression as written, whether the function is `@Composable`, its KDoc, and the file's imports
 * (so a copied default expression can be imported on both sides).
 */
class SourceReader(sourceJars: List<File>) {
  /** A call by a bare name that starts in lower case (`inputFieldColors()`). */
  private val OWN_CALL = Regex("""(?<![.\w])([a-z][A-Za-z0-9_]*)\s*\(""")

  private val factory: KtPsiFactory by lazy {
    val env = KotlinCoreEnvironment.createForProduction(
      Disposer.newDisposable(),
      CompilerConfiguration.create(),
      EnvironmentConfigFiles.JVM_CONFIG_FILES,
    )
    KtPsiFactory(env.project)
  }

  /** Source entries by package path, common source sets first. */
  private val byPackage: Map<String, List<Pair<ZipFile, String>>> = sourceJars.flatMap { jar ->
    val zip = ZipFile(jar)
    zip.entries().asSequence().filter { it.name.endsWith(".kt") }.map { zip to it.name }.toList()
  }.groupBy { (_, name) -> name.substringAfter('/').substringBeforeLast('/', "") }
    .mapValues { (_, list) -> list.sortedBy { (_, n) -> if (n.startsWith("commonMain/")) 0 else 1 } }

  private val parsed = mutableMapOf<String, KtFile>()

  fun complete(decl: DeclInfo) {
    val files = byPackage[decl.pkg.replace('.', '/')] ?: error("${decl.spec}: no sources for ${decl.pkg}")
    for ((zip, name) in files) {
      val file = parsed.getOrPut(name) {
        factory.createFile(name.substringAfterLast('/'), zip.getInputStream(zip.getEntry(name)).use { it.readBytes().decodeToString() })
      }
      val fn = file.collectDescendantsOfType<KtNamedFunction>().firstOrNull { f ->
        f.name == decl.name &&
          f.valueParameters.map { it.name } == decl.params.map { it.name } &&
          f.valueParameters.zip(decl.params).all { (kp, p) -> kp.typeReference?.text?.let { sameType(it, p.type) } ?: true } &&
          // MS4-18 remainder: an object-member widget is a plain member of its object (no receiver).
          (
            decl.objectOwner?.let { o -> (f.parent.parent as? KtClassOrObject)?.name == o && f.receiverTypeReference == null }
              // MS4-17h (§40): a member of a scope class, which the guest declares in the scope's mirror (no receiver of its own).
              ?: decl.receiver?.takeIf { decl.isScopeMember }?.let { r -> (f.parent.parent as? KtClassOrObject)?.name == r.simpleName && f.receiverTypeReference == null } ?: (
              (decl.owner == null && f.parent is KtFile || decl.owner != null && (f.parent.parent as? KtClassOrObject)?.name == decl.owner) &&
                (decl.receiver == null || f.receiverTypeReference != null) &&
                // An extension widget (`ColumnScope.AnimatedVisibility`) by its receiver; a plain one has none.
                (decl.widgetReceiver?.let { r -> f.receiverTypeReference?.text?.substringAfterLast('.') == r.simpleName } ?: (decl.receiver != null || f.receiverTypeReference == null))
              )
            )
      } ?: continue
      decl.isComposable = fn.annotationEntries.any { it.shortName?.asString() == "Composable" }
      fn.annotationEntries.firstOrNull { it.shortName?.asString() == "Deprecated" }?.let { d ->
        val args = d.valueArguments
        val level = args.firstOrNull { it.getArgumentName()?.asName?.asString() == "level" }
          ?.getArgumentExpression()?.text?.substringAfterLast('.')
        decl.deprecation = level ?: "WARNING"
        decl.deprecationMessage = (args.firstOrNull { it.getArgumentName()?.asName?.asString() == "message" } ?: args.firstOrNull { it.getArgumentName() == null })
          ?.getArgumentExpression()?.text?.let(::stringLiteral)
      }
      decl.kdoc = fn.docComment?.getDefaultSection()?.getContent()?.trim()?.let(::firstSentence)
      decl.params.zip(fn.valueParameters).forEach { (p, kp) ->
        p.defaultText = kp.defaultValue?.text?.replace(Regex("\\s+"), " ")
        // `@param` tags are children of the doc's default section.
        p.kdoc = kp.name?.let { n -> fn.docComment?.getDefaultSection()?.findTagsByName(KDocKnownTag.PARAM.name.lowercase())?.firstOrNull { it.getSubjectName() == n } }
          ?.getContent()?.trim()?.takeIf { it.isNotEmpty() }?.let(::firstSentence)
      }
      decl.imports = imports(file) + ownCalls(decl, fn)
      // An opt-in marker is a `@Experimental…Api` annotation (Compose's convention for `@RequiresOptIn` markers).
      decl.optIns = fn.annotationEntries.mapNotNull { a -> a.shortName?.asString()?.takeIf { it.startsWith("Experimental") && it.endsWith("Api") } }
        // Not imported means declared in the composable's own package.
        .map { n -> decl.imports[n] ?: "${decl.pkg}.$n" }.distinct().sorted()
      decl.sourcePath = name
      return
    }
    error("${decl.spec}: not found in the sources")
  }

  private fun parsedFiles(pkg: String): List<KtFile> =
    byPackage[pkg.replace('.', '/')].orEmpty().map { (zip, name) ->
      parsed.getOrPut(name) {
        factory.createFile(name.substringAfterLast('/'), zip.getInputStream(zip.getEntry(name)).use { it.readBytes().decodeToString() })
      }
    }

  /** An object property in the sources (`ButtonDefaults.shape`), with its file's imports. */
  fun property(ownerFq: String, name: String): SourceProperty? {
    val pkg = packageOf(ownerFq)
    val owner = ownerFq.removePrefix("$pkg.")
    for (file in parsedFiles(pkg)) {
      val obj = file.collectDescendantsOfType<KtClassOrObject>().firstOrNull { it.name == owner } ?: continue
      val p = obj.declarations.filterIsInstance<KtProperty>().firstOrNull { it.name == name } ?: continue
      val composable = p.getter?.annotationEntries.orEmpty().any { it.shortName?.asString() == "Composable" } ||
        p.annotationEntries.any { it.shortName?.asString() == "Composable" && it.useSiteTarget?.text == "get" }
      // MS4-45c (rv-417 M2): the property's own `@Deprecated`, as a function's is read above (level, message, `ReplaceWith`).
      val deprecated = p.annotationEntries.firstOrNull { it.shortName?.asString() == "Deprecated" }?.let { d ->
        val args = d.valueArguments
        val level = args.firstOrNull { it.getArgumentName()?.asName?.asString() == "level" }?.getArgumentExpression()?.text?.substringAfterLast('.')
        val message = (args.firstOrNull { it.getArgumentName()?.asName?.asString() == "message" } ?: args.firstOrNull { it.getArgumentName() == null })
          ?.getArgumentExpression()?.text?.let(::stringLiteral)
        val replace = (args.firstOrNull { it.getArgumentName()?.asName?.asString() == "replaceWith" } ?: args.getOrNull(1)?.takeIf { it.getArgumentName() == null })
          ?.getArgumentExpression()?.text?.let { Regex("""ReplaceWith\(\s*("(?:[^"\\]|\\.)*")""").find(it)?.groupValues?.get(1) }?.let(::stringLiteral)
        PropertyDeprecation(level ?: "WARNING", message, replace)
      }
      return SourceProperty(composable, imports(file), p.initializer?.text ?: p.getter?.bodyExpression?.text, deprecated)
    }
    return null
  }

  /**
   * The default expressions of any declaration by parameter name, with its file's imports (taken from
   * #312, docs/COMPOSE_GENERIC_MECHANISMS.md). [owner] is null (top level), a class or interface
   * (`DrawScope`, with [name] `<init>` for a constructor), or a companion (`Brush.Companion`).
   */
  fun defaultsOf(pkg: String, owner: String?, name: String, paramNames: List<String>, paramTypes: List<TypeRef>? = null): Pair<Map<String, String?>, Map<String, String>>? {
    // Same names are not enough: a hidden overload (TextStyle's) can share them with other types.
    fun same(ps: List<org.jetbrains.kotlin.psi.KtParameter>) = ps.map { it.name } == paramNames &&
      (paramTypes == null || ps.zip(paramTypes).all { (kp, t) -> kp.typeReference?.text?.let { txt -> sameType(txt, t) && txt.trim().endsWith("?") == t.nullable } ?: true })
    for (file in parsedFiles(pkg)) {
      val params: List<org.jetbrains.kotlin.psi.KtParameter>? = if (owner == null) {
        file.declarations.filterIsInstance<KtNamedFunction>().firstOrNull { f -> f.name == name && same(f.valueParameters) }?.valueParameters
      } else {
        val cls = file.collectDescendantsOfType<KtClassOrObject>().firstOrNull { it.name == owner.substringBefore(".Companion") } ?: continue
        when {
          owner.endsWith(".Companion") -> cls.companionObjects.firstOrNull()?.declarations?.filterIsInstance<KtNamedFunction>()
            ?.firstOrNull { f -> f.name == name && same(f.valueParameters) }?.valueParameters
          name == "<init>" -> (listOfNotNull(cls.primaryConstructor) + cls.secondaryConstructors)
            .firstOrNull { c -> same(c.valueParameters) }?.valueParameters
          else -> cls.declarations.filterIsInstance<KtNamedFunction>()
            .firstOrNull { f -> f.name == name && same(f.valueParameters) }?.valueParameters
        }
      }
      if (params != null) return params.associate { it.name!! to it.defaultValue?.text?.replace(Regex("\\s+"), " ") } to imports(file)
    }
    return null
  }

  /**
   * The functions of [decl]'s own object its defaults call by their bare name (`SearchBarDefaults.InputField(colors = inputFieldColors())`):
   * the host writes the default outside the object, so it imports them.
   */
  private fun ownCalls(decl: DeclInfo, fn: KtNamedFunction): Map<String, String> {
    val owner = (fn.parent.parent as? KtObjectDeclaration)?.takeIf { !it.isCompanion() } ?: return emptyMap()
    val called = decl.params.mapNotNull { it.defaultText }.flatMap { text -> OWN_CALL.findAll(text).map { it.groupValues[1] } }.toSet()
    return owner.declarations.filterIsInstance<KtNamedFunction>().mapNotNull { it.name }.filter { it in called }
      .associateWith { "${decl.pkg}.${owner.name}.$it" }
  }

  private fun imports(file: KtFile): Map<String, String> = file.importDirectives.mapNotNull { d ->
    val fq = d.importedFqName?.asString() ?: return@mapNotNull null
    (d.aliasName ?: fq.substringAfterLast('.')) to fq
  }.toMap()
}

class SourceProperty(val composableGetter: Boolean, val imports: Map<String, String>, val initializer: String?, val deprecated: PropertyDeprecation? = null)

/** A property's `@Deprecated`: [level] is `WARNING`, `ERROR` or `HIDDEN`; [replaceWith] is the `ReplaceWith` expression, if any. */
data class PropertyDeprecation(val level: String, val message: String?, val replaceWith: String?)

/** The text of a Kotlin string literal expression (concatenations joined), without quotes. */
internal fun stringLiteral(expr: String): String =
  Regex("\"((?:[^\"\\\\]|\\\\.)*)\"").findAll(expr).joinToString("") { it.groupValues[1] }.replace(Regex("\\s+"), " ")

internal fun firstSentence(text: String): String {
  val flat = text.replace(Regex("\\s+"), " ")
  val end = flat.indexOf(". ")
  return if (end < 0) flat.removeSuffix(".") + "." else flat.substring(0, end + 1)
}

/** Whether a source type text names [t] (by simple name, ignoring annotations and nullability). */
internal fun sameType(text: String, t: TypeRef): Boolean {
  val clean = text.replace(Regex("@[A-Za-z.]+(\\([^)]*\\))?\\s*"), "").trim().removeSuffix("?").trim()
  if (t.isFunction) return "->" in clean
  return clean.substringBefore('<').substringAfterLast('.') == t.simpleName || clean.startsWith("(")
}
