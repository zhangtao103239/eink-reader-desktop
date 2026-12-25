# 墨水阅读 · 桌面端

纯 Java 17 + Swing 零第三方依赖的桌面小说阅读器，**终端 / TUI 风格界面**，默认浅色（白底，与系统标题栏一致），可一键切换深色终端风；与安卓端《墨水阅读》**同协议局域网同步**，可双向合并阅读进度、分组、书签并互传缺失的 TXT / EPUB。

## 构建与运行
```bash
cd ~/workspace/eink-reader-desktop
./bin/build.sh          # 生成 dist/eink-reader.jar（约 190 KB）
./bin/eink-reader       # 启动
./bin/eink-reader --books /path/to/books   # 临时指定书库目录
```
- 启动器会优先用 `$JAVA_HOME/bin/java`，否则用 `/home/zhangtao/jdk17/bin/java` / 系统 `java`
- 桌面图标：`~/.local/share/applications/eink-reader.desktop` 已安装
- 配置目录：`~/.config/eink-reader/`（`settings.json`、`shelf.json`、`fonts/`）
- 默认书库目录：`~/Books`（可在「设置 → 同步」里通过快捷键 `B` 修改），扫描其中的 `.txt` / `.epub`

## 终端风交互
**书架窗口（主界面）**

| 按键 | 作用 |
|---|---|
| `j` / `k`、`↑` / `↓` | 移动选中行 |
| `Enter` | 打开选中书；选中分组标题时进入该分组 |
| `S` | 扫描书库目录（TXT / EPUB） |
| `O` | 切换排序（最近阅读 / 标题 / 大小 / 文件时间） |
| `M` | 管理模式：`G` 改分组、`X` 重命名标题、`D` 从书架移除（不删文件） |
| `G` | 给选中书设置/新建分组（`M` 模式外也可用） |
| `/` | 过滤书库（Esc 清除） |
| `Y` | 同步浮层（局域网共享/发现 + progress.json 导出导入） |
| `C` | 设置浮层（排版、字体、同步） |
| `B` | 修改书库目录 |
| `Esc` | 逐级返回（关闭浮层 → 退出分组 → 退出管理模式） |
| `Q` | 保存进度并退出 |

**阅读窗口**

| 按键 / 鼠标 | 作用 |
|---|---|
| `空格`、`PgDn`、`→`、`↓`、`j`、`l`、滚轮向下 | 下一页 |
| `PgUp`、`←`、`↑`、`k`、`h`、滚轮向上 | 上一页 |
| 点击屏幕左 30% / 右 30% / 中间 40% | 上页 / 下页 / 切换工具栏 |
| 左右滑动（拖动 ≥50px） | 左滑下一页，右滑上一页 |
| 长按 0.5 秒、`Enter`、`M` | 呼出/收起底部工具栏 |
| `T` | 目录浮层（Tab 切到书签·搜索） |
| `B` | 当前页加书签（重复位置不重复加） |
| `/` | 全文搜索浮层（关键词回车搜索，最多 300 条） |
| `C` | 阅读设置（字号、行距、字重、四边距、缩进、主题、字体、同步） |
| `=` / `-`（或 `+` / `-`） | 直接加减字号 |
| `Q` / `Esc` | 保存进度并返回书架 |
| 书签页签里 `D` | 删除选中书签 |

**浮层内**：`j/k` 选择、`Enter` 确认、`Tab` 在 目录 → 书签 → 搜索 间切换、`Esc` 关闭。

