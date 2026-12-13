package com.alicia.cloudstorage.phone.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alicia.cloudstorage.phone.R
import com.alicia.cloudstorage.phone.data.StorageFileCategory
import com.alicia.cloudstorage.phone.data.StorageNode
import com.alicia.cloudstorage.phone.data.User

private const val HOME_ASSISTANT_ART_ASPECT_RATIO = 1.8666667f

@Composable
internal fun HomeScreen(
    paddingValues: PaddingValues,
    user: User,
    baseUrl: String,
    authToken: String,
    home: HomeUiState,
    onRefresh: () -> Unit,
    onOpenCategory: (StorageFileCategory?) -> Unit,
    onOpenTrash: () -> Unit,
    onOpenFiles: () -> Unit,
    onOpenRecentNode: (StorageNode) -> Unit,
    onSearchFiles: ((String) -> Unit)? = null,
) {
    var searchText by rememberSaveable { mutableStateOf<String?>(null) }
    val avatarUrl = remember(baseUrl, user.id, user.avatarUrl) { resolveUserAvatarUrl(baseUrl, user) }
    val overview = home.overview
    val usedBytes = overview?.usedBytes ?: user.usedBytes
    val totalBytes = overview?.totalSpaceBytes ?: user.storageQuotaBytes
    val recent = home.recentNodes.take(3)
    val pageInset = if (LocalConfiguration.current.screenWidthDp < 360) 12.dp else 16.dp

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(paddingValues)
            .background(ScreenBackground),
        contentPadding = PaddingValues(top = 2.dp, bottom = 18.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            HomeTopSection(
                user = user,
                avatarUrl = avatarUrl,
                usedBytes = usedBytes,
                totalBytes = totalBytes,
                pageInset = pageInset,
                onClick = onOpenFiles,
            )
        }

        item {
            Column(modifier = Modifier.padding(horizontal = pageInset)) {
                SectionHeader(
                    title = "文件分类",
                    actionAsset = if (onSearchFiles != null) ReferenceAsset.SearchGray else null,
                    actionDescription = "搜索全盘文件",
                    onAction = { searchText = if (searchText == null) "" else null },
                )
                if (searchText != null && onSearchFiles != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    FilesSearchField(
                        value = searchText.orEmpty(),
                        searchActive = false,
                        placeholder = "搜索全盘文件",
                        onValueChange = { searchText = it },
                        onSearch = { onSearchFiles(searchText.orEmpty()) },
                        onClear = { searchText = "" },
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
                HomeCategoryPanel(
                    onOpenCategory = onOpenCategory,
                    onOpenTrash = onOpenTrash,
                )
            }
        }

        item {
            Column(modifier = Modifier.padding(horizontal = pageInset)) {
                SectionHeader(
                    title = "最近文件",
                    actionAsset = ReferenceAsset.RefreshBlack,
                    actionDescription = "刷新",
                    onAction = onRefresh,
                )
                Spacer(modifier = Modifier.height(5.dp))
                when {
                    home.error != null -> ErrorCard(home.error, onRefresh)
                    home.recentNodes.isNotEmpty() -> HomeRecentPanel(
                        nodes = recent,
                        baseUrl = baseUrl,
                        authToken = authToken,
                        onOpenNode = onOpenRecentNode,
                    )
                    home.loading -> LoadingCard("正在加载最近文件")
                    else -> EmptyCard("暂无最近文件")
                }
            }
        }

        item {
            Spacer(modifier = Modifier.height(96.dp))
        }
    }
}

@Composable
private fun HomeTopSection(
    user: User,
    avatarUrl: String?,
    usedBytes: Long,
    totalBytes: Long?,
    pageInset: Dp,
    onClick: () -> Unit,
) {
    Box(modifier = Modifier.fillMaxWidth()) {
        HomeAssistantArtwork(
            aiChatOpen = false,
            modifier = Modifier
                .align(Alignment.TopStart)
                .offset(y = (-29).dp)
                .fillMaxWidth(),
        )

        Column(
            modifier = Modifier.padding(horizontal = pageInset),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            HomeHeroHeader()
            HomeSpaceCard(
                user = user,
                avatarUrl = avatarUrl,
                usedBytes = usedBytes,
                totalBytes = totalBytes,
                onClick = onClick,
            )
        }
    }
}

@Composable
internal fun HomeHeroHeader(height: Dp = 153.dp) {
    val narrow = LocalConfiguration.current.screenWidthDp < 360
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(height),
    ) {
        Image(
            painter = painterResource(R.drawable.alicia_home_title),
            contentDescription = "Alicia 云盘，轻量文件工作台",
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(top = 33.dp)
                .size(width = if (narrow) 124.dp else 143.dp, height = if (narrow) 56.dp else 65.dp),
            contentScale = ContentScale.Fit,
        )
    }
}

@Composable
internal fun HomeAssistantArtwork(
    aiChatOpen: Boolean,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier.aspectRatio(HOME_ASSISTANT_ART_ASPECT_RATIO)) {
        HomeAssistantBackground(modifier = Modifier.matchParentSize())
        HomeAssistantPerson(
            aiChatOpen = aiChatOpen,
            modifier = Modifier.matchParentSize().then(
                if (aiChatOpen) {
                    Modifier
                } else {
                    Modifier.graphicsLayer {
                        // Keep the full waving pose visible below the scroll viewport's top edge.
                        transformOrigin = TransformOrigin(0f, 0f)
                        scaleX = 0.97f
                        scaleY = 0.97f
                        translationX = size.width * 0.068f
                        translationY = 10.dp.toPx()
                    }
                },
            ),
        )
    }
}

