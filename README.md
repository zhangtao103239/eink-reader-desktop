# 墨水阅读 · 桌面端

纯 Java 17 + Swing 零第三方依赖的桌面小说阅读器，**终端 / TUI 风格界面**，默认浅色（白底，与系统标题栏一致），可一键切换深色终端风；与安卓端《墨水阅读》**同协议局域网同步**，可双向合并阅读进度、书签并互传缺失的 TXT / EPUB。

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
| `Enter` | 打开选中书 |
| `S` | 扫描书库目录（TXT / EPUB） |
| `O` | 切换排序（最近阅读 / 标题 / 大小 / 文件时间） |
| `/` | 过滤书库（Esc 清除） |
| `Y` | 同步浮层（局域网共享/发现 + progress.json 导出导入） |
| `C` | 设置浮层（排版、字体、同步） |
| `B` | 修改书库目录 |
| `Esc` | 逐级返回（关闭浮层 / 清除过滤） |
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
| `C` | 阅读设置（字号、行距、字重、四边距、缩进、主题、字体、听书、同步） |
| `L` / 工具栏「听书」 | 听书：从当前页开始朗读；播放/暂停中再点「停止听书」=停止 |
| `A` / 工具栏「标注」 | 切换页面模型标注上角标（默认关，设置里也可开关） |
| `=` / `-`（或 `+` / `-`） | 直接加减字号 |
| `Q` / `Esc` | 保存进度并返回书架（会自动停止听书） |
| 书签页签里 `D` | 删除选中书签 |

**浮层内**：`j/k` 选择、`Enter` 确认、`Tab` 在 目录 → 书签 → 搜索 间切换、`Esc` 关闭。

## 功能
- **书架**：全部书籍平铺列表；中文拼音排序（`Collator`）；进度百分比、文件格式/大小/路径；缺失文件提示；右键书籍可重命名标题、从书架移除（不删文件）。
- **阅读**：逐页整页自绘（`PageView` + `Paginator`），按章分页并缓存 `PageLayout`；段首缩进两格（章节标题行不缩进）；固定行高、行高 × 每页行数严格裁剪；页脚状态栏（章节名 + 页码 + 百分比）。
- **目录与进度**：复用安卓端 `ChapterSplitter`（识别第X章/节/回/卷/集/部/篇/话、卷X、序章/楔子/番外、Chapter N，长章自动续切）；进度按全书字符偏移保存，文件夹同步或局域网同步后位置一致。
- **书签**：偏移保存，随同步取并集。
- **全文搜索**：忽略大小写，结果显示章节名 + 上下文摘要，点击/回车跳转。
- **TXT 编码**：UTF-8 / UTF-16 BOM / GB18030 自动识别；64MB 上限。
- **EPUB**：纯 Java 解析（container.xml → OPF → spine → xhtml 转纯文本，目录读 ncx/nav）；直接复用安卓端 `EpubLoader`。
- **字体**：默认自动选本机「文泉驿等宽微米黑」；`设置 → 选择字体…` 列出可用中文字体并逐条中文预览；`导入字体文件…` 支持 `.ttf/.otf/.ttc`（复制到 `~/.config/eink-reader/fonts/`）。
- **主题**：默认浅色白底（`#ffffff` 底 / `#1f2328` 字 / `#0969da` 强调）；设置里可一键切「深色终端风」（`#1c2128` 底 / `#d0d7e2` 字 / `#4cc9d6` 强调 / `#7ee787` 成功），全局实时生效并保存到 `settings.json`。
- **页面模型标注**（`A` / 工具栏「标注 A」切换，默认关）：
  - 在每个对话引文闭引号后的行间空隙绘制小号上角标，边阅读边查看模型输出，不遮挡正文
  - 音色模型角标格式：`冰糖0.86 女·青`（音色头置信度 + 性别头·年龄头）、`旁白0.93`（non_dialogue 合回旁白）、`不确定0.55`、`冰糖0.68* 女·青`（音色低置信、性别头兜底）、`苏打0.42低 男·青`（低置信回退苏打）、`未识别`
  - 新增表演模型角标：对话引文角标后追加 ` | 情感置信度 强弱 快慢`（如 `紧张0.71 强 快`）；旁白单元单独显示表演模型结果（如 `平静0.76 弱 中`）；表演模型（宽上下文 wide7：前文/后文各约 255 字，与训练数据对齐）表演标签在页面上同步显示
  - 颜色：冰糖蓝 / 苏打绿 / 旁白灰 / 不确定或未识别红 / 表演标签黄
  - 开启时每行额外预留上角标高度（自动重新分页）；整章在后台线程分析并缓存，页脚显示「标注中…」
