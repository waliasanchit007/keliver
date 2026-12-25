# Moving a Compose screen

For a screen you already have in Jetpack Compose that should ship over the air. This is the 0.5 line
(**0.5.0, not yet published**); a 0.4 app writes a different, older widget grammar. To set an app up
first, see the [0.5 quick start](QUICKSTART_0.5.md). The names that compile are listed in
[`llms.txt`](../llms.txt) and [`AGENT_GUIDE.md`](AGENT_GUIDE.md).

[`keliver-migrate`](MIGRATION_TOOL.md) does **not** do this: it converts only the older 0.4 widgets.

## 1. Imports

To move a Compose screen, change `androidx.compose.` to `dev.keliver.compose.` in its imports, except
`androidx.compose.runtime.*`, then follow each compiler message.

| in your screen | in the guest |
|---|---|
| `androidx.compose.runtime.*` (`remember`, `mutableStateOf`, `LaunchedEffect`, `collectAsState`, `@Composable`) | unchanged |
| `androidx.compose.ui`, `foundation`, `material3`, `animation` | the same path under `dev.keliver.compose` |
| `androidx.activity.compose.BackHandler` | `dev.keliver.compose.BackHandler` |
| `coil3.compose.AsyncImage` | `dev.keliver.coil3.compose.AsyncImage` (see [the coil page](agent/coil.md)) |

A name that exists in Compose but not in Keliver fails to compile with a message that says what to use
instead. A parameter marked `unsupported` on a catalog page is left out.

## 2. What the screen may not reach

The screen runs in a guest with no Android in it: no `Context`, no `viewModel()`, no Hilt, no platform
APIs.

- **`viewModel()`, Hilt and `collectAsStateWithLifecycle`:** replace them with a presenter that takes
  its repository as a parameter and uses `collectAsState`. Build the repository where you build the
  presenter, in the guest's `device/Main.kt`, and pass it in. (A screen that must keep a ViewModel
  class can use `dev.keliver:keliver-vm`'s `keliverViewModel { … }`; it is not Android's `ViewModel`.
  It is cleared when its screen leaves the composition: when the screen is popped and, unless the app
  turns retention on (it is off by default), also when another screen covers it.) The shape is in
  [`SCREEN_ARCHITECTURE.md`](SCREEN_ARCHITECTURE.md).
- **Your API:** add `dev.keliver:keliver-http` to the guest (a 0.5 device target already does) and give
  the host your base URL (`--api-base-url`; an Android host keeps it as `keliver.apiBaseUrl`). The
  development host never calls a real API.
- **Native things** (share, haptics, open one of your app's screens, pick an address): a bridge. You
  write one annotated interface in a module the guest and the hosts share, and the hosts implement it.
  One line in `keliver.portal.json` wires the module into both hosts and the editor. The guide is
  [`BRIDGES_HOWTO.md`](BRIDGES_HOWTO.md). The `keliver-bridge*` libraries publish with 0.5.0.

## 3. Navigation

`androidx.navigation`'s `NavHost` does not run in a guest. For a second screen add
`dev.keliver:keliver-nav`:

```kotlin
import androidx.compose.runtime.Composable
import dev.keliver.nav.KeliverNavHost
import dev.keliver.nav.rememberKeliverNavController

sealed interface Route {
  data object Home : Route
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

**On iOS a swipe from the leading edge is a back press** on a 0.5 host, as system back is on Android. A
0.4 host has none, and many people look for a button: give each pushed screen one.

The screen pops when the back gesture ends. `NavHost`'s preview of the previous screen under the
finger (Android's predictive back) is not there yet; [what a person sees](DEVICE_HOST.md) is under
"Predictive back".

## 4. Icons and images

`Icons.*` holds the 48 Material icons of the core set ([the list](agent/icons-core.md)). An icon
outside it, or your own drawable or vector, does not compile or does not draw: ship it as an image
and load it with `AsyncImage`.

A bundle carries no `res/` folder, so your brand's font and any image that must be there without a
network belong to the host. Register them by name before the first screen (Android: in
`Application.onCreate`; iOS: before the host starts):

```kotlin
// host: import dev.keliver.compose.core.composeui.HostResources
HostResources.registerFontFamily("Brand", FontFamily(Font(R.font.brand_regular), Font(R.font.brand_bold, FontWeight.Bold)))
HostResources.registerPainter("logo") { painterResource(R.drawable.logo) }
```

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
`dev.keliver:keliver-compose-material3-overlays-compose` (dialogs, menus, sheets) or
`dev.keliver:keliver-compose-material3-pickers-compose` (date and time pickers).
