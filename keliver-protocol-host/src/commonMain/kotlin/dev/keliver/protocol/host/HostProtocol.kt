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
package dev.keliver.protocol.host

import dev.keliver.Modifier
import dev.keliver.RedwoodCodegenApi
import dev.keliver.protocol.ChildrenTag
import dev.keliver.protocol.Id
import dev.keliver.protocol.ModifierElement
import dev.keliver.protocol.ModifierTag
import dev.keliver.protocol.PropertyTag
import dev.keliver.protocol.WidgetTag
import dev.keliver.widget.WidgetSystem
import kotlin.native.ObjCName
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.json.Json

/**
 * The host-side of the protocol.
 *
 * @see HostProtocolAdapter
 */
@ObjCName("HostProtocol", exact = true)
public sealed interface HostProtocol {
  public val json: Json
  public val mismatchHandler: ProtocolMismatchHandler

  @ObjCName("HostProtocolFactory", exact = true)
  public interface Factory {
    public fun create(
      // As Zipline's: a key a later guest adds is ignored (a released host cannot be patched).
      json: Json = Json { ignoreUnknownKeys = true },
      mismatchHandler: ProtocolMismatchHandler = ProtocolMismatchHandler.Throwing,
    ): HostProtocol
  }
}

/**
 * [HostProtocol] but containing codegen APIs for a schema.
 *
 * @suppress
 */
@RedwoodCodegenApi
public interface GeneratedHostProtocol : HostProtocol {
  /**
   * Look up host protocol information for a widget with the given [tag].
   *
   * Invalid [tag] values can either produce an exception or result in `null` being returned.
   * If `null` is returned, the caller should make every effort to ignore this node and
   * continue executing.
   */
  public fun widget(tag: WidgetTag): WidgetHostProtocol?

  /**
   * Create a new modifier from the specified [element].
   *
   * Invalid [`element.tag`][ModifierElement.tag] values can either produce an exception
   * or result in the unit [`Modifier`][Modifier.Companion] being returned.
   */
  public fun createModifier(element: ModifierElement): Modifier

  /**
   * The drawing layers the widget of [tag] nests around its content (its schema's `@DrawingLayers`), 0 when it declares none or
   * the tag is unknown. [HostProtocolAdapter] weighs a node by it ([TreeWeights.widgetWeight]).
   */
  public fun widgetLayers(tag: WidgetTag): Int = 0

  /** The drawing layers one modifier element of [tag] nests (`@DrawingLayers`), 0 when it declares none ([TreeWeights.elementWeight]). */
  public fun modifierLayers(tag: ModifierTag): Int = 0
}

/**
 * Protocol APIs for a widget definition.
 *
 * @suppress
 */
@RedwoodCodegenApi
public interface WidgetHostProtocol {
  /** Create an instance of this widget wrapped as a [ProtocolNode] with the given [id]. */
  public fun <W : Any> createNode(id: Id, widgetSystem: WidgetSystem<W>): ProtocolNode<W>

  /**
   * Look up a deserializer for the given property [tag].
   *
   * Invalid [tag] values can either produce an exception or result in `null` being returned.
   * If `null` is returned, the caller should make every effort to ignore this property and
   * continue executing.
   */
  public fun propertyDeserializer(tag: PropertyTag): DeserializationStrategy<Any?>?

  /**
   * Look up known children tags for this widget. These are stored as a bare [IntArray]
   * for efficiency, but are otherwise an array of [ChildrenTag] instances. A value of
   * `null` indicates no children.
   */
  public val childrenTags: IntArray?
}
