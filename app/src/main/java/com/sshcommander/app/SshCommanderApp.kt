package com.sshcommander.app

import android.app.Application
import com.sshcommander.app.data.KnownHosts

class SshCommanderApp : Application() {
    override fun onCreate() {
        super.onCreate()
        KnownHosts.init(this)
    }
}
