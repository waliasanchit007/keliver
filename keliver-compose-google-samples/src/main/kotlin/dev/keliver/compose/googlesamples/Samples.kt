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

package dev.keliver.compose.googlesamples

import java.io.File
import org.jetbrains.kotlin.CoreEnvironmentDeprecation
import org.jetbrains.kotlin.cli.create
import org.jetbrains.kotlin.cli.jvm.compiler.EnvironmentConfigFiles
import org.jetbrains.kotlin.cli.jvm.compiler.KotlinCoreEnvironment
import org.jetbrains.kotlin.com.intellij.openapi.util.Disposer
import org.jetbrains.kotlin.config.CompilerConfiguration
import org.jetbrains.kotlin.lexer.KtSingleValueToken
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtArrayAccessExpression
import org.jetbrains.kotlin.psi.KtDestructuringDeclaration
import org.jetbrains.kotlin.psi.KtForExpression
import org.jetbrains.kotlin.psi.KtNamedDeclaration
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtOperationReferenceExpression
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtPsiFactory
import org.jetbrains.kotlin.psi.KtSimpleNameExpression
import org.jetbrains.kotlin.psi.KtTreeVisitorVoid
import org.jetbrains.kotlin.psi.psiUtil.isPrivate
import org.jetbrains.kotlin.types.expressions.OperatorConventions

/**
 * The vendored samples of one AndroidX module (`vendored/<module>/…`), read with the Kotlin PSI: each
 * file's package, imports and top-level declarations, and which of them are `@Sampled`.
 */
class SampleFile(
  /** The vendored module directory: `material3`, `foundation`, `foundation-layout`, `animation`, `animation-core`, `ui`. */
  val module: String,
  /** The path below `vendored/<module>/`, e.g. `androidx/compose/material3/samples/ButtonSamples.kt`. */
  val path: String,
  val packageName: String,
  /** `@file:` annotations, verbatim (opt-ins), and the names they reference. */
  val fileAnnotations: String,
  val fileAnnotationReferences: Set<String>,
  val imports: List<Import>,
) {
  lateinit var declarations: List<Declaration>
    internal set

  val fileName: String get() = path.substringAfterLast('/')
}

class Import(val fqName: String, val alias: String?, val isStar: Boolean) {
  /** The name the file's code uses. */
  val visibleName: String get() = alias ?: fqName.substringAfterLast('.')

  val text: String get() = "import $fqName" + (if (isStar) ".*" else "") + (alias?.let { " as $it" } ?: "")
}

class Declaration(
  val file: SampleFile,
  /** Null for a declaration with no name. */
  val name: String?,
  /** The declaration's text, with its KDoc and annotations. */
  val text: String,
  /** 1-based line of the declaration's first character in the vendored file. */
  val line: Int,
  val isSampled: Boolean,
  val isPrivate: Boolean,
  /** A public `@Composable` function a harness can call with no arguments: no receiver, type or required parameters, not `suspend`. */
  val runnable: Boolean,
  /** The simple names the declaration references, operator conventions included (`by` → `getValue`, `*` → `times`, …). */
  val references: Set<String>,
) {
  /** `module/File.kt/name`: the manifest's key for a sample. */
  val key: String get() = "${file.module}/${file.fileName}/$name"

  override fun toString(): String = key
}

/** Every vendored sample file, by module, read once. */
class Samples(val files: List<SampleFile>) {
  val declarations: List<Declaration> = files.flatMap { it.declarations }
  val samples: List<Declaration> = declarations.filter { it.isSampled }
  private val byModuleAndName: Map<Pair<String, String>, List<Declaration>> =
    declarations.filter { it.name != null }.groupBy { it.file.module to it.name!! }

  /**
   * [roots] and every top-level declaration they reach by name, transitively: a private declaration only
   * from its own file, any other from its module (the samples of a module share one package). Over-approximate
   * (a local variable that shares a top-level name pulls that declaration in), never under.
   */
  fun closure(roots: Collection<Declaration>): Set<Declaration> {
    val seen = LinkedHashSet<Declaration>()
    val queue = ArrayDeque(roots)
    while (queue.isNotEmpty()) {
      val d = queue.removeFirst()
      if (!seen.add(d)) continue
      for (name in d.references) {
        for (target in byModuleAndName[d.file.module to name].orEmpty()) {
          if (target === d) continue
          if (target.isPrivate && target.file !== d.file) continue
          if (target !in seen) queue += target
        }
      }
    }
    return seen
  }

