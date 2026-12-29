package io.github.flessan.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import java.io.File

@Composable
fun ScreenHeader(title: String, onBack: (() -> Unit)? = null) {
    Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        onBack?.let { TextAction("Back", it) }
        Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(horizontal = 8.dp))
    }
}

@Composable
fun HomeScreen(
    viewModel: AppViewModel,
    state: UiState,
    expanded: Boolean,
    onRepositories: () -> Unit,
    onClone: () -> Unit,
    onCreate: () -> Unit,
    onSelect: (RepositoryItem) -> Unit,
    onAccounts: () -> Unit,
    onPreferences: () -> Unit,
    onAbout: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ScreenHeader("flessan/desktop")
        Text(
            if (expanded) "Your Git work, in focus." else "Welcome back",
            style = MaterialTheme.typography.headlineMedium,
        )
        Text(
            "Open a repository, review changes, and manage branches from your phone.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        MessageCard(state.message, state.error, viewModel::clearMessage)
        if (state.loading) LoadingRow()
        SectionTitle("Recent repositories")
        if (state.repositories.isEmpty()) {
            Text("No repositories yet. Open a local project or clone one to get started.")
        } else {
            state.repositories.take(if (expanded) 8 else 5).forEach { repository ->
                RepositoryCard(repository, state.selectedRepository?.path == repository.path, { onSelect(repository) })
            }
            if (state.repositories.size > 5) TextAction("View all repositories", onRepositories)
        }
        AppButton("Open local repository", onRepositories)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppButton("Clone", onClone, modifier = Modifier.weight(1f), outlined = true)
            AppButton("New repository", onCreate, modifier = Modifier.weight(1f), outlined = true)
        }
        TextAction("GitHub accounts", onAccounts)
        TextAction("Preferences", onPreferences)
        TextAction("About & diagnostics", onAbout)
    }
}

@Composable
fun RepositoriesScreen(
    viewModel: AppViewModel,
    state: UiState,
    onBack: () -> Unit,
    onClone: () -> Unit,
    onCreate: () -> Unit,
    onSelect: (RepositoryItem) -> Unit,
) {
    var path by rememberSaveable { mutableStateOf("") }
    Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
        ScreenHeader("Repositories", onBack)
        MessageCard(state.message, state.error, viewModel::clearMessage)
        OutlinedTextField(
            value = path,
            onValueChange = { path = it },
            label = { Text("Local repository path") },
            placeholder = { Text(viewModel.defaultCloneDirectory()) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        AppButton(
            "Open repository",
            {
                if (path.isBlank()) return@AppButton
                val file = File(path)
                viewModel.openLocalRepository(path)
                onSelect(RepositoryItem(file.canonicalPath, file.canonicalPath, file.name))
            },
            enabled = path.isNotBlank(),
            modifier = Modifier.padding(vertical = 8.dp),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppButton("Clone repository", onClone, modifier = Modifier.weight(1f), outlined = true)
            AppButton("New repository", onCreate, modifier = Modifier.weight(1f), outlined = true)
        }
        SectionTitle("Saved repositories")
        LazyColumn(modifier = Modifier.weight(1f)) {
            items(state.repositories, key = { it.path }) { repository ->
                RepositoryCard(repository, state.selectedRepository?.path == repository.path, { onSelect(repository) })
            }
        }
    }
}

@Composable
fun RepositoryCard(repository: RepositoryItem, selected: Boolean, onClick: () -> Unit) {
    Card(onClick = onClick, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(repository.name, style = MaterialTheme.typography.titleMedium)
            Text(repository.path, style = MaterialTheme.typography.bodySmall, maxLines = 2)
            repository.branch?.let { Text("Branch: $it", style = MaterialTheme.typography.bodySmall) }
            if (selected) Text("Current repository", color = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
fun CloneScreen(
    viewModel: AppViewModel,
    state: UiState,
    initialUrl: String,
    onCloned: () -> Unit,
    onBack: () -> Unit,
) {
    var url by rememberSaveable { mutableStateOf(initialUrl) }
    var destination by rememberSaveable { mutableStateOf(viewModel.defaultCloneDirectory()) }
    var token by remember { mutableStateOf("") }
    var showToken by rememberSaveable { mutableStateOf(false) }
    var formError by remember { mutableStateOf<String?>(null) }
    var wasOperating by remember { mutableStateOf(false) }

    LaunchedEffect(state.operationInProgress) {
        if (wasOperating && !state.operationInProgress && state.error == null) onCloned()
        wasOperating = state.operationInProgress
    }

    Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp)) {
        ScreenHeader("Clone repository", onBack)
        MessageCard(state.message, state.error ?: formError, viewModel::clearMessage)
        OutlinedTextField(
            value = url,
            onValueChange = { url = it; formError = null },
            label = { Text("HTTPS repository URL") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = destination,
            onValueChange = { destination = it },
            label = { Text("Destination folder") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        )
        OutlinedTextField(
            value = token,
            onValueChange = { token = it },
            label = { Text("Personal access token (optional)") },
            singleLine = true,
            visualTransformation = if (showToken) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                TextAction(if (showToken) "Hide" else "Show", { showToken = !showToken })
            },
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            "The token is encrypted in Android Keystore and is sent only to the repository host. It is never written into the remote URL.",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(vertical = 8.dp),
        )
        AppButton(
            "Clone repository",
            {
                formError = validateClone(url, destination)
                if (formError == null) viewModel.cloneRepository(url.trim(), destination.trim(), token.ifBlank { null })
            },
            enabled = !state.operationInProgress,
            modifier = Modifier.padding(vertical = 8.dp),
        )
        if (state.operationInProgress) LoadingRow()
    }
}

@Composable
fun CreateScreen(
    viewModel: AppViewModel,
    state: UiState,
    defaultDirectory: String,
    onCreated: () -> Unit,
    onBack: () -> Unit,
) {
    var directory by rememberSaveable { mutableStateOf(defaultDirectory) }
    var branch by rememberSaveable { mutableStateOf(state.preferences.defaultBranch) }
    var wasOperating by remember { mutableStateOf(false) }
    LaunchedEffect(state.operationInProgress) {
        if (wasOperating && !state.operationInProgress && state.error == null) onCreated()
        wasOperating = state.operationInProgress
    }
    Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp)) {
        ScreenHeader("New repository", onBack)
        MessageCard(state.message, state.error, viewModel::clearMessage)
        OutlinedTextField(
            value = directory,
            onValueChange = { directory = it },
            label = { Text("Repository folder") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = branch,
            onValueChange = { branch = it },
            label = { Text("Default branch") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        )
        AppButton(
            "Create repository",
            { if (directory.isNotBlank() && branch.isNotBlank()) viewModel.createRepository(directory, branch) },
            enabled = directory.isNotBlank() && branch.isNotBlank() && !state.operationInProgress,
        )
    }
}

private fun validateClone(url: String, destination: String): String? {
    if (url.isBlank() || destination.isBlank()) return "URL and destination are required"
    val uri = try { java.net.URI(url.trim()) } catch (_: Exception) { return "Enter a valid repository URL" }
    if (uri.scheme != "https" && uri.scheme != "file") return "Use an HTTPS or local file URL"
    if (uri.userInfo != null) return "Remove embedded credentials from the URL"
    return null
}
