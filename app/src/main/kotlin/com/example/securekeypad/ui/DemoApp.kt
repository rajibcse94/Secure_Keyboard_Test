package com.example.securekeypad.ui

import android.app.Application
import io.github.rajibcse94.securekeyboard.KeyboardLock

class DemoApp : Application() {
    override fun onCreate() {
        super.onCreate()
        KeyboardLock.lock(this)
    }
}
