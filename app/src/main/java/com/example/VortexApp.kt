package com.example

import android.app.Application
import com.example.data.local.VortexRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class VortexApp : Application() {

    lateinit var repository: VortexRepository
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        repository = VortexRepository(this)
        appScope.launch {
            repository.ensureDefaultsInitialized()
        }
    }
}
