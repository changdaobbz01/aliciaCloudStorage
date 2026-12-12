package com.alicia.cloudstorage.phone.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alicia.cloudstorage.phone.data.StorageFileCategory
import com.alicia.cloudstorage.phone.data.StorageNode
import com.alicia.cloudstorage.phone.data.StorageNodeFilter
import com.alicia.cloudstorage.phone.data.StorageNodeType

private val SoftText = Color(0xFFADB5C4)
private val Success = Color(0xFF16B56F)
private data class FileCategorySpec(
    val category: StorageFileCategory?,
    val label: String,
    val icon: AliciaGlyph,
)

private val fileCategories = listOf(
    FileCategorySpec(null, "全部", AliciaGlyph.Folder),
    FileCategorySpec(StorageFileCategory.IMAGE, "相册", AliciaGlyph.ImageFile),
    FileCategorySpec(StorageFileCategory.VIDEO, "视频", AliciaGlyph.VideoFile),
    FileCategorySpec(StorageFileCategory.DOCUMENT, "文档", AliciaGlyph.DocumentFile),
    FileCategorySpec(StorageFileCategory.AUDIO, "音频", AliciaGlyph.AudioFile),
    FileCategorySpec(StorageFileCategory.ARCHIVE, "压缩包", AliciaGlyph.ArchiveFile),
)

