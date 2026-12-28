/*
 * Copyright (C) 2023 Square, Inc.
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
@file:OptIn(SymbolInternals::class)

package dev.keliver.tooling.schema

import dev.keliver.tooling.schema.Deprecation.Level
import dev.keliver.tooling.schema.FqType.Variance.In
import dev.keliver.tooling.schema.FqType.Variance.Invariant
import dev.keliver.tooling.schema.FqType.Variance.Out
import dev.keliver.tooling.schema.ProtocolWidget.ProtocolChildren
import dev.keliver.tooling.schema.ProtocolWidget.ProtocolProperty
import dev.keliver.tooling.schema.SchemaAnnotation.DependencyAnnotation
import java.io.File
import java.net.URLClassLoader
import org.jetbrains.kotlin.KtSourceElement
import org.jetbrains.kotlin.cli.common.config.addKotlinSourceRoots
import org.jetbrains.kotlin.cli.common.messages.CompilerMessageSeverity
import org.jetbrains.kotlin.cli.common.messages.CompilerMessageSeverity.ERROR
import org.jetbrains.kotlin.cli.common.messages.CompilerMessageSeverity.EXCEPTION
import org.jetbrains.kotlin.cli.common.messages.CompilerMessageSeverity.LOGGING
import org.jetbrains.kotlin.cli.common.messages.CompilerMessageSourceLocation
import org.jetbrains.kotlin.cli.common.messages.MessageCollector
import org.jetbrains.kotlin.cli.common.moduleChunk
import org.jetbrains.kotlin.cli.common.modules.ModuleBuilder
import org.jetbrains.kotlin.cli.common.modules.ModuleChunk
import org.jetbrains.kotlin.cli.create
import org.jetbrains.kotlin.cli.jvm.config.addJvmClasspathRoots
import org.jetbrains.kotlin.cli.pipeline.ConfigurationPipelineArtifact
import org.jetbrains.kotlin.cli.pipeline.jvm.JvmFrontendPipelinePhase
import org.jetbrains.kotlin.com.intellij.openapi.util.Disposer
import org.jetbrains.kotlin.config.CompilerConfiguration
import org.jetbrains.kotlin.config.jdkHome
import org.jetbrains.kotlin.config.moduleName
import org.jetbrains.kotlin.config.useFir
import org.jetbrains.kotlin.config.useLightTree
import org.jetbrains.kotlin.descriptors.ClassKind.OBJECT
import org.jetbrains.kotlin.diagnostics.impl.DiagnosticsCollectorImpl
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.FirSession
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.fir.declarations.FirRegularClass
import org.jetbrains.kotlin.fir.declarations.declaredProperties
import org.jetbrains.kotlin.fir.declarations.primaryConstructorIfAny
import org.jetbrains.kotlin.fir.declarations.utils.classId
import org.jetbrains.kotlin.fir.declarations.utils.isData
import org.jetbrains.kotlin.fir.expressions.FirAnnotation
import org.jetbrains.kotlin.fir.expressions.FirCollectionLiteral
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall
import org.jetbrains.kotlin.fir.expressions.FirGetClassCall
import org.jetbrains.kotlin.fir.expressions.FirLiteralExpression
import org.jetbrains.kotlin.fir.expressions.FirPropertyAccessExpression
import org.jetbrains.kotlin.fir.expressions.FirResolvedQualifier
import org.jetbrains.kotlin.fir.expressions.FirVarargArgumentsExpression
import org.jetbrains.kotlin.fir.expressions.arguments
import org.jetbrains.kotlin.fir.expressions.impl.FirResolvedArgumentList
import org.jetbrains.kotlin.fir.references.FirNamedReference
import org.jetbrains.kotlin.fir.resolve.fqName
import org.jetbrains.kotlin.fir.resolve.toSymbol
import org.jetbrains.kotlin.fir.symbols.SymbolInternals
import org.jetbrains.kotlin.fir.symbols.impl.FirValueParameterSymbol
import org.jetbrains.kotlin.fir.types.ConeClassLikeType
import org.jetbrains.kotlin.fir.types.ConeKotlinTypeProjection
import org.jetbrains.kotlin.fir.types.ConeStarProjection
import org.jetbrains.kotlin.fir.types.ConeTypeParameterType
import org.jetbrains.kotlin.fir.types.ConeTypeProjection
import org.jetbrains.kotlin.fir.types.classId
import org.jetbrains.kotlin.fir.types.customAnnotations
import org.jetbrains.kotlin.fir.types.isBasicFunctionType
import org.jetbrains.kotlin.fir.types.isMarkedNullable
import org.jetbrains.kotlin.fir.types.receiverType
import org.jetbrains.kotlin.fir.types.renderReadable
import org.jetbrains.kotlin.fir.types.type
import org.jetbrains.kotlin.fir.types.valueParameterName
import org.jetbrains.kotlin.fir.types.variance
import org.jetbrains.kotlin.fir.visitors.FirDefaultVisitor
import org.jetbrains.kotlin.name.ClassId
import org.jetbrains.kotlin.name.FqName
import org.jetbrains.kotlin.name.Name
import org.jetbrains.kotlin.text
import org.jetbrains.kotlin.types.Variance.INVARIANT
import org.jetbrains.kotlin.types.Variance.IN_VARIANCE
import org.jetbrains.kotlin.types.Variance.OUT_VARIANCE

public fun parseSchema(
  javaHome: File,
  sources: Collection<File>,
  dependencies: Collection<File>,
  type: FqType,
): SchemaSet {
  return parseProtocolSchema(javaHome, sources, dependencies, type)
}

public fun parseProtocolSchema(
  javaHome: File,
  sources: Collection<File>,
  dependencies: Collection<File>,
  type: FqType,
): ProtocolSchemaSet {
  val messageCollector = object : MessageCollector {
    override fun clear() = Unit
    override fun hasErrors() = false

    override fun report(
      severity: CompilerMessageSeverity,
      message: String,
      location: CompilerMessageSourceLocation?,
    ) {
      val destination = when (severity) {
        LOGGING -> null
        EXCEPTION, ERROR -> System.err
        else -> System.out
      }
      destination?.println(message)
    }
  }

  // The frontend phase reports into the diagnostics collector; nothing here prints its diagnostics.
  val configuration = CompilerConfiguration.create(DiagnosticsCollectorImpl(), messageCollector)
  configuration.moduleName = "schema"
  configuration.useFir = true
  configuration.useLightTree = true
  configuration.jdkHome = javaHome
  configuration.addKotlinSourceRoots(sources.map { it.absolutePath })
  configuration.addJvmClasspathRoots(dependencies.toList())
  configuration.moduleChunk = ModuleChunk(listOf(ModuleBuilder("schema", "", "java-production")))

  // Kotlin 2.4 removed the legacy K2 CLI pipeline (compileModuleToAnalyzedFirViaLightTreeIncrementally);
  // the JVM frontend phase is what the compiler itself (and kapt) run to get analyzed FIR.
  val disposable = Disposer.newDisposable()
  val output = JvmFrontendPipelinePhase.executePhase(ConfigurationPipelineArtifact(configuration, disposable))
    ?: throw IllegalStateException("Kotlin frontend produced no output for schema sources: $sources")
  val platformOutput = output.frontendOutput.outputs.first()
  val firFiles = platformOutput.fir
  val firSession = platformOutput.session

  val types = firFiles
    .flatMap { it.regularClasses() }
    .associateBy { it.classId.toFqType() }

  val firContext = FirContext(types, firSession)

  val schema = firContext.parseSchema(type)

  disposable.dispose()

  val dependencyClassLoader = URLClassLoader(dependencies.map { it.toURI().toURL() }.toTypedArray())
  val schemaSet = loadProtocolSchemaDependencies(schema, dependencyClassLoader)

  val duplicatedWidgets = schemaSet.all
    .flatMap { it.widgets.map { widget -> widget to it } }
    .groupBy { it.first.type }
    .filterValues { it.size > 1 }
    .mapValues { it.value.map(Pair<*, Schema>::second) }
  if (duplicatedWidgets.isNotEmpty()) {
    throw IllegalArgumentException(
      buildString {
        appendLine("Schema dependency tree contains duplicated widgets")
        for ((widget, schemas) in duplicatedWidgets) {
          append("\n- $widget: ")
          schemas.joinTo(this) { it.type.toString() }
        }
      },
    )
  }

  return schemaSet
}

/** Collect all regular class declarations in this. */
private fun FirFile.regularClasses(): List<FirRegularClass> {
  val result = mutableListOf<FirRegularClass>()
  accept(
    visitor = object : FirDefaultVisitor<Unit, MutableList<FirRegularClass>>() {
      override fun visitRegularClass(
        regularClass: FirRegularClass,
        data: MutableList<FirRegularClass>,
      ) {
        super.visitRegularClass(regularClass, data)
        data.add(regularClass)
      }

      override fun visitElement(
        element: FirElement,
        data: MutableList<FirRegularClass>,
      ) {
        element.acceptChildren(this, data)
      }
    },
    data = result,
  )
  return result
}

