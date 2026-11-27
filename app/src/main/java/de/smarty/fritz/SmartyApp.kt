package de.smarty.fritz

import android.app.Application
import de.smarty.fritz.data.fritz.FritzClient
import de.smarty.fritz.data.VacationManager
import de.smarty.fritz.data.local.PlanStore
import de.smarty.fritz.data.local.SettingsStore

/** Manual DI container — small app, no Hilt needed. */
class SmartyApp : Application() {
    lateinit var settings: SettingsStore; private set
    lateinit var fritz: FritzClient; private set
    lateinit var plans: PlanStore; private set
    lateinit var vacation: VacationManager; private set

    override fun onCreate() {
        super.onCreate()
        settings = SettingsStore(this)
        fritz = FritzClient(credentials = { settings.credentials.value })
        plans = PlanStore(this)
        vacation = VacationManager(this, fritz, plans)
    }
}
