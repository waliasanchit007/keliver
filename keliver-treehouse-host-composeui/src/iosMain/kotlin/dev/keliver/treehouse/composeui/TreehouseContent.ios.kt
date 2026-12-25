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
package dev.keliver.treehouse.composeui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.uikit.LocalUIViewController
import androidx.compose.ui.unit.LayoutDirection
import dev.keliver.ui.OnBackPressedDispatcher
import dev.keliver.ui.Size
import dev.keliver.ui.dp
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import platform.UIKit.UIScreen

// Points are dp.
@OptIn(ExperimentalForeignApi::class)
internal actual fun platformScreenSize(): Size? = UIScreen.mainScreen.bounds.useContents { Size(size.width.dp, size.height.dp) }

/** iOS has no back button: a swipe from the leading edge is the guest's back while the guest has one ([BackGesture]). */
@Composable
internal actual fun platformOnBackPressedDispatcher(): OnBackPressedDispatcher {
  val viewController = LocalUIViewController.current
  val gesture = remember(viewController) { BackGesture.of(viewController) }
  val rightToLeft = LocalLayoutDirection.current == LayoutDirection.Rtl
  SideEffect { gesture.rightToLeft = rightToLeft }
  DisposableEffect(gesture) {
    gesture.attach()
    onDispose { gesture.detach() }
  }
  return gesture.callbacks
}
