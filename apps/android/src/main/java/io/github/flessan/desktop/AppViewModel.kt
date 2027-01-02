package io.github.flessan.desktop

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URI
import java.util.concurrent.ConcurrentHashMap

class AppViewModel(application: Application) : AndroidViewModel(application) {
    private val context = application.applicationContext
    private val repositories = RepositoryStore(context)
    private val accounts = AccountStore(context)
    private val tokens = SecureTokenStore(context)
    private val preferences = PreferencesStore(context)
    private val git = GitEngine(tokenForRemote = { remote ->
        val host = try { java.net.URI(remote).host } catch (_: Exception) { null }
        val account = accounts.load().firstOrNull { item ->
            try { java.net.URI(item.endpoint).host.equals(host, ignoreCase = true) } catch (_: Exception) { false }
        }
        account?.let { tokens.get(it.endpoint) }
    })
    private val gitHub: GitHubApi = JniGitHubApi()
    private val notifier = OperationNotifier(context)

    private val _uiState = MutableStateFlow(UiState())
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()
    private val _exportedPreferences = MutableStateFlow<String?>(null)
    val exportedPreferences: StateFlow<String?> = _exportedPreferences.asStateFlow()

    private val locks = ConcurrentHashMap<String, Mutex>()
    private val preferenceLock = Mutex()
    private val lastFetch = ConcurrentHashMap<String, Long>()
    private var snapshotGeneration = 0L

    init {
        viewModelScope.launch(Dispatchers.IO) {
            LegacyStoreMigrator(context.filesDir, repositories, accounts, tokens, preferences).migrate()
            _uiState.update { it.copy(preferences = preferences.load()) }
            refreshRepositoriesInternal()
            val selected = _uiState.value.repositories.firstOrNull {
                it.id == repositories.selectedId()
            } ?: _uiState.value.repositories.firstOrNull()
            if (selected != null) selectRepositoryInternal(selected)
        }
    }

    fun refreshRepositories() = viewModelScope.launch(Dispatchers.IO) {
        refreshRepositoriesInternal()
    }

    private fun refreshRepositoriesInternal() {
        val items = repositories.load()
        _uiState.update { it.copy(repositories = items) }
    }

    fun selectRepository(repository: RepositoryItem) {
        _uiState.update {
            it.copy(selectedRepository = repository, loading = true, error = null, selectedDiff = null, commitFiles = emptyList())
        }
        viewModelScope.launch(Dispatchers.IO) { selectRepositoryInternal(repository) }
    }

    private suspend fun selectRepositoryInternal(repository: RepositoryItem) {
        val generation = ++snapshotGeneration
        try {
            val snapshot = withContext(Dispatchers.IO) {
                withRepositoryLock(repository.path) { git.snapshot(File(repository.path)) }
            }
            if (generation != snapshotGeneration) return
            _uiState.update { state ->
                val updatedRepositories = state.repositories.map { item ->
                    if (item.path == repository.path) snapshot.repository else item
                }
                state.copy(
                    selectedRepository = snapshot.repository,
                    snapshot = snapshot,
                    repositories = updatedRepositories,
                    loading = false,
                    error = null,
                )
            }
            repositories.save(_uiState.value.repositories, snapshot.repository.id)
            maybeAutoFetch(snapshot.repository)
        } catch (error: Exception) {
            if (generation == snapshotGeneration) {
                _uiState.update { it.copy(loading = false, error = errorMessage(error)) }
            }
        }
    }

    fun openLocalRepository(path: String) = runRepositoryAction(path, "Opening repository") {
        val repository = git.open(File(path))
        addRepository(repository)
        repository
    }

    fun createRepository(path: String, defaultBranch: String) = runRepositoryAction(path, "Creating repository") {
        val repository = git.init(File(path), defaultBranch)
        addRepository(repository)
        repository
    }

