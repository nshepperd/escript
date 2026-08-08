package com.nshepperd.escript.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nshepperd.escript.ui.theme.EScriptTheme
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : ComponentActivity() {
    /** Text shared into the app via ACTION_SEND, consumed by the UI. */
    private val sharedText = MutableStateFlow<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIntent(intent)
        setContent {
            EScriptTheme {
                EScriptApp(sharedText)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND) {
            sharedText.value = intent.getStringExtra(Intent.EXTRA_TEXT)
        }
    }
}

private sealed interface Screen {
    data object Home : Screen
    data class Detail(val token: String) : Screen
    data object Import : Screen
}

@Composable
private fun EScriptApp(
    sharedTextFlow: MutableStateFlow<String?>,
    vm: ScriptsViewModel = viewModel(),
) {
    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(Unit) {
        vm.messages.collect { snackbarHostState.showSnackbar(it) }
    }

    val shared by sharedTextFlow.collectAsState()
    LaunchedEffect(shared) {
        shared?.let {
            vm.importText(it, source = "share")
            sharedTextFlow.value = null
        }
    }

    var screen by remember { mutableStateOf<Screen>(Screen.Home) }

    when (val s = screen) {
        Screen.Home -> ListScreen(
            vm = vm,
            snackbarHostState = snackbarHostState,
            onOpenScript = { screen = Screen.Detail(it) },
            onOpenImport = { screen = Screen.Import },
        )

        is Screen.Detail -> {
            BackHandler { screen = Screen.Home }
            DetailScreen(
                vm = vm,
                snackbarHostState = snackbarHostState,
                token = s.token,
                onBack = { screen = Screen.Home },
            )
        }

        Screen.Import -> {
            BackHandler { screen = Screen.Home }
            ImportScreen(
                vm = vm,
                snackbarHostState = snackbarHostState,
                onBack = { screen = Screen.Home },
            )
        }
    }
}
