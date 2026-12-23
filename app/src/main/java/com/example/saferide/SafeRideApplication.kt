package com.example.saferide

import android.app.Application
import com.example.saferide.domain.AppContainer

/**
 * Application class holding a single process-wide [AppContainer] instance
 * so repositories and use cases survive configuration changes.
 */
class SafeRideApplication : Application() {
    val container: AppContainer by lazy { AppContainer(applicationContext) }

    override fun onCreate() {
        super.onCreate()
        // Trigger Room interrupted-ride recovery and community intelligence observers once at startup.
        container.ridePersistenceCoordinator
        container.communityIntelligenceCoordinator
    }
}
