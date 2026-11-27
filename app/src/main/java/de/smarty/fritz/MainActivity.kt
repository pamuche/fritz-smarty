package de.smarty.fritz

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import de.smarty.fritz.ui.detail.DetailScreen
import de.smarty.fritz.ui.detail.DetailViewModel
import de.smarty.fritz.ui.overview.OverviewScreen
import de.smarty.fritz.ui.overview.OverviewViewModel
import de.smarty.fritz.ui.settings.SettingsScreen
import de.smarty.fritz.ui.theme.SmartyTheme
import de.smarty.fritz.ui.templates.TemplatesScreen
import de.smarty.fritz.ui.templates.TemplatesViewModel
import de.smarty.fritz.ui.templates.TemplateEditScreen
import de.smarty.fritz.ui.templates.TemplateEditViewModel
import de.smarty.fritz.ui.plan.ThermostatPlanScreen
import de.smarty.fritz.ui.plan.ThermostatPlanViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as SmartyApp
        setContent {
            SmartyTheme {
                val nav = rememberNavController()
                NavHost(nav, startDestination = if (app.settings.isConfigured) "overview" else "setup") {
                    composable("setup") {
                        SettingsScreen(app.settings, app.fritz, canGoBack = false) {
                            nav.navigate("overview") { popUpTo("setup") { inclusive = true } }
                        }
                    }
                    composable("settings") {
                        SettingsScreen(app.settings, app.fritz, canGoBack = true) { nav.popBackStack() }
                    }
                    composable("overview") {
                        val vm: OverviewViewModel = viewModel(factory = viewModelFactory {
                            initializer { OverviewViewModel(app.fritz, app.vacation) }
                        })
                        OverviewScreen(
                            vm,
                            onOpen = { nav.navigate("detail/${it.ain}/${Uri.encode(it.name)}") },
                            onSettings = { nav.navigate("settings") },
                            onTemplates = { nav.navigate("templates") },
                        )
                    }
                    composable("templates") {
                        val vm: TemplatesViewModel = viewModel(factory = viewModelFactory {
                            initializer { TemplatesViewModel(app.fritz) }
                        })
                        val msg = it.savedStateHandle.get<String>("msg")
                        TemplatesScreen(vm, msg, onBack = { nav.popBackStack() },
                            onEdit = { t -> nav.navigate("template/${t?.id ?: "new"}") })
                    }
                    composable("template/{id}") { entry ->
                        val id = entry.arguments?.getString("id")?.takeIf { it != "new" }
                        val vm: TemplateEditViewModel = viewModel(factory = viewModelFactory {
                            initializer { TemplateEditViewModel(app.fritz, id) }
                        })
                        TemplateEditScreen(vm) { msg ->
                            nav.previousBackStackEntry?.savedStateHandle?.set("msg", msg)
                            nav.popBackStack()
                        }
                    }
                    composable("plan/{ain}") { entry ->
                        val ain = entry.arguments?.getString("ain").orEmpty()
                        val vm: ThermostatPlanViewModel = viewModel(factory = viewModelFactory {
                            initializer { ThermostatPlanViewModel(app.fritz, app.vacation, ain) }
                        })
                        ThermostatPlanScreen(vm) { nav.popBackStack() }
                    }
                    composable("detail/{ain}/{name}") { entry ->
                        val ain = entry.arguments?.getString("ain").orEmpty()
                        val vm: DetailViewModel = viewModel(factory = viewModelFactory {
                            initializer { DetailViewModel(app.fritz, app.vacation, ain) }
                        })
                        DetailScreen(vm, entry.arguments?.getString("name").orEmpty(),
                            onBack = { nav.popBackStack() }, onEditPlan = { nav.navigate("plan/$ain") })
                    }
                }
            }
        }
    }
}
