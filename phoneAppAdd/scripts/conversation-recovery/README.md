# AI 只读对话中断恢复验收

固定六类用户场景，使用独立包名 `com.alicia.cloudstorage.phone.airecoverycheck`，隔离 Identity、API V21、RAG 与 Redis，按需连接真实模型。沿用正式 AliciaCloudApp、MainViewModel、会话 ViewModel 和预览入口。验收不覆盖正式安装包，不连接生产，不开放任务登记。

冻结数据位于 `test/rag-e2e/readonly-conversation-recovery-2026-12-20.json`，SHA-256 为 `fe43788309e5b6eccff062f2d32a741b8f8fb8763724c64fcb8a950adb4f8192`。六类场景为：

| 场景 | 主要门槛 |
| --- | --- |
| A01 请求前失败 | 问题返回输入框，恢复后主动发送并打开正确文件。 |
| A02 部分回答后断流 | final 前正常 EOF 也视为中断，不自动再发普通请求；主动恢复后的文件 ID 与目录正确。 |
| A03 final 后断连 | 保留结果，不重复请求，预览及返回可用。 |
| A04 切后台与锁屏 | 返回后结果与实际终态一致，锁屏由用户手动解锁后继续验收。 |
| A05 真实进程结束 | 以新 PID 重开，恢复问题并主动发送；完成后再次重开，恢复结果与会话追问。 |
| A06 账号与服务切换 | 延迟旧账号回包不能进入新账号；服务切换后不载入旧服务消息，实际查询与预览仍受当前账号约束。 |

隔离网关使用 `127.0.0.1:19000`，第二服务地址为 `127.0.0.1:19001`，两者都需要单独的 ADB reverse。真实 RAG 响应通过网关注入 final 前/后 EOF 或等待释放，不替换模型结果。合成文件对象仅通过字节一致的本地能力地址用于真机传输。

`ConversationRecoveryDeviceTest` 仅在显式指定 `recoveryTask` 后运行。测试入口示例：

```powershell
adb -s <serial> shell am instrument -w -r -e recoveryTask A02 -e recoveryPhase acceptance -e class com.alicia.cloudstorage.phone.ui.ConversationRecoveryDeviceTest com.alicia.cloudstorage.phone.airecoverycheck.test/androidx.test.runner.AndroidJUnitRunner
```

A05 的 `recoveryStage=prepare` 会等待外部执行真实 force-stop；随后以 `restore`、`completed` 两阶段分别核对未完成和已完成请求。A04 的 `recoveryStage=lock` 会锁屏并等待用户解锁。测试脚本只允许清理自己的独立应用、端口、夹具与容器，并恢复原尺寸和密度。

`RagConversationStoreTest` 另行核对相同会话的新旧写入者交错，以及账号/服务之间的检查点隔离。连接协议沿用原接口，只有流式接口明确返回不支持时才使用兼容请求；不确定的网络或协议中断由用户决定重发。

本次完整网关、初始化脚本、隔离配置及逐轮证据归档在工作区 `outputs/alicia-ai-conversation-recovery-20261220/`。最终验收报告同时记录源码、安装包摘要、实际模型来源、410dp/320dp 截图、目录和文件 ID、无业务写入及清理结果。通过固定场景后关闭本批，不滚动扩展结构优化或识别语法专项。
