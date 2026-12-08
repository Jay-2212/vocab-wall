package com.jaybharti.vocabwall.ui.about

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.jaybharti.vocabwall.BuildConfig
import com.jaybharti.vocabwall.R
import com.jaybharti.vocabwall.ui.components.Gap
import com.jaybharti.vocabwall.ui.components.Overline
import com.jaybharti.vocabwall.ui.components.PagePadding
import com.jaybharti.vocabwall.ui.components.SectionCard
import com.jaybharti.vocabwall.ui.theme.LocalVocabFonts
import com.jaybharti.vocabwall.ui.theme.VocabColors

/** Open-source libraries bundled in the app (all Apache License 2.0). Proper names, not translated. */
private val Libraries = listOf(
    "AndroidX Core, Activity & Lifecycle",
    "Jetpack Compose & Material 3",
    "Navigation Compose",
    "Room",
    "WorkManager",
    "AndroidX Security Crypto",
    "Core SplashScreen",
    "OkHttp",
    "kotlinx.coroutines",
    "kotlinx.serialization",
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen(onBack: () -> Unit) {
    val fonts = LocalVocabFonts.current
    Scaffold(
        containerColor = VocabColors.Black,
        contentColor = MaterialTheme.colorScheme.onSurface,
        topBar = {
            TopAppBar(
                title = {
                    Text(stringResource(R.string.ui_about_title), style = MaterialTheme.typography.headlineMedium)
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.ui_back))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = VocabColors.Black,
                    scrolledContainerColor = VocabColors.Black,
                    titleContentColor = MaterialTheme.colorScheme.onSurface,
                    navigationIconContentColor = MaterialTheme.colorScheme.onSurface,
                ),
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = PagePadding, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(Gap),
        ) {
            Text(
                text = stringResource(R.string.ui_brand),
                style = MaterialTheme.typography.displayMedium.copy(fontWeight = FontWeight.Medium),
                color = VocabColors.White,
                modifier = Modifier.padding(top = 8.dp),
            )
            Text(
                text = stringResource(R.string.ui_about_blurb),
                style = MaterialTheme.typography.bodyLarge,
                color = VocabColors.Definition,
            )

            SectionCard {
                Overline(stringResource(R.string.ui_about_build_overline))
                Text(
                    text = stringResource(R.string.ui_about_build_note),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }

            SectionCard {
                Overline(stringResource(R.string.ui_about_fonts_overline))
                FontCredit(
                    name = stringResource(R.string.ui_about_font_cormorant),
                    style = MaterialTheme.typography.headlineSmall.copy(fontFamily = fonts.serif, fontWeight = FontWeight.Medium),
                )
                FontCredit(
                    name = stringResource(R.string.ui_about_font_manrope),
                    style = MaterialTheme.typography.titleLarge.copy(fontFamily = fonts.sans, fontWeight = FontWeight.Medium),
                )
            }

            SectionCard {
                Overline(stringResource(R.string.ui_about_libraries_overline))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Libraries.forEach { name ->
                        Text(
                            text = name,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
                Text(
                    text = stringResource(R.string.ui_about_license_apache),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            SectionCard {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Overline(stringResource(R.string.ui_about_version_overline), modifier = Modifier.weight(1f))
                    Text(
                        text = BuildConfig.VERSION_NAME,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }

            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun FontCredit(name: String, style: TextStyle) {
    Column {
        Text(text = name, style = style, color = VocabColors.White)
        Spacer(Modifier.height(2.dp))
        Text(
            text = stringResource(R.string.ui_about_font_license),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
