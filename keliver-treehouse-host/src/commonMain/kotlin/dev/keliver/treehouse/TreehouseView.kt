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
package dev.keliver.treehouse

import dev.keliver.widget.RedwoodView
import dev.keliver.widget.WidgetSystem
import kotlin.native.ObjCName

@ObjCName("TreehouseView", exact = true)
public interface TreehouseView<W : Any> : RedwoodView<W> {
  public val widgetSystem: WidgetSystem<W>
  public val dynamicContentWidgetFactory: DynamicContentWidgetFactory<W>
  public val readyForContent: Boolean
  public var readyForContentChangeListener: ReadyForContentChangeListener<W>?
  public var saveCallback: SaveCallback?
  public val stateSnapshotId: StateSnapshot.Id

  /**
   * NF5's cached first frame listens to this content through it (see [FrameTap]); null (the default)
   * when nothing records or hands off.
   */
  @KeliverFrameFoldApi
  public val frameTap: FrameTap? get() = null

  /**
   * Keeps this view's guest's saved state in the platform's own (`TreehouseContent` does); null (the default) keeps it by
   * [stateSnapshotId] in the app's [StateStore].
   */
  @KeliverGuestStateApi
  public val guestState: GuestStateKeeper? get() = null

  @ObjCName("TreehouseViewReadyForContentChangeListener", exact = true)
  public fun interface ReadyForContentChangeListener<W : Any> {
    /** Called when [TreehouseView.readyForContent] has changed. */
    public fun onReadyForContentChanged(view: TreehouseView<W>)
  }

  @ObjCName("TreehouseViewSaveCallback", exact = true)
  public interface SaveCallback {
    /** Called on the UI dispatcher to save the state for the current content. */
    public fun performSave(id: String)
  }
}
