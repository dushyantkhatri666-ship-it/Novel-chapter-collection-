package com.autonovel.collector

import android.app.Application
import com.autonovel.collector.data.NovelDatabase

class AutoNovelApp : Application() {
    val database: NovelDatabase by lazy {
        NovelDatabase.getInstance(this)
    }
}
