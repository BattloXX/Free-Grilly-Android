package org.battlo.freegrilly.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.annotation.DrawableRes
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import org.battlo.freegrilly.R

data class NavItem(
    val route: String,
    @DrawableRes val icon: Int,
    val labelRes: Int,
)

val navItems = listOf(
    NavItem("dashboard", R.drawable.ic_grill, R.string.nav_dashboard),
    NavItem("library", R.drawable.ic_book_2, R.string.nav_library),
    NavItem("history", R.drawable.ic_history, R.string.nav_history),
    NavItem("settings", R.drawable.ic_settings, R.string.nav_settings),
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
                                    val selected = currentRoute.substringBefore("?") == item.route
                                    TextButton(
                                        onClick = { onNavigate(item.route) },
                                        modifier = Modifier.heightIn(min = 48.dp).semantics { this.selected = selected },
                                        colors = ButtonDefaults.textButtonColors(
                                            contentColor = if (selected) MaterialTheme.colorScheme.onSurface
                                            else MaterialTheme.colorScheme.onSurfaceVariant,
                                        ),
                                    ) {
                                        Icon(painterResource(item.icon), contentDescription = null)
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
                                    selected = currentRoute.substringBefore("?") == item.route,
                                    onClick = { onNavigate(item.route) },
                                    icon = { Icon(painterResource(item.icon), contentDescription = null) },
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
                        selected = currentRoute.substringBefore("?") == item.route,
                        onClick = { onNavigate(item.route) },
                        icon = { Icon(painterResource(item.icon), contentDescription = null) },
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
