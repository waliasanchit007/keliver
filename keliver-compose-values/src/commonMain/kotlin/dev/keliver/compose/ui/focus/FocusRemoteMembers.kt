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
package dev.keliver.compose.ui.focus

/**
 * MS4-44: the wire numbers of the focus remote objects, shared by the guest's proxies and the host's
 * dispatchers. A `FocusRequester`'s commands are 1 to 5; a `FocusManager`'s are 1 and 2 (another class).
 * `Default` and `Cancel` are the names `FocusRequester.Default` and `FocusRequester.Cancel` go by in a
 * `focusProperties` element.
 */
@Suppress("ktlint:standard:property-naming")
@dev.keliver.compose.wire.KeliverGeneratedApi
public object FocusRemoteMembers {
  public const val RequestFocus: Int = 1
  public const val CaptureFocus: Int = 2
  public const val FreeFocus: Int = 3
  public const val SaveFocusedChild: Int = 4
  public const val RestoreFocusedChild: Int = 5
  public const val ClearFocus: Int = 1
  public const val MoveFocus: Int = 2
  public const val Default: String = "Default"
  public const val Cancel: String = "Cancel"
}
