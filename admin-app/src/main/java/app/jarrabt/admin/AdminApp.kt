package app.jarrabt.admin

import android.app.Application
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class AdminApp : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashReport.init(this)
        AppCheckInstaller.install()
        // T19: remove old image copies left in the cache.
        Thread { app.jarrabt.data.ImageUtils.sweepCache(this) }.start()
    }
}
