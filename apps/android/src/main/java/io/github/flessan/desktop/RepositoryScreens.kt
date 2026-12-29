package io.github.flessan.desktop

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.io.File

@Composable
fun RepositoryScreen(
    viewModel: AppViewModel,
    state: UiState,
    tab: String,
    expanded: Boolean,
    onTab: (String) -> Unit,
    onDiff: (String, Boolean) -> Unit,
    onCommitDiff: (String, String) -> Unit,
    onPullRequests: () -> Unit,
    onRepositories: () -> Unit,
) {
    val repository = state.selectedRepository
    if (repository == null) {
        Column(modifier = Modifier.padding(16.dp)) {
            ScreenHeader("Repository", onRepositories)
            Text("Select a repository to continue.")
            AppButton("Choose repository", onRepositories)
        }
        return
    }
    LaunchedEffect(tab) {
        if (tab == "pullRequests") viewModel.loadPullRequests()
    }
    val header: @Composable () -> Unit = {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
            ScreenHeader(repository.name, onRepositories)
            Text(repository.path, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text("Branch: ${repository.branch ?: "detached or unborn"}", style = MaterialTheme.typography.bodyMedium)
            RepositoryTabs(tab, onTab)
            MessageCard(state.message, state.error, viewModel::clearMessage)
        }
    }
    if (expanded) {
        Row(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.weight(0.8f).padding(8.dp).verticalScroll(rememberScrollState())) {
                SectionTitle("Repositories")
                state.repositories.forEach { item ->
                    RepositoryCard(item, item.path == repository.path, {
                        viewModel.selectRepository(item)
                        onTab("changes")
                    })
                }
            }
            Column(modifier = Modifier.weight(2f)) {
                header()
                RepositoryTabContent(viewModel, state, tab, onDiff, onCommitDiff)
            }
        }
    } else {
        Column(modifier = Modifier.fillMaxWidth()) {
            header()
            RepositoryTabContent(viewModel, state, tab, onDiff, onCommitDiff)
        }
    }
}

@Composable
private fun RepositoryTabs(tab: String, onTab: (String) -> Unit) {
    val tabs = listOf("changes" to "Changes", "history" to "History", "branches" to "Branches", "worktrees" to "Worktrees", "pullRequests" to "Pull requests")
    Row(modifier = Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 4.dp)) {
        tabs.forEach { (route, label) ->
            TextAction(label, { onTab(route) }, modifier = Modifier.padding(end = 4.dp))
            if (tab == route) Text("•", color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(end = 8.dp))
        }
    }
}

@Composable
private fun RepositoryTabContent(
    viewModel: AppViewModel,
    state: UiState,
    tab: String,
    onDiff: (String, Boolean) -> Unit,
    onCommitDiff: (String, String) -> Unit,
) {
    when (tab) {
        "history" -> HistoryPanel(viewModel, state, onCommitDiff)
        "branches" -> BranchesPanel(viewModel, state)
        "worktrees" -> WorktreesPanel(state)
        "pullRequests" -> PullRequestsPanel(viewModel, state)
        else -> ChangesPanel(viewModel, state, onDiff)
    }
}

@Composable
private fun ChangesPanel(
    viewModel: AppViewModel,
    state: UiState,
    onDiff: (String, Boolean) -> Unit,
) {
    val repository = state.selectedRepository ?: return
    val snapshot = state.snapshot
    var message by rememberSaveable { mutableStateOf("") }
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextAction("Fetch", { viewModel.fetch(repository.path, state.preferences.pruneStaleBranches) })
            TextAction("Pull", { viewModel.pull(repository.path, state.preferences.pullStrategy) })
            TextAction("Push", { viewModel.push(repository.path, state.preferences.pushTags) })
        }
        if (state.operationInProgress) LoadingRow()
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextAction("Stage all", { viewModel.stageAll(repository.path, true) })
            TextAction("Unstage all", { viewModel.stageAll(repository.path, false) })
        }
        Text("${snapshot?.changes?.size ?: 0} changed files", style = MaterialTheme.typography.titleMedium)
        LazyColumn(modifier = Modifier.weight(1f)) {
            items(snapshot?.changes.orEmpty(), key = { it.path }) { change ->
                Card(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            Text(change.label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(end = 8.dp))
                            Text(change.path, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        }
                        Row {
                            if (change.isUnstaged) {
                                TextAction("Stage", { viewModel.stage(repository.path, change.path, true) })
                                TextAction("Unstaged diff", { onDiff(change.path, false) })
                            }
                            if (change.isStaged) {
                                TextAction("Unstage", { viewModel.stage(repository.path, change.path, false) })
                                TextAction("Staged diff", { onDiff(change.path, true) })
                            }
                        }
                    }
                }
            }
            if (snapshot?.changes?.isEmpty() == true) item { Text("No uncommitted changes.", modifier = Modifier.padding(vertical = 16.dp)) }
        }
        OutlinedTextField(
            value = message,
            onValueChange = { message = it },
            label = { Text("Commit summary") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            "Author: ${state.preferences.authorName.ifBlank { "repository identity" }} <${state.preferences.authorEmail}>",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(vertical = 4.dp),
        )
        AppButton(
            "Commit staged changes",
            {
                if (message.isNotBlank()) {
                    viewModel.commit(repository.path, message, state.preferences.authorName, state.preferences.authorEmail)
                    message = ""
                }
            },
            enabled = message.isNotBlank() && !state.operationInProgress,
            modifier = Modifier.padding(vertical = 8.dp),
        )
    }
}