- **听书**（桌面端 v2.11.1）：
  - **MiMo TTS**：`mimo-v2.5-tts` 预置音色，旁白白桦 / 女声冰糖 / 男声苏打；SSE 流式 PCM16 24kHz
  - API Key：MiMo Key 填写后只存本机 `settings.json`，不内置任何 Key
  - 依赖说明：jar 约 19.9MB（含模型 11.1MB + ONNX Runtime 类与 Linux 原生库）；构建需要 `libs/onnxruntime-1.20.0.jar`（已加入 .gitignore，从 Maven 中央仓库/阿里云镜像下载）
  - **音色映射**（与安卓端一致，全部预置音色，不用 voicedesign、不带 user 指令）：旁白→白桦；女性→冰糖（含幼儿女性，茉莉已雪藏）；男性/未知/低置信→苏打；非角色（拟声、内心独白等）合回旁白
  - **听书表演标签（分支 `feat/qwen-style-tts`）**：`设置 → 听书` 可开关「听书时使用表演标签」，默认开；开启后把情感/语速/强弱标签拼在 TTS 正文前（如 `(愤怒 语速偏快 提高音量)你给我出去！`），优先用外置 Qwen，缺失时回退 MiniRBT；Qwen 下整章准备较慢，适合试听/离线场景
  - **可选外置 Qwen3-0.6B 联合模型（音色+表演，7 头）**：把 `qwen_joint_opt_int8.onnx`（753MB，前 36 层 MatMul 保留 fp32 的 int8 量化版）放到 `~/.config/eink-reader/models/`，`QwenJointClassifier` 一次 forward 同时出音色（qc/voice/gender/age）和表演（emotion/intensity/pace）—— 图像标注、听书标签都优先走它；找不到时依次回退 `qwen_joint_int8.onnx` → `qwen_style_int8.onnx`（只表演）→ 内置 MiniRBT。307 条评测集上 voice_acc 0.9656 / emotion 0.6093（抽样 320/906）。CPU 单条约 1.1s（音色）/1.3s（表演）。启动脚本检测到模型时自动把堆上限提高到 1400m
  - **内嵌 ONNX 说话人分类模型**：`VoiceClassifier`（MiniRBT-H256 多任务 int8，`src/resources/tts/model_int8.onnx` + `vocab.txt`）+ `BertTokenizer`，ONNX Runtime Java 1.20.0（`libs/onnxruntime-1.20.0.jar`，构建时解出类与 linux-aarch64 / linux-x64 原生库打进 jar）。新模型输出 `logits_qc(3) / logits_voice(3) / logits_gender(3) / logits_age(5)`：qc 判对话/非对话/不确定（阈值 0.50），音色头判 冰糖/茉莉/苏打（女声统一用冰糖，茉莉已雪藏，阈值 0.70），音色低置信时用性别头 female(阈值 0.60) 兜底；320 条评测集最终音色准确率 88.4%（旧模型 72.5%）。**宽上下文重训版**（`MAX_LEN=512`、推理取当前引文前后约 230 字上下文）固定评测集 int8 voice_acc 89.4%、qc_acc 96.3%
  - **按行切分（v2.11.1）**：**章节标题行独立成一个 TTS 单元**（不与正文旁白合并）；同一行内按引号「“…”」拆朗读单元（引号内 <3 字不拆，合回旁白），超长按句末切到 ≤100 字；2 并发预取池，单段失败自动重试 1 次
  - **段落/标题间隔（v2.11.1）**：单元间插入静音：标题后 450ms、换段落后 320ms、章末 300ms
  - 修复「读完一章自动停止」：章末进度偏移==下一章 start 会提前把 curChapter 推到下一章，onDone 里再 +1 就跳章/误判末尾；现用 ttsChapter 记录提交章号并按它续播，进度也钳制在提交章内
  - 听书时自动跟随朗读进度翻页；播放中禁止手动翻页（暂停后可翻）；读完本章自动翻下一章继续（`设置 → 听书` 里可关）；读到全书尽头自动停止
  - 工具栏「听书 L」两态：未播放显示「听书 L」，播放/暂停中显示「停止听书」；快捷键 `L` 同效；退出阅读页自动停止
  - **背景音乐**：听书时循环播放内置纯音乐（天空之城，低音量铺底），与听书同进同退；`设置 → 听书` 里可开关（默认开），暂停/停止只暂停不复位，下次继续播

