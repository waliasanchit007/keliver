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
package dev.keliver.compose.core.composeui

import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import dev.keliver.Modifier as KeliverModifier

/**
 * A hook for tools that draw a guest's widgets on a host of their own, Keliver's editor first: an app's host never
 * provides one. Its shape may change in any release: the marker is a non-public marker of the API check
 * (`nonPublicMarkers`), so the hook is outside the compatibility guarantee, as `KeliverFrameMarksApi` is.
 */
@RequiresOptIn("A hook for tools that draw a guest's widgets (Keliver's editor); it may change in any release.")
@Retention(AnnotationRetention.BINARY)
@Target(AnnotationTarget.CLASS, AnnotationTarget.FUNCTION, AnnotationTarget.PROPERTY)
public annotation class KeliverWidgetDecoratorApi

/**
 * MS4-30 slice 2 (docs/ED0_SPIKE.md §4): decorates each widget a [ScopedChildren] draws. [decorate] is given the widget's guest
 * modifier (the elements the guest sent, decoded: a `testTag` arrives as core's `ExtraSemantics`) and answers a Compose
 * modifier the host puts in FRONT of the widget's own (so it sees the widget's outer bounds, padding included), or null
 * to leave the widget as it is. The editor answers a bounds reporter for a widget whose guest tag names a document node,
 * which is how a click on the canvas selects that node.
 *
 * Called each time the widget is composed: keep it cheap, and answer an equal modifier for an unchanged widget (a data
 * class element), so Compose keeps its node.
 */
@KeliverWidgetDecoratorApi
public fun interface WidgetDecorator {
  public fun decorate(modifier: KeliverModifier): Modifier?
}

/**
 * The [WidgetDecorator] the [ScopedChildren] below apply; null (the default, and every app's host) applies nothing. A
 * retained navigation entry (`ExtraRetained`) draws its own children and is not decorated.
 */
@KeliverWidgetDecoratorApi
public val LocalWidgetDecorator: ProvidableCompositionLocal<WidgetDecorator?> = staticCompositionLocalOf { null }
