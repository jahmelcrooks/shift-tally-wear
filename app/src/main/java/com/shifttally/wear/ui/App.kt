package com.shifttally.wear.ui

import androidx.compose.runtime.Composable
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.navigation.SwipeDismissableNavHost
import androidx.wear.compose.navigation.composable
import androidx.wear.compose.navigation.rememberSwipeDismissableNavController

/** Swipe right to go back on every screen. */
@Composable
fun ShiftTallyApp() {
    MaterialTheme {
        val nav = rememberSwipeDismissableNavController()
        SwipeDismissableNavHost(navController = nav, startDestination = "home") {
            composable("home") { HomeScreen(nav) }
            composable("jobs") { JobsScreen(nav) }
            composable("job/{id}") { entry ->
                JobEditScreen(nav, entry.arguments?.getString("id") ?: "new")
            }
            composable("week/{key}") { entry ->
                WeekScreen(nav, entry.arguments?.getString("key") ?: "")
            }
            composable("shift/{id}") { entry ->
                ShiftEditScreen(nav, entry.arguments?.getString("id") ?: "")
            }
            composable("history") { HistoryScreen(nav) }
            composable("sync") { SyncScreen() }
        }
    }
}
