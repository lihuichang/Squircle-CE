# 文件历史重命名 + diff 预览重建（e442ee7）

## 动机

7b07181 引入的功能被命名为「版本历史」，与「文件的版本」语义不符，实为「文件历史」（自动保存 / 打开 / 恢复快照）。同时用户提出 5 项改进：设置页操作布局、相对时间提示、diff 预览的导航与折叠、正则 `.` 匹配换行开关。

## 重命名映射

| 旧 | 新 |
| --- | --- |
| `core.versions` | `core.history` |
| `VersionStore` / `VersionModel` / `VersionGroupModel` / `VersionOrigin` | `FileHistoryStore` / `FileHistoryEntry` / `FileHistoryGroup` / `FileHistoryOrigin` |
| `FileVersionEntity/Dao` | `FileHistoryEntity/Dao` |
| `VersionInteractor(Impl)` | `FileHistoryInteractor(Impl)` |
| `VersionHistoryDialog/Screen/ViewModel/ViewState` | `FileHistory*` |
| `VersionPreviewState` | `FileHistoryPreviewState` |
| `VersionDiff` | `HistoryDiff`（`LineDiff` 保留） |
| `editor_versions_*` / `settings_versions_*` / `settings_header_versions_*` | `*_history_*` |
| 表 `tbl_file_versions` | `tbl_file_history` |
| 偏好键 `version_*` | `file_history_*` |
| 快照目录 `files/versions` | `files/file_history` |

`api/versions` 目录一并改为 `api/diff`（内容已不是「版本」）。跨文件重命名全部用 `git mv`，保留 file history。

## 数据库 7 → 8（破坏性）

`MIGRATION_7_8`：`DROP TABLE tbl_file_versions` → 新建 `tbl_file_history` + 索引 `index_tbl_file_history_file_key_created_at`。旧历史数据按用户确认全部丢弃，其它表不受影响；`MIGRATION_6_7` 保持原样（仍写旧表名），这样 6 → 7 → 8 的顺序迁移依然正确。

偏好键不做回填（四项历史设置回默认），旧键留在 SharedPreferences 中不再读取；启动访问 `Directories.fileHistoryDir` 时顺手 `deleteRecursively` 掉旧 `files/versions` 目录。

`schemas/.../8.json` 由 Room 构建生成并入库；`MigrationTest.ALL_MIGRATIONS` 加入 7_8 并补用例。

## 设置页

- 「清空所有历史记录」从分组列表末尾移到「占用空间 / 文件数」下方，同一行右侧放「清空未改动文件」（`trailingContent` 里的 `TextButton`，子 clickable 消费事件，不会误触整行）；
- 该动作无二次确认，执行后 Toast「已清理 N 个文件的历史」；列表为空或执行中两个动作都置灰；
- 清空未改动的判定放在 DAO：`GROUP BY file_key HAVING COUNT(*) = 1 AND SUM(CASE WHEN pinned = 1 THEN 1 ELSE 0 END) = 0`；
- 列表与「快照设置」之间补 `HorizontalDivider`；
- 总数文案改为「N 个文件 · M 条历史记录」，分组为「M 条历史记录 · 大小」。

## 相对时间

新增 `core-ui/.../ds/extensions/RelativeTime.kt`：< 1 分钟「刚刚」、< 60 分钟按分钟、< 24 小时按小时、< 30 天按天、< 365 天按月（30 天）、否则按年；英文用 plurals。设置页分组列表、编辑器列表、两处预览标题都显示「yyyy-MM-dd HH:mm · 2 分钟前」，`now` 在进入界面时取一次。

## diff 预览（阶段一 + 阶段二）

