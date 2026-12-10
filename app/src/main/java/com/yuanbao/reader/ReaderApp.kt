package com.yuanbao.reader

import android.app.Application
import com.yuanbao.reader.source.SourceEngine
import com.yuanbao.reader.store.Store

class ReaderApp : Application() {
    lateinit var store: Store
        private set
    lateinit var engine: SourceEngine
        private set

    override fun onCreate() {
        super.onCreate()
        store = Store(this)
        engine = SourceEngine(store)
    }
}