private class FirContext(
  val firClassByName: Map<FqType, FirRegularClass>,
  val firSession: FirSession,
)

private fun FirContext.parseSchema(type: FqType): ParsedProtocolSchema {
  val firClass = firClassByName[type]
    ?: throw IllegalArgumentException("Unable to locate schema type $type in compilation unit")

  val schemaAnnotation = findSchemaAnnotation(firClass.annotations)
    ?: throw IllegalArgumentException("Schema $type missing @Schema annotation")

  val duplicatedMembers = schemaAnnotation.members
    .groupBy { it }
    .filterValues { it.size > 1 }
    .keys
  if (duplicatedMembers.isNotEmpty()) {
    throw IllegalArgumentException(
      buildString {
        append("Schema contains repeated member")
        if (duplicatedMembers.size > 1) {
          append('s')
        }
        duplicatedMembers.joinTo(this, prefix = "\n\n- ", separator = "\n- ")
      },
    )
  }

  val widgets = mutableListOf<ParsedProtocolWidget>()
  val modifiers = mutableListOf<ParsedProtocolModifier>()
  for (memberType in schemaAnnotation.members) {
    val memberClass = firClassByName[memberType]
      ?: throw IllegalArgumentException("Unable to locate schema member $memberType in compilation unit")

    val widgetAnnotation = findWidgetAnnotation(memberClass.annotations)
    val modifierAnnotation = findModifierAnnotation(memberClass.annotations)

    if ((widgetAnnotation == null) == (modifierAnnotation == null)) {
      throw IllegalArgumentException(
        "$memberType must be annotated with either @Widget or @Modifier",
      )
    } else if (widgetAnnotation != null) {
      widgets += parseWidget(memberType, memberClass, widgetAnnotation)
    } else if (modifierAnnotation != null) {
      modifiers += parseModifier(memberType, memberClass, modifierAnnotation)
    } else {
      throw AssertionError()
    }
  }

  val badWidgets = widgets.groupBy(ProtocolWidget::tag).filterValues { it.size > 1 }
  if (badWidgets.isNotEmpty()) {
    throw IllegalArgumentException(
      buildString {
        appendLine("Schema @Widget tags must be unique")
        for ((widgetTag, group) in badWidgets) {
          append("\n- @Widget($widgetTag): ")
          group.joinTo(this) { it.type.toString() }
        }
      },
    )
  }

  val badReservedWidgets = schemaAnnotation.reservedWidgets
    .filterNotTo(HashSet(), HashSet<Int>()::add)
  require(badReservedWidgets.isEmpty()) {
    "Schema reserved widgets contains duplicates $badReservedWidgets"
  }

  val reservedWidgets = widgets.filter { it.tag in schemaAnnotation.reservedWidgets }
  if (reservedWidgets.isNotEmpty()) {
    throw IllegalArgumentException(
      buildString {
        append("Schema @Widget tags must not be included in reserved set ")
        appendLine(schemaAnnotation.reservedWidgets.toString())
        for (widget in reservedWidgets) {
          append("\n- @Widget(${widget.tag}) ${widget.type}")
        }
      },
    )
  }

  val badModifiers = modifiers.groupBy(ProtocolModifier::tag).filterValues { it.size > 1 }
  if (badModifiers.isNotEmpty()) {
    throw IllegalArgumentException(
      buildString {
        appendLine("Schema @Modifier tags must be unique")
        for ((modifierTag, group) in badModifiers) {
          append("\n- @Modifier($modifierTag): ")
          group.joinTo(this) { it.type.toString() }
        }
      },
    )
  }

  val badReservedModifiers = schemaAnnotation.reservedModifiers
    .filterNotTo(HashSet(), HashSet<Int>()::add)
  require(badReservedModifiers.isEmpty()) {
    "Schema reserved modifiers contains duplicates $badReservedModifiers"
  }

  val reservedModifiers = modifiers.filter { it.tag in schemaAnnotation.reservedModifiers }
  if (reservedModifiers.isNotEmpty()) {
    throw IllegalArgumentException(
      buildString {
        append("Schema @Modifier tags must not be included in reserved set ")
        appendLine(schemaAnnotation.reservedModifiers.toString())
        for (widget in reservedModifiers) {
          append("\n- @Modifier(${widget.tag}, …) ${widget.type}")
        }
      },
    )
  }

  val widgetScopes = widgets
    .flatMap { it.traits }
    .filterIsInstance<Widget.Children>()
    .mapNotNull { it.scope }
  val modifierScopes = modifiers
    .flatMap { it.scopes }
  val scopes = buildSet {
    addAll(widgetScopes)
    addAll(modifierScopes)
  }

  val badDependencyTags = schemaAnnotation.dependencies
    .groupBy { it.tag }
    .filterValues { it.size > 1 }
  if (badDependencyTags.isNotEmpty()) {
    throw IllegalArgumentException(
      buildString {
        appendLine("Schema dependency tags must be unique")
        for ((dependencyTag, group) in badDependencyTags) {
          append("\n- Dependency tag $dependencyTag: ")
          group.joinTo(this) { it.schema.toString() }
        }
      },
    )
  }

  val badDependencyTypes = schemaAnnotation.dependencies
    .groupBy { it.schema }
    .filterValues { it.size > 1 }
    .keys
  if (badDependencyTypes.isNotEmpty()) {
    throw IllegalArgumentException(
      buildString {
        append("Schema contains repeated ")
        append(if (badDependencyTypes.size > 1) "dependencies" else "dependency")
        badDependencyTypes.joinTo(this, prefix = "\n\n- ", separator = "\n- ")
      },
    )
  }

  val documentation = firClass.source?.findAndParseKDoc()

  return ParsedProtocolSchema(
    type = type,
    documentation = documentation,
    scopes = scopes.toList(),
    widgets = widgets,
    modifiers = modifiers,
    taggedDependencies = schemaAnnotation.dependencies.associate { it.tag to it.schema },
    composeGroup = firClass.annotations.find { it.fqName(firSession) == FqNames.ComposeGroup }?.let { annotation ->
      val literal = annotation.argumentMapping.mapping[Name.identifier("group")] as? FirLiteralExpression
      literal?.value as? String
        ?: throw IllegalArgumentException("Schema $type: @ComposeGroup takes a group name as a string literal")
    },
  )
}

