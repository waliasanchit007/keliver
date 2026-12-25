/*
 * Copyright (C) 2024 Square, Inc.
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
package dev.keliver.treehouse

import app.cash.zipline.asDynamicFunction
import app.cash.zipline.sourceType
import dev.keliver.Modifier
import dev.keliver.RedwoodCodegenApi
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.FrameCacheMarker
import dev.keliver.protocol.Change
import dev.keliver.protocol.ChangesSink
import dev.keliver.protocol.ChildrenTag
import dev.keliver.protocol.Event
import dev.keliver.protocol.Id
import dev.keliver.protocol.PropertyTag
import dev.keliver.protocol.RedwoodVersion
import dev.keliver.protocol.WidgetTag
import dev.keliver.protocol.guest.FrameCacheMarkerEncoding
import dev.keliver.protocol.guest.GuestProtocolAdapter
import dev.keliver.protocol.guest.ProtocolMismatchHandler
import dev.keliver.protocol.guest.ProtocolWidget
import dev.keliver.protocol.guest.ProtocolWidget.Companion.INVALID_INDEX
import dev.keliver.protocol.guest.ProtocolWidgetChildren
import dev.keliver.protocol.guest.ProtocolWidgetSystemFactory
import dev.keliver.protocol.guest.orderBeforeParentsAreRemoved
import dev.keliver.protocol.guest.receiveEvent
import dev.keliver.widget.WidgetSystem
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.encodeToDynamic

internal actual fun GuestProtocolAdapter(
  json: Json,
  hostVersion: RedwoodVersion,
  widgetSystemFactory: ProtocolWidgetSystemFactory,
  mismatchHandler: ProtocolMismatchHandler,
): GuestProtocolAdapter = FastGuestProtocolAdapter(
  json = json,
  hostVersion = hostVersion,
  widgetSystemFactory = widgetSystemFactory,
  mismatchHandler = mismatchHandler,
)

/**
 * A marker as a modifier element in the form this adapter writes: `[tag]`, or `[tag, {…}]` with the
 * fields as a dynamic object whose numbers are JavaScript numbers.
 */
@OptIn(ExperimentalKeliverHostFeaturesApi::class, RedwoodCodegenApi::class)
internal fun frameCacheMarkerElement(marker: FrameCacheMarker): dynamic {
  val tag = marker.tag
  val fields = FrameCacheMarkerEncoding.plainFields(marker)
  if (fields.isEmpty()) return js("""[tag]""")
  val value = js("{}")
  for ((name, field) in fields) {
    value[name] = field
  }
  return js("""[tag,value]""")
}

