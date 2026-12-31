/*
 * Copyright (C) 2022 Square, Inc.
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
package dev.keliver.treehouse

import app.cash.zipline.Call
import app.cash.zipline.CallResult
import app.cash.zipline.EngineApi
import app.cash.zipline.Zipline
import app.cash.zipline.ZiplineManifest
import app.cash.zipline.ZiplineService
import dev.keliver.protocol.ChildrenTag
import dev.keliver.protocol.EventTag
import dev.keliver.protocol.Id
import dev.keliver.protocol.ModifierTag
import dev.keliver.protocol.PropertyTag
import dev.keliver.protocol.WidgetTag
import dev.keliver.protocol.host.ProtocolMismatchHandler
import kotlin.concurrent.Volatile

/**
 * How much memory QuickJS has allocated when it first looks for garbage. (Objects that nothing refers to are freed at once, by their
 * reference counts: a collection only finds cycles.) QuickJS's own value is 256 KiB, and after each collection it waits until the heap
 * has grown by half: an app start, which only adds code and first objects, went over its whole heap some nine times and found next to
 * nothing. A sample guest that shows its first screen has about 10 MiB in use; 32 leaves room for a larger app. After the first
 * collection QuickJS's own rule applies.
 */
internal const val FIRST_GC_BYTES: Long = 32L * 1024 * 1024

/**
 * The platform's log as Zipline writes it: the base function of its listener, which needs a [Zipline] and does not use it. Kept apart from
 * the publisher, and [zipline] only while it is open, because a host's listener may live as long as the process and holds this.
 */
internal class PlatformLog : app.cash.zipline.EventListener() {
  @Volatile
  var zipline: Zipline? = null

  fun write(level: String, message: String, throwable: Throwable?) {
    guestLog(zipline ?: return, level, message, throwable)
  }
}

