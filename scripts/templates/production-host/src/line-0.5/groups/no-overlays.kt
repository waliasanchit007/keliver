/*
 * The Material 3 overlays group, NOT shipped (the default; MS4-32, D4): no dependency and no renderers.
 * A bundle that needs the group is refused by the compose gate (`compose-missing`). Scaffold with
 * --overlays to ship it (groups/overlays.kt).
 */
package @@PACKAGE@@

/** The group's renderers, for the widget system (KeliverLine.kt): none. */
internal fun overlaysFactory(): Nothing? = null