@OptIn(ExperimentalSerializationApi::class, RedwoodCodegenApi::class, ExperimentalKeliverHostFeaturesApi::class)
internal class FastGuestProtocolAdapter(
  override val json: Json = Json { ignoreUnknownKeys = true },
  hostVersion: RedwoodVersion,
  private val widgetSystemFactory: ProtocolWidgetSystemFactory,
  private val mismatchHandler: ProtocolMismatchHandler = ProtocolMismatchHandler.Throwing,
) : GuestProtocolAdapter(hostVersion) {
  private var nextValue = Id.Root.value + 1
  private val widgets = JsMap<Int, ProtocolWidget>()
  private val removed = JsSet<Int>()
  private val changes = JsArray<Change>()
  private lateinit var changesSinkService: ChangesSinkService
  private lateinit var sendChanges: (service: ChangesSinkService, args: Array<*>) -> Any?

  override val widgetSystem: WidgetSystem<Unit> =
    widgetSystemFactory.create(this, mismatchHandler)

  override val root: ProtocolWidgetChildren =
    ProtocolWidgetChildren(Id.Root, ChildrenTag.Root, this)

  override fun sendEvent(event: Event) {
    val node = widgets[event.id.value]
    if (node != null) {
      node.receiveEvent(event, mismatchHandler)
    } else if (event.id.value <= Id.Root.value || event.id.value >= nextValue) {
      mismatchHandler.onUnknownEventNode(event.id, event.tag)
    } else {
      mismatchHandler.onStaleEventNode(event.id, event.tag)
    }
  }

  override fun initChangesSink(changesSink: ChangesSink) {
    val changesSinkService = changesSink as ChangesSinkService
    initChangesSink(
      changesSinkService = changesSinkService,
      sendChanges = changesSinkService.sourceType!!.functions
        .single { "sendChanges" in it.signature }
        .asDynamicFunction(),
    )
  }

  internal fun initChangesSink(
    changesSinkService: ChangesSinkService,
    sendChanges: (service: ChangesSinkService, args: Array<*>) -> Any?,
  ) {
    this.changesSinkService = changesSinkService
    this.sendChanges = sendChanges
  }

  override fun nextId(): Id {
    val value = nextValue
    nextValue = value + 1
    return Id(value)
  }

  override fun appendCreate(
    id: Id,
    tag: WidgetTag,
  ) {
    val id = id
    val tag = tag
    changes.push(js("""["create",{"id":id,"tag":tag}]"""))
  }

  override fun <T> appendPropertyChange(
    id: Id,
    widgetTag: WidgetTag,
    propertyTag: PropertyTag,
    serializer: KSerializer<T>,
    value: T,
  ) {
    val id = id
    val widget = widgetTag
    val tag = propertyTag
    val encodedValue = value?.let { json.encodeToDynamic(serializer, it) }
    changes.push(js("""["property",{"id":id,"widget":widget,"tag":tag,"value":encodedValue}]"""))
  }

  override fun appendPropertyChange(
    id: Id,
    widgetTag: WidgetTag,
    propertyTag: PropertyTag,
    value: Boolean,
  ) {
    val id = id
    val widget = widgetTag
    val tag = propertyTag
    val value = value
    changes.push(js("""["property",{"id":id,"widget":widget,"tag":tag,"value":value}]"""))
  }

  override fun appendPropertyChange(
    id: Id,
    widgetTag: WidgetTag,
    propertyTag: PropertyTag,
    value: UInt,
  ) {
    val id = id
    val widget = widgetTag
    val tag = propertyTag
    val value = value.toDouble()
    changes.push(js("""["property",{"id":id,"widget":widget,"tag":tag,"value":value}]"""))
  }

  override fun appendModifierChange(id: Id, value: Modifier) {
    val elements = js("[]")

    value.forEach { element ->
      // The cached-frame markers are framework elements: the generated function below knows schema
      // modifiers only and throws for anything else.
      val marker = FrameCacheMarkerEncoding.markerOrNull(element)
      if (marker != null) {
        elements.push(frameCacheMarkerElement(marker))
        return@forEach
      }
      val (tag, serializer) = widgetSystemFactory.modifierTagAndSerializationStrategy(element)
      when {
        serializer != null -> {
          val value = json.encodeToDynamic(serializer, element)
          elements.push(js("""[tag,value]"""))
        }
        else -> {
          elements.push(js("""[tag]"""))
        }
      }
    }

    val id = id
    changes.push(js("""["modifier",{"id":id,"elements":elements}]"""))
  }

  override fun appendAdd(
    id: Id,
    tag: ChildrenTag,
    index: Int,
    child: ProtocolWidget,
  ) {
    val childId = child.id.value
    val knownId = widgets.has(childId)
    if (child.removeIndex != INVALID_INDEX) {
      // Movable content. Every Keliver host takes a detach (KNOWN_BUGS U14): there is no host version to check.
      check(knownId) { "Attempted to re-attach unknown widget with ID $childId" }
      removed.delete(childId)

      // Update the object associated with the remove change to indicate it's only a detach.
      changes[child.removeIndex].asDynamic()[1].detach = true
    } else {
      check(!knownId) { "Attempted to add widget with existing ID $childId" }
      widgets.set(childId, child)
    }

    val id = id
    val tag = tag
    val index = index
    changes.push(js("""["add",{"id":id,"tag":tag,"childId":childId,"index":index}]"""))
  }

  override fun appendMove(
    id: Id,
    tag: ChildrenTag,
    fromIndex: Int,
    toIndex: Int,
    count: Int,
  ) {
    val id = id
    val tag = tag
    val fromIndex = fromIndex
    val toIndex = toIndex
    val count = count
    changes.push(js("""["move",{"id":id,"tag":tag,"fromIndex":fromIndex,"toIndex":toIndex,"count":count}]"""))
  }

  override fun appendRemove(
    id: Id,
    tag: ChildrenTag,
    index: Int,
    child: ProtocolWidget,
  ) {
    removed.add(child.id.value)
    child.removeIndex = changes.length

    val id = id
    val tag = tag
    val index = index
    changes.push(js("""["remove",{"id":id,"tag":tag,"index":index,"count":1}]"""))
  }

  override fun emitChanges() {
    if (changes.length > 0) {
      val gone = mutableListOf<ProtocolWidget>()
      removed.forEach { id ->
        val widget = widgets[id]
          ?: throw IllegalStateException("Removed widget not present in map: $id")
        widgets.delete(id)
        widget.depthFirstWalk(childrenRemover)
        gone += widget
      }
      removed.clear()

      sendChanges(changesSinkService, arrayOf(if (gone.isEmpty()) changes else inOrder(gone)))
      changes.clear()
    }
  }

  /** The [changes], those to the children of a widget that is [gone] before the remove that took it away. */
  private fun inOrder(gone: List<ProtocolWidget>): JsArray<Change> {
    val late = mutableListOf<Int>()
    for (index in 0 until changes.length) {
      val type = changes[index].asDynamic()[0]
      if ((type == "remove" || type == "move") && isGone(parentId(index))) late += index
    }
    val order = orderBeforeParentsAreRemoved(changes.length, late, gone, ::parentId) ?: return changes
    val result = JsArray<Change>()
    for (index in order) result.push(changes[index])
    return result
  }

  private fun parentId(index: Int): Int = changes[index].asDynamic()[1].id.unsafeCast<Int>()

  private fun isGone(id: Int) = id != Id.Root.value && !widgets.has(id)

  private val childrenRemover: ProtocolWidget.ChildrenVisitor =
    object : ProtocolWidget.ChildrenVisitor {
      override fun visit(
        parent: ProtocolWidget,
        childrenTag: ChildrenTag,
        children: ProtocolWidgetChildren,
      ) {
        for (childWidget in children.widgets) {
          widgets.delete(childWidget.id.value)
        }
      }
    }
}
