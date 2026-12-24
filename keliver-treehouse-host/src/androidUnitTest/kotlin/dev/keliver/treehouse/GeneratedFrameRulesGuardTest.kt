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
@file:OptIn(KeliverFrameFoldApi::class)

package dev.keliver.treehouse

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNotEmpty
import dev.keliver.compose.root.protocol.host.KeliverComposeFrameRules as Generated
import kotlin.test.Test

/**
 * The generated `<Schema>FrameRules` object and [RecordingRules] carry the same lists, by name and by
 * value (review of A1f, L1): a list the generator adds that [RecordingRules] and [productRecordingRules]
 * do not take fails here, with no naming of each list. The object is the root's (the product groups' union).
 */
class GeneratedFrameRulesGuardTest {
  private fun getters(type: Class<*>): Map<String, java.lang.reflect.Method> = type.declaredMethods
    .filter { it.name.startsWith("get") && it.parameterCount == 0 && !java.lang.reflect.Modifier.isStatic(it.modifiers) }
    .associateBy { it.name }

  @Test fun everyGeneratedListIsAParameterOfRecordingRulesWithTheSameValue() {
    val generated = getters(Generated::class.java)
    val recording = getters(RecordingRules::class.java)
    assertThat(generated.keys).isNotEmpty()
    assertThat(recording.keys).isEqualTo(generated.keys)

    val rules = productRecordingRules()
    for ((name, getter) in generated) {
      assertThat(recording.getValue(name).invoke(rules)).isEqualTo(getter.invoke(Generated))
    }
  }
}
