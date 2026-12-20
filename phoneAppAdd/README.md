# Alicia Cloud Android Add

`phoneAppAdd` 是 Alicia 云盘移动端的新视觉正式版本，使用 Kotlin + Jetpack Compose 构建。业务层、API、ViewModel 状态机复用当前 `phoneApp`，UI 改为轻量白底蓝色体系，并作为 `/api/app-package/download/current` 的默认 APK 来源。

## 当前能力

- 手机号或邮箱 + 密码登录
- 邮箱验证码注册并自动登录
- 首页概览、空间使用进度、最近文件、文件分类入口
- 文件页：目录浏览、全盘分类、关键字搜索、文件/文件夹筛选
- 普通目录列表和网格每次加载 100 项。下一页加载失败时保留已有文件，可在底部重试。文件页支持在当前目录搜索并分页；首页不提供检索入口。
- 文件操作：自建文件/文件夹选择页、批量逐文件上传、新建文件夹、预览、下载、分享、移动、删除到回收站
- 批量操作：多选下载 ZIP、移动、删除、回收站恢复和彻底删除
- 操作边界：批量移动/删除/恢复/彻底删除最多 500 项，ZIP 打包下载最多 100 项，单个分享最多 20 项，分享保存最多 500 项
- 传输管理：底部导航独立页面、下载/上传进度、失败态、下载失败重试。超过 20 MiB 的文件使用分片上传，断网后可在当前传输页重试，同一任务只补服务端缺失的分片。合并前可取消
- 分享链接：剪贴板/深链识别、提取码校验、选中内容保存到网盘，并保留分享文件/文件夹下载协议能力
- 管理员页：创建账号、调整额度、重置密码
- 账号面板：头像、昵称、密码、正式服务接入、退出登录
- 登录态：启动时使用 refresh token 续签，缺失或失效时清理本地会话并提示重新登录

这个工程使用正式 `applicationId = "com.alicia.cloudstorage.phone"`，用于覆盖旧移动端并承接后续更新。源码 `namespace` 仍保持 `com.alicia.cloudstorage.phone`。

正式版本保留内置 APP 更新检测，便于用户收到后续版本更新提示。

## 默认联调地址

当前默认连线上服务：

- 云盘 API：`https://windwindwind-alicia.cn`
- RAG：`https://windwindwind-alicia.cn/rag`

如需覆盖默认地址，可通过 Gradle 属性或 `local.properties` 配置 `ALICIA_API_BASE_URL`。

普通的 `ALICIA_API_BASE_URL`、`ALICIA_RAG_BASE_URL`、`ALICIA_RAG_EXECUTION_BASE_URL` 和云端执行开关只用于 Debug 构建。Release 包固定采用正式 API、`/rag` 与 `/rag-execution`；确需构建其他正式环境时，必须显式使用 `ALICIA_RELEASE_API_BASE_URL`、`ALICIA_RELEASE_RAG_BASE_URL`、`ALICIA_RELEASE_RAG_EXECUTION_BASE_URL` 和 `ALICIA_RELEASE_RAG_CLOUD_EXECUTION_ENABLED`，避免本地地址或开发开关意外进入发布包。客户端本地 RAG 写执行器及其构建开关已经删除。

## 本地运行

1. 在 Android Studio 中打开 `phoneAppAdd`
2. 如需覆盖默认后端地址，可参考 `local.properties.example`
3. 同步 Gradle 并运行 `app`

## 可选本地配置

可以在 `phoneAppAdd/local.properties` 里追加：

```properties
ALICIA_API_BASE_URL=https://windwindwind-alicia.cn
```

如果你要临时切回本地开发环境，也可以改成例如：

```properties
ALICIA_API_BASE_URL=http://10.0.2.2:8090
ALICIA_RAG_BASE_URL=http://10.0.2.2:8091
ALICIA_RAG_EXECUTION_BASE_URL=http://10.0.2.2:8094
ALICIA_RAG_CLOUD_EXECUTION_ENABLED=false
ALICIA_RAG_CONFIRMATION_MESSAGE=确认
```

如果连接的是 USB 真机，将 `ALICIA_RAG_BASE_URL` 配为 `http://127.0.0.1:8081` 后，使用下面的脚本安装。它会检查本地 RAG、安装 Debug 包、重建 `adb reverse`，并从设备侧验证健康接口；脚本可以从仓库根目录或 `phoneAppAdd` 目录调用。需要联调云端执行通道时追加 `-EnableCloudExecution`；脚本会同时检查 `ragExecution` 的 `8084` 端口并显式打开本次 Debug 构建的云端执行开关：