  companion object {
    val MODULES = listOf("material3", "foundation", "foundation-layout", "animation", "animation-core", "ui")

    /** Every Kotlin file below `vendored/<module>`, in [MODULES] order and path order. */
    fun read(vendored: File): Samples = of(
      MODULES.flatMap { module ->
        val root = File(vendored, module)
        require(root.isDirectory) { "missing $root" }
        root.walkTopDown().filter { it.isFile && it.name.endsWith(".kt") }.sortedBy { it.path }.map { f ->
          Triple(module, f.relativeTo(root).invariantSeparatorsPath, f.readText())
        }.toList()
      },
    )

    /** Samples from (module, path, text) triples. */
    fun of(sources: List<Triple<String, String, String>>): Samples {
      val disposable = Disposer.newDisposable()
      try {
        val env = KotlinCoreEnvironment.createForProduction(disposable, CompilerConfiguration.create(), EnvironmentConfigFiles.JVM_CONFIG_FILES)
        val factory = KtPsiFactory(env.project)
        return Samples(sources.map { (module, path, text) -> parse(factory, module, path, text) })
      } finally {
        Disposer.dispose(disposable)
      }
    }

    internal fun parse(factory: KtPsiFactory, module: String, path: String, text: String): SampleFile {
      val kt = factory.createFile(path.substringAfterLast('/'), text)
      val fileAnnotations = kt.fileAnnotationList
      val file = SampleFile(
        module = module,
        path = path,
        packageName = kt.packageFqName.asString(),
        fileAnnotations = fileAnnotations?.text.orEmpty(),
        fileAnnotationReferences = fileAnnotations?.let(::referencesOf).orEmpty(),
        imports = kt.importDirectives.mapNotNull { i ->
          val fq = i.importedFqName?.asString() ?: return@mapNotNull null
          Import(fq, i.aliasName, i.isAllUnder)
        },
      )
      file.declarations = kt.declarations.map { d ->
        val annotations = d.annotationEntries.mapNotNull { it.shortName?.asString() }.toSet()
        val composable = "Composable" in annotations
        Declaration(
          file = file,
          name = (d as? KtNamedDeclaration)?.name,
          text = d.text,
          line = text.substring(0, d.textRange.startOffset).count { it == '\n' } + 1,
          isSampled = "Sampled" in annotations,
          isPrivate = d.isPrivate(),
          runnable = d is KtNamedFunction &&
            composable &&
            !d.isPrivate() &&
            d.receiverTypeReference == null &&
            d.typeParameters.isEmpty() &&
            d.valueParameters.all { it.hasDefaultValue() } &&
            !d.hasModifier(KtTokens.SUSPEND_KEYWORD),
          references = referencesOf(d),
        )
      }
      return file
    }

    private fun referencesOf(root: org.jetbrains.kotlin.com.intellij.psi.PsiElement): Set<String> {
      val names = mutableSetOf("invoke")
      root.accept(object : KtTreeVisitorVoid() {
        override fun visitSimpleNameExpression(expression: KtSimpleNameExpression) {
          if (expression is KtOperationReferenceExpression) {
            val token = expression.getReferencedNameElementType()
            if (token is KtSingleValueToken) {
              OperatorConventions.getNameForOperationSymbol(token, true, true)?.let { names += it.asString() }
              OperatorConventions.ASSIGNMENT_OPERATIONS[token]?.let { names += it.asString() }
              OperatorConventions.ASSIGNMENT_OPERATION_COUNTERPARTS[token]?.let { counterpart ->
                OperatorConventions.getNameForOperationSymbol(counterpart, false, true)?.let { names += it.asString() }
              }
              if (token in OperatorConventions.COMPARISON_OPERATIONS) names += "compareTo"
            } else {
              names += expression.getReferencedName() // an infix call: `a to b`
            }
          } else {
            names += expression.getReferencedName()
          }
          super.visitSimpleNameExpression(expression)
        }

        override fun visitProperty(property: KtProperty) {
          if (property.hasDelegate()) names += listOf("getValue", "setValue", "provideDelegate")
          super.visitProperty(property)
        }

        override fun visitDestructuringDeclaration(declaration: KtDestructuringDeclaration) {
          declaration.entries.indices.forEach { names += "component${it + 1}" }
          super.visitDestructuringDeclaration(declaration)
        }

        override fun visitArrayAccessExpression(expression: KtArrayAccessExpression) {
          names += listOf("get", "set")
          super.visitArrayAccessExpression(expression)
        }

        override fun visitForExpression(expression: KtForExpression) {
          names += listOf("iterator", "next", "hasNext")
          expression.destructuringDeclaration?.entries?.indices?.forEach { names += "component${it + 1}" }
          super.visitForExpression(expression)
        }
      })
      return names
    }
  }
}
