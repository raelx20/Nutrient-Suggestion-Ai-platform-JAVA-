package com.vitaledge.mobile.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import com.vitaledge.mobile.di.appModule
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin

/**
 * MainActivity for the N3 vertical slice.
 *
 * Initializes Koin DI. The Compose UI root (VitalEdgeApp) is set as content
 * when the Compose toolchain is available in the build environment.
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        startKoin {
            androidContext(this@MainActivity)
            modules(appModule)
        }
        // setContent { VitalEdgeApp() } -- uncomment when Compose toolchain
        // is available in the build environment.
    }
}
