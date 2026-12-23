package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.data.ThemeMode
import com.example.ui.navigation.AppDestination
import com.example.ui.navigation.ROUTE_ANALYSIS_DETAIL
import com.example.ui.screens.AiAssistantScreen
import com.example.ui.screens.AnalysisDetailScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.ScanScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.WorkspaceScreen
import com.example.ui.state.MainViewModel
import com.example.ui.theme.W8GGScannerTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val viewModel: MainViewModel = viewModel()
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()

            val useDark = when (uiState.themeMode) {
                ThemeMode.DARK -> true
                ThemeMode.LIGHT -> false
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
            }

            W8GGScannerTheme(darkTheme = useDark) {
                W8GGScannerAppRoot(viewModel = viewModel, uiState = uiState)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun W8GGScannerAppRoot(
    viewModel: MainViewModel,
    uiState: com.example.ui.state.MainUiState
) {
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: AppDestination.DASHBOARD.route

    var comparePickerPending by remember { mutableStateOf(false) }

    val apkPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.importAndAnalyzeApkUri(uri, asComparison = comparePickerPending)
            if (!comparePickerPending) {
                navController.navigate(ROUTE_ANALYSIS_DETAIL) { launchSingleTop = true }
            }
        }
        comparePickerPending = false
    }

    val exportDocLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(uiState.pendingExportMimeType)
    ) { uri ->
        if (uri != null) viewModel.writePendingExportToUri(uri) else viewModel.clearPendingExport()
    }

    LaunchedEffect(uiState.pendingExportContent) {
        if (uiState.pendingExportContent != null) {
            exportDocLauncher.launch(uiState.pendingExportFileName)
        }
    }

    LaunchedEffect(uiState.statusMessage, uiState.errorMessage) {
        val msg = uiState.errorMessage ?: uiState.statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearMessages()
    }

    val launchPrimaryApkPicker: () -> Unit = {
        comparePickerPending = false
        apkPickerLauncher.launch(arrayOf("application/vnd.android.package-archive", "application/zip", "*/*"))
    }
    val launchCompareApkPicker: () -> Unit = {
        comparePickerPending = true
        apkPickerLauncher.launch(arrayOf("application/vnd.android.package-archive", "application/zip", "*/*"))
    }

    val showChrome = currentRoute != ROUTE_ANALYSIS_DETAIL

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isWide = maxWidth >= 600.dp

        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            topBar = {
                if (showChrome) {
                    TopAppBar(
                        title = {
                            Text(
                                text = stringResource(R.string.screen_title),
                                style = MaterialTheme.typography.titleLarge
                            )
                        },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = MaterialTheme.colorScheme.background,
                            titleContentColor = MaterialTheme.colorScheme.onBackground
                        )
                    )
                }
            },
            bottomBar = {
                if (showChrome && !isWide) {
                    NavigationBar(windowInsets = WindowInsets.navigationBars) {
                        AppDestination.entries.forEach { dest ->
                            val selected = currentRoute == dest.route
                            NavigationBarItem(
                                selected = selected,
                                onClick = {
                                    navController.navigate(dest.route) {
                                        popUpTo(AppDestination.DASHBOARD.route) { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = stringResource(dest.labelRes)
                                    )
                                },
                                label = { Text(stringResource(dest.labelRes), maxLines = 1) },
                                modifier = Modifier.testTag("nav_${dest.route}")
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                if (showChrome && isWide) {
                    NavigationRail {
                        AppDestination.entries.forEach { dest ->
                            val selected = currentRoute == dest.route
                            NavigationRailItem(
                                selected = selected,
                                onClick = {
                                    navController.navigate(dest.route) {
                                        popUpTo(AppDestination.DASHBOARD.route) { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = stringResource(dest.labelRes)
                                    )
                                },
                                label = { Text(stringResource(dest.labelRes), maxLines = 1) }
                            )
                        }
                    }
                }

                NavHost(
                    navController = navController,
                    startDestination = AppDestination.DASHBOARD.route,
                    modifier = Modifier.weight(1f).fillMaxSize()
                ) {
                    composable(AppDestination.DASHBOARD.route) {
                        DashboardScreen(
                            uiState = uiState,
                            onImportApkClick = launchPrimaryApkPicker,
                            onOpenScan = { navController.navigate(AppDestination.SCAN.route) { launchSingleTop = true } },
                            onOpenWorkspace = { navController.navigate(AppDestination.WORKSPACE.route) { launchSingleTop = true } },
                            onOpenSession = { id ->
                                viewModel.openSession(id) {
                                    navController.navigate(ROUTE_ANALYSIS_DETAIL) { launchSingleTop = true }
                                }
                            },
                            onCancelAnalysis = viewModel::cancelAnalysis
                        )
                    }

                    composable(AppDestination.SCAN.route) {
                        ScanScreen(
                            uiState = uiState,
                            onImportApkClick = launchPrimaryApkPicker,
                            onCompareApkClick = launchCompareApkPicker,
                            onOpenCurrentAnalysis = { navController.navigate(ROUTE_ANALYSIS_DETAIL) { launchSingleTop = true } },
                            onCancelAnalysis = viewModel::cancelAnalysis,
                            onSearchChange = viewModel::updateAppSearchQuery,
                            onRefreshApps = viewModel::refreshInstalledApps,
                            onLaunchApp = viewModel::launchInstalledApp,
                            onAnalyzeReadableApk = { app ->
                                viewModel.analyzeReadableInstalledApk(app)
                                navController.navigate(ROUTE_ANALYSIS_DETAIL) { launchSingleTop = true }
                            }
                        )
                    }

                    composable(AppDestination.WORKSPACE.route) {
                        WorkspaceScreen(
                            uiState = uiState,
                            onCreateProject = viewModel::createProject,
                            onSelectProject = viewModel::selectProject,
                            onRenameProject = viewModel::renameProject,
                            onUpdateNotes = viewModel::updateProjectNotes,
                            onDeleteProject = viewModel::deleteProject,
                            onOpenSession = { id ->
                                viewModel.openSession(id) {
                                    navController.navigate(ROUTE_ANALYSIS_DETAIL) { launchSingleTop = true }
                                }
                            }
                        )
                    }

                    composable(AppDestination.AI.route) {
                        AiAssistantScreen(
                            uiState = uiState,
                            onSendPrompt = viewModel::requestAiPrompt,
                            onConfirmSend = viewModel::confirmPendingAiSend,
                            onDismissConsent = viewModel::dismissPendingAiSend,
                            onCancelRequest = viewModel::cancelAiRequest,
                            onClearChat = viewModel::clearActiveProjectChat,
                            onOpenSettings = { navController.navigate(AppDestination.SETTINGS.route) { launchSingleTop = true } }
                        )
                    }

                    composable(AppDestination.SETTINGS.route) {
                        SettingsScreen(
                            uiState = uiState,
                            onSaveAiConfig = viewModel::saveAiConfig,
                            onClearApiKey = viewModel::clearAiApiKey,
                            onTestConnection = viewModel::testAiConnection,
                            onThemeChange = viewModel::setThemeMode,
                            onReducedMotionChange = viewModel::setReducedMotion,
                            onToggleOverlay = viewModel::toggleOverlay
                        )
                    }

                    composable(ROUTE_ANALYSIS_DETAIL) {
                        AnalysisDetailScreen(
                            uiState = uiState,
                            onBack = { navController.popBackStack() },
                            onExportJson = viewModel::prepareJsonExport,
                            onExportText = viewModel::prepareTextExport,
                            onCompareApkClick = launchCompareApkPicker,
                            onHexPageChange = viewModel::loadHexPage,
                            onHexSearch = viewModel::searchHex
                        )
                    }
                }
            }
        }
    }
}
