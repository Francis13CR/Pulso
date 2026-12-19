package cr.pulso.app.ui

import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import cr.pulso.app.AppContainer
import cr.pulso.app.core.model.AppSettings
import cr.pulso.app.ui.active.ActiveRunScreen
import cr.pulso.app.ui.band.BandScreen
import cr.pulso.app.ui.common.PulsoTopBar
import cr.pulso.app.ui.common.SecondaryButton
import cr.pulso.app.ui.free.FreeRunSetupScreen
import cr.pulso.app.ui.home.HomeScreen
import cr.pulso.app.ui.onboarding.OnboardingScreen
import cr.pulso.app.ui.settings.SettingsScreen
import cr.pulso.app.ui.templates.TemplateEditorScreen
import cr.pulso.app.ui.templates.TemplatesScreen

/**
 * Navigation requests coming from outside the composable tree (Activity intents).
 * [OpenSummary] is handled here for the final notification's content intent.
 * [OpenFinishConfirm] opens ActiveRun and passes a pending confirmation request so
 * the screen shows its «Finalizar» dialog.
 */
sealed interface NavRequest {
    data class OpenSummary(val sessionId: String) : NavRequest
    data object OpenFinishConfirm : NavRequest
}

object PulsoRoutes {
    const val ONBOARDING = "onboarding"
    const val HOME = "home"
    const val FREE_SETUP = "free_setup"
    const val TEMPLATES = "templates"
    const val TEMPLATE_EDITOR = "template_editor?templateId={templateId}"
    const val ACTIVE_RUN = "active_run"
    const val SUMMARY = "summary/{sessionId}"
    const val HISTORY = "history"
    const val SESSION_DETAIL = "session_detail/{sessionId}"
    const val BAND = "band"
    const val SETTINGS = "settings"

    const val ARG_TEMPLATE_ID = "templateId"
    const val ARG_SESSION_ID = "sessionId"

    fun templateEditor(templateId: Long? = null): String =
        if (templateId == null) "template_editor" else "template_editor?templateId=$templateId"

    fun summary(sessionId: String): String = "summary/${Uri.encode(sessionId)}"

    fun sessionDetail(sessionId: String): String = "session_detail/${Uri.encode(sessionId)}"
}

