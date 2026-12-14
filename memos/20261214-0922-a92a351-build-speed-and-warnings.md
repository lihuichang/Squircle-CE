# 2026-12-14 09:22 · a92a351 · 编译提速尝试与编译警告清零

- 提交：`a92a351 build: fix compiler warnings and tune gradle daemons`
- 前置：`e3669a1 docs: add commit memo convention and SAF memo`

## 一、编译警告：改了什么

`assembleDebug`（冷构建、关缓存）里本仓库模块共 10 条警告，已全部消除：

| 位置 | 警告 | 处理 |
| --- | --- | --- |
| core-ui `DrawerState.kt:54` | `AnchoredDraggableState(...)` 构造器已弃用 | 保留旧构造器并加 `@Suppress("DEPRECATION")` + 注释说明（见下文取舍） |
| core-ui `DrawerState.kt:129/138` | `Suppression of error 'OPT_IN_MARKER_ON_WRONG_TARGET' might compile and work...` | 删除这两个 `@Suppress`（`targetValue` / `offset` 已不再需要） |
| feature-explorer/impl ×4 | `Cannot access 'SuFile' which is a supertype of 'RootFilesystem.Companion'` | 把 `filesystem-root` 的 libsu 依赖由 `implementation` 改为 `api` |
| feature-terminal/impl:69 | `static field EXTRA_BACKGROUND: String is deprecated` | 换成 `EXTRA_RUNNER` + `ExecutionCommand.Runner.APP_SHELL.getName()` |
| filesystem-base `FileModel.kt:28` | `This annotation is currently applied to the value parameter only...` | 给 `@Permission` 加 `@Target(AnnotationTarget.PROPERTY)` |

### 为什么 DrawerState 用 suppress 而不是迁移

Compose Foundation 1.10 的推荐写法是把阈值/动画移到

```kotlin
Modifier.anchoredDraggable(state, ..., flingBehavior = AnchoredDraggableDefaults.flingBehavior(...))
```

但 `AnchoredDraggableDefaults.flingBehavior(state, positionalThreshold, animationSpec)` **没有
velocityThreshold 参数**（源码 `AnchoredDraggable.kt` 里固定用 `AnchoredDraggableMinFlingVelocity` = 125 dp/s），
而本项目的抽屉手写阈值是 200dp / 400dp。迁移会让滑动手感明显变化（更容易被轻扫触发），
所以选择"保留行为 + 局部 suppress"，并用注释写明原因；等上游把 velocityThreshold 放出来再迁移。

### 为什么 libsu 要改成 api

`RootFilesystem.Companion : Filesystem.Mapper<SuFile>`，`toFileObject(): SuFile` 是公开 API，
`implementation` 会让消费方（feature-explorer/impl）拿不到 SuFile 的类型信息而报警告。改为 `api` 后
该模块的 POM/变体依赖会把 libsu 传给下游，警告消失，编译期行为不变。

### Termux EXTRA_BACKGROUND 的替代

`EXTRA_BACKGROUND`（boolean）在 termux-shared 里标了 `@Deprecated`，官方由
`EXTRA_RUNNER`（String）+ `Runner` 枚举取代：

- `Runner.APP_SHELL` → `"app-shell"`（原 `background = true`）
- `Runner.TERMINAL_SESSION` → `"terminal-session"`（原 `false`）

注意 Kotlin 里 **不要写 `Runner.APP_SHELL.name`**：那是枚举常量名 `"APP_SHELL"`；
要取 Termux 自己的名字必须显式调用 Java 方法 `getName()`。

## 二、仍然存在的两条警告（非本仓库代码）

1. `Warning: SDK processing. This version only understands SDK XML versions up to 3
   but an SDK XML file of version 4 was encountered.`
   - 来源：SDK 目录里的 `package.xml` 是 schema v4（`.../repository2/04`），由较新的
     command-line-tools 写入；当前 AGP 8.13.2 自带的 sdklib 只认到 v3。
   - 已确认 v4 的包：`build-tools/36.1.0`、`platforms/android-36`、`cmake/3.31.6`、
     `ndk/28.0.13004108`、`platform-tools`；`build-tools/35.0.0` 仍是 v3。
   - 处理：属于 SDK 工具链版本错配（提示原文就是"Android Studio 与命令行工具版本不一致"）。
     要么用与 AGP 匹配的 cmdline-tools 重装这些包，要么升级 AGP/Gradle；不改项目代码可以无视。