@Composable
private fun HistoryPanel(
    viewModel: AppViewModel,
    state: UiState,
    onCommitDiff: (String, String) -> Unit,
) {
    val repository = state.selectedRepository ?: return
    var selectedSha by rememberSaveable { mutableStateOf<String?>(null) }
    val selected = state.snapshot?.commits?.firstOrNull { it.sha == selectedSha }
    if (selectedSha != null) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            TextAction("Back to history", { selectedSha = null; viewModel.clearCommitDetails() })
            selected?.let {
                Text(it.summary, style = MaterialTheme.typography.titleLarge)
                Text("${it.shortSha} · ${it.author}", style = MaterialTheme.typography.bodySmall)
            }
            if (state.loading) LoadingRow()
            LazyColumn(modifier = Modifier.weight(1f)) {
                items(state.commitFiles, key = { it.path }) { file ->
                    Card(onClick = { selectedSha?.let { sha -> onCommitDiff(file.path, sha) } }, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                        Text(file.path, modifier = Modifier.padding(16.dp))
                    }
                }
            }
        }
    } else {
        LazyColumn(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            items(state.snapshot?.commits.orEmpty(), key = { it.sha }) { commit ->
                Card(onClick = {
                    selectedSha = commit.sha
                    viewModel.loadCommitDetails(repository.path, commit.sha)
                }, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(commit.summary, style = MaterialTheme.typography.titleMedium)
                        Text("${commit.shortSha} · ${commit.author}", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

@Composable
private fun BranchesPanel(viewModel: AppViewModel, state: UiState) {
    val repository = state.selectedRepository ?: return
    var newBranch by rememberSaveable { mutableStateOf("") }
    var startPoint by rememberSaveable { mutableStateOf("") }
    var renameTarget by rememberSaveable { mutableStateOf<String?>(null) }
    var renameValue by rememberSaveable { mutableStateOf("") }
    var deleteTarget by rememberSaveable { mutableStateOf<String?>(null) }
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        OutlinedTextField(value = newBranch, onValueChange = { newBranch = it }, label = { Text("New branch") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = startPoint, onValueChange = { startPoint = it }, label = { Text("Start point (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp))
        AppButton("Create and switch branch", {
            viewModel.createAndSwitchBranch(repository.path, newBranch, startPoint.ifBlank { null })
            newBranch = ""
        }, enabled = newBranch.isNotBlank())
        LazyColumn(modifier = Modifier.weight(1f)) {
            items(state.snapshot?.branches.orEmpty(), key = { it.fullName }) { branch ->
                Card(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(branch.name + if (branch.current) " (current)" else "", style = MaterialTheme.typography.titleMedium)
                        if (branch.remote) Text("Remote branch", style = MaterialTheme.typography.bodySmall)
                        Row {
                            if (!branch.remote) {
                                TextAction("Switch", { viewModel.switchBranch(repository.path, branch.name) })
                                TextAction("Rename", { renameTarget = branch.name; renameValue = branch.name })
                                if (!branch.current) TextAction("Delete", {
                                    if (state.preferences.confirmDestructive) deleteTarget = branch.name
                                    else viewModel.deleteBranch(repository.path, branch.name)
                                })
                            }
                        }
                    }
                }
            }
        }
    }
    renameTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Rename branch") },
            text = { OutlinedTextField(value = renameValue, onValueChange = { renameValue = it }, label = { Text("New name") }, singleLine = true) },
            confirmButton = { TextAction("Rename", { viewModel.renameBranch(repository.path, target, renameValue); renameTarget = null }) },
            dismissButton = { TextAction("Cancel", { renameTarget = null }) },
        )
    }
    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete branch?") },
            text = { Text("This deletes $target from the local repository. This cannot be undone.") },
            confirmButton = { TextAction("Delete", { viewModel.deleteBranch(repository.path, target); deleteTarget = null }) },
            dismissButton = { TextAction("Cancel", { deleteTarget = null }) },
        )
    }
}

@Composable
private fun WorktreesPanel(state: UiState) {
    Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
        Text("Worktrees", style = MaterialTheme.typography.titleLarge)
        Text("Worktree listing is available. Creation and removal are not offered in this screen.", style = MaterialTheme.typography.bodyMedium)
        LazyColumn {
            items(state.snapshot?.worktrees.orEmpty(), key = { it.path }) { worktree ->
                Card(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(worktree.name + if (worktree.isMain) " (main)" else "")
                        Text(worktree.path, style = MaterialTheme.typography.bodySmall)
                        worktree.branch?.let { Text("Branch: $it") }
                    }
                }
            }
        }
    }
}

@Composable
private fun PullRequestsPanel(viewModel: AppViewModel, state: UiState) {
    var selectedNumber by rememberSaveable { mutableStateOf<Long?>(null) }
    val selected = state.pullRequests.firstOrNull { it.number == selectedNumber }
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Row {
            TextAction("Refresh pull requests", viewModel::loadPullRequests)
        }
        if (state.operationInProgress) LoadingRow()
        LazyColumn(modifier = Modifier.weight(1f)) {
            items(state.pullRequests, key = { it.number }) { pull ->
                Card(onClick = { selectedNumber = pull.number; viewModel.loadCheckRuns(pull.headSha) }, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text("#${pull.number} ${pull.title}", style = MaterialTheme.typography.titleMedium)
                        Text("${pull.author} · ${pull.headRef} → ${pull.baseRef}", style = MaterialTheme.typography.bodySmall)
                        pull.ciStatus?.let { Text("CI: $it") }
                    }
                }
            }
        }
        selected?.let { pull ->
            Card(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("CI checks for #${pull.number}", style = MaterialTheme.typography.titleMedium)
                    state.checkRuns.forEach { check ->
                        Text("${check.name}: ${check.conclusion ?: check.status}")
                    }
                    if (state.checkRuns.isEmpty()) Text("No check runs loaded.")
                }
            }
        }
    }
}

