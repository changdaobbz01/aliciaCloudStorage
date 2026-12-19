package com.alicia.cloudstorage.phone.ui

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.systemBars
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.alicia.cloudstorage.phone.ShareCreateArgs
import com.alicia.cloudstorage.phone.data.AliciaRepository
import com.alicia.cloudstorage.phone.data.AppTab
import com.alicia.cloudstorage.phone.data.StorageNode
import com.alicia.cloudstorage.phone.data.StorageNodeType
import com.alicia.cloudstorage.phone.data.User
import com.alicia.cloudstorage.phone.data.UserRole
import com.alicia.cloudstorage.phone.data.UserStatus
import java.io.File
import java.net.InetAddress
import java.time.LocalDateTime
import java.time.ZoneId
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PrototypeComparisonTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val assets = instrumentation.context.assets
    private val date = "2026-11-24T10:52"
    private val gib = 1024L * 1024 * 1024

    @Test
    fun captureAllApprovedPrototypes() {
        val mode = InstrumentationRegistry.getArguments().getString("prototypeComparison")
        assumeTrue(mode == "true" || mode == "compact-fab")
        val compactFab = mode == "compact-fab"
        val homeLayoutsOnly = InstrumentationRegistry.getArguments().getString("homeLayoutsOnly") == "true"
        val captureCompact = InstrumentationRegistry.getArguments().getString("captureCompactPrototypes") == "true"
        val output = File(instrumentation.targetContext.cacheDir, "alicia-prototype-comparison").apply { mkdirs() }
        val imageFiles = arrayOf("avatar.png", "grid.png", "beam.png", "grid-small.png", "beam-small.png")
        val fixtureFiles = imageFiles.associateWith { name ->
            File(output, name).apply {
                assets.open("prototype-comparison/$name").use { source ->
                    outputStream().use { source.copyTo(it) }
                }
            }
        }

        MockWebServer().use { server ->
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val name = when (request.requestUrl?.encodedPath) {
                        "/avatar.png" -> "avatar.png"
                        "/api/storage/files/3/download" -> "grid.png"
                        "/api/storage/files/4/download" -> "beam.png"
                        else -> return MockResponse().setResponseCode(404)
                    }
                    return MockResponse()
                        .setHeader("Content-Type", "image/png")
                        .setBody(Buffer().write(fixtureFiles.getValue(name).readBytes()))
                }
            }
            server.start(InetAddress.getByName("127.0.0.1"), 0)
            val baseUrl = "http://127.0.0.1:${server.port}"
            val scene = mutableIntStateOf(1)
            compose.runOnUiThread { WindowCompat.setDecorFitsSystemWindows(compose.activity.window, false) }
            compose.setContent {
                AliciaCloudTheme {
                    key(scene.intValue) {
                        ComparisonScene(scene.intValue, baseUrl, fixtureFiles, compactFab)
                    }
                }
            }
            val addScenes = listOf(1, 4, 5, 9, 10)
            val scenes = if (homeLayoutsOnly) listOf(1, 2, 4) else if (compactFab) addScenes else (1..15).toList()
            var firstAddInsets: Offset? = null
            for (index in scenes) {
                compose.runOnIdle { scene.intValue = index }
                when (index) {
                    5 -> compose.onNodeWithContentDescription("宫格视图").performClick()
                    6 -> compose.onNodeWithContentDescription("新增").performClick()
                    7 -> compose.onNodeWithContentDescription("筛选设置").performClick()
                    8 -> click("综合排序")
                    11 -> compose.onAllNodesWithText("已完成")[0].performClick()
                    12 -> click("进行中")
                    13 -> {
                        click("进行中")
                        click("暂停")
                    }
                    14 -> compose.onAllNodesWithText("失败")[0].performClick()
                    15 -> {
                        compose.onAllNodesWithText("失败")[0].performClick()
                        click("重试")
                    }
                }
                compose.waitForIdle()
                if (homeLayoutsOnly && index == 1) {
                    compose.onAllNodes(hasSetTextAction()).assertCountEquals(0)
                    compose.onAllNodesWithContentDescription("搜索全盘文件").assertCountEquals(0)
                    compose.onAllNodesWithText("搜索全盘文件").assertCountEquals(0)
                }
                if (homeLayoutsOnly && index == 4) {
                    compose.onAllNodes(hasSetTextAction()).assertCountEquals(1)
                }
                if (index in addScenes) {
                    val frame = compose.onNodeWithTag("comparison-frame").fetchSemanticsNode().boundsInRoot
                    val add = compose.onNodeWithContentDescription("新增").fetchSemanticsNode().boundsInRoot
                    val insets = Offset(frame.right - add.center.x, frame.bottom - add.center.y)
                    val expected = firstAddInsets
                    if (expected == null) {
                        firstAddInsets = insets
                    } else {
                        check((insets - expected).getDistance() <= 1f) {
                            "Add button moved in scene $index: $insets instead of $expected"
                        }
                    }
                }
                if (compactFab && !captureCompact) continue
                Thread.sleep(350)
                val isSheet = index in 6..8
                val bitmap = if (isSheet) {
                    checkNotNull(instrumentation.uiAutomation.takeScreenshot())
                } else {
                    compose.onNodeWithTag("comparison-frame").captureToImage().asAndroidBitmap()
                }
                val expectedWidth = if (compactFab) 960 else 1230
                check(bitmap.width == expectedWidth) { "Expected width $expectedWidth, got ${bitmap.width}" }
                File(output, "%02d.png".format(index)).outputStream().use {
                    check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
                }
                if (isSheet) {
                    instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
                    compose.waitForIdle()
                }
            }
        }
    }

    @Test
    fun captureDetailPrototypes() {
        val mode = InstrumentationRegistry.getArguments().getString("detailPrototypes")
        assumeTrue(mode == "true" || mode == "compact")
        val compact = mode == "compact"
        val directory = if (compact) "alicia-detail-compact" else "alicia-detail-prototypes"
        val output = File(instrumentation.targetContext.cacheDir, directory).apply { mkdirs() }
        val avatar = File(output, "avatar.png")
        assets.open("prototype-comparison/avatar.png").use { source ->
            avatar.outputStream().use { source.copyTo(it) }
        }
        val baseUrl = "http://127.0.0.1:1"
        val account = user(baseUrl, (1.2 * gib).toLong()).copy(avatarUrl = Uri.fromFile(avatar).toString())
        val shareArgs = ShareCreateArgs(ShareSelection(listOf(folders()[1])), baseUrl, "local-fixture")
        val shareViewModel = ShareCreateViewModel(shareArgs, AliciaRepository())
        val scene = mutableIntStateOf(1)
        val moveTarget = mutableStateOf<Long?>(null)
        var moveConfirmed = false
        compose.runOnUiThread { WindowCompat.setDecorFitsSystemWindows(compose.activity.window, false) }
        compose.setContent {
            AliciaCloudTheme {
                CompositionLocalProvider(LocalSoftwareKeyboardController provides null) {
                    key(scene.intValue) {
                        DetailPrototypeScene(
                            index = scene.intValue,
                            compact = compact,
                            account = account,
                            shareArgs = shareArgs,
                            shareViewModel = shareViewModel,
                            targetId = moveTarget.value,
                            onSelectTarget = { moveTarget.value = it },
                            onMove = { moveConfirmed = true },
                        )
                    }
                }
            }
        }
        for (index in 1..6) {
            compose.runOnIdle { scene.intValue = index }
            when (index) {
                1 -> {
                    compose.onNodeWithText("7 天").assertIsSelected()
                    click("永久")
                    compose.onNodeWithText("永久").assertIsSelected()
                }
                3 -> {
                    compose.onNode(hasSetTextAction()).performSemanticsAction(SemanticsActions.RequestFocus)
                    instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_MOVE_END)
                }
                4 -> compose.onNodeWithText("修改密码").assertIsNotEnabled()
            }
            compose.waitForIdle()
            Thread.sleep(350)
            val bitmap = if (index == 2) {
                checkNotNull(instrumentation.uiAutomation.takeScreenshot())
            } else {
                compose.onNodeWithTag("detail-prototype-frame").captureToImage().asAndroidBitmap()
            }
            if (!compact || index != 2) {
                val width = if (compact) 960 else 1230
                check(bitmap.width == width) { "Expected width $width, got ${bitmap.width}" }
            }
            File(output, "%02d.png".format(index)).outputStream().use {
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
            if (index == 2) {
                val targets = compose.onAllNodesWithText("强袭自由建模视频")
                targets[targets.fetchSemanticsNodes().lastIndex].performClick()
                click("移动到这里")
                compose.runOnIdle {
                    check(moveConfirmed)
                    check(moveTarget.value == folders()[1].id)
                }
            }
        }
    }

    @Composable
    private fun DetailPrototypeScene(
        index: Int,
        compact: Boolean,
        account: User,
        shareArgs: ShareCreateArgs,
        shareViewModel: ShareCreateViewModel,
        targetId: Long?,
        onSelectTarget: (Long?) -> Unit,
        onMove: () -> Unit,
    ) {
        val heightPx = if (compact) 2100 else when (index) {
            1 -> 2771
            2 -> 2880
            5 -> 2758
            6 -> 2747
            else -> 2726
        }
        val inset = PaddingValues(top = 38.dp, bottom = 0.dp)
        Box(
            Modifier.requiredSize(if (compact) 320.dp else 410.dp, (heightPx / 3f).dp)
                .testTag("detail-prototype-frame")
                .background(AliciaDesign.Background)
                .consumeWindowInsets(WindowInsets.systemBars),
        ) {
            when (index) {
                1 -> {
                    Box(Modifier.fillMaxSize().padding(top = 39.dp, bottom = 13.dp)) {
                        ShareCreateScreen(shareArgs, shareViewModel, {}, {}, {})
                    }
                    Box(Modifier.fillMaxWidth().height(13.dp).align(Alignment.BottomCenter).background(Color.White))
                }
                2 -> {
                    fileComparison(PaddingValues(top = 36.dp), shareArgs.baseUrl, false, setOf(folders()[1].id))
                    MoveTargetSheet(ExplorerUiState(moveTargetFolders = folders()), targetId, onSelectTarget, {}, onMove)
                }
                3 -> MeProfilePage(inset, account.nickname, false, account.avatarUrl, account, {}, {}, {}, {})
                4 -> MeSecurityPage(inset, "", "", false, {}, {}, {}, {})
                5 -> MeStoragePage(inset, account, {})
                6 -> MeUpdatePage(
                    inset,
                    VersionUpdateUiState(
                        currentVersionName = "0.1.14",
                        releaseNotes = "RAG 操作统一改为云端任务确认执行；移除旧本地写执行通道；提升执行安全性和稳定性。",
                    ),
                    {},
                    {},
                    {},
                )
            }
            if (index in 3..6) {
                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(14.dp).background(Color.White))
                AliciaBottomBar(AppTab.ME, {}, {}, Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp))
            }
        }
    }

    private fun click(label: String) = compose.onNodeWithText(label).performClick()

    @Composable
    private fun ComparisonScene(index: Int, baseUrl: String, images: Map<String, File>, compactFab: Boolean) {
        val height = if (compactFab) 700 else when (index) {
            1, in 6..8 -> 960
            in 9..15 -> 914
            else -> 916
        }
        val tab = when (index) {
            1 -> AppTab.HOME
            3 -> AppTab.ME
            in 9..15 -> AppTab.TRANSFERS
            else -> AppTab.FILES
        }
        val hasAdd = index != 2 && index != 3
        val profile = user(baseUrl, if (index == 1) 12L * gib else (1.2 * gib).toLong())
        val insets = PaddingValues(top = 34.dp, bottom = 0.dp)
        val uploadSheet = remember { mutableStateOf(false) }
        Box(
            modifier = Modifier
                .requiredSize(if (compactFab) 320.dp else 410.dp, height.dp)
                .testTag("comparison-frame")
                .background(AliciaDesign.Background)
                .consumeWindowInsets(WindowInsets.systemBars),
        ) {
            Scaffold(
                modifier = Modifier.fillMaxSize(),
                containerColor = AliciaDesign.Background,
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                floatingActionButton = {
                    if (hasAdd) {
                        Box(Modifier.padding(bottom = 14.dp)) {
                            AliciaFloatingAdd(onClick = { uploadSheet.value = true })
                        }
                    }
                },
            ) {
                when (index) {
                    1 -> HomeScreen(
                        insets, profile, baseUrl, "local-fixture",
                        HomeUiState(recentNodes = recent()), {}, {}, {}, {}, {},
                    )
                    2 -> AiChatPresentation(PaddingValues(top = 34.dp, bottom = 14.dp)) { modifier ->
                        AiConversationViewport(
                            state = AiChatUiState(
                                messages = listOf(
                                    AiChatMessage(1, AiChatAuthor.ASSISTANT, "你好，我是安安。你可以问我找文件、整理思路，或者先和我聊聊。"),
                                    AiChatMessage(2, AiChatAuthor.USER, "你好"),
                                ),
                                draft = "",
                                online = true,
                                sending = true,
                            ),
                            onAction = {},
                            userAvatarUrl = profile.avatarUrl,
                            userDisplayName = profile.nickname,
                            modifier = modifier,
                        )
                    }
                    3 -> MeMainPage(insets, profile, profile.avatarUrl, false, baseUrl, {}, {}, {}, {})
                    in 4..8 -> fileComparison(insets, baseUrl, index == 5)
                    else -> transferComparison(index, insets, images)
                }
            }
            if (index != 2) {
                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(14.dp).background(Color.White))
                AliciaBottomBar(tab, {}, {}, Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp))
            }
        }
        if (uploadSheet.value) {
            UploadSheet({ uploadSheet.value = false }, {}, {}, {})
        }
    }

    @Composable
    private fun fileComparison(insets: PaddingValues, baseUrl: String, includeFiles: Boolean, selected: Set<Long> = emptySet()) {
        FilesScreen(
            paddingValues = insets,
            explorer = ExplorerUiState(
                items = folders() + if (includeFiles) files() else emptyList(),
                hasLoadedFolder = true,
                selectedNodeIds = selected,
            ),
            trashMode = false,
            transfers = emptyList(),
            baseUrl = baseUrl,
            authToken = "local-fixture",
            onRefresh = {},
            onLoadMore = {},
            onSwitchTrash = {},
            onKeywordChange = {},
            onSearch = {},
            onClearSearch = {},
            onApplyFilter = {},
            onApplySort = {},
            onCrumb = {},
            onNodeClick = {},
            onNodeLongPress = {},
            onToggleSelection = {},
            onClearSelection = {},
            onSelectAll = {},
            onRenameSelected = {},
            onDownloadSelected = {},
            onShareSelected = {},
            onMoveSelected = {},
            onTrashSelected = {},
            onRestoreSelected = {},
            onDeleteSelectedForever = {},
            showSelectionDock = selected.isEmpty(),
        )
    }

    @Composable
    private fun transferComparison(index: Int, insets: PaddingValues, images: Map<String, File>) {
        val tasks = remember { mutableStateOf(transferTasks(images)) }
        TransferScreen(
            paddingValues = insets,
            tasks = tasks.value,
            selectedTab = if (index == 9 || index == 11) TransferPanelTab.UPLOADS else TransferPanelTab.DOWNLOADS,
            onTab = {},
            onCancel = {},
            onRetry = { id ->
                tasks.value = tasks.value.map { if (it.id == id) it.copy(status = TransferStatus.PREPARING) else it }
            },
            onTogglePause = { id ->
                tasks.value = tasks.value.map { if (it.id == id) it.copy(paused = !it.paused) else it }
            },
        )
    }

    private fun user(baseUrl: String, used: Long) = User(
        id = 7,
        phoneNumber = "",
        email = "229017464@qq.com",
        nickname = "青空",
        avatarUrl = "$baseUrl/avatar.png",
        homeBackgroundUrl = null,
        role = UserRole.USER,
        status = UserStatus.ACTIVE,
        createdAt = timestamp(date),
        storageQuotaBytes = 50 * gib,
        usedBytes = used,
        remainingBytes = 50 * gib - used,
    )

    private fun folders() = listOf(
        StorageNode(1, null, "对话形象帧动画文件", StorageNodeType.FOLDER, 0, null, null, timestamp("2026-08-18T11:14"), null),
        StorageNode(2, null, "强袭自由建模视频", StorageNodeType.FOLDER, 0, null, null, timestamp("2026-08-27T09:29"), null),
    )

    private fun files() = listOf(
        StorageNode(3, null, "add-verify-grid-2.png", StorageNodeType.FILE, 526 * 1024L, "png", "image/png", timestamp(date), null),
        StorageNode(4, null, "beam_immersive_final.png", StorageNodeType.FILE, 379 * 1024L, "png", "image/png", timestamp(date), null),
    )

    private fun recent() = listOf("有容乃大, 无需多言.mp4", "video_output_00001-audio.mp4", "video_output_00001-audio (3).mp4")
        .mapIndexed { index, name ->
            StorageNode(5L + index, null, name, StorageNodeType.FILE, 0, "mp4", "video/mp4", timestamp("2026-08-27T09:34"), null)
        }

    private fun timestamp(value: String) = LocalDateTime.parse(value).atZone(ZoneId.systemDefault()).toOffsetDateTime().toString()

    private fun transferTasks(images: Map<String, File>): List<TransferTask> {
        fun make(id: Long, kind: TransferKind, name: String, state: TransferStatus, sent: Int, total: Int, image: String, speed: Long? = null) =
            TransferTask(
                id = id, kind = kind, itemKind = TransferItemKind.FILE, title = name, status = state,
                sourceUri = Uri.fromFile(images.getValue(image.replace(".png", "-small.png"))),
                transferredBytes = sent * 1024L, totalBytes = total * 1024L,
                bytesPerSecond = speed,
                errorMessage = if (state == TransferStatus.FAILED) "网络连接中断" else null,
                canRetryUpload = kind == TransferKind.UPLOAD && state == TransferStatus.FAILED,
            )
        val up = TransferKind.UPLOAD
        val down = TransferKind.DOWNLOAD
        val done = TransferStatus.COMPLETED
        val running = TransferStatus.RUNNING
        val failed = TransferStatus.FAILED
        return listOf(
            make(1, up, "add-verify-grid-2.png", done, 526, 526, "grid.png"),
            make(2, up, "beam_immersive_final.png", done, 379, 379, "beam.png"),
            make(3, up, "add-verify-grid-3.png", running, 286, 526, "grid.png", 96 * 1024L),
            make(4, up, "beam_immersive_preview.png", failed, 96, 379, "beam.png"),
            make(5, down, "beam_immersive_final.png", running, 242, 379, "beam.png", 1_258_291),
            make(6, down, "add-verify-grid-2.png", done, 526, 526, "grid.png"),
            make(7, down, "add-verify-grid.png", failed, 128, 526, "grid.png"),
        )
    }
}
