package dev.mozu.android.ui.settings

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.dp
import dev.mozu.android.BuildConfig
import dev.mozu.android.R
import dev.mozu.android.ui.components.AppScaffold
import dev.mozu.android.ui.components.AppScreen
import dev.mozu.android.ui.components.ListGroup
import dev.mozu.android.ui.components.MozuIcon
import dev.mozu.android.ui.components.actionRow
import dev.mozu.android.ui.theme.MozuTheme
import dev.mozu.android.ui.theme.Spacing
import dev.mozu.android.util.ignoreFailure
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val LogoSize = 96.dp
private const val SOURCE_URL = "https://github.com/endo-ly/mozu-android"

@Composable
fun AboutScreen(onBack: () -> Unit, onOpenLicenses: () -> Unit) {
    val uriHandler = LocalUriHandler.current
    AppScreen(title = stringResource(R.string.about_title), onBack = onBack) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            Image(
                painter = painterResource(R.drawable.ic_launcher_foreground),
                contentDescription = null,
                modifier = Modifier.size(LogoSize).clip(CircleShape).background(Color.White),
            )
            Text(
                stringResource(R.string.app_name),
                style = MaterialTheme.typography.headlineMediumEmphasized,
            )
            Text(
                text = stringResource(R.string.about_version, BuildConfig.VERSION_NAME),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        val sourceTitle = stringResource(R.string.about_source)
        val sourceDetail = stringResource(R.string.about_source_detail)
        val licensesTitle = stringResource(R.string.licenses_title)
        val licensesDetail = stringResource(R.string.licenses_detail)
        ListGroup {
            actionRow(
                title = sourceTitle,
                supporting = sourceDetail,
                trailing = { MozuIcon(R.drawable.ic_open_in_new) },
            ) { ignoreFailure { uriHandler.openUri(SOURCE_URL) } }
            actionRow(title = licensesTitle, supporting = licensesDetail, onClick = onOpenLicenses)
        }
    }
}

/** 同梱ソフトウェアのライセンス全文。長いので行単位で遅延表示する。 */
@Composable
fun LicensesScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val lines by produceState(emptyList<String>()) {
        value = withContext(Dispatchers.IO) {
            context.assets.open("licenses.txt").bufferedReader().use { it.readLines() }
        }
    }
    AppScaffold(title = stringResource(R.string.licenses_title), onBack = onBack) { padding ->
        LazyColumn(
            contentPadding = padding,
            modifier = Modifier.fillMaxSize().padding(horizontal = Spacing.md),
        ) {
            items(lines) { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

@PreviewLightDark
@Composable
private fun AboutScreenPreview() {
    MozuTheme { AboutScreen(onBack = {}, onOpenLicenses = {}) }
}
