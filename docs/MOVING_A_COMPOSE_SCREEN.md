# Moving a Compose screen

For a screen you already have in Jetpack Compose that should ship over the air. This is the 0.5 line
(0.5.0); a 0.4 app writes a different, older widget grammar. To set an app up
first, see the [0.5 quick start](QUICKSTART_0.5.md). The names that compile are listed in
[`llms.txt`](../llms.txt) and [`AGENT_GUIDE.md`](AGENT_GUIDE.md).

[`keliver-migrate`](MIGRATION_TOOL.md) does **not** do this: it converts only the older 0.4 widgets.

## 1. Imports

To move a Compose screen, change `androidx.compose.` to `dev.keliver.compose.` in its imports, except
`androidx.compose.runtime.*` and `androidx.compose.ui.geometry.*`, then follow each compiler message.

| in your screen | in the guest |
|---|---|
| `androidx.compose.runtime.*` (`remember`, `mutableStateOf`, `LaunchedEffect`, `collectAsState`, `@Composable`) | unchanged |
| `androidx.compose.ui.geometry.*` (`Offset`, `Size`, `Rect`) | unchanged |
| `androidx.compose.ui`, `foundation`, `material3`, `animation` | the same path under `dev.keliver.compose` |
| `androidx.activity.compose.BackHandler` | `dev.keliver.activity.compose.BackHandler` |
| `coil3.compose.AsyncImage` | `dev.keliver.coil3.compose.AsyncImage` (see [the coil page](agent/coil.md)) |

A name that exists in Compose but not in Keliver fails to compile with a message that says what to use
instead. A parameter marked `unsupported` on a catalog page is left out.

## 2. What the screen may not reach

The screen runs in a guest with no Android in it: no `Context`, no `viewModel()`, no Hilt, no platform
APIs.

