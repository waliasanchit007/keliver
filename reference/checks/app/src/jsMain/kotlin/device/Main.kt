package checks.device

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import app.cash.zipline.Zipline
import app.cash.zipline.ZiplineService
import checks.logic.ChecksEnv
import checks.logic.Web
import checks.logic.WebResponse
import checks.screens.ChecksApp
import dev.keliver.capabilities.HostHttpRequest
import dev.keliver.compose.root.protocol.guest.KeliverComposeProtocolWidgetSystemFactory
import dev.keliver.hostkit.KeliverScreenHost
import dev.keliver.http.HostHttpProvider
import dev.keliver.http.asHostHttp
import dev.keliver.treehouse.AppService
import dev.keliver.treehouse.StandardAppLifecycle
import dev.keliver.treehouse.TreehouseUi
import dev.keliver.treehouse.ZiplineTreehouseUi
import dev.keliver.treehouse.asZiplineTreehouseUi

/** The service the host take()s, by shape (keliver-new-device-target.sh writes it; this file replaces the one it wrote). */
interface PortalPresenter : AppService, ZiplineService {
  fun launch(): ZiplineTreehouseUi
  fun launchRoute(route: String, screen: KeliverScreenHost): ZiplineTreehouseUi
}

/** The host's HostHttp, taken once per code load and never closed. */
private val hostHttp: HostHttpProvider by lazy { Zipline.get().take<HostHttpProvider>("HostHttp") }

/** The host's HTTP as an app uses it (`asHostHttp`): `withRequestProgress` and `withRequestTimeout` work through it. */
private object HostWeb : Web {
  override suspend fun send(method: String, path: String, query: Map<String, String>, body: String?): WebResponse {
    val response = hostHttp.asHostHttp().execute(HostHttpRequest(method = method, path = "/$path", query = query, body = body))
    return WebResponse(response.status, response.body, response.headers)
  }
}

private class AppUi(private val screen: KeliverScreenHost? = null) : TreehouseUi {
  @Composable
  override fun Show() {
    val env = remember { ChecksEnv(web = HostWeb, closeScreen = screen?.let { { it.closeScreen() } }) }
    ChecksApp(env)
    LaunchedEffect(Unit) { KeliverTiming.mark("content") }
  }

  override fun close() {
    screen?.close() // the host's handle for this screen, released with it
  }
}

private class AppPresenter(json: kotlinx.serialization.json.Json) : PortalPresenter {
  override val appLifecycle = StandardAppLifecycle(
    protocolWidgetSystemFactory = KeliverComposeProtocolWidgetSystemFactory,
    json = json,
    widgetVersion = 1U,
  )

  override fun launch(): ZiplineTreehouseUi = AppUi().asZiplineTreehouseUi(appLifecycle)

  override fun launchRoute(route: String, screen: KeliverScreenHost): ZiplineTreehouseUi = AppUi(screen).asZiplineTreehouseUi(appLifecycle)
}

fun main() {
  val zipline = Zipline.get()
  zipline.bind<PortalPresenter>("PortalPresenter", AppPresenter(zipline.json))
}
