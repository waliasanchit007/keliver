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
@file:OptIn(dev.keliver.compose.animation.core.KeliverGuestClockedAnimation::class)

package dev.keliver.compose.core.composeui

import androidx.compose.animation.core.Animatable as NativeAnimatable
import androidx.compose.animation.core.AnimationSpec as NativeAnimationSpec
import androidx.compose.animation.core.LinearEasing as NativeLinearEasing
import androidx.compose.animation.core.snap as nativeSnap
import androidx.compose.animation.core.spring as nativeSpring
import androidx.compose.animation.core.tween as nativeTween
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.text.intl.Locale as NativeLocale
import dev.keliver.RedwoodCodegenApi
import dev.keliver.compose.animation.core.Animatable
import dev.keliver.compose.animation.core.AnimationSpec
import dev.keliver.compose.animation.core.LinearEasing
import dev.keliver.compose.animation.core.snap
import dev.keliver.compose.animation.core.spring
import dev.keliver.compose.animation.core.tween
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.hostMotionDurationScale
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.platform.LocalLayoutDirection
import dev.keliver.compose.ui.platform.LocalLocale
import dev.keliver.compose.ui.platform.LocalLocaleList
import dev.keliver.compose.ui.platform.testTag as guestTestTag
import dev.keliver.compose.ui.text.intl.Locale
import dev.keliver.ui.LayoutDirection
import dev.keliver.ui.UiConfiguration
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/**
 * What a guest reads of the device's settings (docs/COMPOSE_GENERATOR_DESIGN.md §47): the language, the layout direction and the
 * animation scale are the host's, as `UiConfiguration` carries them, and the guest composes again when one changes. A `Locale`'s
 * parts and an `Animatable`'s frames are compared with Compose's own.
 */
@OptIn(ExperimentalTestApi::class, RedwoodCodegenApi::class)
class DeviceSettingsTest {
  private val hosts = mutableListOf<GuestOnHost>()

  @AfterTest fun closeGuests() {
    hosts.forEach { it.close() }
    hosts.clear()
    hostMotionDurationScale = 1f
  }

  private fun ComposeUiTest.settle(host: GuestOnHost) {
    repeat(8) {
      waitForIdle()
      host.pump()
    }
    waitForIdle()
  }

  private fun ComposeUiTest.textOf(tag: String): String =
    onNodeWithTag(tag).fetchSemanticsNode().config[SemanticsProperties.Text].single().text

  @Test fun aGuestReadsTheHostsLanguagesAndDirectionAndFollowsTheirChanges() = runComposeUiTest {
    val flow = MutableStateFlow(UiConfiguration(languageTags = listOf("hi-IN", "en-GB")))
    val host = guestOnHost(uiConfigurations = flow) {
      Column {
        Text(Locale.current.toLanguageTag(), modifier = Modifier.guestTestTag("current"))
        Text(LocalLocale.current.language, modifier = Modifier.guestTestTag("local"))
        Text(LocalLocaleList.current.joinToString { it.toLanguageTag() }, modifier = Modifier.guestTestTag("list"))
        Text("${LocalLayoutDirection.current}", modifier = Modifier.guestTestTag("direction"))
      }
    }.also { hosts += it }
    setContent { host.root.Render(null) }
    settle(host)
    assertEquals(listOf("hi-IN", "hi", "hi-IN, en-GB", "Ltr"), listOf("current", "local", "list", "direction").map { textOf(it) })
    flow.value = UiConfiguration(languageTags = listOf("ar-EG"), layoutDirection = LayoutDirection.Rtl)
    settle(host)
    assertEquals(listOf("ar-EG", "ar", "ar-EG", "Rtl"), listOf("current", "local", "list", "direction").map { textOf(it) })
  }

  /** An app's own `@ReadOnlyComposable` helper reads the three locals, as it reads Compose's: one that is not read-only does not compile here. */
  @Test fun aReadOnlyHelperReadsTheLocals() = runComposeUiTest {
    val host = guestOnHost(uiConfigurations = MutableStateFlow(UiConfiguration(languageTags = listOf("ar-EG", "en-GB"), layoutDirection = LayoutDirection.Rtl))) {
      Column { Text(languagesAndDirection(), modifier = Modifier.guestTestTag("current")) }
    }.also { hosts += it }
    setContent { host.root.Render(null) }
    settle(host)
    assertEquals("ar 2 Rtl", textOf("current"))
  }

  @Composable
  @ReadOnlyComposable
  private fun languagesAndDirection(): String = "${LocalLocale.current.language} ${LocalLocaleList.current.size} ${LocalLayoutDirection.current}"