## 功能
- **书架**：按自定义分组显示（中文拼音序，未分组置底）；首页每组最多露 2 本，其余显示「… 还有 N 本」/「Enter 进入」展开；中文拼音排序（`Collator`）；进度百分比、文件格式/大小/路径；缺失文件提示；管理模式下分组、重命名、移除。
- **阅读**：逐页整页自绘（`PageView` + `Paginator`），按章分页并缓存 `PageLayout`；段首缩进两格（章节标题行不缩进）；固定行高、行高 × 每页行数严格裁剪；页脚状态栏（章节名 + 页码 + 百分比）。
- **目录与进度**：复用安卓端 `ChapterSplitter`（识别第X章/节/回/卷/集/部/篇/话、卷X、序章/楔子/番外、Chapter N，长章自动续切）；进度按全书字符偏移保存，文件夹同步或局域网同步后位置一致。
- **书签**：偏移保存，随同步取并集。
- **全文搜索**：忽略大小写，结果显示章节名 + 上下文摘要，点击/回车跳转。
- **TXT 编码**：UTF-8 / UTF-16 BOM / GB18030 自动识别；64MB 上限。
- **EPUB**：纯 Java 解析（container.xml → OPF → spine → xhtml 转纯文本，目录读 ncx/nav）；直接复用安卓端 `EpubLoader`。
- **字体**：默认自动选本机「文泉驿等宽微米黑」；`设置 → 选择字体…` 列出可用中文字体并逐条中文预览；`导入字体文件…` 支持 `.ttf/.otf/.ttc`（复制到 `~/.config/eink-reader/fonts/`）。
- **主题**：默认浅色白底（`#ffffff` 底 / `#1f2328` 字 / `#0969da` 强调）；设置里可一键切「深色终端风」（`#1c2128` 底 / `#d0d7e2` 字 / `#4cc9d6` 强调 / `#7ee787` 成功），全局实时生效并保存到 `settings.json`。
- **同步**（与安卓端完全同协议，安卓端无需改动）：
  - UDP `45871` 广播发现（`EINKREADER_DISCOVER/1`）+ HTTP `45872`（自动顺延端口）
  - 端点：`GET /ping`、`GET/POST /progress`、`POST /sync`、`GET/POST /book`
  - 同一 Wi-Fi：一端点「开启共享」，另一端「发现设备并同步…」→ 合并进度（`lastRead` 新者胜出，书签取并集）并互传缺失 TXT/EPUB
  - 分组同步：`groupAt`（分组最后修改时间戳）随 `progress.json` 同步；两端都有 `groupAt` 时按较新者胜出（支持清空分组），对旧版对端（无 `groupAt`）按「远端非空且本地未分组或阅读更新」兼容合并
  - 文件同步：`<书库>/progress.json`（schema 1，与安卓端 `SyncStore` 同格式），可直接用 Syncthing/网盘同步；启动、打开书、退出阅读、关闭窗口时自动导入合并/导出
  - 设置浮层里提供「开启共享」「发现设备并同步…」「导出进度」「从文件导入合并」

## 代码结构（`src/dev/zht/einkreader/`）
```
App.java           入口（--books 可临时指定书库目录）
MainFrame.java     书架窗口：分组列表、快捷键、浮层
ReaderFrame.java   阅读窗口：加载、分页缓存、目录/书签/搜索浮层
PageView.java      自绘阅读页（整页重绘、点击/滑动/滚轮、页脚）
Paginator.java     Java2D 分页（LineBreakMeasurer，行高固定，偏移映射）
TerminalList.java  自绘终端风列表（键盘/鼠标/滚轮/内部滚动）
Overlay.java       浮层容器（暗化背景、居中卡片、Esc 关闭）
SettingsPanel.java 设置/字体选择/文本输入浮层
SyncControls.java  同步操作区（共享/发现/导入导出）
Theme.java         主题配色（浅色白底 / 深色终端风，全局实时切换）
Ui.java            扁平按钮、输入框、深色滚动条
Fonts.java         中文字体自动选择、导入字体
Chrome.java        标题栏/状态栏/省略号等公共绘制
Store.java         ~/.config/eink-reader 配置、settings.json
ShelfStore.java    书架与进度持久化（shelf.json，字段与安卓端一致）
SyncStore.java     progress.json 导出/导入（与安卓端 SyncStore 同格式）
LanSync.java       局域网同步（UDP 发现 + HTTP 服务端/客户端）
Json.java          极简 JSON 解析/序列化（零依赖）
Book.java / BookScanner.java / ChapterSplitter.java / TextLoader.java / EpubLoader.java  ← 复用安卓端纯 Java 类
```
- 字体：文泉驿等宽微米黑等中文等宽字体，逐条预览
- 提示：主窗口/浮层底部状态栏显示最近状态（扫描结果、排序、分组、同步结果等，5 秒后恢复快捷键提示）

## 测试
`tools/test/` 下是无需 UI 的纯后端测试（headless 可跑）：
```bash
./bin/build.sh
mkdir -p /tmp/dtest/out
/home/zhangtao/jdk17/bin/javac -encoding UTF-8 -cp build/classes -d /tmp/dtest/out tools/test/*.java
/home/zhangtao/jdk17/bin/java -Djava.awt.headless=true -cp build/classes:/tmp/dtest/out dev.zht.einkreader.CoreTest
/home/zhangtao/jdk17/bin/java -Djava.awt.headless=true -cp build/classes:/tmp/dtest/out dev.zht.einkreader.BookTransferTest
```
覆盖：扫描/章节切分/分页偏移映射、progress.json 字段与合并（进度/书签并集）、`/ping` `/progress` `/sync` `/book` 协议、上传落盘与下载一致性、非书籍文件拒绝（404）；`GroupSyncTest` 覆盖分组 `groupAt` 时间戳合并、清空分组、旧版对端兼容。

## 备注
- 打包 `dist/eink-reader.jar` 约 190 KB，运行时内存约 100 MB 量级；翻页整页重绘实测 <1.5 ms/帧。
- 安卓端 v1.7.2 起同样带 `groupAt`，两边分组双向同步；旧版安卓端仍可互通（无 `groupAt` 走兼容分支）。
- 同 UDP 端口 45871 / HTTP 45872，同 JSON 字段（新增 `groupAt`，旧端忽略即可）。
