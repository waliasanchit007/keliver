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
package dev.keliver.bridge.fixture

import kotlin.coroutines.CoroutineContext
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.convert
import kotlinx.cinterop.toKString
import kotlinx.coroutines.CloseableCoroutineDispatcher
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ClosedReceiveChannelException
import kotlinx.coroutines.runBlocking
import okio.Path
import okio.Path.Companion.toPath
import platform.Foundation.NSThread
import platform.posix.getenv
import platform.posix.pthread_self

/**
 * The simulator runs the test binary as a host process, so it reads the guest from the module's
 * build directory. The test task passes it as `SIMCTL_CHILD_KELIVER_FIXTURE_GUEST_DIR`, which
 * simctl hands to the child without the prefix.
 */
@OptIn(ExperimentalForeignApi::class)
internal actual fun fixtureGuestDir(): Path =
  checkNotNull(getenv("KELIVER_FIXTURE_GUEST_DIR")?.toKString()) { "run through Gradle's iosSimulatorArm64Test" }.toPath()

@OptIn(ExperimentalForeignApi::class)
internal actual fun currentThreadId(): Any = pthread_self().toString()

/**
 * Apple's background threads default to a 512 KiB stack, too small for QuickJS (a bus error): an
 * NSThread with 8 MiB, as keliver-treehouse-host's IosTreehouseDispatchers does.
 */
internal actual fun ziplineDispatcher(): CloseableCoroutineDispatcher = NSThreadDispatcher(8 * 1024 * 1024)

private class NSThreadDispatcher(stackSize: Int) : CloseableCoroutineDispatcher() {
  private val channel = Channel<Runnable>(capacity = Channel.UNLIMITED)

  init {
    NSThread {
      runBlocking {
        while (true) {
          val runnable = try {
            channel.receive()
          } catch (e: ClosedReceiveChannelException) {
            break
          }
          runnable.run()
        }
      }
    }.apply {
      name = "zipline"
      this.stackSize = stackSize.convert()
    }.start()
  }

  override fun dispatch(context: CoroutineContext, block: Runnable) {
    channel.trySend(block)
  }

  override fun close() {
    channel.close()
  }
}