private fun dockReferenceAsset(glyph: AliciaGlyph): ReferenceAsset? =
    when (glyph) {
        AliciaGlyph.Download -> ReferenceAsset.DownloadBlack
        AliciaGlyph.Share -> ReferenceAsset.ShareBlack
        AliciaGlyph.Move -> ReferenceAsset.MoveBlack
        AliciaGlyph.Trash -> ReferenceAsset.DeleteRed
        AliciaGlyph.Restore -> ReferenceAsset.RestoreGreen
        AliciaGlyph.Edit -> ReferenceAsset.EditBlue
        else -> null
    }

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
internal fun FilesScreen(
    paddingValues: PaddingValues,
    explorer: ExplorerUiState,
    trashMode: Boolean,
    transfers: List<TransferTask>,
    baseUrl: String,
    authToken: String,
    onRefresh: () -> Unit,
    onLoadMore: () -> Unit,
    onSwitchTrash: (Boolean) -> Unit,
    onKeywordChange: (String) -> Unit,
    onSearch: () -> Unit,
    onClearSearch: () -> Unit,
    onApplyFilter: (FileFilterSelection) -> Unit,
    onCrumb: (Int) -> Unit,
    onNodeClick: (StorageNode) -> Unit,
    onNodeLongPress: (StorageNode) -> Unit,
    onToggleSelection: (StorageNode) -> Unit,
    onClearSelection: () -> Unit,
    onSelectAll: () -> Unit,
    onRenameSelected: () -> Unit,
    onDownloadSelected: () -> Unit,
    onShareSelected: () -> Unit,
    onMoveSelected: () -> Unit,
    onTrashSelected: () -> Unit,
    onRestoreSelected: () -> Unit,
    onDeleteSelectedForever: () -> Unit,
) {
    val selectedCount = explorer.selectedNodeIds.size
    val title = when {
        trashMode -> "回收站"
        else -> "文件"
    }
    var gridMode by rememberSaveable(trashMode, explorer.category) {
        mutableStateOf(explorer.category == StorageFileCategory.IMAGE || explorer.category == StorageFileCategory.VIDEO)
    }
    var filterSheetOpen by rememberSaveable(trashMode) { mutableStateOf(false) }
    var sortSheetOpen by rememberSaveable(trashMode) { mutableStateOf(false) }
    var localSortMode by rememberSaveable(trashMode, explorer.category) {
        mutableStateOf(FileLocalSortMode.ORIGINAL)
    }
    val displayedItems = remember(explorer.items, localSortMode) {
        sortStorageNodesLocally(explorer.items, localSortMode)
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(paddingValues)
            .background(ScreenBackground),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 18.dp, top = 16.dp, end = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (selectedCount > 0) {
                FileSelectionHeader(
                    count = selectedCount,
                    onClear = onClearSelection,
                    onSelectAll = onSelectAll,
                )
            } else {
                FileHeader(
                    title = title,
                    subtitle = if (trashMode) "管理已删除内容" else "文件、分类和批量操作",
                    onRefresh = onRefresh,
                )
            }

            if (selectedCount == 0) {
                FileLocationTabBar(
                    trashMode = trashMode,
                    onSwitchTrash = onSwitchTrash,
                )
                FilesSearchField(
                    value = explorer.keyword,
                    searchActive = explorer.submittedKeyword.isNotBlank(),
                    placeholder = when {
                        trashMode -> "搜索回收站"
                        explorer.category != null -> "搜索全盘${categoryLabel(explorer.category)}"
                        explorer.searchScope == FileSearchScope.GLOBAL -> "搜索全盘文件"
                        else -> "搜索当前目录"
                    },
                    onValueChange = onKeywordChange,
                    onSearch = onSearch,
                    onClear = onClearSearch,
                )
            }

            FileSortViewRow(
                gridMode = gridMode,
                sortMode = localSortMode,
                filterActive = FileFilterSelection(explorer.category, explorer.filter).isActive(trashMode),
                onGridMode = { gridMode = it },
                onSort = { sortSheetOpen = true },
                onFilter = { filterSheetOpen = true },
            )

            if (!trashMode && explorer.category == null) {
                CrumbStrip(
                    breadcrumbs = explorer.breadcrumbs,
                    onCrumb = onCrumb,
                )
            }

            Box(modifier = Modifier.weight(1f)) {
                when {
                    explorer.loading && explorer.items.isEmpty() -> LoadingCard("正在加载文件")
                    explorer.error != null -> ErrorCard(explorer.error, onRefresh)
                    explorer.items.isEmpty() -> EmptyCard(
                        when {
                            explorer.submittedKeyword.isNotBlank() -> "未找到与“${explorer.submittedKeyword.take(24)}”匹配的内容"
                            trashMode -> "回收站为空"
                            else -> "这里还没有文件"
                        },
                    )
                    gridMode -> LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        state = rememberLazyGridState(),
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = 120.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(18.dp),
                    ) {
                        gridItems(displayedItems, key = { it.id }) { node ->
                            NodeGridCard(
                                node = node,
                                baseUrl = baseUrl,
                                authToken = authToken,
                                selected = node.id in explorer.selectedNodeIds,
                                highlighted = explorer.highlightedNodeId == node.id,
                                transfer = transfers.firstOrNull { task ->
                                    task.kind == TransferKind.DOWNLOAD &&
                                        node.id in task.sourceNodeIds &&
                                        task.isTransferActive()
                                },
                                onClick = { onNodeClick(node) },
                                onLongPress = { onNodeLongPress(node) },
                                onToggleSelection = { onToggleSelection(node) },
                            )
                        }
                        if (!trashMode && explorer.paging.nextPage != null) {
                            item(span = { GridItemSpan(maxLineSpan) }) { DirectoryPageFooter(explorer.paging, onLoadMore) }
                        }
                    }

                    else -> LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = 120.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(displayedItems, key = { it.id }) { node ->
                            NodeListItem(
                                node = node,
                                baseUrl = baseUrl,
                                authToken = authToken,
                                selected = node.id in explorer.selectedNodeIds,
                                highlighted = explorer.highlightedNodeId == node.id,
                                transfer = transfers.firstOrNull { task ->
                                    task.kind == TransferKind.DOWNLOAD &&
                                        node.id in task.sourceNodeIds &&
                                        task.isTransferActive()
                                },
                                onClick = { onNodeClick(node) },
                                onLongPress = { onNodeLongPress(node) },
                                onToggleSelection = { onToggleSelection(node) },
                            )
                        }
                        if (!trashMode && explorer.paging.nextPage != null) {
                            item { DirectoryPageFooter(explorer.paging, onLoadMore) }
                        }
                    }
                }
            }
        }

        if (selectedCount > 0) {
            SelectionActionDock(
                trashMode = trashMode,
                busy = explorer.isBatchActing,
                onDownload = onDownloadSelected,
                onShare = onShareSelected,
                shareEnabled = !trashMode,
                onRename = onRenameSelected,
                renameEnabled = !trashMode && selectedCount == 1,
                onMove = onMoveSelected,
                onTrash = onTrashSelected,
                onRestore = onRestoreSelected,
                onDeleteForever = onDeleteSelectedForever,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = 18.dp),
            )
        }
    }

    if (sortSheetOpen) {
        FileSortSheet(
            selectedMode = localSortMode,
            onDismiss = { sortSheetOpen = false },
            onApply = { mode ->
                localSortMode = mode
                sortSheetOpen = false
            },
        )
    }

    if (filterSheetOpen) {
        FileFilterSheet(
            trashMode = trashMode,
            explorer = explorer,
            onDismiss = { filterSheetOpen = false },
            onApply = { selection ->
                onApplyFilter(selection)
                filterSheetOpen = false
            },
        )
    }
}

