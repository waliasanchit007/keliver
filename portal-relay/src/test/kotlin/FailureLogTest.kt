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
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FailureLogTest {
  @Test
  fun aStackTraceIsPrintedOncePerPathAndMessage() {
    val out = StringBuilder()
    val boom = ClassCastException("Integer cannot be cast to Long")
    assertTrue(logFailureOnce("/failure-log-test/a", boom) { out.append(it) })
    // The same failure again, as a polling loop would produce it, prints nothing.
    assertFalse(logFailureOnce("/failure-log-test/a", ClassCastException("Integer cannot be cast to Long")) { out.append(it) })
    // Another path, or another message, is a new failure.
    assertTrue(logFailureOnce("/failure-log-test/b", boom) { out.append(it) })
    assertTrue(logFailureOnce("/failure-log-test/a", IllegalStateException("other")) { out.append(it) })
    assertEquals(3, "stack trace of the 500".toRegex().findAll(out).count())
    assertTrue("at FailureLogTest" in out, out.toString())
  }
}
