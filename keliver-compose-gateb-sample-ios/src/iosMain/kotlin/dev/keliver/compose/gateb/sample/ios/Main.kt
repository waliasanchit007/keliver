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
@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package dev.keliver.compose.gateb.sample.ios

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.cstr
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toCValues
import kotlinx.cinterop.toKString
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSCachesDirectory
import platform.Foundation.NSDocumentDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSProcessInfo
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSStringFromClass
import platform.Foundation.NSUserDomainMask
import platform.QuartzCore.CACurrentMediaTime
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationDelegateProtocol
import platform.UIKit.UIApplicationDelegateProtocolMeta
import platform.UIKit.UIApplicationMain
import platform.UIKit.UIResponder
import platform.UIKit.UIResponderMeta
import platform.UIKit.UIScreen
import platform.UIKit.UIViewController
import platform.UIKit.UIWindow
import platform.posix.fclose
import platform.posix.fopen
import platform.posix.fputs
import platform.posix.getenv

/** When main() started (CACurrentMediaTime, seconds): the zero of the first-frame times. */
internal var startedAt = 0.0

/**
 * The launch arguments (`simctl launch <udid> dev.keliver.gateb <mode> <sample> [manifest URL]
 * [session]`): mode `native`, `guest` or `cachedframe` (NF5 A6's arm, A6CachedFrameIos.kt: the
 * guest with the cached first frame; [session] is its frame store's session), sample `orders`,
 * `card` or `item`. Mode `clear-cache` only empties the guest's Zipline cache and shows an empty window.
 */
internal class LaunchArguments(val mode: String, val sample: String, val manifestUrl: String?, val session: String? = null)

internal fun launchArguments(): LaunchArguments {
  val args = NSProcessInfo.processInfo.arguments.map { it.toString() }.drop(1)
  return LaunchArguments(
    mode = args.getOrNull(0) ?: "native",
    sample = args.getOrNull(1) ?: "orders",
    manifestUrl = args.getOrNull(2),
    session = args.getOrNull(3),
  )
}

fun main(args: Array<String>) {
  startedAt = CACurrentMediaTime()
  memScoped {
    val argv = (arrayOf("GateB") + args).map { it.cstr.ptr }.toCValues()
    UIApplicationMain(args.size + 1, argv, null, NSStringFromClass(AppDelegate))
  }
}

internal class AppDelegate @OverrideInit constructor() :
  UIResponder(),
  UIApplicationDelegateProtocol {
  companion object : UIResponderMeta(), UIApplicationDelegateProtocolMeta

  private var appWindow: UIWindow? = null

  override fun window(): UIWindow? = appWindow

  override fun setWindow(window: UIWindow?) {
    appWindow = window
  }

  override fun application(application: UIApplication, didFinishLaunchingWithOptions: Map<Any?, *>?): Boolean {
    val launch = launchArguments()
    log("launch mode=${launch.mode} sample=${launch.sample} manifest=${launch.manifestUrl}")
    if (launch.mode == "clear-cache") {
      // Empties the guest's Zipline cache (Library/Application Support/gateb, and Library/Caches/gateb, where it was until
      // 0.5.0 and from where the host would move it), so the next guest launch starts as a fresh install's would: the device
      // script's empty-cache series.
      val dirs = listOf(NSApplicationSupportDirectory, NSCachesDirectory)
        .map { "${NSSearchPathForDirectoriesInDomains(it, NSUserDomainMask, true).first()}/gateb" }
        .filter { NSFileManager.defaultManager.fileExistsAtPath(it) }
      val removed = dirs.all { NSFileManager.defaultManager.removeItemAtPath(it, null) }
      log("cache cleared existed=${dirs.isNotEmpty()} removed=$removed")
    }
    appWindow = UIWindow(frame = UIScreen.mainScreen.bounds).apply {
      rootViewController = if (launch.mode == "clear-cache") UIViewController() else sampleViewController(launch)
      makeKeyAndVisible()
    }
    return true
  }
}

/**
 * Where [log] appends its lines besides stdout: the host file a simulator launch names
 * (SIMCTL_CHILD_GATEB_LOG, which simctl passes as GATEB_LOG), else, when a device launch names
 * itself (GATEB_TAG), `Documents/gateb-<tag>.log` in the app's container, which the device script
 * copies out if devicectl's console does not carry stdout. Null: stdout only.
 */
private val logPath: String? by lazy {
  getenv("GATEB_LOG")?.toKString()
    ?: getenv("GATEB_TAG")?.toKString()?.takeIf { tag -> tag.all { it.isLetterOrDigit() || it == '-' } }?.let { tag ->
      val documents = NSSearchPathForDirectoriesInDomains(NSDocumentDirectory, NSUserDomainMask, true).first() as String
      "$documents/gateb-$tag.log"
    }
}

/** One line on stdout and, when there is one, appended to [logPath]: the scripts read it while the app runs. */
internal fun log(message: String) {
  val line = "GATEB $message"
  println(line)
  val path = logPath ?: return
  val file = fopen(path, "a") ?: return
  fputs("$line\n", file)
  fclose(file)
}
