## Images

The guest's images load through a loader of this host's own. It shares nothing
with your app's Coil loader: none of your interceptors, headers or cookies go
with a request, and Coil's singleton stays as your app set it. An image that
brings more than 20 MiB, or whose header names more than 50 million pixels, is
not loaded: the guest's screen gets an ordinary image error, and the log says so
once. Its memory cache is 10% of the memory Coil counts with (Coil's own default
is 15%), and it keeps at most 64 MiB on disk, in a directory of its own.

SVG needs Coil's `coil-svg` in this framework's build; Coil finds it by itself.

**To share your app's loader instead** (an app that uses Coil from this same
framework, Compose Multiplatform), set this before the first screen:

```swift
Keliver.shared.shareAppImageLoader = true
```

The guest's images then go through your `SingletonImageLoader`, with its cache.
Keliver's two limits do not hold there, and neither do the image origins
(`imageOrigins`, which follow `requestPolicy`): a guest can load an image from
any address your loader reaches. With the host's own loader, name your image
services beside the request policy instead, before the first screen:
`Keliver.shared.imageOrigins = ImageOrigins.Also(origins: ["https://images.example.com"])`.

When you share it, your loader must be able to:

- **fetch `https://` addresses.** Coil finds the fetcher that comes with this
  host (`coil-network-ktor3`) by itself. A loader built with
  `serviceLoaderEnabled(false)` must add a network fetcher of its own;
- **decode what your screens show**;
- **send your login headers to your own servers only.** It also asks the
  servers of the guest's images, so an interceptor must look at the host first.
