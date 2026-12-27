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
@file:OptIn(ExperimentalCoroutinesApi::class)

package dev.keliver.treehouse

import app.cash.zipline.Zipline
import java.util.logging.Handler
import java.util.logging.Level
import java.util.logging.LogRecord
import java.util.logging.Logger
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher

/** What reaches the platform's log, on the one platform where a test can read it. Whole guests that print are in GuestLimitsAppTest. */
class GuestLogTest {
  private val logged = mutableListOf<String>()

  /** Held here: java.util.logging keeps only a weak reference. */
  private val logger = Logger.getLogger(Zipline::class.qualifiedName)
  private val handler = object : Handler() {
    override fun publish(record: LogRecord) {
      logged += "${record.message}, ${record.thrown?.message}"
    }

    override fun flush() {
    }

    override fun close() {
    }
  }
  private val zipline = Zipline.create(StandardTestDispatcher())

  @BeforeTest
  fun setUp() {
    logger.level = Level.FINEST
    logger.addHandler(handler)
  }

  @AfterTest
  fun tearDown() {
    logger.removeHandler(handler)
    zipline.close()
  }

  @Test
  fun aHostThatDoesNotOverrideItHasTheGuestsOutputInThePlatformsLog() {
    RealEventPublisher(EventListener()).print("one", Exception("boom"))
    assertEquals(listOf("one, boom"), logged)
  }

  @Test
  fun anOverrideThatDropsItLeavesThePlatformsLogEmpty() {
    val listener = object : EventListener() {
      override fun guestLog(level: String, message: String, throwable: Throwable?) {
      }
    }
    RealEventPublisher(listener).print("one")
    assertEquals(listOf(), logged)
  }

  /** Hosts have a listener that is one object for all loads: the end of one does not silence the next. */
  @Test
  fun aListenerOfSeveralLoadsWritesForEach() {
    val listener = EventListener()
    val first = RealEventPublisher(listener)
    val second = RealEventPublisher(listener)
    first.print("one")
    second.print("two")
    first.ziplineEventListener.ziplineClosed(zipline)
    first.close()
    second.print("three")
    assertEquals(listOf("one, null", "two, null", "three, null"), logged)
  }

  @Test
  fun afterCloseItIsDropped() {
    val publisher = RealEventPublisher(EventListener())
    publisher.close()
    publisher.print("late")
    assertEquals(listOf(), logged)
  }

  @Test
  fun anOverrideThatFailsIsToldOnceAndWithoutWhatWasPrinted() {
    val listener = object : EventListener() {
      override fun guestLog(level: String, message: String, throwable: Throwable?): Unit = error("cannot write $message")
    }
    val publisher = RealEventPublisher(listener)
    repeat(3) { publisher.print("the account number") }
    assertEquals(1, logged.size, logged.toString())
    assertFalse("the account number" in logged.single(), logged.single())
  }

  private fun RealEventPublisher.print(message: String, throwable: Throwable? = null) =
    ziplineEventListener.guestLog(zipline, "info", message, throwable)
}