private fun FirContext.parseWidget(
  memberType: FqType,
  firClass: FirRegularClass,
  annotation: WidgetAnnotation,
): ParsedProtocolWidget {
  val tag = annotation.tag
  require(tag in 1 until MAX_MEMBER_TAG) {
    "@Widget $memberType tag must be in range [1, $MAX_MEMBER_TAG): $tag"
  }
  val replayable = firClass.annotations.hasReplayable(firSession)

  val traits = if (firClass.classKind == OBJECT) {
    emptyList()
  } else if (firClass.isData) {
    firClass.primaryConstructorIfAny(firSession)!!.valueParameterSymbols.map { parameter ->
      val name = parameter.name.identifier
      val type = parameter.resolvedReturnType
      val property = firClass.symbol.declaredProperties(firSession).single { it.name == parameter.name }

      val propertyAnnotation = findPropertyAnnotation(property.annotations)
      val childrenAnnotation = findChildrenAnnotation(property.annotations)
      val defaultExpression = findDefaultExpression(parameter)
      val deprecation = findDeprecationAnnotation(property.annotations)
        ?.toDeprecation { "$memberType.$name" }
      val documentation = parameter.source?.findAndParseKDoc()
      val frameRule = property.annotations.findFrameRule(firSession, "$memberType#$name")
      require(frameRule == null || (propertyAnnotation != null && !type.isBasicFunctionType(firSession))) {
        "@$frameRule $memberType#$name: frame-rule annotations go on a value @Property only, not on an " +
          "event or @Children"
      }
      val onValue = propertyAnnotation != null && !type.isBasicFunctionType(firSession)
      require(!property.annotations.hasFrameMarker(firSession) || onValue) {
        "@Url, @PositionKey and @TextPaths $memberType#$name: go on a value @Property only, not on an " +
          "event or @Children"
      }
      val isReport = property.annotations.hasReport(firSession)
      require(!isReport || (propertyAnnotation != null && type.isBasicFunctionType(firSession))) {
        "@Report $memberType#$name: goes on an event (a function-typed @Property) only"
      }

      if (propertyAnnotation != null) {
        if (type.isBasicFunctionType(firSession)) {
          // Reject @Composable lambdas as @Property — the right shape for
          // a composable slot is @Children, not @Property. Without this
          // check, the codegen would treat the slot as an event (RPC
          // callback), which silently no-ops at render time because
          // composable lambdas aren't callable as RPC. See issue #31.
          require(
            type.customAnnotations.none { it.fqName(firSession) == FqNames.Composable },
          ) {
            "@Property $memberType#$name has a @Composable lambda type. " +
              "@Property models event callbacks (`onClick: () -> Unit`, etc.) " +
              "that the host invokes through RPC. A @Composable lambda is a " +
              "composition slot — model it with @Children instead: " +
              "`@Children(<tag>) val content: () -> Unit`."
          }
          val typeArguments = type.typeArguments
          val lastArgument = typeArguments.lastOrNull()?.type?.classId?.asSingleFqName()
          require(lastArgument == FqNames.Unit) {
            "@Property $memberType#$name lambda must return 'Unit'"
          }
          val arguments = typeArguments.dropLast(1) // Drop Unit return type.
          ParsedProtocolEvent(
            tag = propertyAnnotation.tag,
            name = name,
            documentation = documentation,
            parameters = arguments.map {
              ParsedParameter(
                name = it.type?.valueParameterName(firSession)?.identifier,
                type = it.toFqType(),
              )
            },
            isNullable = type.isMarkedNullable,
            defaultExpression = defaultExpression,
            deprecation = deprecation,
            isReport = isReport,
          )
        } else {
          val marked = frameRule != null || property.annotations.hasFrameMarker(firSession)
          val containsString = (replayable || marked) && firSession.containsString(type)
          val fqType = type.toFqType()
          checkFrameRule(
            frameRule,
            type,
            fqType.toString(),
            containsString,
            "$memberType#$name",
            hasDefault = defaultExpression != null,
          )
          val markers = property.annotations.findFrameMarkers(
            firSession,
            type,
            fqType.toString(),
            containsString,
            frameRule,
            "$memberType#$name",
          )
          ParsedProtocolProperty(
            tag = propertyAnnotation.tag,
            name = name,
            documentation = documentation,
            type = fqType,
            defaultExpression = defaultExpression,
            deprecation = deprecation,
            frameRule = frameRule,
            containsString = containsString,
            isUrl = markers.isUrl,
            isPositionKey = markers.isPositionKey,
            textPaths = markers.textPaths,
          )
        }
      } else if (childrenAnnotation != null) {
        val typeArguments = type.typeArguments
        val lastArgument = typeArguments.lastOrNull()?.type?.classId?.asSingleFqName()
        require(lastArgument == FqNames.Unit) {
          "@Children $memberType#$name must be of type '() -> Unit'"
        }
        var arguments = typeArguments.dropLast(1) // Drop Unit return type.
        val scope = type.receiverType(firSession)
        if (scope != null) {
          require(scope.typeArguments.isEmpty() && scope !is ConeTypeParameterType && !scope.isMarkedNullable) {
            "@Children $memberType#$name lambda receiver can only be a non-null class. Found: ${scope.renderReadable()}"
          }
          arguments = arguments.drop(1)
        }
        require(arguments.isEmpty()) {
          "@Children $memberType#$name lambda type must not have any arguments. " +
            "Found: ${arguments.map { it.toFqType() }}"
        }
        ParsedProtocolChildren(
          tag = childrenAnnotation.tag,
          name = name,
          documentation = documentation,
          scope = scope?.toFqType(),
          defaultExpression = defaultExpression,
          deprecation = deprecation,
        )
      } else {
        throw IllegalArgumentException("Unannotated parameter \"$name\" on $memberType")
      }
    }
  } else {
    throw IllegalArgumentException(
      "@Widget $memberType must be 'data' class or object",
    )
  }

  val badChildren = traits.filterIsInstance<ProtocolChildren>()
    .groupBy(ProtocolChildren::tag)
    .filterValues { it.size > 1 }
  if (badChildren.isNotEmpty()) {
    throw IllegalArgumentException(
      buildString {
        appendLine("$memberType's @Children tags must be unique")
        for ((childTag, group) in badChildren) {
          append("\n- @Children($childTag): ")
          group.joinTo(this) { it.name }
        }
      },
    )
  }

  val badReservedChildren = annotation.reservedChildren
    .filterNotTo(HashSet(), HashSet<Int>()::add)
  require(badReservedChildren.isEmpty()) {
    "Widget $memberType reserved children contains duplicates $badReservedChildren"
  }

  val reservedChildren = traits.filterIsInstance<ProtocolChildren>()
    .filter { it.tag in annotation.reservedChildren }
  if (reservedChildren.isNotEmpty()) {
    throw IllegalArgumentException(
      buildString {
        append("Widget $memberType @Children tags must not be included in reserved set ")
        appendLine(annotation.reservedChildren.toString())
        for (children in reservedChildren) {
          append("\n- @Children(${children.tag}) ${children.name}")
        }
      },
    )
  }

  val badProperties = traits.filterIsInstance<ProtocolProperty>()
    .groupBy(ProtocolProperty::tag)
    .filterValues { it.size > 1 }
  if (badProperties.isNotEmpty()) {
    throw IllegalArgumentException(
      buildString {
        appendLine("$memberType's @Property tags must be unique")
        for ((propertyTag, group) in badProperties) {
          append("\n- @Property($propertyTag): ")
          group.joinTo(this) { it.name }
        }
      },
    )
  }

  val badReservedProperties = annotation.reservedProperties
    .filterNotTo(HashSet(), HashSet<Int>()::add)
  require(badReservedProperties.isEmpty()) {
    "Widget $memberType reserved properties contains duplicates $badReservedProperties"
  }

  val reservedProperties = traits.filterIsInstance<ProtocolProperty>()
    .filter { it.tag in annotation.reservedProperties }
  if (reservedProperties.isNotEmpty()) {
    throw IllegalArgumentException(
      buildString {
        append("Widget $memberType @Property tags must not be included in reserved set ")
        appendLine(annotation.reservedProperties.toString())
        for (children in reservedProperties) {
          append("\n- @Property(${children.tag}) ${children.name}")
        }
      },
    )
  }

  val deprecation = findDeprecationAnnotation(firClass.annotations)
    ?.toDeprecation { memberType.toString() }
  val documentation = firClass.source?.findAndParseKDoc()

  return ParsedProtocolWidget(
    tag = tag,
    type = memberType,
    documentation = documentation,
    deprecation = deprecation,
    traits = traits,
    internalComposable = annotation.internalComposable,
    replayable = replayable,
    atOrigin = firClass.annotations.hasAtOrigin(firSession),
    drawingLayers = firClass.annotations.drawingLayers(firSession, "@Widget $memberType"),
  )
}

