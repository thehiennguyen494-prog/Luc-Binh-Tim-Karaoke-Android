package com.nhacsong.karaoke

import android.content.Context
import androidx.multidex.MultiDex
import androidx.multidex.MultiDexApplication

class KaraokeApp : MultiDexApplication() {
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        MultiDex.install(this)
    }
}
