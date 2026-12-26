/*
 * Copyright (C) 2021 Square, Inc.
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
package dev.keliver.tooling.codegen

import com.squareup.kotlinpoet.AnnotationSpec
import com.squareup.kotlinpoet.BOOLEAN
import com.squareup.kotlinpoet.BYTE
import com.squareup.kotlinpoet.CHAR
import com.squareup.kotlinpoet.ClassName
import com.squareup.kotlinpoet.CodeBlock
import com.squareup.kotlinpoet.DOUBLE
import com.squareup.kotlinpoet.FLOAT
import com.squareup.kotlinpoet.FileSpec
import com.squareup.kotlinpoet.FunSpec
import com.squareup.kotlinpoet.INT
import com.squareup.kotlinpoet.KModifier.INTERNAL
import com.squareup.kotlinpoet.KModifier.OVERRIDE
import com.squareup.kotlinpoet.KModifier.PRIVATE
import com.squareup.kotlinpoet.KModifier.PUBLIC
import com.squareup.kotlinpoet.LONG
import com.squareup.kotlinpoet.MemberName
import com.squareup.kotlinpoet.ParameterizedTypeName.Companion.parameterizedBy
import com.squareup.kotlinpoet.PropertySpec
import com.squareup.kotlinpoet.SHORT
import com.squareup.kotlinpoet.STRING
import com.squareup.kotlinpoet.TypeName
import com.squareup.kotlinpoet.TypeSpec
import com.squareup.kotlinpoet.TypeVariableName
import com.squareup.kotlinpoet.UNIT
import com.squareup.kotlinpoet.U_INT
import com.squareup.kotlinpoet.joinToCode
import dev.keliver.tooling.schema.Modifier
import dev.keliver.tooling.schema.ProtocolSchema
import dev.keliver.tooling.schema.ProtocolSchemaSet
import dev.keliver.tooling.schema.ProtocolWidget
import dev.keliver.tooling.schema.ProtocolWidget.ProtocolChildren
import dev.keliver.tooling.schema.ProtocolWidget.ProtocolEvent
import dev.keliver.tooling.schema.ProtocolWidget.ProtocolProperty
import dev.keliver.tooling.schema.Schema
import dev.keliver.tooling.schema.Widget

private val protocolViewType = UNIT

/*
object ExampleProtocolWidgetSystemFactory : ProtocolWidgetSystemFactory {
  override fun create(
    guestAdapter: GuestProtocolAdapter,
    mismatchHandler: ProtocolMismatchHandler,
  ): ExampleWidgetSystem {
    return ExampleWidgetSystem(
      Example = ProtocolExampleWidgetFactory(guestAdapter, mismatchHandler),
      RedwoodLayout = ProtocolRedwoodLayoutWidgetFactory(guestAdapter, mismatchHandler),
    )
  }

  public override fun modifierTag(element: Modifier.Element): ModifierTag { ... }

  public override fun <T : Modifier.Element> modifierTagAndSerializationStrategy(
    element: T
  ): Pair<ModifierTag, SerializationStrategy<T>?> { ... }
}
*/
internal fun generateProtocolWidgetSystemFactory(
  schemaSet: ProtocolSchemaSet,
): FileSpec {
  val schema = schemaSet.schema
  val type = ClassName(schema.guestProtocolPackage(), "${schema.type.flatName}ProtocolWidgetSystemFactory")
  val widgetSystemType = schema.getWidgetSystemType().parameterizedBy(protocolViewType)
  return buildFileSpec(type) {
    addAnnotation(suppressDeprecations)
    addType(
      TypeSpec.objectBuilder(type)
        .addSuperinterface(ProtocolGuest.ProtocolWidgetSystemFactory)
        .addFunction(
          FunSpec.builder("create")
            .optIn(Redwood.RedwoodCodegenApi)
            .addModifiers(OVERRIDE)
            .addParameter("guestAdapter", ProtocolGuest.GuestProtocolAdapter)
            .addParameter("mismatchHandler", ProtocolGuest.ProtocolMismatchHandler)
            .returns(widgetSystemType)
            .apply {
              val arguments = buildList {
                for (dependency in schemaSet.all) {
                  add(CodeBlock.of("%N = %T(guestAdapter, mismatchHandler)", dependency.type.flatName, schema.protocolWidgetFactoryType(dependency)))
                }
                // A root with optional groups (MS4-03): a guest has every group, so no widget is absent.
                if (schema.acceptsAbsentGroups) {
                  add(CodeBlock.of("absentWidget = { throw %T(%S) }", Stdlib.AssertionError, "a guest has every group"))
                }
              }
              addStatement("return %T(\n%L)", schema.getWidgetSystemType(), arguments.joinToCode(separator = ",\n"))
            }
            .build(),
        )
        .addFunction(modifierTagAndSerializationStrategy(schemaSet))
        .build(),
    )
  }
}