@Composable
private fun DirectoryPageFooter(paging: DirectoryPaging, onLoadMore: () -> Unit) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        paging.error?.let { Text(it, color = Muted, fontSize = 12.sp) }
        TextButton(onClick = onLoadMore, enabled = !paging.loading) {
            Text(when {
                paging.loading -> "正在加载"
                paging.error != null -> "重试加载"
                else -> "加载更多"
            })
        }
    }
}

@Composable
private fun FileLocationTabBar(
    trashMode: Boolean,
    onSwitchTrash: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(42.dp),
        horizontalArrangement = Arrangement.spacedBy(24.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        UnderlineTabButton(
            label = "文件",
            selected = !trashMode,
            onClick = { onSwitchTrash(false) },
        )
        UnderlineTabButton(
            label = "回收站",
            selected = trashMode,
            onClick = { onSwitchTrash(true) },
        )
    }
}

@Composable
private fun FileHeader(
    title: String,
    subtitle: String,
    onRefresh: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold, color = Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, color = Muted, fontSize = 13.sp)
        }
        HeaderIconButton(ReferenceAsset.RefreshBlack, "刷新", onRefresh)
    }
}

@Composable
private fun FileSelectionHeader(
    count: Int,
    onClear: () -> Unit,
    onSelectAll: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "取消",
            color = Ink,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .clip(RoundedCornerShape(12.dp))
                .noRippleClickable(onClick = onClear)
                .padding(horizontal = 4.dp, vertical = 8.dp),
        )
        Text(
            "已选 $count 项",
            modifier = Modifier.weight(1f),
            textAlign = TextAlign.Center,
            color = Ink,
            fontSize = 18.sp,
            fontWeight = FontWeight.ExtraBold,
        )
        Text(
            "全选",
            color = Ink,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .clip(RoundedCornerShape(12.dp))
                .noRippleClickable(onClick = onSelectAll)
                .padding(horizontal = 4.dp, vertical = 8.dp),
        )
    }
}

@Composable
internal fun FilesSearchField(
    value: String,
    searchActive: Boolean,
    placeholder: String,
    onValueChange: (String) -> Unit,
    onSearch: () -> Unit,
    onClear: () -> Unit,
) {
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    fun submitSearch() {
        keyboard?.hide()
        focusManager.clearFocus()
        onSearch()
    }

    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        modifier = Modifier
            .fillMaxWidth()
            .height(58.dp)
            .border(1.5.dp, PrimaryBlueDeep, RoundedCornerShape(18.dp)),
        shape = RoundedCornerShape(18.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = Color.Transparent,
            unfocusedBorderColor = Color.Transparent,
            focusedContainerColor = Color.White,
            unfocusedContainerColor = Color.White,
            cursorColor = PrimaryBlueDeep,
        ),
        leadingIcon = {
            ReferenceIcon(
                asset = ReferenceAsset.SearchGray,
                contentDescription = null,
                modifier = Modifier
                    .size(30.dp)
                    .scale(1.45f),
            )
        },
        placeholder = { Text(placeholder, color = SoftText, fontSize = 15.sp) },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { submitSearch() }),
        trailingIcon = {
            Row(
                modifier = Modifier.padding(end = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (value.isNotBlank() || searchActive) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .noRippleClickable(onClick = onClear),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "清除搜索",
                            tint = Muted,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .height(38.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(PrimaryBlueDeep.copy(alpha = 0.10f))
                        .noRippleClickable(onClick = ::submitSearch)
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("搜索", color = PrimaryBlueDeep, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
                }
            }
        },
    )
}