@OptIn(KeliverSchemaMismatchApi::class, KeliverGuestStateApi::class)
internal class RealEventPublisher(
  listener: EventListener,
  private val onZiplineClosed: (Zipline) -> Unit = {},
  private val guard: GuestGuard = GuestGuard(GuestLimits(), GuestTurns()),
  private val scopeFailures: ScopeFailures? = null,
) : EventPublisher {
  /**
   * Non-null until this publisher is closed. Volatile: a late call end or uncaught exception can
   * read it off the Zipline dispatcher, where it is cleared.
   */
  @Volatile
  private var listener: EventListener? = listener

  /** Set on the Zipline dispatcher when the code has loaded; read on the UI dispatcher when a content starts it. */
  @Volatile
  override var guestBundle: GuestBundle? = null
    private set

  /** What [EventListener.codeLoadStart] returned for this load, until [onCreateFailed] or [close]. Zipline dispatcher. */
  private var loadStartValue: Any? = null

  /** The code loaded, and the app's own [TreehouseApp.Spec.create] then failed with [exception]: the load failed. */
  fun onCreateFailed(exception: Exception) {
    listener?.codeLoadFailed(guard.failureToTell(exception) as? Exception ?: exception, loadStartValue)
    loadStartValue = null
  }

  override val ziplineEventListener: app.cash.zipline.EventListener = ZiplineEventListener()

  inner class ZiplineEventListener : app.cash.zipline.EventListener() {
    val eventPublisher = this@RealEventPublisher

    override fun applicationLoadStart(
      applicationName: String,
      manifestUrl: String?,
    ): Any? {
      return listener!!.codeLoadStart().also { loadStartValue = it }
    }

    @OptIn(EngineApi::class)
    override fun ziplineCreated(
      zipline: Zipline,
    ) {
      scopeFailures?.ziplineCreated(guard)
      guard.limit(zipline.quickJs)
      engineStackBytes()?.let { zipline.quickJs.maxStackSize = it }
      listener!!.ziplineCreated(zipline)
    }

    override fun applicationLoadSuccess(
      applicationName: String,
      manifestUrl: String?,
      manifest: ZiplineManifest,
      zipline: Zipline,
      startValue: Any?,
    ) {
      guestBundle = manifest.guestBundle()
      listener!!.codeLoadSuccess(manifest, zipline, startValue)
    }

    override fun applicationLoadSkipped(
      applicationName: String,
      manifestUrl: String,
      startValue: Any?,
    ) {
      listener!!.codeLoadSkipped(startValue)
    }

    override fun applicationLoadSkippedNotFresh(
      applicationName: String,
      manifestUrl: String?,
      startValue: Any?,
    ) {
      listener!!.codeLoadSkippedNotFresh(startValue)
    }

    override fun applicationLoadFailed(
      applicationName: String,
      manifestUrl: String?,
      exception: Exception,
      startValue: Any?,
    ) {
      listener!!.codeLoadFailed(guard.failureToTell(exception) as? Exception ?: exception, startValue)
    }

    override fun bindService(
      zipline: Zipline,
      name: String,
      service: ZiplineService,
    ) {
      listener!!.bindService(name, service)
    }

    override fun callStart(
      zipline: Zipline,
      call: Call,
    ): Any? {
      // A suspending call can start or end after close(), as serviceLeaked() can: dropped.
      return listener?.callStart(call)
    }

    override fun callEnd(zipline: Zipline, call: Call, result: CallResult, startValue: Any?) {
      listener?.callEnd(call, result, startValue)
    }

    override fun downloadStart(applicationName: String, url: String): Any? {
      return listener!!.downloadStart(url)
    }

    override fun downloadEnd(applicationName: String, url: String, startValue: Any?) {
      listener!!.downloadSuccess(url, startValue)
    }

    override fun downloadFailed(
      applicationName: String,
      url: String,
      exception: Exception,
      startValue: Any?,
    ) {
      listener!!.downloadFailed(url, exception, startValue)
    }

    override fun manifestVerified(
      applicationName: String,
      manifestUrl: String?,
      manifest: ZiplineManifest,
      verifiedKey: String,
    ) {
      listener!!.manifestVerified(manifest, verifiedKey)
    }

    override fun manifestReady(
      applicationName: String,
      manifestUrl: String?,
      manifest: ZiplineManifest,
    ) {
      listener!!.manifestReady(manifest)
    }

    override fun moduleLoadStart(zipline: Zipline, moduleId: String): Any? {
      return listener!!.moduleLoadStart(moduleId)
    }

    override fun moduleLoadEnd(zipline: Zipline, moduleId: String, startValue: Any?) {
      listener!!.moduleLoadEnd(moduleId, startValue)
    }

    override fun initializerStart(zipline: Zipline, applicationName: String): Any? {
      return listener!!.initializerStart(applicationName)
    }

    override fun initializerEnd(zipline: Zipline, applicationName: String, startValue: Any?) {
      listener!!.initializerEnd(applicationName, startValue)
    }

    override fun mainFunctionStart(zipline: Zipline, applicationName: String): Any? {
      return listener!!.mainFunctionStart(applicationName)
    }

    override fun mainFunctionEnd(zipline: Zipline, applicationName: String, startValue: Any?) {
      listener!!.mainFunctionEnd(applicationName, startValue)
    }

    override fun manifestParseFailed(applicationName: String, url: String?, exception: Exception) {
      listener!!.manifestParseFailed(exception)
    }

    override fun takeService(zipline: Zipline, name: String, service: ZiplineService) {
      listener!!.takeService(name, service)
    }

    override fun serviceLeaked(zipline: Zipline, name: String) {
      // Drop serviceLeaked() calls made after close(). This can happen in practice.
      listener?.serviceLeaked(name)
    }

    override fun guestLog(zipline: Zipline, level: String, message: String, throwable: Throwable?) {
      // After close() nobody can say whether this host wants the guest's output in the platform's log: dropped.
      val listener = listener ?: return
      platformLog.zipline = zipline
      listener.platformLog = platformLog
      try {
        listener.guestLog(level, message, throwable)
      } catch (e: Exception) {
        // Zipline would give it to the guest, whose print never fails otherwise.
        if (guestLogFailed) return
        guestLogFailed = true
        platformLog.write("error", "EventListener.guestLog failed with ${e::class.simpleName}: what the guest printed is lost", null)
      }
    }

    override fun ziplineClosed(zipline: Zipline) {
      onZiplineClosed(zipline)
      platformLog.zipline = null
      listener!!.codeUnloaded()
    }
  }

  private val platformLog = PlatformLog()

  /** Told once: a guest may print in every frame. */
  private var guestLogFailed = false

  override val widgetProtocolMismatchHandler = RealProtocolMismatchHandler()

  /** MS4-04: this code session's mismatches, each passed to [EventListener.schemaMismatch] once. */
  private val mismatches = SchemaMismatches()

  private fun EventListener.firstTime(mismatch: SchemaMismatch) {
    if (mismatches.add(mismatch)) schemaMismatch(mismatch)
  }

  inner class RealProtocolMismatchHandler : ProtocolMismatchHandler {
    override fun onUnknownWidget(tag: WidgetTag) {
      val listener = listener!!
      listener.unknownWidget(tag)
      listener.firstTime(SchemaMismatch.Widget(tag))
    }

    override fun onUnknownModifier(tag: ModifierTag) {
      val listener = listener!!
      listener.unknownModifier(tag)
      listener.firstTime(SchemaMismatch.Modifier(tag))
    }

    override fun onUnknownChildren(widgetTag: WidgetTag, tag: ChildrenTag) {
      val listener = listener!!
      listener.unknownChildren(widgetTag, tag)
      listener.firstTime(SchemaMismatch.Children(widgetTag, tag))
    }

    override fun onUnknownProperty(widgetTag: WidgetTag, tag: PropertyTag) {
      val listener = listener!!
      listener.unknownProperty(widgetTag, tag)
      listener.firstTime(SchemaMismatch.Property(widgetTag, tag))
    }
  }

  override fun onUnknownEvent(widgetTag: WidgetTag, tag: EventTag) {
    val listener = listener!!
    listener.unknownEvent(widgetTag, tag)
    listener.firstTime(SchemaMismatch.Event(widgetTag, tag))
  }

  override fun onUnknownEventNode(id: Id, tag: EventTag) {
    listener!!.unknownEventNode(id, tag)
  }

  override fun onUncaughtException(exception: Throwable) {
    // After close() the listener has been told codeUnloaded(): nothing more is told.
    listener?.uncaughtException(exception)
  }

  override fun failureToTell(exception: Throwable): Throwable? = guard.failureToTell(exception)

  override fun onSessionStart(tell: (Throwable) -> Unit) = guard.start(tell)

  // After close() there is nobody to tell.
  override fun guestStateNotRestored(reason: String) {
    listener?.guestStateNotRestored(reason)
  }

  override fun guestStateNotSaved(reason: String) {
    listener?.guestStateNotSaved(reason)
  }

  override fun close() {
    platformLog.zipline = null
    loadStartValue = null
    listener = null
  }
}