private fun FirContext.parseModifier(
  memberType: FqType,
  firClass: FirRegularClass,
  annotation: ModifierAnnotation,
): ParsedProtocolModifier {
  val tag = annotation.tag
  require(tag in 1 until MAX_MEMBER_TAG || isSpecialModifier(tag, memberType)) {
    "@Modifier $memberType tag must be in range [1, $MAX_MEMBER_TAG): $tag"
  }
  val replayable = firClass.annotations.hasReplayable(firSession)

  val properties = if (firClass.classKind == OBJECT) {
    emptyList()
  } else if (firClass.isData) {
    firClass.primaryConstructorIfAny(firSession)!!.valueParameterSymbols.map { parameter ->
      val name = parameter.name.identifier
      val resolvedType = parameter.resolvedReturnType

      // Reject function-typed @Modifier properties at parse time. The
      // protocol-guest codegen emits `ContextualSerializer(Function0<Unit>::class)`
      // for these — invalid Kotlin syntax (class literals aren't allowed
      // on parameterized types), which fails the JS compile on
      // generated code the integrator didn't write. The cryptic error
      // surfaces far from the cause (in `:shared-protocol-guest:compileKotlinJs`
      // pointing at a file under `build/generated/`), which is much
      // worse than a clean rejection here.
      //
      // The right shape for an event-like modifier is to put the click
      // handler on the WIDGET as a regular `@Property`, not on a
      // modifier. Every `Button` / `Card` / `Box` follows this pattern.
      // See ServerDrivenUI/docs/KNOWN_BUGS.md U6 for the historical
      // workaround.
      require(!resolvedType.isBasicFunctionType(firSession)) {
        "@Modifier $memberType#$name cannot be a function type. " +
          "Keliver codegen for lambda-typed modifier properties is broken " +
          "on Kotlin/JS — the generated `ContextualSerializer(Function0<Unit>::class)` " +
          "is invalid Kotlin syntax and breaks `:shared-protocol-guest:compileKotlinJs`. " +
          "Move the handler onto the widget as a regular `@Property` instead " +
          "(see Keliver's `Button.onClick` / `Box.onClick` for the canonical " +
          "shape). KNOWN_BUGS.md U6."
      }

      val parameterType = resolvedType.toFqType()
      val property = firClass.symbol.declaredProperties(firSession).single { it.name == parameter.name }

      val defaultExpression = findDefaultExpression(parameter)
      val deprecation = findDeprecationAnnotation(property.annotations)
        ?.toDeprecation { "$memberType.$name" }
      val documentation = parameter.source?.findAndParseKDoc()

      val isSerializable = resolvedType
        .toSymbol(firSession)
        ?.annotations.orEmpty()
        .any { it.fqName(firSession) == FqNames.Serializable }

      val frameRule = property.annotations.findFrameRule(firSession, "$memberType#$name")
      require(!property.annotations.hasReport(firSession)) {
        "@Report $memberType#$name: goes on a widget's event only, not on a modifier's property"
      }
      val marked = frameRule != null || property.annotations.hasFrameMarker(firSession)
      val containsString = (replayable || marked) && firSession.containsString(resolvedType)
      checkFrameRule(
        frameRule,
        resolvedType,
        parameterType.toString(),
        containsString,
        "$memberType#$name",
        hasDefault = defaultExpression != null,
      )
      val markers = property.annotations.findFrameMarkers(
        firSession,
        resolvedType,
        parameterType.toString(),
        containsString,
        frameRule,
        "$memberType#$name",
      )

      ParsedProtocolModifierProperty(
        name = name,
        documentation = documentation,
        type = parameterType,
        isSerializable = isSerializable,
        defaultExpression = defaultExpression,
        deprecation = deprecation,
        frameRule = frameRule,
        containsString = containsString,
        isUrl = markers.isUrl,
        isPositionKey = markers.isPositionKey,
        textPaths = markers.textPaths,
      )
    }
  } else {
    throw IllegalArgumentException(
      "@Modifier $memberType must be 'data' class or object",
    )
  }

  val deprecation = findDeprecationAnnotation(firClass.annotations)
    ?.toDeprecation { memberType.toString() }
  val documentation = firClass.source?.findAndParseKDoc()

  return ParsedProtocolModifier(
    tag = tag,
    scopes = annotation.scopes,
    type = memberType,
    documentation = documentation,
    deprecation = deprecation,
    properties = properties,
    replayable = replayable,
    atOrigin = firClass.annotations.hasAtOrigin(firSession),
    drawingLayers = firClass.annotations.drawingLayers(firSession, "@Modifier $memberType"),
    hostReport = firClass.annotations.hasHostReport(firSession).also { report ->
      if (report) {
        require(properties.count { it.type.toString() == "kotlin.Int" } == 1) {
          "@HostReport $memberType needs exactly one Int property (the callback's handle)"
        }
      }
    },
  )
}

