# LiRead · 安卓本地阅读器

纯白底 + 绿色 `LiRead` 字标的安卓阅读 App，支持 TXT / EPUB / PDF / Markdown / HTML，
带划重点、写感想、全文搜索、**内置离线词典**、字号字体背景调节、页码进度条、AI 朗读（朗读时高亮当前句）、
PDF⇄EPUB 双向转换，以及网页书源下载。

> 当前版本 **v1.2.1**（各版改动见文末「版本更新」）。

---

## 一、功能与实现位置

| 需求 | 实现方式 | 代码位置 |
| --- | --- | --- |
| 1. 阅读 txt / epub / pdf / md / html | 每种格式先统一解析成「纯文本 + 目录」，阅读器只处理纯文本，所以五种格式共用同一套阅读体验 | `format/Parsers.kt` |
| 2. 自由导入本地书籍 | 系统文件选择器（可多选）导入，文件复制进 App 私有目录后解析入库 | `library/LibraryScreen.kt` + `data/BookRepository.kt` |
| 3. 阅读笔记：写感想、划重点 | 长按选中 → 浮动菜单「划重点 / 写感想」，重点以彩色底纹显示在正文，感想可随时编辑查看 | `reader/ReaderPageView.kt`、`notes/NotesScreen.kt` |
| 4. 全文搜索（含笔记） | 书库页搜索图标：一次搜索所有书的正文 + 所有笔记的摘录与感想，点击结果直接定位到原文；阅读页内还有「本书内搜索」 | `search/SearchScreen.kt`、`ReaderScreen.kt` |
| 5. 选词查中英词典 / 上网搜索 | 选中词句 → 「查词」先给**内置离线词典**（CC-CEDICT，中英双向）结果，下方再放有道词典、网页搜索、复制 | `dict/DictionaryStore.kt`、`dict/LookupDialog.kt`、`util/Lookup.kt` |
| 6. 字号 / 字体 / 背景 | 阅读页右上「Aa」：字号 12–32、行距、4 种字体（默认/宋体/黑体/等宽）、5 种背景（纸白/米黄/护眼/浅灰/夜间） | `reader/ReaderSettings.kt` |
| 7. 页码与进度条 | 底部一整条可拖动滑杆，滑到任意位置松手即跳页；下面一行「第 X 页 / 共 Y 页 + 百分比」，翻页即保存阅读位置 | `ReaderScreen.kt`、`reader/ReaderViewModel.kt` |
| 8. AI 朗读（音量、语速） | 系统 TTS 引擎按句朗读、整页读完自动翻页继续；语速 0.5–2.5×、音量 0–100% 可调 | `reader/TtsController.kt` |
| 9. 名称 LiRead | `res/values/strings.xml` 的 `app_name` | — |
| 10. 绿色字母 + 白底封面 | `res/drawable-nodpi/splash_logo.png` 启动封面，`res/mipmap-*/ic_launcher.png` 桌面图标，全部白底绿字 | `ui/Splash.kt` |
| 11. PDF 经 OCR 转成 EPUB | **导入 PDF 时由用户选择**「OCR 转 EPUB」还是「直接导入」；之后也能在书库长按随时转 | `format/PdfOcrConverter.kt`、`library/LibraryScreen.kt` |
| 12. EPUB / 其他书转回 PDF | 书库长按非 PDF 书籍 → 「转为 PDF」，按 A4 版面排版绘制并带页码，生成的书可直接打开 | `format/TextToPdfWriter.kt` |
| 13. 朗读高亮当前句 | 朗读时正在读的那句话加淡绿底色，读完一句跳到下一句，翻页后续读继续高亮 | `reader/TtsController.kt`、`reader/ReaderPageView.kt` |
| 14. 书籍下载 + 可编辑书源 | 书库右上「下载」进入内置浏览器，预置 `https://loves.works/s`；设置页可增删改站点；网页里点到 epub/pdf/txt 自动下载并导入书库 | `web/BookBrowserScreen.kt`、`web/BookDownloader.kt`、`settings/SettingsScreen.kt`、`data/SitesStore.kt` |

