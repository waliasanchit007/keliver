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
package dev.keliver.compose.generator

import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** MS4-09: what the emitter writes for each kind of slot and event, on synthetic declarations. */
class SlotEmitTest {
  /**
   * `generate()` sets the global [TypeMap.perFrameEnabled] from its config (core's is true) and never resets it, so a test
   * that ran it before this class left the flag on and `aPerFrameLambdaIsBoundOnlyInAGroupThatOptsIn`'s first assert failed
   * (a test-order flake in one JVM): every test here starts from the flag's default.
   */
  @BeforeTest fun perFrameStartsOff() {
    TypeMap.perFrameEnabled = false
  }

  private val unit = TypeRef("kotlin.Unit")
  private val config = Config("g", "dev.example.schema", "S", emptyList(), emptyList(), emptyList(), emptyMap(), emptyList(), emptyList())

  private fun fn(vararg params: TypeRef, composable: Boolean = true, nullable: Boolean = false, receiver: TypeRef? = null, ret: TypeRef = unit) =
    TypeRef("kotlin.Function${params.size}", nullable, params.toList() + ret, composable, receiver)

  private fun param(name: String, type: TypeRef) = ParamInfo(name, type, hasDefault = type.nullable, defaultText = if (type.nullable) "null" else null)

  private fun widget(vararg params: ParamInfo) =
    DeclInfo("dev.example.Probe(${params.joinToString(",") { it.name }})", "dev.example", "Probe", null, null, params.toList(), unit, false).also { it.isComposable = true }

  private fun emit(vararg params: ParamInfo, lock: Lock = Lock("g")): Triple<String, String, String> {
    val plans = plan(config, listOf(widget(*params)), LockBuilder(lock))
    assertTrue(plans.single() is Plan.Generated, "generated: " + (plans.single() as? Plan.ErrorStub)?.message)
    val e = Emitter(config, plans)
    return Triple(e.schema().second, e.guest().values.joinToString("\n"), e.host().second)
  }

  @Test fun anOptionalSlotTravelsWithItsPresentFlag() {
    val (schema, guest, host) = emit(param("leading", fn(nullable = true)))
    assertTrue("@Children(1) val leading: () -> Unit," in schema, schema)
    assertTrue("val leadingPresent: kotlin.Boolean," in schema, schema)
    assertTrue("leading = { leading?.let { f -> f() } }," in guest, guest)
    assertTrue("leadingPresent = leading != null," in guest, guest)
    assertTrue("leading = if (p_leadingPresent == true) ({ this@ComposeUiGenProbe1.leading.Render(null) }) else null," in host, host)
  }

  @Test fun anOptionalSlotKeepsItsScope() {
    val scope = TypeRef("androidx.compose.foundation.layout.RowScope")
    val (schema, guest, host) = emit(param("actions", fn(nullable = true, receiver = scope)))
    assertTrue("val actions: GenRowScope.() -> Unit," in schema, schema)
    assertTrue("actions?.let { f -> f(RowScopeInstance) }" in guest, guest)
    assertTrue("if (p_actionsPresent == true) ({ this@ComposeUiGenProbe1.actions.Render(this) }) else null" in host, host)
  }

  @Test fun aRequiredSlotIsUnchanged() {
    val (schema, guest, host) = emit(param("content", fn()))
    assertFalse("Present" in schema, schema)
    assertTrue("content = { content() }," in guest, guest)
    assertTrue("content = { this@ComposeUiGenProbe1.content.Render(null) }," in host, host)
  }

