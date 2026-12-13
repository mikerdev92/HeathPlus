package com.healthplus.app.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.healthplus.app.BuildConfig
import com.healthplus.app.R
import com.healthplus.app.domain.AppLanguage

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(vm: HomeViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.home_title)) },
                actions = { TextButton(onClick = vm::signOut) { Text(stringResource(R.string.sign_out)) } },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(stringResource(R.string.welcome), style = MaterialTheme.typography.titleLarge)
            Text(
                stringResource(R.string.environment, BuildConfig.FLAVOR),
                style = MaterialTheme.typography.bodySmall,
            )
            LanguageSwitcher()
            OutlinedTextField(
                value = state.input,
                onValueChange = vm::onInput,
                label = { Text(stringResource(R.string.translate_hint)) },
                modifier = Modifier.fillMaxWidth(),
            )
            Button(onClick = vm::translate, enabled = !state.loading && state.input.isNotBlank()) {
                Text(stringResource(R.string.translate))
            }
            state.error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
            if (state.output.isNotEmpty()) Text(state.output, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

/** Switches the whole UI between English and Simplified Chinese at runtime. */
@Composable
fun LanguageSwitcher() {
    val current = AppLanguage.current()
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.language))
        FilterChip(
            selected = current == AppLanguage.ENGLISH,
            onClick = { AppLanguage.apply(AppLanguage.ENGLISH) },
            label = { Text(stringResource(R.string.language_en)) },
        )
        FilterChip(
            selected = current == AppLanguage.CHINESE,
            onClick = { AppLanguage.apply(AppLanguage.CHINESE) },
            label = { Text(stringResource(R.string.language_zh)) },
        )
    }
}
