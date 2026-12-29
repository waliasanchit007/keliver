/*
 * Copyright (C) 2022 Square, Inc.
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
package dev.keliver.tooling.schema

import dev.keliver.tooling.schema.Deprecation.Level
import dev.keliver.tooling.schema.Modifier.Property
import dev.keliver.tooling.schema.ProtocolWidget.ProtocolChildren
import dev.keliver.tooling.schema.ProtocolWidget.ProtocolEvent
import dev.keliver.tooling.schema.ProtocolWidget.ProtocolProperty
import dev.keliver.tooling.schema.ProtocolWidget.ProtocolTrait
import dev.keliver.tooling.schema.Widget.Event.Parameter
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.EncodeDefault.Mode.ALWAYS
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.modules.SerializersModule
import kotlinx.serialization.modules.polymorphic
import kotlinx.serialization.modules.subclass

internal data class ParsedProtocolSchemaSet(
  override val schema: ProtocolSchema,
  override val dependencies: Map<FqType, ProtocolSchema>,
) : ProtocolSchemaSet

@Serializable
internal data class ParsedProtocolSchema(
  /** The format version of this JSON. */
  @OptIn(ExperimentalSerializationApi::class) // Easier than second constructor setting fixed value.
  @EncodeDefault(ALWAYS)
  val version: Int = 1,
  override val type: FqType,
  override val documentation: String? = null,
  override val scopes: List<FqType> = emptyList(),
  override val widgets: List<ParsedProtocolWidget> = emptyList(),
  override val modifiers: List<ParsedProtocolModifier> = emptyList(),
  @SerialName("dependencies")
  override val taggedDependencies: Map<Int, FqType> = emptyMap(),
  override val composeGroup: String? = null,
) : ProtocolSchema {
  init {
    require(version == 1) {
      "Only version 1 is supported"
    }
  }

  override fun toEmbeddedSchema(): EmbeddedSchema {
    return EmbeddedSchema(
      path = toEmbeddedPath(type),
      json = jsonFormat.encodeToString(serializer(), this),
    )
  }

  override fun withTagOffset(offset: Int): ParsedProtocolSchema {
    return copy(
      widgets = widgets.map { widget ->
        widget.copy(tag = offset + widget.tag)
      },
      modifiers = modifiers.map { modifier ->
        // This value is our special "reuse" modifier, which we should not update.
        if (modifier.tag == -4_543_827) {
          modifier
        } else {
          modifier.copy(tag = offset + modifier.tag)
        }
      },
    )
  }

  companion object {
    fun toEmbeddedPath(type: FqType): String {
      return type.names[0].replace('.', '/') + "/" + type.names.drop(1).joinToString(".") + ".json"
    }

    fun parseEmbeddedJson(json: String): ProtocolSchema {
      return jsonFormat.decodeFromString(serializer(), json)
    }

    @OptIn(ExperimentalSerializationApi::class) // For custom indent, which is only a nice-to-have.
    private val jsonFormat = Json {
      prettyPrint = true
      prettyPrintIndent = "\t"
      classDiscriminator = "kind"
      serializersModule = SerializersModule {
        polymorphic(ProtocolTrait::class) {
          subclass(ParsedProtocolChildren::class)
          subclass(ParsedProtocolEvent::class)
          subclass(ParsedProtocolProperty::class)
        }
      }
    }
  }
}

@Serializable
internal data class ParsedDeprecation(
  override val level: Level,
  override val message: String,
) : Deprecation

@Serializable
internal data class ParsedProtocolWidget(
  override val tag: Int,
  override val type: FqType,
  override val deprecation: ParsedDeprecation? = null,
  override val documentation: String? = null,
  override val traits: List<ProtocolTrait> = emptyList(),
  override val internalComposable: Boolean = false,
  override val replayable: Boolean = false,
  override val atOrigin: Boolean = false,
  override val drawingLayers: Int = 0,
) : ProtocolWidget

@Serializable
@SerialName("property")
internal data class ParsedProtocolProperty(
  override val tag: Int,
  override val name: String,
  override val type: FqType,
  override val defaultExpression: String? = null,
  override val deprecation: ParsedDeprecation? = null,
  override val documentation: String? = null,
  override val frameRule: FramePropertyRule? = null,
  override val containsString: Boolean = false,
  override val isUrl: Boolean = false,
  override val isPositionKey: Boolean = false,
  override val textPaths: List<String> = emptyList(),
) : ProtocolProperty

@Serializable
@SerialName("event")
internal data class ParsedProtocolEvent(
  override val tag: Int,
  override val name: String,
  override val parameters: List<ParsedParameter> = emptyList(),
  override val isNullable: Boolean,
  override val defaultExpression: String? = null,
  override val deprecation: ParsedDeprecation? = null,
  override val documentation: String? = null,
  override val isReport: Boolean = false,
) : ProtocolEvent

@Serializable
internal data class ParsedParameter(
  override val type: FqType,
  override val name: String? = null,
) : Parameter

@Serializable
@SerialName("children")
internal data class ParsedProtocolChildren(
  override val tag: Int,
  override val name: String,
  override val scope: FqType? = null,
  override val defaultExpression: String? = null,
  override val documentation: String? = null,
  override val deprecation: ParsedDeprecation? = null,
) : ProtocolChildren

@Serializable
internal data class ParsedProtocolModifier(
  override val tag: Int,
  override val scopes: List<FqType>,
  override val type: FqType,
  override val deprecation: ParsedDeprecation? = null,
  override val documentation: String? = null,
  override val properties: List<ParsedProtocolModifierProperty> = emptyList(),
  override val replayable: Boolean = false,
  override val atOrigin: Boolean = false,
  override val hostReport: Boolean = false,
  override val drawingLayers: Int = 0,
) : ProtocolModifier

@Serializable
internal data class ParsedProtocolModifierProperty(
  override val name: String,
  override val type: FqType,
  override val isSerializable: Boolean,
  override val defaultExpression: String? = null,
  override val deprecation: ParsedDeprecation? = null,
  override val documentation: String? = null,
  override val frameRule: FramePropertyRule? = null,
  override val containsString: Boolean = false,
  override val isUrl: Boolean = false,
  override val isPositionKey: Boolean = false,
  override val textPaths: List<String> = emptyList(),
) : Property
