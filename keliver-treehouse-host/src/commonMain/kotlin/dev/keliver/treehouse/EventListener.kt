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
import app.cash.zipline.Zipline
import app.cash.zipline.ZiplineManifest
import app.cash.zipline.ZiplineService
import dev.keliver.protocol.ChildrenTag
import dev.keliver.protocol.EventTag
import dev.keliver.protocol.Id
import dev.keliver.protocol.ModifierTag
import dev.keliver.protocol.PropertyTag
import dev.keliver.protocol.WidgetTag
import kotlin.concurrent.Volatile
import kotlin.native.ObjCName

@ObjCName("EventListener", exact = true)
public open class EventListener {
  /**
   * Invoked for each attempt at loading code. This will be followed by a [codeLoadSuccess],
   * [codeLoadFailed], or [codeLoadSkipped] if the code is unchanged.
   *
   * @return any object. This value will be passed back to one of the above functions. The base
   *     function always returns null.
   */
  public open fun codeLoadStart(): Any? = null

  /**
   * Invoked when a Zipline is created, after [codeLoadStart] and before any application code is
   * loaded.
   *
   * Treehouse has then put off the engine's first garbage collection until it has allocated 32 MiB
   * (QuickJS's own value is 256 KiB), so that an app start does not stop to collect. To choose another
   * value, set `zipline.quickJs.gcThreshold` here. The engine's `memoryLimit` is [TreehouseApp.Spec.guestMemoryLimitBytes],
   * and the threshold is at most half of it. An app that sets a `memoryLimit` here also sets a threshold below it: QuickJS
   * does not collect because memory runs out, it fails. The engine's `interruptHandler` is Treehouse's, for
   * [TreehouseApp.Spec.guestTurnLimitMillis]: one set here takes its place, and that limit is off.
   */
  public open fun ziplineCreated(
    zipline: Zipline,
  ) {
  }

  /**
   * Invoked when code is successfully downloaded and initialized.
   *
   * @param startValue the value returned by [codeLoadStart] for the start of this call. This
   *   is null unless [codeLoadStart] is overridden to return something else.
   */
  public open fun codeLoadSuccess(
    manifest: ZiplineManifest,
    zipline: Zipline,
    startValue: Any?,
  ) {
  }

  /**
   * Invoked when a code load is skipped because the code hasn't changed.
   *
   * @param startValue the value returned by [codeLoadStart] for the start of this call. This
   *   is null unless [codeLoadStart] is overridden to return something else.
   */
  public open fun codeLoadSkipped(
    startValue: Any?,
  ) {
  }

  /**
   * Invoked when a code load is skipped because the cached code isn't up-to-date.
   *
   * @param startValue the value returned by [codeLoadStart] for the start of this call. This
   *   is null unless [codeLoadStart] is overridden to return something else.
   */
  public open fun codeLoadSkippedNotFresh(
    startValue: Any?,
  ) {
  }

  /**
   * Invoked when a code load fails. Not always the load's end: a stored copy that cannot be used is
   * told here too, before [manifestReady], and the load goes on to the network. An exception from the
   * app's own [TreehouseApp.Spec.create] is told here after [codeLoadSuccess]: the code loaded, but does not run.
   *
   * @param startValue the value returned by [codeLoadStart] for the start of this call. This
   *   is null unless [codeLoadStart] is overridden to return something else.
   */
  public open fun codeLoadFailed(
    exception: Exception,
    startValue: Any?,
  ) {
  }

  /**
   * Invoked when code is unloaded because it is no longer needed. Typically this occurs when a hot
   * code update is applied.
   */
  public open fun codeUnloaded() {
  }

  /**
   * Invoked on a request to create an unknown widget with [tag]. This is a schema mismatch and the
   * widget is ignored.
   */
  public open fun unknownWidget(
    tag: WidgetTag,
  ) {
  }

  /**
   * Invoked on a request to create an unknown modifier with [tag]. This is a schema mismatch and
   * the modifier is ignored.
   */
  public open fun unknownModifier(
    tag: ModifierTag,
  ) {
  }

  /**
   * Invoked on a request to manipulate unknown children with [tag] for a widget with [widgetTag].
   * This is a schema mismatch and the child nodes are ignored.
   */
  public open fun unknownChildren(
    widgetTag: WidgetTag,
    tag: ChildrenTag,
  ) {
  }

  /**
   * Invoked on a request to set an unknown property with [tag] for a widget with [widgetTag]. This
   * is a schema mismatch and the property is ignored.
   */
  public open fun unknownProperty(
    widgetTag: WidgetTag,
    tag: PropertyTag,
  ) {
  }

  /**
   * Invoked on a request to process an unknown event with [tag] for a widget with [widgetTag]. This
   * is a schema mismatch and the event is dropped.
   */
  public open fun unknownEvent(
    widgetTag: WidgetTag,
    tag: EventTag,
  ) {
  }