private fun KtSourceElement.findAndParseKDoc(): String? {
  return null
  // TODO We should be finding the KDeclaration on which we can get a KDoc instance and,
  //  hopefully, parsed KDoc rather than raw KDoc.
  // return treeStructure.getChildrenArray(lighterASTNode)
  //   .filterNotNull()
  //   .firstOrNull { it.tokenType == KDocTokens.KDOC }
  //   ?.let { treeStructure.toString(it).toString() }
}

private fun FirContext.findSchemaAnnotation(
  annotations: List<FirAnnotation>,
): SchemaAnnotation? {
  val annotation = annotations.find { it.fqName(firSession) == FqNames.Schema }
    ?: return null

  val membersArray = annotation.argumentMapping
    .mapping[Name.identifier("members")] as? FirCollectionLiteral
    ?: throw AssertionError(annotation.source?.text)
  val members = membersArray.argumentList
    .arguments
    .map {
      val getClassCall = it as? FirGetClassCall
        ?: throw AssertionError(annotation.source?.text)
      val resolvedQualifier = getClassCall.argument as? FirResolvedQualifier
        ?: throw AssertionError(annotation.source?.text)
      val classId = resolvedQualifier.classId
        ?: throw AssertionError(annotation.source?.text)
      classId.toFqType()
    }

  val dependenciesArray = annotation.argumentMapping
    .mapping[Name.identifier("dependencies")] as? FirCollectionLiteral
  val dependencies = dependenciesArray?.arguments.orEmpty()
    .map {
      val functionCall = it as? FirFunctionCall
        ?: throw AssertionError(annotation.source?.text)
      val mapping = (functionCall.argumentList as? FirResolvedArgumentList)
        ?.let { list ->
          list.mapping.entries.associate { (argument, parameter) ->
            parameter.name to argument
          }
        } ?: emptyMap()

      val tagExpression = mapping[Name.identifier("tag")] as? FirLiteralExpression
        ?: throw AssertionError(annotation.source?.text)

      val getClassCall = mapping[Name.identifier("schema")] as? FirGetClassCall
        ?: throw AssertionError(annotation.source?.text)
      val resolvedQualifier = getClassCall.argument as? FirResolvedQualifier
        ?: throw AssertionError(annotation.source?.text)
      val classId = resolvedQualifier.classId
        ?: throw AssertionError(annotation.source?.text)
      val fqType = classId.toFqType()

      DependencyAnnotation(tagExpression.valueAsInt(), fqType)
    }

  val reservedWidgetsArray = annotation.argumentMapping
    .mapping[Name.identifier("reservedWidgets")] as FirCollectionLiteral?
  val reservedWidgets = reservedWidgetsArray?.arguments.orEmpty()
    .map {
      (it as FirLiteralExpression).valueAsInt()
    }

  val reservedModifiersArray = annotation.argumentMapping
    .mapping[Name.identifier("reservedModifiers")] as FirCollectionLiteral?
  val reservedModifiers = reservedModifiersArray?.arguments.orEmpty()
    .map {
      (it as FirLiteralExpression).valueAsInt()
    }

  return SchemaAnnotation(members, dependencies, reservedWidgets, reservedModifiers)
}