/*
internal class ProtocolExampleWidgetFactory(
  private val guestAdapter: GuestProtocolAdapter,
  private val mismatchHandler: ProtocolMismatchHandler,
) : ExampleWidgetFactory<Unit> {
  private val serializers: ProtocolExampleSerializers = ProtocolExampleSerializers(guestAdapter)

  override fun Box(): Box<Unit> {
    val widget = ProtocolExampleBox(guestAdapter, mismatchHandler, serializers)
    guestAdapter.appendCreate(widget.id, widget.tag)
    return widget
  }
  override fun Text(): Text<Unit> {
    val widget = ProtocolExampleText(guestAdapter, mismatchHandler, serializers)
    guestAdapter.appendCreate(widget.id, widget.tag)
    return widget
  }
  override fun Button(): Button<Unit> {
    val widget = ProtocolExampleButton(guestAdapter, mismatchHandler, serializers)
    guestAdapter.appendCreate(widget.id, widget.tag)
    return widget
  }
}
*/
internal fun generateProtocolWidgetFactory(
  generatingSchema: ProtocolSchema,
  widgetSchema: ProtocolSchema,
): FileSpec {
  val type = generatingSchema.protocolWidgetFactoryType(widgetSchema)
  return buildFileSpec(type) {
    addAnnotation(suppressDeprecations)
    addType(
      TypeSpec.classBuilder(type)
        .addModifiers(INTERNAL)
        .addSuperinterface(widgetSchema.getWidgetFactoryType().parameterizedBy(protocolViewType))
        .addAnnotation(Redwood.RedwoodCodegenApi)
        .primaryConstructor(
          FunSpec.constructorBuilder()
            .addParameter("guestAdapter", ProtocolGuest.GuestProtocolAdapter)
            .addParameter("mismatchHandler", ProtocolGuest.ProtocolMismatchHandler)
            .build(),
        )
        .addProperty(
          PropertySpec.builder("guestAdapter", ProtocolGuest.GuestProtocolAdapter, PRIVATE)
            .initializer("guestAdapter")
            .build(),
        )
        .addProperty(
          PropertySpec.builder("mismatchHandler", ProtocolGuest.ProtocolMismatchHandler, PRIVATE)
            .initializer("mismatchHandler")
            .build(),
        )
        .addProperty(
          PropertySpec.builder("serializers", generatingSchema.protocolSerializersType(widgetSchema), PRIVATE)
            .initializer("%T(guestAdapter)", generatingSchema.protocolSerializersType(widgetSchema))
            .build(),
        )
        .apply {
          for (widget in widgetSchema.widgets) {
            addFunction(
              FunSpec.builder(widget.type.flatName)
                .addModifiers(OVERRIDE)
                .returns(widgetSchema.widgetType(widget).parameterizedBy(protocolViewType))
                .addStatement(
                  "val widget = %T(guestAdapter, mismatchHandler, serializers)",
                  generatingSchema.protocolWidgetType(widget, widgetSchema),
                )
                .addStatement("guestAdapter.appendCreate(widget.id, widget.tag)")
                .addStatement("return widget")
                .build(),
            )
          }
          for (modifier in widgetSchema.unscopedModifiers) {
            addFunction(
              FunSpec.builder(modifier.type.flatName)
                .addModifiers(OVERRIDE)
                .addParameter("value", protocolViewType)
                .addParameter("modifier", widgetSchema.modifierType(modifier))
                .build(),
            )
          }
        }
        .build(),
    )
  }
}