@Composable
fun DiffScreen(
    viewModel: AppViewModel,
    state: UiState,
    file: String,
    staged: Boolean,
    sha: String?,
    onBack: () -> Unit,
) {
    val repository = state.selectedRepository
    LaunchedEffect(file, staged, sha, repository?.path) {
        if (repository != null) {
            if (sha != null) viewModel.loadCommitDiff(repository.path, sha, file)
            else viewModel.loadDiff(repository.path, file, staged)
        }
    }
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        ScreenHeader(if (sha != null) "Commit diff" else if (staged) "Staged diff" else "Unstaged diff", onBack)
        Text(file, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (state.loading) LoadingRow()
        val diff = state.selectedDiff
        if (diff != null) {
            val image = diff.imageBytes?.let { bytes -> remember(bytes) { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) } }
            if (image != null) {
                Image(
                    bitmap = image.asImageBitmap(),
                    contentDescription = "Image preview for $file",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxWidth().height(240.dp).padding(vertical = 8.dp),
                )
            }
            Text("+${diff.additions} −${diff.deletions}${if (diff.truncated) " · showing first 2,000 lines" else ""}", style = MaterialTheme.typography.bodySmall)
            DiffLines(diff, state.preferences, Modifier.weight(1f))
        } else if (!state.loading) {
            Text("No textual diff is available for this file.")
        }
    }
}