### 阅读体验的关键设计

- **真实分页**：用 `StaticLayout` 按屏幕实际宽高计算每页能放多少行，`HorizontalPager` 左右翻页，
  所以「第 3 / 812 页」是真实的页数，不是估算百分比（`reader/Paginator.kt`）。
- **改动外观后不丢位置**：改字号 / 字体 / 行距 / 旋转屏幕会重新分页，并自动停回原来读到的那句话。
- **选中菜单是系统原生的**：阅读页用原生 `TextView` 承载文字（`AndroidView` 包一层），
  因此长按拖选、选择手柄、放大镜都是系统级体验，再在浮动菜单里追加 LiRead 自己的动作。
- **朗读高亮**：朗读时当前句子加淡绿底色（`0xFFCDEBC4`），与用户划重点的黄色区分开；
  高亮只换底色不重排文字，翻页后自动跟着下一页走。
- **读完自动续读**：朗读会一页页往下走，配合进度条可以边听边看。

### OCR：把 PDF 变成 EPUB

书库里**长按一本 PDF** → 选「转为 EPUB（OCR 识别）」，流程是三步：

1. **渲染**：用系统 `PdfRenderer` 把每一页画成位图（最长边限制在 1700×2600 内，兼顾清晰度和内存）。
2. **识别**：ML Kit 中文文字识别（`text-recognition-chinese`）逐页识别，模型**内置于 APK，离线可用**，
   不依赖 Google 服务，中英混排也能识别；识别结果按「文本块 → 行」保留自然段落。
3. **打包**：写成标准 **EPUB 3**（`mimetype` / `META-INF/container.xml` / `OEBPS/content.opf` /
   `nav.xhtml` / 每页一个 `page_XXXX.xhtml`）。页面首行如果像「第三章」这样的标题，会直接用作目录标题，
   否则用「第 N 页」。生成的 EPUB 会作为一本新书出现在书库里。

由此，原本抽不出文字的扫描版 PDF 就变成**可搜索、可划重点、可写感想、可朗读**的电子书；
产出的 `.epub` 也能拿去导入多看、Kindle、Apple Books 等其他阅读器。

注意事项：
- OCR 速度约每页 0.3–1 秒，几百页的书需要几分钟，转换期间有实时页码进度与「取消」按钮。
- 转换会额外占用存储：生成的 EPUB 与原 PDF 并存，确认没问题后可以自己删掉原 PDF。
- 加了 ML Kit 之后 APK 体积会增加约 15–20 MB（模型内置的代价，换来离线与不依赖谷歌服务）。

### 导入 PDF 时的选择，以及 EPUB → PDF

- **导入时就会问**：在书库「导入书籍」里选中一个 PDF，会先弹出对话框——
  「OCR 转成 EPUB（推荐扫描版）」或「直接导入 PDF（保留原版式）」。
  文字版 PDF 选后者直接读最省事；扫描版选前者，转完即可搜索、划重点、朗读。
- **事后也能转**：长按书库里任意 PDF，仍有「转为 EPUB（OCR 识别）」。
- **反向回写**：长按任意非 PDF 书籍（含 OCR 生成的 EPUB）→「转为 PDF」，
  用 `android.graphics.pdf.PdfDocument` 按 A4（595×842pt）重新排版，页脚带页码，生成一本新书
  「书名（PDF）」。导入 → OCR → 再导回 PDF 这条链路是通的。

### 内置词典（离线）

- 内置 **CC-CEDICT** 词库（约 12.5 万条，含简体 / 繁体 / 拼音 / 英文释义，CC BY-SA 3.0），
  以 3.8 MB 压缩文件打包在 APK 的 `res/raw/cedict_gz` 里。
- **首次查词**时自动解压导入到 SQLite（`liread_dict.db`，一次性，约十几秒，弹窗里有进度），
  之后完全离线查询，不再需要网络。
