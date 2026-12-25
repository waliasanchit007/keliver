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
package dev.keliver.protocol.guest

import dev.keliver.RedwoodCodegenApi
import dev.keliver.protocol.ChildrenTag
import dev.keliver.protocol.Id
import dev.keliver.widget.Widget

/** @suppress For generated code use only. */
@RedwoodCodegenApi
public class ProtocolWidgetChildren(
  private val id: Id,
  private val tag: ChildrenTag,
  private val guestAdapter: GuestProtocolAdapter,
) : Widget.Children<Unit> {
  private val _widgets = mutableListOf<ProtocolWidget>()
  override val widgets: List<ProtocolWidget> get() = _widgets

  override fun insert(index: Int, widget: Widget<Unit>) {
    widget as ProtocolWidget
    _widgets.add(index, widget)
    guestAdapter.appendAdd(id, tag, index, widget)
  }

  override fun remove(index: Int, count: Int) {
    // The host applies these one by one, each at [index], so they take the widgets in order: the first change is the first widget's. It
    // matters when one of them moves (`movableContentOf`): its change is the one that becomes a detach.
    for (i in index until index + count) {
      guestAdapter.appendRemove(id, tag, index, widgets[i])
    }
    _widgets.remove(index, count)
  }

  override fun move(fromIndex: Int, toIndex: Int, count: Int) {
    _widgets.move(fromIndex, toIndex, count)
    guestAdapter.appendMove(id, tag, fromIndex, toIndex, count)
  }

  override fun onModifierUpdated(index: Int, widget: Widget<Unit>) {
  }

  public fun depthFirstWalk(
    parent: ProtocolWidget,
    visitor: ProtocolWidget.ChildrenVisitor,
  ) {
    for (widget in widgets) {
      widget.depthFirstWalk(visitor)
    }
    visitor.visit(parent, tag, this)
  }

  override fun detach() {
  }
}
