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
package dev.keliver.savedenums.compiler

import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import org.jetbrains.kotlin.cli.common.messages.CompilerMessageSeverity
import org.jetbrains.kotlin.cli.common.messages.CompilerMessageSourceLocation
import org.jetbrains.kotlin.cli.common.messages.MessageCollector

class OrWithoutItTest {
  private val reported = mutableListOf<Pair<CompilerMessageSeverity, String>>()

  private val messages = object : MessageCollector {
    override fun clear() = reported.clear()

    override fun hasErrors() = reported.any { it.first.isError }

    override fun report(severity: CompilerMessageSeverity, message: String, location: CompilerMessageSourceLocation?) {
      reported += severity to message
    }
  }

  /** What a compiler with another API throws is an Error, not an Exception. */
  @Test
  fun aFailureIsAWarningThatNamesTheSwitch() {
    orWithoutIt(messages) { throw NoSuchMethodError("irCall") }
    orWithoutIt(messages) { error("an enum that nobody tried") }
    assertEquals(listOf(CompilerMessageSeverity.WARNING, CompilerMessageSeverity.WARNING), reported.map { it.first })
    for ((_, message) in reported) assertContains(message, "keliver.savedEnums=false")
    assertContains(reported[0].second, "NoSuchMethodError: irCall")
  }

  @Test
  fun aStepThatWorksReportsNothing() {
    orWithoutIt(messages) {}
    assertEquals(emptyList(), reported)
  }

  /** The compiler's messages themselves may be what a later compiler has changed. */
  @Test
  fun aBuildThatHasNoMessagesStopsWithTheSwitchsName() {
    val error = assertFailsWith<IllegalStateException> { orNamingTheSwitch { throw NoSuchFieldError("MESSAGE_COLLECTOR_KEY") } }
    assertContains(error.message.orEmpty(), "keliver.savedEnums=false")
    assertContains(error.message.orEmpty(), "NoSuchFieldError: MESSAGE_COLLECTOR_KEY")
  }
}