2. `WARNING: The option setting 'android.enableAppCompileTimeRClass=true' is experimental.`
   - 来源：**sora-editor 子模块自己的** `sora-editor/gradle.properties:41`。
   - 处理：属于 git submodule 内容，改动会让子模块变脏，故不动。

## 三、编译速度：测了什么、结论是什么

测量方式：`.\gradlew.bat ... --console=plain`，PowerShell `Stopwatch` 计时，
`--no-build-cache` 用于冷基准，构建均在关闭沙箱的条件下跑。

| 场景 | 基线 | 调优后 |
| --- | --- | --- |
| 冷构建（`--no-build-cache clean :app:assembleDebug`） | 137.2s | 135.7s |
| 冷构建（`clean :app:assembleDebug`，本地构建缓存热） | 61.6s | ~同量级 |
| 空构建（无改动，配置缓存命中） | — | 11.0s |
| `:app:assembleRelease`（两 flavor + R8） | — | 332s |

已改动内容（`gradle.properties`）：

```properties
org.gradle.jvmargs=-Xmx4096m -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC -Dfile.encoding=UTF-8
kotlin.daemon.jvmargs=-Xmx3072m -XX:+UseParallelGC
```

结论：**这两项只带来噪声级收益（137.2s → 135.7s）**，不是瓶颈。真正的瓶颈结构与数据：

- `--profile` 报告（2m41 的一次构建）：Startup 6.4s、Loading Projects 10.4s、
  Configuring Projects 12.8s、**Artifact Transforms 1m31**、Task Execution 12m14（并行累计）。
- 也就是说：正常（带缓存）构建的固定开销 ≈ 30s（启动 + 加载 + 配置），
  其余是 26 个模块的 Kotlin/KSP/Compose 编译；空构建 11s 已是这套结构的下限。
- `Artifact Transforms` 只在 `--no-build-cache` 时爆炸——这也说明**别用 `--no-build-cache` 日常构建**。

试过但无效（别重复尝试）：

- 把 kover 的 `subprojects { afterEvaluate { apply(plugin = "kover") } }` 关掉后重测：
  配置时间 23.5s vs 24s（同一状态重复测量才有意义，第一次 30.6s 是 build script 重新编译的假象）。
  —— kover 不是配置阶段的主因，不要为此改结构。
- `--offline` 不缩短时间（反而因为配置缓存 entry 不同而重建一次）。文件系统监听已经是 active
  （`--info` 有 `File system watching is active`），无需再加 `org.gradle.vfs.watch`。

**最大的"提速"其实来自环境**：沙箱内跑 gradle 会让 Kotlin 守护进程写不了
`%LOCALAPPDATA%\kotlin\daemon`，退化成进程内编译（8-10 分钟）；关掉沙箱后冷构建 2m16s。
这条已写进 `AGENTS.md`。

想更快只能从结构下手（本次未做，风险/收益需另行评估）：裁模块数量、
`assembleDebug` 只构建单一 flavor（`assembleFossDebug`）、或给 CI 配远端构建缓存。

## 四、验证

- `:app:assembleDebug`（冷、关缓存）通过，无本仓库 Kotlin 警告。
- `:app:assembleRelease` 通过（5m31s），产出 gms/foss 两个 release APK；
  `produce*ReleaseComposeMapping` 正常，确认 Kotlin 2.3.10 的 KT-83266 修复有效。
- `:feature-editor:impl:testDebugUnitTest` 全过。
- `:feature-explorer:impl:testDebugUnitTest` 113 个测试 11 失败 —— 与上次提交记录的
  Windows `File.separatorChar` 期望问题完全一致，**非本次引入**，未动生产代码。
- 测试源码编译（`compileDebugUnitTestKotlin`）无警告。