  @Test fun aPaddingSlotCrossesAsAHostResolvedHandle() {
    val (schema, guest, host) = emit(param("content", fn(TypeRef(PADDING_VALUES))))
    assertTrue("@Children(1) val content: () -> Unit," in schema, schema)
    assertTrue("val contentPadding: kotlin.Int," in schema, schema)
    assertTrue("val contentValues = androidx.compose.runtime.remember { dev.keliver.compose.foundation.layout.HostPaddingValues(dev.keliver.compose.foundation.layout.HostPaddingValues.newHandle()) }" in guest, guest)
    assertTrue("androidx.compose.runtime.SideEffect { contentValues.settle() }" in guest, guest)
    assertTrue("content = { content(contentValues) }," in guest, guest)
    assertTrue("contentPadding = contentValues.handle," in guest, guest)
    // M2: the host's report back, asked for only when the guest reads a value.
    assertTrue("val contentPaddingReport: ((kotlin.Float, kotlin.Float, kotlin.Float, kotlin.Float) -> Unit)?," in schema, schema)
    assertTrue("contentPaddingReport = contentValues.reporter()," in guest, guest)
    assertTrue("ReportHostPadding(padding, p_contentPaddingReport != null)" in host, host)
    assertTrue("ProvideHostPadding(p_contentPadding, padding) { this@ComposeUiGenProbe1.content.Render(null) } }" in host, host)
  }

  @Test fun aMeasuredScopeReportsItsConstraintsOnce() {
    val (schema, guest, host) = emit(param("content", fn(receiver = TypeRef(BOX_WITH_CONSTRAINTS_SCOPE))))
    // On the wire it is a Box's content; the measurements come back as an event.
    assertTrue("@Children(1) val content: GenBoxScope.() -> Unit," in schema, schema)
    assertTrue("val contentConstraints: ((kotlin.Float, kotlin.Float, kotlin.Float, kotlin.Float) -> Unit)?," in schema, schema)
    assertTrue("val m = contentMeasurement.value; if (m != null) { content(BoxWithConstraintsScopeInstance(m[0], m[1], m[2], m[3])) }" in guest, guest)
    assertTrue("ReportConstraints(this) { a, b, c, d -> p_contentConstraints?.invoke(a, b, c, d) }" in host, host)
  }

  @Test fun aSlotThatPlacesAComposableGetsAPlaceholder() {
    val (_, guest, host) = emit(param("decorationBox", fn(fn(), nullable = false)))
    assertTrue("decorationBox { dev.keliver.compose.extras.SlotPlaceholder(\"decorationBox\") }" in guest, guest)
    assertTrue("{ inner -> ProvideSlotPlaceholder(\"decorationBox\", inner) {" in host, host)
  }

  @Test fun anEventCarriesAHostValueThroughItsReverseDecoder() {
    val (schema, guest, host) = emit(param("onSized", fn(TypeRef("androidx.compose.ui.unit.IntSize"), composable = false)))
    assertTrue("val onSized: ((dev.keliver.compose.ui.unit.IntSize) -> Unit)?," in schema, schema)
    assertTrue("onSized = onSized," in guest, guest)
    assertTrue("(p_onSized as ((dev.keliver.compose.ui.unit.IntSize) -> Unit)?)?.let { send -> { a: androidx.compose.ui.unit.IntSize -> send(a.toGuest()) } } ?: { _ -> }" in host, host)
  }

  @Test fun anEventWithAValueThatHasNoDecoderIsAnErrorWithItsKind() {
    val plans = plan(config, listOf(widget(param("onLayout", fn(TypeRef("androidx.compose.ui.text.TextLayoutResult"), composable = false)))), LockBuilder(Lock("g")))
    val stub = plans.single() as Plan.ErrorStub
    assertTrue("K11" in stub.message && "no decoder" in stub.message, stub.message)
  }

  @Test fun aNullableSlotOnAnExistingEntryIsAnAppend() {
    // The first generation did not send `leading` (it was dropped); now it does: its flag and the slot are appended.
    val old = LockBuilder(Lock("g")).apply { widget(widget(param("leading", fn(nullable = true))), wire = emptyList()) }.build()
    val plans = plan(config, listOf(widget(param("leading", fn(nullable = true)))), LockBuilder(old))
    val entry = (plans.single() as Plan.Generated).entry
    assertEquals(setOf("leading", "leading.present"), entry.wire!!.keys)
    val now = LockBuilder(old).apply { widget(widget(param("leading", fn(nullable = true))), listOf("leading"), listOf("leading.present")) }.build()
    assertEquals(emptyList(), checkAppendOnly(old, now))
    assertEquals(old.level + 1, now.level)
  }

