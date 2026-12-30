package org.battlo.freegrilly.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import org.battlo.freegrilly.R
import androidx.compose.ui.unit.dp

/**
 * Slim custom header, matching the Dashboard's compact header instead of a full-height M3
 * [androidx.compose.material3.TopAppBar]. Two reasons this is noticeably shorter:
 *  - a TopAppBar is 64 dp tall; this Row is ~48 dp (the back button's touch target).
 *  - these screens live inside [AdaptiveScaffold], which already applies the status-bar inset
 *    to its content. A nested Scaffold + TopAppBar would add that inset a *second* time. A plain
 *    Row inherits the parent's padding and doesn't double it.
 */
@Composable
fun CompactHeader(
    title: String,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(
                start = if (onBack != null) 4.dp else 16.dp,
                end = 4.dp,
                top = 6.dp,
                bottom = 6.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            IconButton(onClick = onBack, modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.go_back))
            }
            Spacer(Modifier.width(4.dp))
        }
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.weight(1f),
        )
        actions()
    }
}
