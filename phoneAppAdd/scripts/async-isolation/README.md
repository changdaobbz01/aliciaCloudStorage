# 真机异步结果隔离回归

显式启用的测试夹具：Storage API 使用真实控制器、服务、权限检查与 H2；身份和对象存储使用本地替身。两个服务地址共用 H2，用于验证客户端服务地址归属，不代表两个独立后端。代理在读取完成或保存已提交后扣住成功响应，也能注入延迟 401/503。`/lab/status` 提供确定性的到达、释放和服务端保存结果证据。

在隔离 checkout 中运行，要求 Python 3.10+、项目 JDK/Android SDK 和一台已授权的 Android 真机。测试 APK 使用独立包名 `com.alicia.cloudstorage.phone.asyncisolationcheck`，不操作正式应用。普通 instrumentation 未传 `asyncIsolation=true` 时跳过这些夹具。

PowerShell 从仓库根目录执行，输出目录必须全新：

```powershell
$env:ALICIA_ASYNC_LAB = 'C:\temp\alicia-async-check'
$env:ALICIA_DEVICE_SERIAL = '<adb devices 中的序列号>'
$env:ALICIA_ADB = '<Android SDK>\platform-tools\adb.exe'
python phoneAppAdd/scripts/async-isolation/services.py
```

上条命令保持运行。在第二个终端设置相同环境变量，等待输出目录出现 `ready`，然后构建并运行：

```powershell
./phoneAppAdd/gradlew.bat --offline -p phoneAppAdd -I phoneAppAdd/scripts/async-isolation/isolated.gradle -PALICIA_API_BASE_URL=http://127.0.0.1:18765 -PALICIA_RAG_BASE_URL=http://127.0.0.1:18765/rag -PALICIA_RAG_EXECUTION_BASE_URL=http://127.0.0.1:18765/rag-execution -PALICIA_RAG_CLOUD_EXECUTION_ENABLED=false :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest
python phoneAppAdd/scripts/async-isolation/run.py after preview both
New-Item -ItemType File "$env:ALICIA_ASYNC_LAB\stop"
```

`normal` 为 410dp，`narrow` 为 320dp；`both` 连续执行两种宽度。运行器保存日志和原始屏幕截图，拒绝跳过或少跑的测试；结束时恢复原分辨率、密度，删除自身设置的 reverse 和临时安装包。服务运行器只删除自己写入且内容未变的临时 Java 夹具。意外中断后先停止夹具并检查这些清理项。

预览覆盖关闭、切换文件、同文件重开、账号与服务切换、往返同一会话、旧错误和 ViewModel 清理；PDF 同时核对缓存文件归属和删除。所有断言均通过公开 ViewModel 回调和真实仓库网络调用，不修改正式接口或样式。

目录选择使用独立的请求代次：关闭、重开、更换分享、账号和服务后，旧成功/401/503 不得写目录、结束新请求的 loading 或影响登录状态。单独验收可将命令中的 `preview` 改为 `target`。

分享保存覆盖关闭重开、更换分享、账号和服务、旧成功/401/503 与新保存交错、连续调用去重，以及当前失败保留选择后正常重试。保存成功已在服务端提交时，关闭只丢弃其界面回写，不回滚复制；用例通过现有关闭回调模拟离开，保留原加载遮罩的触摸行为。可选 `save` 单独运行，`all` 跑全部 22 项 × 两种宽度。

状态模块拆分后的补充验收：`python phoneAppAdd/scripts/async-isolation/run.py after flows both` 运行 6 项 × 两种宽度，覆盖真实剪贴板去重/回执恢复、原生 Activity 重建/热深链/搜索入口、提取码错误/凭证过期重试及实际保存字节。剪贴板在独立包内备份和恢复，不记录其原内容。原有 `all` 仍为 22 项 × 两种宽度。