/** The type of each property and event argument of [this] schema's widgets, with its number in the generated serializers. */
internal fun ProtocolSchema.serializerIds(): Map<TypeName, Int> {
  val result = mutableMapOf<TypeName, Int>()
  for (trait in widgets.flatMap { it.traits }) {
    when (trait) {
      // Work around https://github.com/Kotlin/kotlinx.serialization/issues/2713: a UInt is sent without a serializer.
      is ProtocolProperty -> trait.type.asTypeName().let { if (it != U_INT) result.getOrPut(it) { result.size } }
      is ProtocolEvent -> for (parameter in trait.parameters) result.getOrPut(parameter.type.asTypeName()) { result.size }
      is ProtocolChildren -> {}
    }
  }
  return result
}

/*
internal class ProtocolExampleSerializers(
  private val guestAdapter: GuestProtocolAdapter,
) {
  private var built_0: KSerializer<String?>? = null

  val serializer_0: KSerializer<String?>
    get() = built_0 ?: guestAdapter.json.serializersModule.serializer<String?>().also { built_0 = it }
}
*/
/**
 * The widgets' serializers, one set for each [ProtocolGuest.GuestProtocolAdapter]. Kotlin/JS looks a serializer up by its type each time
 * it is asked (it caches nothing), and a widget asked for each of its properties' serializers when it was created. Now a type is looked
 * up when it is first sent or received, once for all the widgets that share an adapter, and so its `Json`, contextual serializers
 * included. A type without a serializer fails then, not when a widget with such a property or event is created.
 */
internal fun generateProtocolSerializers(
  generatingSchema: ProtocolSchema,
  widgetSchema: ProtocolSchema,
  serializerIds: Map<TypeName, Int> = widgetSchema.serializerIds(),
): FileSpec {
  val type = generatingSchema.protocolSerializersType(widgetSchema)
  return buildFileSpec(type) {
    addAnnotation(suppressDeprecations)
    addType(
      TypeSpec.classBuilder(type)
        .addModifiers(INTERNAL)
        .addAnnotation(Redwood.RedwoodCodegenApi)
        .primaryConstructor(
          FunSpec.constructorBuilder()
            .addParameter("guestAdapter", ProtocolGuest.GuestProtocolAdapter)
            .build(),
        )
        .addProperty(
          PropertySpec.builder("guestAdapter", ProtocolGuest.GuestProtocolAdapter, PRIVATE)
            .initializer("guestAdapter")
            .build(),
        )
        .apply {
          for ((typeName, id) in serializerIds) {
            val serializerType = KotlinxSerialization.KSerializer.parameterizedBy(typeName)
            addProperty(
              PropertySpec.builder("built_$id", serializerType.copy(nullable = true), PRIVATE)
                .mutable()
                .initializer("null")
                .build(),
            )
            addProperty(
              PropertySpec.builder("serializer_$id", serializerType)
                .getter(
                  FunSpec.getterBuilder()
                    .addStatement(
                      "return built_%1L ?: guestAdapter.json.serializersModule.%2M<%3T>().also { built_%1L = it }",
                      id,
                      KotlinxSerialization.serializer,
                      typeName,
                    )
                    .build(),
                )
                .build(),
            )
          }
        }
        .build(),
    )
  }
}

