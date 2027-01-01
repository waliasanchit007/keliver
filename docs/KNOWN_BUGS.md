# Known Keliver / Zipline bugs

> **How this file is kept (2026-10-27).** Every entry's heading carries its
> status: OPEN, FIXED (with the release that shipped it), WORKED AROUND,
> CAUSE UNRESOLVED or MEASURED. Fixed entries stay here with their status, so
> the history of each workaround is in one place; `CHANGELOG.md` and the
> tools release notes say which release shipped a fix. Open now: U19, U20,
> U38's browser re-run, U39 (and U8 part 1, upstream in Zipline).
>
> The file was started in an earlier integration repository and moved here so
> docs travel with the artifact. The early entries (U1–U15) cite that
> integration and the app it drove; read those references as history.

Surfaced by the DevoStatus integration (real Android Compose app
consuming Keliver as a Maven library + git submodule during early
adoption). Each entry lists symptom, reproduction, current workaround,
and what an upstream fix would look like.

Entries are split into two sections:

- **Upstream-only** — the fix has to land in the Keliver fork
  (`waliasanchit007/keliver`, this repo) or in Zipline itself. The
  integration ships a workaround; the doc keeps a record so future
  readers understand *why* the workaround is there.
- **Actionable in the integration** — anything that could be fixed
  in a downstream consumer (schema definitions, host wiring, guest
  composables). When fixed there it moves to ServerDrivenUI's
  `docs/CHANGELOG.md`.

Resolved bugs live in two places:
- **Keliver-side fixes** — this fork's [`CHANGELOG.md`](../CHANGELOG.md)
  (release notes for `1.0.0-caliclan.N`).
- **Integration-side fixes** — ServerDrivenUI's
  [`docs/CHANGELOG.md`](https://github.com/waliasanchit007/ServerDrivenUI/blob/keliver-main/docs/CHANGELOG.md).

> Treat this file as the punch list. When a bug is fixed, change its heading
> to FIXED, name the release, and add the fix to `CHANGELOG.md`.

---

## Upstream-only

These cannot be fixed without modifying Keliver (the
`waliasanchit007/keliver` fork that this repo consumes as a Maven
dependency) or Zipline. Workarounds are in place; documenting the
shape so a future upstream PR can pick them up.

### U1. `suspend` `ZiplineService` methods returning `List<@Serializable T>` hang `bind<>()`

**Severity:** high (silent failure mode; integrators give up before
finding the workaround).
**Mitigation shipped in Keliver `1.0.0-caliclan.3`:**
`Spec.bindWithTimeout { … }` turns the silent hang into a clear
`ZiplineBindTimeoutException` after 30s (default — configurable). The
exception message names the suspect signature shape and points at this
KNOWN_BUGS entry, so an integrator sees an actionable error instead of
giving up on a frozen build. The root cause still lives upstream in
Zipline's compiler plugin.

**Symptom.** Declaring a `ZiplineService` method as
`suspend fun foo(...): List<MySerializable>` causes the host's
`zipline.bind<MyService>("name", impl)` call to hang indefinitely. No
exception is thrown, no log line is emitted. The hang happens *before*
the guest ever calls the method — it's a bind-time problem.

**Reproduce.**
```kotlin
// shared/Protocol.kt
@Serializable
data class Quote(val id: String, val text: String)

interface HostQuotesProvider : ZiplineService {
    suspend fun getQuotes(filter: String?): List<Quote>  // ← hangs
}

// host
override suspend fun bindServices(treehouseApp: ..., zipline: Zipline) {
    zipline.bind<HostQuotesProvider>("quotes", impl)
    Log.d("…", "bound")  // ← never logged
}
```

Removing `suspend` (`fun getQuotes(...): List<Quote>`) resolves the
hang immediately.

**Empirically reproduced** on Keliver / Zipline 1.26 (commit
`0d18809` in this repo). Not investigated for whether the issue is in
Zipline's compiler plugin codegen or the host-side proxy construction.

**Workaround in place.** Keep `getQuotes` non-suspend; have the host
pre-cache the data before binding. See `HostQuotesProvider`'s kdoc and
Step 4½ in `USAGE.md`. Used throughout shared/Protocol.kt.

**Diagnostic shipped (Keliver `1.0.0-caliclan.3`):** wrap suspect
`bind`/`take` calls in `Spec.bindWithTimeout { … }`. When the hang
triggers, the timeout fires after 30s with `ZiplineBindTimeoutException`
whose message names the suspect signature shape. Strictly an upgrade
over "build hangs forever, no log." DevoStatus's `KeliverDemoScreen.kt`
uses this pattern; `KeliverQuotesScreen.kt` and `KeliverExploreScreen.kt`
can adopt it incrementally.

**Upstream fix.** Investigate the Zipline 1.26 compiler-plugin codegen
for `suspend fun … : List<@Serializable T>` signatures. A workaround
inside Zipline could be: detect the offending shape and either
(a) compile through it correctly, or (b) emit a build-time error so
integrators see a clear "this shape is unsupported" message instead of
a silent runtime hang.

**Workaround code paths to revert** once fixed:
- `shared/Protocol.kt#HostQuotesProvider.getQuotes`
- `presenter/screens/QuotesScreen.kt` (the snapshot-based fetch pattern)
- DevoStatus's `KeliverQuotesScreen.kt` load-gate (the
  `if (nativeQuotes.isEmpty()) { spinner } else { keliver }` wrapper)

**What about `Flow<T>` return types?** Zipline natively serializes
`kotlinx.coroutines.flow.Flow<T>` via its `FlowSerializer`, so a
**non-suspend** method that returns a `Flow<T>` does NOT trip this hang:

```kotlin
// Safe shape on Zipline 1.26 — non-suspend, Flow return.
fun observe(filter: String?): Flow<List<Quote>>
```

The bad shape is specifically `suspend fun` returning a collection —
not the `Flow<T>` envelope itself. The Flow alternative to the
Observer-callback pattern is documented in `USAGE.md` § "Reactive
data — Flow<T> vs Observer callbacks". `suspend fun observe():
Flow<T>` is closer to U1's hang shape and should be wrapped in
`Spec.bindWithTimeout { … }`.

---

### U2. Zipline Gradle plugin is mandatory on every module that calls `bind`/`take`, silently hangs otherwise

**Severity:** high (silent failure; same "give up" outcome).
**Mitigation shipped in Keliver `1.0.0-caliclan.3`:**
`Spec.bindWithTimeout { … }` catches U2's hang shape too (same surface
as U1). The `ZiplineBindTimeoutException` message lists both U1 and U2
as candidates so the integrator knows to check the `plugins {}` block
in addition to the suspect-signature shape. `take` already throws a
clear "is the Zipline plugin configured?" error — only `bind` was
silent before.

**Symptom.** A module that calls `zipline.bind<Foo>(...)` or
`zipline.take<Foo>(...)` but doesn't apply the
`app.cash.zipline` Gradle plugin compiles successfully and links
successfully. At runtime, `bind` hangs forever and `take` throws
`"unexpected call to Zipline.take: is the Zipline plugin configured?"`.

**Reproduce.** New host module that depends on `:shared` but doesn't
add `alias(libs.plugins.zipline)` to its `plugins {}` block. Call
`zipline.bind<HostConsole>(...)` — never returns.

**Workaround in place.** Always apply the plugin in every module that
touches `bind`/`take`:

```kotlin
plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.zipline)  // ← mandatory anywhere bind/take is called
}
```

Documented in `USAGE.md` Step 2 "⚠️ MANDATORY".

**Upstream fix.** The Zipline runtime could detect missing-plugin state
(no codegen artifacts on the classpath for the requested service) and
throw on `bind` instead of hanging. A lint/Detekt rule would also catch
this at compile time.

---

### U3. `kotlinx-serialization` plugin required on every module defining `@Serializable` wire types used by a `ZiplineService`

**Severity:** medium (runtime error has good message, but error fires
late in integration).
**Mitigation shipped in Keliver `1.0.0-caliclan.3`:**
`Spec.requireSerializerOf<T>()` is a bind-time pre-flight check that
throws `MissingSerializerException` with a clear diagnostic when a
`@Serializable` wire type's serializer can't be resolved. Move the
failure point from "first guest call" to "bind time" by calling
`requireSerializerOf<Quote>()` etc. at the top of `bindServices`.
DevoStatus's `KeliverQuotesScreen.kt` shows the pattern.

**Symptom.** Defining `@Serializable data class Quote(...)` in a module
that doesn't apply `org.jetbrains.kotlin.plugin.serialization` compiles
OK, but `zipline.take<HostQuotesProvider>("quotes")` (or the
corresponding `bind` on the host) throws at runtime:

```
Serializer for class 'Quote' is not found.
Please ensure that class is marked as '@Serializable' and that the
serialization compiler plugin is applied.
```

**Reproduce.** Add `@Serializable` to a data class in a module that has
only `alias(libs.plugins.kotlinMultiplatform)` — no `kotlinSerialization`.

**Workaround in place.** Apply the plugin in every module with wire
types:

```kotlin
plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.zipline)
    alias(libs.plugins.kotlinSerialization)  // ← required for @Serializable wire types
}
```

DevoStatus hit this in `:shared` initially — fixed in upstream commit
`c73b04c` (see also the comment at the top of `shared/build.gradle.kts`).

**Upstream fix.** The Zipline Gradle plugin could check whether
`@Serializable` types appear in the module's classfiles and warn if the
kotlinSerialization plugin isn't also applied.

---

### U5. Coil 3's singleton `ImageLoader` has no network fetcher by default

**Severity:** low (was: already documented), now mitigated.
**Mitigation shipped in Keliver `1.0.0-caliclan.4`:**
`KeliverImage.installSingleton()` from the new `keliver-image` module
(re-exported through `keliver-host`) wires the platform-appropriate
network fetcher in one call — OkHttp on Android / JVM, Ktor 3 + the
Darwin engine on iOS. Adopters call it once near the top of their
root `@Composable` and `AsyncImage` works.

The earlier USAGE.md cheat sheet still applies as the symptom
reference. Adopters who want full control over the ImageLoader
configuration can pass `fetcher = { ... }` and `additional = { ... }`
blocks to override the default fetcher and tune cache policy,
interceptors, telemetry — the helper is opinionated about the
"works out of the box" path but not opinionated about everything
beyond that.

**Symptom.** A schema `AsyncImage` with an `http://…` URL renders blank.
No exception, no log line. Looks like the schema widget is broken.

**Cause.** Coil 3 ships with an empty default `ImageLoader`. The
`coil-network-okhttp` (or `coil-network-ktor3` / `coil-network-ktor2`)
artifact adds a network fetcher, but the integrator has to call
`setSingletonImageLoaderFactory { … }` before any `AsyncImage` is
composed.

**Workaround in place.** See `USAGE.md` "⚠️ If you use AsyncImage"
callout. This repo's `:composeApp` `App.kt` calls
`setSingletonImageLoaderFactory` with the right platform fetcher; each
DevoStatus screen (`KeliverDemoScreen`, `KeliverQuotesScreen`,
`KeliverExploreScreen`) does the same.

**Upstream fix.** Keliver could supply a default
`setSingletonImageLoaderFactory` call from within
`TreehouseApp`'s composeui wrapper, with an `okhttp` fetcher when the
integrator's classpath has OkHttp (detect at build time, or fall back
to a no-op + clear warning). Or document this in a way that's
impossible to miss — a startup-time println if the singleton hasn't
been initialized would help.

---

### U6. ~~Keliver codegen emits invalid Kotlin for lambda-typed `@Modifier` properties on Kotlin/JS~~ — FIXED in Keliver `1.0.0-caliclan.3`

**Status:** Fixed. Keliver's schema parser now rejects function-typed
`@Modifier` properties at build time with a clear error message that
points integrators at the canonical workaround (put click handlers on
widgets, not modifiers). The cryptic "expecting class body" error in
generated `:shared-protocol-guest:compileKotlinJs` output can no longer
happen — the bad shape is caught at `:schema:redwoodJsonGenerate` time
with a message like:

```
@Modifier com.example.MyMod#onClick cannot be a function type.
Keliver codegen for lambda-typed modifier properties is broken on
Kotlin/JS — the generated `ContextualSerializer(Function0<Unit>::class)`
is invalid Kotlin syntax and breaks `:shared-protocol-guest:compileKotlinJs`.
Move the handler onto the widget as a regular `@Property` instead
(see Keliver's `Button.onClick` / `Box.onClick` for the canonical shape).
```

Historical entry preserved below for context.

<details>
<summary>Original entry</summary>

**Severity:** high (the build silently produces uncompilable codegen
output if you happen to add a `() -> Unit` field on a `@Modifier`).
**Origin:** HANDOVER.md gotcha #8.

**Symptom.** Declaring a function-typed property on a `@Modifier` data
class compiles fine on JVM but produces invalid Kotlin in the JS code-
gen output — `ContextualSerializer(Function0<Unit>::class)`, which is
not legal Kotlin syntax (class literal not allowed on a generic
parameterized type). The `:shared-protocol-guest:compileKotlinJs` task
fails with a cryptic "expecting class body" error pointing at generated
code the integrator didn't write.

**Reproduce.** Add this to the schema:
```kotlin
@Modifier(N)
data class Clickable(
    val onClick: () -> Unit,   // ← codegen breaks on JS
)
```

`compileKotlinJvm` succeeds. `:shared-protocol-guest:compileKotlinJs`
fails with an error on a generated file.

**Workaround in place.** Click handlers / lambdas live on the *widget*
that needs them, not on a modifier. Every Tier 1 / Tier 2 widget that
needs a click handler declares `onClick: (() -> Unit)?` as a regular
`@Property` (Button, IconButton, FAB, Box, Card all follow this). The
schema's `Box` and `Card` widgets carry `onClick` directly rather than
relying on a `Modifier.clickable {}` chain.

**Upstream fix.** Keliver's `dev.keliver.generator.modifiers` plugin
should special-case function-typed properties on `@Modifier` — either
generate a `ZiplineService`-backed proxy (matching the U11 fix pattern)
or emit a compile-time error so integrators see the rejection upfront
rather than discover it through a broken JS codegen output.

</details>

---

### U10. ~~Keliver codegen emits `ContextualSerializer(MyEnum::class)` for enum fields on `@Modifier` classes — silent white screen~~ — FIXED in Keliver `1.0.0-caliclan.3`

**Status:** Fixed in Keliver commit `79a314004`
(`keliver-tooling-codegen` protocol-guest generator). Modifier
serializer codegen now emits the `.serializer(), emptyArray()` fallback
for every non-parameterized `ClassName` typed property; the
`ContextualSerializer` falls through to the auto-generated `.serializer()`
companion so the white screen can no longer happen for `@Serializable
enum` modifier fields.

The `SduiSerializersModule` workaround in `:schema-types` is now
redundant but kept (the contextual registration is harmless when the
fallback already works; removing it has no observable effect).

Types that aren't `@Serializable` now produce a compile-time error
pointing at the missing `.serializer()` companion instead of a silent
runtime white screen — strictly better failure mode.

Historical entry preserved below for context.

<details>
<summary>Original entry</summary>

**Severity:** critical (worst documented failure mode — completely
silent, looks like the schema widget didn't render at all).
**Origin:** HANDOVER.md gotcha #10.

**Symptom.** With `@Modifier(N) data class Background(val color:
SchemaColor)`, the generated `BackgroundTagAndSerializer` includes
`ContextualSerializer(SchemaColor::class)`. At runtime the encode call
throws `SerializationException("Class 'SchemaColor' is not registered
for polymorphic serialization in the scope of 'Modifier'")`. Keliver's
protocol path swallows the exception silently; the batch of widget
updates never reaches the host; the host renders an empty
`TreehouseContent`; **the screen stays blank with zero logs**.

The signature of this failure: guest's compose composition runs to
completion (you can `println` from inside lambdas and see them) but
ZERO `factory.X()` calls happen on the host side.

**Reproduce.** Add an enum-typed property to any `@Modifier` data
class. Do NOT register a contextual serializer for that enum. Run the
guest. Host TreehouseContent stays blank, no exception in any log.

**Workaround in place.** Define a shared
`SerializersModule` (`SduiSerializersModule` in `:schema-types`) that
registers each enum used in a `@Modifier` as a contextual serializer:

```kotlin
public val SduiSerializersModule: SerializersModule = SerializersModule {
    contextual(SchemaColor::class, SchemaColor.serializer())
    // Add more contextuals as new enums get used in @Modifier fields.
}
```

Then wire it into both sides:
- Host: every `TreehouseApp.Spec` overrides
  `val serializersModule = SduiSerializersModule`.
- Guest: `StandardAppLifecycle(json = Json { serializersModule = SduiSerializersModule })`.

Enums used only as widget `@Property` (not modifier fields) work fine —
codegen calls `MyEnum.serializer()` directly there. Only modifier
fields trigger the contextual codegen.

> **Cost:** new enums added to a `@Modifier` need to be remembered to
> register in `SduiSerializersModule`. Forgetting reproduces the white
> screen for that one new modifier — fix-by-omission is silent. This is
> the highest-risk knowledge-debt on the integration.

**Upstream fix.** Two options:
1. **Change codegen** — Keliver's modifier generator could detect
   `@Serializable enum` types and emit `MyEnum.serializer()` directly,
   matching the @Property codegen. Removes the need for the
   contextual-registration dance entirely.
2. **Ship a baseline serializers module** — Keliver publishes a
   `KeliverDefaultSerializers` module covering all schema-types enums
   it ships, integrators add it to their own module. Reduces friction
   but still requires integrators to register their own additions.

Option (1) is the right fix.

</details>

---

### U11. `ZiplineService` methods with `(T) -> Unit` lambda parameters silently fail at runtime

**Severity:** high (build succeeds, `zipline.take<T>` returns
non-null-but-broken proxy, every method call is a silent no-op).
**Origin:** HANDOVER.md gotcha #11.
**Mitigation shipped in Keliver `1.0.0-caliclan.4`:** the
`dev.keliver.zipline-shapes` Gradle plugin (in
`keliver-gradle-plugin`). Adopters apply it to any module that
declares `ZiplineService` interfaces:

```kotlin
plugins {
    id("dev.keliver.zipline-shapes")
}
```

The plugin auto-registers a `validateZiplineServiceShapes` task that
scans every `.kt` file under `src/`, fails the build with a clear
message pointing at this entry, and hooks into the `check`
lifecycle so it runs on every CI pass. Replaces the per-app inline
Gradle task that ServerDrivenUI used to ship — adopters now get the
check for free, no copy/paste.

The root cause is still upstream in Zipline's compiler plugin (which
accepts the bad signature shape but produces a runtime-broken proxy);
this lint just prevents the bad shape from ever reaching that code
path.

**Symptom.** Defining a `ZiplineService` interface method with a
function-typed parameter compiles fine. The host's `bind<T>` succeeds.
The guest's `take<T>(name)` doesn't throw — it returns a non-null proxy.
But the proxy's first method call silently no-ops; the host method body
never runs. Subsequent calls fail the same way. There's no exception
visible to the guest (the actual proxy-construction failure happens
before the host-console polyfill is installed, so the error println
goes to a dropped Zipline stdout).

**Reproduce.**
```kotlin
interface HostSnackbar : ZiplineService {
    fun showWithResult(message: String, onResult: (Boolean) -> Unit)
    //                                  ^^^^^^^^^^^^^^^^^^^^^^^^^^
    //                                  function-typed param → silent proxy
}
```

Host implements + binds normally. Guest calls
`HostSnackbarBridge.instance?.showWithResult("Saved", { ok -> … })`.
Host body doesn't fire. No log line.

**Cause.** Zipline marshals values across the QuickJS boundary in
exactly two flavors:
1. `@Serializable` values, or
2. `ZiplineService` proxies.

A raw function type is neither. Build succeeds because the Kotlin
compiler accepts the signature; the Zipline runtime proxy construction
fails before the guest's first call but the failure is unobservable.

**Workaround in place.** Replace the lambda parameter with a dedicated
`ZiplineService` callback type:

```kotlin
interface SnackbarResultCallback : ZiplineService {
    fun onResult(actionPerformed: Boolean)
}

interface HostSnackbar : ZiplineService {
    fun showWithResult(
        message: String,
        callback: SnackbarResultCallback,  // ← ZiplineService, not lambda
    )
}
```

The guest wraps the user's lambda in an anonymous `SnackbarResultCallback`
impl. The host calls `callback.onResult(...)` then `callback.close()`
exactly once (or the proxy leaks — `serviceLeaked` warning surfaces).

See `RealHostSnackbar` in `composeApp/Protocol.kt` for the canonical
shape.

**Upstream fix.** Zipline's compiler plugin should detect function-typed
parameters / returns on a `@interface ZiplineService` and either
(a) auto-generate the callback service wrapping at the boundary, or
(b) emit a build-time error so integrators see the rejection upfront
rather than discover it through a silent runtime no-op.

---

### U7. ~~`TreehouseApp.Spec` services held as anonymous inline references get GC'd~~ — FIXED in Keliver `1.0.0-caliclan.3`

**Status:** Fixed in commit `<TBD-keliver-hash>` via
`TreehouseApp.Spec.retain()`. The `val`/`lateinit var` workaround
documented previously still works; `retain()` is just the cleaner
shape when the service is an inline anonymous object.

**Use:**
```kotlin
val spec = object : TreehouseApp.Spec<…>() {
    override suspend fun bindServices(treehouseApp, zipline) {
        zipline.bind<HostConsole>("console", retain(object : HostConsole {
            override fun log(message: String) = println(message)
        }))
    }
}
```

`retain(service)` returns the service unchanged but adds it to an
internal strong-ref list on the Spec. Equivalent semantics to holding
the service as a `val` field of the Spec, but easier to remember when
you're tempted to inline an anon object.

Historical entry preserved below for context.

<details>
<summary>Original entry</summary>

**Severity:** medium (documented in code as "gotcha #6", but trips
every new integrator on the first try).

**Symptom.** Inline `bind` such as
`zipline.bind<HostConsole>("console", object : HostConsole { … })`
binds successfully, then the first guest call to the service errors
with `no such service (service closed?)`.

**Cause.** Keliver's leak detector logs `serviceLeaked` events
("invoked when a service is garbage collected without being closed").
The anonymous instance becomes GC-eligible the moment `bindServices`
returns; the host's underlying weak reference gets cleared before the
guest's first call.

