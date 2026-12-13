package com.healthplus.app.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.healthplus.app.ui.home.HomeScreen
import com.healthplus.app.ui.login.LoginScreen
import kotlinx.serialization.Serializable

@Serializable object LoginRoute
@Serializable object HomeRoute

@Composable
fun HealthPlusNavHost(vm: SessionViewModel = hiltViewModel()) {
    val loggedIn by vm.isLoggedIn.collectAsStateWithLifecycle()
    val loggedInNow = loggedIn ?: return // wait for the stored session before choosing a start screen
    val nav = rememberNavController()

    // Leave Home whenever the session ends (sign out or failed token refresh).
    LaunchedEffect(loggedInNow) {
        val target: Any = if (loggedInNow) HomeRoute else LoginRoute
        if (nav.currentDestination?.hasRoute(target::class) == true) return@LaunchedEffect
        nav.navigate(target) { popUpTo(nav.graph.id) { inclusive = true } }
    }

    NavHost(navController = nav, startDestination = if (loggedInNow) HomeRoute else LoginRoute) {
        composable<LoginRoute> { LoginScreen() }
        composable<HomeRoute> { HomeScreen() }
    }
}
