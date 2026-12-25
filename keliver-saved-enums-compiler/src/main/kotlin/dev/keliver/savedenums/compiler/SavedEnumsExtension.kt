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
@file:OptIn(ExperimentalCompilerApi::class, UnsafeDuringIrConstructionAPI::class, MessageCollectorAccess::class)

package dev.keliver.savedenums.compiler

import org.jetbrains.kotlin.backend.common.extensions.IrGenerationExtension
import org.jetbrains.kotlin.backend.common.extensions.IrPluginContext
import org.jetbrains.kotlin.backend.common.lower.DeclarationIrBuilder
import org.jetbrains.kotlin.cli.common.messages.CompilerMessageSeverity
import org.jetbrains.kotlin.cli.common.messages.MessageCollector
import org.jetbrains.kotlin.compiler.plugin.CompilerPluginRegistrar
import org.jetbrains.kotlin.compiler.plugin.ExperimentalCompilerApi
import org.jetbrains.kotlin.config.CommonConfigurationKeys
import org.jetbrains.kotlin.config.CompilerConfiguration
import org.jetbrains.kotlin.config.MessageCollectorAccess
import org.jetbrains.kotlin.descriptors.ClassKind
import org.jetbrains.kotlin.descriptors.DescriptorVisibilities
import org.jetbrains.kotlin.ir.IrElement
import org.jetbrains.kotlin.ir.UNDEFINED_OFFSET
import org.jetbrains.kotlin.ir.builders.declarations.buildField
import org.jetbrains.kotlin.ir.builders.declarations.buildFun
import org.jetbrains.kotlin.ir.builders.declarations.buildProperty
import org.jetbrains.kotlin.ir.builders.irAnnotation
import org.jetbrains.kotlin.ir.builders.irBlockBody
import org.jetbrains.kotlin.ir.builders.irCall
import org.jetbrains.kotlin.ir.builders.irReturn
import org.jetbrains.kotlin.ir.builders.irString
import org.jetbrains.kotlin.ir.declarations.IrClass
import org.jetbrains.kotlin.ir.declarations.IrDeclarationOrigin
import org.jetbrains.kotlin.ir.declarations.IrFile
import org.jetbrains.kotlin.ir.declarations.IrModuleFragment
import org.jetbrains.kotlin.ir.expressions.IrGetEnumValue
import org.jetbrains.kotlin.ir.expressions.IrMemberAccessExpression
import org.jetbrains.kotlin.ir.expressions.IrStatementOrigin
import org.jetbrains.kotlin.ir.expressions.impl.IrClassReferenceImpl
import org.jetbrains.kotlin.ir.expressions.impl.IrFunctionExpressionImpl
import org.jetbrains.kotlin.ir.symbols.IrConstructorSymbol
import org.jetbrains.kotlin.ir.symbols.IrSimpleFunctionSymbol
import org.jetbrains.kotlin.ir.symbols.UnsafeDuringIrConstructionAPI
import org.jetbrains.kotlin.ir.types.IrSimpleType
import org.jetbrains.kotlin.ir.types.IrType
import org.jetbrains.kotlin.ir.types.classFqName
import org.jetbrains.kotlin.ir.types.classOrNull
import org.jetbrains.kotlin.ir.types.typeOrNull
import org.jetbrains.kotlin.ir.types.typeWith
import org.jetbrains.kotlin.ir.util.constructors
import org.jetbrains.kotlin.ir.util.defaultType
import org.jetbrains.kotlin.ir.util.functions
import org.jetbrains.kotlin.ir.util.kotlinFqName
import org.jetbrains.kotlin.ir.util.parentAsClass
import org.jetbrains.kotlin.ir.visitors.IrVisitorVoid
import org.jetbrains.kotlin.ir.visitors.acceptChildrenVoid
import org.jetbrains.kotlin.ir.visitors.acceptVoid
import org.jetbrains.kotlin.name.CallableId
import org.jetbrains.kotlin.name.ClassId
import org.jetbrains.kotlin.name.FqName
import org.jetbrains.kotlin.name.Name
import org.jetbrains.kotlin.name.SpecialNames

