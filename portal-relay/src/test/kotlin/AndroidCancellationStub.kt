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
package android.os

/** Android's, as its SQLite uses it: once cancelled it stays so, the statement that runs ends, and none begins. */
class CancellationSignal {
  @Volatile private var cancelled = false

  @Volatile private var running: (() -> Unit)? = null

  fun cancel() {
    cancelled = true
    running?.invoke()
  }

  /** Runs [statement], which [interrupt] ends. Not Android's: AndroidSqliteStub.kt calls it. */
  internal fun <T> whileRunning(interrupt: () -> Unit, statement: () -> T): T {
    running = interrupt
    try {
      if (cancelled) throw OperationCanceledException()
      return statement()
    } catch (e: java.sql.SQLException) {
      throw if (cancelled) OperationCanceledException() else e
    } finally {
      running = null
    }
  }
}

class OperationCanceledException : RuntimeException("The operation has been canceled.")
