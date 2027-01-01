// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.astridstarr.cartridges.di

import android.content.Context
import io.github.astridstarr.cartridges.data.backup.BackupFileStore
import io.github.astridstarr.cartridges.data.backup.BackupManager
import io.github.astridstarr.cartridges.data.backup.ContentResolverBackupFileStore
import io.github.astridstarr.cartridges.data.local.CartridgesDatabase
import io.github.astridstarr.cartridges.data.preferences.AppPreferences
import io.github.astridstarr.cartridges.data.remote.DirectIgdbClient
import io.github.astridstarr.cartridges.data.remote.InMemoryTwitchTokenCache
import io.github.astridstarr.cartridges.data.remote.MetadataOrchestrator
import io.github.astridstarr.cartridges.data.remote.ProtonDbClient
import io.github.astridstarr.cartridges.data.remote.ProxyIgdbClient
import io.github.astridstarr.cartridges.data.repository.LibraryRepository
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.Cache
import okhttp3.OkHttpClient

/**
 * Lightweight connection probes for the Settings screen. Implementations must
 * throw on any validation, authentication, HTTP, or network failure.
 */
interface ConnectionTester {
    suspend fun testCustomProxy(baseUrl: String)
    suspend fun testDirectIgdb(clientId: String, clientSecret: String)
}

/**
 * Manual dependency container for Cartridges.
 *
 * Holds app-wide singletons backed by a shared [OkHttpClient] connection pool,
 * Room database, DataStore preferences, and the IGDB metadata orchestrator.
 */
class AppContainer(context: Context) {
    private val appContext: Context = context.applicationContext

    val applicationScope: CoroutineScope by lazy {
        CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }

    val httpClient: OkHttpClient by lazy {
        val cacheDir = File(appContext.cacheDir, HTTP_CACHE_DIR)
        OkHttpClient.Builder()
            .cache(Cache(cacheDir, HTTP_CACHE_SIZE_BYTES))
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .writeTimeout(8, TimeUnit.SECONDS)
            .callTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    val database: CartridgesDatabase by lazy {
        CartridgesDatabase.getInstance(appContext)
    }

    val preferences: AppPreferences by lazy {
        AppPreferences(appContext)
    }

    val metadataOrchestrator: MetadataOrchestrator by lazy {
        val igdbHttp = httpClient.newBuilder().build()
        MetadataOrchestrator(
            preferences = preferences,
            defaultProxyClient = ProxyIgdbClient(httpClient = igdbHttp),
            directIgdbClientFactory = { clientId, clientSecret, tokenCache ->
                DirectIgdbClient(
                    clientId = clientId,
                    clientSecret = clientSecret,
                    tokenCache = tokenCache,
                    httpClient = igdbHttp
                )
            },
            customProxyClientFactory = { baseUrl ->
                ProxyIgdbClient(baseUrl = baseUrl, httpClient = igdbHttp)
            }
        )
    }

    val protonDbClient: ProtonDbClient by lazy {
        val protonHttp = httpClient.newBuilder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .writeTimeout(6, TimeUnit.SECONDS)
            .callTimeout(12, TimeUnit.SECONDS)
            .build()
        ProtonDbClient(httpClient = protonHttp)
    }

    val libraryRepository: LibraryRepository by lazy {
        LibraryRepository(
            gameDao = database.gameDao(),
            metadataOrchestrator = metadataOrchestrator,
            protonDbClient = protonDbClient
        )
    }

    val backupManager: BackupManager by lazy {
        BackupManager(repository = libraryRepository)
    }

    val backupFileStore: BackupFileStore by lazy {
        ContentResolverBackupFileStore(appContext.contentResolver)
    }

    val connectionTester: ConnectionTester by lazy {
        object : ConnectionTester {
            override suspend fun testCustomProxy(baseUrl: String) {
                ProxyIgdbClient(
                    baseUrl = baseUrl,
                    httpClient = httpClient.newBuilder().cache(null).build()
                ).checkHealth()
            }

            override suspend fun testDirectIgdb(clientId: String, clientSecret: String) {
                DirectIgdbClient(
                    clientId = clientId,
                    clientSecret = clientSecret,
                    tokenCache = InMemoryTwitchTokenCache(),
                    httpClient = httpClient.newBuilder().cache(null).build()
                ).getAccessToken(forceRefresh = true)
            }
        }
    }

    companion object {
        private const val HTTP_CACHE_DIR = "http_cache"
        private const val HTTP_CACHE_SIZE_BYTES = 10L * 1024L * 1024L
    }
}