  /** A host built before the field: the undetermined language, not a wrong one, and never a throw. */
  @Test fun aHostThatSendsNoLanguageReadsUndetermined() = runComposeUiTest {
    val host = guestOnHost(uiConfigurations = MutableStateFlow(UiConfiguration())) {
      Column { Text(LocalLocale.current.toLanguageTag(), modifier = Modifier.guestTestTag("current")) }
    }.also { hosts += it }
    setContent { host.root.Render(null) }
    settle(host)
    assertEquals("und", textOf("current"))
  }

  @Test fun aLocalesPartsAreComposesOwn() {
    for (tag in listOf("en", "en-US", "hi-IN", "zh-Hant-TW", "zh-Hans", "es-419", "sr-Latn-RS", "sr-Cyrl", "de-CH-1996", "sl-rozaj", "en-GB-u-hc-h23", "ar-EG", "fil-PH", "und")) {
      val native = NativeLocale(tag)
      val guest = Locale(tag)
      assertEquals(
        listOf(native.language, native.script, native.region, native.toLanguageTag()),
        listOf(guest.language, guest.script, guest.region, guest.toLanguageTag()),
        tag,
      )
    }
  }

  /** Each frame's value of `animateTo`, at the times a 60 Hz display gives, on a frame clock of its own. */
  private fun frames(scale: MotionDurationScale?, animate: suspend (onValue: (Float) -> Unit) -> Unit): List<Float> {
    val clock = BroadcastFrameClock()
    val scope = CoroutineScope(Dispatchers.Unconfined + clock + (scale ?: kotlin.coroutines.EmptyCoroutineContext))
    val values = mutableListOf<Float>()
    val job = scope.launch(start = CoroutineStart.UNDISPATCHED) { animate { values += it } }
    var now = 1_000_000_000L
    while (job.isActive && values.size < 2_000) {
      clock.sendFrame(now)
      now += 16_666_667L
    }
    scope.cancel()
    return values
  }

  @Test fun anAnimatableRunsAtTheHostsMotionScaleAsComposesDoes() {
    val specs: List<Triple<String, NativeAnimationSpec<Float>, AnimationSpec<Float>>> = listOf(
      Triple("tween", nativeTween(300, easing = NativeLinearEasing), tween(300, easing = LinearEasing)),
      Triple("tween with a delay", nativeTween(300, delayMillis = 100), tween(300, delayMillis = 100)),
      Triple("spring", nativeSpring(), spring()),
      Triple("snap", nativeSnap(), snap()),
    )
    for ((name, nativeSpec, guestSpec) in specs) {
      for (scale in listOf(0f, 0.5f, 1f, 2f, 10f)) {
        val native = frames(object : MotionDurationScale {
          override val scaleFactor = scale
        }) { onValue ->
          val a = NativeAnimatable(0f)
          a.animateTo(100f, nativeSpec) { onValue(value) }
          onValue(a.value)
        }
        hostMotionDurationScale = scale
        val guest = frames(null) { onValue ->
          val a = Animatable(0f)
          a.animateTo(100f, guestSpec) { onValue(value) }
          onValue(a.value)
        }
        // The guest's spring stops when its velocity is small too, Compose's when its estimated duration is over: a few frames at the
        // target (within the threshold) at its end, at every scale. The other specs end on the same frame.
        if (name == "spring") {
          assertTrue(guest.size >= native.size, "$name at $scale: ${guest.size} frames, native ${native.size}")
          guest.drop(native.size).forEach { assertEquals(100f, it, 0.02f, "$name at $scale: after native's end") }
        } else {
          assertEquals(native.size, guest.size, "$name at $scale: the number of frames")
        }
        native.zip(guest).forEachIndexed { i, (n, g) -> assertEquals(n, g, 0.02f, "$name at $scale, frame $i") }
        if (scale == 0f) assertEquals(listOf(100f), guest.distinct(), "$name at 0 is at its target on its first frame")
      }
    }
  }

  /** Through the configuration: with animations off, the guest's first frame of an animation is its last. */
  @Test fun withAnimationsOffAGuestsAnimationIsAtItsEndAtOnce() = runComposeUiTest {
    val flow = MutableStateFlow(UiConfiguration(motionDurationScale = 0.0))
    var values = emptyList<Float>()
    val host = guestOnHost(uiConfigurations = flow) {
      val a = remember { Animatable(0f) }
      LaunchedEffect(Unit) { a.animateTo(1f, tween(400, easing = LinearEasing)) }
      values = values + a.value
      Column { Text("${a.value}", modifier = Modifier.guestTestTag("value")) }
    }.also { hosts += it }
    setContent { host.root.Render(null) }
    repeat(4) { host.pump(it * 16_000_000L) }
    waitForIdle()
    assertEquals("1.0", textOf("value"))
    assertEquals(listOf(0f, 1f), values.distinct(), "no value between the first and the last")
  }
}