@Composable
private fun HomeAssistantBackground(modifier: Modifier = Modifier) {
    Image(
        painter = painterResource(R.drawable.ai_assistant_home_background),
        contentDescription = null,
        modifier = modifier,
        contentScale = ContentScale.Fit,
    )
}

@Composable
private fun HomeAssistantPerson(
    aiChatOpen: Boolean,
    modifier: Modifier = Modifier,
) {
    Image(
        painter = painterResource(
            if (aiChatOpen) {
                R.drawable.ai_assistant_home_person_wink_ok_static
            } else {
                R.drawable.ai_assistant_home_person_wave_static
            },
        ),
        contentDescription = null,
        modifier = modifier,
        contentScale = ContentScale.Fit,
    )
}

@Composable
private fun HomeSpaceCard(
    user: User,
    avatarUrl: String?,
    usedBytes: Long,
    totalBytes: Long?,
    onClick: () -> Unit,
) {
    val progressFraction = if (totalBytes != null && totalBytes > 0L) {
        (usedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val capacity = totalBytes?.takeIf { it > 0L }
    val shape = RoundedCornerShape(19.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(
                7.dp,
                shape,
                ambientColor = AliciaDesign.CapacityMiddle.copy(alpha = .18f),
                spotColor = AliciaDesign.CapacityMiddle.copy(alpha = .18f),
            )
            .clip(shape)
            .background(Brush.linearGradient(listOf(AliciaDesign.CapacityStart, AliciaDesign.CapacityMiddle, AliciaDesign.CapacityEnd)))
            .noRippleClickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 15.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.border(1.dp, Color.White.copy(alpha = .7f), CircleShape).padding(1.dp)) {
            Avatar(url = avatarUrl, fallback = user.nickname, size = 43.dp)
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("我的空间", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                ReferenceIcon(
                    asset = ReferenceAsset.ChevronRightGray,
                    contentDescription = null,
                    modifier = Modifier.size(15.dp),
                    tint = Color.White,
                )
            }
            TransferProgressBar(
                progress = progressFraction,
                modifier = Modifier.fillMaxWidth(),
                color = AliciaDesign.CapacityFill,
                track = Color.White.copy(alpha = .30f),
                height = 5.dp,
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("${formatBytes(usedBytes)} / ${capacity?.let(::formatBytes) ?: "无限制"}", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                if (capacity != null) {
                    Text("可用 ${formatBytes((capacity - usedBytes).coerceAtLeast(0L))}", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun HomeCategoryPanel(
    onOpenCategory: (StorageFileCategory?) -> Unit,
    onOpenTrash: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .addCardChrome(RoundedCornerShape(20.dp)),
        color = Color.White,
        shape = RoundedCornerShape(20.dp),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround) {
                HomeCategoryItem("视频", ReferenceAsset.VideoColor) { onOpenCategory(StorageFileCategory.VIDEO) }
                HomeCategoryItem("相册", ReferenceAsset.PhotoColor) { onOpenCategory(StorageFileCategory.IMAGE) }
                HomeCategoryItem("文档", ReferenceAsset.DocumentColor) { onOpenCategory(StorageFileCategory.DOCUMENT) }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround) {
                HomeCategoryItem("音频", ReferenceAsset.AudioColor) { onOpenCategory(StorageFileCategory.AUDIO) }
                HomeCategoryItem("压缩包", ReferenceAsset.ArchiveColor) { onOpenCategory(StorageFileCategory.ARCHIVE) }
                HomeCategoryItem("回收站", ReferenceAsset.TrashGray, onClick = onOpenTrash)
            }
        }
    }
}

@Composable
private fun HomeCategoryItem(
    label: String,
    asset: ReferenceAsset,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .width(79.dp)
            .heightIn(min = 79.dp)
            .clip(RoundedCornerShape(18.dp))
            .noRippleClickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(9.dp, Alignment.CenterVertically),
    ) {
        ReferenceIcon(
            asset = asset,
            contentDescription = null,
            modifier = Modifier.size(48.dp),
        )
        Text(label, color = Ink, fontSize = 14.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun HomeRecentPanel(
    nodes: List<StorageNode>,
    baseUrl: String,
    authToken: String,
    onOpenNode: (StorageNode) -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .addCardChrome(RoundedCornerShape(22.dp)),
        color = Color.White,
        shape = RoundedCornerShape(22.dp),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp),
            verticalArrangement = Arrangement.Top,
        ) {
            nodes.forEachIndexed { index, node ->
                if (index > 0) HorizontalDivider(Modifier.padding(start = 48.dp), color = SoftLine)
                HomeRecentItem(
                    node = node,
                    baseUrl = baseUrl,
                    authToken = authToken,
                    onClick = { onOpenNode(node) },
                )
            }
        }
    }
}

@Composable
private fun HomeRecentItem(
    node: StorageNode,
    baseUrl: String,
    authToken: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 69.dp)
            .clip(RoundedCornerShape(12.dp))
            .noRippleClickable(onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NodeThumbnailBox(
            node = node,
            baseUrl = baseUrl,
            authToken = authToken,
            modifier = Modifier.size(36.dp),
            shape = RoundedCornerShape(8.dp),
            backgroundColor = Color.Transparent,
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = node.name,
                color = Ink,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = formatHomeRecentMeta(node),
                color = Muted,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun SectionHeader(
    title: String,
    actionAsset: ReferenceAsset? = null,
    actionDescription: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Ink)
        if (actionAsset != null && actionDescription != null && onAction != null) {
            HeaderIconButton(actionAsset, actionDescription, onAction, diameter = 33.dp)
        }
    }
}