@Composable
fun AppNav(
    container: AppContainer,
    appName: String,
    navRequest: NavRequest? = null,
    onNavRequestHandled: () -> Unit = {},
) {
    var startDestination by rememberSaveable { mutableStateOf<String?>(null) }
    var finishConfirmPending by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (startDestination == null) {
            val settings = runCatching { container.settingsRepository.current() }
                .getOrDefault(AppSettings())
            startDestination = if (settings.onboardingDone) {
                PulsoRoutes.HOME
            } else {
                PulsoRoutes.ONBOARDING
            }
        }
    }

    val start = startDestination
    if (start == null) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            CircularProgressIndicator()
        }
        return
    }

    val navController = rememberNavController()

    LaunchedEffect(navRequest, start) {
        when (val request = navRequest) {
            null -> Unit
            is NavRequest.OpenSummary -> {
                navController.navigate(PulsoRoutes.summary(request.sessionId)) {
                    launchSingleTop = true
                }
                onNavRequestHandled()
            }
            NavRequest.OpenFinishConfirm -> {
                finishConfirmPending = true
                if (navController.currentBackStackEntry?.destination?.route != PulsoRoutes.ACTIVE_RUN) {
                    navController.navigate(PulsoRoutes.ACTIVE_RUN) {
                        launchSingleTop = true
                    }
                }
                onNavRequestHandled()
            }
        }
    }

    NavHost(
        navController = navController,
        startDestination = start,
        modifier = Modifier.fillMaxSize(),
    ) {
        composable(PulsoRoutes.ONBOARDING) {
            OnboardingScreen(
                appName = appName,
                settingsRepository = container.settingsRepository,
                bandManager = container.bandManager,
                onOpenBand = { navController.navigate(PulsoRoutes.BAND) },
                onDone = {
                    navController.navigate(PulsoRoutes.HOME) {
                        popUpTo(PulsoRoutes.ONBOARDING) { inclusive = true }
                        launchSingleTop = true
                    }
                },
            )
        }
        composable(PulsoRoutes.HOME) {
            HomeScreen(
                appName = appName,
                settingsRepository = container.settingsRepository,
                sessionRepository = container.sessionRepository,
                bandManager = container.bandManager,
                onOpenBand = { navController.navigate(PulsoRoutes.BAND) },
                onOpenSettings = { navController.navigate(PulsoRoutes.SETTINGS) },
                onFreeRun = { navController.navigate(PulsoRoutes.FREE_SETUP) },
                onIntervals = { navController.navigate(PulsoRoutes.TEMPLATES) },
                onHistory = { navController.navigate(PulsoRoutes.HISTORY) },
                onOpenSession = { sessionId ->
                    navController.navigate(PulsoRoutes.sessionDetail(sessionId))
                },
                onResumeActive = {
                    navController.navigate(PulsoRoutes.ACTIVE_RUN) { launchSingleTop = true }
                },
            )
        }
        composable(PulsoRoutes.FREE_SETUP) {
            FreeRunSetupScreen(
                container = container,
                onBack = { navController.popBackStack() },
                onStarted = {
                    navController.navigate(PulsoRoutes.ACTIVE_RUN) {
                        popUpTo(PulsoRoutes.HOME) { inclusive = false }
                        launchSingleTop = true
                    }
                },
            )
        }
        composable(PulsoRoutes.TEMPLATES) {
            TemplatesScreen(
                container = container,
                onBack = { navController.popBackStack() },
                onNew = { navController.navigate(PulsoRoutes.templateEditor()) },
                onEdit = { templateId ->
                    navController.navigate(PulsoRoutes.templateEditor(templateId))
                },
                onStarted = {
                    navController.navigate(PulsoRoutes.ACTIVE_RUN) {
                        popUpTo(PulsoRoutes.HOME) { inclusive = false }
                        launchSingleTop = true
                    }
                },
            )
        }
        composable(
            route = PulsoRoutes.TEMPLATE_EDITOR,
            arguments = listOf(
                navArgument(PulsoRoutes.ARG_TEMPLATE_ID) {
                    type = NavType.LongType
                    defaultValue = -1L
                },
            ),
        ) { entry ->
            val templateId = entry.arguments?.getLong(PulsoRoutes.ARG_TEMPLATE_ID)
                ?.takeIf { it > 0L }
            TemplateEditorScreen(
                container = container,
                templateId = templateId,
                onBack = { navController.popBackStack() },
                onSaved = { navController.popBackStack() },
            )
        }
        composable(PulsoRoutes.ACTIVE_RUN) { entry ->
            // The finish-confirm request belongs to this visit of the ActiveRun
            // screen. If the user leaves before it is consumed (e.g. Back while the
            // binding/grace screen is showing), drop it so a later normal entry does
            // not auto-open the confirmation dialog.
            DisposableEffect(entry) {
                onDispose { finishConfirmPending = false }
            }
            ActiveRunScreen(
                container = container,
                finishConfirmRequested = finishConfirmPending,
                onFinishConfirmHandled = { finishConfirmPending = false },
                onFinished = { sessionId ->
                    finishConfirmPending = false
                    navController.navigate(PulsoRoutes.summary(sessionId)) {
                        popUpTo(PulsoRoutes.ACTIVE_RUN) { inclusive = true }
                        launchSingleTop = true
                    }
                },
                onBack = {
                    finishConfirmPending = false
                    if (!navController.popBackStack(PulsoRoutes.HOME, inclusive = false)) {
                        navController.navigate(PulsoRoutes.HOME) { launchSingleTop = true }
                    }
                },
            )
        }
        composable(
            route = PulsoRoutes.SUMMARY,
            arguments = listOf(
                navArgument(PulsoRoutes.ARG_SESSION_ID) { type = NavType.StringType },
            ),
        ) { entry ->
            val sessionId = entry.arguments?.getString(PulsoRoutes.ARG_SESSION_ID).orEmpty()
            SummaryScreen(
                sessionId = sessionId,
                onBack = { navController.popBackStack() },
            )
        }
        composable(PulsoRoutes.HISTORY) {
            HistoryScreen(onBack = { navController.popBackStack() })
        }
        composable(
            route = PulsoRoutes.SESSION_DETAIL,
            arguments = listOf(
                navArgument(PulsoRoutes.ARG_SESSION_ID) { type = NavType.StringType },
            ),
        ) { entry ->
            val sessionId = entry.arguments?.getString(PulsoRoutes.ARG_SESSION_ID).orEmpty()
            SessionDetailScreen(
                sessionId = sessionId,
                onBack = { navController.popBackStack() },
            )
        }
        composable(PulsoRoutes.BAND) {
            BandScreen(
                bandManager = container.bandManager,
                settingsRepository = container.settingsRepository,
                appScope = container.appScope,
                onBack = { navController.popBackStack() },
            )
        }
        composable(PulsoRoutes.SETTINGS) {
            SettingsScreen(
                appName = appName,
                container = container,
                onBack = { navController.popBackStack() },
                onOpenBand = { navController.navigate(PulsoRoutes.BAND) },
            )
        }
    }
}

// ---------- Placeholders for Task 14 ----------

@Composable
private fun PlaceholderScreen(
    title: String,
    onBack: () -> Unit,
    detail: String? = null,
) {
    Scaffold(
        topBar = { PulsoTopBar(title = title, onBack = onBack) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineSmall,
                )
                Text(
                    text = "Próximamente",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (!detail.isNullOrBlank()) {
                    Text(
                        text = detail,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                SecondaryButton(text = "Volver", onClick = onBack)
            }
        }
    }
}

@Composable
private fun SummaryScreen(sessionId: String, onBack: () -> Unit) {
    PlaceholderScreen(title = "Resumen", onBack = onBack, detail = sessionId.takeIf { it.isNotBlank() })
}

@Composable
private fun HistoryScreen(onBack: () -> Unit) {
    PlaceholderScreen(title = "Historial", onBack = onBack)
}

@Composable
private fun SessionDetailScreen(sessionId: String, onBack: () -> Unit) {
    PlaceholderScreen(title = "Detalle de sesión", onBack = onBack, detail = sessionId.takeIf { it.isNotBlank() })
}
