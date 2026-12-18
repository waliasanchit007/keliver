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
package dev.keliver.portal.ingest

import dev.keliver.portal.ingest.ComposeFixtures.raws
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The agent guide's worked screen (docs/AGENT_GUIDE.md) is the Bindings form, so the editor reads it with 0 RawCode
 * (D14's bar; the guide's earlier `onEvent(Event)` lambda was RawCode to ingest). The text is the compiled region of
 * AgentGuideScreenTest, the same text the guide embeds.
 */
class AgentGuideIngestTest {
  @Test fun theWorkedScreenIngestsWithNoRawCode() {
    val file = File(System.getProperty("dev.keliver.portal.agentGuideScreen"))
    val region = file.readText().substringAfter("// region keliver-agent-guide-screen\n").substringBefore("// endregion")
    // The Presenter is hand-owned logic (keliver-init puts it in logic/); the portal ingests the Screen, as in
    // the scaffolded app, so the Presenter's chunk is left out and the Screen is read next to its Bindings.
    val withoutPresenter = region.substringBefore("/** The Presenter owns") + region.substring(region.indexOf("/** The Screen only draws"))
    val source = "package app.screens\n\n" + withoutPresenter
    val rec = assertNotNull(Recognizer.recognize("app/screens/TapScreen.kt", source), "no screen recognized")
    assertEquals(emptyList(), rec.rawReasons)
    assertEquals(0, raws(rec.root).size)
    // Not vacuous: the TextField (a bound reference) and the Button (a call on the bindings) were read as widgets.
    val types = ComposeFixtures.widgets(rec.root).map { it.type.substringAfterLast('.').substringBefore('#') }
    assertTrue("TextField" in types && "Button" in types, types.toString())
  }
}