    fun cloneRepository(url: String, destination: String, token: String? = null) {
        val safeDestination = destination.trim()
        _uiState.update { it.copy(operationInProgress = true, error = null, message = null) }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val repository = withContext(Dispatchers.IO) {
                    withRepositoryLock(safeDestination) {
                    val credential = token?.takeIf { it.isNotBlank() } ?: run {
                        val host = try { URI(url).host } catch (_: Exception) { null }
                        accounts.load().firstOrNull { item ->
                            try { URI(item.endpoint).host.equals(host, ignoreCase = true) } catch (_: Exception) { false }
                        }?.let { tokens.get(it.endpoint) }
                    }
                    git.clone(url, File(safeDestination), credential)
                    }
                }
                addRepository(repository)
                _uiState.update {
                    it.copy(
                        repositories = repositories.load(),
                        selectedRepository = repository,
                        operationInProgress = false,
                        message = "Repository cloned",
                    )
                }
                selectRepository(repository)
            } catch (error: Exception) {
                _uiState.update { it.copy(operationInProgress = false, error = errorMessage(error)) }
            }
        }
    }

    fun removeRepository(repository: RepositoryItem) {
        // Remove only app metadata; repository files are never deleted by this action.
        viewModelScope.launch(Dispatchers.IO) {
            val remaining = repositories.load().filterNot { it.path == repository.path }
            repositories.save(remaining, null)
            repositories.clearSelection()
            _uiState.update {
                it.copy(
                    repositories = remaining,
                    selectedRepository = if (it.selectedRepository?.path == repository.path) null else it.selectedRepository,
                    snapshot = if (it.selectedRepository?.path == repository.path) null else it.snapshot,
                )
            }
        }
    }

    fun stage(path: String, file: String, staged: Boolean) = mutateAndRefresh(path, "Changes updated") {
        git.stage(File(path), file, staged)
    }

    fun stageAll(path: String, staged: Boolean) = mutateAndRefresh(path, "Changes updated") {
        git.stageAll(File(path), staged)
    }

    fun commit(path: String, message: String, authorName: String, authorEmail: String) =
        mutateAndRefresh(path, "Commit created", celebrates = true) {
            git.commit(File(path), message, authorName, authorEmail)
        }

    fun createBranch(path: String, name: String, startPoint: String? = null) =
        mutateAndRefresh(path, "Branch created") { git.createBranch(File(path), name, startPoint) }

    fun createAndSwitchBranch(path: String, name: String, startPoint: String? = null) =
        mutateAndRefresh(path, "Branch created and switched") {
            git.createBranch(File(path), name, startPoint)
            git.switchBranch(File(path), name)
        }

    fun switchBranch(path: String, name: String) = mutateAndRefresh(path, "Branch switched") {
        git.switchBranch(File(path), name)
    }

    fun renameBranch(path: String, oldName: String, newName: String) =
        mutateAndRefresh(path, "Branch renamed") { git.renameBranch(File(path), oldName, newName) }

    fun deleteBranch(path: String, name: String, force: Boolean = false) =
        mutateAndRefresh(path, "Branch deleted") { git.deleteBranch(File(path), name, force) }

    fun fetch(path: String, prune: Boolean = true) = mutateAndRefresh(path, "Fetch complete") {
        git.fetch(File(path), prune)
        lastFetch[path] = System.currentTimeMillis()
    }

    fun pull(path: String, strategy: PullStrategy) = mutateAndRefresh(path, "Pull complete") {
        git.pull(File(path), strategy)
    }

    fun push(path: String, pushTags: Boolean) = mutateAndRefresh(path, "Push complete", celebrates = true) {
        git.push(File(path), pushTags)
    }

    fun loadDiff(path: String, file: String, staged: Boolean = false) {
        val contextLines = _uiState.value.preferences.contextLines
        val generation = snapshotGeneration
        _uiState.update { it.copy(loading = true, error = null) }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val diff = withContext(Dispatchers.IO) { git.diff(File(path), file, staged, contextLines) }
                if (generation == snapshotGeneration) {
                    _uiState.update { it.copy(selectedDiff = diff, loading = false) }
                }
            } catch (error: Exception) {
                if (generation == snapshotGeneration) {
                    _uiState.update { it.copy(loading = false, error = errorMessage(error)) }
                }
            }
        }
    }

    fun loadCommitDiff(path: String, sha: String, file: String) {
        val contextLines = _uiState.value.preferences.contextLines
        val generation = snapshotGeneration
        _uiState.update { it.copy(loading = true, error = null) }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val diff = withContext(Dispatchers.IO) { git.commitDiff(File(path), sha, file, contextLines) }
                if (generation == snapshotGeneration) {
                    _uiState.update { it.copy(selectedDiff = diff, loading = false) }
                }
            } catch (error: Exception) {
                if (generation == snapshotGeneration) {
                    _uiState.update { it.copy(loading = false, error = errorMessage(error)) }
                }
            }
        }
    }

    fun loadCommitDetails(path: String, sha: String) {
        val generation = snapshotGeneration
        _uiState.update { it.copy(loading = true, error = null, selectedDiff = null) }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val files = withContext(Dispatchers.IO) { git.commitFiles(File(path), sha) }
                if (generation == snapshotGeneration) {
                    _uiState.update { it.copy(commitFiles = files, loading = false) }
                }
            } catch (error: Exception) {
                if (generation == snapshotGeneration) {
                    _uiState.update { it.copy(loading = false, error = errorMessage(error)) }
                }
            }
        }
    }

    fun clearCommitDetails() {
        snapshotGeneration += 1
        _uiState.update { it.copy(commitFiles = emptyList(), selectedDiff = null, loading = false) }
    }

    fun clearDiff() {
        // Invalidate in-flight diff requests so an old response cannot repopulate the panel.
        snapshotGeneration += 1
        _uiState.update { it.copy(selectedDiff = null, commitFiles = emptyList(), loading = false) }
    }

    fun authenticate(endpoint: String, token: String) {
        _uiState.update { it.copy(operationInProgress = true, error = null, message = null) }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val normalized = GitHubApi.normalizeEndpoint(endpoint)
                val account = withContext(Dispatchers.IO) { gitHub.authenticate(normalized, token) }
                // Do not update metadata until the encrypted token has been written and read back.
                if (!tokens.migrate(account.endpoint, token)) {
                    throw GitOperationException("Could not secure the account token")
                }
                accounts.upsert(account)
                _uiState.update {
                    it.copy(
                        accounts = accounts.load(),
                        operationInProgress = false,
                        message = "Signed in as ${account.login}",
                    )
                }
            } catch (error: Exception) {
                _uiState.update { it.copy(operationInProgress = false, error = errorMessage(error)) }
            }
        }
    }

    fun removeAccount(endpoint: String) {
        viewModelScope.launch(Dispatchers.IO) {
            tokens.remove(endpoint)
            accounts.remove(endpoint)
            _uiState.update { it.copy(accounts = accounts.load()) }
        }
    }

    fun loadRemoteRepositories() {
        val account = _uiState.value.accounts.firstOrNull() ?: run {
            _uiState.update { it.copy(error = "Connect a GitHub account first") }
            return
        }
        _uiState.update { it.copy(operationInProgress = true, error = null) }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val token = tokens.get(account.endpoint)
                    ?: throw GitOperationException("The saved credential is unavailable; sign in again")
                val remote = withContext(Dispatchers.IO) { gitHub.listRepositories(account.endpoint, token) }
                _uiState.update { it.copy(remoteRepositories = remote, operationInProgress = false) }
            } catch (error: Exception) {
                _uiState.update { it.copy(operationInProgress = false, error = errorMessage(error)) }
            }
        }
    }

    fun loadPullRequests() {
        val repository = _uiState.value.selectedRepository ?: return
        val coordinate = githubCoordinate(repository.remoteUrl) ?: run {
            _uiState.update { it.copy(error = "This repository does not have a GitHub HTTPS remote") }
            return
        }
        val account = accountForRemote(repository.remoteUrl) ?: run {
            _uiState.update { it.copy(error = "Connect the GitHub account for this repository") }
            return
        }
        _uiState.update { it.copy(operationInProgress = true, error = null) }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val token = tokens.get(account.endpoint)
                    ?: throw GitOperationException("The saved credential is unavailable; sign in again")
                val pulls = withContext(Dispatchers.IO) {
                    gitHub.listPullRequests(account.endpoint, token, coordinate.first, coordinate.second)
                }
                _uiState.update { it.copy(pullRequests = pulls, operationInProgress = false) }
            } catch (error: Exception) {
                _uiState.update { it.copy(operationInProgress = false, error = errorMessage(error)) }
            }
        }
    }

    fun loadCheckRuns(sha: String) {
        val repository = _uiState.value.selectedRepository ?: return
        val coordinate = githubCoordinate(repository.remoteUrl) ?: return
        val account = accountForRemote(repository.remoteUrl) ?: return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val token = tokens.get(account.endpoint) ?: return@launch
                val checks = withContext(Dispatchers.IO) {
                    gitHub.listCheckRuns(account.endpoint, token, coordinate.first, coordinate.second, sha)
                }
                _uiState.update { it.copy(checkRuns = checks) }
            } catch (error: Exception) {
                _uiState.update { it.copy(error = errorMessage(error)) }
            }
        }
    }

    fun updatePreferences(transform: (AppPreferences) -> AppPreferences) {
        val updated = transform(_uiState.value.preferences).validated()
        _uiState.update { it.copy(preferences = updated) }
        viewModelScope.launch(Dispatchers.IO) {
            preferenceLock.withLock {
                try {
                    preferences.save(updated)
                } catch (error: Exception) {
                    _uiState.update { state -> state.copy(error = errorMessage(error)) }
                }
            }
        }
    }

    fun resetPreferences() {
        viewModelScope.launch(Dispatchers.IO) {
            preferences.reset()
            _uiState.update { it.copy(preferences = preferences.load()) }
        }
    }

    fun exportPreferences() = viewModelScope.launch(Dispatchers.IO) {
        _exportedPreferences.value = preferences.exportJson()
    }

    fun importPreferences(raw: String) = viewModelScope.launch(Dispatchers.IO) {
        try {
            preferences.importJson(raw)
            _uiState.update { it.copy(preferences = preferences.load(), message = "Preferences imported") }
        } catch (error: Exception) {
            _uiState.update { it.copy(error = errorMessage(error)) }
        }
    }

    fun defaultCloneDirectory(): String {
        val configured = _uiState.value.preferences.cloneLocation
        return if (configured.isBlank()) File(context.filesDir, "repositories").absolutePath else configured
    }

    fun clearMessage() {
        _uiState.update { it.copy(message = null, error = null) }
    }

    private fun addRepository(repository: RepositoryItem) {
        val existing = repositories.load()
        val updated = existing.filterNot { it.path == repository.path } + repository
        repositories.save(updated.sortedByDescending { it.lastOpened }, repository.id)
    }

    private fun <T> mutateAndRefresh(
        path: String,
        successMessage: String,
        celebrates: Boolean = false,
        action: suspend () -> T,
    ) {
        _uiState.update { it.copy(operationInProgress = true, error = null, message = null) }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                withContext(Dispatchers.IO) { withRepositoryLock(path) { action() } }
                val snapshot = git.snapshot(File(path))
                val bump = if (celebrates) 1 else 0
                _uiState.update { state ->
                    if (state.selectedRepository?.path == path) {
                        state.copy(
                            snapshot = snapshot,
                            selectedRepository = snapshot.repository,
                            message = successMessage,
                            celebrations = state.celebrations + bump,
                        )
                    } else state.copy(message = successMessage, celebrations = state.celebrations + bump)
                }
                refreshRepositoriesInternal()
                if (_uiState.value.preferences.operationNotifications) {
                    notifier.operationComplete(successMessage)
                }
            } catch (error: Exception) {
                _uiState.update { it.copy(error = errorMessage(error)) }
            } finally {
                _uiState.update { it.copy(operationInProgress = false) }
            }
        }
    }

    private fun runRepositoryAction(
        path: String,
        message: String,
        action: suspend () -> RepositoryItem,
    ) {
        _uiState.update { it.copy(operationInProgress = true, error = null, message = null) }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val repository = withContext(Dispatchers.IO) { withRepositoryLock(path) { action() } }
                _uiState.update {
                    it.copy(
                        repositories = repositories.load(),
                        selectedRepository = repository,
                        operationInProgress = false,
                        message = message,
                    )
                }
                selectRepository(repository)
            } catch (error: Exception) {
                _uiState.update { it.copy(operationInProgress = false, error = errorMessage(error)) }
            }
        }
    }

    private fun lock(path: String): Mutex = locks.getOrPut(path) { Mutex() }

    private suspend fun <T> withRepositoryLock(path: String, action: suspend () -> T): T {
        val mutex = lock(path)
        mutex.lock()
        try {
            return action()
        } finally {
            mutex.unlock()
        }
    }

    override fun onCleared() {
        git.close()
        super.onCleared()
    }

    private fun maybeAutoFetch(repository: RepositoryItem) {
        val interval = _uiState.value.preferences.autoFetchIntervalMinutes
        if (interval <= 0 || repository.remoteUrl == null) return
        val previous = lastFetch[repository.path] ?: 0L
        if (System.currentTimeMillis() - previous < interval * 60_000L) return
        lastFetch[repository.path] = System.currentTimeMillis()
        fetch(repository.path, _uiState.value.preferences.pruneStaleBranches)
    }

    private fun accountForRemote(remote: String?): AccountItem? {
        if (remote == null) return null
        val host = try { URI(remote).host } catch (_: Exception) { null } ?: return null
        return _uiState.value.accounts.firstOrNull { account ->
            try { URI(account.endpoint).host.equals(host, ignoreCase = true) } catch (_: Exception) { false }
        }
    }

    private fun githubCoordinate(remote: String?): Pair<String, String>? {
        if (remote == null) return null
        val uri = try { URI(remote) } catch (_: Exception) { return null }
        if (uri.scheme != "https") return null
        val parts = uri.path.trim('/').removeSuffix(".git").split('/')
        if (parts.size != 2 || parts.any { it.isBlank() }) return null
        return parts[0] to parts[1]
    }

    private fun errorMessage(error: Exception): String = when (error) {
        is GitOperationException -> error.message ?: "Git operation failed"
        is IllegalArgumentException -> error.message ?: "Invalid input"
        else -> "The operation could not be completed. Check the repository, network, and credentials."
    }
}

/** Small framework-only notifier; no background service or periodic job is created. */
class OperationNotifier(private val context: android.content.Context) {
    fun operationComplete(message: String) {
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) return
        val manager = context.getSystemService(android.app.NotificationManager::class.java) ?: return
        val channel = android.app.NotificationChannel(
            CHANNEL_ID,
            "Git operations",
            android.app.NotificationManager.IMPORTANCE_LOW,
        )
        manager.createNotificationChannel(channel)
        val notification = android.app.Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle("flessan/desktop")
            .setContentText(message)
            .setAutoCancel(true)
            .build()
        manager.notify(System.currentTimeMillis().toInt(), notification)
    }

    companion object {
        private const val CHANNEL_ID = "git_operations"
    }
}
