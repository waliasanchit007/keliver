# How your app calls its own native code

Your screens arrive over the air. Your native code ships in the store app. A **bridge** is how a
screen calls that code: open a route, show the share sheet, pick an address.

You only need this page if a screen must call something native of yours. A screen that only
draws and fetches needs none of it.

A bridge is a Kotlin interface. You write the interface and the native implementations. A
processor writes the code between them, much as Retrofit writes the code behind your API
interface. That interface is the only thing both sides share.

## Read this first: what is not ready

Bridges are new in Keliver 0.5.0.

- **The libraries are not published yet** (`dev.keliver:keliver-bridge-annotations`,
  `keliver-bridge`, `keliver-bridge-codegen`). You cannot add them from Maven Central today.
- **Nothing creates the interface's module for you.** You copy its build file (below). Wiring a
  module you have into both hosts and the editor is [one line](#wire-the-module-one-line).
- **What is compiled and tested in this repository:** the interface, the processor's output, a
  call from a guest through a real runtime (JVM and iOS simulator), and the host's binding
  code. The scaffolders' self-tests check the wiring's text. **What is not:** an app's own host
  build and Swift class using a real bridge. Those parts are marked **not compiled** below.

## The example

Four pieces. Each is short.

### 1. The interface, in its own module

Both your screens and your hosts depend on this module. This is the one in
[`keliver-bridge-fixture`](../keliver-bridge-fixture/src/commonMain/kotlin/dev/keliver/bridge/fixture/ShopActions.kt):

```kotlin
import dev.keliver.bridge.api.BridgeTimeout
import dev.keliver.bridge.api.KeliverBridge
import kotlinx.serialization.Serializable

@Serializable class AddressRequest(val purpose: Purpose, val prefill: String?)
@Serializable class AddressResult(val line: String, val tags: List<String>)
enum class Purpose { DELIVERY, BILLING }

@KeliverBridge(name = "ShopActions", version = 2)
interface ShopActions {
  suspend fun openRoute(route: String): Boolean
  suspend fun share(text: String, url: String?)

  /** 0: no time limit, the person takes as long as they take. */
  @BridgeTimeout(seconds = 0)
  suspend fun pickAddress(request: AddressRequest): AddressResult

  suspend fun findCoupon(code: String): String?

  /** Sent and forgotten. */
  fun track(event: String, properties: Map<String, String>)
}
```

From it, the processor writes `ShopActionsBridge` (and the types it needs). You never edit that.

### 2. A screen calls it

A presenter is ordinary Compose. It gets the bridge as a parameter, like any repository:

```kotlin
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import dev.keliver.bridge.BridgeCallFailed
import dev.keliver.bridge.fixture.ShopActions
import kotlinx.coroutines.launch

interface CartBindings {
  val message: String
  fun openCart()
}

/** The one place that calls the host. Plain suspend code, so a test needs no Compose. */
suspend fun openCartMessage(shop: ShopActions): String = try {
  if (shop.openRoute("/cart")) "" else "This app cannot open the cart."
} catch (e: BridgeCallFailed) {
  "Could not open the cart. Try again."
}

@Composable
fun CartPresenter(shop: ShopActions): CartBindings {
  var message by remember { mutableStateOf("") }
  val scope = rememberCoroutineScope()
  return object : CartBindings {
    override val message: String get() = message
    override fun openCart() {
      scope.launch { message = openCartMessage(shop) }
    }
  }
}
```

Your guest code (the part compiled into the bundle) gets the real object once, in its `Main.kt`
(`import app.cash.zipline.Zipline`), and passes it to `CartPresenter(shop)`:

```kotlin
private val shop: ShopActions by lazy { ShopActionsBridge.take(Zipline.get()) }
```

**Every `suspend` call can fail.** It throws `BridgeCallFailed` if the host throws, or does not
answer within 30 seconds (change that with `@BridgeTimeout`; 0 means no limit). The message is
`KeliverBridge: ShopActions.openRoute: <reason>`. Catch it where you can tell the person
something useful.

### 3. The Android host implements it

Write a normal class that implements `ShopActions` (**not compiled here**):

```kotlin
class AppShopActions(private val app: Application) : ShopActions {
  // openRoute, share, pickAddress, findCoupon, track: your own code.
}
```

Then list it. The type `KeliverBridgeBinding` is in the scaffolded host's `Bridges.kt`:

```kotlin
KeliverBridgeBinding(ShopActionsBridge.NAME, ShopActionsBridge.VERSION, ShopActionsBridge.SHAPE) {
  ShopActionsBridge.bind(it.zipline, shopActions, it.main, it.log)
}
```

In the scaffolded `HostApp.kt`, the one line becomes (**not compiled**):

```kotlin
val keliver: KeliverHost by lazy {
  KeliverHost.create(this, KeliverConfig.fromBuild(this, bridges = listOf(shopBinding)))
}
```

where `shopBinding` is the binding above. `it.main` runs your methods on the main thread, so
they may touch UI: move slow work off it yourself. Binding happens each time code loads. A binding must bind its own name once;
if it throws or binds something else, the load fails (`bridge-bind`), and the last good bundle
fails the same way. It is a bug in your app, fixed by a new store build.

**When a call does not finish.** If the calling coroutine is cancelled (its screen is gone), the call
times out, or new code replaces the bundle, your `suspend` function is cancelled; on iOS
`call.onCancel` runs. `track` is not cancelled. If the app's process ends, the answer is lost. The 30
seconds include time the person spends, so return from `share` once the sheet is open. The screen
gets only your exception's class name; its message goes to the debug log.

### 4. The iOS host implements it

On iOS the processor writes a `ShopActionsCallbacks` protocol, so you implement it in Swift with
completion callbacks. List it in `iOSApp.swift`, inside `init()`, **before**
`Keliver.shared.start()` (the scaffold has only that call) (**not compiled**):

```swift
let shopActions = AppShopActions()   // your class, conforming to ShopActionsCallbacks
Keliver.shared.bridges = [
  KeliverBridgeBinding(name: ShopActionsBridge.shared.NAME,
                       version: ShopActionsBridge.shared.VERSION,
                       shape: ShopActionsBridge.shared.SHAPE) { scope in
    ShopActionsBridge.shared.bind(zipline: scope.zipline, callbacks: shopActions,
                                  context: scope.main, log: scope.log)
  }
]
```

Notes, from the generator's design: a primitive result is boxed (`done(KotlinBoolean(bool: true))`);
check `call.isCancelled` or set `call.onCancel` for long work. The closure runs off the main
thread, and your callbacks run on `scope.main`. In Swift 6 it needs `@Sendable`. The iOS
framework must `api`-depend on and `export` both your interface module and `keliver-bridge`:
the one line in [Wire the module](#wire-the-module-one-line) writes that wiring (**not compiled**: no
real module has been built through it yet, and no Swift class has used its export).

## A bridge's arguments come from a guest

Your host code runs with all of your app's rights; the arguments it gets come from a bundle. The bundle is signed, but treat what it
passes as you would a request from outside: a bug in a screen, or a bundle signed by mistake, should not be able to do more through
your bridge than a person could do through your app.

- **Allow-list routes.** `openRoute(route)` opens only the routes you name, from a fixed list in your host code; refuse any other, and
  never pass the text on to a deep-link or web-view loader as it came.
- **Confirm what moves money natively.** A bridge that starts a payment, a transfer or a change of account details shows your own
  native confirmation (the amount, the payee, a PIN or biometrics) and does what the person confirmed, not what the guest passed.
- **Never return a token.** A guest gets the result of an action, not a session token, a password, a key or a whole profile: once in the
  guest, a value can reach any screen and any request the guest makes. Have the host make the call that needs the token.
- **Check sizes and formats.** Lengths, numbers and identifiers are checked on your side as for any input.

## Test it

A fake is a class that implements the interface. No host, no runtime:

```kotlin
import dev.keliver.bridge.BridgeCallFailed
import dev.keliver.bridge.fixture.AddressRequest
import dev.keliver.bridge.fixture.AddressResult
import dev.keliver.bridge.fixture.ShopActions
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.test.runTest

private class FakeShop(private val answer: () -> Boolean) : ShopActions {
  override suspend fun openRoute(route: String): Boolean = answer()
  override suspend fun share(text: String, url: String?) = Unit
  override suspend fun pickAddress(request: AddressRequest) = AddressResult("1 Main St", emptyList())
  override suspend fun findCoupon(code: String): String? = null
  override fun track(event: String, properties: Map<String, String>) = Unit
}

class CartPresenterTest {
  @Test fun anOpenedCartShowsNoMessage() = runTest {
    assertEquals("", openCartMessage(FakeShop { true }))
  }

  @Test fun aFailedCallBecomesAMessage() = runTest {
    val shop = FakeShop { throw BridgeCallFailed("ShopActions", "openRoute", "no answer within 30 s") }
    assertEquals("Could not open the cart. Try again.", openCartMessage(shop))
  }
}
```

The generated classes themselves are tested in
[`keliver-bridge-fixture`](../keliver-bridge-fixture/src/jvmTest/kotlin/dev/keliver/bridge/fixture/GeneratedBridgeTest.kt).

## Hide the content of some screens only

A recipe: a statement or a card number stays out of screenshots and the recents list (on iOS: out of the app
switcher; iOS does not let an app stop a screenshot), and the other screens do not. For the whole app you need no
bridge, only [the host's setting](DEVICE_HOST.md#hiding-the-content-outside-the-app). This uses the same setting,
switched by the screen.

The bridge and the guest's half are compiled and tested in
[`ScreenPrivacy.kt`](../keliver-bridge-fixture/src/commonMain/kotlin/dev/keliver/bridge/fixture/ScreenPrivacy.kt)
([its tests](../keliver-bridge-fixture/src/jvmTest/kotlin/dev/keliver/bridge/fixture/ScreenPrivacyTest.kt)): copy
both classes. The bridge goes into your interface module:

```kotlin
@KeliverBridge(name = "ScreenPrivacy", version = 1)
interface ScreenPrivacy {
  /** Hides the app's content outside the app, or stops hiding it. Returns once that is so. */
  suspend fun hideContent(hide: Boolean)
}
```

`PrivateScreens` counts the private screens that are open, because two overlap while one replaces the other. Make
one for the guest (`PrivateScreens(ScreenPrivacyBridge.take(Zipline.get()))`), and wrap each private screen
(**this composable is not compiled here**):

```kotlin
@Composable
fun PrivateScreen(screens: PrivateScreens, failed: @Composable () -> Unit, content: @Composable () -> Unit) {
  var state by remember { mutableStateOf("waiting") }
  LaunchedEffect(screens) {
    try {
      screens.whileOpen { state = "hidden" }
    } catch (e: BridgeCallFailed) {
      state = "failed"
    }
  }
  when (state) {
    "hidden" -> content()
    "failed" -> failed()
  }
}
```

The content is drawn only once the host hides it, about a frame later than otherwise.

In the hosts, only the guest that hid the content last may show it again: during an update the old guest leaves
its screen after the new one has opened it. The Android host (the class is tested with the guest's half; the
binding is **not compiled**), in the list of `bridges`, with `keliver` your `KeliverHost`:

```kotlin
class AppScreenPrivacy(private val set: (Boolean) -> Unit) : ScreenPrivacy {
  override suspend fun hideContent(hide: Boolean) {
    if (hide) last = this else if (last !== this) return
    set(hide)
  }

  private companion object {
    var last: AppScreenPrivacy? = null
  }
}

KeliverBridgeBinding(ScreenPrivacyBridge.NAME, ScreenPrivacyBridge.VERSION, ScreenPrivacyBridge.SHAPE) {
  // A new one each time code loads.
  ScreenPrivacyBridge.bind(it.zipline, AppScreenPrivacy { hide -> keliver.hideContent = hide }, it.main, it.log)
}
```

The iOS host (**not compiled**):

```swift
final class AppScreenPrivacy: ScreenPrivacyCallbacks {
  private static var last: AppScreenPrivacy?

  func hideContent(hide: Bool, call: BridgeCall, done: @escaping () -> Void, fail: @escaping (String) -> Void) {
    if hide { Self.last = self }
    if Self.last === self { Keliver.shared.hideContent = hide }
    done()
  }
}

KeliverBridgeBinding(name: ScreenPrivacyBridge.shared.NAME,
                     version: ScreenPrivacyBridge.shared.VERSION,
                     shape: ScreenPrivacyBridge.shared.SHAPE) { scope in
  // A new one each time code loads.
  ScreenPrivacyBridge.shared.bind(zipline: scope.zipline, callbacks: AppScreenPrivacy(),
                                  context: scope.main, log: scope.log)
}
```

Both run on the main thread (`it.main`, `scope.main`), where the setting is in force at once. If the guest starts
again while a private screen is open (an update, `wipeGuestData()`), the content stays hidden until the next
private screen is left: too much is hidden, never too little. One thing to keep out of it: do not mark a private
screen with `cachedFrame`. In a host with `cachedFrames` on (it ships off) its saved picture is drawn before the guest runs,
so before the guest can hide it.

## Wire the module: one line

On the 0.5 line, name the module in your app's `keliver.portal.json`:

```json
"bridgeModules": [":bridge"]
```

That is a list of Gradle project paths in your app's own build, so the module is in the app's
`settings.gradle` like any other. Both scaffolded hosts and the scaffolded editor read this line at
every build. The hosts take the module from your app's build and depend on it, and the iOS framework
exports it to Swift together with `keliver-bridge`. The editor compiles its `src/commonMain/kotlin`.
To add or remove a module later, change the line: no host file changes. (**Not compiled**: the
scaffolders' self-tests check this wiring's text; no app's host has been built with a module in it.)

| You still write | Where |
|---|---|
| the module's `include`, and its build file (next section) | your app's build |
| `implementation project(':bridge')` | the guest's `build.gradle` |
| the binding | `HostApp.kt` and `iOSApp.swift` (steps 3 and 4 above) |

The module needs the targets that use it: `jvm` (the Android host), the iOS targets (the iOS host) and
`js` (the guest). A scaffolder refuses a module without its host's target and writes nothing. If the
line names a module your app does not have, the host's build stops and says which one.

- **An Android host embedded in another app** (`--embed`): the scaffolder prints the `includeBuild`
  lines for that app's `settings.gradle`, because it never edits your files.
- **The 0.4 line** does not read this line: there you wire the module by hand.
- **A host scaffolded before this** has no such wiring, and the line does nothing there: a host you wired
  by hand goes on building as it did. To move to the line, scaffold the host again into a new directory
  and move your own files over, but not your own wiring: leave out your `includeBuild`, your
  dependency on the module and, on iOS, your `api` and `export` lines for it and for `keliver-bridge`.

## The interface module's build

The repository's version is
[`keliver-bridge-fixture/build.gradle`](../keliver-bridge-fixture/build.gradle). It uses this
checkout's project names; in your app you would use the `dev.keliver:keliver-bridge*` artifacts
once they are published. It needs: the Kotlin serialization plugin, the Zipline plugin (the
Keliver fork, `dev.keliver.zipline`, on 0.5), KSP with the `keliver-bridge-codegen` processor on
`kspCommonMainMetadata`, the KSP output added as a `commonMain` source folder, and task
dependencies so that other compilations wait for that output (KSP issue 1318). A standalone
build file for your own app has **never been built**; copy the fixture's and adjust.

## What the interface may use

`suspend` functions, and non-`suspend` functions returning `Unit`. Primitives, `String`, enums,
your own `@Serializable` classes, `List` and `Map`. The processor rejects, with a message:

- a `suspend` function returning a `List` or `Map` (wrap it in a `@Serializable` class);
- function types, `Flow`, generics, default arguments, `vararg`, extension functions, overloads;
- a function named `close` or an Objective-C family name (`init`, `new`, `copy`, `alloc`);
- parameter names the generated code needs, such as `call`, `done`, `context` or `log`;
- a non-public, nested, generic or inheriting interface, or one with properties.

The host also refuses a bridge named `HostSqlDriver`, `HostHttp` or anything starting `Keliver`.

## An app already on people's phones does not have your bridge

The bundle records which bridges and versions it needs. You do not write that list on the 0.5
line: the `dev.keliver.compose-manifest` plugin derives it from your interface. (On the 0.4 line
you write it by hand, `zipline { metadata.put("keliver.bridges", "ShopActions@2") }`.)

A host that does not have the bridge, or has an older version, **skips that bundle** and keeps
running the newest one it can. Nothing breaks on screen. But it also gets **no more updates**
until the person updates the app. Hosts from tools older than 0.3.18 skip every bundle that
needs any bridge.

So, when you add or raise a bridge: **ship the store app first**, wait for people to update, then
publish bundles that call it.

## Raise the version

Change `version` in `@KeliverBridge` when you change the interface or any type it uses. The rules:

- Keep every existing function's signature. Only **add** functions.
- A type may get a new field **with a default**.
- Do **not** add a required field, rename or retype a field, or add an enum constant or sealed
  subclass that an older screen could receive.
- Anything else is a **new bridge name**.

**Nothing checks these rules across versions.** A host at version 3 accepts a bundle that asked
for version 2 without comparing their shapes. Only a bundle and a host at the **same** version are
compared. So follow the rules yourself, and keep a test that calls your old functions.

After a raise, every new bundle needs the new host. Plan the store release as above.
