package com.offlinetitans.lifeline

import android.app.Application
import com.offlinetitans.lifeline.background.SyncWorker

class LifelineApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Graph.init(this)
        SyncWorker.schedule(this)
    }
}
