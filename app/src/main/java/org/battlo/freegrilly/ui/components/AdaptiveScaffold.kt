package org.battlo.freegrilly.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import org.battlo.freegrilly.R

data class NavItem(
    val route: String,
    val icon: ImageVector,
    val labelRes: Int,
)

val navItems = listOf(
    NavItem("dashboard", Icons.Default.Thermostat, R.string.nav_dashboard),
    NavItem("library", Icons.Default.MenuBook, R.string.nav_library),
    NavItem("history", Icons.Default.History, R.string.nav_history),
    NavItem("settings", Icons.Default.Settings, R.string.nav_settings),
)

@Composable
fun AdaptiveScaffold(
    isCompact: Boolean,
    showNavigation: Boolean,
    currentRoute: String,
    onNavigate: (String) -> Unit,
    snackbarHost: @Composable () -> Unit,
    content: @Composable () -> Unit,
) {
    if (isCompact || LocalDensity.current.fontScale >= 1.5f) {
        Scaffold(
            snackbarHost = snackbarHost,
            bottomBar = {
                if (showNavigation) {
                    if (LocalDensity.current.fontScale >= 1.5f) {
                        Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                            Row(
                                Modifier.fillMaxWidth().navigationBarsPadding()
                                    .horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
                            ) {
                                navItems.forEach { item ->
                                    val selected = currentRoute == item.route
                                    TextButton(
                                        onClick = { onNavigate(item.route) },
                                        modifier = Modifier.heightIn(min = 48.dp).semantics { this.selected = selected },
                                        colors = ButtonDefaults.textButtonColors(
                                            contentColor = if (selected) MaterialTheme.colorScheme.onSurface
                                            else MaterialTheme.colorScheme.onSurfaceVariant,
                                        ),
                                    ) {
                                        Icon(item.icon, contentDescription = null)
                                        Spacer(Modifier.width(6.dp))
                                        Text(stringResource(item.labelRes))
                                    }
                                }
                            }
                        }
                    } else {
                        NavigationBar {
                            navItems.forEach { item ->
                                NavigationBarItem(
                                    selected = currentRoute == item.route,
                                    onClick = { onNavigate(item.route) },
                                    icon = { Icon(item.icon, contentDescription = null) },
                                    label = { Text(stringResource(item.labelRes)) },
                                )
                            }
                        }
                    }
                }
            },
        ) { padding ->
            Box(if (showNavigation) Modifier.padding(padding) else Modifier) { content() }
        }
    } else {
        Row(if (showNavigation) Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding() else Modifier.fillMaxSize()) {
            if (showNavigation) NavigationRail {
                Spacer(Modifier.height(16.dp))
                navItems.forEach { item ->
                    NavigationRailItem(
                        selected = currentRoute == item.route,
                        onClick = { onNavigate(item.route) },
                        icon = { Icon(item.icon, contentDescription = null) },
                        label = { Text(stringResource(item.labelRes)) },
                    )
                }
            }
            Box(Modifier.weight(1f).fillMaxHeight()) {
                content()
                Box(Modifier.align(Alignment.BottomCenter).navigationBarsPadding()) { snackbarHost() }
            }
        }
    }
}
