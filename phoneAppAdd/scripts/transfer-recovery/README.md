# 传输生命周期隔离验收

在已授权 ADB 的真机上使用独立 applicationId `com.alicia.cloudstorage.phone.transfercheck`；不会覆盖正式应用。Cloud API 使用本地 H2，身份和 COS 使用已有隔离替身，端口仅监听 127.0.0.1 的 18764/18765。

从仓库根目录执行（ADB 需在 PATH 中，报告目录必须不存在）：

```powershell
python phoneAppAdd/scripts/transfer-recovery/run.py --serial <device-serial> --report-dir <new-report-directory>
```

增加 `--include-lock` 会在所有需交互的用例之后执行真实锁屏上传；结束后需要手动解锁手机。脚本恢复进入验收前的尺寸/密度，卸载自身两个包，移除自身 reverse 并停止隔离服务。不会修改发布 APK 或生产配置。

覆盖切后台、实际 force-stop 后的新 PID、原任务缺片补传、源文件失效后的系统文件重选、取消旧分片、保存位置权限失效后的系统保存重选、SHA-256 与不重复落盘、旧选择回执及账号/服务历史隔离、Room v1→v2 保留数据，以及常规/窄屏传输状态截图。prepare 阶段的 instrumentation 被真实 force-stop 终止是测试动作，后续恢复阶段必须获得 JUnit 成功回执。

历史记录只新增恢复所需的目录、请求指纹及分片会话编号；不记录登录 token、refresh token 或下载签名 URL。恢复由用户主动点击重试，不引入常驻后台传输。直传小文件在进程结束后结果不明时提示先核对原目录，不自动重发。

系统文件选择测试使用中文系统按钮，并仅按 `lifecycle-` 前缀的本夹具文件搜索和选择；不会遍历或记录用户现有文件内容。