internal class SavedEnumsRegistrar : CompilerPluginRegistrar() {
  override val pluginId: String get() = "dev.keliver.saved-enums"
  override val supportsK2: Boolean get() = true

  override fun ExtensionStorage.registerExtensions(configuration: CompilerConfiguration) {
    // Without the compiler's messages there is no way to say that the step is left out: then the build stops, and the error names the switch.
    val messages = orNamingTheSwitch { configuration.get(CommonConfigurationKeys.MESSAGE_COLLECTOR_KEY, MessageCollector.NONE) }
    orWithoutIt(messages) {
      val savedEnums = SavedEnumsExtension()
      IrGenerationExtension.registerExtension(
        object : IrGenerationExtension {
          override fun generate(moduleFragment: IrModuleFragment, pluginContext: IrPluginContext) =
            orWithoutIt(messages) { savedEnums.generate(moduleFragment, pluginContext) }
        },
      )
    }
  }
}

/**
 * The compiler's own API may change in any release, and an app's code may hold what nobody tried: when [step] fails, the guest is built
 * without it, with a warning that names the switch. Each registration that was added before the failure is whole, so it may stay.
 */
internal fun orWithoutIt(messages: MessageCollector, step: () -> Unit) {
  try {
    step()
  } catch (e: Throwable) {
    messages.report(
      CompilerMessageSeverity.WARNING,
      "keliver: keliver-saved-enums-compiler failed ($e), and the build goes on without it: a rememberSaveable that holds an enum may " +
        "need a Saver to survive a process death. $LEAVE_IT_OUT",
    )
  }
}

internal fun <T> orNamingTheSwitch(step: () -> T): T = try {
  step()
} catch (e: Throwable) {
  throw IllegalStateException("keliver: keliver-saved-enums-compiler does not work with this Kotlin compiler ($e). $LEAVE_IT_OUT", e)
}

private const val LEAVE_IT_OUT = "To leave it out, set keliver.savedEnums=false in the build's gradle.properties."

/**
 * Adds to each file that holds an enum class, or names a library's, what an author would have to write by hand:
 *
 * ```
 * @EagerInitialization
 * private val `keliver$savedEnum$0` = registerSavedEnum("example.Tab", Tab::class) { Tab.values() }
 * ```
 *
 * Why the compiler: compiled Kotlin/JS keeps nothing that leads from a name, or from one constant, to an enum's constants (they are
 * variables of the module), and a source file generated beside the app's could not name a `private enum class`, which is what a screen's
 * file usually has. In the compiler both are at hand, whatever the source looks like.
 *
 * A module whose classpath has no keliver-treehouse-guest is left as it is.
 */
internal class SavedEnumsExtension : IrGenerationExtension {
  override fun generate(moduleFragment: IrModuleFragment, pluginContext: IrPluginContext) {
    val finder = pluginContext.finderForBuiltins()
    // This plugin has the version of the app's Gradle plugin, the library that of the app's dependency: a later library may have more
    // functions of this name, and the call below fits one with exactly these parameters.
    val named = finder.findFunctions(REGISTER).ifEmpty { return }
    val register = named.singleOrNull { function ->
      function.owner.parameters.map { it.type.classFqName?.asString() } == REGISTER_PARAMETERS
    } ?: error("no ${REGISTER.asSingleFqName()}(${REGISTER_PARAMETERS.joinToString()}) in the app's keliver-treehouse-guest")
    val eager = finder.findClass(EAGER_INITIALIZATION)?.owner?.constructors?.singleOrNull()?.symbol ?: return

    val enums = moduleFragment.files.associateWith(::EnumsOf)
    val declared = enums.values.flatMapTo(mutableSetOf()) { it.declared }
    for ((file, of) in enums) {
      // Every file that names a library's enum registers it: an incremental compile sees the changed files alone, so no file can rely on
      // another's registration. The guest takes the first of equal ones.
      (of.declared + (of.named - declared)).forEachIndexed { index, enum -> file.register(index, enum, register, eager, pluginContext) }
    }
  }