@Composable
private fun DiffLines(diff: FileDiffItem, preferences: AppPreferences, modifier: Modifier) {
    val rows = remember(diff.lines, preferences.diffMode) { if (preferences.diffMode == DiffMode.SIDE_BY_SIDE) sideBySide(diff.lines) else null }
    LazyColumn(modifier = modifier) {
        if (rows != null) {
            items(rows) { row ->
                Row(modifier = Modifier.fillMaxWidth().padding(vertical = 1.dp)) {
                    DiffCell(row.left, preferences, Modifier.weight(1f))
                    DiffCell(row.right, preferences, Modifier.weight(1f))
                }
            }
        } else {
            itemsIndexed(diff.lines) { index, line ->
                Row(modifier = Modifier.fillMaxWidth().padding(vertical = 1.dp)) {
                    if (preferences.showLineNumbers) {
                        Text(
                            (line.oldLine ?: line.newLine ?: "").toString(),
                            modifier = Modifier.padding(end = 8.dp),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    DiffText(line, preferences, Modifier.weight(1f))
                }
            }
        }
    }
}

private data class DiffRow(val left: DiffLineItem?, val right: DiffLineItem?)

private fun sideBySide(lines: List<DiffLineItem>): List<DiffRow> {
    val result = mutableListOf<DiffRow>()
    var index = 0
    while (index < lines.size) {
        val line = lines[index]
        when (line.kind) {
            DiffLineKind.HEADER -> { result.add(DiffRow(line, null)); index++ }
            DiffLineKind.REMOVED -> {
                val removed = mutableListOf<DiffLineItem>()
                while (index < lines.size && lines[index].kind == DiffLineKind.REMOVED) removed.add(lines[index++])
                val added = mutableListOf<DiffLineItem>()
                while (index < lines.size && lines[index].kind == DiffLineKind.ADDED) added.add(lines[index++])
                for (i in 0 until maxOf(removed.size, added.size)) {
                    result.add(DiffRow(removed.getOrNull(i), added.getOrNull(i)))
                }
            }
            DiffLineKind.ADDED -> {
                val added = mutableListOf<DiffLineItem>()
                while (index < lines.size && lines[index].kind == DiffLineKind.ADDED) added.add(lines[index++])
                added.forEach { result.add(DiffRow(null, it)) }
            }
            DiffLineKind.CONTEXT -> { result.add(DiffRow(line, line)); index++ }
        }
    }
    return result
}

@Composable
private fun DiffCell(line: DiffLineItem?, preferences: AppPreferences, modifier: Modifier) {
    if (line == null) {
        Text("", modifier = modifier)
    } else if (preferences.showLineNumbers) {
        Row(modifier = modifier) {
            Text((line.oldLine ?: line.newLine ?: "").toString(), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(end = 4.dp))
            DiffText(line, preferences, Modifier.weight(1f))
        }
    } else DiffText(line, preferences, modifier)
}

@Composable
private fun DiffText(line: DiffLineItem, preferences: AppPreferences, modifier: Modifier) {
    val base = MaterialTheme.typography.bodyMedium
    val style = base.copy(fontSize = base.fontSize * preferences.diffTextScale)
    val displayed = if (preferences.showWhitespace) line.text.replace(" ", "·").replace("\t", "→\t") else line.text
    // OpenCode diff/syntax tokens (desktop renders these from the same theme):
    // light added #198B43 / removed #B82D35 / comment #5C5C5C / string #198B43;
    // dark  added #6BD586 / removed #F17471 / comment #AEAEAE / string #96E3A6.
    val colors = MaterialTheme.colorScheme
    val isDark = colors.background.luminance() < 0.5
    val semanticColor = when (line.kind) {
        DiffLineKind.ADDED -> if (preferences.highContrast) Color(0xFF00FF00) else if (isDark) Color(0xFF6BD586) else Color(0xFF198B43)
        DiffLineKind.REMOVED -> if (preferences.highContrast) Color(0xFFFF6B6B) else if (isDark) Color(0xFFF17471) else Color(0xFFB82D35)
        else -> MaterialTheme.colorScheme.onSurface
    }
    val color = if (!preferences.syntaxHighlighting) {
        semanticColor
    } else when {
        line.text.trim().startsWith("//") || line.text.trim().startsWith("#") -> if (isDark) Color(0xFFAEAEAE) else Color(0xFF5C5C5C)
        line.text.contains("\"") -> if (isDark) Color(0xFF96E3A6) else Color(0xFF198B43)
        else -> semanticColor
    }
    Text(displayed, modifier = modifier, style = style, color = color)
}