```powershell
.\scripts\install-debug-device.ps1
.\scripts\install-debug-device.ps1 -EnableCloudExecution
```

手机重连或重启后，`adb reverse` 可能失效。只恢复连接而不重新安装时可执行：

```powershell
.\scripts\install-debug-device.ps1 -SkipInstall
```

需要在真机验证云端 RAG 时，不必修改或删除本地 `local.properties`。使用云端安装脚本即可让本次 Debug 构建显式采用正式地址，并移除设备上的 RAG 端口反向映射，避免本地服务掩盖云端问题；脚本同样与当前调用目录无关。云端执行开关默认关闭，只有显式传入 `-EnableCloudExecution` 才会为本次 Debug 构建开启：

```powershell
.\scripts\install-cloud-device.ps1
.\scripts\install-cloud-device.ps1 -EnableCloudExecution
```

发版前建议在仓库根目录运行统一 readiness 检查，它会同时覆盖 `phoneApp` 与 `phoneAppAdd` 的正式服务入口、Identity refresh/logout 契约和登录态过期处理：

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File deploy/scripts/check-android-release-readiness.ps1
```

准备正式下载 APK 时，在仓库根目录运行：

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File deploy/scripts/generate-android-release-keystore.ps1
. deploy/generated/android-signing/<timestamp>/android-release-signing.env.ps1
powershell -NoProfile -ExecutionPolicy Bypass -File deploy/scripts/prepare-android-release-package.ps1 -ReleaseNotes "填写本次正式更新说明"
```

首次发版先生成 Android release keystore，并妥善备份 `deploy/generated/android-signing/` 下的私有文件。之后加载生成的 `android-release-signing.env.ps1`，准备脚本会构建并签名 `phoneAppAdd` Release APK，确认正式包名为 `com.alicia.cloudstorage.phone`，输出到 `deploy/generated/android-release-packages/`，并生成 SHA-256、发布清单、`release-notes.txt` 和管理员上传 helper。

需要直接更新服务器上的当前 APK 时，用一键发布脚本：

```powershell
. deploy/generated/android-signing/<timestamp>/android-release-signing.env.ps1
powershell -NoProfile -ExecutionPolicy Bypass -File deploy/scripts/publish-android-release-package.ps1 -ReleaseNotes "填写本次正式更新说明"
```

脚本默认发布 `phoneAppAdd`，会打包签名、登录 Identity 管理员账号、上传 `/api/admin/app-package`，并校验 `/api/app-package/version` 和 `/api/app-package/download/current`。如需发布已准备好的目录，可追加 `-SkipPrepare -PackageDir deploy/generated/android-release-packages/phoneAppAdd/<dir>`。

如果希望服务器执行云盘更新命令时顺带发布 Git 里的 APK，先把本地已签名产物整理到仓库当前发布目录：

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File deploy/scripts/stage-android-git-package.ps1
```

脚本会写入 `deploy/android-app-package/current.apk`、`version-name.txt`、`release-notes.txt` 和 `current.apk.sha256`。提交推送后，服务器侧 `deploy/scripts/update-cloud-production.sh` 会在默认 `ALICIA_PUBLISH_ANDROID_APP_PACKAGE=auto` 下检测并发布这个 APK。

正式环境的 RAG 健康检查地址是 `https://windwindwind-alicia.cn/rag/api/health`，执行服务依赖健康地址是 `https://windwindwind-alicia.cn/rag-execution/api/health/dependencies`。本地分别使用 `http://127.0.0.1:8081/api/health` 与 `http://127.0.0.1:8084/api/health/dependencies`，两者互不覆盖。

独立启动 RAG 时，还必须给 RAG 进程配置可信的 CloudStorageApi 地址，否则文件查询和目标目录匹配会被安全地跳过。例如移动端连接线上 API 时：

```powershell
$env:ALICIA_STORAGE_API_BASE_URL="https://windwindwind-alicia.cn"
.\mvnw.cmd -pl rag spring-boot:run
```

Docker Compose 环境使用 `http://api:8080`。这个地址只能由服务端部署配置，不能由移动端请求动态指定，避免把用户登录令牌转发到不可信地址。

本地启动前需要确保当前终端进程真正继承了 DeepSeek 配置。若密钥保存在 Windows 用户级环境变量中，可先同步到当前终端，再启动 RAG：

```powershell
$env:DEEPSEEK_API_KEY=[Environment]::GetEnvironmentVariable("DEEPSEEK_API_KEY", "User")
$env:ALICIA_STORAGE_API_BASE_URL="https://windwindwind-alicia.cn"
.\mvnw.cmd -pl rag spring-boot:run
```