**Workaround (still valid).** Hold each service as a `val` or
`lateinit var` property of the `Spec` (its lifetime survives the GC
pressure that anon instances don't):

```kotlin
val spec = object : TreehouseApp.Spec<…>() {
    private val hostConsole = MyHostConsole()   // ← strong ref
    private lateinit var hostSnackbar: RealHostSnackbar

    override suspend fun bindServices(...) {
        zipline.bind<HostConsole>("console", hostConsole)
        hostSnackbar = RealHostSnackbar(...)
        zipline.bind<HostSnackbar>("snackbar", hostSnackbar)
    }
}
```
</details>

---

### U12. `AppService` subinterfaces need a hand-rolled `Adapter` — Zipline IR plugin can't generate one

**Symptom.** First-launch of any Keliver app crashes at QuickJS
load time with:

```
codeLoadFailed: Constructor 'Adapter.<init>' can not be called:
  No constructor found for symbol 'your.pkg/YourAppService.Companion.Adapter
    .<init>|<init>(kotlin.collections.List<kotlinx.serialization.KSerializer<*>>;
    kotlin.String){}[0]'
```

The error fires on `Spec.create { zipline.take("app") }` even though
the Zipline + kotlinSerialization plugins are correctly applied to
the module that defines the service interface. Bundle download,
parse, and `mainFunctionStart`/`End` all succeed; the failure is
at the `take` step where the host expects to find a generated
adapter class on `YourAppService.Companion`.

**Root cause.** [Zipline issue #765](https://github.com/cashapp/zipline/issues/765).
The Zipline IR plugin **cannot** auto-generate `ZiplineServiceAdapter`
classes for interfaces that transitively extend `ZiplineService`
through Keliver's `AppService`. The class doesn't get emitted with
the constructor shape that Zipline's loader expects at link time;
the IR linker rejects it.

The `AppService.kt` source ([keliver-treehouse](https://github.com/waliasanchit007/keliver/blob/main/keliver-treehouse/src/commonMain/kotlin/dev/keliver/treehouse/AppService.kt))
even calls this out:

> Note that due to a Zipline limitation it's necessary for
> implementing classes to declare a direct dependency on
> [ZiplineService]. https://github.com/cashapp/zipline/issues/765

But that comment understates the impact — both the *interface
declaration* and the *consuming host's take site* hit this. The
interface needs a manual `Adapter`, not just the impl.

**Workaround.** Hand-roll the adapter. The pattern, from
a hand-rolled adapter (the sample has since moved to the generated
`GeneratedSampleAppServiceAdapter` with a companion-object wrapper, in
`sample/shared/.../SampleAppService.kt`):

```kotlin
@file:Suppress(
  "INVISIBLE_MEMBER", "INVISIBLE_REFERENCE",
  "CANNOT_OVERRIDE_INVISIBLE_MEMBER", "EXPOSED_SUPER_CLASS",
  "EXPOSED_PARAMETER_TYPE", "EXPOSED_FUNCTION_RETURN_TYPE",
)
package your.pkg

import app.cash.zipline.internal.bridge.OutboundCallHandler
import app.cash.zipline.internal.bridge.OutboundService
import app.cash.zipline.internal.bridge.ReturningZiplineFunction
import app.cash.zipline.internal.bridge.ZiplineServiceAdapter
import app.cash.zipline.ziplineServiceSerializer
// ...

internal open class ManualYourAppServiceAdapter(
  override val serializers: List<KSerializer<*>>,
  override val serialName: String = "your.pkg.YourAppService",
) : ZiplineServiceAdapter<YourAppService>() {
  override val simpleName: String = "YourAppService"

  override fun ziplineFunctions(
    serializersModule: SerializersModule,
  ): List<ZiplineFunction<YourAppService>> {
    // One ReturningZiplineFunction per method on the interface.
    // Function ids are positional — match the order in outboundService below.
    // ...
  }

  override fun outboundService(callHandler: OutboundCallHandler): YourAppService {
    return object : YourAppService, OutboundService {
      override val callHandler: OutboundCallHandler = callHandler
      // override every method with `callHandler.call(this, N)` where N matches
      // the position in ziplineFunctions() above.
    }
  }
}
```

Then on the interface itself:

```kotlin
interface YourAppService : AppService {
  fun launch(): ZiplineTreehouseUi
  // ... your other methods

  companion object {
    internal class Adapter(
      serializers: List<KSerializer<*>>,
      serialName: String,
    ) : ManualYourAppServiceAdapter(serializers, serialName)
  }
}
```

When you add a new method to `YourAppService`, add a matching
`ReturningZiplineFunction` block in `ziplineFunctions(...)` AND a
delegating override in `outboundService(...)`. The call-id-to-position
mapping must match between the two.

**Real-world examples.**

- [`sample/shared/.../SampleAppService.kt`](../sample/shared/src/commonMain/kotlin/dev/keliver/sample/shared/SampleAppService.kt)
  — today's shape: the generated adapter plus the companion-object
  wrapper (the hand-rolled ~95-line adapter it replaced is in git history).
- ServerDrivenUI's `ManualSduiAppServiceAdapter` — same pattern,
  same surface (because `SduiAppService` doesn't add methods
  beyond what AppService requires).

**Cost to adopters.** Down from ~95 LoC + 7-entry `@file:Suppress`
to **~5 LoC + zero `@file:Suppress`** as of Keliver caliclan.5 via
the [`keliver-treehouse-codegen`](../keliver-treehouse-codegen/)
KSP processor + [`@KeliverAppService`](../keliver-treehouse/src/commonMain/kotlin/dev/keliver/treehouse/KeliverAppService.kt)
annotation. Adopter writes a single companion-object wrapper:

```kotlin
@KeliverAppService
interface MyAppService : AppService {
  fun launch(): ZiplineTreehouseUi

  companion object {
    internal class Adapter(
      serializers: List<KSerializer<*>>,
      serialName: String,
    ) : GeneratedMyAppServiceAdapter(serializers, serialName)
  }
}
```

The 5-line companion wrapper is the only piece KSP can't generate
— Zipline IR looks up `<Interface>.Companion.Adapter` by name at
code-load time, and KSP can't inject members into an existing
companion. The full ~70-line adapter body (function table +
outbound proxy + serializer routing) lives in
`GeneratedMyAppServiceAdapter`, generated automatically.

**Keliver-side helper (shipped).** Two complementary pieces:

1. **`KeliverAppServiceAdapter<T>` runtime helper** (caliclan.5,
   in `keliver-treehouse`) — base class + helper functions that
   cut the manual workaround from ~95 to ~70 LoC for adopters
   who want to hand-roll the adapter. Documented below.

2. **`@KeliverAppService` + `keliver-treehouse-codegen` KSP
   processor** (caliclan.5) — emits `Generated<Name>Adapter`
   automatically. Adopter writes ~5 lines instead of ~70.

   **Required adopter config — KSP must be on the `-2.0.x` API
   line.** The codegen module is built against KSP 2.0. Using a
   `-1.0.x` KSP version triggers the misleading config-time
   error `ksp-<v>-1.0.x is too old for kotlin-2.3.10`. Known
   working: `2.1.20-2.0.1` (against Kotlin 2.1.x),
   `2.2.0-2.0.2` (against Kotlin 2.2.x). DevoStatus migration
   to this processor surfaced this requirement; without
   matching the API line the adopter sees the misleading
   error message rather than the actual incompatibility.

**Reference snippet (manual variant, for context).** Adopters
typically don't need this anymore — use the KSP processor above.
The manual shape stays documented because the KSP processor's
generated output is itself a `KeliverAppServiceAdapter<T>` subclass,
so adopters reading the generated source see exactly this pattern:

```kotlin
@file:Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")
package your.pkg

import dev.keliver.treehouse.KeliverAppServiceAdapter
import dev.keliver.treehouse.KeliverOutboundCallHandler
import dev.keliver.treehouse.KeliverOutboundService
import dev.keliver.treehouse.keliverReturningFunction

internal open class MyAppServiceAdapter(
  serializers: List<KSerializer<*>>,
  serialName: String = "your.pkg.MyAppService",
) : KeliverAppServiceAdapter<MyAppService>(serializers, serialName) {
  override val simpleName = "MyAppService"

  override fun ziplineFunctions(
    serializersModule: SerializersModule,
  ): List<ZiplineFunction<MyAppService>> = listOf(
    keliverReturningFunction<MyAppService>(
      id = "launch",
      signature = "fun launch(): dev.keliver.treehouse.ZiplineTreehouseUi",
      resultSerializer = ziplineServiceSerializer<ZiplineTreehouseUi>(),
      call = { it.launch() },
    ),
    // ...one keliverReturningFunction(...) per method on the interface
  )

  override fun outboundService(
    callHandler: KeliverOutboundCallHandler,
  ) = object : MyAppService, KeliverOutboundService {
    override val callHandler: KeliverOutboundCallHandler = callHandler
    override fun launch() = callHandler.call(this, 0) as ZiplineTreehouseUi
    // ...one override per method on the interface; call IDs are positional
  }
}
```

The remaining two `@file:Suppress` entries cover Kotlin's
visibility check at the use sites for `KeliverOutboundCallHandler`
and `KeliverOutboundService` — those typealias to Zipline's
`internal` types, which Kotlin checks at every reference (the
file-level Suppress can't be hoisted into the alias itself). This
is the smallest possible adopter footprint until Zipline #765
ships upstream.

**Future work.** Upstream resolution of [Zipline #765](https://github.com/cashapp/zipline/issues/765) —
once Zipline's IR plugin generates adapters for `AppService`
subinterfaces directly, the `@KeliverAppService` annotation +
companion wrapper become redundant. Keliver can then deprecate
the codegen module without breaking adopter code (the annotation
becomes a no-op).

**Owner.** Keliver. Helper + KSP processor shipped in caliclan.5;
adopter pain effectively eliminated.

---

### U8. Host `ZiplineService` method bodies execute on the Zipline dispatcher, not Main — UI touches silently no-op

**Severity:** high (silent failure on Android, possible crash on iOS K/N).
**Counterpart to gotcha #12** in `docs/HANDOVER.md`, which documents the
*outbound* direction. This entry covers the *inbound* direction.

**Symptom.** A guest call to a host `ZiplineService` method routes correctly
(host log line fires with the expected arguments) but the host-side side
effect — `NavController.navigate(...)`, `viewModel.someState = ...`, etc. —
never takes effect. The UI just doesn't react. There's no exception, no
warning. The handler runs to completion and exits silently.

**Reproduce.** Define any guest→host service whose method body touches the
UI or Compose state:

```kotlin
interface HostNavigator : ZiplineService {
    fun onItemSelected(id: String)
}

private class RealHostNavigator(
    private val navController: NavController,
) : HostNavigator {
    override fun onItemSelected(id: String) {
        Log.d("MyApp", "onItemSelected($id)")  // ← fires
        navController.navigate("detail/$id")    // ← silent no-op
    }
}
```

The log line appears. The navigation doesn't happen. The user sees nothing.

**Cause.** Zipline runs the host method body on its own thread-confined
dispatcher (the QuickJS thread, `treehouseApp.dispatchers.zipline`).
`NavController.navigate` requires the Main thread, as does any Compose
`MutableState` mutation. Calling them off-Main is a known Android
silent-failure pattern.

JVM-backed Zipline (Android) tolerates the wrong-thread state mutation
quietly. iOS Kotlin/Native may crash (we haven't reproduced this one on
iOS yet, but the symmetric outbound case in gotcha #12 does).

**Workaround in place.** Take a `CoroutineScope` AND the UI dispatcher
in the service's constructor, launch the side effect onto UI:

```kotlin
private class RealHostNavigator(
    private val scope: CoroutineScope,
    private val uiDispatcher: CoroutineDispatcher,  // ← TreehouseApp.dispatchers.ui
    private val navController: NavController,
) : HostNavigator {
    override fun onItemSelected(id: String) {
        Log.d("MyApp", "onItemSelected($id)")
        scope.launch(uiDispatcher) {
            navController.navigate("detail/$id")
        }
    }
}
```

Pass `activity.lifecycleScope` (Android) or a Main-dispatcher scope
(iOS) for `scope`, plus `treehouseApp.dispatchers.ui` for the
`uiDispatcher`. This is the *symmetric pair* to gotcha #12: the inbound
host method needs UI, the outbound guest-proxy call needs the Zipline
dispatcher.

> **Tip.** Prefer `treehouseApp.dispatchers.ui` over reaching for
> `Dispatchers.Main` directly. On Android JVM the two are equivalent,
> but on iOS K/N `dispatchers.ui` is the platform's UI dispatcher
> wrapped in a way that plays nicely with Keliver's threading model.
> See `TreehouseDispatchers` in keliver-treehouse-host — `ui` is
> already public API.

Because the dispatcher only exists after `bindServices` is called with
a `treehouseApp` reference, services that need it have to be
constructed inside `bindServices` (or capture the dispatcher later via
`lateinit var`). DevoStatus's `RealHostQuoteNavigator` +
`RealHostExploreNavigator` show the lateinit-var-in-Spec pattern.

**Upstream fix options.** Two ranked by impact:

1. **`@MainThread` annotation honored by Zipline codegen** — let the
   integrator mark a service method as needing UI, and the generated
   host stub does the dispatch hop. Lowest-friction; integrator never
   has to remember the threading rule.
2. **Doc + lint** — at minimum, surface this in `USAGE.md` next to
   gotcha #12 so the two directions appear as a pair. (`dispatchers.ui`
   exposure was option 2 from a previous version of this entry — it's
   already shipped in Keliver `1.0.0-caliclan.2`; the original entry
   was written before `TreehouseDispatchers.ui` was discovered.)

**Real-world incidence.** Bit DevoStatus's "Tap to create status"
button on the Quotes tab — `HostQuoteNavigator.onQuoteSelected` fired
on every tap, the host's callback received the right ID, but
`navController.navigate(...)` did nothing. Took a logcat audit to
confirm the call was reaching the host before realizing it was a
threading bug rather than a wiring bug.

---

## Actionable here

### U58. `AnnotatedString`: the wire is final for 0.5.0; the differences from Compose are recorded (found 2026-12-09, MS4-49; ruled 2026-12-25)

**The maintainer's ruling, 2026-12-25:** "The AnnotatedString wire is final for 0.5.0: it carries every field Compose has, except those listed below, a
later field is a new top-level key, and D1's strings are read back by a test." D1 is
`keliver-compose-core-composeui/src/jvmTest/resources/released/released-strings.jsonl`, read by `ReleasedStringsTest`.

`Text(AnnotatedString)` and `BasicText(AnnotatedString)` with `buildAnnotatedString`, span styles, `LinkAnnotation.Url` and
`Clickable` (with their listeners in the guest) and `InlineTextContent` are built (docs/COMPOSE_GENERATOR_DESIGN.md §38). What
differs from Compose, each a compile error or a documented difference, not a silent one:

- **Hand mirrors, now with every field (MS4-49b, 2026-12-13).** `SpanStyle` and `ParagraphStyle` carry every field Compose
  has, in Compose's order with Compose's defaults, and `merge`/`plus` (guest side, Compose's result: the tests compare what
  the host reads of `a.merge(b)` with Compose's own `merge` of what it reads of each, for 49 span pairs and 16 paragraph
  pairs). What still differs, each a compile error or documented here, not silent:
  - **`platformStyle` carries no field.** `PlatformSpanStyle`, `PlatformParagraphStyle` and `PlatformTextStyle` are empty
    mirrors (`Default`); the key crosses as `{}` and the host passes Compose's own `PlatformSpanStyle.Default` /
    `PlatformParagraphStyle.Default`, so the host's value equals native's for the only value a guest can build. What a guest
    cannot name (Compose's platform fields are different classes on Android, iOS and the desktop) is not reachable.
  - **The wire's shape is frozen at 0.5.0** (§38): a later field is a new top-level key. A 0.5.0 host reports (once) a newer
    guest's unknown enumeration code, an extra key inside an object value, an extra element of an array value and a
    non-empty `platformStyle`, and still draws the rest. A value Compose or the platform shader THROWS on (a gradient of
    fewer than two colours, colours and stops of different number, a non-positive radial radius) skips its annotation alone,
    reported; the guest's `LineHeightStyle.Alignment` and `ParagraphStyle` line height have Compose's own checks, with its
    exception type. Anything native Compose draws passes through (the maintainer's ruling: match Compose): a negative or NaN
    shadow blur and a negative stroke width or miter are drawn as the platform draws them. Lower confidence: that a NaN blur
    does not throw on every platform was not run; if one does, that span fails natively too.
  - **`SpanStyle.alpha` of a colour span is its colour's alpha** (Compose's; NaN with no colour or brush). It is not on the
    wire: only a gradient's `alpha` is.
  - **Infinity and NaN on the wire.** A gradient writes a non-finite coordinate as null, a `Dp` an infinity as `"inf"` or `"-inf"`; a `Shadow`,
    `TextGeometricTransform`, `Stroke` or `alpha` float, and a length inside padding, a corner, a grid's cells or a page size,
    writes a non-finite value as the JSON `Infinity`/`NaN` literal, which a guest's JavaScript turns into null, so the host
    draws the value's harmless form and reports it (not exercised by a test), and
    an explicitly set `BaselineShift.Unspecified` is dropped on the wire, so its round trip is not `==`. Recorded, not
    changed (no guest builds these).
  - **A gradient `Brush` is parsed on every composition** of the span that holds it (`BrushCodec.parts`); strings are small,
    so no cache is kept (a wire is read once per distinct value; the colours resolve each composition).
  - **The hand `TextStyle` is complete (review round).** Every field Compose's has, with `copy`, `merge`, `plus`,
    `toSpanStyle`, `toParagraphStyle` (§38). The portal's ingest recognizes only the first nine arguments of `TextStyle(…)`
    (the rest stays RawCode), and `ComposeValues.spellTextStyle` ends in `else -> error(k)`, so a write-back value that
    carried a newer key would throw instead of being refused (the editor cannot produce one today). The ingest half is done
    since (PR #522; ROADMAP, "TextStyle's remaining fields in the ingest"), and the prototype host that read only nine is
    deleted (MS4-40 S5). Unknown keys inside a text style's `set` are reported by the host as an annotated
    string's are. Compose's public field-wise `TextStyle.merge(color = …, fontSize = …, …)` overload is not mirrored (a
    compile error in the guest, not a silent difference).
  - **`Stroke(pathEffect = …)`** is Compose's since design §45.6 (review of #573): `PathEffect` is one class; corner, chain and (design §46b, values level 4) dash cross; a dash inside a text style's `drawStyle` is still refused (the frozen wire has no slot).
  - **A gradient `Brush` is its description, not a `ShaderBrush`.** `SolidColor` and the factories `linearGradient`,
    `horizontalGradient`, `verticalGradient`, `radialGradient`, `sweepGradient` (each with its `colorStops` and `colors`
    overloads) are mirrored; `Brush.intrinsicSize`, `ShaderBrush` and `ImageShaderBrush` are not. A coordinate that is
    infinite (a gradient's default end, the default radius) crosses as JSON null. A `SolidColor` brush is a colour, as in Compose.
  - **`LineBreak` is its three presets** (`Simple`, `Heading`, `Paragraph`, plus `Unspecified`): Compose 1.12's strategy,
    strictness and word-break parts are not public API, so `LineBreak(strategy, strictness, wordBreak)` is not mirrored.
  - **`LocaleList` and `Locale` are made from tags** (`Locale(languageTag)`, `LocaleList("ja-JP, en")`), or are the device's
    (`Locale.current`, `LocaleList.current`, `LocalLocale`, `LocalLocaleList`: design §47). `Locale.platformLocale` is not
    mirrored. A guest cannot provide a locale or a layout direction (`LocalLayoutDirection provides …` is a compile error with the reason).
  - **Fields whose effect depends on the font or the engine** draw what native Compose draws on the same host: `fontSynthesis`,
    `fontFeatureSettings`, `localeList`, `hyphens` and `textMotion` are not asserted to change a pixel with the test
    fonts (the pixel gate holds, 0 differing, and what the host reads is asserted equal to Compose's value).
  - **A `Color` in a gradient or a shadow may be a theme reference** (it resolves on the host, each composition, as a span's colour does).
  Still missing: the rest of the list below (`Bullet`, `mapAnnotations`, the text-field and semantics uses).
- **A listener runs a message after the tap.** The host sends the link's id; Compose's handler has returned by then
  (K13: nothing the listener returns could cross). A `Url` link with a listener does not open its URL (as natively).
- **The listener table is the last composition's.** A tap on a link of a string the guest has just replaced (before the
  host applied the new wire) can run the listener now at that id; the host's next frame carries the new wire. Remedy, guest
  only and no wire change (the host treats ids as opaque): give each string version its own id range and drop a tap that
  carries an old id.
- **A `Url` listener opens the URL through the host (fixed by the platform locals, design §45.8).** Compose's usual pattern (a
  listener that logs, then calls `LocalUriHandler.current.openUri`) compiles in the guest now: `openUri` is a command to the
  host's own `LocalUriHandler`, so it runs a message after the tap (as the listener does) and an app's link allow-list applies.
  A `Url` with no listener is opened by the host as before.
- **Other uses of `AnnotatedString` do not cross.** A text field's `value`, `Modifier.semantics { text = … }`, `drawText`,
  `AnnotatedString.mapAnnotations`, `toUpperCase` and `toLowerCase` on one, `Bullet` and `withBulletList`, and `Text`'s
  `onTextLayout`: error stubs (or missing) with the usual message.
- **The editor reads none of it.** A screen that builds an `AnnotatedString` is RawCode in the editor (MS4-29's list).

### U57. Per-frame value lambdas: what slice 1 of the binding leaves — OPEN, KNOWN DIFFERENCE (found 2026-12-09, MS4-51b slice 1)

`LinearProgressIndicator(progress = { … })`, `CircularProgressIndicator(progress = { … })`, `Modifier.offset { … }` and
`Modifier.absoluteOffset { … }` take the lambda; the guest probes it and the host evaluates its form each frame
(COMPOSE_GENERATOR_DESIGN.md §37). What still differs from native Compose:
- (Fixed in the review round of #422, recorded for the next reader.) The progress gate's 2 differing frames of 31 (352 ms:
  11 pixels, 400 ms: 33) were the test's, not the binding's: native and guest were drawn 200 px apart in one window, and
  Skia rasterises an arc's edge pixels by its window position. `nativeArcsTwoHundredPixelsApartDifferOnTheirOwn` draws
  native Compose against itself 200 px apart and gets exactly those frames and counts; drawn at the same position (two
  sessions), the gate is 31 frames, 0 differing, on the JVM and the iOS simulator.
- **An unrecognised form throws only in a debug build** (the maintainer's ruling, 2026-12-09): a host that declares
  `keliver.animationAudit@1` (debug builds) has `PerFrameLambdaException` thrown at the composition; any other host gets
  the value at rest as a constant (no animation) and one report through `AnimationMismatches`. The build is the host's
  for every refusal, whatever the lambda reads (a remote field only, a plain `var`, a write; fixed after the verify review
  of #422): a widget stub (`LinearProgressIndicator(progress = { … })`) reads the host's features and throws there; a
  `Modifier.offset { … }` is made outside a composable call, so its refusal is thrown (or reported) by the widget stub the
  modifier is passed to, in the same composition: precisely, the NEXT stub to compose after the modifier is made, which
  is usually that one but not always (a wrapper composable may compose another stub first), and only a stub that calls
  `rememberModifierEvents` settles it (all generated stubs and, since the lows batch of 2026-12-13, `Shimmer`; one that
  never composes afterwards leaves the refusal unsettled). A modifier made outside any composition waits for the next
  widget stub. The debug-build sampled check is built since slice 2b (design §37.2): in a host that declares `keliver.animationAudit@1`, a remembered probe is probed AGAIN on its first reuse and every 16th after, and a form that differs from the one the host holds is reported through `AnimationMismatches` (never thrown: it runs in a recomposition that changed nothing). It is guest-side: it compares the guest's re-probe with the form the guest sent, not with a value the host reports back (that needs a new host-to-guest event; costed in §37.2), and it runs only when the stub is reused (a plain `var` that changes while nothing recomposes is found at the next recomposition). Since the remainder (design §37.3) it covers `graphicsLayer {}` blocks too (`PerFrameLayerSampler`: the first composition of the call site and every 16th, same guest-side comparison). For a remote per-frame input (`progress = { state.progress }`) it compares `in`, `out` and `ctor` and leaves the form's value at rest out: that is the newest value the host reported, which nothing observes and which changes by design (review of #471). `Modifier.offset { … }` is made outside a composable call, so its stub passes no build: the sampled check's flag is settled by the widget stub the modifier is passed to, as a refusal is (`settlePerFrameRefusals`), with the same limit: only a stub that calls `rememberModifierEvents` settles it.
- **Slice 2b (design §37.2).** `graphicsLayer { alpha / translationX / translationY / scaleX / scaleY / rotationX / rotationY / rotationZ = … }` follows an animated value per frame (a version-2 `Layer:` form inside the block's command array; a setter set to a constant stays a recorded command; every other setter stays recorded and does not follow). A host that does not know the form command skips it and reports once: the layer then keeps the value at rest. `Density`'s `toPx`, `roundToPx`, `toDp` work inside `offset { }` at the host's density (`UiConfiguration.density`); `fontScale` and the `sp` conversions do not compile (they are `@Deprecated(level = ERROR)` members of the guest's `Density` with Keliver's message: the guest does not know the host's font scale). **Two animated values in one `graphicsLayer {}` block throw in a debug host** (review of #471): a fade plus a slide (`alpha = fade.value; translationX = slide.value`), or two values of one `updateTransition`, is the commonest `graphicsLayer` pattern and the layer follows ONE host value (`TWO_INPUTS`, "it reads two host values (…). A per-frame lambda may follow one host value"). In a debug host (`keliver.animationAudit@1`) the composition throws `PerFrameLambdaException` with that message; in a release host the layer keeps its value at rest and one report is made, so nothing animates. Workaround: one `Modifier.graphicsLayer {}` per animated value (they compose), or combine the targets in guest state and animate the result. Follow-up, costed: one form command per input (the probe perturbs one input at a time with the others at rest, groups the setters by the input they follow, refuses a setter that follows two; the host replays each form command in turn): about 1 day with a gate (guest probe 0.5 day, host loop 0.1 day, gate and tests 0.4 day). **Probe cost of a layer block** (review of #471): the 62 ms below is one PROBE, not a frame, but a probe is a cost to name. A `graphicsLayer {}` block is probed once when it first composes and, if it read `size`, once more at the host's size report (a block that did not read `size` is no longer recorded again at the report: `RecordedBlock`, since the review of #471), plus one probe per caller recomposition that makes a new block instance (a block capturing a value that changed). By the Mac ≈ A12/12 profile (guest-profile findings, PR #252) one 62 ms probe is about 0.75 s on the A12, so a screen with a size-reading layer block spends about 1.5 s of guest time at open, and a layer block in a list item is probed per item. The recording is kept per `RecordedBlock` (a `derivedStateOf`, re-run only when a state the block read changes), but the layer form is not kept in `PerFrameCache` and `PerFrameBudget` does not count layer re-probes (a layer block that re-probes every frame is not reported). Costed follow-up: keep the form in `PerFrameCache` keyed like a lambda and count it in `PerFrameBudget`, 0.25 day; the fit-snap early exit below applies to it too. **The probe's density is the guest's view of the host's**: a subtree the host gives its own `LocalDensity` is not seen. `absoluteOffset()` with no arguments now reaches Keliver's message. **Probe time in QuickJS** (2026-06-04 engine, this Mac, median of 50): pass-through 1.0 ms, `p * 0.3f + 0.1f` 19.6 ms, lerp 19.3 ms, clamp 4.7 ms, rounded offset 3.7 ms, a layer block with three followed setters 62 ms (1 833 lambda calls). The affine cases cost ~18 ms more than the pass-through at the same 230 calls: the fit's snap (25 candidates, each checked against every probe in emulated `Float`) is the cost; an early exit when the unsnapped fit already reproduces every probe bit for bit is the obvious saving (done since design §37.3: a fit that is already exact skips the other 24 candidates; a fit that is not still searches, so those figures are the worst case). A phone's time is not measured.
- **Silent wrong pixels, by design of the probe** (review of #422): a lambda that is wrong only between probe points (a
  narrow branch or spike that is continuous where probed), that depends on inputs beyond about ±2^24, or that overflows
  an `Int` in its own arithmetic draws the probed form without an error. A plain `var` changed after probing likewise.
- **A listed field read outside a per-frame lambda is reported** (design §37.3): `val p = state.progress` in a body, or in an
  event handler, is an ordinary observed read, so the host reports the field to the guest on every change while it moves. Said once per
  message in every build (`AnimationMismatches`), naming the field. The read is legal; it is only the cost the binding avoids.
- **Side effects outside snapshot state run 230–440 times per probe** (a log line, a counter, analytics), with no error;
  snapshot writes are refused. Every message says so.
- **Probes are remembered since slice 2a** (design §37.1): a lambda instance's form is a `derivedStateOf` keyed on the
  states it read, so a recomposition that changes none of them costs no probe (`recompositionsThatChangeNothingDoNotReprobe`).
  What still costs a probe: a NEW lambda instance (one that captures a value that changed: the Compose compiler
  remembers a lambda only while its captures are stable and equal), a changed spec or label of its animated input, and a
  refused lambda (never remembered, so its report is not lost). The cache keeps the 256 most recently used lambdas. A
  call site (the lambda's class) whose remembered probe runs again more than 30 times within one second (the guest's
  monotonic clock) reports once, naming its parameter text (`PerFrameBudget`); a new instance is a first probe and does not
  count. (On Kotlin/JS, the production guest, every function has the same class, so call sites pool into one budget:
  two sites that each re-probe 16 times a second report together. Since design §37.3 the key also holds the generator's
  site text, so two different STUBS (`LinearProgressIndicator(progress = …)`, `Modifier.offset { … }`) no longer pool; two literals
  passed to the SAME stub still do on Kotlin/JS, because the generator cannot see the user's literal. On EVERY platform the budget is keyed on the class, so all live instances of one literal share it: a grid
  of 31 or more items, each with `offset { if (editing) … }`, re-probes every instance on one guest-state change and
  gives a false "changes every frame" report. And a gap: a caller that recomposes every frame with a lambda capturing a
  changing guest value makes a new instance each frame; each is a first probe, never counted, so the costliest pattern
  escapes the budget. Both are accepted for 0.5.0: the report is a release-build signal, not an attribution.)
  **No longer before the first frame (0.5.1, design §37.6):** a release build sends the value at rest first and probes one lambda per
  frame after it. Still before the frame: a lambda over a scroll, a drag or an infinite animation, and a screen that is being prepared. Still
  open: one lambda's probe is one piece, so a tap in that frame waits for it. **Its time (design §37.5, 2026-12-22): on QuickJS on this Mac a first probe is 1 ms (a pass-through) to 64 ms (a
  three-setter layer block over three values) and 44 to 57 ms for a rounded offset over two values (before the work of §37.5:
  20, 121, 57 and 142 ms for the four that cost most; the A12 is about 12 times slower, so 0.7 s and 0.5 to 0.7 s now), measured
  against 8 ms on the Mac for the 100 ms per call of the A12 bar; the first probe of a FRESH engine measured the same, 1.4 to 61 ms.**
  Since §37.5 a form the guest has recognised is remembered by what the lambda is and VERIFIED against it, on the full recognition's
  own points (one input: its ladder, gap checks and usual points; two and three: the grid and each input's ladder), on the next open
  (1.3 to 6.6 ms on the Mac, 16 to 79 ms estimated on the A12), so only the FIRST open of a launch pays; for 0.5.0 NF5's preparation
  fills the memo before the tap (no new code), and an open nothing prepared pays after its first frame since 0.5.1 (§37.6). The memo's key holds the stub's site text, which is the SAME for every call of one API in the app (it does not tell two call
  sites apart); the verification does. What a remembered form still cannot see that a full recognition would: for one input, nothing
  (the same points); for two and three inputs, a lambda that matches the form on the grid and on each input's axis but differs off
  them between grid points gets the remembered form (a debug build's sampled check probes in full and reports it). The k search of a
  rounded two-input offset (`shiftedProducts`) may settle on a different `k` than before §37.5 for a lambda outside the nine harness
  cases, inside the same tolerance (§37.5 (a)).
  The A12's own time for these forms is still with the A12 run. **A write a `derivedStateOf` cannot see** (Compose's
  own included): a state written straight into the global snapshot that created it, before that snapshot advances,
  overwrites its record in place. The normal guest paths advance it first (a composition takes a mutable snapshot; the
  recomposer applies the global snapshot before it checks derived states; events, effects and `snapshotFlow` collectors
  write before one of those). Two narrow ways remain: a BACKWARDS write in composition (the body writes a state created in
  the same composition after a stub read it; Compose's lint warns about it), and a `Modifier.offset { … }` built outside
  composition (an event handler or an effect) with two writes in one epoch and a read between them. The unit tests write
  through a mutable snapshot, as a guest does.
- **A host widget removed while the guest's object lives draws `fb`.** A `SwipeToDismissBox` that leaves while its
  hoisted `state` is still read by a bar elsewhere: natively the bar keeps the last `progress`; here its form draws the
  probe-time value at rest (often 0), because a per-frame field never re-probes. Rare; no report. A form whose id no widget
  in THIS root has registered (another root's object is never consulted) draws `fb` the same way.
- **A widget that appears mid-animation starts at the target.** Each host widget runs its own copy of the input's
  animation (as MS4-20's animated parameters do: a first composition's `animate*AsState` starts at its target), so an
  indicator or offset that enters while the guest's animation is running, or a lambda that starts reading the value
  mid-way, shows the target where native Compose shows the value in flight.
- **A rounded component may be one pixel off** where the exact value is within 4 ULPs of a half (`roundToInt()` of a
  fitted line: the probe test measured 9 of 6 002 inputs for `-120x + 24.4`). The gate's frames never land there.
- **`Density` has no members in the guest**: `offset { IntOffset(8.dp.roundToPx(), 0) }` does not compile; write pixels.
- **The guest probes in its engine's arithmetic**: on Kotlin/JS a `Float` is a double until its bits are taken, so the
  probed values follow the guest's double arithmetic, not native `float32`. On Node, `p * 0.3f + 0.1f` (one rounding in
  the lambda, two in the host's `Float` multiply and add) differs from the lambda by an ULP at 1 431 inputs of the dense
  sweep, within the tolerance; the snap still chose `0.3f` and `0.1f`, so the host computes what native Compose computes
  and the ULP is the guest's own. The QuickJS check (the remainder) measures it on the guest's engine.
- **The editor reads a per-frame lambda as RawCode** (`PerFrameIngestTest`): the screen round-trips byte for byte and other
  properties edit surgically, but `progress = { … }` and `offset { … }` cannot be edited in the portal. MS4-29 owns it.
- **Remote-object fields are inputs since slice 2a** (design §37.1): a field (or no-argument `Float` function) a class
  lists in `perFrameFields` (today `SwipeToDismissBoxState.progress` and `requireOffset()`) is the form's input, read by
  the host from its own state each frame (`PerFrameTest.aSwipeDrivesItsBarAndMarkerFrameByFrameAndSendsNothingWhileItRuns`:
  41 frames while a finger drags and the box settles, 0 differing pixels, 0 batches, on the JVM and the iOS simulator). Such a form is `PerFrameForm`
  version 2; every other form stays version 1. What still differs: (a) two host values in ONE lambda or `graphicsLayer {}` block (a field and an animated value, or two
  animated values) are a form only as a SUM, a PRODUCT, or a SHIFTED or SCALED PRODUCT `k + m·f(x)·g(y)` of one form of each (`{ state.progress * fill }`, `alpha = p * q`,
  `{ 1f - state.progress * fill }`, `alpha = 1f - p * q`, `p * q + p + q`; design §37.4, MS4-51b remainder:
  the form is `in` and `in2` with `sum`/`prod`/`sprod`/`y` components, wire version 2; `1f - p * fill` is bit for bit, a product whose parts have a clamp
  or a scale that is not a power of two is within 8 ULPs, not always bit for bit, where `p * fill` is exact); anything else (a curve of
  the product, a division, a branch, a clamp of the product, `lerp` of three values, a third value, an `offset {}` over two values) is refused with the message that names both values and the forms the host evaluates; (b) any other field of a remote object is an
  ordinary observed read, a constant of the form that the host's report re-probes, so a lambda over a field nobody listed
  (`PagerState.currentPageOffsetFraction`, `AnchoredDraggableState`'s `lastVelocity`) steps at the report's rate, at most
  once a frame, one frame late (U51's lag), with no report (`AnchoredDraggableState.offset`, `requireOffset()` and
  `progress(from, to)` are inputs since MS4-47's remainder, design §41.4: a hand-written class sets its own metadata, class 1005
  member 4; in a probe `progress` is the clamped line, without Compose's 1e-6 snap); (c) before the host has a value, `requireOffset()` throws in
  the guest outside a per-frame lambda, as Compose's does; inside one the probe uses the value it knows, or 0, and the
  host draws the form's fallback while its own state has no offset (NaN).
- **Two host values, bends far from zero** (found by reading, 2026-12-31, not reproduced): the grid that tells a sum of two inputs
  from their product covers the usual ranges only. Where one input's form is flat over all of that and bends beyond it, both
  fit, and the wrong one may be chosen: a far card whose tilt is also scaled by an animated press. The debug build's sampled check
  (section 7 of docs/PER_FRAME_LAMBDAS.md) reports it once the card moves there. For ONE value, bends far from zero are
  found since 0.5.1. Fix: grid points between the slices' own corners.
- **Not bound yet** (they keep their error stubs and messages): `graphicsLayer {}`'s setters,
  `() -> Dp`/`() -> Color`/`() -> Int` parameters.
- **`Modifier.absoluteOffset()` with no arguments: FIXED.** The stub rule was narrowed to names whose real overload is
  callable without arguments, and since design §53 `absoluteOffset(x, y)` is a function of the guest, with Compose's defaults.

Owner: MS4-51b's remainder (the MS4_PLAN row).

### U60. A `*Defaults` constant is the value Compose had when the guest was generated; six do not cross and one is deferred — RULED, ACCEPTED FOR 0.5.0 (found 2026-12-09, MS4-45c; the owner's ruling 2026-12-26)

**The owner's ruling, 2026-12-26:** the two constant-shape names `PullToRefreshDefaults.shape` and `.indicatorShape` stay
without a level for good. Every 0.5 host knows both. Another such name added later is a change of a value's JSON
(docs/COMPATIBILITY_RULES.md, "JSON inside values"). The constants with an ERROR stub can be added later: a guest that uses
one does not compile today, so no released bundle holds one.

The guest's `ButtonDefaults.IconSize`, `SwitchDefaults.IconSize` and the rest of each mirrored object's public constants (design §39)
are snapshots: the number Compose's jar held at generation. A host on a newer Compose renders its own value for a parameter left
at its default (the host evaluates the default), but a guest that READS the constant (`Modifier.size(ButtonDefaults.IconSize)`)
keeps the old one until the guest is regenerated against the new Compose (the same bound as every snapshot, design §5). Not mirrored,
each with its ERROR stub: `ProgressIndicatorDefaults.CircularDeterminateStrokeCap` and `.ProgressAnimationSpec`, and
`WideNavigationRailDefaults.ModalExpandedProperties`; and `PagerDefaults.BeyondViewportPageCount`, deferred (reading it would make Pager's `beyondViewportPageCount` a wire
property, a lock line of its own). `SliderDefaults.TickSize` / `.TrackStopIndicatorSize` are mirrored from their design tokens
(the class cannot be loaded in the generator: it needs Skiko). The two constant-shape names (`PullToRefreshDefaults.shape` and
`.indicatorShape`) cross the wire unversioned; a host without one draws `RectangleShape` (harmless before the 0.5.0 freeze).

### U64. A guest `draggable` reaches its callbacks one guest frame late, and what a native drag consumes does not cross — OPEN, RECORDED (found 2026-12-10, MS4-47 slice 1; design §41); (6) FIXED (design §41.3)

`Modifier.draggable(rememberDraggableState { delta -> … })` runs the gesture on the host and sends each delta, the start and the
stop to the guest as events, so (1) the guest's state changes **at least one guest frame after the finger moved**: a visual that
follows the drag reads guest state and lags it (`offset { … }` binds through MS4-51b), where native Compose's state changes in the
same frame; (2) `onDragStarted` and `onDragStopped` run in the widget stub's composition scope (it has the guest's frame clock;
launched undispatched, so started still runs before the first delta; fixed in the review round of #429). As in Compose, a
cancelled drag calls `onDragStopped` with velocity 0 and cancels no running callback. The difference: the scope is per WIDGET,
not per modifier, so a removed `draggable`'s still-suspended callback is cancelled only when the widget's LAST such modifier
leaves (two `draggable`s on one widget, one removed: its callback keeps running, where Compose would cancel that node's); (3) the guest's `DraggableState` has only
`dispatchRawDelta`: Compose's `drag { }` (a suspend block with a `DragScope`, `MutatePriority`) is an ERROR stub, and a custom
`DraggableState` is only ever told deltas; (4) **FIXED (design §46b):** `interactionSource` works on `draggable`, `anchoredDraggable`
(every overload) and `scrollable`: `collectIsDraggedAsState()` is true while the host's own gesture runs, a frame or two late; (5) the host sends no report for an
`onDragStarted` / `onDragStopped` left at its default (no event, no cost); (6) **handles are positions in the widget's chain**, so
an event in flight after the guest drops `draggable` (a stream of deltas makes the window real) can reach whichever event element
now has that index (`onSizeChanged` would read the drag's words as a size). **FIXED (design §41.3):** a handle is now
`generation shl 16 or index`, the generation kept per widget stub and changed when the element at an index changes kind or leaves;
the host echoes it unread, the sink drops an event whose generation is not the table's (and its payload words), counted in
`StaleModifierEvents`. Compatible with an older host or guest (the wire's shape is unchanged; an old peer keeps the old behaviour).
**Remaining gap (found in the review of #472):** a `draggable` replaced by one with a DIFFERENT `DraggableState` at the same index
keeps its generation (same modifier name), so the rest of a gesture in progress goes to the NEW state. Compose cancels the gesture
when the state changes (`DraggableNode.update` resets pointer input). A user sees the new state keep following the drag it
did not start (not verified on a device), only when a screen swaps the state under a finger that is down:
rare. Follow-up, about 0.5 agent-day (0.25–1): put the state's identity in the kind (as the remote object's now is), so the old
gesture's events are dropped; ending the host's own gesture as Compose does (a wire change the host resets on) is about 1.5 days more.
**Not in the guest, by K13 (errors that name the alternative):** `rememberScrollableState { delta -> consumed }`,
`ScrollableState(…)` and `Modifier.scrollable` (every overload except the ones over a `ScrollState`, real since slice 3, §41.2), and a guest **implementation** of `NestedScrollConnection` (`@SubclassOptInRequired`, an ERROR-level marker
naming the host-side connections). A guest object passed to `Modifier.nestedScroll` anyway (after opting in) is left out: a debug
host (one that declares `keliver.animationAudit@1`) throws in the composition that writes the modifier, a release host reports it
once, through `AnimationMismatches` (#422's channel). The fling callbacks (`onPreFling`, `onPostFling`) and the `NestedScrollDispatcher` argument are not on the guest's types.
**Slice 2 (design §41.1):** (7) a guest `transformable` is told its zoom, pan and rotation one guest frame late, as a drag is (U64 (1));
`isTransformInProgress` too: a short pinch's start and end can reach the guest in one frame, so a recomposition may never see `true`;
its `canPan` is answered in advance per direction, for a movement of one pixel (one that asks for a distance is reported; design §49). (8) A top app bar scroll behaviour's `state` is the guest's observed proxy: `collapsedFraction`,
`heightOffset` and `contentOffset` the guest reads are the host's as of the last report (at most one a frame), so a guest visual
that follows the collapse lags it by a frame; the bar itself collapses on the host in the same frame. A guest write to `state.heightOffset`
is a command that is not awaited. (9) `pinnedScrollBehavior(state)` and the other two take only the state: `canScroll`, `snapAnimationSpec`
and `flingAnimationSpec` are ERROR overloads (they are answered per scroll on the host, K13). (10) A behaviour is registered in its
root's registry when the bar that takes it composes: a `nestedScroll(sb.nestedScrollConnection)` on content with NO bar taking `sb` is
reported once, a frame after composition, as a connection the host does not have (it still applies if a bar registers later: the
registry is observable, so the modifier then resolves). (12) **FIXED (design §32.1): two bars that take one behaviour** have one host
state and collapse together, as in Compose (each had its own, and only the newest bar followed the list).
**Slice 3 (design §41.2):** (13) an `AnchoredDraggableState`'s fields (`currentValue`, `settledValue`, `targetValue`, `offset`, `lastVelocity`,
`isAnimationRunning`) are the host's as of its last event, a guest frame after the host moved; a visual that follows the drag reads the
guest's copy one frame late — **except in a per-frame lambda since MS4-47's remainder (design §41.4)**: `Modifier.offset { IntOffset(
state.requireOffset().roundToInt(), 0) }` and `progress = { state.progress(A, B) }` are probed over the state's offset (class 1005, member 4,
version-2 forms) and the host evaluates them against its own state each frame (same source on the JVM: 41 frames, 0 differing, 0 batches;
the iOS simulator: the same, 41 frames, 0 differing, 0 batches). A read of `offset` anywhere else is still the guest's copy, one frame late; `lastVelocity`, `isAnimationRunning`
and the values are not inputs. (14) `anchoredDrag { }`, `settle`, `dispatchRawDelta`, the decay spec of `animateToWithDecay` (a
`DecayAnimationSpec` has no guest value; the host's default `exponentialDecay()` applies; the four-argument overload is an error with its message) and
the deprecated `startDragImmediately` overloads are errors or absent; `overscrollEffect` of `anchoredDraggable` is not sent.
`AnchoredDraggableDefaults.flingBehavior(state, positionalThreshold, animationSpec)` works since the remainder (§41.4) by answering the
threshold in advance: the guest evaluates `positionalThreshold` at the distances between neighbouring anchors and 0 when the wire is built
and sends the table, so the lambda must be a pure function of the distance; its result is the guest type `AnchoredFlingBehavior<T>`, taken
only by the `anchoredDraggable` overloads that require it (a declaration typed `TargetedFlingBehavior` does not compile). The velocity
threshold (125 dp/s) is not a parameter of Compose's `flingBehavior`. `animateToWithDecay`'s command starts on the host a guest frame or
two after a native call would (8 of 31 frames differ in that lag). (15) A guest `updateAnchors` snaps the guest's copy at once but the host's state a frame later; a drag or an
animation running on the host when anchors change restarts as in Compose. A host state made again (the modifier left composition and
came back: behind an `if`, a lazy item scrolled away and back) starts at the guest's CURRENT value, as Compose's hoisted state keeps its
position; an explicit `updateAnchors(…, newTarget)` rides the wire until the host reports that it has applied THOSE anchors (each
`updateAnchors` is numbered, the host's report ends with the number it has applied; a report from before the host composed them does not
clear the target). `interactionSource` is reported (design §46b).
(16) **FIXED (design §45.9, tested with §32.1):** the same `ScrollState` on two widgets, or on a `verticalScroll` and a `scrollable`, is one
host state, and the guest reads its `value`. (17) **FIXED (design §41.4, MS4-47's last item).** The host reported the offset and the velocity on every frame of every drag,
settle and `animateTo`, even for a screen that reads only `currentValue`. Now they are reported only once the guest has read them
(`RemoteObject`'s rule): the guest's first read outside a per-frame lambda goes through the read-signal channel
(`RemoteObject.observe`, which writes no state), into the wire's `observed`. Unread, a ten-frame drag and its settle send 2 reports
instead of 28. What stays: until the host's first report arrives (one guest-host round trip, two frames in the test) a first read
presents the guest's copy: the current value's anchor whenever the state is not animating, and Compose's `isAnimationRunning` is false
during a finger drag too, so a first read mid-drag shows that anchor, possibly far from the finger, for those frames (measured: read
at drag frame 5, guest 0.0 on frames 5 and 6 against 54 and 66, right from frame 7; `AnchoredReadGateTest` case 4). Not fixable guest-side
(only the host knows the offset); the same latency as every read of `offset` outside a per-frame lambda (13). `lastVelocity` keeps its
last reported value (0 only if none came) until its first report. A guest from before this (its wire lacks the marker `ReadGatedReports`) is
still reported both on every change. **Two more first reads that differ, for the same two frames:** `SliderState.coercedValueAsFraction` is 0
(the guest's copy has no range), and `SwipeToDismissBoxState.progress` is 0 where Compose at rest says 1 (its anchors are the host's).

### U63. The recognizer reads `Modifier.padding()` (no arguments) as ambiguous where Kotlin 2 accepts it — FIXED in MS4-29d (found 2026-12-10, MS4-29c)

**Fixed (MS4-29d).** `ComposeSyntax.bind` now takes, among candidates that all leave defaults unused, the one with the fewest
unused defaults, only when every parameter name the candidates share has one type in all of them (the compiler's rule as
`OverloadResolutionProbeTest` records it). `padding()` binds to `padding(horizontal, vertical)` (#2); `AsyncImage(model,
contentDescription)` binds to the overload without `placeholder`/`error`. A pair that types a shared name differently stays
ambiguous (`EditorFormsIngestTest.theOverloadPrefixRuleNeedsTheSameTypesOnTheSharedParameters`). Write-back follows: removing
both of `padding(horizontal, vertical)`'s arguments is now surgical (`ComposeWriteBackTest`). **Alias names (review of #449):** the
value table also reads the widget API's alias names of call-record types, and only those the generator emits from its
`widgetAliases` (`KeyboardOptions`, `FabPosition`, `TooltipAnchorPosition`, `NavigationItemIconPosition`,
`ExposedDropdownMenuAnchorType`, `ContentType`, `ImeAction`, `KeyboardCapitalization`, `KeyboardType`,
`PasswordVisualTransformation`, `VisualTransformation`); the hand-written `BorderStroke`, `IntrinsicSize` and `ColorFilter` are not
aliases and read as before. The original record:


`OverloadResolutionProbeTest` runs the compiler on an overload pair of `padding`'s shape, `g(h = 0, v = 0)` against
`g(s = 0, t = 0, e = 0, b = 0)`: a no-argument call compiles and takes the overload that leaves fewer defaults unused. The recognizer
reads the same call as RawCode ("ambiguous between overloads"), because it applies the compiler's rule only where one overload's
parameters are a prefix of the other's with the same names and types (`animateContentSize()`). Cost: RawCode, never a wrong pick.
If it is ever widened, follow the compiler's rule (fewest unused defaults) and only for overloads whose parameter types are equal.

### U61. Each animated value costs about 0.12 ms of guest time on an opening screen (an estimated 1.5 ms on the A12): the headroom is thin, and the audit's K = 2 is provisional — OPEN, MEASURED ON THE MAC, AUDITED (found 2026-12-05 in MS4-20b; measured and partly reduced in MS4-20d, 2026-12-09)

**Symptom.** A first composition reading N animated values (`animate*AsState`, transitions) costs
about 0.12 ms per value in QuickJS on the Mac (200 rows: 26 ms plain against 48.5 ms animated). **Every
A12 figure here is an estimate: the Mac's time at ratio 12, not measured on the phone** (about 1.5 ms
per value). Against G ≤ 25 ms with R0's simple open at 22.4 (a 2.6 ms headroom from that one screen),
the estimate puts one value inside and two outside. On the Mac's open step (simple detail, 5 interleaved
rounds, wall time): +0.28 ms at N = 2, +0.50 at 4, +0.96 at 8 (an estimated +3.4, +6.0, +11.5 ms on the
A12).

**The audit's K = 2 is PROVISIONAL and noise-tolerant** (maintainer's ruling, 2026-12-09; the owner may
overturn it). By the estimates one value fits and two do not, which would argue for K = 1, but the
ratio is unmeasured, the headroom comes from one screen, and a warning at K = 1 would fire on almost
every animated screen. So it warns from the third value, and is set again from B1's A12 case. Evidence
that K = 2 is already tight: the library's own Gate B-e reference panel (`GuestAnimatedPanel`, three
values) trips it, and `AnimationAuditTest` now expects that one advisory.

**Where it goes** (200 rows, first composition, warm medians of 7 interleaved rounds, QuickJS on the
Mac, 1 ms resolution; `readlog=200,variants=plain+state+callonly+bypass+animated`): plain 26; a plain
Compose `remember { mutableStateOf }`, written and read in composition, 34 (+8: Compose's own floor
for any state); the `animate*AsState` call with its value unread 34 (the call site alone adds about
0.025 ms per value beyond that, from the next row); with the value read and the log switched off
(`bypass`) 39; with the log 48 (+9: **the log plus sending the reference**, about 0.045 ms per value:
switching the log off also means the stub finds no entry, so no `AnimatedRef` is built into the modifier
or sent, which is why this share is larger than the log's own append and match). **That split holds for
the first composition only.** A retarget pass: plain 20, state 42, call only 31, bypass 49, logged 60;
there the plain state costs more than the call that contains one, so the parts do not add, and those
numbers are approximate.

**What MS4-20d did.** The call site now keeps the `AnimatedRef` (and so the spec's JSON) it built and
rebuilds only when the spec, label, threshold, end value, transition or segment differs; a
`KeyframesSpec` keeps its wire form (a caller who changes a `KeyframesSpecConfig` after building the spec
and passes the same instance again keeps the old reference: build a new spec). Before and after, in one
interleaved run: 50 → 48.5 ms on a first composition (1.5 of the 24 ms above plain, 6%; just outside the
noise: 49.5–51 against 48–49) and 62 → 61 ms on a retarget pass (**within the noise**: 61–62.5 against
60–62; not a measured saving). The rebuild was not the bulk. Nothing on the wire changed. A debug-only
audit (host feature `keliver.animationAudit@1`) reports once when more than two animated values are
first composed in one pass.

**Left.** The log plus sending the reference (about 0.045 ms per value), the call site's State (about
0.025), and Compose's state floor (about 0.04), which no library change removes. Options, not built: a
per-parameter static fast path for a value whose target never changes (the stub would skip the log
when the call site's target was the same at every pass and no spec change is possible: needs the
host to key on it); fewer snapshot writes (one `mutableStateOf` per call site is what `State` costs).
Costed at about 1 day each with a frame-by-frame test. **They wait for B1's A12 case** (maintainer's
ruling, 2026-12-09; SHOW_BEFORE_COMPUTE.md): if the A12 shows the headroom binds, the fast path is built
first, then fewer snapshot writes, and K is set again from the same measurement.

### U52. The Material 3 carousels — CLOSED by MS4-50b (found 2026-12-08, MS4-50); what stays different is listed here

`HorizontalMultiBrowseCarousel`, `HorizontalUncontainedCarousel` and `HorizontalCenteredHeroCarousel` are generated (design §35): a guest
window (`rememberCarouselWindow`) and a host renderer in the carousel's real `CarouselItemScope`, `CarouselState` as a G2 remote object.
What stays different from Compose:
- `carouselItemDrawInfo` (a synchronous read of the item's size and mask) and `rememberMaskShape` are error stubs; `maskClip` and
  `maskBorder` work, on the host's real scope.
- A custom `flingBehavior` is an error (the carousel's own applies). `CarouselState.scroll` and `dispatchRawDelta` (a lambda, a
  synchronous answer) and `scrollIndicatorState` are error stubs. (`animateScrollToItem` takes an `animationSpec` since 0.5.0: design §45.8.)
- `CarouselState` has no public layout info, so the guest's window follows the items the host composed (widened to `currentItem`): a
  very fast fling shows placeholders until the window's report arrives (the pager's and the staggered grid's behaviour).
- **No fling prediction (review-419, L2).** The uncontained carousel's default fling does not snap, so an ordinary fling there
  (not only a very fast one) can show placeholders at the leading edge until the window follows; predicting from `itemWidth` is a
  follow-up. The multi-browse and centered hero carousels advance one item per fling.
- **A pinned item widens the window (L4).** The host's viewport runs from the lowest to the highest composed item, so an item pinned
  far away (a focused one) makes the guest compose every item in between. `visible()` also counts items composed beyond the
  viewport as laid out, which NF5's recorder reads.
- **The offset fraction is lost on restore (L5).** `initialItem=currentItem` restores the item, not an uncontained carousel's
  position inside it: it comes back at the item's start.
- **Scoped modifiers and their place in the chain (M2): FIXED for `fillParentMax*` in 0.5.0** (`fix/fill-parent-in-place`,
  2026-12-25, design §35). A list item's `fillParentMaxWidth`, `Height` and `Size` were applied ahead of the other modifiers, so
  `padding(8.dp).fillParentMaxWidth()` was narrower than in Compose, and one on a widget nested in the item (in a `Column`) did nothing.
  They now apply at their place, on the nearest item's scope. `weight`, `align`, `alignByBaseline`, `matchParentSize` and `animateItem`
  still apply first, which draws the same: they only give the parent data (`ModifierPlacesTest` compares each with Compose).
  A pager's and a grid's items have no `fillParentMax*` in Compose. `menuAnchor` is still applied first and does differ: U62.
  A widget that is not generated (an app's own) still takes `fillParentMax*` first: it does not walk the chain.
- `CarouselDefaults.multiBrowseFlingBehavior` has no named error stub: a guest that calls it gets an unresolved reference, not
  the message (not checked against the jar; `noSnapFlingBehavior` and `singleAdvanceFlingBehavior` have stubs).
- Google's five carousel samples stay `android-only` (`R.drawable`, `stringResource`, `activity`); same-source tests stand in.
- `LoadingIndicator` and `ContainedLoadingIndicator` are not in the pinned material3 (nothing to do until a Compose bump).

Also recorded for the generated rail (MS4-50):
- Its explicit `colors(...)` overloads (`WideNavigationRailDefaults.colors(containerColor, …)`, the item's likewise) are error
  stubs: their parameter defaults name non-public properties (`WideNavigationRailDefaults.containerColor`, design §6), which
  cannot cross to the host; a guest uses `colors()` (the host's own defaults).
- The guest's `railExpanded` follows an OBSERVED field of the state, which the host reports at most once a frame (the U51 rule,
  though this is not a slot): the items switch layout one report after the host's rail does. Read `targetValue`, as Google's
  samples do (the report comes at the start of the animation); `currentValue` flips at its end. `WideRailPanel` uses `targetValue`.
- `WideNavigationRail(state = …)` ingests as RawCode in the editor (the state is a value outside the ED0 table, as the drawer's is);
  MS4-29 owns that.

### U54. Semantics actions: the answer is dropped, and what has no guest form — OPEN, RECORDED (found 2026-12-07, MS4-45 slice 2; maintainer's rulings 2026-12-08)

- **The Boolean a guest's action returns is dropped** (K13, design §34): the host answers `true` to the accessibility
  service at once and sends the action to the guest as an event. An action the guest cannot perform must be LEFT OUT of
  the block (`if (canPageDown) pageDown { … }`), not answered `false`: on a native screen Compose's `pageUp`/`pageDown`
  answer `false` at a list's edge, and a guest that always offers them has TalkBack announce success at the edge. Adopters
  read this on each action's declaration (`SemanticsActions.kt`), here, and in §34.
- **An event whose action is gone is dropped.** The event carries the action's position and a 16-bit hash of its kind and
  label; if the guest's list shifted before the host applied the new one, the action with that hash runs, else none does
  (said once on the console).
- **Permanent gaps for 0.5.0** (error stubs whose messages say so): `getTextLayoutResult`, `scrollByOffset`,
  `getScrollViewportLength`, `indexForKey` (the host needs the guest's answer in the same call; the host's own Text and
  lists set them), `onImeAction` and `performImeAction` (the host's text fields carry their own IME action; Compose
  deprecates the second). **Built (MS4-45's remainder, design §34):** the two scroll axis ranges, as numbers. **Backlog:** the non-text kinds of `FillableData`
  (`createFromBoolean`, list index, date). `toggleableState` is built (slice 2's fix round).
- **Text is text only.** `setText`, `insertTextAtCursor`, `onAutofillText`, `setTextSubstitution` hand the guest
  `AnnotatedString(text)` without spans; `onFillData` hands text data, and a `FillableData` of another kind arrives with
  `textValue == null`. A text of N characters is N+3 protocol events (acceptable for accessibility).
- **Wire:** `ExtraSemantics` (511) has two new fields with defaults. A bundle from before sends none (the defaults fill
  them in: `SemanticsWireJsonTest`). A host from before the fields decodes the element with Zipline's own Json, which
  ignores the two unknown keys (`SemanticsWireJsonTest`), so it applies the properties and silently DROPS the actions.
  After the 0.5.0 freeze a change of this kind needs a new tag.
- **Scroll axis ranges are a frame behind the guest's state** (MS4-45's remainder): `horizontalScrollAxisRange` and
  `verticalScrollAxisRange` take a `ScrollAxisRange(value, maxValue, reverseScrolling)` whose lambdas the guest
  evaluates where the block is written (a state they read recomposes that writer) and sends as numbers; the host's lambdas
  return the LAST numbers received, so TalkBack/VoiceOver may read the position one guest frame or message old.
  - **What freezes (native stays right).** The numbers are read ONCE per run of the block, in the writer's composition. A
    range whose modifier is built where that composition does not track the reads keeps its FIRST numbers: a
    `remember { Modifier.semantics { verticalScrollAxisRange = … } }`, a hoisted `val`, a modifier built in a callback, or a
    lambda that reads a value that is not snapshot state (a plain field). Native Compose reads the lambda each time the service
    asks, so it stays right; the guest leaves TalkBack/VoiceOver with a stale position and a wrong "scroll forward/backward"
    offer at rest (at the end of the content it still offers forward). **Workaround:** build the semantics modifier in
    composition (not inside `remember`, not hoisted) and read snapshot state (`mutableStateOf`) in the lambdas. Not reported
    at run time in this PR; reporting it the way #422's per-frame refusals do (a modifier made outside a composable call) is
    a possible follow-up.
  - **Cost, unmeasured.** The writer recomposes on every frame a read state moves (native never does), and each time the
    whole modifier chain of the node is resent, `block` and `actions` included. A scroller that moves every frame pays this
    every frame; U61's guest-time headroom is already thin. A range lambda that reads an input #422 binds per frame (§37)
    brings that per-frame recomposition back, against §37's "nothing crosses while the input moves".
  - **Non-finite numbers.** A NaN crosses as 0 and an infinity as the largest finite float (JSON has neither). NaN to 0 is not
    equivalent for `value`: Android offers scroll forward only when `value < maxValue`, NaN never is and 0 can be, so a guest
    whose `value` is NaN is offered scroll forward where native offers none. ±infinity to ±`Float.MAX_VALUE` is equivalent on
    Android (both clamp to the same integer, the percentage is about 0) but is not oracle-identical (`Infinity` against
    `3.4028235E38`).
  - **Editor.** A semantics block with a range is RawCode in the editor (`SemanticsBlocks.kt`: a lambda value is not a
    recorded command), like one with an action.
  - Only a custom scroller needs this: a guest `verticalScroll`, `horizontalScroll` or lazy list
  is Compose's own on the host, whose range is exact (`ScrollAxisRangeTest`; a block WITHOUT ranges on a guest
  `verticalScroll` keeps the host's own range, tested). A host from before the fields ignores
  them (no range, as before); a bundle from before sends none. Wire: eight fields with defaults on `ExtraSemantics` (511).
- **`SwitchDefaults.IconSize`** (a design-token constant) is not built: a general Defaults token-constant mechanism is
  MS4-45c (after MS4-50); see U49. A screen with `semantics { onClick { … } }` stays RawCode in the editor (D14; MS4-17i).

### U51. A K3 slot that branches on a remote object's observed field lags the gesture by one frame — OPEN, KNOWN DIFFERENCE (found 2026-12-07, PR #408 review; maintainer's ruling)

A custom `PullToRefreshBox(indicator = { if (state.distanceFraction > 0f) A() else B() })` (or a swipe background reading
`state.dismissDirection`) is not a K7 error: K7 is a slot whose TYPE has a host-state parameter (`SlotKind.kt`), and these slots
are K3. The guest reads an observed field of the remote state, which the host reports at most once a frame (G2, MS4-43), so the
branch shows the previous frame's value. Measured (`ContainersTest.aBranchOnAnObservedFieldLagsTheMovingPullByAtMostOneFrame`,
a moving pull, 14 frames): native flips at frame 1, the guest at frame 2; **1 frame differs in text and in pixels**, then they agree.
On a device the trip through QuickJS may make it more than one frame (not measured).

Do: a visual that must track a gesture every frame uses the host widget (the default `PullToRefreshDefaults.Indicator`, drawn by the
host from its own state: 0 differing pixels) rather than branching on a remote state's observed field. Owner: MS4-43 records the
latency; MS4-51a decides whether a debug-build report of such reads is worth building.

### U50. A guest built WITHOUT `dev.keliver.compose-manifest` carries no `keliver.compose`, and a host admits it ungated — OPEN, RECORDED; CLOSED BY R1/R5 (found 2026-12-07, MS4-23 R3)

- The cross-check (design §33.1) fails the build only for a guest that applies the plugin. A guest that does not (every
  guest today: the scaffolders and the reference app do not apply it) writes no field, however many generated groups it
  uses, and a host reads "no field" as "needs nothing". It cannot be detected from the compiled JS: a production compile
  removes the marker (design §33.1's table).
- Closed in two parts: the scaffolders and docs add `id 'dev.keliver.compose-manifest'` to the guest build, and write
  `requiredKeys.add("100")` for an app with components (R1/R5, MS5's tools release); and MS4-32's host refuses a bundle that
  needs a generated group but carries no field (the 0.5 line's host serves only the generated API, MS4-32 D1).

- **MS4-32 R1 (PR in review): partly closed.** The scaffolder (`keliver-new-publish-target`) applies the plugin and writes
  `requiredKeys.add('100')` for an app with components, on the 0.5 line only; the templates' gate refuses a bundle with no
  field on a host that renders only generated groups (design §33.1, "R1"; since MS4-32 slice 2 the 0.5 line's host is
  that host, `servesLegacySchema=false`, owner decision D1). **Still open:** the 0.4 line's legacy-only host still admits
  a guest built without the plugin ungated (it renders no generated group, so nothing is lost).
- **The coil renderers use the process's Coil singleton (MS4-32 slice 2): CLOSED 2026-12-27.** The generated coil group's
  factory takes the host's `ImageLoader` (`ComposeUiKeliverComposeCoilWidgetFactory(imageLoader)`; without one, the singleton as
  before). The 0.5 line's hosts pass `KeliverImage.guestImageLoader`, with limits on an image's download and pixels; an `--embed`
  host never touches the singleton and shares the app's loader only when the app says so (`shareAppImageLoader`;
  [`DEVICE_HOST.md`](DEVICE_HOST.md#4-embedding-the-host-in-an-existing-app), "Images"). The 0.4 line is as it was: its host always had
  a loader of its own, without the limits.
- **Freeze (maintainer's ruling 2026-12-09):** a scaffolded 0.5 app with components, and any 0.5 guest with a generated group
  on its classpath, now writes `keliver.compose`. No publish-side refusal: 0.5 libraries are not on Maven Central before
  0.5.0 (the freeze), so such bundles come only from local-maven or snapshot builds; every channel that may hold one is reset
  at the freeze (MS4_PLAN C3a), and MS4-32's declarations must not admit a bundle built before it.
- **Detection misses (low):** the scaffolder's "this app has components" misses a renamed lock (`lock = …`), a version-catalog
  plugin alias and a binary convention plugin; it then writes no `requiredKeys` (the plugin still writes the field when the
  group is on the classpath; only the fail-closed check is lost). Fix when it matters: read the lock's path from the
  plugin's setting, or have the plugin require key 100 itself.

Plan: docs/MS4_PLAN.md, "MS4-23's remainder after PR #404".

### U49. Semantics: callback members, `FillableData`, and three Google samples that still differ — NARROWED by slice 2 (found 2026-12-06, MS4-45)

- **Closed by slice 2 (U54 has what remains):** the callback members (`onClick`, `onLongClick`, `customActions`,
  `onFillData`, `setText`, `scrollBy`, the page, expand and dismiss actions) and `FillableData` (text) are built (§34).
  They were error stubs.
- `AutofillableTextFieldWithFillableDataSemantics` now compiles past semantics and stops at `state.edit { replace(…) }`
  (`TextFieldBuffer.replace`, MS4-15's text-field mirror), so it is NOT matched by slice 2; its manifest reason is `MS4-15 [replace]`.
- `SwitchWithThumbIconSample` does not compile for a reason that is not semantics: `SwitchDefaults.IconSize` is a design-token
  constant (`SwitchTokens.IconHandleSize`) the Defaults mirror does not snapshot (MS4-45c, after MS4-50: every public
  constant of a mirrored `*Defaults` object whose type crosses). The `WideNavigationRail` samples
  (MS4-50 generates the rail: design §35): the collapsed, expanded and responsive samples now need only the icons
  (MS4-19: `FavoriteBorder`, `MenuOpen`, …); the two modal samples need `ModalWideNavigationRail` (the overlays group, not
  generated). All stay in `samples.manifest` with their reasons.
- MS4-45's remainder closed the scroll axis ranges (U54 says how, that they lag the guest's state by a frame, what freezes, the per-frame recomposition and chain-resend cost (unmeasured) and the non-finite cases).
- K13's rule for adopters (§34): a semantics action's Boolean answer is dropped (always `true`), so an action the guest cannot
  perform must be LEFT OUT of the block, e.g. `pageUp`/`pageDown` at a list's edge, where Compose itself answers `false`.
- FIXED by MS4-17i: a screen with `Modifier.semantics { … }`, `clearAndSetSemantics { … }` or `testTag(…)` ingests with 0 RawCode
  (the block is kept as its recorded commands, `SemanticsBlocks`; a callback member or a read stays RawCode with its reason).
  Remainder: `with(scope) { … }` does not add that scope to the recognizer's scope chain (pre-existing; the call stays RawCode),
  and an explicit `this@Outer.X(…)` is a dot-qualified call the recognizer does not claim (also RawCode).
- A semantics block is recorded where `Modifier.semantics {}` is written (not on the widget's stub), so a state it reads
  recomposes the writer.

Plan: docs/COMPOSE_GENERATOR_DESIGN.md §34 and MS4_PLAN's MS4-45 row (the remainder, and its freeze condition).

### U48. Core's containers: what a guest cannot do yet — OPEN, NARROWED (found 2026-12-05, MS4-18 slice 2; narrowed by the remainder PR)

Fixed by the MS4-18 remainder (design §32): `SwipeToDismissBox(onDismiss)` (enum events cross by name),
`rememberSwipeToDismissBoxState(initialValue)`, `NavigationDrawerItem`'s `shape` and `colors`, and a guest
`PullToRefreshDefaults.Indicator`. What is left:

- `rememberSwipeToDismissBoxState(confirmValueChange = …)` and `(positionalThreshold = …)` do not exist in the guest (K13/K12: the
  host needs the answer at once): passing one is a compile error, not a message.
- ~~`SnackbarHost`'s `snackbar` slot is the host's, so a guest cannot theme its snackbars~~ — FIXED: `SnackbarHost(state) { data -> Snackbar(data, …) }`
  is an app's own look, and `SnackbarData`, `SnackbarVisuals` and `duration` cross (design §58).
- ~~Every drawer sheet's `windowInsets` and `Scaffold`'s `contentWindowInsets` are host-only~~ — FIXED: a guest describes window insets and the
  host's Compose resolves them (design §46, U78). Reading an inset as a number is still a compile error.

Plan: docs/MS4_PLAN.md, "MS4-18's remainder".

### U47. A running transition value whose OWN target does not change is not re-created when the transition's state changes — OPEN, RECORDED; HOST-ONLY FIX LATER (0.5.x) (found 2026-12-05, MS4-20e review)

Compose's `Transition.updateTarget` resets every child animation on a target-STATE change, so a child whose own target
is unchanged is still re-created (with `interruptionSpec` when it was running and its spec is not a spring). The host
runs each value on its own and sees only its value's target, so it does nothing when that target is unchanged (a value
that is the same in B and C, A to B then to C mid-tween: native switches it to the interruption spring toward the same
target, the host keeps the tween). The guest now also sends a per-transition target-state counter (`"seg"`, beside
`"tr"`; the host decodes it and ignores it). Fix: a per-GUEST registry of transitions keyed by `"tr"`, using `"seg"` to
re-create every value on a state change; it also fixes U46. Design §28 ("What still differs"), pinned by
`aRunningValueWhoseTargetIsUnchangedKeepsItsTweenOnTheHost` (native against native: `...NativeRecreatesAnUnchangedTarget...`).

### U46. A settled transition value retargeted while another value of its transition still runs starts one frame late on the host — OPEN, CAUSE KNOWN (found 2026-12-05, MS4-20e)

In `updateTransition`, a value that has settled while a sibling value of the same transition is still running (alpha
`tween(100)` done, colour `tween(400)` running), then given a new target, starts its new animation at the last frame's
time in native Compose (`TransitionAnimationState.updateAnimation` `delayed`s it by the running transition's play
time) and at the next frame on the host, which runs each value on its own. One frame (16 ms) late: the 96 ms frame of
`aSettledValueRetargetedWhileItsTransitionStillRunsIsOneFrameLateOnTheHost` differs by the whole box, largest channel
difference 17 of 255; every other frame agrees. A value that is itself still moving when retargeted matches (MS4-20e).
Fix: the host's values of one transition share a running state (a per-guest registry keyed by `"tr":<id>`, which also
fixes U47), host-only. Design §28.

**Costed 2026-12-15, re-costed 2026-12-16 (not fixed in the parity-u43-u46 PR).** The fix needs a start time the host
must supply: `AnimationState.animateTo(..., sequentialAnimation = true)` starts at the STATE's own `lastFrameTimeNanos`,
which for a settled value is its old last frame, so a settled value does not borrow its sibling's frame time as
`animateTransitionValue` (`Animation.kt`) stands. The property has no setter, but a frame time CAN be supplied: the public
`AnimationState` constructor takes `lastFrameTimeNanos` (confirmed against animation-core 1.12.2: the generator's
`values.report.md` lists `<init>(typeConverter, initialValue, initialVelocityVector, lastFrameTimeNanos, finishedTimeNanos,
isRunning)`), and so does the public extension `AnimationState.copy(value, velocityVector, lastFrameTimeNanos, finishedTimeNanos,
isRunning)` (confirmed 2026-12-16 with `javap` on animation-core-desktop 1.12.0: `AnimationStateKt.copy(AnimationState,
T, V, long, long, boolean)`, plus a `Float`/`AnimationVector1D` overload). Two routes:
- (a) Keep Compose's frame code. Hold the state in a `mutableStateOf` (the returned `State<T>` reads through it); on a
  retarget of a settled value while a sibling runs, swap in `state.copy(lastFrameTimeNanos = <the transition's last frame>)`
  and keep `animateTo(..., sequentialAnimation = true)`; an interrupted value keeps its own state and frame time.
  Needs step (1) below only.
- (b) Own loop: replace `AnimationState.animateTo` with the same loop on `TargetBasedAnimation` and a `startTimeNanos` chosen
  from the clock, carrying value, velocity vector and `isRunning` as `AnimationState` does (read animation-core 1.12.2
  `SuspendAnimation.kt` and `Transition.kt` `TransitionAnimationState.updateAnimation` first). The fallback if (a)'s copy
  does not exist or swapping the state breaks the first frame.
Steps: (1) a per-guest `TransitionClocks` registry (owner: the guest's host session, reachable like `LastReference`'s owner),
keyed by the reference's `"tr"`, holding the transition's last frame time and a running count, updated by each running
value's frame; (2) route (a) or (b); (3) with `"seg"`, re-create every value on a target-state change (U47).
Cost: the earlier 1.5 agent-days (with U47) assumed (b). With (a), step (2) shrinks to a few lines, so about 1 agent-day
remains (steps (1) and (3) and the tests, about two thirds of the estimate); with (b), 1.5. Tests: flip
`aSettledValueRetargetedWhileItsTransitionStillRunsIsOneFrameLateOnTheHost` and
`aRunningValueWhoseTargetIsUnchangedKeepsItsTweenOnTheHost` to equality, on the JVM and `iosSimulatorArm64Test`.

### U45. A guest's default keyboard action (`defaultKeyboardAction`, `performDefaultAction`) runs a message late and can order against `LocalFocusManager` calls — OPEN, ACCEPTED FOR 0.5.0 (found 2026-12-05, MS4-17d review)

A handler's request for Compose's default (`defaultKeyboardAction(ImeAction.Next)`, `performDefaultAction()`) crosses
as a request counter on the field's `keyboardActions`/`onKeyboardAction` wire and runs on the host after the handler
returns (docs/COMPOSE_GENERATOR_DESIGN.md §30). A `LocalFocusManager` command (`moveFocus`, `clearFocus`, MS4-44) in
the same handler travels on another wire, so the host applies the two in tree order, not call order: a late default
can run before or after the focus-manager command whatever order the handler wrote them in. The tree may also have
changed by then (a removed field's default is lost, harmless since its focus clears). The same holds between any two
channels (design §45.8): `requestFocus()` and `keyboard?.hide()` in one handler are two objects, so the hide may run
first; the platform commands keep their order among themselves only. Workaround: do not mix a
default action and a focus-manager command in one handler. Fix (ROADMAP P4 item): route the `Next`/`Previous`
defaults through the FocusManager's sequenced command queue and keep only `Done` on the request path.

### U44. `SecureTextField` did not exist, and `PasswordVisualTransformation(mask)` was an error — FIXED (found 2026-12-05)

`SecureTextField` and `OutlinedSecureTextField` are generated, with `textObfuscationMode` and
`textObfuscationCharacter`, and `PasswordVisualTransformation('*')` takes a mask. Their `labelPosition`,
`inputTransformation` and `onTextLayout` are still not supported: leave them out.

### U43. A rounded box drawn with no layer differs by 3 pixels between native Compose and the guest — NOT OURS: the same difference exists between two identical NATIVE panels (investigated 2026-12-15; found 2026-12-05, MS4-20b)

**Investigated 2026-12-15.** The three pixels are (63,25), (61,59) and (60,60) of the 200x240 slot: anti-aliased edge pixels
of the box's top-right and bottom-right corners, with coverage differing by up to 8 of 255 (alpha 0.722 against 0.753 at the first).
Control `u43ControlNativeTwice` (`AnimationFamilyTest`): the SAME native panel in BOTH slots of the harness's Row, no guest, no
host, differs in exactly the same three pixels with the same largest channel difference 8. So neither the generated
`background` renderer, the shape converter, nor the guest's tree is the cause (the guest builds `RoundedCornerShape` and
`background(color, shape)` with the same values as native); two identical native draws at the two Row positions anti-alias
those corner pixels differently (Compose/Skia raster, not Keliver). Nothing to fix; the harness's `alpha(0.9f)` on the
Dp panels stays (a layer draws both slots the same). Pinned by the control and by `aStaticRoundedBoxWithoutALayerDiffersByThreePixels`
(which now also asserts the three pixels), so a Compose/Skia change that removes it shows. Both exact assertions pass on the
JVM and on `iosSimulatorArm64Test` (2 tests, 0 failures, 2026-12-16): iOS rasterises the same three pixels, so one pin serves both. Not found: WHY the second slot
differs (a sub-pixel offset of the second box in Row was not measured); that is the platform's, not worth more.

(Original entry:)

`Box(Modifier.size(48.dp).background(Color(0xFF6750A4), RoundedCornerShape(12.dp)))`, with no `alpha`, `graphicsLayer` or
other layer, renders 3 pixels differently (largest channel difference 8 of 255) in the guest on the host's generated
renderers than in native Compose. Bisected in MS4-20b (`AnimationFamilyTest`: `aStaticRoundedBoxWithoutALayerDiffersByThreePixels`,
`aRoundedBoxSizedByAnAnimatedDpAtRestDiffersByTheSameThreePixels`): it is **static** (no animation involved) and the same
with a size from an animated `Dp` at rest, so it is not animation's and not MS4-20b's. A layer (a constant `alpha(0.9f)`)
draws both the same, which is why the animation panels carry one (with a comment). The corpus's static rounded
backgrounds pass at 0 px at other sizes, so it may depend on the size/radius pair or on anti-aliasing at the corners.
Next step: find the pair of renderers (the generated `background` and `Modifier.size` application vs native) and
compare the clip or draw order. The two bisect tests fail when it is fixed: then remove the alpha from the Dp panels.

### K-Color. The guest `Color.toString()` prints `Color(0xFFFF0000)` where Compose prints `Color(1.0, 0.0, 0.0, 1.0, sRGB IEC61966-2.1)` — KNOWN DIVERGENCE, not to be fixed (maintainer 2026-12-05, PR #397)

A JVM-only debug string (keliver-compose-values `Color.kt`); Kotlin/JS prints `1.0f` as `1`, so matching it on the JVM would not fix a device. Google's `SelectableSample` shows it and is an exact listed difference in `keliver-compose-google-samples/expected-differences.txt`.

### U42. Tools 0.3.18's `keliver-new-editor` wrote a dead JetBrains Space repository, so a new editor could not resolve its plugins — FIXED ON MAIN (#335), in the next tools release (found 2026-11-28)

`keliver-new-editor.sh` wrote `maven("https://maven.pkg.jetbrains.space/public/p/compose/dev")` twice
into the settings it generated. That host no longer resolves (NXDOMAIN; JetBrains Space was shut down),
and Gradle fails plugin resolution on an unreachable repository. An editor scaffolded from the
published 0.3.18 zip therefore could not build.
- **Workaround until the next tools release:** delete the two `jetbrains.space` lines from the
  editor's generated settings file.
- **Fix:** #335 removes the four lines (the sample's two and the generator's two). It reaches adopters
  in the next tools release; 0.3.18 stays as published.

### U41. Four library JS/wasm test tasks did not run in CI — FIXED (found 2026-11-10, fixed 2026-11-11)

PR #229 made CI run every library's `jsTest` and `wasmJsTest`, except four that failed for reasons
unrelated to linking. All four now pass and run in CI's "Test (JS and wasm, all libraries)" step.

**Skiko's runtime** (`keliver-widget-composeui:jsTest`, `keliver-widget:wasmJsTest`,
`keliver-widget-composeui:wasmJsTest`). compose-ui's js and wasm code imports `./skiko.mjs`, and
nothing put that file beside the test executables. Node failed with `Cannot find module
'./skiko.mjs'` (required by `skiko-kjs.js`), webpack with `Can't resolve './skiko.mjs'`.
`keliver-widget` has compose-ui only through its `keliver-snapshot-testing` test dependency, which
is enough for a wasm executable: it imports every module when it is instantiated.
- Compose's Gradle plugin (`org.jetbrains.compose`) copies the runtime beside every web binary of
  a module that applies it (`portal-editor` and `portal-render` do). It is the wrong tool for a
  library. Applied to `keliver-widget-composeui`, it also copied the runtime into the js MAIN
  resources: the published js klib went from 14 KB to 3.4 MB, and the js and wasmJs publications
  gained a resources variant. It would also not have helped `keliver-widget`, because it only acts
  when compose-ui is on the MAIN classpath.
- **Fix:** build-support (`SkikoWebTests.kt`) adds `org.jetbrains.skiko:skiko-js-wasm-runtime`
  (everything but `META-INF`) to the sync task of every js and wasmJs TEST executable whose runtime
  classpath has Skiko. It uses the Skiko version that classpath resolved. Only test directories
  change: the js klib stays at 14 KB, and the publications have no new variant. Modules that apply
  the Compose plugin are left to it.

**leak-detector on wasm.** `delayForGc` had no wasm `actual`, so the common tests never compiled
for wasm. Had they compiled, they would have failed: the wasm `WeakReference` held a strong
reference, and `hasWeakReference()` answered false (a no-op from the web spike). So
`LeakDetector.timeBasedIn` returned the no-op detector, which the tests' `before()` rejects.
- **Fix:** the wasm actuals now use JS `WeakRef` and `globalThis.gc`, as the js ones do. A
  Kotlin/Wasm object crosses into JS as itself, so the WeakRef observes the caller's object.
  `delayForGc` has its wasm actual.
- The wasm tests run in headless Chrome with `--js-flags=--expose-gc` and a 30 s mocha timeout
  (`keliver-leak-detector/karma.config.d/expose-gc.js`), as the js tests run in Node with
  `--expose-gc`.
- **Behaviour change:** on wasmJs, `LeakDetector.timeBasedIn` now returns a working detector rather
  than `none()`. The only wasm caller in this repo (the editor) passes `LeakDetector.none()`
  itself.

**Evidence (2026-11-11, local, Chrome 157 headless; Node from the Kotlin Gradle plugin).** Before:
the three Skiko tasks failed with the errors quoted above. After: `keliver-widget-composeui`
17/17 on js (Node) and 17/17 on wasm, `keliver-widget` 16/16 on wasm, and `keliver-leak-detector`
3/3 on wasm. `detectLeak` asserts a leak report, which fires only after 10 s on the monotonic
clock, so the wasm run really waited and collected. `detectCollection` shows a collected object
reads back as null.

### U40. Headless PSI cannot parenthesize or promote a string template: a NullPointerException — OPEN, LATENT (found 2026-11-10)

Write-back mutates Kotlin PSI with no IDE around it. Two kinds of `replace` reformat the new code:
- an operand whose new expression needs parentheses (`a + b` with `b` replaced by `c ?: d`);
- a `$name` string-template entry replaced by an expression that needs `${…}`.

Both go through `CodeStyleManager`, which the headless environment does not register. They
throw a `NullPointerException`. The same is true on Kotlin 2.2 and on 2.4 with
`HeadlessPsiMutations`; `HeadlessPsiMutationsTest` pins both (PR #222, which ran the same cases on
main at Kotlin 2.2). Write-back has never reached these paths (on 2.2 it would have crashed), so
nothing is broken today. A future edit that needs parentheses or a template promotion must build
the text itself (offset-based, as `ContractWriteBack` does) rather than call `replace`.

### U39. A double-click right after a screen settles can select a component instance without opening it — OPEN, CAUSE UNRESOLVED; NARROWED (found 2026-10-27)

**What happened.** The editor E2E test K1 double-clicks the SummaryCard instance
just after the screen has loaded. On CI it failed on the first attempt three
times in one day (runs for #150, #151 and #152, none of which touched the
editor), and passed on each rerun. The failure's DOM dump shows the instance
**selected**, the outline still the screen's, and no hint. The first click's
select took effect; the component did not open.

**Narrowed (2026-10-27, from the failed run's artifacts and the code).**
- The dump cannot tell "the double-click only selected" from "the open was
  asked for and its request never answered": both leave the instance selected
  and the screen's outline. The relay's log does not list requests, so "no
  component requested" (this entry's first wording) was not shown.
- All three failures were **K1**, the only test that intercepts the editor's
  component requests (CDP `Fetch`, to answer as an older relay). E14 and E14n
  double-click the same instance just after the same load, with nothing
  intercepted, and passed in all three (attempt 1 of runs 40414857422,
  40426997869 and 40444065720: K1 failed, E14 and E14n passed). That points at the test's
  interception (a paused request whose continue failed is never answered)
  at least as much as at the editor.
- The earlier suspicion (the first click's select recomposes the canvas and
  withdraws the selection boxes) does not fit the code: selecting re-renders
  the DOM panels and the overlay, not the preview tree, so the boxes stay.

**Instrumented.** K1 now records every request it intercepts and whether its
continue succeeded, and prints that with the Enter fallback's note and in a
failure. The next occurrence says which case it was.

**Workaround in the test (#153).** K1 presses Enter, the same open path,
when the double-click appears to have only selected, and says so in the CI
output. The editor itself is unchanged.

### U38. After switching to an app's own editor, the browser can keep running the bundled one — FIXED for tools 0.3.13, browser re-run pending (found 2026-10-21)

**What happened.** `keliver-portal` serves the editor on :8096 with
`python3 -m http.server`, which sends `Last-Modified` and no cache headers. A
browser that opened the bundled generic editor on :8096 (an app without its
own editor, or `--no-editor-build`) and then opens the app's own editor
(scaffolded by `keliver-new-editor.sh`) on the same port may reuse its cached
`index.html`, which names the generic editor's loader (`web-spike.js`), so the
canvas keeps running the generic editor: no app presenters, and opaque
components stay placeholders. Seen while verifying tools 0.3.12: a headless
Chrome profile requested only `/favicon.ico` from the per-app editor's server
(everything else from cache) and showed the placeholder; a fresh profile
loaded the app's loader and wasm and drew the compiled component.

**Workaround.** A hard reload (or a private window) after changing which
editor `keliver-portal` serves.

**Fix (2026-10-27).** `keliver-portal` serves the editor with a small
`http.server` subclass: every response says `Cache-Control: no-store`, and a
conditional request is answered in full. `no-cache` alone was not enough
(review of #143): the browser revalidates with `If-Modified-Since`, and since
the bundled editor and an app's own one share file names and either can be the
older file, `http.server` answered 304 and the first editor stayed. Checked
with curl: `no-store` on every response, and a request carrying a later
`If-Modified-Since` gets 200 with the file. Not yet re-run in a browser against
the 0.3.12 reproduction (a headless Chrome profile that opened the bundled
editor first).

### U37. Any edit of a screen whose Bindings interface extends one from another file broke its compile — FIXED in tools 0.3.12 (found 2026-10-20)

**What happened.** A screen whose Bindings interface extends a type declared in
another file (`interface HomeScreenBindings : BaseBindings { … }`) and reads a
field or action that interface inherits (`StyledText(text = b.title)`, `title`
declared in `BaseBindings`). Any edit of the screen in the editor (or through
MCP) — even one that touched another statement — made contract write-back
declare that member in the screen's interface,
`/** TODO(portal): … */ val title: String get() = ""` (or `fun open() {}`, or
`val rows: List<Row> get() = emptyList()` plus a second `interface Row`). That
redeclares an inherited member without `override` (and a list's item type
beside its own), so the written file no longer compiled. Found by an
independent reviewer and reproduced twice through the relay: on a plain binding,
and on an Int arithmetic operand (K7, `fontSize = b.size * 2`: `val size: Int
get() = 0` was added). A supertype
declared in the SAME file did the same: its members were declared again too.

**Why.** Contract write-back compared the members the document reads with the
ones the screen's interface declares itself, and added each one missing. It did
not look at the interface's supertypes, and it did not use what ingest already
knew: the contract's `unlistedFieldsUnknown` (K4) says when the interface is not
read whole in its file, so a member it does not declare there may be inherited,
with any type.

**Fix.** Write-back never declares a member that could be inherited:
- a member a supertype declared in the same file declares counts as declared (a
  field that is really new is still declared, as before);
- an interface that extends a type declared in another file gains no member at
  all, as an interface declared in another file never did.

What the editor cannot tell — whether a field or action the file neither
declares nor reads yet is inherited or new — it does not write, because either
spelling may not compile: declaring it could redeclare an inherited member, and
a bare `b.fresh` does not compile if nothing declares it. So when the contract
says the interface is not read whole (it extends a type from another file, or is
itself declared in another file), an edit that makes the screen read such a
member is refused when it is made, through the relay's write-back preflight
(§7a), with the reason: "the screen would read `fresh`, which this file neither
declares nor reads yet, so the editor cannot tell whether it exists: … — make
this change in code". A member the file already reads through its bindings
parameter (anywhere in the screen function, RawCode included: `b.x`, `b.go()`,
`b::go`) is vouched for, and so is one the file read when the relay last read it:
the undo of deleting a screen's only `b.title` is written. A `b` that names
something else where it is read — a lambda's or local function's parameter, a
loop variable, a local `val` — vouches for nothing (`forEach { b -> b.length }`
does not make `length` a bindings member). A component with a required event
inserted into such a screen starts bound to a new action and is refused the same
way. A supertype nested in a declaration of the same file (`: Outer.Base`) is
read as declared in the file.

This changes what K4 allowed on a screen whose interface is not in its file: a
plain binding of a field the file does not read was written, and compiled only
if the other file declared it; it is now refused. A screen that takes no
bindings parameter is refused as before.

**Follow-up (not done).** The editor still refuses an inherited member the file
does not read yet, although the supertype's declaration is usually in the same
project. Reading the supertype from the other source files the relay already
knows (the screens and components directories) would let write-back tell
inherited from new and accept those edits; it needs the relay to resolve a name
across files and to re-read a screen when that other file changes, so it is left
for a later change.

**Affects** contract write-back since it was added (P2b-a, 2026-07-16): every
tools bundle up to and including 0.3.11. Libraries are not affected
(`portal-ingest` and `portal-relay` ship only in the tools bundle). On an older
bundle, declare the field in the screen's interface with `override` before
binding it in the editor, or keep such screens' Bindings interface free of
supertypes from other files. A file the bug already wrote keeps the members it
added: delete each `TODO(portal)` member that redeclares an inherited one (the
compiler names them: "'title' hides member of supertype 'BaseBindings' and needs
an 'override' modifier").

### U36. Any web page open in the developer's browser could drive the relay — FIXED in tools 0.3.11 (found 2026-10-17)

**What happened.** Every relay endpoint answered `Access-Control-Allow-Origin: *`,
allowed GET, POST, PUT and any header, and nothing checked the `Host` header.
A page on any site, open in the developer's browser while the relay ran, could
therefore read the relay (projects, screens, documents) and call its
write endpoints: submit ops, change screens through write-back, and publish
signed bundles. A DNS-rebinding page (a name that first resolves to its own
server, then to `127.0.0.1`) could do the same. This did not depend on the
interface the relay listened on (U35): a browser reaches loopback. Found in
the review of the U35 fix.

**Fix.** Every request passes one check before its handler runs (the relay's
server applies it to every context, including ones registered outside
`Relay.kt`):
- `Host` must name this machine: `localhost`, a loopback address, the
  emulators' `10.0.2.2` / `10.0.3.2`, or the address the connection arrived on
  (a phone using the LAN address with `KELIVER_RELAY_BIND=all`). Any other name
  is refused, which is what DNS rebinding sends. So is a tunnel or proxy that
  passes its own host name through to the relay; the documented tunnel route
  (`DEVICE_PROOF.md` §3) serves a published directory, not the relay.
- A request with an `Origin` must come from `http(s)://localhost`, `127.0.0.1`
  or `[::1]` (any port). The CORS headers echo that origin, never `*`. A
  preflight is answered by the same rule. Any port means any other web server
  on the developer's machine is trusted too: a local page is the developer's.
- A request without an `Origin` (a native host, curl, the MCP server) passes,
  unless a browser marked it `Sec-Fetch-Site: cross-site` or `same-site` (an
  `<img>` or link on a page of another site, or of another localhost port).

Refusals are 403, and the handler does not run. Every endpoint that changes
state refuses GET (`/ops`, `/undo` and `/redo` were the ones that did not),
because a browser marks only some cross-site GETs (see `RelayAccess.admit`);
`RelayAccessTest` fails if a new endpoint neither checks its method nor is
listed as read-only. The `/http-record*` endpoints keep their own stricter
checks (loopback peer, configured origin, token) after this one.

**Affects** every tools bundle up to and including 0.3.10; **fixed in tools
0.3.11** (2026-10-19). On an older bundle, don't keep the relay running while
browsing other sites.

### U35. The relay and the editor's file server listened on every network interface — FIXED in tools 0.3.11 (found 2026-10-17)

**What happened.** `portal-relay` created its server with `InetSocketAddress(PORT)`,
which listens on all interfaces, and `keliver-portal` / `keliver-dev.sh` served the
editor with `python3 -m http.server`, which does too. The relay has write
endpoints: anyone who could reach the machine on its network could edit an app's
screens, change its source through write-back, and publish signed bundles. Found
while adding the preview image pass-through (whose endpoint checks the caller);
on the machine where it was found, the macOS firewall was off.

**Fix.** The relay listens on `127.0.0.1` only. `KELIVER_RELAY_BIND=all` opts in
to every interface (the documented use: a physical iPhone reaching a Debug relay
over Wi-Fi, `DEVICE_PROOF.md`); the relay prints a warning at start, and
`keliver-portal` / `keliver-dev.sh` print one to the terminal. Any other value
is refused before anything starts (the relay exits 64). The relay also refuses
to start when something already answers on its port on `127.0.0.1` or `::1`,
instead of binding beside it. Every script that serves the editor binds
`127.0.0.1`. Emulators (`10.0.2.2`), simulators and `adb reverse` all arrive on
loopback, so no other documented route changes.

**Still listening on every interface:** `keliver-dev.sh` (this repository's
own dev loop) starts `:portal-device-guest:serveDevelopmentZipline` on `:8080`.
That is Zipline's own development server: it serves the read-only development
guest JavaScript and a directory listing of it, and where it listens cannot be
set from here.

**Affects** every tools bundle up to and including 0.3.10; **fixed in tools
0.3.11** (2026-10-19). On an older bundle, run the relay on a trusted network or
with the macOS firewall on.

### U34. The first relay publish after another Gradle build failed in the Kotlin/JS compiler — WORKED AROUND in tools 0.3.10 (found 2026-10-14, cause not known)

Found in the 2026-10 adoption proof (`ADOPTION_RETRO_2026-10.md`, "Dev-loop friction").

**What.** A `POST /publish` failed on its first try with "Internal compiler error" in the
Kotlin/JS link, after another Gradle build of the same app (a `jsNodeTest` run), and passed
when run again. (The proof's working notes also record one first-try `BUILD FAILED` two
seconds in, which passed on a retry; its output was not kept.)
The relay then kept only the last 30 lines of Gradle output, so the stack trace was lost.

**Tried on 2026-10-17, none reproduced it.** All on that app (Kotlin 2.2.0, Gradle 9.0.0,
Zipline 1.22.0), comparing the publish task's result with a retry:
* a test build, then the publish task, with nothing changed (all up to date);
* a source change, a test build, then the Production publish task, twice;
* the same through the Development publish task, which shares its incremental caches with
  the test link;
* a test build and the publish task started together, three times;
* the test build in one Gradle user home and the publish in another, and back;
* the test build on JDK 17 and the publish on JDK 21 (the `java` on `PATH` a relay
  started without `JAVA_HOME` gives its builds), and back.

**Worked around.** Every publish keeps its whole Gradle output in `<store>/publish-logs/`
(the response names the file), so the next occurrence has its stack trace. A publish whose
build fails with "Internal compiler error" or "Backend Internal error" is built once more,
never twice, with both outputs kept; any other failure is reported at once. A crash that
the app's code causes on every build therefore costs one extra build per publish (the relay
answers nothing else meanwhile) and is reported as "publish FAILED after one retry"
(`PublishRetry`, `PublishLogsTest`). `keliver-publish` (CI) does not retry: its output goes
to the console, and a CI job is rerun as a whole.

**Still open.** The cause, and the two-second `BUILD FAILED`. When it happens again, attach
the publish log to this entry.

### U33. Editing a text with an escape or a `$` changed what the screen says — FIXED in tools 0.3.10 (found 2026-10-16)

Found changing a real app's screen through the web editor (the D14 round-trip on a
product-proof app's guest, 13 screens; see `ADOPTION_RETRO_2026-10.md`).

**What.** The portal keeps a string's *value*; the `.kt` file holds a Kotlin *literal*.
Ingest decoded only `\"` and `\\`, and export encoded only those two, so:

* a heading written `text = "Your savings\nat a glance"` reached the editor as the
  characters `\` `n`: the canvas showed a literal `\n` (the device, which compiles the
  Kotlin, showed a line break);
* editing that text wrote back `"Your savings\\nat a glance today"`, so the next
  bundle showed a backslash and an `n` on the device: a one-line "surgical" diff that
  changed what the screen says;
* a `$` typed in the editor was written unescaped: `" $b"` became a string template
  that interpolated the screen's bindings parameter (it compiles, and prints an
  object's `toString()`);
* a template in the source (`"Hi $name"`) or a concatenation (`"a" + "b"`) was taken
  for a literal: the canvas showed it as text (`a" + "b` for the second);
* separately, the editor's Text field was an `<input type="text">`, which strips
  newlines from its value, so the first keystroke in a multi-line text joined the
  lines.

**Fixed.** `portal-core` has one pair, `kotlinStringLiteral` and
`parseKotlinStringLiteral`. Ingest decodes every Kotlin escape (`\n \t \r \b \' \"
\\ \$ \uXXXX`) and refuses a template, a raw string, a concatenation or a malformed
escape, which keeps them as code (RawCode) instead of misreading them as text (the
idiomatic constant `${'$'}` is read as a `$`). The
exporter (through `portal-schema-codegen`) encodes `\ " $` and control characters,
in props, string lists and component arguments; preview mock args use the same parser;
the relay's hand-written JSON for component defaults and flows now
escapes control characters. The editor's Text field is a `<textarea>`, so a line break
can be kept and typed. Export also writes C1 controls, U+2028/2029, U+FEFF and a lone
surrogate as `\uXXXX`.
Tests: `StringLiteralRoundTripTest` (ingest, surgical write-back, templates, helper
round-trip). On the real guest: 13 screens, 0 RawCode; editing the two-line heading
in the editor wrote `"…\nat a glance today"` and a typed `$b` wrote `\$b`, each a
one-line diff.

**Behaviour change when upgrading.** A widget whose literal argument holds a template
(`Card(title = "Total: ${b.total}") { … }`) or several literals in one action
(`{ b.go("a", "b") }`) used to ingest as a widget whose text was the template's source;
it is now RawCode, children included. A screen that met D14's "0 RawCode" can stop
meeting it. The remedy is the screen grammar's own: format the text in the presenter
and bind it (`title = b.totalLabel`). In-repo screens and fixtures have no such case.
Not changed: string-list items containing a comma still re-ingest as RawCode (the list
split is not quote-aware); route keys in flows still strip quotes by hand; a
`<textarea>` reports `\r\n` as `\n`, so editing a text that holds `\r\n` drops the `\r`.

### U27. The relay wrote the private signing key readable by every local user — FIXED in tools 0.3.6

Found building the reference app (`docs/REFERENCE_APP.md`), 2026-09-22.
`Relay.kt#ensureKeys()` created `<store>/keys/ed25519.priv` with
`File.writeText`, so its mode was whatever the umask gave. Reproduced
2026-09-24 against the **released tools 0.3.5 bundle** — its own relay and
adopt script, driven by `scripts/keliver-key-permissions-check.sh` in disposable
stores (`docs/superpowers/evidence/u27/before.txt`); the Linux runner measured
the same 0644 (`superpowers/evidence/reference-app/ci-run-35967437120/key-modes.txt`):

| case | released 0.3.5 | after this fix |
|---|---|---|
| fresh store, umask 022 | `ed25519.priv` **644**, `keys/` 755 | 600, 700 |
| fresh store, umask 000 | **666**, 777 | 600, 700 — and the store directory, which the relay's store claim creates **777** under this umask, is reported and publishing refused until `chmod o-w` |
| adopting a legacy 644 key (`keliver-adopt-legacy-store.sh`) | copied **644**, `--force` too | 600, as a pair; the legacy copy left alone and named as readable |
| store on a macOS FAT image (mounted `noowners`) | key created, "generated" | start refused (exit 78), no key created |
| an existing 644 key | used silently | reported every start; `/publish` refused; **mode not changed** |

Traversal is why the 644 mattered: every directory from the home to the key was
755 (`.keliver-portal`, `apps/`, the store, `keys/`), and on the Mac this was
measured on the home directory itself is 755. Nothing on the path stopped
another local user.

**The fix** (`portal-relay/src/main/kotlin/SigningKeys.kt`):

* A new private key is owner-only from the moment the file exists: created
  `O_EXCL` with mode 0600, **empty**, in a 0700 staging directory under `keys/`;
  its mode read back; only then the key bytes written and synced, and the file
  hard-linked into place (a link never replaces a name; there is no fallback —
  a move would be a check followed by a replacing rename). Not write-then-chmod.
  A umask can only remove bits; umask 000 is in the check.
* It is created only when the read-back shows protection holds. A mode that
  reads back with a bit that was never requested (macOS FAT: `rw-------` reads
  back `rwx------`) means the filesystem does not apply modes, and a macOS
  volume mounted `noowners` makes every local user the owner of every file — the
  JVM cannot see mount flags, so the relay asks `/sbin/mount` for the volume
  holding the key (by device), and a table it cannot read is "unverified", not
  "fine". Either way the empty staged file is discarded, no key bytes are
  written, and the start fails saying so.
* `keys/` is created 0700; the public key 0644 (minus the umask). A fresh key
  is not put into an existing `keys/` that other users can write.
* `keliver-adopt-legacy-store.sh` copies the identity **as a pair** (both
  halves or neither; `--force` replaces both) through a `mktemp -d` staging
  directory inside `keys/`: an empty file created under umask 077, its mode read
  back before a byte is written, then `ln` into place (`mv -f` with `--force`).
  It refuses a `keys/` others can write, a filesystem that does not apply the
  mode, and a `noowners` volume, and cleans up its staging on exit.
* No key material is printed: messages carry paths, modes and owners only. The
  check searches every log and publish response it produced for every private
  key it made (pattern read from the file) and finds none.

**What "owner-only" is checked as.** Both files present; `ed25519.priv` has no
group or other bits; `keys/` and `ed25519.pub` are not writable by group or
other; `ed25519.priv` and `keys/` are owned by the user running the relay; the
store directory is not world-writable (group-write is not flagged: under a
user-private-group umask, 002 on Debian and Ubuntu, every directory is
group-writable by a group of one) and is owned by the relay's user — no key is
generated into a store directory another user owns; and, for a new key, the
mode read back is the one requested and the volume does not ignore ownership.

**Existing stores — the compatibility policy.** Every store created before this
has a 0644 key, including any real one. The relay never changes an existing key
or its mode and never rotates it: tightening cannot undo an exposure that has
already happened, so whether that identity is still trusted is the owner's
decision, not the relay's. Instead:

* every start prints a warning naming what is wrong and the exact commands that
  keep the identity and fix the modes —
  `chmod o-w '<store>' && chmod 700 '<store>/keys' && chmod 600 '<store>/keys/ed25519.priv' && chmod go-w '<store>/keys/ed25519.pub'`
  (paths shell-quoted, a `'` in them escaped) — and says that doing so does not
  undo earlier exposure;
* `POST /publish`, the relay's signing path, is **refused** while the identity is
  not owner-only, cannot be checked, or is half a pair (U29), before anything is
  compiled. Editing is unaffected: it never uses the key;
* where no chmod can help — the filesystem does not apply modes or ignores
  ownership, or another user owns the files — it says so instead.

Measured in the check (section D): the warning and the refusal appear, the modes
and the key are unchanged, the printed commands run as printed, and afterwards
the warning is gone and publish passes the gate, reaching the build, with the
same identity.

**Verified** (`docs/superpowers/evidence/u27/`): `SigningKeysTest` 14/0 (one
runs the printed commands through `/bin/sh` on a path containing `'`); the
check **61 passed / 0 failed** on macOS (2 skipped: the cross-user read); the
released 0.3.5 bundle fails 36 of the same 63 (25 pass, 2 skipped); `keliver-verify-signed-bundle.sh`
with a relay-created 0600 key — a bundle signed with it verifies with Zipline's
`ManifestVerifier`, a tampered one and a foreign key do not (3/0); the store
checks that exercise the relay and adoption still pass (store-home, resolver
failure, legacy compat, store identity, store recovery). **Cross-user read, on
Linux:** `portal-tools.yml` run 35969910149 (head `b162fb83e`), and again run
36468669380 on the final code (`f6aa5e61d`, same result), ran the check on
the GitHub-hosted runner with a second account created for the run — **63
passed, 0 failed, 0 skipped**: that account could read a world-readable file in
the store directory but not the private key, under umask 022 and 000, and a vfat
loop mount was refused for both the relay and adoption
(`evidence/u27/linux-ci-35969910149.txt`). Every other portable check in that
run passed. Not available on this Mac (no second account reachable without a
password).

**Not covered.** POSIX modes and owners: ACLs are not examined. Directories
above the store (`apps/`, `.keliver-portal`, the home) are not checked — under
umask 000 the relay's store claim creates them 777, and only the store directory
itself is reported. Linux ownership-remapping mounts (idmapped, `all_squash`)
and network filesystems' server-side checks are taken at their reported modes,
and for an EXISTING key on a filesystem that ignores modes (Linux vfat) the
chmod advice is printed although it cannot help. The gate is the relay's
`/publish`: a Gradle build run directly — `portal-published-guest` or an
adopter's own signing block in `build.gradle` — signs with whatever key is in
the store. The store's other files keep umask modes. **Not released:** the
published tools 0.3.5 relay still creates 0644 keys, and the reference app's
CI, which uses that bundle, still measures it.

### U29. Half a signing identity was silently regenerated — FIXED in tools 0.3.6

Found reproducing U27, 2026-09-24. `ensureKeys()` returned only when BOTH key
files existed; with either missing it generated a new pair and wrote both.
Measured against the released tools 0.3.5 relay (`evidence/u27/before.txt`,
section E): with `ed25519.pub` moved aside, the next start **replaced the private
key**; with `ed25519.priv` moved aside, it **replaced the public key** that hosts
embed. No message either way — a rotation, the failure U23 was about, through a
different door. (It also hid inside `keliver-store-recovery-check.sh`, whose
fixture stores hold only a public key: every relay booted on one replaced it.)

Now: one file without the other is never completed by generating. The relay
still starts — editing does not use the key, and a store holding only the public
key is a legitimate verify-only setup — warns at every start, and refuses
`/publish`, saying which half is missing and what recovers it: a missing public
key is determined by the private one (restore it from a backup; Keliver does not
derive it), a missing private key cannot be recovered (restore it, or begin a
new identity on purpose). A generation that fails after placing the private key
withdraws it (only if it is still byte-for-byte the one it placed); only a crash
in the instant between the two links can leave half a pair, and the next start
reports it rather than repairing it. `keliver-adopt-legacy-store.sh --force`
replaces the pair with two renames; interrupted between them it leaves a
mismatched pair, and says to check `keys/` when either rename fails. `SigningKeysTest.halfAnIdentityIsReportedAndLeftAsItWas`,
and the check's section E, both directions.

### U28. The generic host's production mode logged a false `codeLoadFailed` on every start — FIXED for tools 0.3.13

Found in the reference app's production run, 2026-09-22. In production mode
`portal-device-android`'s `MainActivity.kt:112` starts the manifest flow at `""`
and sets the real URL only when `/bundles/latest` answers. Treehouse tries the
empty one first, so every production launch logs

```
E PortalDevice: codeLoadFailed: Expected URL scheme 'http' or 'https' but no scheme was found for
```

before the real load succeeds (or is rightly refused). Nothing wrong loads, but
anything that reports `codeLoadFailed` — an adopter's crash reporting, or a
check that greps for it — sees a failure on every start. The reference app's
`ci/device.sh` asserts the *signature* failure specifically for that reason. A
fix is to not emit until the lookup has a URL.

**Scope.** The generic hosts built from source have a production mode:
`portal-device-android` without `keliver.devOnlyHost`, and `portal-device-ios`
launched with `prod`. Both had the bug. The tools bundle's host is
development-only (it refuses `mode=prod`), and the scaffolded production hosts
create their Treehouse app only once the URL is known (the reference app's P2
asserts it). **Fix (2026-10-27):** in both generic hosts the manifest flow
starts empty-handed (`MutableStateFlow<String?>(null)`, `filterNotNull()`), so
nothing is emitted before the lookup has a URL. Checked by compiling
(`:portal-device-android:compileDebugKotlin`,
`:portal-device-ios:compileKotlinIosSimulatorArm64`); no device run of that
mode on either platform.

### U32. The iOS host's `TEAM_ID` setting did nothing, and `Config.local.xcconfig` was never read — FIXED in tools 0.3.9 (found 2026-10-12)

Found while preparing W7 (`docs/DEVICE_PROOF.md`). No device build was run;
measured with `xcodebuild -showBuildSettings` on the template's project: with
`TEAM_ID=ABCDE12345` in the released `Config.xcconfig`, `TEAM_ID` was set and
`DEVELOPMENT_TEAM` was not; with the fix and the id only in
`Config.local.xcconfig`, `DEVELOPMENT_TEAM = ABCDE12345`.

**What happened.** `keliver-new-ios-host.sh` writes
`host-ios/Configuration/Config.xcconfig` with `TEAM_ID=` and a comment: "for a
device, set TEAM_ID here (or in a gitignored Config.local.xcconfig)". Nothing
read `TEAM_ID`: the Xcode project names no `DEVELOPMENT_TEAM` (on purpose; the
self-test refuses one), and the xcconfig had no `DEVELOPMENT_TEAM = $(TEAM_ID)`.
Nothing included `Config.local.xcconfig` either, although the scaffolder
gitignores it. So following the comment, a device build still failed with
"Signing for iosApp requires a development team". Simulator builds are not
signed and were unaffected (all CI so far).

**Affected:** iOS hosts scaffolded by tools 0.3.7 and 0.3.8 (not `--embed`,
which writes no Xcode project).

**Workaround for those hosts:** add `DEVELOPMENT_TEAM=<team id>` to
`host-ios/Configuration/Config.xcconfig`, or pass `DEVELOPMENT_TEAM=<team id>` to
`xcodebuild`, or pick the team in Xcode (Signing & Capabilities; that writes it
into the project file).

**Fix:** the template sets `DEVELOPMENT_TEAM=$(TEAM_ID)` and ends with
`#include? "Config.local.xcconfig"`. Shipped in tools 0.3.9.

### U31. The publish signing block exposed the private key: argv, `--info` logs, `.gradle/` — FIXED in tools 0.3.7 (2026-10-07)

Found on 2026-10-07 while acting on the independent review of W3 (PR #90). The
review asked whether the key landed in Gradle's execution history; following
that up showed more.

**Affected:**
- `scripts/templates/publish/signing.gradle`, as written into apps by tools
  **0.3.6**, the published release, and by both 0.3.7 candidates;
- this repository's `portal-published-guest/build.gradle`, which signs with
  the owner's real store key.

**What happened.** Both set the Zipline compile task's `signingKeys`.
`ZiplineCompileTask` 1.22 (read from its bytecode) runs the compiler through
`ExecOperations.javaexec` with an argument `--sign <algorithm>:<name>:<private
key hex>`. And `ManifestSigningKey`, which holds the raw key, is `Serializable`
and an `@Input`.

**Measured** on this session's disposable apps (keys disposable; checks printed
true/false only, never the key):
- `.gradle/9.0.0/executionHistory/executionHistory.bin` held the raw 32-byte
  key in all three apps checked. The file is **0644** under 0755 directories,
  so other local users can read it. That bypasses U27's owner-only key file.
- One `--info` build printed the key in full in the log, on the `--sign` line.
  Through a Gradle daemon, `--info` also writes it to
  `$GRADLE_USER_HOME/daemon/<version>/daemon-*.out.log` (mode 0600), as
  measured by the review of the fix.
- `ps`: the review sampled the Zipline child JVM 4 times with the old block,
  without `--info`. All 4 showed `--sign` with the key in hex.

**Fix.** The compile task no longer gets a key. A last action of the task
(`doLast`) signs the manifest the task wrote, in the Gradle process, with
Zipline's own `ManifestSigner`. The task's only key-related input is a SHA-256
id of the key, so a changed key still rebuilds the bundle.

**Measured** on a disposable app after the fix, with an `--info` build:
- the manifest verifies against the store's public key;
- no `--sign` argument in `ps` or in the log;
- the key is in neither the log nor the new `executionHistory.bin`.

The block also stops depending on its position below `kotlin {}`.

**Upgrade.** `keliver-new-publish-target.sh` replaces a block that is exactly
the 0.3.6 one in place, and refuses an edited one. The adopter guide says what
to do next:
- delete `.gradle/*/executionHistory/`, but keep `.gradle/keliver-store-path`,
  the store binding;
- treat the key as exposed if others could have read it.

It changes nothing else, not even `keliver.portal.json`. The upgrade also
refuses an app that configures `signingKeys` elsewhere.

**Also measured by the independent review of the fix** (#91):
- the manifest the new block signs is byte-identical to the one Zipline signs
  itself with the same key (Ed25519 is deterministic);
- an incremental compile re-signs, and the result verifies;
- an unchanged rebuild is UP-TO-DATE and stays signed;
- a key change rebuilds, and the result verifies with the new key;
- the Production variant signs too;
- `ZiplineCompileTask` is not `@CacheableTask`, so there is no build-cache
  entry to worry about.

A malformed key file now fails the build without quoting the file: okio's own
error would quote the whole string.

**Not fixed here.**
- Keys that were already exposed. There is no rotation procedure yet (W8).
- `sample/guest` signs through `zipline { signingKeys }` with a sample key that
  is public in its source anyway.
- `reference/inventory/ci/ios.sh` and the reference-app route still build from
  the published 0.3.6 tools zip by default. So they write the old block, with
  disposable keys.
- `ManifestSigner.sign` replaces the signature map. A signature from an
  adopter's own `zipline { signingKeys }` would be dropped, but the scaffolder
  refuses such apps.
- A CRLF `build.gradle` comes back with LF line endings, as with the append.
- Any copy of the old block an adopter edited by hand.

### U30. `syncPortalKey` empties its directory through symlinks, and ignores failures — FIXED in tools 0.3.9 (W8; found 2026-10-11)

> **Fixed** in `portal-device-android/build.gradle`'s `syncPortalKey`, with
> `generatePortalKey`'s pattern:
> - a link at `build/portalKeys` itself is refused;
> - the tree is deleted with `Files.walk` + `Files.delete`, which never follow
>   a link;
> - the key is written with `CREATE_NEW`;
> - the build fails unless the directory then holds exactly what the task
>   wrote.
>
> **Measured locally** (the development-only shape, `-Pkeliver.devOnlyHost=true`):
> - a link planted inside the directory, pointing at a directory holding a
>   file: the link is removed, and the target and its file are untouched;
> - a link at the directory itself: the task fails ("is a symbolic link"), and
>   the target is untouched.
>
> Not in tools 0.3.8: it changes the development host's build, and 0.3.8's
> candidate had already been verified.


Found by the independent review of the #77 fix, 2026-09-24.
`portal-device-android/build.gradle`'s `syncPortalKey` empties
`build/portalKeys` with Groovy's `deleteDir()`, which recurses through a symlink
into its target and returns `false` instead of throwing. MEASURED on the iOS
task's identical first-fix code (`superpowers/evidence/issue-77/fix-hardening-committed.txt`):
a symlink planted in the directory got **its target emptied**, and a plant that
could not be deleted **survived a green build**. On Android the directory is an
`assets.srcDirs` entry, so a surviving plant ships as an asset, and a link to a
real directory — a store, say — would have that directory's contents deleted by
the next build. Not measured on Android itself; the code is the same call.
The fix is the one `generatePortalKey` now has (`Files.walk` + `Files.delete`,
then check the directory holds exactly the expected file). Not fixed here: #77
was scoped to the iOS generated-source hole.

### U19. Live preview appeared not to re-render after a presenter action — CAUSE UNRESOLVED

> **Read this first (2026-09-11).** Two causal explanations have now been
> written here and both are withdrawn. The second one — "an idle host schedules
> no frames" — was measured and is **false**: the editor's host delivers 60
> frames per second continuously, driven by the editor's own frame pump, in
> every state including before Live is pressed. Published `portal-editor:0.3.3`
> handles both synchronous actions and asynchronous presenter completions
> correctly. The original `0 → 1 → 1 → 1` observation has not reproduced under
> any condition tried and its **cause is unknown**.
>
> The two `HostWakeSignal` changes below were unproven and have been
> **removed** (`b4102945f`); `portal-editor`'s wasmJsMain sources and klib dump
> are identical to `v0.3.3` again. Full trace and per-arm measurements:
> `docs/superpowers/evidence/adopter-preview-route/U19-RECONCILIATION.md`.
>
> Status is **previously observed, currently unreproduced, cause unresolved** —
> not "fixed", and not "never happened". The observation was recorded faithfully
> and has not been explained.
>
> Everything below is preserved as the record of what was observed and claimed,
> in order, including the parts now known to be wrong.

**The earlier causal wording here was wrong and is withdrawn.** It said state
was "discarded between dispatches". State was never discarded.

**What was believed to have happened — also withdrawn, see the note above.**
The editor runs the live-preview guest composition
on its own `BroadcastFrameClock` and ticks it from the HOST's frames
(`EditorShell.kt`, the `while (true) { withFrameNanos { guestClock.sendFrame } }`
loop). That is one-directional. A preview action wrote presenter state, which
invalidated the **guest** composition — and the guest then waited for a frame
that never came, because an idle host schedules no frames and nothing told it
otherwise. The presenter's own state advanced correctly the whole time; the
canvas kept showing the first frame until some unrelated event (a document
edit, a tree reload) happened to re-render the host.

**Evidence that separated the explanations.** A temporary instrumented preview
logged presenter identity, state before/after each action, and each frame:

```
compose: presenter#1 count=0        <- exactly ONE composition, ever
frame#1 tally=0 tallied
route: frame#1 action=add           <- canvas tap
dispatch: presenter#1 count 0 -> 1  <- state DID advance
route: frame#1 action=add           <- State Inspector, SAME frame + presenter
dispatch: presenter#1 count 1 -> 2  <- and advanced again
```

State inspector still read `0 tallied` throughout. Both dispatch routes reached
the same live presenter. So: not a presenter reset, not a stale callback, not a
registration mistake — a stale **display**. Applying an unrelated document edit
then made the canvas jump straight to `2 tallied`, confirming the value was
there all along.

The earlier `0 → 1 → 1 → 1` reading is explained too: the first tap also
changed the selection, which re-rendered the host and produced the one frame
that showed `1`.

**Fix** (`portal-editor`): `HostWakeSignal` — a state the host composition
reads, bumped by `LiveEngine.dispatch`. A live dispatch now invalidates the
host, the host schedules a frame, the loop ticks the guest clock, and the
presenter's new frame is composed. Two lines of behaviour, in the module that
owns the coupling. Both dispatch routes go through `LiveEngine.dispatch`, so
canvas taps and the State Inspector's ⚡ buttons are both covered.

**Intended resets are preserved**: `LivePresenterHost` still keys the presenter
on `"screen:persona"`, so changing screen or persona starts fresh, and
`LiveEngine.stop()` still ends the session and clears live values.

**Regression**: `portal-editor/src/wasmJsTest/.../LivePreviewDispatchTest.kt`,
2 tests. `threeActionsAdvanceThePreviewedValue` drives the real
`LivePresenterHost` + `LiveEngine.dispatch` + `PreviewBindings` path under the
editor's actual two-clock arrangement, with a host that only produces frames
when woken, and requires `0 → 1 → 2 → 3`. **Failing before the fix** with
`actual <[0 tallied, 0 tallied, 0 tallied, 0 tallied]>`.
`intendedResetBoundariesStillReset` covers screen change, session stop, and
restart.

**Verified from a fresh external app** built against a local candidate
`portal-editor`: browser preview `0 → 1 → 2 → 3`, and the same unchanged
presenter on the device `0 → 1 → 2 → 3`.

**Part 2 — asynchronous presenter state (2026-09-11).** `HostWakeSignal` was
bumped by `LiveEngine.dispatch`, which covers only state written *inside* an
action. A presenter also writes state from a coroutine: a `LaunchedEffect`
completes and there is no dispatch to wake anything. Under a host that only
frames when invalidated, that update asked for **no frame at all**.

Fixed by moving the wake to the guest clock itself:
`newGuestFrameClock()` = `BroadcastFrameClock { HostWakeSignal.wake() }`
(`portal-editor/src/wasmJsMain/kotlin/HostWakeSignal.kt`). A
`BroadcastFrameClock` reports the moment it gains its first awaiter, which is
exactly the moment the guest has work it cannot do without a frame — an action,
a coroutine, or a guest animation alike. It is edge-triggered, so an idle
editor stays idle: no polling, no unconditional animation loop.

**Regression**: `LivePreviewAsyncTest.kt`, 3 tests, driving the host as well as
the guest — a host recomposer, the editor's frame pump, and a driver that
produces a frame only while the host has pending work. Failing before the
change:

```
anAsyncCompletionReachesThePreviewWithNoInteraction
    the completion must ask the host for a frame; it asked for none
workStartedByAnActionLandsAfterTheDispatchRenderSettles
    the action's own rendering. Expected <loading>, actual <idle>
pendingWorkFromAnEndedSessionIsNeverDelivered
    the presenter's own async start reached the preview. Expected <loading>, actual <idle>
```

**A correction to the paragraph above.** "Still true in published 0.3.3" is not
supported by what a browser actually does, and is withdrawn as stated. Running
the whole route again from a fresh external app (`ledger`) against **published**
`dev.keliver:portal-editor:0.3.3` from Central, in Chrome 152 both headless and
headed, every case passed: three canvas taps gave `0 → 1 → 2 → 3`, and an async
completion reached the canvas and the State Inspector with no interaction — the
last measured after six seconds of complete quiet, with no polling of the page
at all. The published editor did **not** reproduce U19 in that app.

So the mechanism is real (the harness above shows the guest asking for zero
frames), but the browser condition it depends on — a host composition that goes
idle while the guest has work — was not reproduced here, and the earlier
`0 → 1 → 1 → 1` browser reading remains unexplained. What the fix guarantees is
that a guest invalidation asks for a frame **regardless of the host's scheduling
policy**; what it does not establish is how often a browser leaves the host
idle. See `docs/superpowers/evidence/adopter-preview-route/U19-ASYNC.md`.

**Release scope.** Both parts are in `portal-editor`, a **Maven** artifact; the
tools bundle does not carry them. Neither is released.

---

**Part 3 — the reconciliation (2026-09-11).** The harness that produced both
"failing before" results was traced against Compose 1.8.2's actual sources and
found to withhold frames production delivers: its pump awaited the parent clock
directly, so the pump's awaiter never counted toward
`Recomposer.hasBroadcastFrameClockAwaiters`, and the driver refused to send
frames. Production's pump is a `LaunchedEffect` inside the host composition, so
its awaiter makes the recomposer request a browser frame every frame, forever.

Measured with identical instrumentation across three published variants
(`v0.3.3` with no wake, part 1, part 2), same app and browser, separate origins,
fresh profiles, no service workers, empty cache storage:

| | before Live | Live idle | after Stop | async completion | tap |
|---|---|---|---|---|---|
| v0.3.3, no wake | 60.2 frames/s | 59.9/s | 59.9/s | 154 ms, +0 host recompositions | +0 |
| part 1 | 60.0/s | 59.9/s | 59.9/s | 155 ms, +0 | +1 each |
| part 2 | 59.9/s | 59.9/s | 60.3/s | 155 ms, +2 | +1 to +2 |

Both patches are behaviourally indistinguishable from doing nothing, and add
recomposition. The corrected harness (`PreviewTestEditor.kt`) passes all five
live-preview tests with **both** wake mechanisms removed.

**Status: previously observed, currently unreproduced, cause unresolved.** No
production defect was reproduced; the wake changes were removed in `b4102945f`.
No hypothesis for the original observation has supporting evidence, so none is
recorded here as more or less likely than another.

Evidence: `docs/superpowers/evidence/adopter-preview-route/`.

### U16. `get_document` silently returned an empty document for a qualified screen id — FIXED (both halves)

**What.** `list_screens` returns bare names (`["home"]`), and `get_document`
expected that bare form. Passing the qualified form the relay's own log prints
(`default/home`) returned a *different*, empty document under the
double-prefixed name `default/default_home`, with no error.

**Fixed at the MCP layer** in `portal-mcp` `Tools.normalizeScreen` +
`rejectUnknownScreen`: a leading `<project>/` matching the resolved project is
stripped, and an unknown screen returns `isError` naming the valid ids.
Applied to `get_document`, `apply_ops`, `undo` and `redo`.
Regression: `ScreenIdTest`, 7 cases.

**Fixed at the relay layer** in `a3b9651ad`: `GET /doc` for a screen the app
does not have is now **404** naming the known screens. It used to mint the
document — and because the engine materialises a document's backing file, that
"read" created `<screen>.kt` and `Compiled_<screen>.kt` inside the app's source
tree. Verified through the packaged relay from a fresh scaffold:
`HTTP 404 {"error":"no screen 'invoice' in project 'default'; known screens: home"}`
with the source tree unchanged. See
`docs/superpowers/evidence/adopter-store-and-guide/`.

### U17. One document store was shared by every app on the machine — FIXED

**What.** `storeDir()` defaulted to `~/.keliver-portal`, a machine-global
directory. Nothing tied a store to a repo, so with two scaffolded apps running:

* app B's `/screens` listed app A's screens, and opening one wrote
  `<screen>.kt` + `Compiled_<screen>.kt` into **app B's** source tree;
* starting app B **deleted** app A's documents, because `bootScan` retires
  store mirrors whose `.kt` is missing from the app it is serving.

This is what put `feed.kt` into a freshly scaffolded cart app during the M4
case-2 setup.

**Fixed** in `a3b9651ad`. Ownership rules: a store belongs to exactly one repo;
the default is `~/.keliver-portal/apps/<slug>-<hash of the repo path>`; never
inside the app's source tree; persists across restarts; an explicit store (or
`PORTAL_STORE`, which used to be **silently ignored**) is honoured but records
its owner and refuses a second repo with an actionable error.

Regression: two-app script (2 failures before, 9 passes after) plus
`PortalStoreOwnershipTest` (5 cases).

**Follow-ups completed in `546164fc2`:**

* **Consumers unified.** Relocating the store left four behind:
  `portal-published-guest` signed with `~/.keliver-portal/keys`, both device
  hosts embedded the public key from there, and `keliver-record-http.sh`
  resolved the old default. Reproduced with disposable state — the relay minted
  an identity in the per-app store and the publisher produced an **unsigned
  bundle**. All four now use `scripts/keliver-store-path.sh`;
  `StoreContractTest` asserts that script agrees with `PortalConfig.storeDir()`.
  Verified by publishing a bundle signed `portal-ed25519` and checking it with
  Zipline's own `ManifestVerifier` against the store's public key, checks ON,
  plus a tamper case that must fail.
* **Ownership acquisition made atomic.** `claimStoreFor` was `exists()` then
  `writeText()`; a 16-thread test showed **16 of 16** simultaneous claimants
  winning an unowned store. Now `CREATE_NEW`. `StoreClaimRaceTest` (3 cases)
  and a process-level check: exactly one relay survives, the loser alters
  neither marker nor sources, and the owner still restarts.
* **Upgrade path.** The relay reports what a legacy `~/.keliver-portal` still
  holds and points at `scripts/keliver-adopt-legacy-store.sh`, which copies per
  file into one **named** app — never moving, deleting, overwriting without
  `--force`, or guessing which repo owns an ambiguous global store.
  `keliver-legacy-compat-check.sh`, 14 cases on disposable fixtures.
* **Test isolation enforced.** `scripts/keliver-test-isolation-guard.sh`
  refuses to start a test relay unless the JVM's effective `user.home` and the
  resolved store are both inside the disposable root. Setting `HOME` is not
  enough — that is how the real store was written to.

**Remaining limitations.**

* Pre-relocation content in a developer's `~/.keliver-portal` top level is left
  where it is and is no longer read. Nothing is deleted; the adopt route or an
  explicit `store` brings it back for the one app that owns it.
* The `.gradle/keliver-store-path` pointer lives in the app's `.gradle`
  directory. **Resolved in `b890abca0`**: `keliver-init` now scaffolds a
  `.gitignore`, and `scripts/keliver-adopter-tree-check.sh` asserts a
  scaffolded app's `git status` stays empty across an ordinary portal run and a
  build (before: 5 failures; after: 8/0, and 8/0 from the bundle). An app
  scaffolded by an OLDER keliver-init still has no `.gitignore` and will show
  `.gradle/` as untracked.
* Verified on macOS only. The `user.home`-versus-`HOME` divergence that caused
  the incident is macOS-specific in its details; Linux and CI behaviour is
  **inferred from the code**, not executed.

### U23. Renaming or moving an app directory silently rotates its signing identity — FIXED, released in tools 0.3.5

**Symptoms:** your documents look empty, or a device rejects a bundle you just
published, after the app directory was renamed or moved — or after you launched
it through a symlink (see U25.1, which reaches this outcome with no rename).
Nothing has been destroyed; see *Recovery* in [U24].

Found by independent review of PR #74, in code that **shipped in tools 0.3.4**.
Not introduced by that PR and not fixed in it: the fix is a behaviour change in
store resolution and needs its own verification and release.

`PortalConfig.appStoreName` derives the default store from the app's canonical
absolute path:

```kotlin
val abs = repoDir.absoluteFile.canonicalFile.path
val digest = java.security.MessageDigest.getInstance("SHA-256").digest(abs.toByteArray())
```

Rename `~/work/myapp` to `~/work/checkout`, or move it to another disk, and the
relay resolves a *different* store, finds no keys, and `ensureKeys()` mints a
**fresh Ed25519 keypair**. Consequences:

* bundles published before the move no longer verify against the new identity;
* a production host built earlier embeds the old public key and will reject
  newly signed manifests;
* documents and drafts under the old store are orphaned.

It is silent — `legacyStoreOrNull` deliberately excludes `apps`, so a sibling
per-app store is never reported. Before 0.3.4 (one global store) a rename could
not rotate the identity.

**Nothing is deleted.** The old store, keypair included, is intact at
`~/.keliver-portal/apps/<old-slug>-<oldhash>/`. Screen documents are derived
state — the boot scan re-ingests them from the `.kt` files in git — so only
unsaved drafts are genuinely at risk. Blast radius today is one machine: there
is no external adopter and no deployed production bundle.

**Recovery, and the trap in it — see U24.**

**Fixed on `fix/store-identity-u23-u25`; not in any released bundle.** Two
changes, both in the contract now written down in
[`STORE_IDENTITY.md`](STORE_IDENTITY.md):

1. `PortalConfig.storeDir()` now reads `<app>/.gradle/keliver-store-path`, the
   pointer the relay writes after a successful claim. The shell mirror has
   always documented and implemented that step; the function it calls
   authoritative did not. The pointer travels with a renamed directory, so a
   moved app now *finds* its own store instead of deriving a new name.
2. Whether it may USE it is `claimStoreFor`'s decision, and a path mismatch is
   still refused — the pointer cannot tell a move from a `cp -a`. What changed
   is that the refusal is a clean message naming `keliver-store-recover.sh`
   (and, for a copy, the pointer to delete), and the relay exits 70 with it
   rather than throwing `ExceptionInInitializerError`.

So a rename is now **loud and one command away** instead of silent. No new
keypair is minted at any point.

Observed before (relay at `ec10e191a`) and after, in
`scripts/keliver-store-identity-repro.sh`:

```
before   R1 the renamed app silently got a DIFFERENT identity (8ca57a27… -> a1c40dcb…)
after    R1 the renamed app was refused, and told how to recover
         R2b the signing identity survived the relocation (6df6e8d8…)
```

### U24. `claimStoreFor` refuses the recovery its own error message recommends — FIXED, released in tools 0.3.5

Found by the same review; also shipped in 0.3.4, also unfixed here.

The store-conflict error tells the user:

> Fix: remove "store" from this app's keliver.portal.json to get its own
> store, or point it at a directory this app alone uses.

But the `owner` marker records the canonical repo path at claim time:

```kotlin
val me = repoDir.absoluteFile.canonicalFile.path
```

So after a rename (U23), pointing `"store"` back at the old directory to recover
the identity and documents makes `me` the *new* path and `theirs` the *old*
one. They differ, `claimStoreFor` throws, and the relay **refuses to boot**,
reporting that the store "already belongs to another app" — which is the same
app. The only way out is hand-editing the `owner` file, which nothing documents.

This is what makes U23 feel like corruption when it is not. **Manual recovery:**
edit `<store>/owner` to the app's current canonical path (`cd <app> && pwd -P`),
or copy `keys/` out of the old store into the new one.

**Fixed on `fix/store-identity-u23-u25`; not in any released bundle.**

The suggested fix above — reclaim when the recorded owner path no longer exists
— was **deliberately not implemented**. Absence is not proof of ownership: an
unmounted volume, a deleted-and-recreated directory, or any app that happens to
sit at an unused path would all pass it, and the prize is a private signing key.
`claimStoreFor` now says exactly that when the owner path is missing, and still
refuses.

What replaced it is an explicit operation, `scripts/keliver-store-recover.sh`,
which every refusal now names. It rewrites `<store>/owner` and the app's pointer
and does nothing else: no key is read, written, copied or generated (the
public-key fingerprint is printed before and after), no documents or bundles are
touched, and two stores are never merged. It refuses, changing nothing, when the
recorded owner is still live on that store, when the app already has a store of
its own holding an identity or documents, or when another recovery holds the
`owner.lock`. The old advice — "point `store` at a directory this app alone
uses" — is gone from the conflict message, because following it was the trap.

Verified end to end through the packaged command in
`scripts/keliver-store-recovery-check.sh`: a Zipline manifest signed before the
move verifies against the public key the app resolves after it, the app
restarts normally, an unrelated app is unaffected and still refused, and two
plausible claimants racing to recover one store produce exactly one winner with
nothing but the owner marker changed.

**The first version of this command did not hold up, and the review that caught
it is worth recording.** `keliver-store-recover.sh` as first written reported
success in three situations where the binding did not exist:

1. **`owner` and the pointer are two writes.** With `.gradle` a regular file —
   or any other unusable pointer destination — `owner` was rewritten, the
   pointer write failed, and the command exited 0. The store was then owned by
   an app that did not resolve to it: U23's shape, reached through the tool
   meant to fix it. The destination is now probe-written before anything is
   mutated, both writes are rolled back if either fails, and success is
   **defined by re-running the resolver**, not by exit status.
2. **It checked the DEFAULT store, not the effective one.** An app pinned by
   `"store"` in `keliver.portal.json`, or bound by a pointer, to store B could
   "recover" store A and go on resolving B. Validation now asks the resolver
   what the app selects *and by which rule* (`keliver-store-path.sh --explain`),
   refuses when a committed setting outranks the command, and no longer reads a
   resolver refusal as "this app has no store". `PORTAL_STORE` is ignored,
   loudly, for the same reason: a one-run override must not decide a permanent
   binding.
3. **An `owner` already naming this app was treated as "nothing to do".**
   `claimStoreFor` records the CANONICAL path, so after a symlink split BOTH
   stores name the same app — see U25.1. The command exited 0, the pointer was
   never written, and the relay went on refusing the split. The documented way
   out of a split now works: the pointer is established and verified, and the
   unselected store is untouched.

A fourth item came out of the same review: a per-store lock does not serialize
two recoveries aiming at *different* stores for one app, and does not serialize
the relay, which performs the same two-sided update at startup. The lock is now
the APP's (`<app>/.gradle/keliver-store.lock`, `mkdir`-created so the shell and
the JVM share it) and the relay takes it too, waiting up to 20s and then
refusing to start rather than interleaving. A relay that is ALREADY running
still does not hold it — stop the portal before recovering. That limitation is
documented in [`STORE_IDENTITY.md`](STORE_IDENTITY.md).

**A second review round found the transaction lifecycle wrong as well.** Three
more, all reproduced:

5. **The signal trap made things worse, not better.** It released both locks
   and returned — and bash RESUMES at the interrupted statement once a handler
   returns, so a `TERM` between the owner write and the pointer write dropped
   the locks and then went on to finish the update and report success. `INT`
   and `TERM` are now handled explicitly: before the transaction commits they
   restore both sides **while still holding the locks**, verify the
   restoration, and exit non-zero; after it commits they leave it alone. The
   handler exits rather than returning, further signals are ignored while
   unwinding, and every mutation re-checks an aborting flag. `SIGKILL` is
   stated as unrecoverable rather than papered over.
6. **Restoration was neither exact nor verified.** The previous owner was held
   in a shell variable via `$(...)`, which strips trailing newlines, and
   whether the pointer existed was a boolean beside its text. Both sides are
   now copied as FILES into a per-run backup directory under `<app>/.gradle`,
   every copy and every restore is `cmp`-verified, and a restoration that fails
   keeps the backup and reports the real partial state with the commands to fix
   it by hand — instead of deleting the backup and printing "unchanged".
7. **The relay resolved the store BEFORE taking the lock.** A start that waited
   on a recovery in flight then claimed the store it had selected before that
   recovery ran, and wrote that stale answer back into the pointer — undoing
   the rebinding it had just waited for. Resolution, claim and pointer write
   are now one transaction inside the lock.

Also from that round: the stale-lock takeover added in item 4 could delete a
lock a different contender had acquired between the liveness check and the
deletion. The takeover is now *claimed* by renaming the `pid` marker aside —
exactly one contender can — and the claim is content-checked before the
directory is cleared. `StoreLockTest` drives that interleaving through a seam
rather than hoping to hit it by timing.

**A fourth round made the liveness test three-valued.** The takeover asked a
yes/no question — "is the holder gone?" — and answered it with the failure of
`kill -0` and then of `ps -p`. Three shapes reached "gone" that were nothing of
the kind: a marker wider than the arithmetic (`ps` says *process id too large*,
which is not absence), a numeric marker above `pid_t`, and a `ps` that could
not run at all (no `/proc`) — the last of which would steal a LIVE holder's
lock. The verdict is now ALIVE / GONE / UNKNOWN, only GONE permits a takeover,
and the inspector must find the asking process before it is trusted about
another. `--holder-state <pid>` prints the verdict, and `StoreLockTest` asserts
the shell and the JVM agree marker for marker, including under a forced-absent
inspector. Permission-denied inspection is ALIVE: EPERM means the process
exists.

**A third round removed the hole in the lock itself.** `withStoreLock` ran the
block anyway when it could not create the lock — the single-writer guarantee
announced and then waived, and waived exactly when the filesystem was behaving
unusually. Worse, a `mkdir` that failed because the lock existed followed by an
`exists()` that found it gone — the holder releasing in between — took that
same path. There is now **no unlocked path**: a vanished lock is retried, a
lock that genuinely cannot be created refuses, and a holder marker that cannot
be written is a failed acquisition rather than a lock nobody can identify. An
app tree where `<app>/.gradle` is unwritable therefore refuses to start; that
is a deliberate behaviour change, recorded in
[`STORE_IDENTITY.md`](STORE_IDENTITY.md). The JVM's release path also matched
the shell's and now removes the lock only while its marker still names this
process, on both the `finally` and shutdown-hook routes.

### U25. Four smaller store/host issues found by the PR #74 review — ALL FOUR FIXED, released in tools 0.3.5

All shipped in 0.3.4, all deferred for the same reason. Each is fail-safe today;
none is a security hole.

1. **A symlinked final path component splits one app across two stores.**
   `PortalConfig.appStoreName` canonicalises the path for the *hash* but not for
   the *slug*:

   ```kotlin
   val abs  = repoDir.absoluteFile.canonicalFile.path   // hash: canonical
   val slug = repoDir.absoluteFile.name.lowercase()...  // slug: NOT canonical
   ```

   This bites twice.

   *Kotlin vs Kotlin — and this reaches [U23]'s outcome with no rename at all.*
   With `~/work/current -> ~/work/app-v2`, launching `PORTAL_REPO=~/work/current`
   resolves `apps/current-<h>` and launching `PORTAL_REPO=~/work/app-v2`
   resolves `apps/app-v2-<h>`: **the same app, two stores, two signing
   identities, chosen by which path you happened to type.** Nothing warns,
   because `claimStoreFor` writes the *canonical* path as the owner, so both
   markers agree and neither conflicts.

   *Kotlin vs shell.* `keliver-store-path.sh` canonicalises both, so the relay
   resolves `apps/current-<h>` while the script reports `apps/app-v2-<h>`.
   Before the relay has ever booted there (so `.gradle/keliver-store-path` does
   not exist yet) the guest build finds no key and emits an **unsigned** bundle.
   Fails safe, and self-heals once the pointer is written.

   `StoreContractTest` uses only `Files.createTempDirectory` paths, so it
   structurally cannot catch either. Related: the Python slug uses
   Unicode-aware `isalnum()`, the Kotlin regex is ASCII `[^a-z0-9._-]`, so
   `café` slugs differently in each.

   **FIXED, released in tools 0.3.5** (`fix/store-identity-u23-u25`). The slug now comes from
   the CANONICAL basename, and is computed over its **UTF-8 bytes** with runs of
   `-` collapsed and the ends trimmed — Kotlin mapped UTF-16 code *units* and
   Python code *points*, so an astral character produced `--` in one and `-` in
   the other; bytes leave nothing to disagree about. Measured before the fix:
   `caf----5f6f6b5b` (Kotlin) versus `café---5f6f6b5b` (shell) for `café-☕`;
   after, both `caf-9c8fe456`.

   Because only the slug can differ from an existing 0.3.4 store directory (the
   hash was always canonical), the default resolution now scans for an existing
   `apps` entry ending in `-<hash>`: none means a first boot, exactly one is
   adopted with a printed notice, and **more than one is refused** rather than
   guessed between — that is the split having already happened, and it is what
   `keliver-store-recover.sh --store` is for. `StoreContractTest` gained real
   symlinked and Unicode directories, and `StoreIdentityTest` covers the slug
   rule directly.

   Recovering out of an existing split is covered by C8 in
   `keliver-store-recovery-check.sh`, and it is checked by *resolving and
   starting the relay* afterwards rather than by the command's exit status —
   the first version of the command exited 0 there while leaving the split in
   place (see [U24]).
2. **`HostTrustPolicy.HEX` accepts any length.** An Ed25519 public key is
   exactly 64 hex chars, but `^[0-9a-fA-F]+$` has no length bound, so a
   truncated `ed25519.pub` returns `ProductionVerified` and `decodeHex()` then
   throws in `onCreate` — a crash instead of the refusal screen. **Fail-closed**:
   nothing is fetched and verification is never skipped, so the U22 claim holds.

   **FIXED, released in tools 0.3.5.** The bound is `^[0-9a-fA-F]{64}$`, the refusal names
   the length it got, and `HostTrustPolicyTest` covers empty, 62, 63 (the odd
   length that threw), 66, 64-but-not-hex and a leading space — plus the
   invariant that anything `ProductionVerified` decodes to exactly 32 bytes, so
   the policy can no longer bless something `decodeHex` will reject.
3. **`-Pkeliver.devOnlyHost` silently means the other mode for some values.**

   > **This entry was WRONG and is corrected here.** It claimed only the exact
   > string `true` is accepted and that `=1` and `=yes` both yield `false`.
   > Measured against Groovy's `String.toBoolean()` before changing anything:
   >
   > ```
   > 'true' 'TRUE' 'True' 'tRuE' -> true      '1' -> true      'y'  -> true
   > 'false' '0' 'no' 'on' ''    -> false     'yes' -> false
   > ```
   >
   > So it is case-insensitive, `1` and `y` DO work, and the real hazard is the
   > opposite of what was recorded: `-Pkeliver.devOnlyHost=yes` and `=on`
   > silently yield **false**, building a production-shaped host for someone who
   > asked for the development-only one. A bare `-Pkeliver.devOnlyHost` (no
   > `=`) is the empty string, also false — that part was right.

   Backstopped by `build-portal-tools.sh`, which refuses to package an APK
   containing `assets/portal_ed25519.pub`, so a typo cannot ship a builder's key.

   **FIXED, released in tools 0.3.5.** The accepted forms are documented and everything else
   is refused: `true 1 yes on` and `false 0 no off`, case-insensitive and
   trimmed. A bare flag is rejected with the fix in the message rather than
   guessed, because guessing is how this class of bug starts.
4. **`keliverStoreDir` warns and falls back to `~/.keliver-portal`** when
   `keliver-store-path.sh` cannot run (no `java` or `python3`). The guest would
   then sign with one identity while the relay uses another — the mismatch the
   helper exists to prevent — behind a `logger.warn` that is invisible in `-q`
   builds.

   **FIXED, released in tools 0.3.5.** Reproduced first, with `python3` replaced by a stub
   that exits 127: a disposable app resolved `apps/probeapp-bce953ee` with a
   healthy resolver and **`~/.keliver-portal`** — the legacy global store, which
   on a developer's machine usually holds a real signing identity — with a
   broken one. There is no fallback now. A resolver that is missing, or that
   exits non-zero, or that prints nothing, fails the build with the resolver
   path, the exit code, its stderr and what to install. Exit 3 (a split store)
   already failed and still does.

   **The cost it first had, and no longer has.** The three consumers resolved
   the store at CONFIGURATION time, and Gradle configures every project, so a
   resolver that could not run failed *any* task — including `:portal-relay:test`
   and `apiCheck`, which need no signing identity at all. That was recorded here
   as an open limitation. It is now closed: each consumer wires the resolver into
   a `Provider` that only the task consuming an identity queries.

   * `portal-device-android` — `syncPortalKey`'s source is a provider;
     `-Pkeliver.devOnlyHost=true` short-circuits before it, so the
     development-only host never consults a store at all. It is no longer a
     `Sync`: it empties its output directory in its own action and runs every
     time, because output-directory *contents* are not part of Gradle's
     up-to-date check and that directory is an `assets.srcDirs` entry — measured,
     a foreign file planted there survives an UP-TO-DATE run of either shape.
   * `portal-device-ios` — `generatePortalKey`'s inputs are providers.

     **Asymmetry, recorded not fixed — and worse than first written.** (As it
     stood before the 2026-09-24 fix below; the foreign-file half is now fixed.)
     The iOS host had neither half of the Android hardening. There is no `devOnlyHost`
     short-circuit, so every `compileKotlinIos*` consults the store. And
     `generatePortalKey` has the same foreign-file hole that was just closed on
     Android: `outputs.dir` with no `upToDateWhen { false }`, so a file planted
     in its output directory survives an UP-TO-DATE run. That directory is a
     `kotlin.srcDir`, which makes a planted file **Kotlin source compiled into
     the framework** — worse than a stale asset. Not fixed here because neither
     this machine nor Linux CI can build or verify the iOS target, and shipping
     an unverifiable change to a signing path is how this class of bug started.

     **Measured 2026-09-22 (#77), on a later machine that can build iOS**, in an
     isolated worktree of `main` with a disposable store holding a dummy key:
     a planted `Planted.kt` survives an UP-TO-DATE `generatePortalKey`
     (boundary 1); `compileKotlinIosSimulatorArm64` compiles it — `PLANTED` is in
     the module klib's link data beside `PORTAL_PUBLIC_KEY_HEX`; and with a
     public planted function, `linkDebugFrameworkIosSimulatorArm64` exports it
     in `PortalDeviceHost.h` and carries its compiled symbol in the binary
     (boundary 2, debug simulator framework). Release and `iosArm64` not
     measured.

     **Fixed 2026-09-24 — the foreign-file hole only.** `generatePortalKey` now
     empties its directory in its own action — without following symlinks,
     refusing when a directory between the build directory and it is a link,
     and failing rather than continuing when something cannot be deleted — writes
     the key file `CREATE_NEW`, checks
     that exactly `PortalPublicKey.kt` remains, refuses a store key that is not
     64 hex digits (it is spliced into source), and runs every time. Measured
     with `superpowers/evidence/issue-77/fix-repro.sh` and `fix-hardening.sh`,
     warm, on the debug simulator framework: the planted file is gone after the
     task, the klib holds nothing of it, and the framework exports and contains
     nothing of it; `PortalPublicKey.kt` is exactly the expected source and the
     key literal is still in the binary; with nothing planted, compile and link
     stay UP-TO-DATE; a planted symlink's target is left alone, an undeletable
     plant fails the build, and a non-hex key fails it. Release and `iosArm64`
     not measured. Not covered: `compileIosMainKotlinMetadata`, which compiles
     the same directory without the task (the linked framework does not use its
     output). The other half of the asymmetry — no `devOnlyHost` short-circuit,
     so every `compileKotlinIos*` consults the store — is unchanged.

     **The Android sibling still has the deletion flaw: U30.**
   * `portal-published-guest` — the one that could not be expressed through the
     `zipline { signingKeys { … } }` extension, because membership of that
     container is fixed while the build file is read. The provider goes onto
     `ZiplineCompileTask.signingKeys` instead, from a `configureEach` placed
     below the `kotlin {}` block.

     **The ordering rule, at the fourth attempt.** The zipline plugin writes
     `signingKeys` from the compile task's **registration action**, and those
     tasks are registered when the JS binaries are created — by
     `binaries.executable()` inside `kotlin { js { … } }`. Gradle splices a
     registration action into the container's action chain **at the position
     `register()` was called**: actions added before it run before it, actions
     added after it run after it and win.

     So the only thing that matters is where the statement sits. It now sits
     **below** the `kotlin {}` block. Measured: the identical statement above
     the block → `unsigned.signatures = {}` with a key present; below it →
     signed.

     Three earlier write-ups of this were wrong, in three different ways — "the
     plugin's own afterEvaluate", "the task does not exist yet", "the
     registration action runs last". Two of them wrapped the wiring in
     `afterEvaluate`, which was never needed and hid the actual rule; that
     wrapper is gone. Each was corrected only because an independent review
     measured the ordering instead of reading it.

     Not covered: a `ZiplineCompileTask` registered *after* this statement would
     keep the plugin's value, because ours would again be the earlier action.
     Nothing registers one later today.

     A fifth attempt briefly added an `isEmpty()` guard, to fail closed if the
     plugin ever registered no compile task. It is gone. `isEmpty()` **realizes**
     the collection — measured, four Kotlin/JS + Zipline tasks realized during
     configuration of *every* build, including `:portal-relay:test`, `apiCheck`
     and IDE sync, which is the shape of cost this whole change exists to
     remove. What it bought is narrow rather than nothing: a renamed class stops
     the build file compiling, and no compile task at all means no bundle to
     ship unsigned. The one case it did cover — the class still exists but a
     future plugin registers none of that type while something else produces the
     bundle — is now caught only by the gate, at release time. Narrow, and
     stated rather than claimed away. It also silently invalidated
     the measurement below: with the guard present, moving the statement above
     `kotlin {}` made configuration *abort*, so the "build still succeeds while
     the gate fails" transcript could not have been produced by that code.

     It is still a shape that depends on where a statement sits, so it is
     **gated** rather than trusted. `scripts/keliver-guest-signing-check.sh`
     builds the guest bundle against a disposable store with a key and asserts
     the manifest is signed, and against one without and asserts it is not.
     Measured against the code as it now stands: moving the statement back
     **above** the `kotlin {}` block makes the gate fail loudly —
     `passed: 3 failed: 1` — while the BUILD still succeeds. It is the WIRING
     that fails silently, which is exactly why this needs a gate and not a
     comment. The gate builds the Development variant and
     runs in `portal-tools.yml`, which fires on `portal-tools-v*` tags and on
     `workflow_dispatch`: a release-time and on-demand gate, not a per-commit
     one.

   "I could not find out whether you have a signing key" is not "you have no
   signing key": when resolution fails, the compile task fails rather than
   quietly shipping an unsigned bundle.

   Resolution is memoised per build — including the failure, which is rethrown —
   so lazy querying does not re-run the resolver subprocess per consumer.

   `-Pkeliver.portalStore=<dir>` remains the deliberate build-only escape. It is
   a **warning, not a check**: it reports that the build's identity may differ
   from the relay's, and nothing verifies that they agree. It bypasses the split
   refusal, and the relay does not see it. It is printed at QUIET level so `-q`
   cannot hide it, and `keliver-device-host-hygiene-check.sh` greps the build log
   for that line, because surviving `-q` into a log nobody reads is not
   visibility. (It is not the only scripted caller any more —
   `keliver-guest-signing-check.sh` and C16d pass it too — but it is the only one
   that asserts the warning while *assembling an APK*.)

   That assertion is **mode-dependent**, and asserting it unconditionally was
   wrong: Linux CI run 34771348310 failed on exactly the two development-only
   builds. The dev-only host short-circuits before the resolver accessor, so it
   emits no warning — and the *absence* is the evidence that the short-circuit
   holds. Both directions are now asserted.

   **Still open, recorded rather than fixed.** The resolver accessor reads
   `rootProject.ext` and calls `p.logger`/`p.findProperty` from providers that
   are queried at execution time. Under `--configuration-cache` this currently
   works, but a cached entry would bake in the resolved store path, so a rebind
   could be ignored until the entry is invalidated; under Project Isolation the
   cross-project `rootProject.ext` read is a violation. Neither mode is enabled
   here. A `ValueSource` is the correct home for the resolver subprocess and
   would give per-build memoisation for free. Not done in this block.

### The disposable-parent refusal — FIXED (a repository check; not part of the tools bundle)

Eleven scripts (`keliver-store-recovery-check.sh`, `keliver-adopter-acceptance.sh`,
`keliver-guest-signing-check.sh` and eight more) mint throwaway stores, public
keys and signing keys beneath a parent directory the caller names. Seven run in
CI. Ten go through `keliver_make_run_dir`; `keliver-verify-signed-bundle.sh`
calls the refusal directly, because its layout is fixed. A mistyped argument
is a key written into the developer's real store.

`keliver_make_run_dir` now refuses a parent inside the real portal store — under
the shell's `HOME` *and* the JVM's `user.home`, which differ on macOS — the
Gradle home, `$PORTAL_STORE`, or the home directory itself.

**It failed open three times before it worked**, each time found by an
independent review, each time by comparing strings:

1. `cd "$(dirname "$1")" && pwd -P` produced an empty string when the parent's
   parent did not exist, matched nothing, and let the run proceed. Measured: an
   `ed25519.priv` written inside a `.keliver-portal` tree.
2. macOS filesystems are case-insensitive by default, so `~/.KELIVER-PORTAL` is
   the same device and inode as `~/.keliver-portal` while every case-sensitive
   pattern missed it. Measured: the same outcome again.
3. A `..` segment past a component that did not exist yet survived into the path
   `mkdir -p` later created, and the kernel resolved it elsewhere. Measured: a
   run directory created *inside* the store.

It now compares **device+inode** for every existing ancestor; refuses `..`
outright, and `/`, and a dangling symlink; and re-runs the whole check on the
canonical path *after* `mkdir -p` and `cd`, which is the only placement a
spelling cannot hide from. The `stat` flavour is probed rather than assumed — the
BSD-first order would have made the identity comparison **inert on Linux**, where
`-f` means `--file-system` — and a `stat` that cannot report device+inode makes
the guard refuse rather than silently fall back to matching names. "Could not
tell" is a distinct answer from "different", and both refuse.

A fourth and fifth failure followed the first three, and both were the guard
**writing** rather than allowing. `mkdir -p` necessarily runs *between* the two
checks, so a case-variant parent under a store that did not exist yet passed the
first check and was created — four directories, the store among them — before
the second refused it. Then the undo turned out to run only on the refusal path:
a `mkdir -p` that fails partway (an over-long component, ENOSPC, a read-only
volume) left what it had already made, which is the same store by a different
return. And the undo itself stopped at the first level `mkdir` had never
reached, so it removed nothing at all in that case.

A sixth and seventh followed those. `mktemp -d` was a fourth exit with no undo
while three separate comments claimed every exit was covered. And a `.` path
component defeated the undo entirely: `rmdir` fails with EINVAL on a basename of
`.`, for a reason that has nothing to do with the directory being occupied, so
the walk aborted at the first level and left the whole tree — store included —
while the call reported a clean refusal.

`keliver_make_run_dir` now normalises `.` segments and doubled slashes away (`..`
is refused instead, since it cannot be resolved against a directory that does not
exist yet, and `./scratch` is an ordinary thing for a caller to pass), **records**
the levels that did not exist rather than re-deriving them afterwards, and undoes
on every exit: refusal, failed `mkdir`, failed `cd`, failed `mktemp`. Recording
matters beyond tidiness — the old walk's only stop condition was string equality
with the deepest pre-existing level, and demonstrated in isolation, a chain it
could not match sent it climbing past that level toward `/`. A recorded list
cannot climb past anything. `rmdir` and never `rm -rf`, so anything that is not
empty stops it, and when it stops it says so rather than reporting a clean
refusal over a store still on disk.

`scripts/keliver-refusal-check.sh` is the regression suite: 93 assertions over
the spellings, the environment shapes, the legitimate parents that must keep
working, and — for the cases that matter — the **end state** of the filesystem
rather than only an exit code. An earlier version counted around the refusal
function, which contains no `mkdir`: measured, that assertion passed against a
guard stubbed to `return 0`. Run against the previous commit the suite reports
the leak above.

Two more followed, and both were platform-shaped. Expanding an empty array under
`set -u` is **fatal on bash 3.2**, which is `/bin/bash` on macOS — and the
recorded list is empty whenever the parent already exists, so an existing parent
that `mktemp` could not use killed the shell instead of returning. CI runs bash 5
and could never have caught it. And bash's `cd` is *logical* by default: it
cancels `link/..` textually, so a `..` traversing a symlink was gone before the
`..` refusal looked, and the guard's answer disagreed with the kernel's —
measured, that let a signing key be minted under the Gradle home through
`keliver-verify-signed-bundle.sh`, which was `mkdir`-ing its raw argument rather
than the path the refusal had vouched for. The guard resolves with `cd -P`,
checks `..` against the given spelling as well as the resolved one, and that
script now creates the vouched-for path.

An eighth followed: bash's `pwd -P` returns a **doubled leading slash** for a
path reached through a symlink to `/` — `//private/tmp/…` where `getcwd()`,
`/bin/pwd -P` and `realpath` all say `/private/tmp/…`. Every name-prefix
comparison downstream then failed to match, and measured, the same
`keliver-verify-signed-bundle.sh` created its store inside the Gradle home
again, by a different spelling. The leading slash is collapsed now.

`..` is refused **outright**, including spellings that reach nowhere protected —
`../scratch` is rejected. That is deliberate (a `..` cannot be resolved against a
directory that does not exist yet) rather than incidental, and it is pinned by an
assertion so it cannot be quietly relaxed or quietly widened.

A ninth and tenth were both one-sided fixes. The `//` collapse and the symlink
resolution were applied to the **candidate** path only; the protected roots were
compared as raw `$HOME/...` strings. Measured, that let through a `HOME` spelled
with a doubled slash, a `HOME` reached through a symlink, and a `~/.gradle` or
`~/.keliver-portal` that is itself a symlink onto another volume — an ordinary
developer setup — in every case where the protected subtree did not exist yet.
Both spellings of every root are emitted now. And `stat` follows no symlinks
without `-L` while `[ -d ]` does, so `keliver_same_dir` compared the *link's*
inode and answered "provably different" about one and the same directory: worse
than the unknown case, because the caller acts on it. `-L` on both flavours.

The suite carries a lint — an array declared empty and then expanded plainly is
fatal on 3.2, failing the suite for `keliver-*.sh` and reported for anything
else — and it took three attempts. The first caught two of ten fatal shapes. The
second caught all ten but introduced a name-global whitelist: an array appended
to *once*, or counted *once*, anywhere in the file was treated as safe
everywhere, which hid an append inside an `if` and a `${#x[@]}` test that does
not dominate the expansion — both fatal, and both caught by the version before
it. Dominance is not something a regex decides, so there is no whitelist now:
the lint errs toward false positives, and the one line it flagged in-tree was
made unconditionally safe rather than excused.

It also reported PASS whenever its scanner failed in any way other than an
`OSError` — measured, a plain `raise` inside it produced a traceback with no
failure marker, `$( )` discarded the exit status, and the lint said everything
was fine. It requires a positive completion sentinel and the scanner's exit
status now.

The fourth attempt moved it out of the suite into
`scripts/keliver-bash32-lint.py`, because as a heredoc it could only ever scan
the **live tree** — which holds one guarded expansion and no line carrying both
a guarded and an unguarded one, the single case its guard logic exists for.
Measured: replacing that logic with the crude per-line skip it had replaced, or
with a name-blind one, left the suite green. The suite now runs it against
thirteen fixtures that are fatal on 3.2 and five that are safe, and asserts the
exact finding set; both mutants fail that. The guard scan is brace-depth aware,
so a `}` from a nested `${#x[@]}` no longer ends a guard early (false positive)
and an escaped or quoted `${x[@]+` in a string no longer opens one that was
never there (false negative). A real false positive can be silenced with a
trailing `# lint: bash32-ok`.

`/bin/bash` is bash 3.2 on macOS and bash 5 on the Linux runner, so it is a
second parser only on macOS; the suite says which one it got rather than
implying two.

**The tenth failure was not a path spelling at all.** `KELIVER_JVM_HOME_MEMO`
caches the JVM's `user.home`, which is a protected root *because* `$HOME` is not
trusted — on macOS they differ. It was read straight from the environment, and
`-` was its own "java could not be run" marker, so any inherited value dropped
that root: measured, with `$HOME` pointed at a disposable directory, a parent
inside the **real** store was allowed. The refusal suite exports the memo for
speed, which is exactly how such a value arrives in practice. An inherited value
is honoured now only if it names a directory that exists, "java is absent" lives
in a separate non-exported flag, and every expansion is `${…:-}` — an *unset*
memo under `set -u` aborted the function, and an aborted refusal reads to the
caller exactly like an allowed one.

**That fix was not enough, and the eleventh and twelfth failures are its two
symmetric partners.** The seventeenth review measured both against `1c19804e6`,
each returning `0` on a parent inside the protected root and then creating two
directories there:

* `KELIVER_JVM_HOME_TRIED=1` — the memo was validated; the flag deciding whether
  the memo is ever *filled* was not. Any non-empty value means `java` is never
  asked and the JVM-home roots simply do not exist. The commit that introduced it
  described it as "a separate flag a caller cannot spell"; it is an ordinary
  global with a documented name, and the suite's own `memo_case` began by
  `unset`ting it, which is exactly what kept the new assertions from seeing it.
* `KELIVER_JVM_HOME_MEMO=<any directory that exists>` — the validation checked
  the memo for **shape** (absolute, and a directory), which rejects the three
  spellings that are invalid *as paths* and accepts the one that is a valid path
  and still a lie. And an honoured memo **replaces** the JVM root rather than
  adding to it, so a valid-looking value switches the real one off just as `-`
  did. Provenance was the property, and a shell global cannot carry provenance.

Both are gone rather than guarded. `keliver_protected_roots` asks `java` once per
call into a `local`, and there is no caller-settable variable in the path at all.
The cache was never a cache: `keliver_protected_roots` is only ever invoked as
`roots="$(keliver_protected_roots)"`, a command substitution, so both globals were
subshell-local and never reached the caller — measured, two consecutive refusals
spawned `java` twice and left both globals empty in the parent shell. The only
thing the memo ever sped up was the one caller that set it by hand, and that
caller was the hole. The suite pays ~90 JVM starts (about 25s in total) and
asserts the whole property — refuses, **and** leaves the protected tree
byte-identical — against a disposable fake `user.home` produced by a stub `java`,
rather than against `$HOME` as it used to.

**The thirteenth failure is not a variable or a path spelling — it is a lost
exit status.** `keliver_effective_jvm_home` was a single pipeline,
`java … | awk …`, so the command substitution carried **awk's** status, and awk
succeeds when it matches nothing. "java is not installed", "java crashed", "java
printed no `user.home`" and a real answer were therefore the same answer to every
caller: `rc=0` and an empty string. `keliver_protected_roots` read that empty
string as "there is no JVM root" and continued with the `$HOME` roots alone —
which is precisely the fallback the JVM root exists to prevent.

Measured against `53ed0637d`, with `$HOME` on a disposable directory and the
store under a *different* `user.home` (the macOS geometry, and the only one where
this root matters), all of these returned `0` from the refusal **and then created
directories inside the protected store**: java exiting 127, java exiting 1 with a
message, java printing a relative `user.home`, java printing an empty one, java
printing no `user.home` line, java printing two different ones, and java absent
from `PATH` entirely.

The invocation is unpiped now and its status is kept and checked; the answer must
be exactly one non-empty absolute path; and discovery failure returns 3 from
`keliver_protected_roots`, which every caller already treats as a refusal — before
any `mkdir`. There is no fallback to `$HOME` **in the guard**.

*Scoped deliberately, because the first draft of this paragraph overclaimed.*
Two scripts outside the guard carried the identical pipeline, and one carried the
explicit fallback too — `scripts/keliver-store-path.sh` and
`scripts/keliver-adopt-legacy-store.sh`. That paragraph recorded them as "not
fixed here … it wants its own change", and **#78 was that change.** Both are
fixed now; what follows is what it took, because the fix created a defect of its
own.

`keliver-store-path.sh` establishes its home or exits **4** — unpiped `java` with
its status checked, exactly one non-empty absolute `user.home`, and no `$HOME`
fallback. A relative `--home` is a usage error (2) rather than a per-caller
store. The home is only established **when it is needed**, so `PORTAL_STORE`
(step 1, answered before any home is read) still works on a machine with no java,
while `--default` refuses. The Gradle build does not discover at all: it passes
`--home System.getProperty('user.home')` from the JVM already running Gradle,
which *is* the authority.

**Removing the fallback broke a caller that was never checking the status.**
`keliver-adopt-legacy-store.sh` did `TARGET="$(resolver "$APP")"` with no `||`
and no `-n` test. A refusal arrived as `TARGET=""` — and `cd ""` **succeeds** in
bash, returning the cwd, so the "this app already uses the legacy store" guard
could not fire either. Every destination became `/<rel>`. Measured, with no java
on `PATH` and `--legacy` given: it attempted to copy the legacy **private signing
key** to `/keys/ed25519.priv`, printed `copied: keys/ed25519.priv`, and **exited
0**. macOS escaped it only because `/` is read-only under SIP; as root on Linux
it would have landed, outside any store, reported as success.

Three things were wrong there and all three are fixed: the unchecked status, the
unchecked `mkdir`/`cp` inside `copy_one` (which printed "copied" and incremented
the counter on failure), and the exit code, which is now non-zero when any copy
fails. Its own `java … | awk …` pipeline — the same lost status — is repaired
too. `scripts/keliver-store-home-check.sh` gates all of it and is wired into
`portal-tools.yml`; the bundled-caller rows fail against the pre-fix script with
exactly the tell above.

**The cost, stated:** `keliver-store-path.sh` ships in the tools bundle and its
callers there do not pass `--home`, so on a machine with no working `java` they
now fail with exit 4 instead of quietly answering against `$HOME`. On Linux,
where `$HOME` and `user.home` usually agree, that old answer was usually right.
The refusal is the price of not being silently wrong on macOS, where they do not.
See [`STORE_IDENTITY.md`](STORE_IDENTITY.md) §2.

**Consequence, stated because it is a real cost:** a machine with no working java cannot run these checks at all.
That is deliberate — refusing to run is recoverable, writing into the real store
is not. `keliver_require_isolated_store` had the same hole, passing an empty home
to the store resolver, and refuses now too.

Two of the new assertions were **structurally vacuous when first written**, found
by the targeted review of this very commit. `java_case` snapshotted only the fake
`user.home` tree, while two of its rows point elsewhere — one at the `$HOME` tree,
one at a legitimate parent — so for those rows the "byte-identical" PASS asserted
nothing. That is the same fix-one-operand-not-its-partner error this list exists
to record, committed inside the assertions written to catch it. Both protected
trees are watched now, cleanup is derived from the target rather than hardcoded,
and the discovery rows additionally assert **why** they refused — a refusal is
cheap to get by accident, and a fixture `PATH` missing one unrelated tool
produces `rc=2` too. Demonstrated against a mutant that drops the `$HOME` roots:
the HOME row now fails on both halves, where the old helper passed the tree half.

The local was briefly named `status`, which is a **read-only alias for `$?` in
zsh**. Sourced from a zsh prompt the assignment aborted the function, which
returned non-zero, which every caller reads as "discovery failed" — so the first
run of the new assertions refused *everything*, including legitimate parents, and
looked like a pass. The legitimate-parent control was the only assertion that
caught it, and it is why that control is now mandatory in each of these blocks.

`KELIVER_STAT_FMT` was the same shape one function along: the one cache
expansion still unguarded, where an `unset` under `set -u` killed the subshell
of a command substitution — which reads to the caller as an empty answer, not a
refusal. It is `${…:-}` now and asserted.

`~user/store` is the same unexpanded tilde one character along, and it walked
straight through the check added for `~/store` — measured, a run directory
created inside the named store. Both forms are refused now, for the given
argument as well as for `PORTAL_STORE`. A `PORTAL_STORE` of `/` was a silent
skip while the paragraph below claimed it got the same treatment as a `$HOME`
leaf; it does now. And the "protected set is unusable" signal was an unanchored
substring match over user-controlled paths, so a directory named after the
marker produced a refusal with a false explanation, while the function returned
success and a truncated list. It is a return status.

`PORTAL_STORE` was the last root resolved one-sidedly, and an unexpanded `~` —
single quotes in a Makefile, a CI yaml, an `.envrc` — made it name a literal
`~` directory under `$PWD`, leaving the real store protected by nothing.
Measured: a run directory created inside it. Both spellings are emitted now, and
an unexpanded `~` there refuses the whole run rather than silently protecting
the wrong path. A protected root that resolves to `/` gets the same treatment
for the opposite reason: protecting it would mean refusing every directory on
the machine, skipping it would leave the one tree that matters unprotected, so
it names the root and refuses. And `keliver-verify-signed-bundle.sh` — the one caller with no
second refusal, where every one of these leaks landed first — appeared in no
workflow and no check. It is asserted now.

**Coverage, stated exactly.** Both `portal-tools.yml` jobs are `ubuntu-latest`,
so CI exercises the GNU-`stat` path and the case-**sensitive** branch. The
case-**insensitive** branch — the one the whole identity comparison exists for,
and the only filesystem on which the mkdir-then-refuse undo is even reachable —
is exercised only by hand on a developer's Mac. The suite detects which
filesystem it is on and asserts the correct answer for that one; neither branch
is skipped, but only one of them runs in CI. Asserting the macOS answer
unconditionally is a mistake this suite made twice, and Linux CI caught it both
times.

### U26. The signed-bundle verification verified nothing — FIXED (a repository check; not part of the tools bundle)

Found while building the U23/U24 regressions, in tooling that shipped in
tools 0.3.4.

`scripts/keliver-verify-signed-bundle.sh` ends by running
`SignedBundleVerificationTest` and passing the manifest and public key as
`-Dkeliver.verify.*` on the Gradle command line. That sets them on the **Gradle
JVM**. Gradle forks a separate JVM for tests and does not pass its own system
properties down, and `portal-relay/build.gradle` forwarded nothing — so the test
read `null` for both, took its "skipped (no manifest/pubkey properties)" branch,
and returned success. The script then printed

> ==> signed bundle verifies against the store's public key

having verified nothing at all. Demonstrated by pointing it at paths that do not
exist:

```
$ ./gradlew :portal-relay:test --tests '*SignedBundleVerificationTest*' --rerun-tasks \
    -Dkeliver.verify.manifest=/nonexistent/m.json -Dkeliver.verify.pubkey=/nonexistent/k.pub
BUILD SUCCESSFUL in 9s
```

Nothing was mis-signed — the publisher and the hosts do agree, as the U26-free
parts of that script establish — but the final gate was decorative.

**Fixed** by forwarding exactly those properties to the test JVM in
`portal-relay/build.gradle`. The same command now fails with
`AssertionError: no manifest at /nonexistent/m.json`. Both tests also fail
rather than skip when a driver supplies *some* of their properties, since
partial configuration is a broken driver and not a reason to pass. Both drivers
— `keliver-verify-signed-bundle.sh` and `keliver-store-recovery-check.sh` —
assert against the result XML that the tests ran, did not skip, and that BOTH
the genuine verification and the tamper rejection executed.

**Which earlier claims this invalidates.** Anything that cited
`keliver-verify-signed-bundle.sh` as evidence that a signed bundle verifies was
reporting a test that did not run. The specific statement is in
`docs/CURRENT_STATE.md` ("Signing is verified, not asserted… a tampered
manifest is rejected, so the check is not vacuous"), now struck through in
place with a superseding note. What that script *did* establish independently
of the skipped test — that the relay, the publisher and the device hosts
resolve the same store, and that an unsigned bundle was produced when they did
not — is unaffected. A genuine verification exists now: see C1 in
[`evidence/store-identity/recovery-check.log`](superpowers/evidence/store-identity/recovery-check.log).

### U21. The packaged adopter acceptance passed when a FOREIGN portal answered the port — FIXED

`scripts/keliver-adopter-acceptance.sh` starts `keliver-portal` and then health-
waits with `curl -sf http://localhost:$PORT/screens`. It treats any answer as
proof that its own portal started.

Observed 2026-09-11 during the tools-bundle release review. A relay left running
from an earlier step held `:8077`. `keliver-portal` behaved correctly and
refused:

```
✗ a portal server is already answering on :8077 — 'keliver-portal stop' first,
  or use a different port in keliver.portal.json
```

The acceptance recorded `PASS  keliver-portal started and answers` anyway and
drove every subsequent MCP call against the other app — `get_document` returned
`title 'Ledger'` in a run that had scaffolded `MyApp`, and `apply_ops` edited
that other app's source file. It finished 12 passed / 3 failed, and the three
failures pointed at the scaffolded app rather than at the real cause.

With the port free the same package scores 16/0, so this is purely a harness
defect — but it is the harness the release evidence rests on, and it fails
towards a **false pass**.

**Fixed** (`5457bd42d`). Before any document request, and again after the
restart, the acceptance requires both:

1. `keliver-portal` itself started — its own exit is the authority, and it
   already refuses an occupied port;
2. the process listening on the port is a **descendant of a pid this run
   recorded** in that app's `keliver-portal` run directory.

A matching screen title is deliberately not accepted as identity: both apps
scaffold the same tree, so the title matched in the incident above. Ancestry is
walked because keliver-portal records the launcher it forked and the relay JVM
is that launcher's child.

**Regression**: `scripts/keliver-acceptance-identity-check.sh` stands a foreign
relay on the expected port with its own disposable app and requires the
acceptance to exit nonzero at the startup/identity gate, issue no mutation,
leave the foreign app's source and store byte-identical, and leave the foreign
relay running. 6/6; the normal run is unaffected at 16/0.

### U20. The editor asks the browser for a frame every ~16 ms, for the page's whole life — MEASURED, NOT ASSESSED

**Not a defect report.** A measurement recorded here so it is not lost, and so
that any future work on it starts from data rather than from the assumption that
the editor idles.

`EditorShell` parks a coroutine in `withFrameNanos` inside the host composition.
Per Compose 1.8.2, that awaiter keeps `Recomposer.hasBroadcastFrameClockAwaiters`
true, so the recomposer requests a frame from its parent clock every frame, and
on web that parent schedules a `requestAnimationFrame`. The loop is
self-sustaining and has no off state.

Measured in a scaffolded app, published `portal-editor:0.3.3`, headless Chrome
152, with a counter on the pump itself:

| state | host frames |
|---|---|
| editor loaded, **before ▶ Live** | 60.2 / s |
| Live running, presenter idle | 59.9 / s |
| **after ■ Stop** | 59.9 / s |

with zero recompositions of the host content throughout. Same figures on the two
reverted variants, so this is not something recent work introduced — it is how
the editor has always run.

**What is not known:** what this costs an adopter in practice (battery, CPU on a
laptop with the editor open in a background tab, interaction with the browser's
own rAF throttling), and whether the pump could be made demand-driven without
reintroducing the coupling problems that
`docs/superpowers/evidence/adopter-preview-route/U19-RECONCILIATION.md`
describes. Deliberately not acted on: the editor works, and changing frame
scheduling on the strength of one idle-state measurement is how U19's two
withdrawn "fixes" happened.

### U22. A locally built tools bundle embedded the builder's portal public key — FIXED

`:portal-device-android:assembleDebug` copies `<store>/keys/ed25519.pub` into
the device host's `assets/portal_ed25519.pub` whenever the build machine has a
portal store with keys (`copyPortalKey`, `onlyIf { portalPubKey.exists() }`).
The intent is local dev: the host verifies signed manifests against the portal
that signed them.

On a release build that is wrong. The first `keliver-portal-tools-0.3.4` build
on this machine embedded **this developer's** portal public key, 64 bytes at
`assets/portal_ed25519.pub`. Shipped publicly that would:

* put one machine's portal identity inside a public artifact, and
* make prod-mode verification **fail** for every adopter whose bundles are
  signed by their own portal.

A clean CI machine has no store, so `onlyIf` is false and the APK ships without
a key — meaning the artifact's contents depend on who built it, which is also
how this went unnoticed.

A second defect sat behind it: asked for prod mode with no key, `MainActivity`
logged `prod mode WITHOUT embedded public key — falling back to
NO_SIGNATURE_CHECKS` and **loaded the production bundle anyway**. A request to
verify became a request to load anything.

**Fixed** (`8751ad333`), as an explicit build input rather than a property of
the build machine:

* `-Pkeliver.devOnlyHost=true` builds the **generic development host**: no key
  embedded, `BuildConfig.DEV_ONLY=true`. `build-portal-tools.sh` passes it and
  **refuses to package** an APK containing `assets/portal_ed25519.pub`.
* `decideHostTrust` (`HostTrustPolicy.kt`) decides before any factory, fetch or
  bundle load. A dev-only host refuses prod mode and says what to build
  instead; any host asked for prod without a usable key refuses instead of
  downgrading. The refusal renders on the device, it is not just logged.
* an adopter's **production host is unchanged**: its key is embedded and
  signature verification stays on.
* `copyPortalKey` was a `Copy` with `onlyIf`, so a key copied by an earlier
  build survived in the output directory once its input disappeared — a warm
  build directory could smuggle it into a later APK. It is a `Sync` now, so the
  directory matches the inputs exactly.
* `zip` updates an archive in place, so the release zip is deleted before it is
  rebuilt and cannot retain obsolete entries.

**Regressions.** `HostTrustPolicyTest` (6 tests) covers the behaviour; against
the previous logic five fail, including *"missing key must refuse, got
DevelopmentUnsigned"*. `scripts/keliver-device-host-hygiene-check.sh` covers
packaging across a warm build directory — key A, then dev-only, then key B,
then no key — and against the previous wiring fails with *"THE DEVELOPMENT HOST
CARRIES A KEY: 'aaaaaaaa'"* and a later build still carrying key B.

**Verified on a device.** CI run
[`34670604791`](https://github.com/waliasanchit007/keliver/actions/runs/34670604791)
installs the *retained CI candidate APK* (`d4fb1605…`) on an `aosp_atd` x86_64
API 33 emulator with the bundle's own installer, and passes **19 device checks,
0 failed**, with the packaged acceptance inside it at **23 passed, 0 failed**.
Established on the device, not inferred:

* `--es mode prod` is refused on a **cold** host and again on a **warm** one —
  after a successful development session has populated the dev Zipline cache;
* the refusal renders: `text="Production mode refused"` plus the full
  actionable message, in the `dev.keliver.portaldevice` view hierarchy;
* for each refused session, **no manifest or bundle was requested** and **no
  guest code was loaded**;
* the documented development route renders the guest screen, and still does
  after a refusal (`codeLoadSuccess modules=40`).

Evidence and limits:
`docs/superpowers/evidence/tools-0.3.4/device-verification-ci.md`. Not covered:
any physical device, any other API level, and arm64 — the APK ships
`lib/arm64-v8a` and `lib/armeabi-v7a`, neither of which was executed.

### U18. `get_guide` returned "guide not found" for every adopter — FIXED

**What.** The tool read `<PORTAL_REPO>/docs/PORTAL_USAGE.md`. That path exists
in this repository and in no app scaffolded by `keliver-init`, and the MCP
package shipped no markdown, so the tool worked from this checkout and failed
everywhere else. Reported as unhelpful by an M4 participant.

**Fixed** in `a3b9651ad`: the guide is copied into the package at build time
from `docs/PORTAL_USAGE.md`, so it cannot drift. An app's own
`docs/PORTAL_USAGE.md` still wins. Verified through the packaged server from a
fresh scaffold and from a directory with no app at all. Regression: `GuideTest`,
5 cases.

### U13. Inherited Redwood tests were quarantined — the shared `test-app` fixture was stripped — RESOLVED (caliclan.5)

**What.** A May-2026 test-completeness audit found that `./gradlew
test` failed on a clean checkout, and that **no CI job ran tests at
all** (`ci.yml`, `compat-matrix.yml`, `publish.yml` all pass
`-x test`). Root cause: the Phase 1.5 fork strip removed upstream
Redwood's shared `test-app` fixture (which generates the
`com.example.redwood.testapp.*` schema), but ~22 inherited test
files across 7 modules still import it. They've been
non-compiling — and therefore providing zero coverage — since the
strip, hidden because CI never ran them.

**Affected modules + files (quarantined under `apps*Test` source
sets, opt-in behind `-PkeliverWithTestApp`):**
- `keliver-treehouse-host` — `appsJvmTest` (GuestLifecycleTest,
  LeaksTest, TreehouseTesterTest, leak/heap utils) — needs a live
  guest bundle via `TreehouseTester` (hardcoded `../test-app/...`
  path).
- `keliver-tooling-codegen` — `appsTest` (ModifierGenerationTest,
  WidgetProtocolGenerationTest).
- `keliver-testing`, `keliver-protocol-host`,
  `keliver-protocol-guest`, `keliver-compose` — `appsCommonTest`.
- `keliver-treehouse-guest` — `appsJsTest`.

**What was fixed in the audit (caliclan.5):**
1. Quarantined the 22 fixture-dependent files into gated
   `apps*Test` source dirs. This **recovered** the sibling tests
   that share those source sets (they couldn't compile while the
   broken files sat alongside them) — e.g. keliver-protocol-host's
   6 inline-schema tests, keliver-compose's 6, etc. now run.
2. Removed the dangling `:test-app:presenter-treehouse` task
   dependency that made `./gradlew test` fail outright.
3. Generated the 9 missing API baselines so `apiCheck` passes.
4. Wired `test` + `apiCheck` into `ci.yml` so this can't silently
   rot again.

**Restoration progress (caliclan.5, second pass).** The
`test-app:schema` fixture + its 6 codegen modules
(compose/widget/modifiers/protocol-host/protocol-guest/testing)
were recovered from git history (`8aaeb8898^`) and now build
against caliclan.5, gated behind `-PkeliverWithTestApp` in
`settings.gradle`. Recovering them surfaced + fixed a real latent
codegen bug — the modifier-serializer generator emitted a
non-resolving `.serializer()` for stdlib custom-types
(`kotlin.time.Duration`, `kotlin.UInt`); now routed through
`kotlinx.serialization.builtins`. See the `tooling-codegen` fix
(PR #64).

**RESOLVED (caliclan.5).** All 22 tests are revived and CI runs
them under `-PkeliverWithTestApp`:

- **Category-1 (14 tests)** — schema/codegen tests in
  `keliver-protocol-host` / `-guest` / `keliver-testing` /
  `keliver-compose` / `keliver-tooling-codegen`.
- **Category-2 (8 tests)** — `keliver-treehouse-host` `appsJvmTest`
  integration tests (GuestLifecycleTest, LeaksTest,
  TreehouseTesterTest, FindCycleTest, JvmHeapTest) that load a
  live Zipline guest bundle via `TreehouseTester`, plus
  `keliver-treehouse-guest`'s `jsTest`.

Phase 2 recovered `test-app:presenter` + `presenter-treehouse`
(the guest bundle) and surfaced two more fork-era misses, both
fixed:
1. `FakeTreehouseView.kt` (a testapp-coupled commonTest fixture)
   was stripped; recovered into `appsJvmTest`.
2. `leaks/JvmHeap.kt`'s heap-walker reflection allowlist still
   listed `app.cash` but not `dev.keliver` — a package-rename
   migration miss that made the leak tests error on
   `dev.keliver.treehouse.TreehouseTester$spec$1`. Added
   `dev.keliver`.

The presenter modules compiled against caliclan.5 with **no**
AppService/treehouse drift (the feared U12-adapter interaction
didn't materialize — the guest bundle uses the standard
`AppService` surface). The Kotlin/JS `yarn.lock` concern was a
non-issue for targeted `:module:jvmTest`/`:jsTest` tasks (only
the `build`/`check` aggregate triggers `kotlinStoreYarnLock`), so
CI runs targeted tasks.

Run the full inherited suite locally with:
```
./gradlew -PkeliverWithTestApp \
  :keliver-protocol-host:jvmTest :keliver-protocol-guest:jvmTest \
  :keliver-testing:jvmTest :keliver-compose:jvmTest \
  :keliver-tooling-codegen:test :keliver-treehouse-host:jvmTest \
  :keliver-treehouse-guest:jsTest
```

**Also:** the gradle-plugin lint fixture tests
(`FixtureTest > lintMpp*`) require `ANDROID_HOME` (or the fixture's
`local.properties`) to be set — they spin up a sub-build with an
Android module. CI macOS runners provide it; local runs need it
exported. Not a code defect.

**Owner.** Keliver. Fully resolved in caliclan.5 — fixture
recovered, all 22 inherited tests revived + CI-enforced, and the
underlying stdlib-serializer codegen bug fixed (PR #64).

---

### U14. `movableContentOf` moved to another parent ended the screen — FIXED in 0.5.0 (2 quarantined `ProtocolTest`s run again)

**Symptom.** When `movableContentOf` content moves to another parent in one recomposition (a `Row` on a wide window, a `Column` on a
narrow one), the guest threw `Host v… does not support widget re-attach` while it applied the changes. An exception there ends the
guest's composition, so the screen stopped. Two inherited Redwood tests in `dev.keliver.protocol.guest.ProtocolTest` assert the move and
failed: `movableContentSameRecomposition`, `multipleMovableContentButOnlyOneReused`. They were ignored from 2026-05-31 until this fix.

**Cause: a version check that could never pass.** Redwood added the move to its protocol (`Remove(detach = true)`, then `Add` with the
same id) in its version 0.17, and a guest refused to send it to a host older than that. Keliver kept the check and started its own version
numbers at 0.1, so every Keliver host (0.4.1, 0.5.0) reported a version "older than 0.17" and was refused, although every one of them has the
receiving half. The guest threw at the re-`Add`, before it marked the `Remove` as a detach: that is why a failed run's changes held only
`Remove(detach = false)` and no `Add`.

**What this entry said before, and why it was wrong.** From 2026-06-07 it blamed the Compose toolchain ("the runtime hands the adapter a
freshly created node"), rated the bug low to moderate ("the UI still renders") and waited for a Compose upgrade. The upgrades of 2026-11-10
(CMP 1.11.1) and 2026-12-16 (CMP 1.12.2) changed nothing. Both runs recorded the changes that were missing, and neither recorded the
exception behind them.

**Fix.** The check is gone from both guest adapters (the JVM's and the JavaScript one that ships), with `hostSupportsRemoveDetach`. The
moved widgets keep their ids, and what they remember stays with them. Tests: the two `ProtocolTest`s; the JavaScript adapter against the JVM's
(`FastGuestProtocolAdapterTest.consistentWithDefaultGuestProtocolAdapterForAMovedWidget`); and through the generated widgets and renderers,
`MovableContentTest`. State the HOST keeps for a moved widget (a scroll in progress, an animation) starts again in its new parent.

**Two more causes, found in review and fixed with it.** Each made the host reject the update or move the wrong widget:
- Two siblings that Compose removes in one call were written in reverse, so when only one of them moved, the other's id was kept.
- When a `key(…)` row goes, others beside it stay, and movable content leaves it, Compose removes the row first and takes the content out
  of it afterwards. The host has forgotten the row by then. The guest now sends such a change before the row's remove.

`RandomMovesTest` (keliver-testing) found the second: 3000 fixed sessions of random moves, inserts and removes, where the host's tree must be
plain Compose's after every frame and no id may leak. In 9 of them Compose's own runtime (1.12.2) throws an internal error with a plain tree,
without Keliver.

**Owner.** Keliver.

---

### U15. ~~iOS Zipline cache dir is created under the (read-only) app sandbox root → crashes on a real device~~ — FIXED in 0.2.0 (see [`CHANGELOG.md`](../CHANGELOG.md) `[0.2.0]`)

**Resolution.** `IosTreehousePlatform.newCache` now resolves the cache directory via
`NSSearchPathForDirectoriesInDomains(NSCachesDirectory, NSUserDomainMask, true)` →
`<sandbox>/Library/Caches/<name>`, which is writable on a physical device. The
resolution is extracted into `internal fun iosZiplineCacheDirectory(name)` and guarded
by `IosTreehousePlatformTest` in `keliver-treehouse-host` iosTest. Note: the EPERM crash
only reproduces on a **real device**, so the simulator test asserts the structural
invariant (cache is under `Library/Caches`, not the sandbox root) rather than the crash
itself. **Consumers** that shipped the `cacheName = "Library/Caches/<name>"` workaround
must revert to a plain `cacheName` when adopting this build, or the platform's new
`Library/Caches` prefix will double into a non-writable path.
**Since 0.5.0** the directory is `<sandbox>/Library/Application Support/<name>`, excluded from backup: iOS may delete
`Library/Caches` while the app is not running, and an app opened offline then had no bundle. An existing cache is moved
there once, when the host first makes its cache; a start that cannot move it (a full disk) uses it where it is, and the next
start tries again. **An app updated from 0.4.x to 0.5 while offline shows the unavailable screen all the same, by design**
(Android too): the kept bundle was compiled for 0.4's engine (QuickJS 2021), which 0.5's (QuickJS 2026) does not run, so the
host does not start it (`lastGoodForEngine`, `BundleIndex.kt`). The first lookup that gets an answer loads a bundle for the new
engine, and from then on the app opens offline again.

Original report retained below for context.

**Symptom.** Any Treehouse iOS host crashes at startup **on a physical device**
(works fine on the simulator) with:
```
Uncaught Kotlin exception: okio.IOException: Operation not permitted
  okio.PosixFileSystem#createDirectory
  app.cash.zipline.loader#ZiplineCache
  dev.keliver.treehouse.IosTreehousePlatform#newCache
```

**Root cause.** `keliver-treehouse-host/src/iosMain/kotlin/dev/keliver/treehouse/IosTreehousePlatform.kt`:
```kotlin
override fun newCache(name, maxSizeInBytes, loaderEventListener) = ZiplineCache(
  fileSystem = FileSystem.SYSTEM,
  directory = NSHomeDirectory().toPath() / name,   // <-- app sandbox ROOT
  ...
)
```
`NSHomeDirectory()` is the app container root. On the **simulator** that path is
writable (so this was never caught); on a **real device** only `Documents/`,
`Library/`, `Library/Caches/`, and `tmp/` under it are writable — creating a dir
directly at the root returns `EPERM`.

**Surfaced 2026-06-14** running the keliver-material SDUI host inside the real
adopter iOS app on a physical device (the simulator path was already render-proven,
which is exactly why it hid this).

**Fix.** Resolve a device-writable cache dir, e.g.
`directory = NSHomeDirectory().toPath() / "Library" / "Caches" / name`
(or `NSSearchPathForDirectoriesInDomains(NSCachesDirectory, NSUserDomainMask, true)`).
✅ Shipped — see the Resolution note at the top of this entry.

**Consumer workaround (no longer needed after the fix):** pass
`cacheName = "Library/Caches/<your-name>"` to `TreehouseAppFactory` so the dir lands
under the writable Library/Caches. Revert to a plain `cacheName` when adopting the fixed
build (the platform now prepends `Library/Caches` itself).

**Owner.** Keliver.

---

## Recently resolved

These were resolved in this repo or in the Keliver fork. Full entries
with commit references live in this fork's [`CHANGELOG.md`](../CHANGELOG.md)
and (for integration-side fixes) in ServerDrivenUI's
[`docs/CHANGELOG.md`](https://github.com/waliasanchit007/ServerDrivenUI/blob/keliver-main/docs/CHANGELOG.md):

- **#4** Schema lacks alpha/offset/border/custom-font modifiers —
  Alpha (modifier 11), Border (modifier 12), Offset (modifier 18),
  `SchemaFontFamily` enum all shipped. See CHANGELOG.
- **#6** `coil-network-ktor2` conflicts with Ktor-3-using consumer
  apps — composeApp now uses `coil-network-okhttp` on Android. See
  CHANGELOG.
- **#9** `lateinit var` services inside `bindServices` skip 2nd
  TreehouseApp mount — not actually a Keliver bug; root cause was
  integrator's unstable `remember` keys. Resolution + canonical
  `rememberKeliverApp` helper documented. See CHANGELOG.
- **U7** Anonymous service GC'd — `TreehouseApp.Spec.retain()` helper
  shipped in Keliver `1.0.0-caliclan.3`. See CHANGELOG.
- **U8 part 2** (dispatcher exposure) — `TreehouseDispatchers.ui`
  has been public API since `1.0.0-caliclan.2`; KNOWN_BUGS doc
  previously listed it as an unshipped fix. Corrected, with all
  DevoStatus host services migrated to `treehouseApp.dispatchers.ui`
  from `Dispatchers.Main`.
- **U10** Modifier serializer codegen white-screen — Keliver
  `1.0.0-caliclan.3` protocol-guest generator now emits `.serializer()`
  fallback for every non-parameterized `ClassName` modifier property.
  `ContextualSerializer` falls through to the auto-generated companion
  so the white screen can no longer happen. The `SduiSerializersModule`
  workaround is now redundant but kept (harmless when fallback works).
  See CHANGELOG.
- **U6** Lambda-on-modifier JS codegen broken — Keliver
  `1.0.0-caliclan.3` schema parser now rejects function-typed
  `@Modifier` properties at parse time with a clear error message
  instead of producing invalid Kotlin/JS codegen output that breaks
  `:shared-protocol-guest:compileKotlinJs` with a cryptic error in
  generated code the integrator never wrote.
- **U11** ZiplineService lambda-param silent failure — `:shared` ships
  a `validateZiplineServiceShapes` Gradle task that rejects the bad
  shape at build time (wired into `:shared:check`). Doesn't fix the
  Zipline-upstream root cause, but prevents the silent runtime no-op
  from ever shipping. Adopters can copy the same task into their
  protocol modules.
- **U15** iOS Zipline cache crashed on real device (EPERM at sandbox
  root) — `IosTreehousePlatform` now resolves the cache under
  `Library/Caches` via `NSSearchPathForDirectoriesInDomains`, guarded
  by `IosTreehousePlatformTest`. See CHANGELOG `[Unreleased]`.

---

## Process

When you fix one of these:

1. Write a regression test in `:shared` (or wherever the bug surfaces)
   that fails on master and passes with the fix.
2. Move the section to `docs/CHANGELOG.md` under the next-released
   version with the fixing commit hash.
3. Open a corresponding GitHub issue + link to the commit so external
   integrators can find it via search.

### U53. `AnimatedContent`'s outgoing content is a copy: it stops following the guest's state while it leaves — OPEN, KNOWN DIFFERENCE (MS4-20c, found 2026-12-08)

The guest composes only the CURRENT target's content (design §36). When the target changes, the old content stays on the host
for as long as Compose's exit runs, but it is the widgets the guest last gave the host for that key; the guest has removed them,
so nothing updates them any more. Native `AnimatedContent` keeps recomposing the leaving content with the state it captured.
What this means, each pinned by a test (`AnimatedContentSameSourceTest`):

- **The leaving content stops following the guest's state** (a counter that keeps ticking inside the old content stops at the
  value it had when the target changed). Its HOST state is kept through the exit: a scroll position and a running host animation
  (an infinite transition, an `animate*AsState` reference) match native at 16/96/192/304/400 ms and settled
  (`leavingContentKeepsItsHostStateThroughTheExitLikeNative`; one render call site keeps each widget's host state, #415's H1).
- **Guest effects and `onDispose` run when the TARGET changes**, not when the exit is over: the guest disposes the old content at
  once, native disposes it at the end of its exit (`theGuestRestartsAContentThatIsChosenAgainMidExitWhereNativeReusesIt`).
- **A to B to A mid-exit rebuilds A**: the guest composes a new A (its `remember`ed state is new, its effects run again), and
  the new widgets mean new host nodes (a scroll position is lost and sent again by A's own command), where native reuses the
  leaving A (`aChangeBackMidExitBuildsANewAWhereNativeReusesTheLeavingOne`, `theGuestRestartsAContentThatIsChosenAgainMidExitWhereNativeReusesIt`).
- **Clicks on the leaving content are dropped**: the protocol detaches the removed nodes and switches their events off, so the
  click never reaches a guest node that no longer exists; native would deliver it.
- A batch that changes A's children and is followed by one that switches to B before the host recomposes leaves the leaving
  copy without that change (it is snapshotted when the host recomposes; at most one frame of A's state is lost).
- **On a host that does not declare `keliver.animatedContent@1`, native's semantics tree has one more (empty) top-level
  node** than the guest's for `AnimatedContent` and `Crossfade` (pixels equal; found when #415 made Google's
  `SimpleAnimatedContentSample` and `CrossfadeSample` compile; #422's review L2). Cause, confirmed 2026-12-19 (MS4-20c review
  fix): without the feature the guest draws the content in a plain `Box` (D2), which has no semantics node, where Compose's
  `AnimatedContent`/`Crossfade` has one; with the feature declared both samples render equal trees (`GoogleSamplesTest` now
  declares it, as the 0.5 production-host template does, and the two expected differences are gone). An adopter host that
  does not declare the feature shows this accessibility difference (one empty node fewer). Fix: declare the feature (the
  `keliver-init` 0.5 host template already does); the fallback does not emit the node, because the host without the feature
  is the one that cannot draw `AnimatedContent`.
- Nothing enforces that a node under these widgets is never pooled for reuse (`Modifier.reuse` is not in the generated API
  today); an exit longer than the host's leak-detector threshold would be reported as a leak (unlikely at normal durations).

This is accepted for 0.5.0 (maintainer's ruling 2026-12-09, as the MS4-20b reversal mismatch the owner accepted on 2026-12-05).
Also different: `label` does not reach the host (N5), a `SizeTransform` whose spec depends on the measured sizes is an error
(the guest probes three sizes and refuses a spec that differs), a slide's offset lambda that is not `k * size + c` is an error where
the transition is made (every slide takes its lambda since design §48; the size is a host measurement), and
`Transition<S>.AnimatedContent` / `Transition<S>.Crossfade` stay error stubs.

Do: put a state that must keep running in the leaving content on the host (an animated reference), keep guest state that must
survive a change back above the `AnimatedContent`, or key the content so the leaving state does not matter. Owner: MS4-20c
records it; a fix would keep the leaving content alive in the guest for the exit's duration (the host would report its end).

### U62. `menuAnchor` is applied at the front of the modifier chain; two exposed-dropdown samples still do not compile — OPEN (MS4-17h, found 2026-12-12; the defaults part CLOSED by MS4-17h2, design §40 (5))

CLOSED by MS4-17h2: `ExposedDropdownMenuDefaults.TrailingIcon(expanded, modifier)`, `.textFieldColors()` (every colour a theme reference; `selectionColors`
left to the host), `.ItemContentPadding` and `Modifier.exposedDropdownSize(matchAnchorWidth)` generate, and `TextFieldState.setTextAndPlaceCursorAtEnd`,
`setTextAndSelectAll` and `clearText` are extension functions as in Compose. Google's `ExposedDropdownMenuSample` compiles as guest code.
`EditableExposedDropdownMenuSample` and `MultiAutocompleteExposedDropdownMenuSample` (`TextRange`, `TextFieldState.edit`/`selection`, `substring(range)`) compile as guest
code since `feat/textrange-mirror` (design 45.2: a guest `TextRange`, `TextFieldState.selection` and `edit { }`), with the two `…WithInitialValueAndSelection` samples.
`textFieldColors` has Compose's 38 colour parameters, each defaulting to its theme colour; `selectionColors` is the one left out (a
`TextSelectionColors` is not on the wire yet: a later wire append at a new level). The guest `TextRange` is its own small slice (~0.5 day,
no wire or lock; `MultiAutocomplete…` also needs `TextFieldState.edit { }`, costed separately).

A scoped modifier of a based group (`menuAnchor`) is applied at the FRONT of its widget's modifier chain, not at its place in the chain
(core's carousel masks are in place). Compose applies `Modifier.padding(16.dp).menuAnchor(t)` with the anchor inside the padding. The
padding sample `ExposedDropdownNestedPanel` cannot show the difference: the menu is sized and placed from the box, not from the anchor.
What does differ: the anchor's tap area (a tap in the padding ring opens the menu in Keliver, natively it does nothing), offsets
(`offset(…).menuAnchor()`: the hit area stays at the un-offset position) and the accessibility bounds (role, click action and
description on the outer, padded bounds). Workaround: write `menuAnchor` first in the chain, or put the padding on a wrapper. An in-place attempt (from `applyGenerated`) made taps stop reaching
`onExpandedChange` and was dropped.

Compose's deprecated no-argument `Modifier.menuAnchor()` (still in material3 1.9) is not generated either: older code that calls it
gets an unresolved reference; use `menuAnchor(type)`.

Do: write `menuAnchor` first in the chain (or put the padding on a wrapper). Owner: the slice that moves scoped modifiers of a based group
to their place in the chain (item 3 of MS4-17h2's brief; not attempted in MS4-17h2, see design §41).

Do: write the trailing icon yourself (`Icon` with `Icons.Filled.ArrowDropDown`), pass `colors` from `TextFieldDefaults`, and size the
menu with the box's default (`matchAnchorWidth = true`). Owner: the next overlays slice (a config line each for the object member, the
factory and the scope's second modifier; no new generator feature is expected).

### U65. A theme reference's own fields read as unspecified: `typography.titleMedium.fontSize` is not the host's value — FIXED by MS4-14d (design §44.1, 2026-12-19; was OPEN, KNOWN DIFFERENCE: MS4-14, review of #447; maintainer's ruling 2026-12-15)

**Fixed:** the style and shape store what the guest set; the public getters (`fontSize`, `lineHeight`, `letterSpacing`, `fontWeight`; a
`ShapeReference`'s four corners) answer the host's value from the snapshot; `copy`, `merge`, `equals` and the codec use the stored
fields, so a read never becomes an override. Still true: before the host's first snapshot a read answers unspecified / zero, and
`LocalTextStyle` (no snapshot entry) reads unspecified. The text below is the problem as found.

The theme snapshot (design §44) makes `Color` reads (`colorScheme.primary.luminance()`, `.red/.green/.blue`) the host's values. A
text-style reference is different: `MaterialTheme.typography.titleMedium` is a `TextStyle` whose reference name is
`typography.titleMedium` plus the fields the guest set, and `fontSize`, `lineHeight`, `letterSpacing` and `fontWeight` of it read
as UNSPECIFIED (Compose answers 16.sp, 24.sp, 0.15.sp and 500). They stay so because those fields are the *override* the host
merges over the reference (design §6): a getter that answered the theme's value would turn into an override as soon as the style is
copied (`style.copy(color = c)`), and the host would stop following its own theme. The same holds for a `Shape` reference's corner
sizes (a guest cannot read `shapes.medium`'s radius).

Do now: read a theme style or shape from the snapshot (`ThemeSnapshotState.current.textStyles["typography.titleMedium"]`,
`.shapes["shapes.medium"]`; null on a host without `keliver.themeSnapshot@1`).

Follow-up (MS4-14d, about 1 agent-day, the reviewer's design): store the override fields in private properties, let the public getter
resolve a reference from `ThemeSnapshotState` (a state read, like `Color`), and make `copy`, `merge`, `equals`, `hashCode` and the
codec use the stored fields, so a read never becomes an override; a same-source test of `titleMedium.fontSize` against native.

### U66. The guest's lazy window ignored a host's FIRST viewport report that equalled what it had assumed: the last visible item, cell or page stayed a placeholder (found on Android as the pagers' missing page 2) — a PRODUCT bug, FIXED in the MS4-33 gate draft PR (2026-12-22; found 2026-12-15, MS4-33 slice 1, review fix of #450)

**Proven by a JVM test, `FirstViewportReportTest` (same-source: JVM and iOS simulator), which FAILED before the fix and passes after it** (before: four failures, each "the guest answered the host's report with <last item>; its batches: 1").
It composes the real generated widget through `guestOnHost`, tells the guest its configuration once and never again (no theme `SideEffect`, nothing recomposes it from outside), lets the host's own report
arrive through the real event path and pumps 40 frames: `HorizontalPager` and `VerticalPager` (the corpus's explicit samples, three 120 dp pages in 360 dp: the report is `[0, 2, 0]`, page 2 never crosses), a `LazyColumn`
(16 rows of 40 dp in 640 dp: `[0, 15, 0]`, row 15 never crosses) and a `LazyVerticalGrid` (four columns, 160 dp: `[0, 15, 0]`, cell 15 never crosses). The Skiko host first reports `[0, 0, 0]`, before its items are laid out, and that report
changes the window by itself; the test delivers only the later ones, which is what the Android device's first report was (the CI events files hold the single `[0, 2, 0]`).

**Cause (the CI evidence plus that test):** the first load sets the strategy's `lastVisibleIndex` to the END of its preload (`ScrollOptimizedLoadingStrategy.loadRange`: 2 for a pager, 15 for a list or grid, `LoadingStrategy.kt`)
and composes the items before it, one less than that index. A host that shows exactly up to that index reports exactly those values. `LazyWindow.onViewport` writes them (`onUserScroll`), they equal what is stored, and
no state the composition read changed, so nothing recomposed the window and the host's last visible item stayed a placeholder until something unrelated recomposed the list. `ViewportSizedStrategy.hostReported` exists for this case
but is read only when a measured viewport hint applies (`measuredRows != null`), and a list's first appearance has none. `ViewportSizedCompositionTest.theHostsFirstReportFillsTheWindowWithoutAnotherChange` covered the case with a hint only.
(In the corpus harness the guest was recomposed once anyway by `renderPair`'s theme `SideEffect`, which is why the JVM and the simulator never showed it, and why this PR's earlier text called it a harness defect: that was wrong.)

**What a user saw:** the last row, cell or page the first screen shows, drawn as an empty placeholder (a grey block for a page) until the first scroll or any other recomposition of that list; only when the first report equals the assumed
last index (a viewport of exactly 3 pages, or 16 rows or 16 cells in a grid; any other size moved the window). All the windowed widgets share `LazyWindow`: `LazyColumn`, `LazyRow`, `LazyVerticalGrid`, `LazyHorizontalGrid`, the staggered grids,
`HorizontalPager`, `VerticalPager` and `Carousel` had the bug (tested: list, grid, both pagers; the others use the same method and the same strategy).

**Fix (`LazyDsl.kt`, `LazyWindow`):** `onViewport` counts a report the loaded window does not cover (`uncoveredReports`, snapshot state), and `update` reads it, so exactly such a report recomposes the list and `loadRange` then loads what is shown. A covered
report recomposes nothing (`FirstViewportReportTest.aCoveredReportSendsNoBatch`: a five-row list sends one batch), and only `onViewport` bumps the count, never `update`, so it cannot loop. No API changed (`apiCheck` is clean).
The prototype's copy (`keliver-compose-gatea-compose`'s `LazyDsl.kt`, never on Maven Central) had the bug too; MS4-40 S5 deleted it.
**Since 2026-12-24** the count is `LazyWindow.reports`: it also counts a report of another viewport, and it is the window's only snapshot state. The strategy's own fields are plain, so one row of scrolling is one pass and one new row (`LazyWindowScrollTest`);
before, the strategy wrote state while the list composed and each step composed the list four times.

**The Android harness** (`CorpusGoldenAndroidTest`) also changed, and is not the proof: it tells the guest its density and theme once, in the first composition (the theme snapshot is read from a first frame, the guest is created after it, the configuration is never set again), and a picture settles
only when no event reached the guest and the guest sent no batch in the round; a row that hits the settle cap fails as "not settled". **Not yet confirmed on a device:** the dispatch of `corpus-golden.yml` on the PR's branch must show both pagers equal.

The 2026-12-19 note (MS4-05c) follows; its conclusion (the density-2 hypothesis does not reproduce on the JVM) stands.

**MS4-05c (2026-12-19): the JVM reproduction did not reproduce it, so no fix was made.** `PagerDensityTest` (same-source, so it also runs on the iOS
simulator) renders the corpus's four pager samples (both orientations, defaults and explicit) natively and as a guest at a WINDOW density of 2
(`renderPair(density = 2f)`: 720 x 1280 px for the 360 x 640 dp slot), once with the guest told `UiConfiguration.density = 2` (what a device host sends) and
once with the guest told density 1 on a density-2 window (the mismatch `CorpusGoldenAndroidTest` has had, whose `guestOnHost` default density is 1.0); the test
loops over `guestDensity` in {window, 1}, and both are pixel-equal and semantics-equal (as is window 1 with the guest told 1). The guest's pager window (`LazyWindow`, `ViewportSizedStrategy`, `MeasuredViewports`) counts PAGES and rows, never pixels or dp, and the
host reports first and last visible page indices, so a pixels-versus-dp error in the window sizing is not in the code (read through in MS4-05c). What differs on
the emulator is therefore something else Android has and the Skiko window does not (the activity window around the slot, the platform's layout and timing of the
first `visiblePagesInfo`, the instrumentation thread). **The next corpus-golden run records the evidence:** for each sample that differs,
`CorpusGoldenAndroidTest` now writes `<index>-events.txt` (the host's events to the guest, i.e. its viewport reports) and `<index>-wire.txt` (the
guest's batches), so the nightly shows whether the host asked for page 2 and the guest ignored it, or the host never asked. Both ids stay in the Android
expected lists until that is read. The older notes follow.

On the Android emulator (API 35, 720 x 1600 px, density 2) the corpus's `#explicit` pager samples differ between native Compose and the guest:
126,085 px (horizontal) and 108,892 px (vertical); the guest's tree has no `text=[Page 2]` node. They do not differ on the JVM or the iOS
simulator (density 1). It is NOT a harness artefact: the same counts result with the guest pumped on the UI thread and a settle-until-stable
loop (up to 20 extra frames), so the window does not settle, it is wrong. Probable cause (unconfirmed): the guest pager composes only the pages
its measured viewport asks for (`LazyWindowSizing`) and the viewport it reports is in pixels at density 2. Follow-up (about 0.5 day): reproduce
in a JVM test with `Density(2f)`, fix the window sizing, drop both ids from `CorpusGoldenAndroidTest`'s expected lists. The corpus run lists them
with their bounds until then.

### U67. A new non-optional member of an extra modifier breaks a newer host on an older bundle: the extras lock does not record defaults — FIXED in the MS4-23 hardening draft PR (2026-12-19; found 2026-12-16, MS4-23 review L1)

**Fixed (design §33.3):** the lock reads each member's default from the schema sources (`--extras-source`) and records `default`; generation fails
naming a new property of an existing extra that has none, and a lost default is refused (`ExtrasLockTest.aNewMemberWithoutADefaultIsRefusedByName`,
`theLockRecordsEachMembersDefault`). Members that already lack a default stay: their level never shipped. **The groups' half is FIXED (2026-12-23, branch `fix/prefreeze-wire`, design §45.1; `WireDefaultsTest`):** `newWireFieldsWithoutDefault` refuses the same in every group's run. It was open as follows (2026-12-22, PR #528): the refusal covered the extras lock only. The generated groups' locks (`core.lock.json` and the others) have no such check: MS4-20c's `animateItem` specs gave an existing modifier 9 required fields at core level 31 (harmless because F1's channel reset leaves no bundle below core level 31; the core lock is not reset at C3a, only the extras lock is; design §36.2, §45.1), and nothing would refuse the same after the freeze. The group lock check now refuses a new wire field of an existing modifier whose generated property has no default. The original report follows.

`keliver-api.xml` carries no `default=` for a modifier member, and the extras lock (design §33.2) reads only that file. Suppose a modifier gains a member
without a default. A newer host admits an older bundle (`extras@1 ≤ 2`), then throws `MissingFieldException` in `decodeFromJsonElement` when the
bundle's modifier omits the field. Neither the lock nor `ApiMerger` refuses it. The hole predates the extras key. The append-only lock is the natural place to
require a default, which means reading defaults from the schema sources instead of the XML.

### U68. A change inside a JSON-in-string member of an extra is invisible to the extras lock — FIXED in part in the MS4-23 hardening draft PR (2026-12-19; found 2026-12-16, MS4-23 review L2)

**Fixed in part (design §33.3):** each such member declares its JSON shape in a `@jsonShape` line above its parameter in `Extras.kt` (511's `actions`, 505's
`transition`), the lock records it (`jsonShapes`), and a changed or removed line is refused: add a new member instead
(`ExtrasLockTest.aChangeOfAJsonInStringMembersShapeIsRefused`). **Still open:** the lock cannot see the encoder or the decoder, so a code change that leaves
the line alone is not caught (the encoder and decoder tests hold the code to the line). `boundsTransform` (518) carries `@jsonShape ""` (it holds no JSON today), so a later
spec in it is refused and must come as a new member.
The original report follows.

511's `actions` entries and 505's `transition` are strings that carry JSON. The lock sees the member and its type, not the shape of the string, so a new
action kind cannot move the level, and the KDoc says nobody edits the member by hand. Until the lock reads such shapes, a change of that kind needs a new
member (so a new level), and §33.2 says so.

### U69. Two PRs that each add an extra both write extras level 2, and a merge that keeps both passes every check — FIXED in the MS4-23 hardening draft PR (2026-12-19; found 2026-12-16, MS4-23 review L3, plausible)

**Fixed (design §33.3):** `scripts/keliver-lock-levels-check.py`, run by CI's `Compose-generated group is fresh` step on a pull request, refuses a new entry,
member or wire field in any group's lock (or the extras lock) whose level is not above the base branch's level; its self-test
(`scripts/keliver-lock-levels-check-selftest.sh`) runs first. A lowered level is passed only as the pre-freeze reset (level 1, every `since` 1, base lock not
frozen); any other lower level is refused. **What is caught where:** on a pull request, against the base tip (the merge ref); on a push to main, against the
previous main tip (`github.event.before`; a force-push is skipped, since its previous tip need not be an ancestor), which catches two pull requests that merged on old green checks (main has no branch protection). **What is not:** the
push run detects the collision after the merge, it does not prevent it; the fix is then the ordinary one (regenerate on main, commit). The original report follows.

The check recomputes from the merged lock, so a resolution that keeps both PRs' `since: 2` passes. After the freeze, a host built between the two merges could
declare `extras@2` without the second extra, and the gate would admit a bundle that needs it. A possible guard: CI compares the lock with the base branch's, and
refuses a level that two entries share across a merge. (The pre-freeze reset in MS4-23 regenerates at level 1 and does not meet this.)

### U70. Three editor findings from the 2026-12-16 D14 round-trip — the column-0 move FIXED in MS4-30 slice 3 (PR #474) and its undo byte-exact through the relay, the other two OPEN (found 2026-12-16)

Found in the D14 run (compile, ingest, device screenshot, write-back round-trip) of the screens PR #449 covers. The first is fixed in MS4-30 slice 3; the other two are open.

- **`MoveNode` write-back lands at column 0 and leaves an empty `item { }`.** Moving a node into a container writes it at the start of the
  line (no indentation of the container's body) and the source container keeps an empty `item { }` block behind. The file compiles; the
  diff is noisy and the formatter must run.
  **FIXED in MS4-30 slice 3 (PR #474), with one remainder:** Moving a statement into or out of a one-line lazy block (`item { Text("Header") }`) used to write it at column 0. Write-back now opens the
  block first (its statements on their own lines, one step in), whitespace only.
  **Checked 2026-12-19 (the follow-up below was costed, then not built): through the relay the undo of that move, and its redo, DO restore the file
  byte for byte** (`OneLineBlockUndoRelayTest`: a move into and out of a one-line block, undo, redo, undo; a block the author wrote on several lines
  is never touched). The relay already keeps the text of every document it wrote or read (F4, `DocumentService.knownTexts`) and an undo that brings the
  document back to one of them writes that text again, so a second memory of "blocks write-back opened" would repeat it. The undo stacks are in
  memory and every read of the file that changes it clears them (with the remembered texts), so the cases the follow-up worried about are:
  an edit then an external change = nothing left to undo, and the author's file is never rewritten by it (tested); a relay restart = no undo stack
  at all (tested: the move back made BY HAND is document-equal, whitespace apart). **What remains:** only that last case: after a restart, or
  after a read of the file, moving the statement back by hand leaves the block opened (whitespace only; the file compiles; `git diff` shows
  the reopened block). Closing it then needs the memory the follow-up describes, which cannot be told from an author's multi-line block
  after a restart, so it would have to be a persisted per-file record; not built, low value. Layer by layer:
  the pure `WriteBack` call (no relay) still restores the document and leaves the block opened. `InspectorWriteBackTest` (`aTextMovedAfterAOneLineItemsTextLandsAtTheBlocksDepth`, `…Before…`) checks the file after the undo reads
  back as the same tree, with no statement at column 0 and the original once whitespace is collapsed, and that it is NOT byte-equal. What
  `git diff` shows after the undo of a move in `LazyColumn { item { Text("Header") } item { Text("Footer") } }`: both blocks changed from
  `item { Text("Header") }` to `item {` / `Text("Header")` / `}` (the same for the footer), and nothing else. Why the bare call cannot do
  better: write-back is stateless per write, so at the undo it cannot tell a block it opened from one the author wrote on several lines
  (collapsing every single-statement block would rewrite source nobody touched); the relay's remembered texts are what make its undo exact.
  An in-memory record of the opened blocks would not cover the restart remainder above either: only a persisted per-file record would.
  Also fixed there: moving the only statement out of an `item { }` block deletes the emptied block in the same batch, and its undo restores the file
  byte for byte (that case is exact). U71 (the made-up root of a multi-statement body took no edit) is fixed; its edits, reorders and inserts are
  undone byte for byte, on generated and on legacy screens.
- **`{ }` handlers without Bindings ingest as RawCode.** A lambda handler (`onClick = { }` and its kin) on a screen that declares no
  Bindings is recognized as RawCode instead of a handler, so the node cannot be edited visually.
- **`AsyncImage` drew blank on the emulator in the D14 run; the cause is UNKNOWN.** Not yet reproduced apart from that run (network,
  Coil on the host, the URL and the guest's call record are all unchecked).

### U71. Four editor findings from the 2026-12-16 D14 round-trip — the made-up root's refused edits FIXED in MS4-30 slice 3 (PR #474), the other three OPEN (found 2026-12-16)

Found in the same run (PR #460's screens). The first is fixed in MS4-30 slice 3; the other three are open.

- **Write-back refuses every edit on a screen or component with a made-up root.** When the recognizer cannot name the file's root
  composable it invents one; every edit to such a file is then refused by write-back. **FIXED in MS4-30 slice 3 (PR #474):** edits, reorders and inserts are written and undone byte for
  byte, on generated and legacy screens; a statement placed first goes after the component's `val` locals.
- **The made-up root is selectable and shows the legacy inspector with inert controls.** Selecting it opens the old inspector, whose
  controls do nothing.
- **A local `val` followed by a `Column` body ingests as 2 RawCode.** The statements before the root composable and the composable
  itself are each recognized as RawCode.
  **FIXED in MS4-29f (draft PR):** on a Compose-shaped component a plain body-level `val x = <expression>` (no `var`, delegate, annotation
  or parameter shadow) placed before the first composable statement is code the editor leaves alone: no node and no RawCode, so the root is
  the composable itself (no made-up wrapper), and an edit is written and undone byte for byte (`ValBeforeRootIngestTest`). Still RawCode: a
  `val` AFTER a composable (moving a node above it would no longer compile), a `var`, a delegated local (`by remember`),
  a local that shadows a parameter, and a widget that READS the local (`Text(greeting)`: the local is no binding). A legacy (Redwood
  schema) component stays opaque on a local it cannot read, as K6 says.
- **A component with a multi-statement body overlaps in component editing.** The statements' boxes overlap on the canvas.

### U72. A carousel left part of an item off its first item records as if it were at item 0 — OPEN, AFTER 0.5.0 (found 2026-12-18, MS4-36 slice 2, PR #478)

**The owner's ruling, 2026-12-26:** it may wait until after 0.5.0. The cached first frame is off as shipped, and the live screen
corrects the picture.

NF5's frame recorder records a scroller only at its origin (docs/SHOW_BEFORE_COMPUTE.md, FrameOrigin). Material 3's
`CarouselState` exposes no scroll offset (its pager state is internal, and it does not override `canScrollBackward`), so a
carousel's origin is `currentItem == 0` while it is not scrolling. A carousel the user flung and stopped with a tap less than
half an item off item 0 reads as at its origin: the frame is recorded with item 0 exactly placed, and the next open's replayed
frame shows it so until the guest runs, then the carousel moves by that part of an item. A held drag counts as scrolling and
blocks, and the guest's `scrollToItem` lands on an item, so this is the only way in. Fix: read the offset through the pager
(Material 3 would have to expose it) or block the write for a carousel whose last scroll ended without a snap.

### U82. A Text that Material does not lay out blocks the Shell frame of its screen — FIXED (found 2026-12-19, MS4-36 slice 2c; fixed 2026-12-19)

**Fixed:** a text widget that is not in the host's composition (never composed in the recorded state, or composed and since
gone: every one of the 9 samples) draws nothing, so the recorder is answered with its own line lengths, as for a description
(`FrameHooks.drawnLines`, `FrameHooks.NotComposed` for a renderer that never allocated hooks). The renderer tells the hooks it
composed (`composed`, a `SideEffect`, only while a recorder listens): a text that composed and has no layout is drawn and not
measured (or its layout is pending), and still blocks as `notMeasured` (fail closed). The recorder decides two frames after the
ready edge (`FrameLayoutWatch`), so a text that is going to compose has composed by then; once a hidden text shows (a label
floats, `AnimatedVisibility` shows) its layout answers, so no stale placeholder is replayed (`aTextHiddenThenShownIsMeasuredOnceShown`).
Placeholders hold line lengths only: a text field's typed text is never a text widget's string. All 9 samples are now recorded at
`Shell` and replay as tall as live (`frame-gate-shell.expected.txt` lost its 9 `notMeasured` lines). A host that records without
providing `LocalFrameListening` cannot get a Shell frame with a drawn text read as not composed: the recorder answers
`notMeasured:noListening` for any text unless the UI layer called `FrameObserver.listeningProvided()` (`TreehouseContent` does,
when it provides the listening; a host that wires a recorder itself must, as the corpus harness does;
`FrameRecorderTest.shellWithoutAListeningBlocks`). What remains: a late-filling host slot that fills at replay but not at record
time draws a placeholder of unmeasured width there, so its content could shift at the hand-off. The original report follows.

NF5's `Shell` level replaces every text with a placeholder of the same lines, so the recorder asks each text widget for the lines its
layout reported (`TextLines`) and writes no frame when a widget has none (`not recorded: notMeasured:<tag>`, fail closed). A `Text`
that Material composes but never lays out in the state it was recorded in has no lines: a `TextField`'s placeholder, prefix or suffix
under a floating label, a collapsed `ExtendedFloatingActionButton`'s text, an `InputChip`'s, and the content of an
`AnimatedVisibility` that is not visible. `ProductCorpusFrameGateTest.theProductCorpusAtShellKeepsEveryHeight` lists the 9 corpus
samples (`frame-gate-shell.expected.txt`: all `#explicit`, all `notMeasured:10000007`, the `Text` widget). A screen with a labelled
text field that also has a placeholder or a prefix therefore gets no `Shell` frame (`Whole` is unaffected). No height ever moves: the
write is refused. Fix: the host answers an unlaid text with the line lengths of its own text (the way `notDrawnStrings` do) when its
widget says it is not drawn (it knows `visible` and the label state), or the corpus's states are split so only drawn texts are measured.

### U73. `InfiniteProgressIndicator` (animation-core's sample) draws its three dots in one phase where native staggers them — FIXED (found 2026-12-19, MS4-05c; fixed 2026-12-19)

Google's `InfiniteProgressIndicator` sample has three dots, each scaled by an infinite transition (`infiniteRepeatable(tween(600), Reverse)`), the second and
third with `initialStartOffset = StartOffset(150 / 300, FastForward)`; the corpus guest drew them at nearly one size, 238 to 274 pixels from native's.
**Cause: the test harness, not the host.** The corpus guest declared no host features, so it never sent `graphicsLayer { scaleX = …; scaleY = … }` (a guest sends
a recorded draw scope only to a host that declares `keliver.recordedDraw@1`, and prints that it did not) and drew three unscaled dots. The offsets, their
wire form (`startOffsetJson`/`DecodedSpec.Infinite`), the host's three infinite transitions and the per-frame `graphicsLayer` form were right: a same-source
test (`StaggeredDotsTest`: one `rememberInfiniteTransition`, three offset `animateFloat`s, FastForward and Delay) differs by 795 to 1002 pixels without the
feature and by 0 at all of 80 frames with it. A real host declares the feature, so a device was never affected. **Fix:** `CorpusHostFeatures` declares
`recordedDraw@1` for the guest of `renderPair` (JVM, iOS simulator) and of the Android corpus run; the sample joined `PAUSED_CLOCK_SAMPLES` (it was never in it:
the 149 pixels left after the feature were its clock phase); its line left `expected-differences.txt`. All 540 corpus samples and Google's other samples keep
their results.

### U83. The editor draws the reference app's `StyledText` as a placeholder: none of its text, size or weight shows in the portal — PARTLY FIXED (found 2026-12-22, MS4-33 U41, PR #537; the recipe drawn from a table, PR #539; the app's own widget on the canvas is open)

`ReferenceAppCanvasTest` draws the app's two screens with each named state's values. Every `StyledText(...)` call (2 to 5 per state: the title, the
summary, the empty message, an item's name, details, quantity, low-stock warning and history) is, in the editor, a tinted box reading "▢ StyledText: name
'StyledText' collides with a reserved/primitive widget"; the device sends the app's own widget (`GenStyledText1`, 14 properties). The author of the app sees
these boxes in the portal, not the screen's headings and numbers, and a changed `StyledText` text or size is invisible to the canvas's comparison (the
test holds that blind spot as an assertion). Everything else on both screens (every other widget, property, child, modifier, in order) is equal.
Cause: the component's name is a legacy widget's (`Recognizer.recognizeComponent` reserves it, `Recognizer.kt:273`), so the registry's spec is opaque with no
body; and were the name accepted, the body (`components/.../legacy/recipes/StyledText.kt`) has a derived `val` and `when` expressions, and passes `Int` and
`Boolean` parameters on as `sp` and weights, which are values the canvas cannot draw from preview data ("a bound Compose value").
**Cost to draw it (an estimate, not measured):** about 0.5 day to let an app component shadow a legacy widget name in Compose-shaped code, plus about 2 to 3 days
to read the body (a derived `val`, `when` as a value, `Int.sp`) and have the canvas evaluate them from the instance's arguments. Alternative: the editor
draws a component the app marks with a preview body of plain `Text(text = text, fontSize = fontSize.sp)` (the same value problem for `.sp`).

**Status (PR #539, route (a)): the reference app's `StyledText` is drawn, the general route is not.** An `@KeliverAppComponent` no longer collides with a legacy
widget's name (`Recognizer.kt`: only the document's own reserved names do), and the canvas draws the migration tool's `StyledText` recipe from a table
(`RecipeExpansions`, portal-compose-render; experimental) as a Material 3 `Text` with the call's text, size, weight, colour, alignment and the rest. The table is
used ONLY for that recipe: the ingest gives every component a fingerprint (SHA-256 of its file's tokens, comments and whitespace removed, nothing else normalised)
and the editor expands a component only when its package is `legacy.recipes`, its parameter types are the recipe's exactly and the fingerprint is the known one
(`RecipeExpansions.STYLED_TEXT_FINGERPRINT`). An edited copy, or another component of the same name, gets the fallback box reading "▢ StyledText …: edited: the
editor cannot draw it yet" (and at most three of the call's text arguments, each cut at 40 characters). Tests: `RecipeFingerprintTest` hashes
`migration-recipes/.../StyledText.kt` and the reference app's copy against the constant (both are declared test inputs); `RecipeExpansionBodyTest` runs the
recipe's body as native Compose for 80+ argument sets and compares the text layout it draws with the table's node, property by property; `ReferenceAppCanvasTest`
checks each call's text, size and weight in the canvas's wire and compares the rest of both screens exactly.
**Left open:** (1) the device sends the app's own widget (`GenStyledText1`) and the canvas an expanded Material 3 `Text`, so the canvas is the table's reading
of the recipe, not the widget the device builds; (2) the table covers one recipe, and any other app component with a host-Compose body is still a fallback box;
(3) an edit to the recipe is a fallback box until the table is rewritten. The end state is the editor hosting the app's own component group (ROADMAP.md,
priority 15), which cannot drift; not in 0.5.0.

### U74. A keystroke typed on the host while a guest `edit { }` (or `setTextAndPlaceCursorAtEnd`) is in flight can be lost — OPEN (older than the guest `TextRange`; found 2026-12-23, review of PR #570)
A guest edit sets the whole text and selection of the host's `TextFieldState` (the wire's `SetTextAndPlaceCursorAtEnd` and `SelectCharsIn` commands), and the guest
reads the result back at once. If the user types on the host after the guest read the text and before the command runs there, the command replaces the whole
text: the last writer wins and the keystroke is gone, and the host's next report overwrites the guest's read-back. The race was already there for
`setTextAndPlaceCursorAtEnd`, `setTextAndSelectAll` and `clearText`; `edit { }` and `TextFieldState.selection` did not add it, but they make it easier to reach (a
change computed from the text the guest last saw). Compose's own `edit` runs on the one thread that owns the state and cannot lose a keystroke this way.
A fix would send the edit as a change against the text the guest read (a version or a diff) and let the host refuse or rebase one that raced; not designed.

### U75. One guest `edit { }` is two undo entries on the host where Compose's is one — OPEN (found 2026-12-23, review of PR #570)
`TextFieldState.edit { }` in the guest sends the new text (`SetTextAndPlaceCursorAtEnd`) and then, when the selection is not at the end, `SelectCharsIn`: two commands,
so the host's undo history holds two entries, and one undo step restores the selection or the text but not both. Compose's `edit` commits text and selection as one
change, one undo entry. Sending them as one command (a new member appended to the `TextFieldState` remote object's tags) would fix it; not done in 0.5.0 unless asked.

### U76. `BasicTextField`, `TextField` and `OutlinedTextField` have no `TextFieldValue` overload in the guest — FIXED in `feat/text-field-value` (design §45.2; core lock level 36; found 2026-12-23, review of PR #570, item 6)
**Fixed:** the three overloads are generated (the `value` property and the `onValueChange` argument cross as `TextFieldValueWire`), the host keeps text, selection and composition locally until the guest
has answered (`ReconciledText`, one class for the `String` and the value fields), a caret drag is at most one event per frame; `var v by remember { mutableStateOf(TextFieldValue("")) }` compiles with Compose's
imports. Annotated text in the value: a debug host throws, a release host reports once and sends plain text. A guest's own change while the user typed on (a clear on Send, a formatter) is applied with that typing
(the chat case, `String` and value fields: `TextFieldMachine`, one state machine, checked by `TextFieldOracleTest`, which runs random sessions against an app that answers at once). What still differs is listed in design §45.2 ("Still different from Compose"). Not run on a device (A12, iPhone): the JVM harness only.
**Was:** Compose has the `value: TextFieldValue, onValueChange: (TextFieldValue) -> Unit` overloads; the guest has the `String` and the `TextFieldState` ones only, so a screen that
holds a `TextFieldValue` (to read or set the selection or the composing region by hand) does not compile in the guest. The class itself is there now (hand-written in
core-compose, Compose's public API, crossing as calls 647, 530, 531; PR #570), the overloads are not. Loud: a compile error, never a different draw. Plan and cost: ROADMAP, "TextFieldValue overloads".

### U94. A page with many `graphicsLayer {}` lambdas held the bundle up for seconds on a cheap phone — FIXED for 0.5.1 in the bundle (design §37.8; not measured on a phone with the fix)

**Was:** Keliver runs such a lambda at a few hundred inputs to find the form that the host evaluates each frame. Measured on a Galaxy A12 (a release-like build, before this fix): a strip of nine cards on one drag took 9.2 s, a carousel of three cards 4.0 s,
and a small bar 1.0 to 1.2 s each time an animation got a new target. While the bar was on the page, every guest frame cost about 150 ms more. The reason that fits, seen in the harness: a caller that makes its lambdas anew each time it runs had them worked out again in each frame.
One more came out on the way: a `graphicsLayer {}` block that reads `size` only while it moves (`if (p > 0f) translationX = p * size.width`, at rest with `p` = 0) kept the form of the size zero, silently.
**Fixed:** the lambdas are run a fraction as often, a lambda that takes another one's place is compared with its form first, lambdas on a drag wait for a frame of their own, and a block that reads `size` at any input is worked out again at the real size.
**Left open:** one lambda is one piece of work, which cannot be spread over frames. A card that is touched before its form is ready stands still until then: one more card each frame.

### U93. The time and memory of a frame are not limited: widgets nested in themselves, or one very long text — OPEN, RECORDED (2026-12-29)

The host refuses a tree whose stack would be too deep (`docs/DEVICE_HOST.md`, "A tree or a value too deep for the UI thread"), but it does not limit time or memory. Measured on the JVM: a search bar in a search bar's input field takes 2 s at 14 levels, 20 s at 16, more than a minute at 18 (on an Android 15 emulator, a debug build: 4 s at 9 levels, 23 s at 13); a medium or large top app bar in another one's title, which Compose composes twice, runs out of memory at 50 levels; 33 nested lazy lists take more than a minute. All of these weigh less than the limit. A text's length is not limited either: one `Text` of 5 million characters took the app to 1.7 GB on an Android 15 emulator (it went on running; Android ended other apps to make room) and to about 460 MB on Android 7. Plain Compose takes as long, and no real screen nests them more than two or three deep, so only a faulty or hostile bundle that the app's own key signed does this. On Android 11 and later an ANR counts for the crash rollback; on iOS nothing ends the hanging screen, and a swipe-away does not count.

Not limited in 0.5.0, on purpose: a wrong count would refuse screens that work. A limit can still come later without breaking the rule that a host's limits never go down, if it refuses only what takes minutes to draw, or more than a gigabyte, today.

### U96. A closed screen stayed in memory through its back callback — FIXED for 0.5.1 in the bundle (older than 0.5.0; found 2027-01-01 by the iPhone memory check)

A `BackHandler` is a service that the guest hands to the host. The host never closes it (up to and including 0.5.0), so the guest's end
stays for as long as the app's code runs, and with it the `onBack` lambda and all that it refers to: as a rule the navigation, the data and the
state of the whole screen. Each screen opened and closed added its own. In a test app of ours with a page of real size it was part of
0.9 to 1.6 MB of JavaScript heap per open and close.

**The fix is in the guest** (`BackCallbacks`, `treehouseCompose.kt`): the service forgets the callback when the screen closes, or, for a handler
that leaves a screen that stays, a moment after that, behind the presses that already wait. So a bundle built with 0.5.1 is enough, on 0.5.0
hosts too. What is left is the service's own few objects for each handler, because the host still does not close it. Tests:
`GuestEventsTest.aClosedScreenIsNotKeptByItsBackCallback` and `aBackHandlerThatLeftIsReleasedBehindThePressesThatWait`, and two for a callback given twice and for a screen whose effects throw at the end.

**How it came to light:** the event queue of U87 and U91 is reached from the same service, so it was kept as well, and the reference app's
T4 check (at most 32 KB more from one close to the next) went from 14 to 69 KB. That check's page is small, which is why 14 KB had passed.

**The remembered forms of per-frame lambdas were the other holder, fixed for 0.5.1 as well** (design §37.8, "Who keeps a probe"): up to 256 for the
whole app, each with the screen its lambda is from. Measured in a real app on an iPhone simulator: 0.75 MB for each open and close of a page with about 30
of them, for the first seven or eight. Now one goes with the last place that sends it. Test: `PerFrameClosedScreenTest`.

### U95. A text drawn with a font was left out of the drawing — FIXED for 0.5.1 in `fix/drawn-text-fonts` (found 2026-12-31 on a phone)

`drawText(measurer, "Jul", style = …)` in a `Canvas` refused every style with a `fontFamily`, `lineHeightStyle`, `fontFeatureSettings`, `textIndent`, `textDirection` or one of nine more fields, and every `MaterialTheme.typography` style. A debug build threw; a release build left the whole text out, and its log line did not name the field. From 0.5.1 all but `localeList` cross. **What stays:**

- **On a 0.5.0 host** the text is drawn, but not all of its style:
  - a registered font is the default font, so the characters of an icon font are empty boxes or other signs;
  - a `LineHeightStyle` of your own is Compose's default one;
  - a theme style has the size, weight, line height and letter spacing of the theme the host sent the guest last (`keliver.themeSnapshot@1`), without its font, its line height style and its other fields, so the text can sit a little higher or lower. With two themes in one guest these can be the other theme's;
  - `LocalTextStyle.current` is without its font. Its size, weight, line height and letter spacing are drawn where the screen sets them (`LocalTextStyle.current.copy(fontSize = 11.sp)` has the size) and where the guest knows them: inside a widget that gives its text a style (a `Button`) and inside a `ProvideTextStyle`. Elsewhere they are Compose's defaults.

  A newer host reads none of these numbers as the screen's: the guest names those it only knows (`known`), and the host takes its own.

  The guest says each difference once on a host that declares `keliver.animationAudit@1` and not `keliver.drawnText@1`. The audit is a debug build's choice: the hosts the tools write do not declare it, so on them, and in a release build, nothing is said. They do not declare it for this message either, because it also makes other refused values throw. The guest writes these beside the arguments of calls 0.5.0 knows, where it does not look (`docs/COMPATIBILITY_RULES.md`, "JSON inside values"); `DrawnTextOn050Test` runs them in the published 0.5.0 classes.
- **`localeList`** does not cross. The text is drawn without it and that is reported once; a host that declares `keliver.animationAudit@1` has it thrown.
- **An `AnnotatedString` with spans** in `drawText` is refused as before 0.5.1: the whole text is left out and that is reported once; a host that declares `keliver.animationAudit@1` has it thrown. Draw its parts one by one, or show it in a `Text` over the drawing.

### U92. How deep a value may nest is bounded after the protocol library has read the message — OPEN, A LIMIT (recorded 2026-12-27)
A host leaves out a value nested deeper than 100 arrays and objects (`WireDepth.MAX`) and reports it once. The check sits in the values' codecs, so the JSON library has read the whole message by then.
That reading has the library's own bound: kotlinx.serialization 1.13.0, which the 0.5 line pins, reads 400 levels (`maxNestingDepth`) and refuses a deeper message as a whole, with an exception, so nothing of that message is drawn; a value of
101 to about 400 levels is left out by itself. Text a host parses itself (recorded drawings, semantics, gestures, the frame cache's copy of them) is checked before it is parsed.
A command's plain JSON arguments and a remote object's first value have no depth check. No screen written with Compose comes near the bound: nested composables do not nest values, only nested blocks of a drawing do, 3 levels each.
**Not done, on purpose:** looking through the message's text before it is read would cost time for every message, so in every frame that changes something.

### U91. A `Slider` or `draggable` whose handler is slower than the finger falls further and further behind — FIXED for 0.5.1 in the bundle (design §57.1; seen 2026-12-25 on an emulator with an artificial 300 ms per event; not measured at normal speed)
**Fixed:** a guest that is behind handles only the newest waiting value of a `Slider` or `RangeSlider`; every other event keeps its place (`EventQueueTest`: 200 values and a slow handler). `draggable` needed nothing here: the 0.5.0 host already sums
the deltas that wait (design §57). A bundle must be built with 0.5.1; the host need not change. An app's own component with a value event still gets every one. Not run on a phone yet. What follows is the finding as made.
Every move of the finger that changes the value is an event to the app, and the app handles every one of them, in order (design §26: "nothing is coalesced"). While the handler is quicker than the moves arrive, nothing shows. When it is
slower, the events queue without limit: with 300 ms added to each, the thumb had not moved 14 s after a 1.5 s drag. Compose merges the moves of a frame, so a native app with the same slow handler is jerky but never far behind.
**Not measured:** whether a real app meets it. Still to do: drag a slider with no added delay on a slow phone (the A12) and see whether the thumb falls behind.
**The fix, not built:** it is in the runtime inside the app's bundle only, so a later bundle brings it with no new host. The app's side queues incoming events and handles them in a task posted behind the calls already waiting; of consecutive events of the
same widget and the same value event it keeps the last (for `draggable` it adds up the deltas), never across another event and never for a text field. It is the same place as U87's fix (`FastGuestProtocolAdapter.sendEvent`): build both together.

### U87. A text an app clears and then handles queued keystrokes before it draws comes back, for good — FIXED for 0.5.1 in the bundle (design §57.1; older than U76; found 2026-12-24, review of PR #585)
**Fixed:** a text that arrives after the app's state changed waits until a frame with that change is sent; the host then merges it into the cleared field (a real guest holds the keystroke: `GuestEventsTest.aTextWaitsUntilTheClearIsSent`, `EventQueueTest`; the host merges it: `ReconciledMergeTest.aClearDrawnBeforeTheKeystrokesBehindItIsMergedWithThem`).
A field that empties its own `String` state in its handler (a chat that sends on Enter) is covered too. A bundle must be built with 0.5.1; the host need not change. **Not covered:** an app whose clear lands much later than the event (a delay, a request); a field whose
own handler clears a `TextFieldValue`, a text inside the app's own class or a flow; a back press or a save that comes before the clear was drawn (they deliver the waiting text at once, as 0.5.0 did). Not run on a phone yet. What follows is the finding as made, and still true of a bundle built with 0.5.0.
A chat clears its text on Send, and a keystroke typed right after Send reaches the app's thread **after the Send and before the app's next frame**. A text event carries the whole text the field had
(`helloy`), so that keystroke's handler writes the sent text back over the clear. The app then draws `helloy`, which is exactly what the host sent: an echo. The clear was never drawn, so **no correction ever
comes**: `helloyou` stays in the field until the user deletes it, and the next Send sends it. A second Send pressed in that gap sends the earlier text again. `String` and `TextFieldValue` fields alike
(`ReconciledMergeTest.aClearNeverDrawnBringsTheSentTextBack` pins it).
**How likely:** the gap is normally 10 to 30 ms, so almost never. It is real when the app's thread is blocked for 100 ms or more (a large JSON, a long list): a busy chat on a slow phone. Not measured on a device.
**The fix, not built (decided 2026-12-24: it can ship later):** it is in the runtime inside the app's bundle only, with no wire change, no lock level and no host change, so it can follow the freeze.
`FastGuestProtocolAdapter.sendEvent` (`keliver-treehouse-guest/.../ProtocolBridgeJs.kt`) hands each event straight to its widget. It must hold a *text value-change event* until the next
`StandardAppLifecycle.sendFrame` has composed and sent its changes, if a handler has changed state since the last frame, and every later event must queue behind a held one (order is what the
fields' count of handled events rests on). The clear is then drawn with the count of the events before it, the host sees it, and its merge (design §45.2, "the chat case") does the rest. To check when it is built: the
cost of one frame for a keystroke that follows another in one frame, a handler that changes no state, and an app closed with events queued.
An argument on the event naming the text it was made on (a wire change) would not fix this alone: the app's wrapper cannot see a clear that was never drawn.

### U77. A recorded draw or layer block takes the call-record types, not the classes a screen imports; the scope's extension functions are in `dev.keliver.calls.…` — FIXED in `feat/drawing-compose-types` (design §45.6; found 2026-12-23, the sweep of design §45.5)
**Fixed (§45.6):** `DrawScope` is one type, the scope's extension functions resolve from Compose's imports, and the draw, layer and semantics members take the screen's `Brush`, `ColorFilter`, `BlendMode`, `Shape`, `StrokeCap`, `StrokeJoin`, `Stroke`/`Fill`, `TextStyle` and `TextOverflow`
(a value no call can carry is refused with an exception that says why). Review of #573 (design §45.6): `drawRoundRect` takes Compose's `CornerRadius`; `PathEffect` is one values class with Compose's API (`Stroke(pathEffect = …)`; corner and chain cross, and since §46b a dash does, `stampedPathEffect` is an error stub); the measurer-less `drawText` is `@KeliverExperimentalApi` (Compose has no such function); a theme shape is built from the theme snapshot (a theme text style crosses since U95); a conversion that throws in a draw or layer block throws in a debug build and, in a release build, is reported once and leaves out that command only. Still a record type, by decision, because no values class exists and the later alias of the ERROR stub does not change the type: `renderEffect`. What follows is the finding as made.
**Follow-up (§45.7, `feat/brush-modifiers`):** `Modifier.background(brush)`, `border(width, brush)`, `BorderStroke(width, brush)`, `Modifier.scale(x, y)` and `Path()` with Compose's import now compile and match Compose (0 pixels; core level 32); the remaining ERROR-stub overloads of the everyday modifiers (`clickable` with `role`/`onClickLabel`/`indication`, `combinedClickable`) are tabled there (built since: design §46b).
`Canvas {}`, `drawBehind {}`, `graphicsLayer {}` and `semantics { shape }` hand the screen a recorded scope whose members take `dev.keliver.calls.…` classes (`Brush`, `ColorFilter`, `BlendMode`, `DrawStyle`,
`StrokeCap`, `Shape`, `TextStyle`, `TextOverflow`), where a screen written with Compose's imports has the keliver-compose-values classes: `drawRect(brush = Brush.verticalGradient(…))`,
`style = Stroke(2f)` and `shape = RoundedCornerShape(8.dp)` do not compile (a type mismatch, loud; `drawRect(color)`, `drawCircle(color)` and the rest with plain parameters do). `fun DrawScope.helper()` names an empty
placeholder interface of values, not the recorded scope. The scope's extension functions (`inset`, `translate`, `rotate`, `scale`, `clipRect`, `clipPath`, `withTransform`, `drawText`; `DrawTransform.*`; `Path.*`)
are declared under `dev.keliver.calls.compose.…`, so Compose's own imports (rewritten to `dev.keliver.compose.…`) do not find them: a screen imports them from the calls package today (`DrawnShellSample`).
Annotated text (spans, links) set on a semantics text or drawn with `drawText` is refused with an exception (§45.5; `AnnotatedString` itself is one class now). Plan and cost: design §45.5 (about 5 to 6 agent-days
in all; the `DrawScope` placeholder's removal must precede the freeze). DECIDED 2026-12-23: the draw, layer and semantics members take the values classes and `DrawScope` becomes one type, both before the freeze
(branch `feat/drawing-compose-types`, stacked on `feat/one-class-per-type`).
**Five properties, decided and built (§45.6, §60):** the two `shape`, `.blendMode` and `.colorFilter` take the values types; `.renderEffect` stays the record type, under Compose's name. A property cannot be overloaded (changing its type later breaks source, changes the JVM getter and links-then-fails on a klib). The finding:
`GraphicsLayerScope.shape`, `.blendMode`, `.colorFilter`, `.renderEffect` and `SemanticsPropertyReceiver.shape`. Nothing that compiles today with Compose's imports sets them (they take record types); the fix is the values type.
Adding values-typed OVERLOADS of the functions is no way out either: the defaulted record parameters make `drawCircle(Color.Red)` ambiguous (design §45.5, "Why added overloads are wrong").
An app's own `VisualTransformation` (a card number's spaces, syntax highlighting) did not compile in a guest: built since (U89).

### U84. A bundle that finished loading after its app was closed crashed the process — FIXED in 0.5.0 (found 2026-12-23, CI run 51302504796, emulator)
Under the start policy `parallel` the cached release finished loading 3 ms before the lookup named a newer one; the host closed the cached release's `TreehouseApp`; the loaded code then reached `createCodeSession` on the Zipline
thread, which did `spec ?: error("closed")`: `IllegalStateException: closed`, uncaught, and the process died with an update waiting.
**Who could meet it:** an app on the released 0.4.1 has the same library line, but the host templates of tools 0.3.18 and before never close a `TreehouseApp` (they start `network-first`), so only a host that calls `close()` itself while
code is loading, in a window of a few milliseconds. The `parallel` start, which closes a losing app, is not in a released template.
**Fixed:** late code is dropped quietly: its Zipline is closed on the Zipline thread and nothing is reported as a failure. The same fix covers what was found beside it: Ziplines the loader had sent to a cancelled collector
(`stop`, `restart`, `close`) were never closed; `close()` shut the Zipline thread down before a load still finishing could close what it made (on iOS those tasks were dropped, so the QuickJS instance leaked); `start()` and `restart()`
after `close()` threw (a crashed screen's restart button can outlive its app), and now do nothing; a call end or uncaught exception after a code session's publisher closed would have thrown.
Tests: `ClosedAppLateCodeTest` (runs with `-PkeliverWithTestApp`).

### U85. A dialog, sheet, menu, popup or tooltip of a screen that is not shown stayed open over the next one — FIXED in 0.5.0 (found 2026-12-24, the accessibility review)
A window is a root of its own: neither the retained container's "not placed" nor a cached frame's "not drawn" reached it. With retained screens, a sheet left open on the list stayed over the detail screen, took its back presses and
trapped a screen reader; a prepared screen that opens with a dialog could show it before any tap. Now every generated window opens through one place in the host (`GeneratedWindow`), which opens none in a hidden, prepared or inert
entry, or under a cached frame. The window opens when its screen is shown, with what it held (a list's position, a field's text); the guest is not asked to dismiss it and needs nothing for this. Tests: `HiddenWindowsTest`.
**Left:** a window that an app's own host component opens is not covered: read `LocalRetainedHidden` (and `LocalContentShown`) in it. A sheet closed this way slides in again when its screen is shown, where one of a native `NavHost` does the same.

### U86. `Dialog`, `Popup` and the date pickers' arguments: what a guest can write, what differs — built in `feat/windows-and-dates` (design §55; found 2026-12-23, the everyday-screens review)
`Dialog`, `Popup`, `DialogProperties`, `PopupProperties` and `rememberDatePickerState` / `rememberDateRangePickerState` with all their arguments are Compose's, with these differences:
- **`SelectableDates` is asked ahead.** The host never waits for the guest, so the guest asks the app's rule for 24 months (the one shown, the 12 before it and the 11 after) before the picker is drawn, then for the rest of `yearRange`, 12 months a frame (about 3 seconds for
  1900..2100, if the rule stays the same object that long). A day without an answer yet is disabled. **Write the rule in a `remember`:** one that is another object at each recomposition (`object : SelectableDates { … }` written in the call) starts again each time, so on a screen that keeps recomposing
  only those 24 months are ever answered, and the days beyond them stay disabled. No answer is taken from an earlier rule. When a rule changes while the picker is open, a date already chosen stays chosen, in Compose too: check it where the user confirms. Years more than 500 away from the month shown are not asked about, so they are not selectable.
- **A rule that throws.** For the month shown it throws in the app's composition, as Compose's calendar does. For any other month, which Compose would ask only when the user opens it, the answer is no for that month (or year), reported once; it stays no when the user gets there, where Compose would throw.
- **Back inside a window** is Compose's: the newest enabled `BackHandler` in it (a `KeliverNavHost`'s too), then the window's `onDismissRequest`, never the screen below. On Android a FOCUSABLE `Popup` (every menu) takes the back key itself, before any `BackHandler` in its content: that is Compose's own behaviour, and Keliver's is the same. So is an `ExposedDropdownMenuBox`'s: while it is expanded, back asks it to close first, whatever is in the menu.
- **`Popup(popupPositionProvider = …)`** takes the providers a guest can make (`TooltipDefaults.rememberTooltipPositionProvider()` and the others); a `PopupPositionProvider` of the app's own is code the host would have to call while it lays out, and is a compile error.
- **`state.selectableDates` and `state.locale`** cannot be read in a guest (compile errors), nor can `DialogProperties` of one platform (`securePolicy`, `decorFitsSystemWindows`, `windowToken`).
- **A `yearRange` outside 1..9999** is reported by the host, which then lets no date be picked.

### U78. Window insets and the font scale: what a guest can write, what stays a compile error, what a host does not send — built in `feat/window-insets` (design §46; found 2026-12-23, the everyday-screens review)

The guest DESCRIBES window insets (`WindowInsets.statusBars`, `.ime`, `WindowInsets(top = 8.dp)`, `only`, `union`, `add`, `exclude`, the `*Defaults` insets) and the host's own Compose resolves them, so consumption and the keyboard's animation are Compose's and cost no message per frame. **A Scaffold does not consume the insets it turns into padding** (Compose's own sample: "consume insets as scaffold doesn't do it by default"): write `Modifier.padding(inner).consumeWindowInsets(inner)` before an `imePadding()` or a `systemBarsPadding()`, as in Compose.
- **`asPaddingValues()`** is a described `PaddingValues` (`contentPadding = WindowInsets.navigationBars.asPaddingValues()`), resolved by the host with Compose's own function, so it ignores consumption as Compose's does. Its numbers cannot be read in a guest: reading one (`calculateTopPadding()`) throws with the reason.
- **Still a compile error, with its reason:** reading an inset as a number (`getLeft`, `getTop`, `getRight`, `getBottom` with a density) and `asPaddingValues(density)`.
- **A name this host does not know** (a newer guest's inset name or form, or a kind inside another value) is reported once and harmless (zero insets), never thrown (§46).
- **Not generated:** `onConsumedWindowInsetsChanged`, `recalculateWindowInsets`, `fitInside`/`fitOutside` (rulers), `MutableWindowInsets`, `WindowInsetsAnimation`, `WindowInsetsRulers`: error stubs as before.
- **`fontScale`:** `UiConfiguration.fontScale` and `LocalDensity.current.fontScale` are the host's (Android's views host, `RedwoodContent` and `TreehouseContent` send it); **the iOS `RedwoodUIView` (the non-Compose view host) sends 1.0, and so does the web's `RedwoodHTMLElementView`**, because UIKit has no one number for it (`UIFontMetrics` scales per text style). A Compose iOS host sends Compose's. The `sp` conversions (`TextUnit.toPx()`, `Dp.toSp()`, …) are compile errors: Android 14 and later scale text non-linearly, so `sp * fontScale` is not the host's own number.
- **`LocalDensity` is an object, not a `ProvidableCompositionLocal`:** `LocalDensity.current` works; `LocalDensity provides …` is a compile error (a guest-provided density would change only what the guest reads).
- **A sheet's `contentWindowInsets`** is a composable lambda in Compose: the guest runs it in composition (it only describes) and sends the description.

### U88. Sticky headers and grid spans: where they still differ from Compose — OPEN, RECORDED (built in `feat/sticky-and-span`, 2026-12-25; design §56)

`stickyHeader` (lists and grids) and `span` (grids and staggered grids) are ordinary Compose code in a guest, and the host's own Compose sticks and places. What differs:
- **A fling past more than 32 headers on one side** composes the first eight and those nearest its end: while it passes the others, the header's place shows the list's placeholder (never another section's header). A finger that drags past more than four headers before the guest answers one report sees the same for a moment.
- **A long `animateScrollToItem` over many sections** keeps the headers on its way only until the host first reports where the list is (300 ms); after that a header it passes can show as a placeholder for a frame or two.
- **Every span is evaluated when the grid's content changes**, also for a change of one row: 10,000 calls of the app's `span` for a grid of 10,000 items, where Compose stops at the lines in view. A scroll evaluates none. Not timed on the A12 yet.
- **`maxLineSpan` in a grid with `GridCells.Adaptive` or `FixedSize`** is the host's to know. Until the first layout is reported it is a large number, so `GridItemSpan(maxLineSpan)` is a whole line at once, and arithmetic on it (`GridItemSpan(maxLineSpan / 2)`) is right one round trip later, and again after the width changes. `GridCells.Fixed` is exact from the first frame.
- **`contentType` is accepted and not sent**, as for every lazy item: the host reuses item slots without it.
- **A stored frame (NF5)** draws a list's first rows and does not stick a header: it is replaced by the live list.
- **The portal's editor** keeps a `stickyHeader { }` block, and an item with `span = …`, as code (the canvas says it does not draw it).

### U89. An app's own `VisualTransformation`: what a person can see before the guest has answered — OPEN, RECORDED (built in `feat/visual-transformation`, 2026-12-25; design §59)

A card number in groups, an amount with separators, a date with its placeholder are ordinary Compose code in a guest: a lambda, a class or a remembered `VisualTransformation`. The guest runs it and sends its result, with the results for the likely next keystrokes, and the host draws them. After the guest's answer everything is Compose's (text, styles, caret). Right at once, at the end of the text: one or two characters of the kind (digit, letter, sign) of the last one, after a sign one more sign or one digit, and one or two deleted. A letter after a digit, a digit after a letter or a letter after a sign (`12/a`) is not foreseen. For one trip to the guest and back the rest is the last result carried over the edit:
- **A paste:** the first two characters are formatted, the others run on (`$7654321`, then `$7,654,321`).
- **The first edit after a tap into the middle of a `String` field:** the separators are one place off. A `TextFieldValue` field's guest knows the caret, and is right at once.
- **More than two characters typed ahead of the guest**, a hardware keyboard's Delete, an autocorrected word: separators off, until the answer.
- **A filter that treats particular characters otherwise** (a check digit in red) can colour the typed one as its neighbour.
- **A field that hides characters** (a mask of the app's own; `PasswordVisualTransformation` runs on the host and is not concerned). A character typed or deleted where the guest expected it looks as in Compose at once. Any other new character is drawn as the mask of the character before it or, where that one is visible, not at all until the answer: a card number pasted into an empty field with "the last four visible" shows nothing for one trip, and of two digits typed fast after `•••-` the second appears with the answer. The caret counts what is not drawn: a tap at the end, or the End key, puts it after it. If the guest never answers, it stays so. What was visible before stays visible until the answer: with the last four visible, a fifth character pasted behind them leaves the four as they were.
- **What can still be drawn in the clear for that moment** is a character of a filter that hides only for a text nobody asked it about. It is asked for the field's text, the texts one or two characters away, ten, twelve and sixteen digits (a telephone, an identity and a card number), and one text of about sixty characters with two scripts, digits, signs, an emoji and an address. If it hides one character in any of them, nothing unforeseen is shown (a filter that hides something else and shows digits still shows a text of up to sixteen digits only). A filter that hides nothing in all of them, and does hide for example eleven digits exactly, a text that is one whole e-mail address, or what follows a certain word, shows a PASTE of such a text until the answer. So does one that hides a single letter or sign the mixed text does not have (some of the digits only is seen, and each digit is then asked), and a remembered one that reads changed state: it is not asked about the long texts again. For a secret take `PasswordVisualTransformation`, or hide by place or kind.
- **A filter that leaves a sign out and shows it as another** (drops `+`, draws `(`) can draw a paste after it with that sign repeated, until the answer.
- **The first moment after a field appears:** what the filter hides is not known yet, so an unforeseen character is not drawn until the answer, also in a field that hides nothing.
- **A filter that takes numbers only** (it throws for a letter or drops it) shows a pasted text of up to sixteen characters at once, a longer one with the answer; one that reads an `Int`, up to ten.
- **The filter runs seven times for a keystroke** (eleven to thirteen when the screen makes it anew each time, without `remember`; for one that hides some of the ten digits thirteen, and seventeen), also for texts nobody typed (`4256` after `42`): it must be a pure function, as Compose asks. What it throws for such a text is ignored. In a text over 100 characters the next ones are not asked. When nothing changed but a lambda that is not remembered, it runs five to seven times and nothing is sent.
- **Paragraph styles that cross** (Compose throws for them in the filter's own `AnnotatedString`; a guest's bug could still send them): the host leaves out the later one and reports it once, in a field and in a `Text`.
- **A wrong `OffsetMapping`** (an offset outside the text) throws on a debug host with Compose's message. A release app reports it once and moves the offset to the text's end, where native Compose crashes.
- **A cached first frame (NF5)** shows the field empty, also where the filter shows something for an empty text (`+91 `).
- **The portal's editor** keeps such a field as code; the compiled preview draws it.
- **Not built:** `outputTransformation` and `inputTransformation` of the `TextFieldState` fields are still compile errors (§59.5).

### U90. One state on two widgets: what is still not Compose's — OPEN, RECORDED (`fix/shared-host-state`, 2026-12-25; design §32.1)

One state object given to two widgets is now one real state on the host, as in Compose. Before, each widget had a copy: back closed the copy of a drawer's sheet, the drawer stayed open, and the next back left the screen under it. What still differs:
- **One `LazyListState` on two lists at the same time.** Each list scrolls on its own, and the state tells the position of whichever moved last. The guest's log says so once. Compose does not keep two such lists together either: scrolling the first moved only the second in the test (`SharedStateTest.twoListsOfOneState`). Give each list a `rememberLazyListState()` of its own. One list that moves to another place in the screen keeps its position.
- **One `PagerState` on two pagers at the same time.** Both pagers follow the state. In Compose only the one drawn last does; the other stays at its old page. The page the screen reads is the same. In an `AnimatedContent` or a `Crossfade` that has a pager of one state in the old and the new content, a scroll while the old one fades out takes the old one along, to an empty page.
- **A scroll by a distance (`scrollBy`, `animateScrollBy`) that is still running when its widget is replaced** by another one with the same state is cancelled: the screen stops where it was and the calling coroutine is cancelled. In Compose the scroll belongs to the state and goes on. A scroll to a place (`animateScrollToPage`, `scrollTo`) is finished by the new widget.
- **Closed: a `BackHandler` inside a drawer's sheet, or inside an expanded `SearchBar` or `DockedSearchBar`,** came after the widget's own back; it has Compose's place now, which is first (`WindowBackTest`, on the JVM; Android's own back path is seen only on a device).
- **Back in a kept screen that is not on show** (a drawer or a search bar left open in it) goes to the screen on show, and the drawer is still open on return. Three things differ. On Android before activity 1.12 the drawer's own back handler is added again when the screen returns, so it can come before a `BackHandler` that the app put after the drawer in the same screen; Compose adds both again, in their order. Off Android, and on Android from activity 1.12, a back swipe that began on the drawer and is under way when another screen covers it still ends with the drawer; Compose drops it. And a dialog of an app's own host widget that is still open over a screen when another one covers it: on Android before activity 1.12 back closes the dialog, whatever a `BackHandler` inside it would do. On iOS an app that such a dialog shows with `TreehouseContent` does not get the back swipe then (seen by reading, not run).
- **Android 14 and later: a `BackHandler` of `RedwoodContent` that is disabled while its back swipe is under way** is still called when the swipe ends (seen by reading, not run). An app shown with `TreehouseContent` passes that back on to the next handler. **The owner's ruling, 2026-12-26:** it may wait until after 0.5.0.
- **Closed: an app (`TreehouseContent`) or a `RedwoodContent` that a host widget shows inside a covered screen.** On iOS the inner app took the back swipe of the screen on show, unseen; on Android a `RedwoodContent` kept the back dispatcher of its first composition. Neither takes a back while a screen around it is covered, and both do again once they are on show, without starting again (`CoveredAppBackTest`, on the JVM with the callbacks iOS uses; `CoveredRedwoodContentTest`, on Robolectric; not run on a device). A swipe that the inner app follows when it is covered is cancelled for it, and the end of that swipe is a back of the screen on show.
