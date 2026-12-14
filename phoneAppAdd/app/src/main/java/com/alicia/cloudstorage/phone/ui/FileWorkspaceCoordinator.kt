package com.alicia.cloudstorage.phone.ui

import com.alicia.cloudstorage.phone.data.AliciaRepository
import com.alicia.cloudstorage.phone.data.ApiException
import com.alicia.cloudstorage.phone.data.AppTab
import com.alicia.cloudstorage.phone.data.FolderCrumb
import com.alicia.cloudstorage.phone.data.StorageFileCategory
import com.alicia.cloudstorage.phone.data.StorageNode
import com.alicia.cloudstorage.phone.data.StorageNodeFilter
import com.alicia.cloudstorage.phone.data.StorageNodeType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch

/** Owns the file/trash workspace: queries, cache, selection and mutations share one request lifecycle. */
internal class FileWorkspaceCoordinator(
    private val repository: AliciaRepository,
    private val scope: CoroutineScope,
    private val _uiState: MutableStateFlow<AppUiState>,
    private val authenticatedSession: () -> AuthSession?,
    private val isSessionCurrent: (AuthSession) -> Boolean,
    private val emitMessage: (String) -> Unit,
    private val onError: (Throwable, Boolean) -> Unit,
    private val refreshHome: () -> Unit,
    private val syncCurrentUser: () -> Unit,
    private val refreshAfterMutation: (Boolean, Boolean) -> Unit,
    private val previewFile: (StorageNode) -> Unit,
    private val openShareFromSearchInput: (String) -> Boolean,
) {
    private val uiState get() = _uiState
    private val fileDirectoryCache = mutableMapOf<Long?, CachedDirectory>()
    private val fileMutations = mutableMapOf<FileMutationScope, FileMutationContext>()
    private var filesViewGeneration = 0L
    private var trashViewGeneration = 0L
    private var filesSelectionGeneration = 0L
    private var trashSelectionGeneration = 0L
    private var observedFileQuery = _uiState.value.files.fileQueryIdentity()
    private var observedTrashQuery = _uiState.value.trash.trashQueryIdentity()
    private var moveTargetRequestGeneration = 0L
    private var moveTargetJob: Job? = null
    private var renameRequestGeneration = 0L
    private var fileRefreshJob: Job? = null
    private var fileRefreshGeneration = 0L
    private var trashRefreshJob: Job? = null
    private var trashRefreshGeneration = 0L

    fun invalidateCache() = fileDirectoryCache.clear()

    fun clearMutations() = fileMutations.clear()

    fun invalidate() {
        fileMutations.clear()
        renameRequestGeneration += 1L
        cancelMoveTargetRequest()
        cancelFileRequest()
        trashRefreshGeneration += 1L
        trashRefreshJob?.cancel()
        trashRefreshJob = null
    }

    private fun AuthSession.isCurrent() = isSessionCurrent(this)
    private fun handleError(error: Throwable, emitUserMessage: Boolean = true) = onError(error, emitUserMessage)

    fun updateFileKeyword(value: String) {
        val files = uiState.value.files
        val globalFileSearch = files.fileQueryIdentity().isGlobalFileSearch
        val shouldExitSearch = value.isBlank() && files.submittedKeyword.isNotBlank() && !globalFileSearch
        _uiState.update { state ->
            state.copy(files = state.files.copy(keyword = value, highlightedNodeId = null))
        }
        if (shouldExitSearch) {
            clearFileSearch()
        }
    }

    fun updateTrashKeyword(value: String) {
        val shouldExitSearch = value.isBlank() && uiState.value.trash.submittedKeyword.isNotBlank()
        _uiState.update { state -> state.copy(trash = state.trash.copy(keyword = value)) }
        if (shouldExitSearch) {
            clearTrashSearch()
        }
    }

    fun clearFileSearch() {
        val files = uiState.value.files
        val hadSubmittedSearch = files.submittedKeyword.isNotBlank()
        if (!hadSubmittedSearch && files.keyword.isBlank()) {
            return
        }

        if (hadSubmittedSearch) invalidateFileViewOperations(false)
        val cachedItems = if (files.category == null && files.filter == StorageNodeFilter.ALL) {
            fileDirectoryCache[files.currentFolderId]
        } else {
            null
        }
        _uiState.update { state ->
            state.copy(files = state.files.clearSearch(cachedItems, hadSubmittedSearch))
        }
        if (hadSubmittedSearch) {
            refreshFiles(forceLoading = false)
        }
    }

    fun clearTrashSearch() {
        val trash = uiState.value.trash
        val hadSubmittedSearch = trash.submittedKeyword.isNotBlank()
        if (!hadSubmittedSearch && trash.keyword.isBlank()) return
        if (hadSubmittedSearch) invalidateFileViewOperations(true)
        _uiState.update { state ->
            val cleared = state.trash.copy(keyword = "", submittedKeyword = "", selectedNodeIds = emptySet())
            state.copy(trash = if (hadSubmittedSearch) cleared.restartQuery() else cleared)
        }
        if (hadSubmittedSearch) refreshTrash(forceLoading = false)
    }

    internal fun applyFileFilterSelection(selection: FileFilterSelection) {
        val normalized = selection.normalized(trashMode = false)
        val current = uiState.value.files
        if (current.category == normalized.category && current.filter == normalized.nodeFilter) {
            return
        }
        invalidateFileViewOperations(false)
        val categoryChanged = current.category != normalized.category
        val nextSearchScope = nextFileFilterSearchScope(
            currentScope = current.searchScope,
            currentCategory = current.category,
            nextCategory = normalized.category,
        )
        _uiState.update { state ->
            state.copy(
                files = state.files.copy(
                    filter = normalized.nodeFilter,
                    category = normalized.category,
                    currentFolderId = if (categoryChanged) null else state.files.currentFolderId,
                    breadcrumbs = if (categoryChanged) defaultBreadCrumbs else state.files.breadcrumbs,
                    searchScope = nextSearchScope,
                    selectedNodeIds = emptySet(),
                    highlightedNodeId = null,
                ).restartQuery(),
            )
        }
        fileDirectoryCache.clear()
        refreshFiles(forceLoading = true)
    }

    fun applyFileCategory(category: StorageFileCategory?) {
        _uiState.update { state ->
            state.copy(
                selectedTab = AppTab.FILES,
                files = state.files.copy(
                    category = category,
                    filter = if (category == null) StorageNodeFilter.ALL else StorageNodeFilter.FILE,
                    currentFolderId = null,
                    breadcrumbs = defaultBreadCrumbs,
                    keyword = "",
                    submittedKeyword = "",
                    searchScope = if (category == null) FileSearchScope.CURRENT_FOLDER else FileSearchScope.GLOBAL,
                    selectedNodeIds = emptySet(),
                    highlightedNodeId = null,
                ).restartQuery(),
            )
        }
        fileDirectoryCache.clear()
        refreshFiles(forceLoading = true)
    }

    internal fun applyFileSort(isTrashMode: Boolean, mode: FileSortMode) {
        val current = if (isTrashMode) uiState.value.trash else uiState.value.files
        if (current.sortMode == mode) return
        invalidateFileViewOperations(isTrashMode)
        updateExplorerState(isTrashMode) { it.copy(sortMode = mode).restartQuery() }
        if (isTrashMode) {
            refreshTrash(forceLoading = true)
        } else {
            fileDirectoryCache.clear()
            refreshFiles(forceLoading = true)
        }
    }

    fun applyTrashFilter(filter: StorageNodeFilter) {
        if (uiState.value.trash.filter == filter) {
            return
        }
        invalidateFileViewOperations(true)
        _uiState.update { state -> state.copy(trash = state.trash.copy(filter = filter).restartQuery()) }
        refreshTrash(forceLoading = true)
    }

    fun submitFileSearch() {
        val normalizedKeyword = uiState.value.files.keyword.trim()
        if (openShareFromSearchInput(normalizedKeyword)) {
            clearFileSearch()
            return
        }
        if (normalizedKeyword.isBlank()) {
            clearFileSearch()
            return
        }
        invalidateFileViewOperations(false)
        _uiState.update { state -> state.copy(files = state.files.startSearch(normalizedKeyword)) }
        refreshFiles(forceLoading = true)
    }

    fun submitHomeFileSearch(keyword: String) {
        val normalized = keyword.trim()
        if (normalized.isEmpty() || openShareFromSearchInput(normalized)) return
        invalidateFileViewOperations(false)
        _uiState.update { state ->
            state.copy(
                selectedTab = AppTab.FILES,
                files = state.files.copy(
                    currentFolderId = null,
                    breadcrumbs = defaultBreadCrumbs,
                    category = null,
                    filter = StorageNodeFilter.ALL,
                    searchScope = FileSearchScope.GLOBAL,
                    keyword = normalized,
                ).startSearch(normalized),
            )
        }
        refreshFiles(forceLoading = true)
    }

    fun submitTrashSearch() {
        val normalizedKeyword = uiState.value.trash.keyword.trim()
        if (openShareFromSearchInput(normalizedKeyword)) {
            clearTrashSearch()
            return
        }
        if (normalizedKeyword.isBlank()) {
            clearTrashSearch()
            return
        }
        invalidateFileViewOperations(true)
        _uiState.update { state ->
            state.copy(trash = state.trash.copy(submittedKeyword = normalizedKeyword).restartQuery())
        }
        refreshTrash(forceLoading = true)
    }

    fun toggleNodeSelection(isTrashMode: Boolean, nodeId: Long) {
        if (isTrashMode) trashSelectionGeneration += 1L else filesSelectionGeneration += 1L
        updateExplorerState(isTrashMode) { explorer ->
            val nextSelection = explorer.selectedNodeIds.toMutableSet().apply {
                if (!add(nodeId)) {
                    remove(nodeId)
                }
            }
            explorer.copy(
                selectedNodeIds = nextSelection,
                highlightedNodeId = if (isTrashMode) explorer.highlightedNodeId else null,
            )
        }
    }

    fun clearNodeSelection(isTrashMode: Boolean) {
        if (isTrashMode) trashSelectionGeneration += 1L else filesSelectionGeneration += 1L
        updateExplorerState(isTrashMode) { explorer ->
            explorer.copy(
                selectedNodeIds = emptySet(),
                highlightedNodeId = if (isTrashMode) explorer.highlightedNodeId else null,
            )
        }
    }

    fun selectAllVisibleNodes(isTrashMode: Boolean) {
        if (isTrashMode) trashSelectionGeneration += 1L else filesSelectionGeneration += 1L
        updateExplorerState(isTrashMode) { explorer ->
            explorer.copy(
                selectedNodeIds = explorer.items.mapTo(linkedSetOf()) { it.id },
                highlightedNodeId = if (isTrashMode) explorer.highlightedNodeId else null,
            )
        }
    }

    fun beginSelectedNodeRename() {
        observeFileMutationView(false)
        val files = uiState.value.files
        val selectedId = files.selectedNodeIds.singleOrNull()
        val target = selectedId?.let { id -> files.items.firstOrNull { node -> node.id == id } }
        if (target == null) {
            emitMessage("请只选择一个要重命名的文件或文件夹。")
            return
        }

        renameRequestGeneration += 1L
        _uiState.update { state ->
            state.copy(
                files = state.files.copy(
                    renameTarget = target,
                    renameSubmitting = false,
                    renameError = null,
                ),
            )
        }
    }

    fun dismissNodeRename() {
        if (uiState.value.files.renameSubmitting) return
        renameRequestGeneration += 1L
        _uiState.update { state ->
            state.copy(
                files = state.files.copy(
                    renameTarget = null,
                    renameError = null,
                ),
            )
        }
    }

    fun renameSelectedNode(rawName: String) {
        val session = authenticatedSession() ?: return
        val target = uiState.value.files.renameTarget ?: return
        val validation = validateNodeName(rawName, target.name)
        if (!validation.isValid) {
            _uiState.update { state ->
                state.copy(files = state.files.copy(renameError = validation.errorMessage))
            }
            return
        }
        if (uiState.value.files.renameSubmitting) return

        val generation = ++renameRequestGeneration
        val query = uiState.value.files.fileQueryIdentity()
        val selection = uiState.value.files.selectedNodeIds
        fun isCurrent() = session.isCurrent() && generation == renameRequestGeneration &&
            uiState.value.files.renameTarget?.id == target.id && uiState.value.files.fileQueryIdentity() == query
        scope.launch {
            _uiState.update { state ->
                state.copy(
                    files = state.files.copy(
                        renameSubmitting = true,
                        renameError = null,
                    ),
                )
            }

            try {
                val renamedNode = repository.renameNode(
                    baseUrl = session.baseUrl,
                    token = session.token,
                    nodeId = target.id,
                    name = validation.normalizedName,
                )
                if (!session.isCurrent()) return@launch
                fileDirectoryCache.clear()
                if (!isCurrent()) {
                    refreshHome()
                    return@launch
                }

                _uiState.update { state ->
                    state.copy(
                        home = state.home.copy(
                            recentNodes = state.home.recentNodes.replaceNode(renamedNode),
                        ),
                        files = state.files.copy(
                            items = state.files.items.replaceNode(renamedNode),
                            breadcrumbs = state.files.breadcrumbs.map { crumb ->
                                if (crumb.id == renamedNode.id) crumb.copy(label = renamedNode.name) else crumb
                            },
                            selectedNodeIds = if (state.files.selectedNodeIds == selection) emptySet() else state.files.selectedNodeIds,
                            renameTarget = null,
                            renameSubmitting = false,
                            renameError = null,
                        ),
                    )
                }
                fileDirectoryCache.clear()
                emitMessage("已重命名为：${renamedNode.name}")
                refreshHome()
                refreshFiles(forceLoading = false)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                if (!isCurrent()) return@launch
                if (error is ApiException && error.status == 401) {
                    handleError(error)
                    return@launch
                }
                if (isCurrent()) {
                    _uiState.update { state ->
                        state.copy(
                            files = state.files.copy(
                                renameSubmitting = false,
                                renameError = error.mobileReadableMessage(),
                            ),
                        )
                    }
                }
            }
        }
    }

    fun revealNodeInFiles(node: StorageNode) {
        val currentFiles = uiState.value.files
        val targetFolderId = node.parentId
        val sameFolder = currentFiles.currentFolderId == targetFolderId
        invalidateFileViewOperations(false)
        cancelFileRequest()
        val cached = fileDirectoryCache[targetFolderId]?.takeIf { currentFiles.filter == StorageNodeFilter.ALL }
        _uiState.update { state ->
            val nextBreadcrumbs = resolveRevealBreadcrumbs(
                current = state.files.breadcrumbs,
                targetFolderId = targetFolderId,
            )
            state.copy(
                selectedTab = AppTab.FILES,
                files = state.files.browseDirectory(targetFolderId, nextBreadcrumbs, cached, highlight = node.id),
            )
        }

        if (!sameFolder || cached == null) {
            refreshFiles(forceLoading = false)
        }
    }

    fun openFolderFromAssistant(folderId: Long?, folderName: String) {
        val session = authenticatedSession() ?: return
        val files = uiState.value.files
        invalidateFileViewOperations(false)
        cancelFileRequest()
        val cached = fileDirectoryCache[folderId]?.takeIf { files.filter == StorageNodeFilter.ALL }
        _uiState.update { state ->
            state.copy(
                selectedTab = AppTab.FILES,
                files = state.files.browseDirectory(
                    folderId = folderId,
                    crumbs = if (folderId == null) {
                        defaultBreadCrumbs
                    } else {
                        defaultBreadCrumbs + FolderCrumb(id = folderId, label = folderName)
                    },
                    cached = cached,
                ),
            )
        }
        if (cached == null) {
            refreshFiles(forceLoading = false)
        }

        if (folderId == null) {
            return
        }
        scope.launch {
            runCatching {
                repository.fetchFolders(session.baseUrl, session.token)
            }.onSuccess { folders ->
                _uiState.update { state ->
                    if (state.files.currentFolderId == folderId) {
                        state.copy(
                            files = state.files.copy(
                                breadcrumbs = resolveFolderBreadcrumbs(folders, folderId, folderName),
                            ),
                        )
                    } else {
                        state
                    }
                }
            }
        }
    }

    fun openParentFolderFromAssistant() {
        val breadcrumbs = uiState.value.files.breadcrumbs
        val target = breadcrumbs.getOrNull((breadcrumbs.lastIndex - 1).coerceAtLeast(0))
            ?: defaultBreadCrumbs.first()
        openFolderFromAssistant(target.id, target.label)
    }

    fun loadMoveTargets() {
        val session = authenticatedSession() ?: return

        cancelMoveTargetRequest()
        val generation = moveTargetRequestGeneration
        fun isCurrent() = generation == moveTargetRequestGeneration && session.isCurrent()
        moveTargetJob = scope.launch {
            _uiState.update { state ->
                state.copy(
                    files = state.files.copy(
                        moveTargetLoading = true,
                    ),
                )
            }

            try {
                val folders = repository.fetchFolders(session.baseUrl, session.token)
                    .sortedBy { it.name.lowercase() }
                if (!isCurrent()) return@launch
                _uiState.update { state ->
                    state.copy(
                        files = state.files.copy(
                            moveTargetLoading = false,
                            moveTargetFolders = folders,
                        ),
                    )
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                if (!isCurrent()) return@launch
                _uiState.update { state ->
                    state.copy(files = state.files.copy(moveTargetLoading = false))
                }
                handleError(error)
            } finally {
                if (generation == moveTargetRequestGeneration) moveTargetJob = null
            }
        }
    }

    fun closeMoveTargets() {
        cancelMoveTargetRequest()
        _uiState.update { it.copy(files = it.files.copy(moveTargetLoading = false)) }
    }

    private fun cancelMoveTargetRequest() {
        moveTargetRequestGeneration += 1L
        moveTargetJob?.cancel()
        moveTargetJob = null
    }

    fun openNode(node: StorageNode) {
        if (node.type != StorageNodeType.FOLDER) {
            previewFile(node)
            return
        }

        invalidateFileViewOperations(false)
        _uiState.update { state ->
            state.copy(
                files = state.files.browseDirectory(
                    folderId = node.id,
                    crumbs = state.files.breadcrumbs + FolderCrumb(id = node.id, label = node.name),
                ),
            )
        }
        refreshFiles(forceLoading = false)
    }

    fun jumpToCrumb(index: Int) {
        val current = uiState.value.files.breadcrumbs
        if (index !in current.indices) {
            return
        }

        if (index == current.lastIndex) {
            return
        }

        val target = current[index]
        invalidateFileViewOperations(false)
        cancelFileRequest()
        val cached = fileDirectoryCache[target.id]?.takeIf { uiState.value.files.filter == StorageNodeFilter.ALL }
        _uiState.update { state ->
            state.copy(
                files = state.files.browseDirectory(target.id, current.take(index + 1), cached),
            )
        }

        if (cached == null) {
            refreshFiles(forceLoading = false)
        }
    }

    private fun mutationQuery(trash: Boolean): Any =
        if (trash) uiState.value.trash.trashQueryIdentity() else uiState.value.files.fileQueryIdentity()

    private fun mutationViewGeneration(trash: Boolean): Long =
        if (trash) trashViewGeneration else filesViewGeneration

    private fun mutationSelectionGeneration(trash: Boolean): Long =
        if (trash) trashSelectionGeneration else filesSelectionGeneration

    private fun invalidateFileViewOperations(trash: Boolean) {
        fileMutations.keys.removeAll { it.trash == trash }
        if (trash) {
            trashViewGeneration += 1L
            trashSelectionGeneration += 1L
            _uiState.update { it.copy(trash = it.trash.copy(isBatchActing = false, actionNodeId = null)) }
        } else {
            filesViewGeneration += 1L
            filesSelectionGeneration += 1L
            renameRequestGeneration += 1L
            cancelMoveTargetRequest()
            _uiState.update { it.copy(files = it.files.copy(
                isCreatingFolder = false, isBatchActing = false, actionNodeId = null,
                renameTarget = null, renameSubmitting = false, renameError = null, moveTargetLoading = false,
            )) }
        }
    }

    private fun observeFileMutationView(trash: Boolean) {
        if (trash) {
            val query = uiState.value.trash.trashQueryIdentity()
            if (query != observedTrashQuery) {
                invalidateFileViewOperations(true)
                observedTrashQuery = query
            }
        } else {
            val query = uiState.value.files.fileQueryIdentity()
            if (query != observedFileQuery) {
                invalidateFileViewOperations(false)
                observedFileQuery = query
            }
        }
    }

    private fun FileMutationContext.isCurrentView(): Boolean = session.isCurrent() &&
        viewGeneration == mutationViewGeneration(scope.trash) && query == mutationQuery(scope.trash)

    private fun FileMutationContext.isCurrentInteraction(): Boolean =
        (!scope.batch || selectionGeneration == mutationSelectionGeneration(scope.trash)) &&
            (!pickerScoped || pickerGeneration == moveTargetRequestGeneration)

    private fun beginFileMutation(
        scope: FileMutationScope, session: AuthSession, nodeId: Long?, pickerScoped: Boolean = false,
    ): FileMutationContext? {
        observeFileMutationView(scope.trash)
        val active = fileMutations[scope]
        if (active != null && active.isCurrentView() && active.nodeId == nodeId && active.isCurrentInteraction()) return null
        return FileMutationContext(scope, session, mutationQuery(scope.trash), mutationViewGeneration(scope.trash),
            mutationSelectionGeneration(scope.trash), nodeId, moveTargetRequestGeneration, pickerScoped).also {
            fileMutations[scope] = it
        }
    }

    private fun finishFileMutationBusy(request: FileMutationContext, clearSelection: Boolean) {
        _uiState.update { state ->
            when (request.scope) {
                FileMutationScope.CREATE -> state.copy(files = state.files.copy(isCreatingFolder = false))
                FileMutationScope.FILES_BATCH -> state.copy(files = state.files.copy(isBatchActing = false,
                    selectedNodeIds = if (clearSelection) emptySet() else state.files.selectedNodeIds))
                FileMutationScope.TRASH_BATCH -> state.copy(trash = state.trash.copy(isBatchActing = false,
                    selectedNodeIds = if (clearSelection) emptySet() else state.trash.selectedNodeIds))
                FileMutationScope.FILES_ITEM -> state.copy(files = state.files.copy(actionNodeId =
                    if (state.files.actionNodeId == request.nodeId) null else state.files.actionNodeId))
                FileMutationScope.TRASH_ITEM -> state.copy(trash = state.trash.copy(actionNodeId =
                    if (state.trash.actionNodeId == request.nodeId) null else state.trash.actionNodeId))
            }
        }
    }

    private fun completeFileMutation(
        request: FileMutationContext, refreshFiles: Boolean, refreshTrash: Boolean, message: String,
        onSuccess: () -> Unit = {}, callbackAfterRefresh: Boolean = false, guardPicker: Boolean = false,
    ) {
        if (!request.session.isCurrent()) return
        // The server write is committed; invalidate this account's cache even after leaving its view.
        fileDirectoryCache.clear()
        val owned = fileMutations[request.scope] === request && request.isCurrentView()
        if (fileMutations[request.scope] === request) fileMutations.remove(request.scope)
        if (!owned) {
            refreshHome()
            return
        }
        val interactionCurrent = request.isCurrentInteraction() && (!guardPicker || request.pickerGeneration == moveTargetRequestGeneration)
        finishFileMutationBusy(request, clearSelection = interactionCurrent && request.scope.batch)
        if (!interactionCurrent) {
            syncCurrentUser()
            refreshHome()
            return
        }
        emitMessage(message)
        if (!callbackAfterRefresh) onSuccess()
        refreshAfterMutation(refreshFiles, refreshTrash)
        if (callbackAfterRefresh) onSuccess()
    }

    private fun failFileMutation(request: FileMutationContext, error: Throwable) {
        if (fileMutations[request.scope] !== request || !request.isCurrentView()) return
        fileMutations.remove(request.scope)
        finishFileMutationBusy(request, clearSelection = false)
        if (request.isCurrentInteraction()) handleError(error)
    }

    fun createFolder(
        folderName: String,
        onSuccess: () -> Unit = {},
    ) {
        val session = authenticatedSession() ?: return
        val validation = validateNodeName(folderName)

        if (!validation.isValid) {
            emitMessage(validation.errorMessage ?: "请输入文件夹名称。")
            return
        }

        val parentId = uiState.value.files.currentFolderId
        val request = beginFileMutation(FileMutationScope.CREATE, session, null) ?: return

        scope.launch {
            _uiState.update { state ->
                state.copy(files = state.files.copy(isCreatingFolder = true))
            }

            runCatching {
                repository.createFolder(
                    baseUrl = session.baseUrl,
                    token = session.token,
                    parentId = parentId,
                    folderName = validation.normalizedName,
                )
            }.onSuccess {
                completeFileMutation(request, true, false, "已创建文件夹：${validation.normalizedName}",
                    onSuccess = onSuccess, callbackAfterRefresh = true, guardPicker = false)
            }.onFailure { error ->
                if (error is CancellationException) throw error
                failFileMutation(request, error)
            }
        }
    }

    fun moveSelectedNodes(parentId: Long?, onSuccess: () -> Unit = {}) {
        val session = authenticatedSession() ?: return
        val selection = validateBatchNodeIds(uiState.value.files.selectedNodeIds, "请先选择要移动的文件。")

        if (!selection.isValid) {
            emitMessage(selection.errorMessage ?: "请先选择要移动的文件。")
            return
        }
        val selectedIds = selection.nodeIds

        val request = beginFileMutation(FileMutationScope.FILES_BATCH, session, null, pickerScoped = true) ?: return

        scope.launch {
            _uiState.update { state ->
                state.copy(files = state.files.copy(isBatchActing = true))
            }

            runCatching {
                repository.moveNodes(
                    baseUrl = session.baseUrl,
                    token = session.token,
                    nodeIds = selectedIds,
                    parentId = parentId,
                )
            }.onSuccess {
                completeFileMutation(request, true, false, if (selectedIds.size == 1) "移动成功。" else "已移动 ${selectedIds.size} 项。",
                    onSuccess = onSuccess, callbackAfterRefresh = false, guardPicker = true)
            }.onFailure { error ->
                if (error is CancellationException) throw error
                failFileMutation(request, error)
            }
        }
    }

    fun moveSelectedNodesToTrash() {
        val session = authenticatedSession() ?: return
        val selection = validateBatchNodeIds(uiState.value.files.selectedNodeIds, "请先选择要删除的文件。")

        if (!selection.isValid) {
            emitMessage(selection.errorMessage ?: "请先选择要删除的文件。")
            return
        }
        val selectedIds = selection.nodeIds

        val request = beginFileMutation(FileMutationScope.FILES_BATCH, session, null) ?: return

        scope.launch {
            _uiState.update { state ->
                state.copy(files = state.files.copy(isBatchActing = true))
            }

            runCatching {
                repository.moveNodesToTrash(
                    baseUrl = session.baseUrl,
                    token = session.token,
                    nodeIds = selectedIds,
                )
            }.onSuccess {
                completeFileMutation(request, true, true, if (selectedIds.size == 1) "已移入回收站。" else "已移入回收站 ${selectedIds.size} 项。",
                    onSuccess = {}, callbackAfterRefresh = false, guardPicker = false)
            }.onFailure { error ->
                if (error is CancellationException) throw error
                failFileMutation(request, error)
            }
        }
    }

    fun restoreSelectedNodes() {
        val session = authenticatedSession() ?: return
        val selection = validateBatchNodeIds(uiState.value.trash.selectedNodeIds, "请先选择要恢复的文件。")

        if (!selection.isValid) {
            emitMessage(selection.errorMessage ?: "请先选择要恢复的文件。")
            return
        }
        val selectedIds = selection.nodeIds

        val request = beginFileMutation(FileMutationScope.TRASH_BATCH, session, null) ?: return

        scope.launch {
            _uiState.update { state ->
                state.copy(trash = state.trash.copy(isBatchActing = true))
            }

            runCatching {
                repository.restoreNodes(
                    baseUrl = session.baseUrl,
                    token = session.token,
                    nodeIds = selectedIds,
                )
            }.onSuccess {
                completeFileMutation(request, true, true, if (selectedIds.size == 1) "恢复成功。" else "已恢复 ${selectedIds.size} 项。",
                    onSuccess = {}, callbackAfterRefresh = false, guardPicker = false)
            }.onFailure { error ->
                if (error is CancellationException) throw error
                failFileMutation(request, error)
            }
        }
    }

    fun permanentlyDeleteSelectedNodes() {
        val session = authenticatedSession() ?: return
        val selection = validateBatchNodeIds(uiState.value.trash.selectedNodeIds, "请先选择要彻底删除的文件。")

        if (!selection.isValid) {
            emitMessage(selection.errorMessage ?: "请先选择要彻底删除的文件。")
            return
        }
        val selectedIds = selection.nodeIds

        val request = beginFileMutation(FileMutationScope.TRASH_BATCH, session, null) ?: return

        scope.launch {
            _uiState.update { state ->
                state.copy(trash = state.trash.copy(isBatchActing = true))
            }

            runCatching {
                repository.permanentlyDeleteNodes(
                    baseUrl = session.baseUrl,
                    token = session.token,
                    nodeIds = selectedIds,
                )
            }.onSuccess {
                completeFileMutation(request, false, true, if (selectedIds.size == 1) "已彻底删除。" else "已彻底删除 ${selectedIds.size} 项。",
                    onSuccess = {}, callbackAfterRefresh = false, guardPicker = false)
            }.onFailure { error ->
                if (error is CancellationException) throw error
                failFileMutation(request, error)
            }
        }
    }

    fun moveNodeToTrash(node: StorageNode) {
        val session = authenticatedSession() ?: return

        val request = beginFileMutation(FileMutationScope.FILES_ITEM, session, node.id) ?: return

        scope.launch {
            _uiState.update { state ->
                state.copy(files = state.files.copy(actionNodeId = node.id))
            }

            runCatching {
                repository.moveNodeToTrash(
                    baseUrl = session.baseUrl,
                    token = session.token,
                    nodeId = node.id,
                )
            }.onSuccess {
                completeFileMutation(request, true, true, "已移入回收站：${node.name}",
                    onSuccess = {}, callbackAfterRefresh = false, guardPicker = false)
            }.onFailure { error ->
                if (error is CancellationException) throw error
                failFileMutation(request, error)
            }
        }
    }

    fun restoreNode(node: StorageNode) {
        val session = authenticatedSession() ?: return

        val request = beginFileMutation(FileMutationScope.TRASH_ITEM, session, node.id) ?: return

        scope.launch {
            _uiState.update { state ->
                state.copy(trash = state.trash.copy(actionNodeId = node.id))
            }

            runCatching {
                repository.restoreNode(
                    baseUrl = session.baseUrl,
                    token = session.token,
                    nodeId = node.id,
                )
            }.onSuccess {
                completeFileMutation(request, true, true, "已恢复：${node.name}",
                    onSuccess = {}, callbackAfterRefresh = false, guardPicker = false)
            }.onFailure { error ->
                if (error is CancellationException) throw error
                failFileMutation(request, error)
            }
        }
    }

    fun permanentlyDeleteNode(node: StorageNode) {
        val session = authenticatedSession() ?: return

        val request = beginFileMutation(FileMutationScope.TRASH_ITEM, session, node.id) ?: return

        scope.launch {
            _uiState.update { state ->
                state.copy(trash = state.trash.copy(actionNodeId = node.id))
            }

            runCatching {
                repository.permanentlyDeleteNode(
                    baseUrl = session.baseUrl,
                    token = session.token,
                    nodeId = node.id,
                )
            }.onSuccess {
                completeFileMutation(request, false, true, "已彻底删除：${node.name}",
                    onSuccess = {}, callbackAfterRefresh = false, guardPicker = false)
            }.onFailure { error ->
                if (error is CancellationException) throw error
                failFileMutation(request, error)
            }
        }
    }

    fun refreshFilesIfNeeded() {
        if (!uiState.value.files.hasLoadedFolder && !uiState.value.files.loading) {
            refreshFiles(forceLoading = true)
        }
    }

    fun refreshTrashIfNeeded() {
        if (!uiState.value.trash.hasLoadedFolder && !uiState.value.trash.loading) {
            refreshTrash(forceLoading = true)
        }
    }

    private fun cancelFileRequest() {
        fileRefreshGeneration += 1L
        fileRefreshJob?.cancel()
        fileRefreshJob = null
    }

    fun loadMoreFiles() {
        val files = uiState.value.files
        val next = files.paging.nextPage ?: return
        if (fileRefreshJob?.isActive == true) return
        refreshFiles(forceLoading = false, pageNumber = next)
    }

    fun refreshFiles(forceLoading: Boolean, pageNumber: Int = 1) {
        val session = authenticatedSession() ?: return
        observeFileMutationView(false)
        val files = uiState.value.files
        cancelFileRequest()
        val generation = fileRefreshGeneration
        val query = files.fileQueryIdentity()
        val append = pageNumber > 1
        fun isCurrent() = generation == fileRefreshGeneration && session.isCurrent() &&
            uiState.value.files.fileQueryIdentity() == query

        _uiState.update { state ->
            state.copy(files = state.files.copy(
                loading = forceLoading || state.files.loading,
                error = null,
                paging = if (append) state.files.paging.copy(nextPage = pageNumber, loading = true, error = null) else DirectoryPaging(),
            ))
        }
        fileRefreshJob = scope.launch {
            try {
                val page = repository.fetchStorageNodes(
                    baseUrl = session.baseUrl,
                    token = session.token,
                    parentId = query.parentId,
                    keyword = query.keyword,
                    filter = query.requestFilter,
                    recursive = query.recursive,
                    category = query.category,
                    page = pageNumber,
                    sortBy = query.sortMode.serverSort().field,
                    sortDirection = query.sortMode.serverSort().direction,
                )
                if (!isCurrent()) return@launch
                check(page.page == pageNumber) { "返回的文件列表页码不匹配，请重试。" }
                check(page.sortBy == query.sortMode.serverSort().field &&
                    page.sortDirection.equals(query.sortMode.serverSort().direction, ignoreCase = true)) {
                    "返回的文件排序不匹配，请重试。"
                }
                val updated = _uiState.updateAndGet { state ->
                    state.copy(files = state.files.withFilePage(page))
                }.files
                if (updated.fileQueryIdentity().canPopulateDirectoryCache) {
                    fileDirectoryCache[updated.currentFolderId] = CachedDirectory(updated.items, updated.paging)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                if (!isCurrent()) return@launch
                val message = error.mobileReadableMessage()
                _uiState.update { state ->
                    state.copy(files = state.files.copy(
                        loading = false,
                        error = if (append) null else message,
                        paging = if (append) state.files.paging.copy(nextPage = pageNumber, loading = false, error = message) else DirectoryPaging(),
                    ))
                }
                handleError(error, emitUserMessage = false)
            }
        }
    }

    fun loadMoreTrash() {
        val next = uiState.value.trash.paging.nextPage ?: return
        if (trashRefreshJob?.isActive == true) return
        refreshTrash(forceLoading = false, pageNumber = next)
    }

    fun refreshTrash(forceLoading: Boolean, pageNumber: Int = 1) {
        val session = authenticatedSession() ?: return
        observeFileMutationView(true)
        val query = uiState.value.trash.trashQueryIdentity()
        val generation = ++trashRefreshGeneration
        trashRefreshJob?.cancel()
        val append = pageNumber > 1
        val sort = query.sortMode.serverSort(trashMode = true)
        fun isCurrent() = generation == trashRefreshGeneration && session.isCurrent() &&
            uiState.value.trash.trashQueryIdentity() == query
        _uiState.update { state ->
            state.copy(trash = state.trash.copy(
                loading = forceLoading || state.trash.loading,
                error = null,
                paging = if (append) state.trash.paging.copy(nextPage = pageNumber, loading = true, error = null)
                    else DirectoryPaging(),
            ))
        }
        trashRefreshJob = scope.launch {
            try {
                val page = repository.fetchTrashNodes(
                    baseUrl = session.baseUrl,
                    token = session.token,
                    keyword = query.keyword,
                    filter = query.filter,
                    page = pageNumber,
                    sortBy = sort.field,
                    sortDirection = sort.direction,
                )
                if (!isCurrent()) return@launch
                check(page.page == pageNumber && page.sortBy == sort.field &&
                    page.sortDirection.equals(sort.direction, ignoreCase = true)) {
                    "返回的回收站页码或排序不匹配，请重试。"
                }
                _uiState.update { state -> state.copy(trash = state.trash.withTrashPage(page)) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                if (!isCurrent()) return@launch
                val message = error.mobileReadableMessage()
                _uiState.update { state ->
                    state.copy(trash = state.trash.copy(
                        loading = false,
                        error = if (append) null else message,
                        paging = if (append) state.trash.paging.copy(nextPage = pageNumber, loading = false, error = message)
                            else DirectoryPaging(),
                    ))
                }
                handleError(error, emitUserMessage = false)
            }
        }
    }

    private fun updateExplorerState(
        isTrashMode: Boolean,
        transform: (ExplorerUiState) -> ExplorerUiState,
    ) {
        _uiState.update { state ->
            if (isTrashMode) {
                state.copy(trash = transform(state.trash))
            } else {
                state.copy(files = transform(state.files))
            }
        }
    }

    private fun resolveRevealBreadcrumbs(
        current: List<FolderCrumb>,
        targetFolderId: Long?,
    ): List<FolderCrumb> {
        if (targetFolderId == null) {
            return defaultBreadCrumbs
        }

        val currentIndex = current.indexOfFirst { it.id == targetFolderId }
        if (currentIndex >= 0) {
            return current.take(currentIndex + 1)
        }

        val folderLabel = current.firstOrNull { it.id == targetFolderId }?.label
            ?: fileDirectoryCache.values
                .asSequence()
                .flatMap { it.items.asSequence() }
                .firstOrNull { it.id == targetFolderId && it.type == StorageNodeType.FOLDER }
                ?.name
            ?: "目标目录"

        return defaultBreadCrumbs + FolderCrumb(id = targetFolderId, label = folderLabel)
    }

    fun resolveFolderBreadcrumbs(
        folders: List<StorageNode>,
        targetFolderId: Long?,
        fallbackLabel: String = "目标目录",
    ): List<FolderCrumb> {
        if (targetFolderId == null) {
            return defaultBreadCrumbs
        }

        val folderById = folders.associateBy { it.id }
        val path = mutableListOf<StorageNode>()
        val visitedIds = mutableSetOf<Long>()
        var cursor = folderById[targetFolderId]

        while (cursor != null && visitedIds.add(cursor.id)) {
            path += cursor
            cursor = cursor.parentId?.let(folderById::get)
        }

        if (path.isEmpty()) {
            return defaultBreadCrumbs + FolderCrumb(id = targetFolderId, label = fallbackLabel)
        }

        return defaultBreadCrumbs + path.asReversed().map { folder ->
            FolderCrumb(id = folder.id, label = folder.name)
        }
    }
}

private fun List<StorageNode>.replaceNode(updatedNode: StorageNode): List<StorageNode> =
    map { node -> if (node.id == updatedNode.id) updatedNode else node }