private data class SchemaAnnotation(
  val members: List<FqType>,
  val dependencies: List<DependencyAnnotation>,
  val reservedWidgets: List<Int>,
  val reservedModifiers: List<Int>,
) {
  data class DependencyAnnotation(
    val tag: Int,
    val schema: FqType,
  )
}

private fun FirContext.findWidgetAnnotation(
  annotations: List<FirAnnotation>,
): WidgetAnnotation? {
  val annotation = annotations.find { it.fqName(firSession) == FqNames.Widget }
    ?: return null

  val tagExpression = annotation.argumentMapping
    .mapping[Name.identifier("tag")] as? FirLiteralExpression
    ?: throw AssertionError(annotation.source?.text)

  val reservedPropertiesArray = annotation.argumentMapping
    .mapping[Name.identifier("reservedProperties")] as FirCollectionLiteral?
  val reservedProperties = reservedPropertiesArray?.arguments.orEmpty()
    .map {
      (it as FirLiteralExpression).valueAsInt()
    }

  val reservedChildrenArray = annotation.argumentMapping
    .mapping[Name.identifier("reservedChildren")] as FirCollectionLiteral?
  val reservedChildren = reservedChildrenArray?.arguments.orEmpty()
    .map {
      (it as FirLiteralExpression).valueAsInt()
    }

  val internalComposableExpression = annotation.argumentMapping
    .mapping[Name.identifier("internalComposable")] as FirLiteralExpression?

  return WidgetAnnotation(
    tag = tagExpression.valueAsInt(),
    reservedProperties = reservedProperties,
    reservedChildren = reservedChildren,
    internalComposable = internalComposableExpression?.valueAsBoolean() == true,
  )
}