启动后访问 `http://127.0.0.1:8081/api/health`。其中 `deepseekConfigured` 和 `storageApiConfigured` 都应为 `true`；该接口只返回配置状态，不返回任何密钥。目录列举默认最多返回 50 项，可通过 `ALICIA_RAG_CANDIDATE_BINDING_DIRECTORY_LIST_MAX_RESULTS` 调整。

`ALICIA_RAG_CLOUD_EXECUTION_ENABLED` 控制新的云端执行确认路径，默认必须保持 `false`。即使发布构建显式开启，该能力仍只对 Identity 返回 `appRoles.rag=RAG_ADMIN` 的账号生效；客户端门禁与服务端确认权限必须同时通过，普通账号不会进入云端确认路径。启用后，确认按钮只向 `ragExecution` 提交 `executionId + expectedVersion`，通过状态查询展示排队、执行、重试和终态；客户端不会重新提交 ActionPlan，也不会解释服务端 method/path/body。任务确认后由云端持久化执行，离开页面或客户端网络中断不会撤销任务。

客户端不再包含本地 RAG 写操作执行器。缺少有效 `executionReference`、云端通道关闭或确认请求失败时，客户端只显示不可执行提示，不会解释或提交 `backendActionDraft`。本地文件字节上传、页面导航、预览和系统分享仍属于客户端能力；组合上传只能在已有云端任务进入 `WAITING_CLIENT_INPUT` 后继续。

`ALICIA_RAG_CONFIRMATION_MESSAGE` 用于配置用户点击“确认计划”后，移动端发给 RAG 的确认短语；RAG 会根据该短语继续生成受控的 `backendActionDraft`。

## 界面模块

AI 对话中断恢复沿用现有输入框和发送按钮。失败或 final 前断流时恢复问题，由用户主动重发；收到 final 后连接断开仍保留结果。当前会话按账号 ID、API 和 RAG 地址保存有界检查点，最多保留最近 8 条消息及每条 20 个文件结果，不保存令牌、签名地址、附件选择或执行确认控件。实际结束进程时，未完成请求会清除不确定的会话、恢复原问题及目录上下文，并明确提示确认后重发；已完成的只读会话可在登录续期后继续。旧的无账号归属会话 ID 在首次读取时丢弃。[隔离真机验收](scripts/conversation-recovery/README.md)

`ui/AliciaCloudApp.kt` 负责应用入口、身份分支、全局消息和弹层。登录、注册和邮箱找回密码的界面集中在 `ui/LoginScreen.kt` 与 `ui/PasswordRecoveryForm.kt`，通过参数和回调接入身份服务。

文件操作弹层位于 `ui/FileOperationSheets.kt`，包含上传、新建文件夹、文件操作菜单和移动目标选择。文件操作菜单可纵向滚动，窄屏中的最后一项可完整滚动到视口内；菜单内容、配色和业务回调沿用原实现。确认、预览和更新提示及进度位于 `ui/AppDialogs.kt`，更新下载中的按钮和返回行为继续沿用原限制。

页头按钮、头像、选择指示、分组描边与加载／错误／空状态位于 `ui/SharedPresentation.kt`；文件缩略图、类型展示和对应辅助方法位于 `ui/NodePresentation.kt`。共享组件沿用原函数签名、资源和状态键，`MainShell` 及 ViewModel 的业务状态生命周期保持原作用域。

`SharedDialogsTest` 以 instrumentation 参数 `sharedDialogPrototypes=true` 采集 18 个固定数据的弹层与预览状态，截图位于应用缓存 `shared-dialog-prototypes`。追加 `verifyScrollableActions=true` 会验证文件菜单最后一项完整可达并保留末行截图。更新按钮仅验证回调，测试不会下载安装包。

首页及欢迎区、容量卡、分类、最近文件位于 `ui/HomeScreen.kt`，首页与 AI 对话页继续共用原人物素材和页头组件。主底栏、中央 AI 入口、悬浮添加及底栏轮廓位于 `ui/MainNavigation.kt`。

`ui/MainShell.kt` 承载主页面切换、AI 打开和返回、系统文件选择器及上传／下载／分享接线。框架状态、`remember`／`rememberSaveable` 的键与注册顺序沿用原实现，Activity Result 回调仍与框架处于同一作用域。

