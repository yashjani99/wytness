package com.wytness.app

import android.app.Application
import com.wytness.app.capture.KeyVault
import kotlin.concurrent.thread

class WytnessApp : Application() {
    override fun onCreate() { super.onCreate(); thread(name = "keys") { KeyVault.prepare(this) } }
}