  private fun IrFile.register(
    index: Int,
    enum: IrClass,
    register: IrSimpleFunctionSymbol,
    eager: IrConstructorSymbol,
    context: IrPluginContext,
  ) {
    val file = this
    val values = enum.functions.singleOrNull { it.name.asString() == "values" && it.parameters.isEmpty() } ?: return
    val property = context.irFactory.buildProperty {
      name = Name.identifier("keliver\$savedEnum\$$index")
      visibility = DescriptorVisibilities.PRIVATE
    }
    property.parent = file
    val field = context.irFactory.buildField {
      name = property.name
      type = context.irBuiltIns.booleanType
      visibility = DescriptorVisibilities.PRIVATE
      isFinal = true
      isStatic = true
      origin = IrDeclarationOrigin.PROPERTY_BACKING_FIELD
    }
    field.parent = file
    field.correspondingPropertySymbol = property.symbol
    property.backingField = field

    val lambda = context.irFactory.buildFun {
      name = SpecialNames.ANONYMOUS
      visibility = DescriptorVisibilities.LOCAL
      origin = IrDeclarationOrigin.LOCAL_FUNCTION_FOR_LAMBDA
      returnType = values.returnType
    }
    lambda.parent = field
    lambda.body = DeclarationIrBuilder(context, lambda.symbol).run { irBlockBody { +irReturn(irCall(values.symbol)) } }

    val builder = DeclarationIrBuilder(context, field.symbol)
    field.initializer = context.irFactory.createExpressionBody(
      UNDEFINED_OFFSET,
      UNDEFINED_OFFSET,
      builder.irCall(register).apply {
        arguments[0] = builder.irString(enum.kotlinFqName.asString())
        // Naming the class makes none of its constants, which the lambda does.
        arguments[1] = IrClassReferenceImpl(
          startOffset = UNDEFINED_OFFSET,
          endOffset = UNDEFINED_OFFSET,
          type = context.irBuiltIns.kClassClass.typeWith(enum.defaultType),
          symbol = enum.symbol,
          classType = enum.defaultType,
        )
        arguments[2] = IrFunctionExpressionImpl(
          startOffset = UNDEFINED_OFFSET,
          endOffset = UNDEFINED_OFFSET,
          type = context.irBuiltIns.functionN(0).typeWith(values.returnType),
          function = lambda,
          origin = IrStatementOrigin.LAMBDA,
        )
      },
    )
    property.annotations += builder.irAnnotation(eager, emptyList())
    declarations += property
  }

  /** The enum classes a file declares, and those of libraries it names: by a constant, or as a type (`mutableStateOf<Tab?>(null)`). */
  private class EnumsOf(file: IrFile) : IrVisitorVoid() {
    val declared = LinkedHashSet<IrClass>()
    val named = LinkedHashSet<IrClass>()

    init {
      file.acceptVoid(this)
    }

    override fun visitElement(element: IrElement) = element.acceptChildrenVoid(this)

    override fun visitClass(declaration: IrClass) {
      if (declaration.kind == ClassKind.ENUM_CLASS && !declaration.isExpect && !declaration.isExternal) declared += declaration
      super.visitClass(declaration)
    }

    override fun visitGetEnumValue(expression: IrGetEnumValue) {
      nameClass(expression.symbol.owner.parentAsClass)
      super.visitGetEnumValue(expression)
    }

    override fun visitMemberAccess(expression: IrMemberAccessExpression<*>) {
      expression.typeArguments.forEach(::name)
      super.visitMemberAccess(expression)
    }

    private fun name(type: IrType?) {
      if (type !is IrSimpleType) return
      type.classOrNull?.owner?.let(::nameClass)
      type.arguments.forEach { name(it.typeOrNull) }
    }

    /** Not JavaScript's own (`external`), which have no Kotlin constants. */
    private fun nameClass(type: IrClass) {
      if (type.kind == ClassKind.ENUM_CLASS && !type.isExternal) named += type
    }
  }

  private companion object {
    val REGISTER = CallableId(FqName("dev.keliver.treehouse"), Name.identifier("registerSavedEnum"))
    val REGISTER_PARAMETERS = listOf("kotlin.String", "kotlin.reflect.KClass", "kotlin.Function0")
    val EAGER_INITIALIZATION = ClassId.topLevel(FqName("kotlin.js.EagerInitialization"))
  }
}