阶段一（交互）：
- 共享布局 `api/diff/HistoryDiffLayout.kt`：把 `HistoryDiff.rows` 转成 `DiffItem.Line / Gap / Collapse`，并给出每个改动块的起始 item 位置；上下文行数之外的未改动段折叠为「展开 N 行」，展开后保留「收起 N 行」；
- 两处预览只做薄渲染：打开时定位到首处差异并上移 1/3 视口，无差异停在开头；底部左侧「上一个 / 下一个 / 差异 n/N」、右侧「恢复」；当前改动块加深底色 + 左侧 3dp 主题色竖条，`drawBehind` 绘制不影响布局；
- 行号显示快照侧（恢复后的行号），删除行留空；编号先对整份 diff 生成再折叠，避免折叠后编号偏小；
- 行号列宽度按最大行号位数自适应（`digits * 8 + 4` dp），并加 `maxLines = 1, softWrap = false` 防折行；
- 上下文行数选择放在预览页右上 ⋮，用嵌套 `AlertDialog` + 单选列表（1/3/5/10），持久化到 `fileHistoryDiffContext`，默认 3；编辑器右上角已有「另存」图标，⋮ 与其并排不遮挡。

阶段二（内存）：
- `api/diff/LineSource.kt`：只保存行尾偏移与行哈希两个 `IntArray`，行文本按需 `substring`；比较先用哈希、再比长度、最后 `regionMatches`，哈希碰撞也不会误判；
- `DiffRow` 改为 `(type, index)`，不再持有行文本，`HistoryDiff.textOf(row)` 按需生成，预览只对可见行取文本；
- Myers 的 trace 从 `ArrayList<HashMap<Int, Int>>` 改为 `ArrayList<IntArray>`（每步只存 `[-d, d]` 窗口），去掉装箱；回溯窗口外取值按 0 处理，与原「缺键取 0」等价；
- 差异量上限自适应：`(25_000_000 / (n + m)).coerceIn(400, 1200)`，小文件可完整 diff 整文件重写，2 万行文件约 625；
- 行数上限 3000 → 20000；
- 超长行（> 500 字符）只在渲染时截断并补 `…`，`textOf` 仍返回完整内容，恢复与导出不受影响；截断点落在高位代理时回退一位，避免拆开 emoji。

## 正则 `.` 匹配换行

`SearchState.dotAll` + `onDotAllClicked`，`FindMenu` 仅在正则开启时显示「. 匹配换行」项，`CodeEditor.applySearch` 在 `regex && dotAll` 时给模式串加 `(?s)` 前缀。不加 m / g 开关，也不改现有异常处理（按用户要求）。sora-editor 为子模块，未改动。

## 踩坑与结论

- `DropdownMenu` 挂在与全屏 `Dialog` 不同的 Popup 窗口上，菜单能弹出但点击无响应（触摸事件收不到），所以上下文行数选择改用嵌套 `AlertDialog`；
- 行号在「输出可见行时递增」会导致折叠后编号偏小（截图里「展开 4 行」之后仍是 51，正确应为 55），必须先编号再折叠；
- `Text` 固定宽度但内容超宽会折行，把该行行高撑高导致与代码错位，因此行号列既做自适应宽度又限制单行；
- Kotlin `String.regionMatches(thisOffset, other, otherOffset, length)` 可在不分配字符串的前提下比较子串，配合预计算哈希即可避免 `split('\n')` 的长驻副本。

## 验证

- `:core-common:testDebugUnitTest`、`:feature-editor:impl:testDebugUnitTest`、`:feature-settings:impl:testDebugUnitTest` 全部通过（含新增 `HistoryDiffLayoutTest` 7 例、`LineDiffTest` 的尾换行 / 随机一致性 / 整文件重写 / 超长行用例、`FindReplaceTest` 的 dotAll 用例、`FileHistoryStoreTest` 的 deleteUnchangedGroups 用例）；
- `:core-common:compileDebugAndroidTestKotlin`、`:app:assembleDebug` 通过；
- `schemas/.../8.json` 已生成并提交。

未提交前的手工检查：新旧字符串键在 en / zh / zh-rTW 三语齐全；`MIGRATION_7_8` 建表语句与 `8.json` 一致。
