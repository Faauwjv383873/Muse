package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Http
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.ui.AuthNavEvent
import com.example.ui.AuthStage
import com.example.ui.AuthViewModel
import com.example.ui.components.LiveApiInspectorPane
import com.example.ui.components.MuseAuthHeader
import com.example.ui.screens.AccountSelectionScreen
import com.example.ui.screens.EmailScreen
import com.example.ui.screens.OtpScreen
import com.example.ui.screens.RegisterCompletionScreen
import com.example.ui.theme.MuseAuthTheme
import com.example.ui.workspace.MuseWorkspaceShell
import com.example.ui.workspace.MuseWorkspaceViewModel
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

@Serializable data object RouteEmail

@Serializable data class RouteOtp(val email: String)

@Serializable data object RouteAccountSelection

@Serializable data object RouteRegisterCompletion

@Serializable data object RouteDashboard

class MainActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()

    setContent {
      MuseAuthApp()
    }
  }
}

@Composable
fun MuseAuthApp(viewModel: AuthViewModel = viewModel()) {
  val context = LocalContext.current
  val workspaceViewModel: MuseWorkspaceViewModel =
    viewModel(factory = remember(viewModel) { MuseWorkspaceViewModel.Factory(viewModel.authRepository) })

  val imageLoader =
    remember(workspaceViewModel, context) {
      workspaceViewModel.getImageLoader(context.applicationContext)
    }
  LaunchedEffect(imageLoader) {
    coil.Coil.setImageLoader(imageLoader)
  }

  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  val workspaceState by workspaceViewModel.uiState.collectAsStateWithLifecycle()
  val cookies by viewModel.cookies.collectAsStateWithLifecycle()
  val inspectorEntries by viewModel.inspectorEntries.collectAsStateWithLifecycle()

  val navController = rememberNavController()
  val pagerState = rememberPagerState(initialPage = 0, pageCount = { 2 })
  val coroutineScope = rememberCoroutineScope()

  val errorCount = remember(inspectorEntries) { inspectorEntries.count { it.isError } }
  val isSignedInWorkspace = uiState.activeStage == AuthStage.DASHBOARD

  LaunchedEffect(Unit) {
    viewModel.navEvents.collect { event ->
      when (event) {
        AuthNavEvent.ToEmail -> {
          navController.navigate(RouteEmail) {
            popUpTo(navController.graph.id) { inclusive = true }
            launchSingleTop = true
          }
        }
        is AuthNavEvent.ToOtp -> {
          navController.navigate(RouteOtp(event.email)) {
            launchSingleTop = true
          }
        }
        AuthNavEvent.ToAccountSelection -> {
          navController.navigate(RouteAccountSelection) {
            launchSingleTop = true
          }
        }
        AuthNavEvent.ToRegisterCompletion -> {
          navController.navigate(RouteRegisterCompletion) {
            launchSingleTop = true
          }
        }
        AuthNavEvent.ToDashboard -> {
          navController.navigate(RouteDashboard) {
            popUpTo(navController.graph.id) { inclusive = true }
            launchSingleTop = true
          }
        }
      }
    }
  }

  val isDarkTheme =
    when (workspaceState.appearanceMode) {
      0 -> false
      1 -> true
      else -> isSystemInDarkTheme()
    }

  MuseAuthTheme(darkTheme = isDarkTheme) {
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
    val isExpanded = maxWidth >= 840.dp

    if (!isExpanded && pagerState.currentPage == 1) {
      BackHandler {
        coroutineScope.launch { pagerState.animateScrollToPage(0) }
      }
    }

    Scaffold(
      modifier = Modifier.fillMaxSize(),
      contentWindowInsets = WindowInsets.safeDrawing,
      containerColor = MaterialTheme.colorScheme.background,
      bottomBar = {
        if (!isExpanded && (!isSignedInWorkspace || pagerState.currentPage == 1)) {
          NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
            NavigationBarItem(
              selected = pagerState.currentPage == 0,
              onClick = { coroutineScope.launch { pagerState.animateScrollToPage(0) } },
              icon = {
                Icon(
                  imageVector = Icons.Rounded.VerifiedUser,
                  contentDescription = stringResource(R.string.nav_session),
                )
              },
              label = { Text(if (isSignedInWorkspace) "Muse" else stringResource(R.string.nav_session)) },
              modifier = Modifier.testTag("tab_session"),
            )
            NavigationBarItem(
              selected = pagerState.currentPage == 1,
              onClick = { coroutineScope.launch { pagerState.animateScrollToPage(1) } },
              icon = {
                BadgedBox(
                  badge = {
                    if (inspectorEntries.isNotEmpty()) {
                      Badge(
                        containerColor =
                          if (errorCount > 0) MaterialTheme.colorScheme.error
                          else MaterialTheme.colorScheme.primary
                      ) {
                        Text("${inspectorEntries.size}")
                      }
                    }
                  }
                ) {
                  Icon(
                    imageVector = Icons.Rounded.Http,
                    contentDescription = stringResource(R.string.nav_inspector),
                  )
                }
              },
              label = { Text(stringResource(R.string.nav_inspector)) },
              modifier = Modifier.testTag("tab_inspector"),
            )
          }
        }
      },
    ) { innerPadding ->
      Column(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
        val openInspector: () -> Unit = {
          if (!isExpanded) {
            coroutineScope.launch { pagerState.animateScrollToPage(1) }
          }
        }

        if (!isSignedInWorkspace) {
          MuseAuthHeader(
            activeStage = uiState.activeStage,
            initPhase = uiState.initPhase,
            requestCount = inspectorEntries.size,
            errorCount = errorCount,
            showInspectorShortcut = !isExpanded && pagerState.currentPage == 0,
            onOpenInspector = openInspector,
          )
        }

        val startDest: Any =
          if (uiState.activeStage == AuthStage.DASHBOARD) RouteDashboard else RouteEmail

        val primaryAuthContent: @Composable () -> Unit = {
          NavHost(
            navController = navController,
            startDestination = startDest,
            modifier = Modifier.fillMaxSize(),
          ) {
            composable<RouteEmail> {
              EmailScreen(
                uiState = uiState,
                cookies = cookies,
                onEmailChange = viewModel::onEmailChanged,
                onRegionSelected = viewModel::onRegionSelected,
                onReinitSession = viewModel::initializeSession,
                onSendOtp = viewModel::sendOtp,
                onDismissError = viewModel::clearError,
                onOpenInspector = openInspector,
              )
            }
            composable<RouteOtp> {
              OtpScreen(
                uiState = uiState,
                onOtpChange = viewModel::onOtpChanged,
                onRememberDeviceChange = viewModel::onRememberDeviceChanged,
                onVerifyOtp = viewModel::confirmOtpAndBootstrap,
                onResendOtp = viewModel::resendOtp,
                onChangeEmail = viewModel::returnToEmailStage,
                onDismissError = viewModel::clearError,
                onOpenInspector = openInspector,
              )
            }
            composable<RouteAccountSelection> {
              AccountSelectionScreen(
                uiState = uiState,
                onSelectAccount = viewModel::selectAccount,
                onBackToEmail = viewModel::returnToEmailStage,
                onDismissError = viewModel::clearError,
                onOpenInspector = openInspector,
              )
            }
            composable<RouteRegisterCompletion> {
              RegisterCompletionScreen(
                uiState = uiState,
                onFirstNameChange = viewModel::onFirstNameChanged,
                onLastNameChange = viewModel::onLastNameChanged,
                onDobChange = viewModel::onDateOfBirthChanged,
                onSubmit = viewModel::submitRegistrationCompletion,
                onBackToEmail = viewModel::returnToEmailStage,
                onDismissError = viewModel::clearError,
                onOpenInspector = openInspector,
              )
            }
            composable<RouteDashboard> {
              MuseWorkspaceShell(
                authState = uiState,
                workspaceState = workspaceState,
                cookies = cookies,
                showInspectorShortcut = !isExpanded,
                workspaceViewModel = workspaceViewModel,
                onRefreshPostLogin = viewModel::runPostLoginPipeline,
                onSignOut = viewModel::signOutAndReset,
                onOpenInspector = openInspector,
                onDismissAuthError = viewModel::clearError,
              )
            }
          }
        }

        if (isExpanded) {
          Row(modifier = Modifier.fillMaxSize()) {
            Box(modifier = Modifier.weight(1.05f).fillMaxHeight()) {
              primaryAuthContent()
            }
            VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Box(modifier = Modifier.weight(0.95f).fillMaxHeight()) {
              LiveApiInspectorPane(
                entries = inspectorEntries,
                onClearLogs = viewModel::clearInspectorLogs,
              )
            }
          }
        } else {
          HorizontalPager(
            state = pagerState,
            beyondViewportPageCount = 1,
            userScrollEnabled = !isSignedInWorkspace || pagerState.currentPage == 1,
            modifier = Modifier.fillMaxSize(),
          ) { page ->
            if (page == 0) {
              primaryAuthContent()
            } else {
              LiveApiInspectorPane(
                entries = inspectorEntries,
                onClearLogs = viewModel::clearInspectorLogs,
              )
            }
          }
        }
      }
    }
  }
  }
}
