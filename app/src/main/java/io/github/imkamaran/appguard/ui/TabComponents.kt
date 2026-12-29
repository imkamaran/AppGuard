package io.github.imkamaran.appguard.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.ui.semantics.contentDescription
import io.github.imkamaran.appguard.policy.Mode
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
internal fun TabHeader(title: String, action: @Composable () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, Modifier.weight(1f).semantics { heading() },
            style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        action()
    }
}

@Composable
internal fun TabSearch(query: String, hint: String, onChange: (String) -> Unit) {
    val cs = MaterialTheme.colorScheme
    TextField(
        value = query,
        onValueChange = onChange,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        shape = RoundedCornerShape(24.dp),
        placeholder = { Text(hint) },
        leadingIcon = { Icon(Icons.Filled.Search, null) },
        trailingIcon = {
            if (query.isNotEmpty()) IconButton(onClick = { onChange("") }) {
                Icon(Icons.Filled.Clear, "Clear search")
            }
        },
        singleLine = true,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = cs.surfaceContainerHigh,
            unfocusedContainerColor = cs.surfaceContainerHigh,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
            cursorColor = cs.primary,
        ),
    )
}

internal fun Modifier.tabRowShape() = padding(horizontal = 16.dp, vertical = 3.dp)
    .clip(RoundedCornerShape(18.dp))

@Composable
internal fun SettingsGroup(
    title: String,
    icon: ImageVector,
    subtitle: String? = null,
    initiallyExpanded: Boolean = false,
    modes: List<Mode> = emptyList(),
    content: @Composable () -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(initiallyExpanded) }
    val cs = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        shape = RoundedCornerShape(20.dp),
        color = cs.surfaceContainerLow,
    ) {
        Column(Modifier.animateContentSize()) {
            Row(
                Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconBadge(icon, cs.primaryContainer, cs.onPrimaryContainer, 36.dp)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    if (modes.isNotEmpty()) {
                        val unique = modes.distinct()
                        Text(unique.joinToString(" · ") { it.name.lowercase().replaceFirstChar(Char::uppercase) },
                            style = MaterialTheme.typography.labelMedium,
                            color = unique.singleOrNull()?.let { modeColor(it) } ?: cs.onSurfaceVariant)
                    }
                }
                Icon(
                    if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                    if (expanded) "Collapse" else "Expand",
                    tint = cs.onSurfaceVariant,
                )
            }
            if (expanded) {
                Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
                    if (subtitle != null) Text(subtitle, Modifier.padding(bottom = 12.dp),
                        style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                    content()
                }
            }
        }
    }
}

@Composable
internal fun modeColor(mode: Mode): Color = with(MaterialTheme.colorScheme) {
    when (mode) {
        Mode.ALLOW -> primary
        Mode.RESTRICT -> error
        Mode.SIMULATE -> tertiary
        else -> onSurfaceVariant
    }
}

@Composable
internal fun LoadingRows() {
    Column(Modifier.fillMaxWidth().semantics { contentDescription = "Loading" }) {
        repeat(5) {
            Box(Modifier.fillMaxWidth().height(78.dp).tabRowShape()
                .background(MaterialTheme.colorScheme.surfaceContainerLow).padding(18.dp)) {
                Box(Modifier.fillMaxWidth(if (it % 2 == 0) 0.65f else 0.48f).height(14.dp)
                    .clip(RoundedCornerShape(7.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest))
            }
        }
    }
}
