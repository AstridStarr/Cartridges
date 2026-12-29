// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.astridstarr.cartridges

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import io.github.astridstarr.cartridges.di.AppContainer

/**
 * Application entry point that owns the single [AppContainer] instance used
 * for manual dependency injection across the app and wires Coil 3 to share
 * the same [okhttp3.OkHttpClient] connection pool without double-caching image
 * bytes in OkHttp's JSON HTTP disk cache.
 */
class CartridgesApplication : Application(), SingletonImageLoader.Factory {
    val container: AppContainer by lazy { AppContainer(this) }

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .crossfade(true)
            .components {
                add(
                    OkHttpNetworkFetcherFactory(
                        callFactory = {
                            container.httpClient.newBuilder()
                                .cache(null)
                                .build()
                        }
                    )
                )
            }
            .build()
}
