# Waits for open pull requests

Ordinary Compose, not compiled: the APIs are not in `main`. When a pull request merges, move its file into
`app/src/jsMain/kotlin/screens/`, add a `Route` and a `MENU` entry in `App.kt`, drop its line from `WAITING`,
and add it to `keliver-nav-testing`'s `ChecksAppTest`. The imports are the generated names
(`dev.keliver.compose.*` for `androidx.compose.*`).

| File | Waits for |
|---|---|
| `TextFieldValueScreen.kt` | #585 |
| `PlatformScreen.kt` | #581 |
| `WindowsScreen.kt` | #601 |
