package single.device

import androidx.compose.runtime.Composable
import app.cash.zipline.Zipline
import app.cash.zipline.ZiplineService
import dev.keliver.material.protocol.guest.KeliverMaterialProtocolWidgetSystemFactory
import dev.keliver.treehouse.AppService
import dev.keliver.treehouse.StandardAppLifecycle
import dev.keliver.treehouse.TreehouseUi
import dev.keliver.treehouse.ZiplineTreehouseUi
import dev.keliver.treehouse.asZiplineTreehouseUi
import dev.keliver.hostkit.KeliverScreenHost
import single.logic.HomePresenter
import single.screens.HomeScreen

/**
 * The service the generic keliver device host take()s.
 *
 * Declared here BY SHAPE on purpose: Zipline binds services by name and
 * signature, so this app does not need the host's own module on its
 * classpath — which matters, because that module is not published.
 */
interface PortalPresenter : AppService, ZiplineService {
  fun launch(): ZiplineTreehouseUi

  /**
   * A screen for a route (host kit): the app opens a Keliver screen with a
   * route such as "orders/42?tab=items", its query already cut to the keys the
   * app allows. Each path segment, key and value is form-encoded (UTF-8; "+"
   * is a space). Hosts from before it call launch() only.
   */
  fun launchRoute(route: String, screen: KeliverScreenHost): ZiplineTreehouseUi
}

/**
 * One screen for every route as scaffolded: branch on route.substringBefore('?')
 * to show others, and call screen?.closeScreen() to close this one.
 */
private class AppUi(val route: String = "", private val screen: KeliverScreenHost? = null) : TreehouseUi {
  @Composable
  override fun Show() {
    HomeScreen(HomePresenter())
  }

  override fun close() {
    screen?.close() // the host's handle for this screen, released with it
  }
}

private class AppPresenter(json: kotlinx.serialization.json.Json) : PortalPresenter {
  override val appLifecycle = StandardAppLifecycle(
    protocolWidgetSystemFactory = KeliverMaterialProtocolWidgetSystemFactory,
    json = json,
    widgetVersion = 1U,
  )
  override fun launch(): ZiplineTreehouseUi = AppUi().asZiplineTreehouseUi(appLifecycle)
  override fun launchRoute(route: String, screen: KeliverScreenHost): ZiplineTreehouseUi =
    AppUi(route, screen).asZiplineTreehouseUi(appLifecycle)
}

fun main() {
  val zipline = Zipline.get()
  // If your presenter needs HTTP, the host binds a HostHttpProvider under
  // "HostHttp": zipline.take<HostHttpProvider>("HostHttp").
  zipline.bind<PortalPresenter>("PortalPresenter", AppPresenter(zipline.json))
}
