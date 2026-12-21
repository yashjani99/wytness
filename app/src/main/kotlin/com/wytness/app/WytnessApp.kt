package com.wytness.app

import android.app.Application
import com.wytness.app.capture.KeyVault
import com.wytness.app.storage.Sync
import kotlin.concurrent.thread

class WytnessApp : Application() {
    override fun onCreate() { super.onCreate(); Sync.init(this); thread(name = "keys") { KeyVault.destroyLeftovers(this); KeyVault.prepare(this) } }
}