分享接收主页面、剪贴板链接提示和提取码区域位于 `ui/IncomingShareScreen.kt`；目录树、父子节点选择展示和选中大小统计位于 `ui/IncomingShareTree.kt`；保存目标选择、目标行和底部保存区域位于 `ui/IncomingShareSaveTarget.kt`。页面沿用原有接口与回调，提取码输入仍以分享码作为 `rememberSaveable` 的键；鉴权、请求代次、父子选择规则与保存执行继续由原 ViewModel 和 `ShareTreeSelection` 管理。

`IncomingShareScreenTest` 通过 instrumentation 参数 `incomingSharePrototypes=true` 导出固定数据的 12 个分享接收状态，涵盖提取码、目录展开、保存位置弹窗、登录提示、不可用分享、禁止保存、保存中及空状态。截图位于临时应用缓存的 `incoming-share-prototypes`，可在 410dp 和 320dp 视口分别采集。

原型对照中，常规宽度使用 `prototypeComparison=true`；窄屏使用 `prototypeComparison=compact-fab` 并设置 `captureCompactPrototypes=true`，可导出首页、文件和传输的五张 320dp 截图。

共享颜色与主题位于 `ui/AliciaTheme.kt`，表单、选项按钮和卡片描边位于 `ui/AddControls.kt`，已确认的图标资源映射与绘制入口位于 `ui/AliciaIcons.kt`。文件列表继续由 `ui/FilesScreen.kt` 承载，查询与分页规则由 `ExplorerRequestPolicy.kt` 管理。修改单个页面时优先在对应模块内完成，并复用共享样式与资源。

传输列表、筛选、日期分组和任务行位于 `ui/TransferScreen.kt`。任务类型与展示状态模型位于 `ui/TransferModels.kt`，进度、大小、速度文案和操作可用性集中在 `ui/TransferPresentation.kt`。页面通过原有回调接入 `MainViewModel`，上传／下载、分片恢复、暂停和取消仍由原执行逻辑处理；账号与服务地址的历史隔离继续由 `TransferHistoryCoordinator` 管理。

“我的”入口、子页导航和表单状态位于 `ui/MeScreen.kt`；主页与账号卡片位于 `ui/MeMainPage.kt`；资料、密码、空间、版本和服务信息页位于 `ui/MeSettingsPages.kt`。退出先显示二次确认，确认后调用原退出回调。密码在离开安全页或切换账号后清空，待确认的退出操作不会带到另一个账号。

账号管理及旧团队入口位于 `ui/MeAdminPages.kt`，新建账号、额度、重置密码表单位于 `ui/AccountAdminDialogs.kt`。管理弹窗按当前账号和管理员权限保存状态，账号或角色变化时关闭并清空。创建账号请求显式发送服务端要求的 `inheritAdminBackground=false`，沿用移动端现有的独立账号资料设置。

## 查询排序与分页

文件列表、分类、类型筛选与回收站共用每页 100 项的追加加载和失败重试，选择可以跨已加载页面保留。文件列表与搜索的名称、日期和大小排序由服务端完成，界面按返回顺序展示。排序条件进入查询状态，切换时重新加载第一页并清空旧选择；旧页响应通过查询条件和请求代次校验，目录缓存随排序切换失效。综合排序沿用各接口默认值，文件按名称升序，回收站按删除时间降序。

恢复或永久删除后，回收站从第一页重新查询，并更新总数和选择，避免末页为空或继续使用旧页码。

新增查询验收入口为 `python phoneAppAdd/scripts/query-paging/run.py --serial <序列号>`，在隔离 Storage API 与 H2 中使用固定的 205 项数据核对跨页 ID 和顺序。其配置、样本与运行说明见 [查询分页专项](scripts/query-paging/README.md)。

## 文件列表真机回归

在仓库根目录用 Python 3.9+、项目 JDK、Android SDK 和已授权的 ADB 设备运行：

```powershell
python phoneAppAdd/scripts/search-paging/run.py --serial <ADB设备序列号>
```

脚本启动本机 CloudStorageApi 和 H2，使用回环端口 18786、18787、独立调试包和模拟身份。最终输出的报告目录包含构建日志、JUnit 真机结果和逐页文件 ID。小米设备弹出 USB 安装提示时点「继续安装」。固定清单共 205 个匹配文件，其中当前目录 105 个。八项专项覆盖两个搜索入口、断网重试、换词、切目录、切搜索范围、多选以及窄屏宫格。

## 后续建议

- 使用同一 Android release keystore 持续发版，保证后续 APK 可以平滑升级
- 按新 UI 风格继续细化 PDF / 音视频内嵌预览
- 按实际使用需求评估离线缓存和分类统计