- **`viewModel()`, Hilt and `collectAsStateWithLifecycle`:** write an ordinary class that holds the
  state and takes its repository as a parameter. Make it once in the guest's `device/Main.kt`, pass it
  down, and read a `Flow` with `collectAsState`. It survives back and rotation, not the end of the
  process. `rememberSaveable` and the navigation stack (`@Serializable` routes) survive all three on a
  0.5 Android host. When someone signs out, make a new one. The guide has the whole table and a compiled
  example ([Instead of a ViewModel](AGENT_GUIDE.md#instead-of-a-viewmodel)). (A screen that must keep a ViewModel
  class can use `dev.keliver:keliver-vm`'s `keliverViewModel { … }`; it is not Android's `ViewModel`.
  It is cleared when its screen leaves the composition: when the screen is popped and, unless the app
  turns retention on (it is off by default), also when another screen covers it.)
- **The screen's shape** stays as it is: parameters in, callbacks out. Only a screen that you edit in the
  portal's visual editor needs Screen / Presenter / Bindings
  ([`SCREEN_ARCHITECTURE.md`](SCREEN_ARCHITECTURE.md)).
- **Your API:** add `dev.keliver:keliver-http` to the guest (a 0.5 device target already does), take the
  host's service with `KeliverHttp(Zipline.get().take<HostHttpProvider>("HostHttp"))` in
  `device/Main.kt`, and give the host your base URL (`--api-base-url`; an Android host keeps it as
  `keliver.apiBaseUrl`)
  ([Data over HTTP](AGENT_GUIDE.md#data-over-http)). In place of Ktor's `onUpload` and `onDownload`, put
  the call in `withRequestProgress(onUpload = { sent, total -> … }) { … }`.
- **Java's library:** the guest is Kotlin/JS, so there is no `java.*`, `String.format` or `NumberFormat`.
  Format prices and dates in Kotlin ([Not a JVM](AGENT_GUIDE.md#not-a-jvm)).
- **Native things** (share, open one of your app's screens, pick an address): a bridge. You write one
  annotated interface in a module the guest and the hosts share, and the hosts implement it. One line in
  `keliver.portal.json` wires the module into both hosts and the editor. [`BRIDGES_HOWTO.md`](BRIDGES_HOWTO.md)
  shows how, and what has not been tried yet. The `keliver-bridge*` libraries are published from 0.5.0. Haptics
  need no bridge: `LocalHapticFeedback` is in the guest, as in Compose.
- **The wallpaper's colours** (`dynamicLightColorScheme(context)` in your `Theme.kt`): write
  `val colorScheme = if (isSystemInDarkTheme()) DarkColorScheme else LightColorScheme` and drop the
  `Build.VERSION` and `LocalContext` branch. If you want the wallpaper's colours, pass no `colorScheme`
  to `MaterialTheme` and set `DYNAMIC_COLOR` to `true` in your Android host's `KeliverLine.kt`: the
  screen then draws with the host's theme (Android 12 or later).

Some things that look like they need a change do not:

- `Dialog` and `Popup` are in the core group and need no host flag (`AlertDialog`, `DropdownMenu` and
  sheets do: section 5). A `PopupPositionProvider` of your own does not compile.
- `TextField` and `BasicTextField` take a `TextFieldValue`, as well as a `String`, and a
  `VisualTransformation` of your own (a card number in groups). The guest runs it several times per
  keystroke, so it must be a pure function; after a paste its separators are right a moment later.
- A sheet's `properties`, `confirmValueChange` and `scaffoldState`, `SearchBarDefaults.InputField` and a
  snackbar look of your own (`SnackbarHost(state) { data -> … }`) are in the guest. Let
  `confirmValueChange` only read and write Compose state: it is asked ahead, not when the user closes the
  sheet. Do other work in `onDismissRequest`.
- `RoundedCornerShape` and `CutCornerShape` take every corner form in dp and percent, not in pixels.
- `stickyHeader` is in lazy lists and grids.
- An enum in `rememberSaveable` needs no `Saver`. Two rare cases do, and the log names them
  ([what a screen saves](DEVICE_HOST.md#what-a-screen-saves-a-rotation-and-a-process-death-the-05-lines-hosts)).

## 3. Navigation

`androidx.navigation`'s `NavHost` does not run in a guest. For a second screen add
`dev.keliver:keliver-nav`:

```kotlin
import androidx.compose.runtime.Composable
import dev.keliver.nav.KeliverNavHost
import dev.keliver.nav.rememberKeliverNavController
import kotlinx.serialization.Serializable

@Serializable
sealed interface Route {
  @Serializable
  data object Home : Route

  @Serializable
  data class Order(val id: String) : Route
}

@Composable
fun App() {
  val nav = rememberKeliverNavController<Route>(Route.Home)
  KeliverNavHost(nav) { route ->
    when (route) {
      Route.Home -> HomeScreen(onOpen = { nav.navigate(Route.Order(it)) })
      is Route.Order -> OrderScreen(route.id, onBack = { nav.pop() })
    }
  }
}
```

`KeliverNavHost` pops on back while there is more than one entry, as `NavHost` does; at the first
screen back goes to the app around it. A `BackHandler` inside a screen wins, so a screen can ask
"discard changes?" or block back with `BackHandler {}`. If your app already writes its own
`BackHandler` for the stack, write it after the `KeliverNavHost` call (or inside a screen) if it does
something else than pop.

There is no `popUpTo`. After a sign-in call `nav.replaceAll(Route.Home)`: back then leaves the app and
does not show the sign-in again. To go back several screens call `nav.popUntil { it == Route.Home }`.

A screen that another one covers leaves the composition, so on back its `remember` is empty and its
`LaunchedEffect`s run again (unless the app turns retention on). Keep loaded data in a class above the
screen, and what the user typed in `rememberSaveable`.

On Android the back stack survives a rotation and a process death when the route type and every route are
`@Serializable`, as above (the app needs the Kotlin serialization plugin, which `keliver-init` applies).

**On iOS, on a 0.5 host a swipe from the leading edge runs the newest enabled handler** (a `BackHandler`,
or the pop of `KeliverNavHost`), as system back does on Android; 0.4 hosts have none. Many people look for a
button: give each pushed screen one.

The screen pops when the back gesture ends. `NavHost`'s preview of the previous screen under the
finger (Android's predictive back) is not there yet; [what a person sees](DEVICE_HOST.md) is under
"Predictive back".

## 4. Icons and images

`Icons.*` holds the 48 Material icons of the core set ([the list](agent/icons-core.md)). For an icon
outside it, or your own vector, put its `ImageVector` file (from Android Studio, Figma or an SVG
converter) in the app and change `androidx.compose.` to `dev.keliver.compose.` in its imports, except
`androidx.compose.ui.geometry.*` and `androidx.compose.runtime.*`. The visual editor's canvas does not
draw it; the device and the compiled preview do.

**A picture of the screen's own** (PNG, JPEG or WebP; Keliver 0.5.1) goes where Compose Multiplatform has it, in
the guest's `src/jsMain/composeResources/drawable/`, and travels with the bundle:

```kotlin
import com.example.shop.generated.resources.Res   // <group>.<module>.generated.resources
import com.example.shop.generated.resources.gold_bar
import dev.keliver.org.jetbrains.compose.resources.painterResource

Image(painterResource(Res.drawable.gold_bar), contentDescription = null)
```

- From an Android module, copy `res/drawable-xxhdpi/gold_bar.png` to `composeResources/drawable-xxhdpi/` and write `Res.` for
  `R.`. A file in `drawable/` itself is 1 dp per pixel. Of several densities the densest is sent to every phone.
- `keliverPictures { packageOfResClass.set("com.example.app") }` in the guest's `build.gradle.kts` sets another package for `Res`.
- **The host must be built with 0.5.1.** On a 0.5.0 host the picture's space is empty, at the right size, and the log says so once.
- The app's first opening downloads all pictures before the first screen shows; later ones have them, and an update brings only
  those that changed. Keep them small: the build warns above 1 MB together. A large photo, or one of many, is for `AsyncImage`.
- No vectors (see above), no GIF, no dark or language directories: give such a picture its own name and choose it in the screen.
  The build refuses what a phone would not draw, and says what to do.
- The visual editor does not draw these pictures: its canvas shows the `Image` as code, the compiled preview an empty space. An editor made
  by tools older than 0.3.20 does not know `Res`: add `kotlin.srcDir("../build/generated/keliver/pictures/kotlin")` to the source
  set in `editor/build.gradle.kts` (`../<module>/build/…` for a guest in a module), and run `./gradlew keliverPictures` in the app.

Your brand's font, and a picture that belongs to the app rather than to a screen, come from the host: a bundle carries no
`res/` folder. Register them by name, once, before the first screen. On Android that is
`onCreate` of the host's `Application` (`HostApp.kt`, or your own class if the host is a module of your
app), before `keliver.start()`, with the files in that module's `res/`.

```kotlin
// Android host: import dev.keliver.compose.core.composeui.HostResources
HostResources.registerFontFamily("Brand", FontFamily(Font(R.font.brand_regular), Font(R.font.brand_bold, FontWeight.Bold)))
HostResources.registerPainter("logo") { painterResource(R.drawable.logo) }
```

On iOS there is no `R.`: add the files to the app target in Xcode, and read their bytes in
`host-ios`'s `MainViewController.kt`. These lines compile; they have not been run on a device.

```kotlin
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import dev.keliver.compose.core.composeui.HostResources
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import org.jetbrains.skia.Image
import platform.Foundation.NSBundle
import platform.Foundation.NSData
import platform.Foundation.dataWithContentsOfFile
import platform.posix.memcpy

private var brandRegistered = false

private fun registerBrand() {
  if (brandRegistered) return
  brandRegistered = true
  HostResources.registerFontFamily(
    "Brand",
    FontFamily(
      Font("brand_regular", bundled("brand_regular", "ttf")),
      Font("brand_bold", bundled("brand_bold", "ttf"), FontWeight.Bold),
    ),
  )
  val logo = BitmapPainter(Image.makeFromEncoded(bundled("logo", "png")).toComposeImageBitmap())
  HostResources.registerPainter("logo") { logo }
}

@OptIn(ExperimentalForeignApi::class)
private fun bundled(name: String, type: String): ByteArray {
  val path = NSBundle.mainBundle.pathForResource(name, type) ?: error("$name.$type is not in the app")
  val data = NSData.dataWithContentsOfFile(path) ?: error("cannot read $path")
  return ByteArray(data.length.toInt()).apply { usePinned { memcpy(it.addressOf(0), data.bytes, data.length) } }
}
```

Call `registerBrand()` in `MainViewController()`, before `Keliver.viewController()`.

```kotlin
// guest: in place of FontFamily(Font(R.font.…)) and painterResource(R.drawable.…)
val Brand = FontFamily.named("Brand")
Image(hostPainter("logo"), contentDescription = "Our logo")
```

A name the host does not know draws the default font, or nothing, and is reported once. So ship the
host with a new font or image before the bundle that names it.

## 5. Before you ship a host

Scaffold every host with `--overlays --pickers` unless you are sure: without them no later bundle can
use `AlertDialog`, `DropdownMenu`, sheets or date pickers until you ship a store update. The flags are
the host's half: to compile a screen that uses one, the guest also depends on
`dev.keliver:keliver-compose-material3-overlays-compose` (`AlertDialog`, menus, sheets) or
`dev.keliver:keliver-compose-material3-pickers-compose` (date and time pickers).
