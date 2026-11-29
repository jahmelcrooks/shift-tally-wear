package com.shifttally.wear

import android.app.Application
import com.shifttally.wear.data.Store

class ShiftTallyApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        Store.init(this)
        SyncWorker.schedule(this)
        ShiftNotification.refresh(this)
    }
}