- **同步**（与安卓端完全同协议，安卓端无需改动）：
  - UDP `45871` 广播发现（`EINKREADER_DISCOVER/1`）+ HTTP `45872`（自动顺延端口）
  - 端点：`GET /ping`、`GET/POST /progress`、`POST /sync`、`GET/POST /book`
  - 同一 Wi-Fi：一端点「开启共享」，另一端「发现设备并同步…」→ 合并进度（`lastRead` 新者胜出，书签取并集）并互传缺失 TXT/EPUB
  - 文件同步：`<书库>/progress.json`（schema 1，与安卓端 `SyncStore` 同格式），可直接用 Syncthing/网盘同步；启动、打开书、退出阅读、关闭窗口时自动导入合并/导出
  - 设置浮层里提供「开启共享」「发现设备并同步…」「导出进度」「从文件导入合并」

## 代码结构（`src/dev/zht/einkreader/`）
```
App.java           入口（--books 可临时指定书库目录）
MainFrame.java     书架窗口：书籍列表、快捷键、浮层
ReaderFrame.java   阅读窗口：加载、分页缓存、目录/书签/搜索浮层
PageView.java      自绘阅读页（整页重绘、点击/滑动/滚轮、页脚）
Paginator.java     Java2D 分页（LineBreakMeasurer，行高固定，偏移映射）
TerminalList.java  自绘终端风列表（键盘/鼠标/滚轮/内部滚动）
Overlay.java       浮层容器（暗化背景、居中卡片、Esc 关闭）
SettingsPanel.java 设置/字体选择/文本输入浮层
SyncControls.java  同步操作区（共享/发现/导入导出）
Theme.java         主题配色（浅色白底 / 深色终端风，全局实时切换）
TtsPlayer.java     听书：MiMo TTS 流式播放、引号拆分、预置音色映射、自动翻页回调
BgmPlayer.java     听书背景音乐：循环播放内置 WAV、低音量铺底、暂停续播
VoiceClassifier.java 内嵌 ONNX 说话人分类（与安卓端同模型同模板）
StyleClassifier.java TTS 表演标签分类（7 类情感 + 强弱 + 快慢，ONNX int8，宽上下文 wide7）
ModelAnnotation.java 页面模型标注数据结构（上角标文本/锚点/颜色类别）
BertTokenizer.java  中文 BERT 分词（逐字 + 英文数字成词）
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
- 提示：主窗口/浮层底部状态栏显示最近状态（扫描结果、排序、同步结果等，5 秒后恢复提示）

## 测试
`tools/test/` 下是无需 UI 的纯后端测试（headless 可跑）：
```bash
./bin/build.sh
mkdir -p /tmp/dtest/out
/home/zhangtao/jdk17/bin/javac -encoding UTF-8 -cp build/classes -d /tmp/dtest/out tools/test/*.java
/home/zhangtao/jdk17/bin/java -Djava.awt.headless=true -cp build/classes:/tmp/dtest/out dev.zht.einkreader.CoreTest
/home/zhangtao/jdk17/bin/java -Djava.awt.headless=true -cp build/classes:/tmp/dtest/out dev.zht.einkreader.BookTransferTest
```
覆盖：扫描/章节切分/分页偏移映射、progress.json 字段与合并（进度/书签并集）、`/ping` `/progress` `/sync` `/book` 协议、上传落盘与下载一致性、非书籍文件拒绝（404）。

## 备注
- 打包 `dist/eink-reader.jar` 约 190 KB，运行时内存约 100 MB 量级；翻页整页重绘实测 <1.5 ms/帧。
- 同 UDP 端口 45871 / HTTP 45872，同 JSON 字段（`group`/`groupAt` 桌面端已不再使用，与安卓端同步时会被忽略）。