@Composable
private fun FileSortViewRow(
    gridMode: Boolean,
    sortMode: FileLocalSortMode,
    filterActive: Boolean,
    onGridMode: (Boolean) -> Unit,
    onSort: () -> Unit,
    onFilter: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(42.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(12.dp))
                .noRippleClickable(onClick = onSort)
                .padding(horizontal = 2.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(sortMode.toolbarLabel, color = Ink, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            ReferenceIcon(
                asset = ReferenceAsset.ChevronDownBlack,
                contentDescription = null,
                modifier = Modifier.size(14.dp),
            )
        }
        Spacer(modifier = Modifier.weight(1f))
        FileToolbarIconButton(
            asset = if (gridMode) ReferenceAsset.ListBlack else ReferenceAsset.ListBlue,
            contentDescription = "列表视图",
            onClick = { onGridMode(false) },
        )
        Spacer(Modifier.width(6.dp))
        FileToolbarIconButton(
            asset = if (gridMode) ReferenceAsset.GridBlue else ReferenceAsset.GridBlack,
            contentDescription = "宫格视图",
            onClick = { onGridMode(true) },
        )
        Spacer(Modifier.width(6.dp))
        FileToolbarIconButton(
            asset = ReferenceAsset.FilterBlack,
            contentDescription = if (filterActive) "筛选设置，已启用" else "筛选设置",
            tint = if (filterActive) PrimaryBlueDeep else null,
            onClick = onFilter,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FileSortSheet(
    selectedMode: FileLocalSortMode,
    onDismiss: () -> Unit,
    onApply: (FileLocalSortMode) -> Unit,
) {
    var draftMode by rememberSaveable { mutableStateOf(selectedMode) }
    val directionOptions = fileSortDirectionOptions(draftMode.criterion)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = Color.White,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 10.dp, bottom = 8.dp)
                    .width(42.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color(0xFFD4D8E2)),
            )
        },
    ) {
        Column(
            modifier = Modifier.padding(start = 20.dp, top = 2.dp, end = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text("排序方式", color = Ink, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)

            Text("排序依据", color = Ink, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FileSortCriterion.entries.forEach { criterion ->
                    FilterSheetChoice(
                        label = criterion.label,
                        selected = draftMode.criterion == criterion,
                        onClick = { draftMode = defaultFileSortMode(criterion) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            if (directionOptions.isNotEmpty()) {
                Text("排序方向", color = Ink, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    directionOptions.forEach { (mode, label) ->
                        FilterSheetChoice(
                            label = label,
                            selected = draftMode == mode,
                            onClick = { draftMode = mode },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                FilterFooterButton(
                    label = "重置",
                    onClick = { draftMode = FileLocalSortMode.ORIGINAL },
                    primary = false,
                    modifier = Modifier.weight(1f),
                )
                FilterFooterButton(
                    label = "确定",
                    onClick = { onApply(draftMode) },
                    primary = true,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun FileToolbarIconButton(
    asset: ReferenceAsset,
    contentDescription: String,
    tint: Color? = null,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(38.dp)
            .clip(RoundedCornerShape(12.dp))
            .noRippleClickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        ReferenceIcon(
            asset = asset,
            contentDescription = contentDescription,
            modifier = Modifier
                .size(30.dp)
                .scale(1.6f),
            tint = tint,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun FileFilterSheet(
    trashMode: Boolean,
    explorer: ExplorerUiState,
    onDismiss: () -> Unit,
    onApply: (FileFilterSelection) -> Unit,
) {
    var draftCategory by rememberSaveable(explorer.category) { mutableStateOf(explorer.category) }
    var draftFilter by rememberSaveable(explorer.filter) { mutableStateOf(explorer.filter) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = Color.White,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 10.dp, bottom = 8.dp)
                    .width(42.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color(0xFFD4D8E2)),
            )
        },
    ) {
        Column(
            modifier = Modifier.padding(start = 20.dp, top = 2.dp, end = 20.dp, bottom = 0.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text("筛选设置", color = Ink, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)

            if (!trashMode) {
                Text("文件类型", color = Ink, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    fileCategories.forEach { category ->
                        FilterSheetChoice(
                            label = filterCategoryLabel(category.category),
                            selected = draftCategory == category.category,
                            onClick = {
                                draftCategory = category.category
                                draftFilter = if (category.category == null) StorageNodeFilter.ALL else StorageNodeFilter.FILE
                            },
                            modifier = Modifier.width(86.dp),
                        )
                    }
                }
            }

            if (draftCategory == null) {
                Text("内容类型", color = Ink, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    listOf(
                        StorageNodeFilter.ALL to "全部",
                        StorageNodeFilter.FOLDER to "文件夹",
                        StorageNodeFilter.FILE to "文件",
                    ).forEach { (filter, label) ->
                        FilterSheetChoice(
                            label = label,
                            selected = draftFilter == filter,
                            onClick = { draftFilter = filter },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                FilterFooterButton(
                    label = "重置",
                    onClick = {
                        draftCategory = null
                        draftFilter = StorageNodeFilter.ALL
                    },
                    primary = false,
                    modifier = Modifier.weight(1f),
                )
                FilterFooterButton(
                    label = "确定",
                    onClick = {
                        onApply(FileFilterSelection(draftCategory, draftFilter).normalized(trashMode))
                    },
                    primary = true,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun FilterSheetChoice(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .height(42.dp)
            .clip(RoundedCornerShape(13.dp))
            .noRippleClickable(onClick = onClick)
            .border(
                width = 1.2.dp,
                color = if (selected) PrimaryBlueDeep.copy(alpha = 0.72f) else Color.Transparent,
                shape = RoundedCornerShape(13.dp),
            ),
        color = if (selected) SoftBlue else Color(0xFFF5F6FA),
        shape = RoundedCornerShape(13.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, color = if (selected) PrimaryBlueDeep else Ink, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun FilterFooterButton(
    label: String,
    primary: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .height(54.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(if (primary) PrimaryBlueDeep else Color(0xFFEFF1F6))
            .noRippleClickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            color = if (primary) Color.White else Ink,
            fontWeight = FontWeight.ExtraBold,
            fontSize = 16.sp,
        )
    }
}

@Composable
private fun CrumbStrip(
    breadcrumbs: List<com.alicia.cloudstorage.phone.data.FolderCrumb>,
    onCrumb: (Int) -> Unit,
) {
    val listState = rememberLazyListState()
    val currentCrumbKey = breadcrumbs.lastOrNull()?.let { "${it.id}:${it.label}" }

    LaunchedEffect(breadcrumbs.size, currentCrumbKey) {
        if (breadcrumbs.isNotEmpty()) {
            listState.scrollToItem(breadcrumbs.lastIndex)
        }
    }

    LazyRow(
        state = listState,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        breadcrumbs.forEachIndexed { index, crumb ->
            item(key = crumb.id ?: "root-$index") {
                Surface(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .noRippleClickable { onCrumb(index) },
                    color = Color(0xFFF1F3F8),
                    shape = RoundedCornerShape(999.dp),
                ) {
                    Row(modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (index == 0) {
                            ReferenceIcon(
                                ReferenceAsset.HomeBlue,
                                contentDescription = null,
                                modifier = Modifier
                                    .size(22.dp)
                                    .scale(1.5f),
                            )
                            Spacer(Modifier.width(3.dp))
                        }
                        Text(crumb.label, color = if (index == breadcrumbs.lastIndex) PrimaryBlueDeep else Ink, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun NodeListItem(
    node: StorageNode,
    baseUrl: String,
    authToken: String,
    selected: Boolean,
    highlighted: Boolean,
    transfer: TransferTask?,
    onClick: () -> Unit,
    onLongPress: () -> Unit,
    onToggleSelection: () -> Unit,
) {
    val borderColor = when {
        highlighted -> PrimaryBlue.copy(alpha = 0.7f)
        else -> Color.Transparent
    }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .noRippleCombinedClickable(onClick = onClick, onLongClick = onLongPress)
            .border(if (highlighted) 1.2.dp else 0.dp, borderColor, RoundedCornerShape(18.dp)),
        shape = RoundedCornerShape(18.dp),
        color = Color.Transparent,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(88.dp)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            NodeThumbnailBox(
                node = node,
                baseUrl = baseUrl,
                authToken = authToken,
                modifier = Modifier.size(52.dp),
                shape = RoundedCornerShape(10.dp),
                backgroundColor = if (node.type == StorageNodeType.FILE && node.mimeType.orEmpty().startsWith("image/")) {
                    nodeThumbnailBackground(node)
                } else {
                    Color.Transparent
                },
                fallbackIconScale = 1.45f,
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(node.name, color = Ink, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(formatNodeMeta(node), color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (transfer != null) {
                    LinearProgressIndicator(
                        progress = { (transfer.progressPercent ?: 0) / 100f },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(RoundedCornerShape(999.dp)),
                        color = PrimaryBlue,
                        trackColor = Color(0xFFE7EDF8),
                    )
                }
            }
            SelectionCircle(selected = selected, onClick = onToggleSelection, size = 22.dp)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun NodeGridCard(
    node: StorageNode,
    baseUrl: String,
    authToken: String,
    selected: Boolean,
    highlighted: Boolean,
    transfer: TransferTask?,
    onClick: () -> Unit,
    onLongPress: () -> Unit,
    onToggleSelection: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .noRippleCombinedClickable(onClick = onClick, onLongClick = onLongPress),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .border(
                    width = if (highlighted) 1.3.dp else 0.dp,
                    color = when {
                        highlighted -> PrimaryBlue.copy(alpha = 0.65f)
                        else -> Color.Transparent
                    },
                    shape = RoundedCornerShape(16.dp),
                ),
        ) {
            NodeThumbnailBox(
                node = node,
                baseUrl = baseUrl,
                authToken = authToken,
                modifier = Modifier.fillMaxSize(),
                shape = RoundedCornerShape(16.dp),
                fallbackIconScale = 2f,
            )
            SelectionCircle(
                selected = selected,
                onClick = onToggleSelection,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(5.dp),
                size = 22.dp,
            )
            if (transfer != null) {
                LinearProgressIndicator(
                    progress = { (transfer.progressPercent ?: 0) / 100f },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(bottomStart = 14.dp, bottomEnd = 14.dp)),
                    color = PrimaryBlueDeep,
                    trackColor = Color(0xFFE7EDF8),
                )
            }
        }
        Text(node.name, color = Ink, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(gridNodeMeta(node), color = Muted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun SelectionActionDock(
    trashMode: Boolean,
    busy: Boolean,
    onDownload: () -> Unit,
    onShare: () -> Unit,
    shareEnabled: Boolean,
    onRename: () -> Unit,
    renameEnabled: Boolean,
    onMove: () -> Unit,
    onTrash: () -> Unit,
    onRestore: () -> Unit,
    onDeleteForever: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
            .shadow(8.dp, RoundedCornerShape(22.dp), ambientColor = Color.Black.copy(alpha = 0.025f), spotColor = Color.Black.copy(alpha = 0.045f)),
        color = Color.White,
        shape = RoundedCornerShape(22.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(72.dp)
                .padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.SpaceAround,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (trashMode) {
                DockAction(AliciaGlyph.Restore, "恢复", Success, busy, onRestore)
                DockAction(AliciaGlyph.Trash, "删除", Danger, busy, onDeleteForever)
            } else {
                DockAction(AliciaGlyph.Download, "下载", Ink, busy, onDownload)
                DockAction(AliciaGlyph.Share, "分享", Ink, busy || !shareEnabled, onShare)
                if (renameEnabled) {
                    DockAction(AliciaGlyph.Edit, "重命名", PrimaryBlueDeep, busy, onRename)
                }
                DockAction(AliciaGlyph.Move, "移动", Ink, busy, onMove)
                DockAction(AliciaGlyph.Trash, "删除", Danger, busy, onTrash)
            }
        }
    }
}

@Composable
private fun RowScope.DockAction(
    glyph: AliciaGlyph,
    label: String,
    tint: Color,
    disabled: Boolean,
    onClick: () -> Unit,
) {
    val contentColor = if (disabled) SoftText else tint
    val referenceAsset = dockReferenceAsset(glyph) ?: ReferenceAsset.DownloadBlack
    Column(
        modifier = Modifier
            .weight(1f)
            .height(56.dp)
            .clip(RoundedCornerShape(16.dp))
            .noRippleClickable(enabled = !disabled, onClick = onClick)
            .padding(vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        ReferenceIcon(
            asset = referenceAsset,
            contentDescription = label,
            modifier = Modifier
                .size(28.dp)
                .scale(1.55f),
            opacity = if (disabled) 0.36f else 1f,
        )
        Text(label, color = contentColor, fontWeight = FontWeight.Bold, fontSize = 13.sp)
    }
}

private fun categoryLabel(category: StorageFileCategory?): String =
    when (category) {
        null -> "全部文件"
        StorageFileCategory.IMAGE -> "相册"
        StorageFileCategory.VIDEO -> "视频"
        StorageFileCategory.AUDIO -> "音频"
        StorageFileCategory.DOCUMENT -> "文档"
        StorageFileCategory.ARCHIVE -> "压缩包"
    }

private fun filterCategoryLabel(category: StorageFileCategory?): String =
    when (category) {
        null -> "全部"
        StorageFileCategory.IMAGE -> "图片"
        StorageFileCategory.VIDEO -> "视频"
        StorageFileCategory.AUDIO -> "音频"
        StorageFileCategory.DOCUMENT -> "文档"
        StorageFileCategory.ARCHIVE -> "压缩包"
    }

private fun gridNodeMeta(node: StorageNode): String =
    when (node.type) {
        StorageNodeType.FOLDER -> "文件夹 · ${formatMonthDay(node.updatedAt)}"
        StorageNodeType.FILE -> "${formatBytes(node.size)} · ${formatMonthDay(node.updatedAt)}"
    }
