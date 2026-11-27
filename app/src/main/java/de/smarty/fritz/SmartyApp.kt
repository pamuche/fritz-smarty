package de.smarty.fritz

import android.app.Application
import de.smarty.fritz.data.fritz.Credentials
import de.smarty.fritz.data.fritz.FritzClient
import de.smarty.fritz.data.VacationManager
import de.smarty.fritz.data.local.PlanStore
import de.smarty.fritz.data.local.SettingsStore

/** Manual DI container — small app, no Hilt needed. One client + vacation state per configured box. */
class SmartyApp : Application() {
    lateinit var settings: SettingsStore; private set
    private val clients = mutableMapOf<String, FritzClient>()
    private val vacations = mutableMapOf<String, VacationManager>()

    override fun onCreate() {
        super.onCreate()
        settings = SettingsStore(this)
    }

    @Synchronized
    fun fritz(boxId: String): FritzClient = clients.getOrPut(boxId) {
        FritzClient(credentials = { settings.box(boxId)?.credentials ?: Credentials("", "", "") })
    }

    @Synchronized
    fun vacation(boxId: String): VacationManager = vacations.getOrPut(boxId) {
        VacationManager(this, boxId, fritz(boxId), PlanStore(this, boxId))
    }
}