/*
internal class ProtocolButton(
  private val guestAdapter: GuestProtocolAdapter,
  private val mismatchHandler: ProtocolMismatchHandler,
  private val protocolSerializers: ProtocolExampleSerializers,
) : ProtocolWidget, Button<Unit> {
  public override val id: Id = guestAdapter.nextId()
  public override val tag: WidgetTag get() = WidgetTag(3)
  public override var removeIndex: Int = INVALID_INDEX

  private var onClick: (() -> Unit)? = null

  override var modifier: Modifier
    get() = throw AssertionError()
    set(value) {
      guestAdapter.appendModifierChange(id, value)
    }

  override fun text(text: String?) {
    this.guestAdapter.appendPropertyChange(this.id, WidgetTag(3), PropertyTag(1), this.protocolSerializers.serializer_0, text)
  }

  override fun onClick(onClick: (() -> Unit)?) {
    val onClickSet = onClick != null
    if (onClickSet != (this.onClick != null)) {
      guestAdapter.appendPropertyChange(this.id, WidgetTag(3), PropertyTag(3), onClickSet)
    }
    this.onClick = onClick
  }

  override fun sendEvent(event: Event) {
    when (event.tag.value) {
      3 -> onClick?.invoke()
      else -> mismatchHandler.onUnknownEvent(12, event.tag)
    }
  }

  override fun depthFirstWalk(block: (ProtocolWidget, ChildrenTag, ProtocolWidgetChildren) -> Unit) {
  }
}
*/
internal fun generateProtocolWidget(
  generatingSchema: ProtocolSchema,
  widgetSchema: ProtocolSchema,
  widget: ProtocolWidget,
  serializerIds: Map<TypeName, Int> = widgetSchema.serializerIds(),
): FileSpec {
  val type = generatingSchema.protocolWidgetType(widget, widgetSchema)
  val widgetName = widgetSchema.widgetType(widget)
  return buildFileSpec(type) {
    addAnnotation(suppressDeprecations)
    addType(
      TypeSpec.classBuilder(type)
        .addModifiers(INTERNAL)
        .addSuperinterface(ProtocolGuest.ProtocolWidget)
        .addSuperinterface(widgetName.parameterizedBy(protocolViewType))
        .addAnnotation(Redwood.RedwoodCodegenApi)
        .primaryConstructor(
          FunSpec.constructorBuilder()
            .addParameter("guestAdapter", ProtocolGuest.GuestProtocolAdapter)
            .addParameter("mismatchHandler", ProtocolGuest.ProtocolMismatchHandler)
            .addParameter("protocolSerializers", generatingSchema.protocolSerializersType(widgetSchema))
            .build(),
        )
        .addProperty(
          PropertySpec.builder("guestAdapter", ProtocolGuest.GuestProtocolAdapter, PRIVATE)
            .initializer("guestAdapter")
            .build(),
        )
        .addProperty(
          PropertySpec.builder("mismatchHandler", ProtocolGuest.ProtocolMismatchHandler, PRIVATE)
            .initializer("mismatchHandler")
            .build(),
        )
        .addProperty(
          PropertySpec.builder("protocolSerializers", generatingSchema.protocolSerializersType(widgetSchema), PRIVATE)
            .initializer("protocolSerializers")
            .build(),
        )
        .addProperty(
          PropertySpec.builder("id", Protocol.Id, OVERRIDE)
            .initializer("guestAdapter.nextId()")
            .build(),
        )
        .addProperty(
          PropertySpec.builder("tag", Protocol.WidgetTag, OVERRIDE)
            .getter(
              FunSpec.getterBuilder()
                .addStatement("return %T(%L)", Protocol.WidgetTag, widget.tag)
                .build(),
            )
            .build(),
        )
        .addProperty(
          PropertySpec.builder("removeIndex", INT, OVERRIDE)
            .mutable(true)
            .initializer("%T.INVALID_INDEX", ProtocolGuest.ProtocolWidget)
            .build(),
        )
        .apply {
          for (trait in widget.traits) {
            when (trait) {
              is ProtocolProperty -> {
                val traitTypeName = trait.type.asTypeName()
                addFunction(
                  FunSpec.builder(trait.name)
                    .addModifiers(OVERRIDE)
                    .addParameter(trait.name, traitTypeName)
                    .apply {
                      // Work around https://github.com/Kotlin/kotlinx.serialization/issues/2713.
                      if (traitTypeName == U_INT) {
                        addStatement(
                          "this.guestAdapter.appendPropertyChange(this.id, %T(%L), %T(%L), %N)",
                          Protocol.WidgetTag,
                          widget.tag,
                          Protocol.PropertyTag,
                          trait.tag,
                          trait.name,
                        )
                      } else {
                        addStatement(
                          "this.guestAdapter.appendPropertyChange(this.id, %T(%L), %T(%L), this.protocolSerializers.serializer_%L, %N)",
                          Protocol.WidgetTag,
                          widget.tag,
                          Protocol.PropertyTag,
                          trait.tag,
                          serializerIds.getValue(traitTypeName),
                          trait.name,
                        )
                      }
                    }
                    .build(),
                )
              }

              is ProtocolEvent -> {
                addProperty(
                  PropertySpec.builder(trait.name, trait.lambdaType.copy(nullable = true), PRIVATE)
                    .mutable()
                    .initializer("null")
                    .build(),
                )
                if (trait.isNullable) {
                  addProperty(
                    PropertySpec.builder(trait.name + "_firstSet", BOOLEAN, PRIVATE)
                      .mutable()
                      .initializer("true")
                      .build(),
                  )
                }
                addFunction(
                  FunSpec.builder(trait.name)
                    .addModifiers(OVERRIDE)
                    .addParameter(trait.name, trait.lambdaType)
                    .apply {
                      val newValue = if (trait.isNullable) {
                        addStatement("val %1NSet = %1N != null", trait.name)
                        beginControlFlow("if (%1NSet != (this.%1N != null) || %1N_firstSet)", trait.name)
                        addStatement("%N_firstSet = false", trait.name)
                        trait.name + "Set"
                      } else {
                        beginControlFlow("if (this.%1N == null)", trait.name)
                        "true"
                      }
                      addStatement(
                        "this.guestAdapter.appendPropertyChange(this.id, %T(%L), %T(%L), %L)",
                        Protocol.WidgetTag,
                        widget.tag,
                        Protocol.PropertyTag,
                        trait.tag,
                        newValue,
                      )
                    }
                    .endControlFlow()
                    .addStatement("this.%1N = %1N", trait.name)
                    .build(),
                )
              }

              is ProtocolChildren -> {
                addProperty(
                  PropertySpec.builder(trait.name, ProtocolGuest.ProtocolWidgetChildren)
                    .addModifiers(OVERRIDE)
                    .initializer("%T(id, %T(%L), guestAdapter)", ProtocolGuest.ProtocolWidgetChildren, Protocol.ChildrenTag, trait.tag)
                    .build(),
                )
              }
            }
          }

          addFunction(
            FunSpec.builder("sendEvent")
              .addModifiers(OVERRIDE)
              .addParameter("event", Protocol.Event)
              .beginControlFlow("when (event.tag.value)")
              .apply {
                for (event in widget.traits.filterIsInstance<ProtocolEvent>()) {
                  val arguments = mutableListOf<CodeBlock>()
                  for ((index, parameter) in event.parameters.withIndex()) {
                    arguments += CodeBlock.of(
                      "guestAdapter.json.decodeFromJsonElement(this.protocolSerializers.serializer_%L, event.args[%L])",
                      serializerIds.getValue(parameter.type.asTypeName()),
                      index,
                    )
                  }
                  addStatement(
                    "%L -> %N?.invoke(%L)",
                    event.tag,
                    event.name,
                    arguments.joinToCode(),
                  )
                }
              }
              .addStatement("else -> mismatchHandler.onUnknownEvent(tag, event.tag)")
              .endControlFlow()
              .build(),
          )
        }
        .addProperty(
          PropertySpec.builder("modifier", Redwood.Modifier, OVERRIDE)
            .mutable()
            .getter(
              FunSpec.getterBuilder()
                .addStatement("throw %T()", Stdlib.AssertionError)
                .build(),
            )
            .setter(
              FunSpec.setterBuilder()
                .addParameter("value", Redwood.Modifier)
                .addStatement("guestAdapter.appendModifierChange(id, value)")
                .build(),
            )
            .build(),
        )
        .addFunction(
          FunSpec.builder("depthFirstWalk")
            .addModifiers(OVERRIDE)
            .addParameter("visitor", ProtocolGuest.ProtocolWidgetChildrenVisitor)
            .apply {
              for (trait in widget.traits) {
                if (trait is ProtocolChildren) {
                  addStatement("%N.depthFirstWalk(this, visitor)", trait.name)
                }
              }
            }
            .build(),
        )
        .build(),
    )
  }
}

