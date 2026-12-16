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
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock

/**
 * One Gradle build at a time in the app's project: the preview rebuild (PreviewDistributionRunner)
 * and POST /publish (Relay.kt) both run `./gradlew` there, and two builds in one project fight over
 * its build directory and its lock files. A publish during a debounce rebuild waits for it; a preview
 * build that waits for a publish gives up when a newer edit cancels it.
 */
object GradleBuildLock {
  private val lock = ReentrantLock()

  /** Runs [block] holding the lock; blocks until it is free. */
  fun <T> withLock(onWait: () -> Unit = {}, block: () -> T): T {
    if (!lock.tryLock()) {
      onWait()
      lock.lock()
    }
    try {
      return block()
    } finally {
      lock.unlock()
    }
  }

  /**
   * Runs [block] holding the lock, polling every [pollMs] while it waits; null, without running [block],
   * when [cancelled] turns true first.
   */
  fun <T : Any> withLockUnlessCancelled(cancelled: () -> Boolean, pollMs: Long = 100, block: () -> T): T? {
    while (!lock.tryLock(pollMs, TimeUnit.MILLISECONDS)) {
      if (cancelled()) return null
    }
    try {
      if (cancelled()) return null
      return block()
    } finally {
      lock.unlock()
    }
  }
}