  /**
   * Invoked the first time this code session meets [mismatch]: an unknown widget, modifier,
   * property, children or event tag (MS4-04). [unknownWidget], [unknownModifier],
   * [unknownProperty], [unknownChildren] and [unknownEvent] still run for every occurrence; this
   * runs once for each distinct mismatch, however many contents (screens) of the session meet it.
   * A new code session (a new bundle, or the same one loaded again) starts afresh, so each loaded
   * bundle's mismatches are reported once each. [unknownEventNode] is not a mismatch.
   *
   * Mismatches arrive on any thread (Zipline's or the UI thread); move to the UI thread before
   * touching UI. Experimental: new kinds of [SchemaMismatch] may be added.
   */
  @KeliverSchemaMismatchApi
  public open fun schemaMismatch(
    mismatch: SchemaMismatch,
  ) {
  }

  /**
   * Invoked when the platform gave back a guest's saved state (`rememberSaveable`: after a rotation or
   * a process death) and the guest starts clean instead, because the state is not its own: [reason]
   * says what differs (the release, the person signed in, the format). That is right when an update
   * arrived or somebody else signed in in between, so it is for a debug host to show.
   *
   * [reason] is for a developer: it holds no saved value and no session id. On the UI thread.
   */
  public open fun guestStateNotRestored(
    reason: String,
  ) {
  }

  /**
   * Invoked when the platform asked for a guest's saved state and all of it, or the values [reason]
   * names by type, could not be saved: it is over the size limit, the guest did not answer in time, or
   * a value has no `Saver`. After a rotation the screen starts those from their initial values, so an
   * app wants to know. Holds no saved value. On the UI thread.
   */
  public open fun guestStateNotSaved(
    reason: String,
  ) {
  }

  /**
   * Invoked when an event is received on a widget that no longer exists.
   *
   * This is a normal artifact of the asynchronous event processing used by Treehouse. For example,
   * it will occur if a user is still scrolling a `LazyColumn` when it is removed from a layout. The
   * scroll event is discarded and that's fine.
   */
  public open fun unknownEventNode(
    id: Id,
    tag: EventTag,
  ) {
  }

  /**
   * Invoked when a network download starts. This will be followed by [downloadSuccess] or
   * [downloadFailed].
   *
   * @return any object. This value will be passed back to one of the above functions. The base
   *     function always returns null.
   */
  public open fun downloadStart(
    url: String,
  ): Any? = null

  /**
   * Invoked when a network download completes successfully.
   *
   * @param startValue the value returned by [downloadStart] for the start of this call. This
   *   is null unless [downloadStart] is overridden to return something else.
   */
  public open fun downloadSuccess(
    url: String,
    startValue: Any?,
  ) {
  }

  /**
   * Invoked when a network download fails.
   *
   * @param startValue the value returned by [downloadStart] for the start of this call. This
   *   is null unless [downloadStart] is overridden to return something else.
   */
  public open fun downloadFailed(
    url: String,
    exception: Exception,
    startValue: Any?,
  ) {
  }

  /**
   * Invoked when a the manifest verifier successfully verifies a key. Manifest verification
   * failures are signaled with [codeLoadFailed].
   */
  public open fun manifestVerified(
    manifest: ZiplineManifest,
    verifiedKey: String,
  ) {
  }

  /**
   * Invoked when the loader has successfully fetched a manifest, verified it (if necessary), and
   * will proceed to download and load each of its modules.
   */
  public open fun manifestReady(
    manifest: ZiplineManifest,
  ) {
  }

  /**
   * Invoked when a module load starts. This is the process of loading code into QuickJS.
   *
   * @return any object. This value will be passed back to [moduleLoadEnd] when the call is
   *   completed. The base function always returns null.
   */
  public open fun moduleLoadStart(
    moduleId: String,
  ): Any? {
    return null
  }

  /**
   * Invoked when a module load completes.
   *
   * @param startValue the value returned by [moduleLoadStart] for the start of this call. This is
   *   null unless [moduleLoadStart] is overridden to return something else.
   */
  public open fun moduleLoadEnd(
    moduleId: String,
    startValue: Any?,
  ) {
  }

  /**
   * Invoked before Zipline runs the host-side initializer for an application.
   *
   * @return any object. This value will be passed back to [initializerEnd] when the call is
   *   completed. The base function always returns null.
   */
  public open fun initializerStart(
    applicationName: String,
  ): Any? {
    return null
  }

  /**
   * Invoked after the host-side initializer completes.
   *
   * @param startValue the value returned by [initializerStart] for the start of this call. This is
   *   null unless [initializerStart] is overridden to return something else.
   */
  public open fun initializerEnd(
    applicationName: String,
    startValue: Any?,
  ) {
  }

