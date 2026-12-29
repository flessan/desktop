package io.github.flessan.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp

@Composable
fun AccountsScreen(
    viewModel: AppViewModel,
    state: UiState,
    onClone: (String) -> Unit,
) {
    var endpoint by rememberSaveable { mutableStateOf("https://github.com") }
    // Do not save tokens in instance state or a saved-instance Bundle.
    var token by remember { mutableStateOf("") }
    var showToken by rememberSaveable { mutableStateOf(false) }
    var validationError by remember { mutableStateOf<String?>(null) }

    Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp)) {
        ScreenHeader("GitHub accounts")
        Text(
            "Connect GitHub.com or a GitHub Enterprise server. Account cards stack on every screen size.",
            style = MaterialTheme.typography.bodyLarge,
        )
        MessageCard(state.message, state.error ?: validationError, viewModel::clearMessage)
        SectionTitle("Sign in with a personal access token")
        OutlinedTextField(
            value = endpoint,
            onValueChange = { endpoint = it; validationError = null },
            label = { Text("Server URL") },
            placeholder = { Text("https://github.com or https://github.example.com") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = token,
            onValueChange = { token = it; validationError = null },
            label = { Text("Personal access token") },
            singleLine = true,
            visualTransformation = if (showToken) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = { TextAction(if (showToken) "Hide" else "Show", { showToken = !showToken }) },
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        )
        Text(
            "Scope: read:user is enough to verify an account. Repository clone, fetch, and push also need Contents read/write access. Use a fine-grained token limited to the repositories you choose.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        AppButton(
            "Sign in",
            {
                validationError = when {
                    endpoint.isBlank() || token.isBlank() -> "Server URL and token are required"
                    else -> try {
                        GitHubApi.normalizeEndpoint(endpoint)
                        null
                    } catch (error: Exception) {
                        error.message
                    }
                }
                if (validationError == null) {
                    viewModel.authenticate(endpoint, token)
                    token = ""
                }
            },
            enabled = !state.operationInProgress,
            modifier = Modifier.padding(vertical = 8.dp),
        )
        if (state.operationInProgress) LoadingRow()

        SectionTitle("Connected accounts")
        if (state.accounts.isEmpty()) Text("No accounts connected.")
        state.accounts.forEach { account ->
            Card(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(account.login, style = MaterialTheme.typography.titleMedium)
                    Text(account.name.ifBlank { account.email }, style = MaterialTheme.typography.bodySmall)
                    Text(account.endpoint, style = MaterialTheme.typography.bodySmall)
                    Row {
                        TextAction("Load repositories", viewModel::loadRemoteRepositories)
                        TextAction("Remove", { viewModel.removeAccount(account.endpoint) })
                    }
                }
            }
        }

        SectionTitle("Your repositories")
        state.remoteRepositories.forEach { repository ->
            Card(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(repository.fullName, style = MaterialTheme.typography.titleMedium)
                    repository.description?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    Text(if (repository.isPrivate) "Private" else "Public", style = MaterialTheme.typography.bodySmall)
                    AppButton("Clone", { onClone(repository.cloneUrl) }, outlined = true)
                }
            }
        }
        Text(
            "GitHub CLI import is not shown because this Android build does not include a working CLI importer.",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(vertical = 8.dp),
        )
    }
}

@Composable
fun AboutScreen(state: UiState) {
    Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp)) {
        ScreenHeader("About & diagnostics")
        Text("flessan/desktop", style = MaterialTheme.typography.headlineMedium)
        Text("Version ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        Text("Desktop: Rust + Rune\nAndroid: Kotlin + Compose + embedded libgit2\nGitHub API: Rust JNI bridge")
        Text("Repository storage: app-private by default. No broad storage permission is requested.")
        Text("Diff backend: typed libgit2 tree/index comparisons; large text diffs are capped at 2,000 displayed lines.")
        Text("Worktree mutation and GitHub CLI import are not currently available on Android.")
        Text("Diagnostics do not include account tokens, repository credentials, or command output.")
        state.selectedRepository?.let {
            Text("Current repository: ${it.name}\n${it.path}", style = MaterialTheme.typography.bodySmall)
        }
    }
}
