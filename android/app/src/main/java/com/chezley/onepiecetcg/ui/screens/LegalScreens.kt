@file:OptIn(ExperimentalMaterial3Api::class)

package com.chezley.onepiecetcg.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import com.chezley.onepiecetcg.domain.Legal

/*
 * Settings → About → Data sources and credits, and the privacy policy.
 * Port of the website's `web/src/pages/LegalPages.tsx` and iOS `Views/LegalViews.swift`.
 * Text from [Legal].
 */

/** The unofficial-app disclaimer and copyright line (Settings → About, Data sources). */
@Composable
fun DisclaimerText() {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(Legal.DISCLAIMER, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(Legal.COPYRIGHT, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun LegalScaffold(title: String, onBack: () -> Unit, content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    Scaffold(topBar = {
        TopAppBar(title = { Text(title) }, navigationIcon = {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
        })
    }) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize(), contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}

@Composable
fun DataSourcesScreen(onBack: () -> Unit) {
    val uri = LocalUriHandler.current
    LegalScaffold("Data sources and credits", onBack) {
        item {
            Section("About ${Legal.APP_NAME}") {
                DisclaimerText()
                Text(Legal.TAKEDOWN, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("Contact us", color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.clickable { uri.openUri(Legal.CONTACT_URL) }.padding(vertical = 4.dp))
            }
        }
        item {
            Section("Where the data comes from") {
                Legal.DATA_SOURCES.forEach { source ->
                    Column(Modifier.fillMaxWidth().clickable { uri.openUri(source.url) }.padding(vertical = 6.dp)) {
                        Text(source.name, color = MaterialTheme.colorScheme.primary)
                        Text(source.provides, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Text("Thanks to everyone who runs these sites and shares their data with the community.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
fun PrivacyPolicyScreen(onBack: () -> Unit) {
    LegalScaffold("Privacy policy", onBack) {
        item {
            Text("${Legal.APP_NAME} · Last updated ${Legal.PRIVACY_UPDATED}",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Legal.PRIVACY_POLICY.forEach { section ->
            item {
                Section(section.title) {
                    section.paragraphs.forEach { Text(linked(it), modifier = Modifier.padding(vertical = 2.dp)) }
                }
            }
        }
    }
}

private val URL = Regex("""https://[^\s)]+[^\s).,]""")

/** The paragraph with its bare https:// links made tappable. */
@Composable
private fun linked(text: String): AnnotatedString {
    val style = TextLinkStyles(SpanStyle(color = MaterialTheme.colorScheme.primary))
    return buildAnnotatedString {
        var at = 0
        URL.findAll(text).forEach { m ->
            append(text.substring(at, m.range.first))
            withLink(LinkAnnotation.Url(m.value, style)) { append(m.value) }
            at = m.range.last + 1
        }
        append(text.substring(at))
    }
}