  /**
   * Invoked before Zipline runs the downloaded code's main function.
   *
   * @return any object. This value will be passed back to [mainFunctionStart] when the call is
   *   completed. The base function always returns null.
   */
  public open fun mainFunctionStart(
    applicationName: String,
  ): Any? {
    return null
  }

  /**
   * Invoked after Zipline runs the downloaded code's main function.
   *
   * @param startValue the value returned by [mainFunctionStart] for the start of this call. This is
   *   null unless [mainFunctionStart] is overridden to return something else.
   */
  public open fun mainFunctionEnd(
    applicationName: String,
    startValue: Any?,
  ) {
  }

  /**
   * Invoked when the manifest couldn't be decoded as JSON. For example, this might occur if there's
   * a captive portal on the network.
   */
  public open fun manifestParseFailed(
    exception: Exception,
  ) {
  }

  /**
   * Invoked when something calls [Zipline.bind], or a service is sent via an API.
   */
  public open fun bindService(
    name: String,
    service: ZiplineService,
  ) {
  }

  /**
   * Invoked when something calls [Zipline.take], or a service is received via an API.
   */
  public open fun takeService(
    name: String,
    service: ZiplineService,
  ) {
  }

  /**
   * Invoked when a service function is called. This may be invoked for either suspending or
   * non-suspending functions.
   *
   * @return any object. This value will be passed back to [callEnd] when the call is completed. The
   *   base function always returns null.
   */
  public open fun callStart(
    call: Call,
  ): Any? = null

  /**
   * Invoked when a service function call completes.
   *
   * @param startValue the value returned by [callStart] for the start of this call. This is null
   *   unless [callStart] is overridden to return something else.
   */
  public open fun callEnd(
    call: Call,
    result: CallResult,
    startValue: Any?,
  ) {
  }

  /**
   * Invoked when a service is garbage collected without being closed.
   *
   * Note that this method may be invoked after [codeUnloaded].
   */
  public open fun serviceLeaked(
    name: String,
  ) {
  }

  /** Where [guestLog] writes by default. Set before each print by the publisher whose guest prints: one listener may serve several. */
  @Volatile
  internal var platformLog: PlatformLog? = null

  /**
   * Invoked when the guest prints something, with `println()`, `console.log()` or similar. The base function writes it to the platform's
   * log, **in release apps too**, where others may read it. To drop what the guest prints, or to send it elsewhere, override this and do
   * not call the base function. The base function writes nothing for a listener that Treehouse does not use itself, such as one that another
   * listener forwards to, and nothing once the code is unloaded.
   *
   * Invoked on the Zipline thread, while the guest waits: the time this takes is the guest's ([TreehouseApp.Spec.guestTurnLimitMillis]).
   * A guest may print without end, so an override that hands prints to another thread needs a bound on how many wait there. If this throws
   * an [Exception], that print is lost and the guest goes on. The first time, the platform's log says so, without what was printed.
   * An [Error] fails the guest's print.
   *
   * Each print is a call of the guest too, so [callStart] and [callEnd] get it as well: a host that logs calls and hides prints leaves it out
   * there. The base function of a listener that serves apps on several threads may lose a print while one of them closes.
   *
   * @param level the name of the `console` function, like `log`, `info`, `warn` or `error`.
   * @param throwable the error that was printed with [message], if any.
   */
  public open fun guestLog(
    level: String,
    message: String,
    throwable: Throwable?,
  ) {
    platformLog?.write(level, message, throwable)
  }

  /**
   * Invoked when [app] has thrown an uncaught exception.
   *
   * This indicates an unrecoverable software bug. Development implementations should report the
   * exception to the developer. Production implementations should post the exception to a bug
   * tracking service.
   *
   * When a Treehouse app fails its current [Zipline] instance is canceled so no further code will
   * execute. A new [Zipline] will start when new code available, or when the app is restarted.
   */
  public open fun uncaughtException(
    exception: Throwable,
  ) {
  }

  /**
   * Creates new instances of [EventListener].
   *
   * A new [EventListener] will be created for each code load attempt: there may be multiple
   * instances for a single [TreehouseApp] due to hot reloading.
   *
   * This factory will be closed when the [TreehouseApp] it belongs to is closed.
   */
  public interface Factory : AutoCloseable {
    /**
     * Returns an event listener that receives the events of a specific code session. Each code
     * session includes a single [Zipline] instance, unless code loading fails, in which case there
     * will be no [Zipline] instance.
     */
    public fun create(
      app: TreehouseApp<*>,
      manifestUrl: String?,
    ): EventListener
  }

  public companion object {
    public val NONE: Factory = object : Factory {
      override fun create(app: TreehouseApp<*>, manifestUrl: String?) = EventListener()
      override fun close() {
      }
    }
  }
}