  /**
   * MS4-51b (design §37): in a group with `perFrameBindings`, a K12 value lambda the binding serves is a value whose wire
   * type is the probed form: the guest stub probes it, the host renderer evaluates it. Without the flag (every other
   * group) it stays MS4-09's error stub; a K12 type the binding does not serve stays one either way.
   */
  @Test fun aPerFrameLambdaIsBoundOnlyInAGroupThatOptsIn() {
    val progress = param("progress", fn(composable = false, ret = TypeRef("kotlin.Float")))
    val dpLambda = param("p", fn(composable = false, ret = TypeRef("androidx.compose.ui.unit.Dp")))
    assertTrue(plan(config, listOf(widget(progress)), LockBuilder(Lock("g"))).single() is Plan.ErrorStub, "off by default")
    TypeMap.perFrameEnabled = true
    try {
      val (schema, guest, host) = emit(progress)
      assertTrue("val progress: dev.keliver.compose.wire.PerFrameForm," in schema, schema)
      // The widget stub passes its host's build, so a refusal throws in a debug host whatever the lambda reads (verify of #422).
      assertTrue(
        // And its place, which lets a release build's first frame go before the probe (design §37.6).
        "dev.keliver.compose.perframe.perFrameFloat(\"Probe(progress = { … })\", progress, dev.keliver.compose.perframe.perFrameDebugHost(), " +
          "dev.keliver.compose.perframe.rememberPerFrameTurn(dev.keliver.compose.perframe.perFrameDebugHost()))" in guest,
        guest,
      )
      assertTrue("val progress = rememberHostPerFrameFloat(p_progress as dev.keliver.compose.wire.PerFrameForm?)" in host, host)
      val unbound = plan(config, listOf(widget(dpLambda)), LockBuilder(Lock("g"))).single()
      assertTrue(unbound is Plan.ErrorStub && "K12" in unbound.message, "a () -> Dp is not bound in this slice")
    } finally {
      TypeMap.perFrameEnabled = false
    }
  }

  @Test fun everyKindOfFunctionThatIsNotBuiltFailsWithItsOwnMessage() {
    fun message(type: TypeRef, name: String = "p") = slotMessage(name, type).orEmpty()
    val k12 = message(fn(composable = false, ret = TypeRef("kotlin.Float")), "progress")
    assertTrue("K12" in k12 && "progress = 0.4f" in k12 && "animateFloatAsState" in k12, k12)
    // K10: the recorded modifier of the same family.
    fun recorded(scope: String) = message(fn(composable = false, receiver = TypeRef(scope)))
    assertTrue("Modifier.drawBehind" in recorded("androidx.compose.ui.graphics.drawscope.DrawScope"))
    assertTrue("Modifier.semantics" in recorded("androidx.compose.ui.semantics.SemanticsPropertyReceiver"))
    assertTrue("Modifier.graphicsLayer" in recorded("androidx.compose.ui.graphics.GraphicsLayerScope"))
    val k7 = message(fn(TypeRef("androidx.compose.material3.SliderState")), "thumb")
    assertTrue("K7" in k7 && "cannot choose a composable" in k7, k7)
    // K12's alternative is in the parameter's own type (review of #351, H2): not a Float for an offset.
    val offset = message(fn(composable = false, receiver = TypeRef("androidx.compose.ui.unit.Density"), ret = TypeRef("androidx.compose.ui.unit.IntOffset")), "offset")
    assertTrue("K12" in offset && "Modifier.offset(x = 8.dp" in offset && "0.4f" !in offset, offset)
    assertTrue("animateDpAsState" in message(fn(composable = false, ret = TypeRef("androidx.compose.ui.unit.Dp")), "p"))
    assertTrue("animateColorAsState" in message(fn(composable = false, ret = TypeRef("androidx.compose.ui.graphics.Color")), "p"))
    assertTrue("K13" in message(fn(TypeRef("T0"), composable = false, ret = TypeRef("kotlin.Boolean"))))
    assertTrue("K14" in message(fn(TypeRef("androidx.compose.ui.input.pointer.PointerEvent"), composable = false)))
    assertTrue("K5" in message(fn(TypeRef("T0"))))
    assertEquals("", message(fn()), "a kind the generator builds has no error")
  }
}
