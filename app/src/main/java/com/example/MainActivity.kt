package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.domain.model.ThemeMode
import com.example.domain.repository.PreferencesRepository
import com.example.presentation.auth.AuthScreen
import com.example.presentation.auth.isGoogleSignInConfigured
import com.example.presentation.navigation.AnkiFusionNavHost
import com.example.ui.theme.AnkiFusionTheme
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.map
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var preferencesRepository: PreferencesRepository

    @Inject
    lateinit var firebaseAuth: FirebaseAuth

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val themeMode by preferencesRepository.observePreferences()
                .map { it.themeMode }
                .collectAsStateWithLifecycle(initialValue = ThemeMode.SYSTEM)

            AnkiFusionTheme(themeMode = themeMode) {
                AnkiFusionAppRoot(auth = firebaseAuth)
            }
        }
    }
}

@Composable
fun AnkiFusionAppRoot(
    auth: FirebaseAuth = Firebase.auth
) {
    val context = LocalContext.current
    val googleConfigured = remember(context) { isGoogleSignInConfigured(context) }
    var currentUser by remember { mutableStateOf(auth.currentUser) }
    var offlineLocalMode by rememberSaveable { mutableStateOf(false) }

    DisposableEffect(auth) {
        val listener = FirebaseAuth.AuthStateListener { firebaseAuth ->
            currentUser = firebaseAuth.currentUser
        }
        auth.addAuthStateListener(listener)
        onDispose { auth.removeAuthStateListener(listener) }
    }

    val user = currentUser
    when {
        user != null -> {
            key(user.uid) {
                AnkiFusionNavHost(
                    onSignedOut = { currentUser = null }
                )
            }
        }
        !googleConfigured && offlineLocalMode -> {
            key("offline_local") {
                AnkiFusionNavHost(
                    onSignedOut = { offlineLocalMode = false }
                )
            }
        }
        else -> {
            AuthScreen(
                onAuthSuccess = { currentUser = auth.currentUser },
                onContinueOffline = if (!googleConfigured) {
                    { offlineLocalMode = true }
                } else null
            )
        }
    }
}
