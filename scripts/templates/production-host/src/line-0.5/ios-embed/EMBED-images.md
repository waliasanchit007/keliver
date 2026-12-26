## Images

The guest's images load through Coil's singleton image loader. This host never
replaces it: in an app that uses Coil from the same framework (Compose
Multiplatform), yours stays, with its cache and its headers, and Keliver's
images go through it too. Without one, Coil's default loader is used, and
nothing is to be done.

Your own loader must be able to:

- **fetch `https://` addresses.** Coil finds the fetcher that comes with this
  host (`coil-network-ktor3`) by itself. A loader built with
  `serviceLoaderEnabled(false)` must add a network fetcher of its own;
- **decode what your screens show.** SVG, for one, needs Coil's `coil-svg`;
- **send your login headers to your own servers only.** It now also asks the
  servers of the guest's images, so an interceptor must look at the host first.