private data class WidgetAnnotation(
  val tag: Int,
  val reservedProperties: List<Int>,
  val reservedChildren: List<Int>,
  val internalComposable: Boolean,
)

private fun FirContext.findPropertyAnnotation(
  annotations: List<FirAnnotation>,
): PropertyAnnotation? {
  val annotation = annotations.find { it.fqName(firSession) == FqNames.Property }
    ?: return null

  val tagExpression = annotation.argumentMapping
    .mapping[Name.identifier("tag")] as? FirLiteralExpression
    ?: throw AssertionError(annotation.source?.text)

  return PropertyAnnotation(tagExpression.valueAsInt())
}

private data class PropertyAnnotation(
  val tag: Int,
)

private fun FirContext.findChildrenAnnotation(
  annotations: List<FirAnnotation>,
): ChildrenAnnotation? {
  val annotation = annotations.find { it.fqName(firSession) == FqNames.Children }
    ?: return null

  val tagExpression = annotation.argumentMapping
    .mapping[Name.identifier("tag")] as? FirLiteralExpression
    ?: throw AssertionError(annotation.source?.text)

  return ChildrenAnnotation(tagExpression.valueAsInt())
}

private data class ChildrenAnnotation(
  val tag: Int,
)

private fun FirContext.findDefaultExpression(
  parameter: FirValueParameterSymbol,
): String? {
  return parameter.defaultValueSource?.let { defaultValue ->
    defaultValue.treeStructure
      .toString(defaultValue.lighterASTNode)
      .toString()
  }
}