- 中文：整词 / 前缀 / 长句取最长可查前缀与后缀；英文：通过释义反向索引查中文词条。
- 内置词典查不到时，弹窗底部仍提供有道词典、网页搜索、复制。

### 书籍下载

- 书库右上角「下载」直接打开预置书源 **`https://loves.works/s`**（可在设置里改）。
- 设置页（书库右上齿轮）→「书籍下载站点」：点站点进入内置浏览器，右侧「编辑」改名称 / 网址，
  垃圾桶删除，「添加站点」可加任意新站点。
- 浏览网页时，点到 `.epub / .pdf / .txt / .md / .html / .mobi / .azw3` 结尾的链接
  （或网站触发的文件下载），App 会用同一套 Cookie 下载到本地，顶部显示进度，下完自动解析入库。
- 需要 `INTERNET` 权限（v1.1 已加入 Manifest）。

---

## 二、目录结构

```
LiRead/
├── settings.gradle.kts / build.gradle.kts / gradle.properties
├── gradle/wrapper/gradle-wrapper.properties
├── README.md
└── app/
    ├── build.gradle.kts
    ├── proguard-rules.pro
    └── src/main/
        ├── AndroidManifest.xml
        ├── java/com/liread/app/
        │   ├── LiReadApp.kt              应用入口（初始化数据库、PDF 引擎）
        │   ├── MainActivity.kt           导航：书库 / 阅读 / 搜索 / 笔记 / 设置 / 浏览器 + 启动封面
        │   ├── data/                     书与笔记的数据层（Room）
        │   │   ├── Entities.kt  Daos.kt  AppDatabase.kt  BookRepository.kt
        │   │   └── SitesStore.kt         下载站点配置（默认 https://loves.works/s）
        │   ├── dict/
        │   │   ├── DictionaryStore.kt    内置 CC-CEDICT 词典（首次查词导入 SQLite）
        │   │   └── LookupDialog.kt       查词弹窗（离线结果 + 在线补充）
        │   ├── format/
        │   │   ├── Parsers.kt            五种格式的解析器 + 章节识别
        │   │   ├── PdfOcrConverter.kt    PDF → OCR → EPUB 生成
        │   │   ├── TextToPdfWriter.kt    纯文本 → A4 PDF（EPUB 回写 PDF）
        │   │   └── CoverExtractor.kt     PDF 首页 → 书库封面缩略图
        │   ├── library/LibraryScreen.kt  书库、导入（含 PDF 选择）、转换、删除
        │   ├── web/
        │   │   ├── BookBrowserScreen.kt  内置书源浏览器（WebView）
        │   │   └── BookDownloader.kt     书籍文件下载
        │   ├── settings/SettingsScreen.kt 设置页（站点增删改 / 词典与关于）
        │   ├── reader/
        │   │   ├── ReaderScreen.kt       阅读界面（顶栏/分页/进度/各类面板）
        │   │   ├── ReaderViewModel.kt    分页状态、进度、笔记联动
        │   │   ├── ReaderPageView.kt     单页 TextView + 选中菜单动作
        │   │   ├── Paginator.kt          排版分页
        │   │   ├── ReaderSettings.kt     外观设置与持久化
        │   │   └── TtsController.kt      语音朗读
        │   ├── notes/NotesScreen.kt      全部笔记汇总
        │   ├── search/SearchScreen.kt    全文搜索
        │   ├── ui/Theme.kt  ui/Splash.kt 主题与启动页
        │   └── util/Lookup.kt            词典 / 搜索 / 复制 / 分享
        └── res/                          图标、启动图、文案、主题
```

---

## 三、怎么装到手机

### 方式 0：直接装现成的 APK

`LiRead-v1.2.1-debug.apk`（约 70 MB）已经编译好了，拷到手机点开安装即可。
- 系统 Android 7.0（API 24）及以上；
- 首次安装需允许「安装未知来源应用」；
- 与 v1.0 使用同一 debug 证书，可直接覆盖升级（书库与笔记保留）；
- 这是 **debug 签名**，适合自己用；要上应用商店得用正式密钥重新签名。

