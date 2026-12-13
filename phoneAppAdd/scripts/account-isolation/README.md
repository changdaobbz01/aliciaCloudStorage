# 账号异步结果隔离真机夹具

仅在隔离 checkout 显式运行。Identity 使用 `mainSite/mainSiteApi` 的真实控制器、账号、资料、密码、会话、权限与审计服务；Cloud API 使用真实网关、控制器和额度数据库。两者分别连接全新 H2，只有 COS 替换为本地文件存储。邮件、RAG 执行及索引关闭。

Identity 的 JPA 表由 Hibernate 建立，JDBC 审计和刷新会话表从 Identity V1 迁移中读取原始建表语句。H2 对 timestamp 默认值的 generated-keys 行为与 MySQL 不同，夹具移除 `issued_at` 默认值；真实服务仍显式写入同一时间值。此夹具验收业务和客户端回包，不代替 MySQL/Flyway 迁移验收。Cloud 当前用户缓存在本夹具关闭，以隔离确定的响应快照。

PowerShell 从云盘仓库根目录启动：

```powershell
$env:ALICIA_ACCOUNT_LAB = 'C:\temp\alicia-account-check'
$env:ALICIA_IDENTITY_CHECKOUT = '<3b549e7 的独立 mainSite checkout>'
$env:ALICIA_DEVICE_SERIAL = '<已授权真机序列号>'
$env:ALICIA_ADB = '<Android SDK>\platform-tools\adb.exe'
python phoneAppAdd/scripts/account-isolation/services.py
```

输出目录必须全新；端口只监听 `127.0.0.1:18962/18964/18965/18966`。服务运行器拒绝覆盖原有 Java 夹具，退出时仅移除自身写入且未变化的文件。另一个终端设置相同环境变量，等待 `ready` 后构建：

```powershell
$isolatedInit = (Resolve-Path phoneAppAdd/scripts/async-isolation/isolated.gradle).Path
./phoneAppAdd/gradlew.bat --offline -p phoneAppAdd -I $isolatedInit -PALICIA_API_BASE_URL=http://127.0.0.1:18965 -PALICIA_RAG_BASE_URL=http://127.0.0.1:18965/rag -PALICIA_RAG_EXECUTION_BASE_URL=http://127.0.0.1:18965/rag-execution -PALICIA_RAG_CLOUD_EXECUTION_ENABLED=false :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest
python phoneAppAdd/scripts/account-isolation/run.py after profile both
New-Item -ItemType File "$env:ALICIA_ACCOUNT_LAB\stop"
```

`profile` 为 12 场景 × 410dp/320dp，覆盖旧昵称/头像/同步回包、关闭重开和晚到关闭、账号与服务往返、当前失败重试、重复提交、真实资料字段及系统选图回执归属。既有全局加载遮罩保持，交错场景通过原有回调或会话事件模拟，不放开加载中的触摸。

`password` 为 10 场景 × 两种宽度，覆盖旧改密成功/401/503、新账号真实下载保留、关闭重开、往返同一用户与服务、重复提交、失败重试、晚到退出及原始服务地址/令牌/清理归属。改密确实提交后，原会话即使关闭了安全页仍需重新登录；新会话不受旧结果影响。旧密码和旧令牌被拒绝、新密码能登录，由真实 Identity 验证。

密码输入激活时，这台设备的截图接口可能返回空，语义也只提供掩码。安全页布局使用输入前的原始截图；关闭重开的输入保留通过掩码长度与后续真实改密登录验证，不绕过输入保护。测试 Activity 临时保持亮屏，结束后随 Activity 清除，不修改设备超时设置。

代理扣住真实读取或已提交写入后的响应，亦可注入延迟 401/503；每个测试创建独立普通用户及管理员。账号和令牌验证仍由真实 Identity 完成，JWT 解码只用于代理匹配延迟规则，不用于授权。日志不保存请求正文或完整令牌。

运行器只安装 applicationId 为 `com.alicia.cloudstorage.phone.asyncisolationcheck` 的 APK，拒绝正式包；恢复分辨率、密度，卸载两个临时测试包并移除自身的两个 reverse。若设备上有独立 `accountisolationpreview` 预览包，验收结束后切回该包。既有文件/分享的 140 项回归仍使用 `scripts/async-isolation` 的独立模拟身份夹具。

`admin` 为16场景 × 两种宽度，覆盖旧列表/错误、关闭重开、不同目标及旧回调、新旧管理员与服务往返、重复提交和503重试；真实创建普通用户/管理员、修改额度、重置密码后重新登录。普通用户的列表、建号、额度、重置接口由真实服务拒绝，管理员降权后移除缓存并拒绝旧角色令牌。`/lab/demote` 仅允许修改本夹具播种的账号，不对生产注册该入口。

`all` 合并资料12、改密退出10和管理员16场景，每种宽度38项，共76项。两个代理端口共享同一组隔离后端，用于服务地址归属检查，不代表两套租户数据库。管理员列表沿用既有全局账号目录权限。管理员提交中原有返回/取消禁用规则保持，实际弹层验证完成后关闭重开；在途关闭重开通过原有生命周期和回调模拟交错。

账号夹具构建默认API端口18965；既有文件/分享回归另以相同源码构建默认端口18765的临时APK，分别保留散列。安装包均仅用于本机调试，不复制到正式发布目录。

管理员写入完成会使在途目录快照失效，避免同账号的建号或额度结果被写入前的旧列表覆盖；补充真实读取后延迟返回的建号/额度交错用例。
