package com.xingheyuzhuan.shiguangschedule

import android.app.Application
import androidx.work.Configuration
import com.xingheyuzhuan.shiguangschedule.data.di.SharedModule
import org.koin.android.ext.koin.androidContext
import org.koin.android.ext.koin.androidLogger
import org.koin.androidx.workmanager.koin.workManagerFactory
import org.koin.core.annotation.ComponentScan
import org.koin.core.annotation.KoinApplication
import org.koin.core.annotation.Module
import org.koin.plugin.module.dsl.startKoin

@Module(includes = [
    SharedModule::class
])
@ComponentScan("com.xingheyuzhuan.shiguangschedule")
class AppModule

@KoinApplication(modules = [AppModule::class])
class ScheduleAppConfig

class MyApplication : Application(), Configuration.Provider {
    companion object { var portalProfileReady: Boolean = false; private set }

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().build()

    override fun onCreate() {
        super.onCreate()

        // guet.33: configure each portal's WebView storage BEFORE Koin or WebKit initialization.
        val process = if (android.os.Build.VERSION.SDK_INT >= 28) Application.getProcessName() else {
            val info = android.app.ActivityManager.RunningAppProcessInfo()
            android.app.ActivityManager.getMyMemoryState(info)
            info.processName.orEmpty()
        }
        val suffix = process.substringAfter(":guet_portal_", "")
        if (suffix.isNotEmpty()) {
            if (android.os.Build.VERSION.SDK_INT >= 28) {
                portalProfileReady = runCatching { android.webkit.WebView.setDataDirectorySuffix("guet_portal_$suffix") }.isSuccess
            }
            return
        }
        // guet.36: the electricity verifier runs in its own process so its school cookie jar
        // can never carry academic cookies; it needs no Koin graph.
        if (process.endsWith(":guet_electricity")) {
            if (android.os.Build.VERSION.SDK_INT >= 28) {
                runCatching { android.webkit.WebView.setDataDirectorySuffix("guet_electricity") }
            }
            return
        }
        // guet.42: courses runs in its own process so its TronClass/OIDC cookies stay isolated.
        if (process.endsWith(":guet_courses")) {
            if (android.os.Build.VERSION.SDK_INT >= 28) {
                runCatching { android.webkit.WebView.setDataDirectorySuffix("guet_courses") }
            }
            return
        }

        startKoin<ScheduleAppConfig> {
            if (BuildConfig.DEBUG) {
                androidLogger()
            }
            androidContext(this@MyApplication)
            workManagerFactory()
        }

        // GUET 专版：登记课表自动同步周期任务（无同步目标时为空转）
        com.xingheyuzhuan.shiguangschedule.data.guet.GuetSyncScheduler.schedule(this)
    }
}