/*
private var builtGrowTagAndSerializer: Pair<ModifierTag, SerializationStrategy<Grow>?>? = null

internal val GrowTagAndSerializer: Pair<ModifierTag, SerializationStrategy<Grow>?>
  get() = builtGrowTagAndSerializer ?: newGrowTagAndSerializer().also { builtGrowTagAndSerializer = it }

private fun newGrowTagAndSerializer(): Pair<ModifierTag, SerializationStrategy<Grow>?> =
    ModifierTag(1_000_001) to object : SerializationStrategy<Grow> {
  override val descriptor =
    buildClassSerialDescriptor("dev.keliver.layout.Grow") {
      element<Double>("value")
    }

  override fun serialize(encoder: Encoder, value: Grow) {
    encoder.encodeStructure(descriptor) {
      encodeDoubleElement(descriptor, 0, value.value)
    }
  }

  override fun deserialize(decoder: Decoder): Grow {
    throw AssertionError()
  }
}

Built when its modifier is first sent, not by the property's initializer: Kotlin/JS runs all of a file's initializers
when the first of them is read, so the first element of an app's first screen built the serializer of every modifier in
the schema (132 in the core group: about 40% of that screen's composition).
*/
internal fun generateProtocolModifierSerializers(
  generatingSchema: ProtocolSchema,
  modifierSchema: ProtocolSchema,
): FileSpec? {
  if (modifierSchema.modifiers.isEmpty()) {
    return null
  }
  return buildFileSpec(generatingSchema.guestProtocolPackage(modifierSchema), "modifierSerializers") {
    addAnnotation(suppressDeprecations)

    for (modifier in modifierSchema.modifiers) {
      val serializerTagAndSerializer = generatingSchema.modifierTagAndSerializer(modifier, modifierSchema)
      val modifierType = modifierSchema.modifierType(modifier)

      var nextSerializerId = 0
      val serializerIds = mutableMapOf<TypeName, Int>()
      val serializables = mutableSetOf<TypeName>()

      val descriptorBody = CodeBlock.builder()
      val serializerBody = CodeBlock.builder()
      for ((index, property) in modifier.properties.withIndex()) {
        val propertyType = property.type.asTypeName()
        descriptorBody.addStatement("%M<%T>(%S)", KotlinxSerialization.element, propertyType, property.name)

        if (property.defaultExpression != null) {
          serializerBody.beginControlFlow(
            "if (composite.shouldEncodeElementDefault(descriptor, %L) || value.%N != %L)",
            index,
            property.name,
            property.defaultExpression,
          )
        }
        when (propertyType) {
          BOOLEAN -> serializerBody.addStatement(
            "composite.encodeBooleanElement(descriptor, %L, value.%N)",
            index,
            property.name,
          )

          BYTE -> serializerBody.addStatement(
            "composite.encodeByteElement(descriptor, %L, value.%N)",
            index,
            property.name,
          )

          CHAR -> serializerBody.addStatement(
            "composite.encodeCharElement(descriptor, %L, value.%N)",
            index,
            property.name,
          )

          SHORT -> serializerBody.addStatement(
            "composite.encodeShortElement(descriptor, %L, value.%N)",
            index,
            property.name,
          )

          INT -> serializerBody.addStatement(
            "composite.encodeIntElement(descriptor, %L, value.%N)",
            index,
            property.name,
          )

          LONG -> serializerBody.addStatement(
            "composite.encodeLongElement(descriptor, %L, value.%N)",
            index,
            property.name,
          )

          FLOAT -> serializerBody.addStatement(
            "composite.encodeFloatElement(descriptor, %L, value.%N)",
            index,
            property.name,
          )

          DOUBLE -> serializerBody.addStatement(
            "composite.encodeDoubleElement(descriptor, %L, value.%N)",
            index,
            property.name,
          )

          STRING -> serializerBody.addStatement(
            "composite.encodeStringElement(descriptor, %L, value.%N)",
            index,
            property.name,
          )

          else -> {
            val serializerId = serializerIds.computeIfAbsent(propertyType) {
              nextSerializerId++
            }
            if (property.isSerializable) {
              serializables += propertyType
            }
            serializerBody.addStatement(
              "composite.encodeSerializableElement(descriptor, %L, serializer_%L, value.%N)",
              index,
              serializerId,
              property.name,
            )
          }
        }
        if (property.defaultExpression != null) {
          serializerBody.endControlFlow()
        }
      }

      val serializationStrategyType =
        KotlinxSerialization.SerializationStrategy.parameterizedBy(modifierType)
      val serializationStrategyValue = if (modifier.properties.isNotEmpty()) {
        TypeSpec.anonymousClassBuilder()
          .addSuperinterface(serializationStrategyType)
          .addProperty(
            PropertySpec.builder("descriptor", KotlinxSerialization.SerialDescriptor)
              .addModifiers(OVERRIDE)
              .initializer(
                CodeBlock.builder()
                  .beginControlFlow(
                    "%M(%S)",
                    KotlinxSerialization.buildClassSerialDescriptor,
                    modifierType.toString(),
                  )
                  .add(descriptorBody.build())
                  .endControlFlow()
                  .build(),
              )
              .build(),
          )
          .apply {
            for ((typeName, id) in serializerIds) {
              val typeSerializer = KotlinxSerialization.KSerializer.parameterizedBy(typeName)
              addProperty(
                PropertySpec.builder("serializer_$id", typeSerializer)
                  .optIn(KotlinxSerialization.ExperimentalSerializationApi)
                  .addModifiers(PRIVATE)
                  .apply {
                    val parameters = mutableListOf(CodeBlock.of("%T::class", typeName))
                    // Emit the .serializer() fallback for any non-parameterized
                    // type. This is broader than the schema-parser's
                    // `isSerializable` flag because the FIR parser's annotation
                    // detection misses cross-module @Serializable enums (the
                    // resolved type symbol doesn't preserve declaration-site
                    // annotations for cross-module types). Without the fallback,
                    // `ContextualSerializer(SchemaColor::class)` throws a
                    // SerializationException at encode time, the protocol path
                    // swallows it silently, and the host renders a white screen
                    // with zero logs. With the fallback, the encode falls
                    // through to MyEnum.serializer() which always exists for
                    // @Serializable enum/data classes. If the type isn't
                    // @Serializable, the codegen output references a
                    // non-existent .serializer() companion → compile error
                    // with a clear "this type needs @Serializable" message,
                    // which is strictly better than the silent runtime
                    // white-screen failure.
                    //
                    // Parameterized types (List<T>, Map<K,V>, etc.) still gate
                    // on the parser-provided isSerializable flag because their
                    // .serializer() shape requires per-type-argument serializer
                    // composition that we can't synthesize generically here.
                    // See ServerDrivenUI/docs/KNOWN_BUGS.md U10 for the full
                    // historical context.
                    val emitFallback = if (typeName is ClassName) {
                      true
                    } else {
                      typeName in serializables
                    }
                    if (emitFallback) {
                      // Stdlib types (UInt, Duration, …) get their
                      // serializer from kotlinx.serialization.builtins;
                      // user @Serializable types use the plugin-generated
                      // companion accessor. See KNOWN_BUGS U13 (the bug)
                      // and U10 (why the fallback exists at all).
                      if (typeName is ClassName && typeName.isStdlibSerializableType()) {
                        parameters += CodeBlock.of("%T.%M()", typeName, KotlinxSerialization.builtinsSerializer)
                      } else {
                        parameters += CodeBlock.of("%T.serializer()", typeName)
                      }
                      parameters += CodeBlock.of("emptyArray()")
                    }

                    initializer(
                      "%T(%L)",
                      KotlinxSerialization.ContextualSerializer,
                      parameters.joinToCode(),
                    )
                  }
                  .build(),
              )
            }
          }
          .addFunction(
            FunSpec.builder("serialize")
              .addModifiers(OVERRIDE)
              .addParameter("encoder", KotlinxSerialization.Encoder)
              .addParameter("value", modifierType)
              .apply {
                if (modifier.properties.any { it.defaultExpression != null }) {
                  optIn(KotlinxSerialization.ExperimentalSerializationApi)
                }
              }
              .addStatement("val composite = encoder.beginStructure(descriptor)")
              .addCode(serializerBody.build())
              .addStatement("composite.endStructure(descriptor)")
              .build(),
          )
          .build()
      } else {
        null
      }

      val tagAndSerializerType = Stdlib.Pair.parameterizedBy(
        Protocol.ModifierTag,
        serializationStrategyType.copy(nullable = true),
      )
      // Two threads that send a modifier first at once (a JVM guest; JavaScript has one) build it twice: either will do.
      val name = serializerTagAndSerializer.simpleName
      val built = "built$name"
      addProperty(
        PropertySpec.builder(built, tagAndSerializerType.copy(nullable = true), PRIVATE)
          .mutable()
          .initializer("null")
          .build(),
      )
      addProperty(
        PropertySpec.builder(name, tagAndSerializerType, INTERNAL)
          .getter(
            FunSpec.getterBuilder()
              .addStatement("return %1N ?: %2N().also·{ %1N = it }", built, "new$name")
              .build(),
          )
          .build(),
      )
      addFunction(
        FunSpec.builder("new$name")
          .addModifiers(PRIVATE)
          .returns(tagAndSerializerType)
          .addCode("return %L\n", CodeBlock.of("%T(%L) to %L", Protocol.ModifierTag, modifier.tag, serializationStrategyValue))
          .build(),
      )
    }
  }
}

