package com.example

import android.app.Application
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CardGiftcard
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.Http
import androidx.compose.material.icons.rounded.VerifiedUser
import com.example.network.autorefer.AutoReferStatus
import com.example.ui.autorefer.AutoReferScreen
import com.example.ui.autorefer.AutoReferViewModel
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
import com.example.ui.screens.WebAuthDialog
import com.example.ui.tempmail.TempMailScreen
import com.example.ui.tempmail.TempMailViewModel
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MuseAuthApp(viewModel: AuthViewModel = viewModel()) {
  val context = LocalContext.current
  val workspaceViewModel: MuseWorkspaceViewModel =
    viewModel(factory = remember(viewModel) { MuseWorkspaceViewModel.Factory(viewModel.authRepository) })
  val tempMailViewModel: TempMailViewModel =
    viewModel(
      factory =
        remember(viewModel, context) {
          TempMailViewModel.Factory(
            application = context.applicationContext as Application,
            inspectorStore = viewModel.authRepository.inspectorStore,
          )
        }
    )
  val autoReferViewModel: AutoReferViewModel =
    viewModel(
      factory =
        remember(viewModel, context) {
          AutoReferViewModel.Factory(
            application = context.applicationContext as Application,
            inspectorStore = viewModel.authRepository.inspectorStore,
          )
        }
    )

  val imageLoader =
    remember(workspaceViewModel, context) {
      workspaceViewModel.getImageLoader(context.applicationContext)
    }
  LaunchedEffect(imageLoader) {
    coil.Coil.setImageLoader(imageLoader)
  }

  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  val workspaceState by workspaceViewModel.uiState.collectAsStateWithLifecycle()
  val tempMailState by tempMailViewModel.uiState.collectAsStateWithLifecycle()
  val autoReferState by autoReferViewModel.uiState.collectAsStateWithLifecycle()
  val cookies by viewModel.cookies.collectAsStateWithLifecycle()
  val inspectorEntries by viewModel.inspectorEntries.collectAsStateWithLifecycle()

  LaunchedEffect(workspaceState.overview.inviteInfo?.code) {
    val code = workspaceState.overview.inviteInfo?.code
    if (!code.isNullOrBlank()) {
      autoReferViewModel.setMyInviteCode(code)
    }
  }

  val navController = rememberNavController()
  val pagerState = rememberPagerState(initialPage = 0, pageCount = { 4 })
  val coroutineScope = rememberCoroutineScope()
  var expandedSideTab by rememberSaveable { mutableIntStateOf(0) } // 0: Inspector, 1: Temp Mail, 2: Auto Refer

  val errorCount = remember(inspectorEntries) { inspectorEntries.count { it.isError } }
  val isSignedInWorkspace = uiState.activeStage == AuthStage.DASHBOARD

  LaunchedEffect(workspaceViewModel, viewModel) {
    workspaceViewModel.sessionExpiredEvents.collect { reason ->
      workspaceViewModel.resetAndDisconnect()
      viewModel.onSessionExpired(reason)
    }
  }

  LaunchedEffect(uiState.activeStage) {
    if (uiState.activeStage == AuthStage.DASHBOARD) {
      navController.navigate(RouteDashboard) {
        popUpTo(navController.graph.id) { inclusive = true }
        launchSingleTop = true
      }
    }
  }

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

    if (!isExpanded && pagerState.currentPage != 0) {
      BackHandler {
        coroutineScope.launch { pagerState.animateScrollToPage(0) }
      }
    }

    Scaffold(
      modifier = Modifier.fillMaxSize(),
      contentWindowInsets = WindowInsets.safeDrawing,
      containerColor = MaterialTheme.colorScheme.background,
      bottomBar = {
        if (!isExpanded && (!isSignedInWorkspace || pagerState.currentPage != 0)) {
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
                    if (tempMailState.unreadCount > 0) {
                      Badge(containerColor = MaterialTheme.colorScheme.primary) {
                        Text("${tempMailState.unreadCount}")
                      }
                    }
                  }
                ) {
                  Icon(
                    imageVector = Icons.Rounded.Email,
                    contentDescription = stringResource(R.string.nav_temp_mail),
                  )
                }
              },
              label = { Text(stringResource(R.string.nav_temp_mail)) },
              modifier = Modifier.testTag("tab_temp_mail"),
            )
            NavigationBarItem(
              selected = pagerState.currentPage == 2,
              onClick = { coroutineScope.launch { pagerState.animateScrollToPage(2) } },
              icon = {
                BadgedBox(
                  badge = {
                    if (autoReferState.isRunning) {
                      Badge(containerColor = MaterialTheme.colorScheme.primary) {
                        Text("•")
                      }
                    } else if (autoReferState.completedCount > 0) {
                      Badge(containerColor = MaterialTheme.colorScheme.tertiary) {
                        Text("${autoReferState.completedCount}")
                      }
                    }
                  }
                ) {
                  Icon(
                    imageVector = Icons.Rounded.CardGiftcard,
                    contentDescription = stringResource(R.string.nav_auto_refer),
                  )
                }
              },
              label = { Text(stringResource(R.string.nav_auto_refer)) },
              modifier = Modifier.testTag("tab_auto_refer"),
            )
            NavigationBarItem(
              selected = pagerState.currentPage == 3,
              onClick = { coroutineScope.launch { pagerState.animateScrollToPage(3) } },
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
            coroutineScope.launch { pagerState.animateScrollToPage(3) }
          } else {
            expandedSideTab = 0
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
                onOpenWebAuth = viewModel::openWebAuthDialog,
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
                onOpenWebAuth = viewModel::openWebAuthDialog,
              )
            }
            composable<RouteDashboard> {
              MuseWorkspaceShell(
                authState = uiState,
                workspaceState = workspaceState,
                tempMailState = tempMailState,
                autoReferState = autoReferState,
                autoReferViewModel = autoReferViewModel,
                cookies = cookies,
                showInspectorShortcut = !isExpanded,
                workspaceViewModel = workspaceViewModel,
                tempMailViewModel = tempMailViewModel,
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
            Column(modifier = Modifier.weight(0.95f).fillMaxHeight()) {
              PrimaryTabRow(
                selectedTabIndex = expandedSideTab,
                modifier = Modifier.fillMaxWidth(),
              ) {
                Tab(
                  selected = expandedSideTab == 0,
                  onClick = { expandedSideTab = 0 },
                  text = { Text(stringResource(R.string.nav_inspector)) },
                )
                Tab(
                  selected = expandedSideTab == 1,
                  onClick = { expandedSideTab = 1 },
                  text = { Text(stringResource(R.string.nav_temp_mail)) },
                )
                Tab(
                  selected = expandedSideTab == 2,
                  onClick = { expandedSideTab = 2 },
                  text = { Text(stringResource(R.string.nav_auto_refer)) },
                )
              }
              Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when (expandedSideTab) {
                  0 -> {
                    LiveApiInspectorPane(
                      entries = inspectorEntries,
                      onClearLogs = viewModel::clearInspectorLogs,
                    )
                  }
                  1 -> {
                    TempMailScreen(
                      uiState = tempMailState,
                      isCurrentDestination = isExpanded && expandedSideTab == 1,
                      onSetScreenActive = tempMailViewModel::setScreenActive,
                      onToggleAutoPolling = tempMailViewModel::setAutoPollingEnabled,
                      onRefreshNow = tempMailViewModel::refreshActiveInbox,
                      onOpenCreateModal = tempMailViewModel::openCreateModal,
                      onCloseCreateModal = tempMailViewModel::closeCreateModal,
                      onCreateRandom = tempMailViewModel::createRandomEmail,
                      onCreateDomain = tempMailViewModel::createDomainEmail,
                      onCreatePopular = tempMailViewModel::createPopularGmailEmail,
                      onRefreshDomains = tempMailViewModel::loadDomains,
                      onOpenSwitchModal = tempMailViewModel::openSwitchModal,
                      onCloseSwitchModal = tempMailViewModel::closeSwitchModal,
                      onSetSwitchFilter = tempMailViewModel::setSwitchFilter,
                      onSwitchAccount = tempMailViewModel::switchAccount,
                      onDeleteAccount = tempMailViewModel::deleteAccount,
                      onOpenMessage = tempMailViewModel::openMessage,
                      onCloseMessage = tempMailViewModel::closeMessageDetail,
                      onDismissError = tempMailViewModel::clearError,
                      onClearSnack = tempMailViewModel::clearSnackMessage,
                    )
                  }
                  else -> {
                    AutoReferScreen(
                      uiState = autoReferState,
                      onReferralCodeChange = autoReferViewModel::onReferralCodeChanged,
                      onTargetCountChange = autoReferViewModel::onTargetCountChanged,
                      onSelectPresetCount = autoReferViewModel::onSelectPresetCount,
                      onSelectMailMode = autoReferViewModel::onSelectMailMode,
                      onUseMyInviteCode = autoReferViewModel::useMyInviteCode,
                      onStartAutoRefer = autoReferViewModel::startAutoRefer,
                      onStopAutoRefer = autoReferViewModel::stopAutoRefer,
                      onClearLogs = autoReferViewModel::clearLogs,
                      onDismissError = autoReferViewModel::dismissError,
                    )
                  }
                }
              }
            }
          }
        } else {
          HorizontalPager(
            state = pagerState,
            beyondViewportPageCount = 1,
            userScrollEnabled = !isSignedInWorkspace || pagerState.currentPage != 0,
            modifier = Modifier.fillMaxSize(),
          ) { page ->
            when (page) {
              0 -> primaryAuthContent()
              1 -> {
                TempMailScreen(
                  uiState = tempMailState,
                  isCurrentDestination = !isExpanded && pagerState.currentPage == 1,
                  onSetScreenActive = tempMailViewModel::setScreenActive,
                  onToggleAutoPolling = tempMailViewModel::setAutoPollingEnabled,
                  onRefreshNow = tempMailViewModel::refreshActiveInbox,
                  onOpenCreateModal = tempMailViewModel::openCreateModal,
                  onCloseCreateModal = tempMailViewModel::closeCreateModal,
                  onCreateRandom = tempMailViewModel::createRandomEmail,
                  onCreateDomain = tempMailViewModel::createDomainEmail,
                  onCreatePopular = tempMailViewModel::createPopularGmailEmail,
                  onRefreshDomains = tempMailViewModel::loadDomains,
                  onOpenSwitchModal = tempMailViewModel::openSwitchModal,
                  onCloseSwitchModal = tempMailViewModel::closeSwitchModal,
                  onSetSwitchFilter = tempMailViewModel::setSwitchFilter,
                  onSwitchAccount = tempMailViewModel::switchAccount,
                  onDeleteAccount = tempMailViewModel::deleteAccount,
                  onOpenMessage = tempMailViewModel::openMessage,
                  onCloseMessage = tempMailViewModel::closeMessageDetail,
                  onDismissError = tempMailViewModel::clearError,
                  onClearSnack = tempMailViewModel::clearSnackMessage,
                )
              }
              2 -> {
                AutoReferScreen(
                  uiState = autoReferState,
                  onReferralCodeChange = autoReferViewModel::onReferralCodeChanged,
                  onTargetCountChange = autoReferViewModel::onTargetCountChanged,
                  onSelectPresetCount = autoReferViewModel::onSelectPresetCount,
                  onSelectMailMode = autoReferViewModel::onSelectMailMode,
                  onUseMyInviteCode = autoReferViewModel::useMyInviteCode,
                  onStartAutoRefer = autoReferViewModel::startAutoRefer,
                  onStopAutoRefer = autoReferViewModel::stopAutoRefer,
                  onClearLogs = autoReferViewModel::clearLogs,
                  onDismissError = autoReferViewModel::dismissError,
                )
              }
              else -> {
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

    if (uiState.showWebAuthDialog) {
      WebAuthDialog(
        cookies = cookies,
        activeEmail = uiState.email.ifBlank { tempMailState.activeEmail.orEmpty() },
        latestOtp = tempMailState.latestOtp,
        onDismiss = viewModel::closeWebAuthDialog,
        onSessionCaptured = viewModel::onWebViewSessionCaptured,
      )
    }
  }
  }
}
