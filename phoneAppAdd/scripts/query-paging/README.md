# Android 查询分页真机专项

从仓库根目录运行：

```powershell
python phoneAppAdd/scripts/query-paging/run.py --serial <ADB序列号>
```

报告目录可通过 `--report-dir` 指定一个不存在的新目录。`--methods` 接收以逗号分隔的测试方法名，用于逐步验收独立提交。

固定清单分别包含 205 个普通文件、文件夹、回收站文件和回收站文件夹。名称、大小与日期的顺序刻意不同，预期 ID 顺序封存在 `fixture.json` 中，由运行器检查 SHA-256。请求实际经过 CloudStorageApi 的查询、分页与排序，代理仅提供隔离身份和受控断网、延迟。

前四项用例覆盖七种排序的三页结果、排序弹窗到请求的连接、排序切换时丢弃旧页与清理选择，以及清除搜索和目录往返后的排序缓存。

后端仅监听本机 18788，代理仅监听本机 18789，数据库为临时 H2。Identity、额度账户和 COS 使用测试实现，RAG 执行和索引关闭。Android 临时包名为 `com.alicia.cloudstorage.phone.querypagecheck`，完成后删除临时应用和 ADB 反向映射。报告保留构建、后端、JUnit 真机日志及逐页请求 ID。

分类与类型筛选专项覆盖文档分类的 205 项分页、分类内搜索与清除、文件和文件夹类型筛选、跨页多选、断网重试、切条件旧页隔离，以及 340dp 宫格末项可达。