private fun FirContext.findModifierAnnotation(
  annotations: List<FirAnnotation>,
): ModifierAnnotation? {
  val annotation = annotations.find { it.fqName(firSession) == FqNames.Modifier }
    ?: return null

  val tagExpression = annotation.argumentMapping.mapping[Name.identifier("tag")] as? FirLiteralExpression
    ?: throw AssertionError(annotation.source?.text)

  val scopesExpression = annotation.argumentMapping.mapping[Name.identifier("scopes")] as? FirVarargArgumentsExpression
  val scopes = scopesExpression?.arguments.orEmpty()
    .map {
      val getClassCall = it as? FirGetClassCall
        ?: throw AssertionError(annotation.source?.text)
      val resolvedQualifier = getClassCall.argument as? FirResolvedQualifier
        ?: throw AssertionError(annotation.source?.text)
      val classId = resolvedQualifier.classId
        ?: throw AssertionError(annotation.source?.text)
      classId.toFqType()
    }

  return ModifierAnnotation(tagExpression.valueAsInt(), scopes)
}

private data class ModifierAnnotation(
  val tag: Int,
  val scopes: List<FqType>,
)

private fun FirContext.findDeprecationAnnotation(
  annotations: List<FirAnnotation>,
): DeprecationAnnotation? {
  val annotation = annotations.find { it.fqName(firSession) == FqNames.Deprecated }
    ?: return null

  val messageExpression = annotation.argumentMapping
    .mapping[Name.identifier("message")] as? FirLiteralExpression
    ?: throw AssertionError(annotation.source?.text)

  val levelExpression = annotation.argumentMapping
    .mapping[Name.identifier("level")] as? FirPropertyAccessExpression
  val levelReference = levelExpression?.calleeReference as? FirNamedReference
  val level = levelReference?.name?.identifier ?: "WARNING"

  val hasReplaceWith = Name.identifier("replaceWith") in annotation.argumentMapping.mapping

  return DeprecationAnnotation(messageExpression.value as String, level, hasReplaceWith)
}

private data class DeprecationAnnotation(
  val message: String,
  val level: String,
  val hasReplaceWith: Boolean,
)

private fun DeprecationAnnotation.toDeprecation(source: () -> String): ParsedDeprecation {
  require(!hasReplaceWith) {
    "Schema deprecation does not support replacements: ${source()}"
  }
  return ParsedDeprecation(
    level = when (level) {
      "WARNING" -> Level.WARNING

      "ERROR" -> Level.ERROR

      else -> {
        throw IllegalArgumentException(
          "Schema deprecation does not support level $level: ${source()}",
        )
      }
    },
    message = message,
  )
}

private fun ConeTypeProjection.toFqType(): FqType {
  return when (this) {
    ConeStarProjection -> FqType.Star
    is ConeKotlinTypeProjection -> {
      when (val type = type) {
        is ConeClassLikeType -> {
          val parameterTypes = type.typeArguments.map { it.toFqType() }
          val variance = when (variance) {
            INVARIANT -> Invariant
            IN_VARIANCE -> In
            OUT_VARIANCE -> Out
          }
          type.lookupTag.classId.toFqType()
            .copy(
              nullable = type.isMarkedNullable,
              parameterTypes = parameterTypes,
              variance = variance,
            )
        }
        else -> throw UnsupportedOperationException()
      }
    }
  }
}

// Kotlin 2.4's FIR holds an Int literal's value as an Int; earlier releases held a Long.
private fun FirLiteralExpression.valueAsInt() = (value as Number).toInt()
private fun FirLiteralExpression.valueAsBoolean() = value as Boolean

private fun ClassId.toFqType() = FqType(
  buildList {
    add(packageFqName.asString())
    addAll(relativeClassName.asString().split('.'))
  },
)

private object FqNames {
  val Children = FqName("dev.keliver.schema.Children")
  val ComposeGroup = FqName("dev.keliver.schema.ComposeGroup")
  val Composable = FqName("androidx.compose.runtime.Composable")
  val Deprecated = FqName("kotlin.Deprecated")
  val Modifier = FqName("dev.keliver.schema.Modifier")
  val Property = FqName("dev.keliver.schema.Property")
  val Schema = FqName("dev.keliver.schema.Schema")
  val Serializable = FqName("kotlinx.serialization.Serializable")
  val Widget = FqName("dev.keliver.schema.Widget")
  val Unit = FqName("kotlin.Unit")
}

/**
 * Kotlin 2.4 removed `FirResolvedQualifier.classId`; this is its former definition.
 */
private val FirResolvedQualifier.classId: ClassId?
  get() = relativeClassFqName?.let { ClassId(packageFqName, it, isLocal = false) }
