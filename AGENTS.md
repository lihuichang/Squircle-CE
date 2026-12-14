# AGENTS.md

本文件记录本仓库对 AI 协作的约定。新增约定请追加，不要删除历史条目。

## 提交约定

1. **每次提交必须在 `memos/` 目录留下备忘录**，文件名格式：

   ```
   memos/YYYYMMDD-HHmm-<short-hash>-<slug>.md
   ```

   - `YYYYMMDD-HHmm`：写备忘录的时间（本地时区）
   - `<short-hash>`：被描述的**那次代码提交**的短哈希（7 位），不是备忘录提交自身的哈希
   - `<slug>`：英文小写短横线简介，如 `saf-write-and-tree`

2. 备忘录内容至少包含：
   - 本次改动的动机与实现要点（按文件/模块组织）
   - 检索、踩坑、推理结论（报错原文、官方 issue 编号、版本结论、环境坑）
   - 验证情况（编译/测试命令与结果，失败的既有问题要标明"非本次引入"）

3. 提交流程：先提交代码 → 取短哈希 → 写 `memos/` 备忘录（必要时同步更新本文件）→ 再提交备忘录。

4. 只在本地提交，除非用户明确要求，否则不 `push`。

5. 提交身份使用本仓库局部配置：`user.name=lihuichang`、`user.email=lihuichang@sina.com`。

6. **每次提交同步更新版本号**（`app/build.gradle.kts`）：
   - `versionCode`：以克隆分叉点 `a16e1b2` 为 `10028` 基准，此后每多一次提交加 1
     （`versionCode = 10028 + 自 a16e1b2 起的提交数，含本次提交`）
   - `versionName`：使用提交当天日期，格式 `YYYY.M.D`，月份和天数不补 0

## 构建环境

- JDK 17：`H:\Build\jdk-17.0.12`，Android SDK：`H:\Build\Android\Sdk`
- `local.properties`（已 gitignore）保存签名配置，路径使用正斜杠，反斜杠在 properties 中会被转义吞掉
- 运行 gradle 命令建议关闭沙箱，否则 Kotlin 守护进程无法写 `%LOCALAPPDATA%\kotlin\daemon`，会退化为进程内编译（显著变慢）
