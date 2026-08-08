package com.nshepperd.escript

import android.app.Application
import com.nshepperd.escript.data.AppDatabase
import com.nshepperd.escript.data.ScriptRepository
import com.nshepperd.escript.work.StatusCheckWorker

class App : Application() {
    val database: AppDatabase by lazy { AppDatabase.get(this) }
    val repository: ScriptRepository by lazy { ScriptRepository(database.scriptDao()) }

    override fun onCreate() {
        super.onCreate()
        StatusCheckWorker.schedule(this)
    }
}
