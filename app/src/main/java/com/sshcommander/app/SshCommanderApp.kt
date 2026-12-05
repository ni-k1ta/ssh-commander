package com.sshcommander.app

import android.app.Application
import android.content.res.Configuration
import com.sshcommander.app.data.AppSettings
import com.sshcommander.app.data.KnownHosts

class SshCommanderApp : Application() {
    override fun onCreate() {
        super.onCreate()
        L.apply(AppSettings.language(this))
        KnownHosts.init(this)
    }

    // "As in the system" follows a system language change without a restart
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        L.apply(AppSettings.language(this))
    }
}
