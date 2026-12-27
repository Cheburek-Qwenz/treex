package com.qwenz.treex

import android.app.Application
import com.qwenz.treex.ops.Hub

class TreexApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        Hub.app = this
    }
}
