package com.chezley.onepiecetcg.ui.components

import android.os.Build
import android.view.WindowManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.chezley.onepiecetcg.domain.ShortcutGroup
import com.chezley.onepiecetcg.domain.Shortcuts

private val Accent = Color(0xFFFF5C77)

/**
 * The keyboard shortcuts cheat sheet (Ctrl+/ or Settings → Keyboard): frosted
 * "liquid glass" cards on a see-through dialog that blurs the app behind it
 * (Android 12+; a solid surface before that). Same groups as the website's
 * and iOS app's cheat sheets; the catalog is [Shortcuts]. Esc closes it.
 */
@Composable
fun ShortcutsSheet(tabLabels: List<String>, onDismiss: () -> Unit) {
    var query by remember { mutableStateOf("") }
    val groups = Shortcuts.filter(Shortcuts.groups(tabLabels), query)
    val blur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val view = LocalView.current
        SideEffect {
            if (blur) (view.parent as? DialogWindowProvider)?.window?.let { window ->
                window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                window.attributes = window.attributes.apply { blurBehindRadius = 40 }
            }
        }
        Surface(
            shape = RoundedCornerShape(30.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = if (blur) 0.8f else 1f),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
            shadowElevation = 24.dp,
            modifier = Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(16.dp),
        ) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Keyboard shortcuts", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.semantics { heading() })
                        Text("Press Ctrl+/ anywhere to bring this back", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, contentDescription = "Close") }
                }
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Filter shortcuts") },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    singleLine = true,
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.fillMaxWidth(),
                )
                LazyColumn(Modifier.heightIn(max = 460.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(groups, key = { it.id }) { ShortcutGroupCard(it) }
                    if (groups.isEmpty()) item {
                        Text("No shortcuts match “${query.trim()}”.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun ShortcutGroupCard(group: ShortcutGroup) {
    val shape = RoundedCornerShape(20.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f), shape)
            .border(1.dp, if (group.current) Accent.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.14f), shape)
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 4.dp).semantics { heading() }) {
            Box(Modifier.size(6.dp).background(if (group.current) Accent else MaterialTheme.colorScheme.onSurfaceVariant, CircleShape))
            Spacer(Modifier.size(8.dp))
            Text(group.title.uppercase(), fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold, fontSize = 11.sp,
                letterSpacing = 1.3.sp, color = if (group.current) Accent else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        group.shortcuts.forEachIndexed { index, shortcut ->
            if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 40.dp)
                    .clearAndSetSemantics { contentDescription = "${shortcut.label}: ${shortcut.keys.joinToString(" ")}" },
            ) {
                Text(shortcut.label, modifier = Modifier.weight(1f))
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    shortcut.keys.forEach { key ->
                        if (key in Shortcuts.KEY_WORDS) Text(key, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        else KeyCap(key)
                    }
                }
            }
        }
    }
}

@Composable
private fun KeyCap(key: String) {
    val shape = RoundedCornerShape(9.dp)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .heightIn(min = 26.dp)
            .widthIn(min = 26.dp)
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.6f), shape)
            .border(1.dp, Color.White.copy(alpha = 0.25f), shape)
            .padding(horizontal = 7.dp, vertical = 4.dp),
    ) {
        Text(key, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
    }
}