### 方式 A：Android Studio（修改代码后重新编译）

1. 安装 [Android Studio](https://developer.android.com/studio)（自带 JDK 与 Android SDK）。
2. `File → Open`，选中 `LiRead` 文件夹，等待 Gradle 同步（首次会自动下载依赖，约 5–10 分钟）。
3. 手机开启「开发者选项 → USB 调试」，连上电脑，点工具栏绿色 ▶ 直接装到手机。
4. 要 APK 文件：`Build → Build Bundle(s) / APK(s) → Build APK(s)`，
   产物在 `app/build/outputs/apk/debug/app-debug.apk`，传到手机安装即可（需允许「安装未知来源应用」）。

> 工程里只提供了 `gradle-wrapper.properties`，没有 `gradle-wrapper.jar`。
> Android Studio 打开时会自动补齐；如果你用命令行，先执行一次 `gradle wrapper` 即可。

### 方式 B：纯命令行（已有 JDK 17 + Android SDK）

```bash
cd LiRead
gradle wrapper            # 只需一次
./gradlew assembleDebug   # Windows: gradlew.bat assembleDebug
```

### 电脑配置建议

- JDK 17、Android SDK Platform 34、Build-Tools 34.x
- 手机系统 Android 7.0（API 24）及以上

---

## 四、使用说明（装到手机后）

1. **导入书**：书库页右下角「导入书籍」→ 选文件（可多选）。选到 PDF 时会先问「OCR 转 EPUB / 直接导入」。
   文件会复制进 App 内部存储，原文件删掉也不影响阅读。
2. **阅读**：点书封面进入，左右滑动或点底部箭头翻页。
3. **做笔记**：长按文字 → 拖动选择范围 → 浮动菜单里选「划重点」或「写感想」。
   重点颜色在「Aa → 重点颜色」里换。
4. **查词**：选中后点「查词」，弹窗先给内置离线词典结果（中英都查），查不到再点有道 / 网页搜索。
5. **搜索**：书库右上角放大镜搜全部书与全部笔记；阅读页右上放大镜只搜当前这本。
6. **朗读**：底部 ▶ 直接读当前页（当前句会加淡绿底色）；旁边的齿轮可调语速与音量。
7. **笔记查看**：阅读页「记」看本书笔记，书库右上角便签图标看所有书的笔记，点一条即跳回原文。
8. **扫描版 PDF 转 EPUB**：导入时选「OCR 转成 EPUB」，或之后长按这本 PDF →「转为 EPUB（OCR 识别）」。
9. **转回 PDF**：长按任意非 PDF 书籍 →「转为 PDF」，书库会多一本「书名（PDF）」。
10. **下载书**：书库右上「下载」进内置书源；设置（右上齿轮）里可以增删改站点。

---

## 五、已知边界

- **扫描版 PDF**（整页是图片、没有文字层）直接打开会读到空白，这时用「转为 EPUB（OCR）」识别成文字版即可；
  但手写体、竖排古籍、低分辨率扫描件的识别准确率会明显下降，转换后建议抽几页核对。
- 朗读音色取决于手机自带的 TTS 引擎（华为/小米/三星/Google 等），
  若某台设备没有中文语音包，需要在系统「设置 → 语音合成」里装一下中文语音。
- EPUB 只处理文字内容（阅读体验统一），复杂版式、图片会以文字顺序呈现。
- 内置词典查不到时才会用到有道、必应的在线页面，这时需要联网。
- EPUB → PDF 用的是纯文字排版（不含插图），适合保存与打印，不是原版式的「照相式」还原。
- 书源网页的可用性取决于站点本身：`https://loves.works/s` 直连探测过一次返回 503，App 内用浏览器 UA 打开；
  若某站点打不开或需要登录，可在设置里换站，或用站点内的登录流程（WebView 保留 Cookie）。
- 下载只处理直链文件型链接，网盘、需要 Cookie + 验证码的下载不在支持范围。

---

## 六、可以继续扩展的方向

- 支持更多书源格式（mobi / azw3 目前只做了下载与识别，正文解析按文本处理）
- 书架分组、阅读标签、按进度/书名排序
- 笔记导出为 Markdown / 文本
- 朗读时自动滚动到当前朗读位置（现在是逐字高亮，页面本身不滚动）
- 云同步（Room + 远端备份）

---

## 七、v1.1 更新（对照 v1.0 的四项测试反馈）

| # | 反馈 | 处理 |
| --- | --- | --- |
| 1 | PDF 是否 OCR 由用户选择；生成的 EPUB 还能转回 PDF | 导入单个 PDF 时弹窗让用户选「OCR 转 EPUB」或「直接导入」；新增 `TextToPdfWriter` 与书库「转为 PDF」，EPUB→PDF 链路已打通 |
| 2 | 朗读时被读的文句要改变底色 | `TtsController` 分句时记录每句在原文本中的字符区间，阅读页用淡绿 `BackgroundColorSpan` 标出正在朗读的句子；只换底色不重排 |
| 3 | 检查是否内置词典 | **v1.0 确实没有内置词典**（只有有道/必应跳转）。v1.1 真加了离线 CC-CEDICT（12.5 万条，打包在 APK 内，首次查词本地建索引），原有在线查询保留为补充 |
| 4 | 新增书籍下载，预置 `https://loves.works/s`，网址可编辑 | 新增设置页（站点增删改，默认预置该网址）+ 内置 WebView 浏览器 + 下载器；下载完成自动解析入库；Manifest 增加 `INTERNET` 权限 |

---

## 八、v1.2 更新（第二轮测试反馈）

| # | 反馈 | 处理 |
| --- | --- | --- |
| 1 | 没有显示页码，要当前页 / 总页数 | 底部改成一行醒目文字「第 X 页 / 共 Y 页」+ 百分比（13sp 中等字重），拖动或翻页时实时更新 |
| 2 | 进度条要能拖动 | 换成 `Slider` 滑杆：按住拖动时页码实时预览（松手才真正跳页，不会卡），松手后 Pager 跳到目标页 |
| 3 | PDF 要显示原书封面；导入后不该变成转换过的 EPUB | 书库用 `PdfRenderer` 渲染 PDF 首页当缩略图（老书进书库时自动补生成）；导入 PDF 一律先按 **PDF 原样入库**，OCR 只在用户点「OCR 转成 EPUB」时才执行；扫描版（无文字层）导入后立即提示，阅读页也不再一直转圈，而是说明可长按转 EPUB；OCR 产物命名改为「（OCR 文字版）」，且沿用原 PDF 封面，原 PDF 保留 |
| 4 | 朗读进度要逐字动态显示 | 优先用系统 TTS 的 `onRangeStart`（API 26+ 真实报字位置），引擎不支持时按「4.6 字/秒 × 语速」估算，每 90ms 推进一次；只替换那一段 `BackgroundColorSpan`，不重排整页 |
| 5 | 设置里加反馈 | 设置页新增「意见反馈」：写内容 → 一键提交到 GitHub Issues（自动带上机型/系统/版本）、或分享到其它 App、或复制 |

### v1.2.1 修复

- **朗读底色不显示**：v1.2 为了省性能，把朗读高亮改成「只改 span 不重挂文字」。
  但 `TextView.setText(CharSequence)` 内部会用 `TextUtils.stringOrSpannedString()` 把文字复制成
  自己的 `SpannedString`，之后再对我们手里那个 `Spannable` 调 `setSpan` 不会刷新到屏幕上，
  于是整页一个底色都没有。现在改为每次进度变化都重新生成并 `setText` 一次（只换底色、文字没变，
  不会重排），同时把底色加深一档（`#BEE6AF`）。
- 高亮的启动不再依赖引擎是否回调 `onStart`：点朗读立刻先给第一个字上色。
---

## 九、v1.3.0 更新（PDF 必须按原样呈现）

| # | 反馈 | 处理 |
| --- | --- | --- |
| 1 | 导入的 PDF 看起来「变成了转换后的 EPUB」 | **根因是阅读页只有一条「抽文字 → 纯文本重排」的管线**：PDF 入库时 `format` 确实是 `pdf`（没有任何自动 OCR），但打开后 PDFBox 把文字抽出来重排成文字页，观感就是一本转好的 EPUB；扫描版更是空白页。v1.3.0 新增 `reader/PdfReaderView.kt`，PDF 书籍**直接用 `PdfRenderer` 逐页渲染原书页面**来阅读，版式、插图、字体全按原样，不再重排一个字 |
| 2 | 转换要由用户主动触发 | 导入弹窗主按钮改为「直接导入 PDF」，OCR 降级为弹窗里的可选项；PDF 阅读页右上角「转成 EPUB」也需二次确认，转换产物是新增一本「（OCR 文字版）」，原 PDF 不动 |
| 3 | PDF 阅读页也要页码与进度 | PDF 视图同样有可拖动滑杆 + 「第 X 页 / 共 N 页」+ 百分比，翻页即保存页码 |

### PDF 视图的取舍

- PDF 页是**位图**，所以这一模式下没有划重点、写感想、全文搜索和朗读——这些能力仍然只属于文字版（TXT/EPUB/Markdown/HTML，以及 OCR 生成的「（OCR 文字版）」）。
- 需要文字能力时，就在 PDF 阅读页点「转成 EPUB」，或回书库长按该书选「转为 EPUB（OCR 识别）」。
- 页码进度存在 `Book.lastOffset` 里（PDF 存页序号）；老版本遗留的超范围偏移会自动从第一页开始。

---

## 十、v1.4.0 更新（第三轮反馈）

| # | 反馈 | 处理 |
| --- | --- | --- |
| 1 | PDF 打开后能放大，且放大后继续读，后面的页也保持同样大小 | 阅读页支持双指缩放（1×–4×）和双击 2.2× 切换；倍数存在 `pdf_view` 偏好里，翻页、退出再进都沿用同一比例，顶部显示 `×2.0` 徽标，点一下回到 1×。放大时按 2×/3× 分辨率重新渲染页面，不糊；放大状态下单指拖动平移页面，未放大时单指滑动仍是翻页 |
| 2 | 删掉内置词典，只保留在线词典 | 移除 `dict/DictionaryStore.kt` 与 `res/raw/cedict_gz`（CC-CEDICT 3.8MB），APK 从 70.1MB 降到 66.4MB；查词弹窗改为纯在线：有道词典（按中/英自动选词库）、海词、剑桥英英词典、必应搜索、百度搜索、复制 |
| 3 | 删掉预置的书源下载网址 | `SitesStore.DEFAULT` 改为空列表；设置页无站点时提示「点添加站点填写网址」；书库的「下载」入口在无站点时会提示并跳到设置页 |

说明：已装过的老版本如果在设置里手动保存过站点，那条记录属于用户自己的配置，会继续保留；新安装默认是空的。

### v1.4.1 修复（v1.4.0 的两项反馈）

| # | 反馈 | 处理 |
| --- | --- | --- |
| 1 | PDF 放大后无法滑动翻页 | 手势重新分工：**单指左右滑动永远翻页**（左滑下一页、右滑上一页，放大状态下同样有效）；缩放与平移改为双指——双指捏合缩放，双指拖动平移放大后的页面。原因是一页同时要「单指拖动平移」和「单指滑动翻页」无法共存，按你的要求把单指留给翻页 |
| 2 | 读 PDF 时也要能划词查询、做笔记、全文朗读 | PDF 阅读页顶栏新增「文字层」：切到本书的文字版面（同一本书、同一份笔记），即可长按选词 → 查词 / 搜索 / 划重点 / 写感想 / 朗读，也支持全文搜索与逐页自动续读的整本朗读；文字层顶栏有「原版页」按钮随时回原书版式。原版页是位图，没有任何文字对象，所以选字只能在文字层完成 |