/*
@RedwoodCodegenApi
@Suppress("UNCHECKED_CAST")
public override fun <T : Modifier.Element> modifierTagAndSerializationStrategy(
  element: T,
): Pair<ModifierTag, SerializationStrategy<T>?> =
  when (element) {
    is CustomType -> CustomTypeTagAndSerializer
    is CustomTypeStateless -> CustomTypeStatelessTagAndSerializer
    else -> throw AssertionError()
  }
*/
internal fun modifierTagAndSerializationStrategy(
  schemaSet: ProtocolSchemaSet,
): FunSpec {
  val schema = schemaSet.schema
  val allModifiers = schemaSet.allModifiers()
  val t = TypeVariableName("T", Redwood.ModifierElement)
  val returnType = Stdlib.Pair.parameterizedBy(
    Protocol.ModifierTag,
    KotlinxSerialization.KSerializer.parameterizedBy(t).copy(nullable = true),
  )
  return FunSpec.builder("modifierTagAndSerializationStrategy")
    .addAnnotation(Redwood.RedwoodCodegenApi)
    .addAnnotation(
      AnnotationSpec.builder(Suppress::class)
        .addMember("%S", "UNCHECKED_CAST")
        .build(),
    )
    .addModifiers(PUBLIC, OVERRIDE)
    .addTypeVariable(t)
    .addParameter("element", t)
    .returns(returnType)
    .addCode("return when·(element)·{⇥\n")
    .apply {
      // In tag order, not in declaration order: a guest walks these checks for every element it sends, and the first tags a schema gave
      // out are its common modifiers (padding, size, …). The types are disjoint, so the order changes nothing else.
      for ((modifierSchema, modifier) in allModifiers.sortedBy { (_, modifier) -> modifier.tag }) {
        val modifierType = modifierSchema.modifierType(modifier)
        addStatement(
          "is %T -> %M",
          modifierType,
          schema.modifierTagAndSerializer(modifier, modifierSchema),
        )
      }
    }
    .addStatement("else -> throw %T()", Stdlib.AssertionError)
    .addCode("⇤} as %T\n", returnType)
    .build()
}

private fun Schema.protocolWidgetFactoryType(otherSchema: Schema): ClassName {
  return ClassName(guestProtocolPackage(otherSchema), "Protocol${type.flatName}WidgetFactory")
}

private fun Schema.protocolSerializersType(otherSchema: Schema): ClassName {
  return ClassName(guestProtocolPackage(otherSchema), "Protocol${type.flatName}Serializers")
}

private fun Schema.protocolWidgetType(widget: Widget, widgetSchema: Schema): ClassName {
  return ClassName(guestProtocolPackage(widgetSchema), "Protocol${widget.type.flatName}")
}

private fun Schema.modifierTagAndSerializer(modifier: Modifier, modifierSchema: Schema): MemberName {
  return MemberName(guestProtocolPackage(modifierSchema), modifier.type.flatName + "TagAndSerializer")
}
