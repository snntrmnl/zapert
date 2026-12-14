package app.zapert.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import app.zapert.BuildConfig
import app.zapert.R
import app.zapert.core.Credits
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun AboutScreen() {
    var license by rememberSaveable { mutableStateOf<String?>(null) }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = Gutter, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Mark(58.dp)
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.app_name), style = Title)
            Text(stringResource(R.string.version, BuildConfig.VERSION_NAME), style = Body, color = colors.onSurfaceVariant)
        }
        Text(
            stringResource(R.string.acknowledgment), modifier = Modifier.padding(vertical = 8.dp),
            style = Body, textAlign = TextAlign.Center,
        )
        Credits.items.forEach { item ->
            Credit(item) { license = item.licenseAsset }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(top = 6.dp)) {
            Text(Credits.NFQWS_VERSION, color = colors.onSurfaceVariant, style = Mono)
            Text(Credits.STRATEGIES_VERSION, color = colors.onSurfaceVariant, style = Mono)
        }
    }
    license?.let { asset ->
        Credits.items.find { it.licenseAsset == asset }?.let { item ->
            LicenseDialog(item) { license = null }
        }
    }
}

@Composable
private fun Credit(item: Credits.Item, read: () -> Unit) {
    val links = LocalUriHandler.current
    val link = item.url
    val open = if (link == null) Modifier else Modifier.clickable(
        role = Role.Button, onClickLabel = stringResource(R.string.open_project, item.title),
    ) { links.openUri(link) }
    Column(Modifier.fillMaxWidth().panel()) {
        Column(
            Modifier.fillMaxWidth().then(open).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(item.author, style = Heading, modifier = Modifier.weight(1f))
                if (link != null) Symbol(Glyph.External, colors.onSurfaceVariant, 19.dp)
            }
            Text(stringResource(item.role))
            Text(item.title, style = Mono, color = colors.onSurfaceVariant)
        }
        if (item.licenseAsset != null) {
            HorizontalDivider(Modifier.padding(horizontal = 18.dp), color = colors.outlineVariant)
            Row(
                Modifier.fillMaxWidth().heightIn(min = 52.dp)
                    .clickable(role = Role.Button, onClickLabel = stringResource(R.string.license_for, item.title), onClick = read)
                    .padding(horizontal = 18.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Symbol(Glyph.License, colors.primary, 20.dp)
                Text(stringResource(R.string.license), color = colors.primary, style = Label)
            }
        }
    }
}

@Composable
private fun LicenseDialog(item: Credits.Item, dismiss: () -> Unit) {
    val context = LocalContext.current
    val failure = stringResource(R.string.license_failed)
    val text by produceState("", item, context) {
        value = withContext(Dispatchers.IO) {
            try {
                // Reflow the hard-wrapped MIT paragraphs while preserving the title and copyright lines.
                Credits.readLicense(context, item)?.replace("\r\n", "\n")?.split("\n\n")
                    ?.mapIndexed { index, paragraph -> if (index < 2) paragraph else paragraph.replace('\n', ' ') }
                    ?.joinToString("\n\n") ?: failure
            } catch (_: IOException) {
                failure
            }
        }
    }
    Dialog(onDismissRequest = dismiss) {
        Column(
            Modifier.widthIn(max = 540.dp).fillMaxWidth().panel().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            SelectionContainer(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(item.title, style = Heading)
                    Text(text, style = Body)
                }
            }
            Action(stringResource(R.string.close), dismiss)
        }
    }
}
