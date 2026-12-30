package org.battlo.freegrilly.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import org.battlo.freegrilly.R
import org.battlo.freegrilly.ui.theme.GrillyDimens

/** [GrillyDimens.iconSm] at the normal font size, grows with the text next to it. */
@Composable
private fun textIconSize() = GrillyDimens.iconSm * LocalDensity.current.fontScale.coerceIn(1f, 2f)

/** Leading icon of a button, with the gap to its text. The text names the action, so the icon stays silent. */
@Composable
fun ButtonIcon(@DrawableRes icon: Int) {
    Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(textIconSize()))
    Spacer(Modifier.width(GrillyDimens.spaceSm))
}

/** One line of text with a small icon in front of it. */
@Composable
fun IconLabel(
    text: String,
    @DrawableRes icon: Int,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodyMedium,
    color: Color = LocalContentColor.current,
) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(textIconSize()), tint = color)
        Spacer(Modifier.width(GrillyDimens.spaceSm))
        Text(text, style = style, color = color)
    }
}

/** Icon on a tinted square, identifies an entry in a list (food, grill). */
@Composable
fun IconBadge(@DrawableRes icon: Int, modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(GrillyDimens.iconBadge)
            .background(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.shapes.medium),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painterResource(icon),
            contentDescription = null,
            modifier = Modifier.size(GrillyDimens.iconLg),
            tint = MaterialTheme.colorScheme.onPrimaryContainer,
        )
    }
}

/** Heading of a group of settings or values. */
@Composable
fun SectionHeader(title: String, @DrawableRes icon: Int, modifier: Modifier = Modifier) {
    IconLabel(
        title, icon,
        modifier = modifier.semantics(mergeDescendants = true) { heading() },
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
    )
}

/** Setting with a switch. The whole row toggles it. */
@Composable
fun SwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    @DrawableRes icon: Int,
    modifier: Modifier = Modifier,
    description: String? = null,
    enabled: Boolean = true,
) {
    SettingRow(
        title, icon, description,
        modifier.toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange)
            .alpha(if (enabled) 1f else 0.6f),
    ) {
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

/** Setting that opens another screen. */
@Composable
fun LinkRow(
    title: String,
    onClick: () -> Unit,
    @DrawableRes icon: Int,
    modifier: Modifier = Modifier,
    description: String? = null,
) {
    SettingRow(title, icon, description, modifier.clickable(role = Role.Button, onClick = onClick)) {
        Icon(
            painterResource(R.drawable.ic_chevron_right),
            contentDescription = null,
            modifier = Modifier.size(GrillyDimens.iconMd),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SettingRow(
    title: String,
    @DrawableRes icon: Int,
    description: String?,
    modifier: Modifier,
    trailing: @Composable () -> Unit,
) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 56.dp).padding(vertical = GrillyDimens.spaceSm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(GrillyDimens.spaceMd),
    ) {
        Icon(
            painterResource(icon),
            contentDescription = null,
            modifier = Modifier.size(GrillyDimens.iconMd),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (description != null) {
                Text(
                    description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        trailing()
    }
}
