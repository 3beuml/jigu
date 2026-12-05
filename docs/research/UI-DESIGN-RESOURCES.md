# 汲古 UI 设计资源与美化方案 —— 调研报告

> 用途：用户重新提出「美化软件、修改部分逻辑、考虑更换 UI/界面/设计」，本文交付三件事：
> ①可直接参考/使用的 **UI 设计资源站与项目**；②结合汲古现状（Compose + 宣纸底 + 12 组节气换肤 + 28 标准传统色）的**可落地美化方向**；③竞品**视觉层**对比与路线判断。
> 调研时间 2026-12-05。**不写代码、不改其它文件、不 commit。**
>
> 与既有调研的边界（避免重复）：
> - `docs/research/XICHUANGZHU-STRUCTURE.md` 已做西窗烛**分类体系 + 详情页信息结构 + 鉴赏辞典版权**，本文**只补视觉层**，不重复结构。
> - `docs/RESEARCH-2026-11-04-诗文排版参照.md` 已做**排版规则**（词断行/章距/视觉校轴/clreq），本文不重复规则推导。
> - `docs/research/JIZHI-COLOR.md` 已做几枝**配色逻辑与 28 色清单**（D-070 已落地），本文只谈色彩**铺开场景**，不重挑色值。
>
> **证据分级（全文表格统一标注）**：
> - ✅ **实测**：本次调研实际 fetch/下载到内容（含 Maven 构件元数据、README、定价页、正文）。
> - ◐ **搜索级**：只在搜索结果摘要里读到，正文页打不开或未打开。
> - ⛔ **受阻**：本机访问失败（403/超时/反爬），结论降级为"未验证"。
>
> 本机网络实况：Figma、Dribbble、Behance、Awwwards、Zhihu、npm 全部 403/超时；
> GitHub raw 与 Maven Central / dl.google.com **稳定可达**。凡"⛔"处均已注明，勿当已验证事实引用。

---

## 0. 结论速览（先看这六条）

1. **"中文排版优先 + 东方美学"的 Compose 组件库真的存在，且就在 Maven Central 上**——两套：`io.github.iamkings:kheti-compose`（赫蹏 heti 的 Kotlin/Compose 移植，MIT，**预置诗词/古文/竖排组件**）与 `org.tiqian:tiqian-compose`（提椠，MPL-2.0，alpha）。另有 **AndroidX 官方 `androidx.text:text-vertical` 已到 1.0.0-rc01**（2026-12-02），竖排从"自己逐字拼"变成有官方答案。**但三者对 Compose/Kotlin 版本要求都远高于汲古现用的 BOM 2024.12.01 / Kotlin 2.0.21，直接引入不成立**（见 §4.2 硬约束）。
2. **"东方/国风/阅读类"专门灵感站基本不存在，要用通用真机截图库 + 定向关键词去搜**。Mobbin 免费档**连搜索都不给**（仅最新 4 个 App），对本项目价值接近零；真正零成本可用的是 **Pttrns（全免费，2026-08 起）** 与 **UI Notes（国内 486 App / 18.3 万张，✅实测）**。
3. **Figma Community 里没有成型的"中文古籍/诗词"免费 UI 设计稿**。多轮检索只命中「中文字体集」与「竖排插件」，没有可用的诗词 App UI Kit。**不要在这条路上继续投入**。
4. **最像汲古的开源对照物是「素扉 SuFei」**（MIT，Kotlin+Compose+Material3，宣纸质感+竖排+妃红印章+淡入淡出转场，20 万首）。它证明汲古的视觉方向不是孤例，也标出了汲古该在哪赢（42 万条数据 / 节气情境编排 / 无社区）。
5. **美学水位参考是「微诗 8.0」**（个人开发者，✅读到开发者长文）：其核心主张「**颜色、字体、声音每一处调整都要先让位给阅读，而不是看起来更古风**」「动得太明显会抢走注意力」——这正是汲古 D-004「零彩色秩序」与 D-040「无图像」应该继续守的线。
6. **汲古当前最大的视觉问题不是"没有美术"，而是三处结构性不一致**（本次读码实测，见 §2）：
   **①全局 Typography 还是 `Typography()` 默认值**（`Theme.kt:141`）→ 元信息文字用系统 Roboto，与正文文楷打架；
   **②详情页标题用系统 `FontFamily.Serif`，正文用文楷**（`DetailScreen.kt:168`）→ 标题层级断在字体上；
   **③NavHost 无任何转场**（grep `enterTransition`/`AnimatedContent` 全项目 0 命中）→ 页面硬切，纸感被"关灯式"跳转打断。
   **这三条都是零新依赖、当天可改、且直接对应 R7「标题层级感 + 字号行距 + 页边留白」的活。**

---

## 1. 一、UI 设计资源站 / 项目

### 1.1 真机截图灵感站（查「东方/文艺/阅读类 App 界面」用）

| 站点 | URL | 免费 / 收费 | 对汲古的实际价值 | 分级 |
|---|---|---|---|---|
| **Pttrns** | https://www.pttrns.com | **完全免费**（2026-08 起取消全部付费档，注册即全库） | 7,000+ 移动端 UI 模式。可查「阅读器 / 设置页 / 空状态 / 列表」等模式，是本项目**唯一零成本主力** | ◐ |
| **UI Notes** | https://uinotes.com | 基础浏览免费，会员解锁更多 | ✅实测首页：**486 个应用 / 183,207 张截图**，只收"落地设计"，可按公司/行业筛。查**国内阅读类 App**（微信读书/西窗烛/岛读）最省事 | ✅ |
| **Refero** | https://refero.design | 免费档仅约 3% 库；Pro 约 ¥20/月（年付 ¥240） | 145,000+ 屏，有 Styles 分类。免费档太小，**不建议为本项目付费** | ✅(首页/定价页) |
| **Mobbin** | https://mobbin.com · [定价](https://mobbin.com/pricing) | 免费档：仅最新 4 App / 4 站点、3 个 collection、**搜索整个关闭**；Pro $10/月（年付 $120），Team $16/人/月 | 库最大（60 万+屏），但**免费档不可搜索 = 对本项目无用**。若一定要买，是"按屏幕模式找同类界面"效率最高的一家 | ✅ |
| **Page Flows**（原 Screenlane，2024-07 合并） | https://pageflows.com | **无免费档**；$2.95 三天试用后转 $39/季 或 $99/年 | ~17.2 万截图 + 1.06 万条流程录像，覆盖 300+ App。**流程录像**是本项目唯一可能用到的东西（看别人怎么做"翻页/切句"），但性价比低 | ◐ |
| **ScreensDesign**（原 UI Sources） | https://screensdesign.com | 付费，档位未验证 | 主打付费墙/转化率拆解，**与汲古（无商业化）无关** | ⛔定价页需渲染 |
| **Land-book** | https://land-book.com | 免费浏览（付费档未验证） | 网站/落地页灵感，**与 App 内界面无关**；只有将来做项目官网才用得上 | ✅ |
| **Collect UI** | https://collectui.com | **免费** | 按 150+ UI 模式聚合 Dribbble 作品，**练习稿居多、缺真实业务**；查"空状态/卡片/列表"局部可看 | ✅ |
| **Dribbble** | https://dribbble.com | Freemium（Pro 年付约 $4/$8/$99 月档） | 有直接命中的作品：`Day5 - An ancient Chinese poems app concept`（搜索级所见）。**概念稿不能当落地依据** | ⛔本站 403 |
| **Behance / Awwwards / Pinterest** | behance.net / awwwards.com / pinterest.com | Freemium | 泛视觉，**对"阅读器界面"命中率低**；不建议投入时间 | ⛔ |
| **站酷 ZCOOL** | https://www.zcool.com.cn | 免费浏览 | 国内设计师作品，可搜「古诗词 App UI」；SPA 需渲染 | ◐ |
| **UI中国** | http://www.ui.cn | 免费 | ✅实测到一条直接相关作品：**《每日诗词【国风】作品整理》**（作者自述"文艺风&国风 app 界面，动画不能过大影响阅读，所以动作很细微"）——**这条作者自述本身就是汲古动效的判据** | ✅ |
| **优设 UIsdc「猎人」** | https://www.uisdc.com/hunter | 免费 | ✅实测到西窗烛的交互点评：「**上下首切换的交互效果是一种在书堆上移走纸张的感觉**」——拟物翻页的落地描述，可作动效参考文案 | ✅ |

> **🧭 检索策略（比站点本身更重要）**：这类站点没有"东方美学"分类。有效做法是
> **按 UI 模式搜，而不是按风格搜**——搜 `reader`、`reading`、`empty state`、`onboarding`、`bottom sheet`、`typography`，
> 再人工筛出中文/日文排版的样本。按"国风""古风""诗词"直接搜，几乎全部落在概念稿与海报上。

### 1.2 "中文排版优先 / 东方美学"的设计系统与组件库（重点，含实测版本与许可证）

| 项目 | 形态 / URL | 许可 | 能力（实测/README 原文） | 对汲古的可用性 | 分级 |
|---|---|---|---|---|---|
| **赫蹏 heti** | Web CSS，https://github.com/sivan/heti · 预览 https://sivan.github.io/heti/ | MIT | ✅实测预览页：**预置古文版式（`heti--ancient`）与诗词版式（`heti--poetry`）**、行间注、多栏、竖排、简繁、暗色、**全角标点挤压**、中西文混排自动加间隙；诗词示例直接用「独在异乡为异客，/每逢佳节倍思亲。」联句成行 + `heti-meta` 小字署名 | **视觉母本**：汲古 PoemLayout 的"联句成行 + 居中柱 + 小字署名"与它同构；其 `-0.5em` 标点挤压规则正是 R7 想要的"标点不拖偏中轴" | ✅ |
| **kheti**（heti 的 Kotlin/CMP 移植） | https://github.com/IAmKings/kheti · [Maven](https://repo1.maven.org/maven2/io/github/iamkings/) | **MIT**（POM 实测） | ✅实测 POM/版本：`io.github.iamkings:kheti-compose:0.1.0`（Android AAR / Desktop JAR / iOS klib，GPG 签名）。README 实测：**`KhetiPoem`（诗词：居中、无缩进、楷体标题、行末标点悬挂）/ `KhetiText`（古文：首行缩进 2em、两端对齐、行间注 ruby）/ `KhetiVerticalPoem`（竖排：块序右→左）**；自研"度量+定位+分段自绘"引擎，与 heti@0.9.6 逐字几何对拍最大偏差 0.03px；84 桌面测试 + 4 项 Android 16 真机测试 | **最贴近汲古需求的现成组件**——它把"诗词/古文/竖排"三个汲古核心版式做成了组件。**但依赖 Compose 1.11.1 / Kotlin 2.4.10，与汲古 BOM 2024.12.01 / Kotlin 2.0.21 不兼容**（§4.2） | ✅ |
| **提椠 tiqian** | https://github.com/tiqian-cjk/tiqian · [Maven](https://repo1.maven.org/maven2/org/tiqian/) | **MPL-2.0**（POM 实测） | ✅实测版本：`org.tiqian:tiqian-compose:0.1.0-alpha05`（2026-08-19）。README：统一处理中文正文的字体选择、断行、**避头尾**、标点空间、两端对齐、行间注；`CjkText` 可直接替换 `Text`，支持 `ruby(...)` 与 `emphasis(...)`。作者自述**仍处早期、尚未发布稳定版、公共 API 会变** | 若只想解决"避头尾 + 两端对齐 + 行间注"而不重构版式，它比 kheti 侵入小；**但 alpha + 早期状态，不建议进生产** | ✅ |
| **AndroidX text-vertical**（官方） | https://developer.android.com/jetpack/androidx/releases/text-vertical · [构件](https://dl.google.com/dl/android/maven2/androidx/text/text-vertical-compose/maven-metadata.xml) | Apache-2.0（AndroidX 通例） | ✅实测 Maven：`androidx.text:text-vertical` 与 `text-vertical-compose` 均到 **1.0.0-rc01（2026-12-02）**；module 元数据显示依赖 `androidx.compose.ui:ui:1.12.1`。release notes（◐搜索级）：新增 **`VerticalText` composable** 与 `VerticalTextScope`/`buildVerticalText` DSL，**旧 API level 有 `VerticalTextLayout` fallback** | **竖排的正解**。汲古现在 `VerticalPoem` 是"逐字一个 `Text`"（`DetailScreen.kt:435-470`，每字一个 composable + 一列最多 12 字 + 标点丢弃），性能与标点处理都不对。**但需 Compose 1.12.1** | ✅元数据 / ◐API 细节 |
| **水墨 UI shuimo-ui** | https://www.npmjs.com/package/shuimo-ui | 开源（npm） | ◐：ECharts 生态作者做的"水墨风 Web 组件库"。**社区实测反馈（linux.do 讨论）：对比度太低、可读性差、"UI 有点老"、v0.3.0 长期未完成** | **反面教材**：国风组件库的头号病就是"为水墨牺牲可读性"。汲古 D-070 已做对比度审计，**不要退回这条路** | ◐ |
| **Zixiao Labs UI kits** | https://github.com/zixiao-labs/ui-kit | MIT | ◐：React + React Aria，含「鹤坡」「鹤坡·室内」两套**新中式**风格与 `zixiao-new-chinese-design` 设计指南（中文排版/配色/纹样） | 仅 Web；**"新中式"风格定义可读，但不能移植到 Compose** | ◐ |
| **Ant Design 排版规范** | https://ant.design/docs/spec/typography | —（文档） | ✅实测：行高默认 **1.5**、段落间距 = 1 字号、"盘古之白"中西文间距、标点规范、**文字与背景明暗对比差不小于 40** | 参数区间可对照（汲古正文 25sp/46sp = 1.84 行高，**偏松**；正文页边 32dp 尚可） | ✅ |
| **Chinese Color Atlas** | https://chinesecoloratlas.com/resources/free | 免费样包 + 付费完整包 | ◐：免费样包含 CSS / Tailwind / **DTCG tokens / Figma Variables** / Procreate；完整包 158 色 + 21 套场景配色 + 无障碍报告 | 汲古 28 色已落地（D-070），**不需要**；但"DTCG token 化 + 无障碍报告"的做法值得抄成 `TraditionalColors` 的注释结构 | ◐ |
| **中国传统配色工作台**（nevertoday） | https://github.com/nevertoday/zhongguo-traditional-colors · https://colors.xiaoxiaodong.ai | 开源 | ◐：742 张高清色卡 + 8,904 组配色关系 + shadcn 主题 + `xxd-ui-token` 技能（把传统色转成语义化 UI token）。作者明确警告："**选色按 LCh，不按字面**"（海参灰≈白、石青不在 526 色里） | 与 D-070 撞车，**不采用**；但"色名 → 语义角色（底/结构/点缀）"的映射思路，可补 D-070 遗留的"28 色只有主色用法" | ◐ |

### 1.3 中文字体（标题/正文分层用，全部可商用，含**许可红线**）

| 字体 | URL | 许可 | 适用 | 分级 |
|---|---|---|---|---|
| **霞鹜文楷**（现用） | https://github.com/lxgw/LxgwWenKai | **OFL 1.1**，可商用 | 汲古正文已用子集（`wenkai_regular.ttf`，7.36MB）。**继续用，不必换** | ✅本地实测 |
| **汇文明朝体**（特里王） | https://github.com/cntrump/imitation_typeface_fonts · 原作 https://zhuanlan.zhihu.com/p/344103391 | ✅实测授权原文：可免费用于印刷/显示/**嵌入电子文档与设备**、可自由转发、可作套装软件一部分销售、**可用它开发新字体**（唯不可单独转卖字体文件） | **标题/题款**候选。50–60 年代官方汉字改革文件字形，旧铅字印刷味 | ✅ |
| **京华老宋体**（特里王，3.0） | https://zhuanlan.zhihu.com/p/1915922891633043436 | ◐搜索级：免费商用（3.6 万字，多字形版：GB 印通表 / **GJ 古籍表（按《古籍印刷通用字规范字形表》）** / I 检校表 / MN 折中） | **标题**候选；`GJ 古籍表` 版是官方古籍印刷规范繁体字形，最贴"古书皮" | ◐ |
| **上图东观体**（上海图书馆 × 汉仪） | https://www.library.sh.cn/special/dongguanti/ | ✅实测许可（ZSFT 转录）：**商业使用 = 禁止**；非营利使用 = 允许；嵌入与集成 = 允许；再分发 = 允许。版权归上海图书馆 | ⚠️**汲古是 Apache-2.0 免费分发、非营利，落在"允许"档**；但"开源分发"与"非营利"并非同一法律概念，**需用户拍板 + 保留版权声明与许可副本**。字形取自宋《东观余论》《长短经》与清《唐诗百名家全集》，书卷气最正 | ✅（许可原文）/◐（字形观感） |

> **字体层结论**：汲古现在的问题不是"字体不够古"，而是"**只有一款字体在干活**"——正文、标题、列表、元信息全压给文楷或系统字体。
> 最省力的改法是**先不换字体，先把层次分开**：正文文楷（楷）→ 标题/书名**宋**（汇文明朝或京华老宋 GJ 版，只做标题）→ 元信息（朝代/出处/篇数）**系统无衬线小字**。
> 这与几枝"楷正文 + 宋题款"双字体层次同路（`JIZHI-COLOR.md` §1 已记）。

### 1.4 开源阅读类 App / 诗词 App（可读代码的对照物，含许可证）

| 项目 | URL | 许可 / 栈 | 视觉与实现要点 | 分级 |
|---|---|---|---|---|
| **素扉 SuFei** ← **最像汲古** | https://github.com/wceng/SuFei · [F-Droid](https://f-droid.org/zh_Hans/packages/dev.wceng.sufei/) | **MIT**；Kotlin + **Compose 1.7** + Navigation 3 + Hilt + Room + Material 3 | ✅实测 README：**宣纸质感背景 + 衬线字体 + 传统竖排 + 妃红印章**；"诗词偶遇"= 无限卡片堆栈；**页面切换淡入淡出**；支持 Android 13+ 预测性返回；两种 widget；数据 20 万首 | ✅ |
| **京墨 jingmo** | https://github.com/hefengbao/jingmo · https://jingmo.ruaruan.com | **GPL-3.0**（⚠️只读思路，禁抄代码）；Kotlin + Compose + Material You | ✅实测 README：160 万诗文 + 161 中国传统色 + 24 节气 + 19 节日；模块化"文化工具箱"首页。**结构宗主，视觉无主张** | ✅ |
| **微诗**（闭源，但开发者公开方法论） | https://weshici.com · 开发者长文 https://sspai.com/post/116892 | 闭源 iOS（SwiftUI + WidgetKit） | ✅实读到全文：**节气/时辰/花信/十二时辰时间轴**；5 种画风（水墨/浅绛/青绿/金碧/没骨）；**"每一处调整都在回答同一个问题：怎样让人读得更舒服，而不是看起来更古风"**；**"雾应该沿山谷走…动得太明显会抢走读诗的注意力。第一眼可以安静读字，多停留一会儿，才发现画里还有一点变化"**；Duo 展开**左读原诗、右看题解** | ✅ |
| **几枝** | https://jizhi.yichenlab.com/zh-CN/widget | 闭源 | ✅实测官网：widget 与 App 内诗库/每日一诗同源；"一句诗配一枚正统中国色"。配色逻辑见 `JIZHI-COLOR.md` | ✅ |
| **legado 阅读** | https://github.com/gedoor/legado | GPL-3.0 | ◐（前次调研已知）：**阅读器排版参数全集**——段首缩进/行距/边距/避头尾/竖排，参数取值范围可直接抄 | ◐ |
| **pagecurl** | https://github.com/oleksandrbalan/pagecurl | Apache-2.0 | ◐：Compose 翻页卷曲效果，手势驱动几何 + 阴影。**与汲古"滚动阅读"冲突**（D-007 保持滚动），除非做诗历/诗卡浏览 | ◐ |
| **Stipple**（抖动/印刷质感） | https://dev.to/jn_tursk_0fd72ffe51c3cc/i-made-compose-ui-look-printed-a-dither-engine-in-commonmain-shaders-optional-1eg9 | 开源 | ◐：Compose Multiplatform 抖动引擎，"把平滑色调变成墨点/纸点"。**纸纹质感的轻量实现思路**（不引入位图，符合 D-040 无图像） | ◐ |

### 1.5 Figma Community —— 结论：**没有可用的中文古籍/诗词 UI 设计稿**

| 查到的东西 | URL | 结论 | 分级 |
|---|---|---|---|
| Figma Community 站 | https://www.figma.com/community | 免费文件为 **CC BY 4.0**（Figma 帮助中心），商用可、需署名 | ⛔本机 403 打不开 |
| 中文优选可免费商用字体（file 1052251995022235613） | figma.com/community/file/1052251995022235613 | 字体索引文件，**不是界面稿** | ◐ |
| fontbook 中西文字体集（file 938309307456872894） | figma.com/community/file/938309307456872894 | 同上，解决"Figma 里找不到中文字体"的问题 | ◐ |
| **Vertical Text — Multilingual**（插件 1609187462615145100） | figma.com/community/plugin/1609187462615145100 | **免费**，把横排文字转竖排，保留可编辑性——做竖排设计稿最实用的一件 | ◐ |
| tategaki-JP（插件 1604425718438034043） | figma.com/community/plugin/1604425718438034043 | 免费版限 20 字、不可再编辑；全功能需买断 | ◐ |

> **判断**：中文古籍/诗词方向的 Figma 免费稿**基本是空白**。继续投入检索的边际收益接近零。
> 汲古的设计产出如果要走设计稿，应该**自己用 Compose 直接做**（项目已是 Compose，改色改字即时可验），
> 而不是先画 Figma 再翻译——这也是本项目"真机验收"流程的自然延伸。

---

## 2. 二、汲古现状实测（读码所得，是美化方案的前提）

> 以下是本次读码（`app/src/main/java/com/jigu/app/`）实测结论，不是推测。

| # | 观察 | 位置 | 为什么它是"美化"的抓手 |
|---|---|---|---|
| 1 | **全局 Typography 是 `Typography()` 默认值** | `ui/theme/Theme.kt:141` | Material3 默认正文字体在 Android 上是系统 Roboto。于是**正文是文楷、作者/朝代/篇数/标签是黑体**，两种气质并置。改一处 `Typography()` 即可全局统一 |
| 2 | **详情页标题用系统 `FontFamily.Serif`**，正文用 `Wenkai` | `ui/detail/DetailScreen.kt:168` | 标题与正文**不是同一字体家族的两个层级**，而是两个家族碰在一起 → "标题层级感"直接失效（R7 第一条要求） |
| 3 | **NavHost 无转场**：全项目 grep `enterTransition/exitTransition/AnimatedContent/Crossfade/MotionScheme` **0 命中** | `MainActivity.kt:154` | 页面硬切。宣纸/墨/朱印营造的"静"在切页瞬间被"关灯式"跳转打碎——**这是最便宜、收益最高的气质修复** |
| 4 | **书库卡片是最"Material"的一块**：`Surface(shape=shapes.medium, color=surfaceVariant@0.6, height=96.dp)` + 圆角 + 填充 | `ui/library/LibraryScreen.kt:758-797` | 圆角填充卡片是现代 App 语言，与界格/纸签/留白冲突。这是"要不要换 UI"最该先表态的一处 |
| 5 | **竖排是逐字 `Text`**：每字一个 composable，一列上限 12 字，`VERTICAL_DROP` 直接丢标点 | `ui/detail/DetailScreen.kt:432-470` | 竖排是 D-007 定的"古书皮"核心，现在的实现是妥协版。**技术上现在有官方答案了**（§1.2） |
| 6 | **`PaperInk.paperFeather` 无消费方**（全项目仅在定义处出现） | `ui/art/PaperInk.kt:123` | 纸墨羽化基建已写好但没人用——D-040 拆除赏画后留下的孤儿基建，正好可复用到卡片/分享图边缘 |
| 7 | **28 色只用两处**：节气主色 + 分享卡朝代界格线（`PoemCard.dynastyAccent`，混 40% 宣纸色） | `ui/theme/TraditionalColors.kt` / `ui/share/PoemCard.kt:169` | D-070 自己写的遗留："后续可用于名句卡装饰线、色彩图鉴页、暗色模式点缀" |
| 8 | **空状态是裸文字**：收藏页 = "还没有收藏。今日页点「收藏」试试。" | `ui/favorites/FavoritesScreen.kt:110-119` | 全 App 唯一"什么都不展示"的时刻，恰是最能做气质的地方 |
| 9 | **今日页三按钮是 Material `TextButton`**（收藏/做卡片/换一首） | `ui/today/TodayScreen.kt:202-237` | 首屏是整页留白 + 居中名句，底部三个带图标的 Material 按钮是页面上**唯一**的"系统默认感" |
| 10 | **分享卡 `PoemCard` 是全项目完成度最高的一块**：界格双线 + 朝代色 + 朱印竖排"汲古" + 落款 | `ui/share/PoemCard.kt` | 它已经是"汲古视觉语言"的成品样本——**其他界面应该向它看齐**，而不是反过来 |

---

## 3. 三、竞品视觉对比（要有判断，不是罗列）

| App | 视觉语言一句话 | 它最强的一招 | 它的问题 | 汲古该学 / 该躲 |
|---|---|---|---|---|
| **西窗烛** | 衬线 + 大量留白的**内容平台视觉**，卡片流承载百万文库 | **拟物翻页的交互叙事**：「上下首切换是一种在书堆上移走纸张的感觉」（优设猎人实测点评）；卡片导出打印的字帖模板 | 功能与社区堆叠后，视觉被工具图标淹没；视觉主张让位于"内容全" | **学**：留白 + 衬线的底子、上下句切换的"纸张感"隐喻。**躲**：它的信息密度与入口数量 |
| **几枝** | **一诗一色**的彩色晕染视觉产品 | 传统色"晕染"整屏 + 卡片工坊（三大排版引擎/防孤字）+ 传统纹理底纸 widget | 视觉强于阅读——色彩浓度高，深度阅读会让位给"好看" | **学**：一诗一色的"取色"思路（汲古已做到节气级）、防孤字/避头尾。**躲**：把颜色铺满屏幕 |
| **古诗文网 / 古文岛** | **工具视觉**：白底黑字 + 拼音/赏析/注释/译文四枚图标 | 信息组织与工具完备度（数十万首 + 释文全） | 没有美学主张；四图标 + 长页平铺是"资料库"而非"读过一首诗" | **学**：搜索/工具的正确与克制（汲古"搜索=灵魂功能"同路）。**躲**：无主张的朴素——汲古要用"古书的皮"把工具包起来 |
| **观止（原每日一文）** | **仪式视觉**：白纸黑字、无图、每日一篇、极简 | "一进去就是一篇文章"的纯粹；无登录无算法 | 只有"每日一篇"一件事，无排版纵深（不需要诗词版式） | **学**：今日页的"一屏只有一首"纪律（汲古已有，D-008）。**躲**：它连"出处"都不给 |
| **单读** | **杂志视觉**："白纸黑字"纯黑主色 + 杂志式文章页 + 单向历 | 做减法到"为阅读服务"（砍掉直接评论/互动入口）+ 单向历的每日仪式 | 内容驱动，界面本身可替换性强 | **学**：**"为阅读服务"作为删功能的依据**——这是汲古 D-013 否 TTS、D-040 砍赏画同一套逻辑的现成表述 |
| **岛读** | **极简阅读视觉**：一日一文 + 日历形式推送 + 极简留白 | "极简留白设计，让文字畅快呼吸"；锁屏 widget | 无诗词版式需求 | **学**：留白与日历仪式感（汲古诗历 D-053 已做） |
| **微诗 8.0** | **纸墨视觉**：鸦青/胭脂/月白 + 跟节气走 + 程序化山水 | **"让位给阅读"的取舍纪律**：纸色重一点、字体花一点、山水满一点，文字就退到后面；动效分场景（首页有气氛、阅读页收敛、低电量/减弱动效时安静） | 闭源 iOS；山水体系需大量美术投入（**汲古 D-040 已明确不做图像**） | **学**：换肤"轻"的哲学 + 动效分场景的克制。**躲**：图像/山水体系（票房毒药，已试过） |
| **素扉 SuFei** | **古书视觉**：宣纸 + 竖排 + 衬线 + 妃红印章 + Material You | 用 Material 3 骨架**装**东方皮：竖排首页、淡入淡出转场、预测性返回 | 数据 20 万（汲古 42 万）；无节气/情境编排；无"诗历/关注"体系 | **对标**：技术栈与视觉目标最接近，**建议通读其 Compose 实现**（MIT 可读不可抄）。汲古的赢面在**数据规模 + 节气编排 + 无社区** |

### 🧭 判断：汲古该往哪个方向走

**一句话：走「工具的正确 × 微诗的轻换肤 × 素扉的实现参照」，不追西窗烛的密度，不追几枝的浓度，不碰图像美术。**

三条理由：

1. **横向比，"古书美学 + 纯离线 + 无社区"这个格子只有汲古站着**（雅言 iOS 独占、素扉只有皮没有编排、微诗只有皮没有库、西窗烛有库但是内容平台）。
   差异化不在"更古风"，而在**"42 万条古书皮的工具"**——所以视觉要服务"查得到/读得进"，不是服务"截图好看"。
2. **纵向比，汲古的美学地基（D-004 零彩色秩序 + D-070 28 色 + D-040 无图像）是对的**，问题在**执行层三处不一致**（§2 的 1/2/3），
   而不是方向错。**先修一致性，再谈换 UI**——否则换什么风格都会被"标题用系统 Serif、元信息用 Roboto、切页硬跳"打回原形。
3. **D-040 的教训必须继承**：美术终止的原因是"图像生成质量不可控"。所以本轮美化**一律走"可计算"的路**——
   字体、字距、行距、留白、色值、动效曲线、程序化纹理。**不引入任何图片资产**。这条是硬边界，写进方案里。

---

## 4. 四、具体可落地的美化方案

### 4.1 八条方向（按"改什么 / 参考谁 / 难度 / 风险"）

> 难度按 **Compose 可行性** 分：🟢 纯参数改动（<100 行，无新依赖）；🟡 需要一个新组件/新绘制（1–3 天，无新依赖）；🔴 需要工具链升级或第三方库（需先拍板）。

| # | 改什么 | 参考谁 | 怎么做（到实现层） | 难度 | 风险（会不会破坏"安静阅读"） |
|---|---|---|---|---|---|
| **A1** | **全局字体层次**（最高优先） | 几枝（楷正文+宋题款）、微诗（"字号/行距/留白共同决定阅读感受"）、Ant Design（行高 1.5、对比差≥40） | ①`Theme.kt` 把 `Typography()` 换成自定义 `Typography`：`bodyLarge/bodyMedium/labelSmall` 全族 `fontFamily = Wenkai`；②**标题另立宋体**：新增 `PoemHeadingStyle`（宋体，字号比正文同级 +2~4sp，`letterSpacing` 略放）；③详情页标题从 `FontFamily.Serif` 改用它 | 🟢 | **无风险**，纯增益。唯一注意：文楷在小字号（labelSmall 11-12sp）笔画偏细，元信息可保留系统无衬线做对比 |
| **A2** | **页面转场**（最便宜的气质修复） | 素扉（淡入淡出）、微诗（"动得太明显会抢走注意力"） | `NavHost(enterTransition = { fadeIn(tween(220)) }, exitTransition = { fadeOut(tween(180)) }, popEnterTransition/popExitTransition 同)`；详情页横竖切换改用 `AnimatedContent` 或 `Crossfade` 包住正文区（现在是无过渡 `scrollTo(0)`） | 🟢 | **低风险**。**禁止**做滑动位移/缩放/弹性——位移=现代 App 语感，会直接破坏"纸静"。**只做 opacity** |
| **A3** | **今日页首屏"坐标感"** | 微诗（日期+农历+节气+候与当天诗放在一起，给阅读一个坐标）、岛读（日历仪式） | ①日期从 `bodyMedium` 灰字改为**竖排小字**（右上一列，`M月d日` + 节气），呼应版刻题款；②节气角标改「朱印式」小方章（现为 `surfaceVariant` 圆角底——与 A4 同病）；③底部三 `TextButton` 去图标、改文字链（"收藏 · 做卡片 · 换一首"用 `·` 分隔，减 3 个 Material 图标） | 🟡 | **中风险**：首屏元素增加会削弱"一屏只有一首"。**原则：新增元素一律 `< 12sp` 且灰度（opacity ≤ 0.55）**，不新增色块 |
| **A4** | **书库去卡片化** | 素扉/京墨（对照：卡片的现代语言）、西窗烛（卡片流=内容平台语感） | `ModuleCard` 从 `Surface(圆角+填充)` 改为**界格细线分栏**：`drawBehind` 画上下两条 0.75dp 发丝线（用 `TraditionalColors` 的朝代/四部色，混 60% 宣纸压淡），标题文楷、篇数用小字右对齐；长按置顶保留。**可直接复用 `PoemCard` 的双线界格语言**（§2 第 10 条：向完成度最高的那块看齐） | 🟡 | **中风险**：去卡片后点击热区变隐式，且分组感依赖线条。**必须真机验证**"两列网格里细线是否会糊成一片"；备选方案 = 保留卡片但**圆角归零 + 描边替代填充** |
| **A5** | **竖排模式重做** | 雅言（D-007 主参照，古书样式）、kheti `KhetiVerticalPoem`、AndroidX `text-vertical` | 三个选项，按代价排：<br>①**最小改**：保留现有结构，补上标点（`VERTICAL_DROP` 现在直接丢标点，应改为"标点占半格/贴前字右侧"），列上限 12→按屏高算；<br>②**官方方案**：`androidx.text:text-vertical-compose` 的 `VerticalText`（rc01，旧 API 有 fallback）；<br>③**现成组件**：`kheti` 的 `KhetiVerticalPoem` | 🔴 ①②③ 都需先解决工具链（§4.2） | **低风险（气质上）**——竖排本就是 D-007 定的方向；**高风险（工期上）**。建议**先做①**（纯本地改造，不动依赖），②③ 等工具链决策 |
| **A6** | **空状态 / 准备态"落款化"** | 几枝/微诗的克制留白；`PoemCard` 的朱印语言 | 收藏空态、搜索无结果、准备态统一成一个 `JiguEmptyState` 组件：**一枚朱印（`PoemCard` 同款圆角方 + 白字）+ 一行 12sp 灰字说明 + 大片留白**。文案可带一句诗（如收藏空态用「尚未收录，先读一首」） | 🟢 | **低风险**。注意**朱印不能滥用**——只用在"空/等待/完成"三种状态，否则品牌符号贬值 |
| **A7** | **28 色铺开**（D-070 遗留兑现） | D-070 自留的待办 | ①名句/相关诗词卡装饰线按**朝代色**（已有 `dynastyAccent`，抽成公共 `Modifier.dynastyRule()`）；②书库分组头（经/史/子/集）用四部色细线；③诗历月格"有记录的日子"用节气色淡点；④`Chip` 标签按题材取色（**淡到 12% 透明度**，只做底不做字） | 🟡 | **中风险**：色彩秩序是 D-004 的红线。**纪律：色只出现在"线/点/底"三种极细载体上，永不用于文字与大面积填充** |
| **A8** | **程序化纸纹**（可开关） | 微诗（纸色/墨色）、Stipple（抖动引擎）、`PaperInk` 现有矩阵基建 | 用 `Modifier.drawWithCache` 一次性生成**极低对比噪点层**（LruCache 位图，避免每帧计算），叠在 `background` 上，不透明度 ≤ 0.03；接到"我的"页开关，默认关。**不用任何图片资产** | 🟡 | **高风险**：噪声会降低小字对比度（`shuimo-ui` 的前车之鉴就是对比度），且与 D-070 的对比度审计冲突。**建议只做"研究性实现 + 默认关闭"，不进默认视觉** |

### 4.2 ⚠️ 工具链硬约束（必须先拍板，否则 A5 无解）

本次实测的三条 Maven 元数据（✅）与本项目现状（`gradle/libs.versions.toml`）：

| 方案 | 要求 | 汲古现状 | 结论 |
|---|---|---|---|
| `io.github.iamkings:kheti-compose:0.1.0` | POM 实测依赖 `org.jetbrains.compose.ui:ui` **1.11.1**、`kotlin-stdlib` **2.4.10** | Kotlin **2.0.21**、Compose BOM **2024.12.01**、AGP 8.7.3 | ❌ **直接引入不成立**。要么大版本升级工具链，要么只"读它的排版规则"（规则层 `kheti-core` 纯 Kotlin 零 Compose 依赖，可考虑只搬规则） |
| `org.tiqian:tiqian-compose:0.1.0-alpha05` | POM 实测依赖 `org.jetbrains.compose.*` **1.11.1** | 同上 | ❌ 同上；且 **MPL-2.0**（文件级 copyleft，改动文件须开源）——对 Apache-2.0 项目是新增义务，需拍板 |
| `androidx.text:text-vertical-compose:1.0.0-rc01` | module 实测依赖 `androidx.compose.ui:ui` **1.12.1** | Compose BOM 2024.12.01（≈1.7.x） | ❌ 需把 Compose 提到 1.12.x——跨 5 个小版本，属"基础设施升级"级工程，**不能夹在美化批里做** |

> **建议**：本轮美化 **A1–A4 / A6 / A7 全部走"零新依赖"路线**（这正是它们的价值：当天可改、可回滚、可真机验收）；
> 竖排 A5 只做"①最小改"；把"要不要升 Compose 1.12 换官方竖排"**单独立项**，不塞进本轮。

### 4.3 明确"不要做"的四件事

| 不要做 | 理由 |
|---|---|
| **M3 Expressive（弹性动效/大形状/彩色）** | 2026 年 Android 的默认审美方向，但它的语言是"活泼、有表现力"。汲古要"安静"。**只借 M3 骨架，不借 M3 表情** |
| **拟物翻页（pagecurl）/ 滑动位移转场** | D-007 已定"保持滚动、长文不分页"；位移与卷曲都是现代/拟物双重的"动"，与"纸静"冲突。要拟物只做**opacity + 极短时长** |
| **任何图片/山水/画心资产** | D-040 已终止（图像质量不可控 + 23MB 资源）。本轮全部走"可计算"：字体/字距/留白/色/曲线/程序化纹 |
| **为"更古风"加装饰元素**（云纹/回纹/边框/毛笔字） | 微诗的判据直接可用：**"纸色重一点、字体花一点、山水满一点，文字就可能退到了后面"**。汲古的正文是唯一主角 |

---

## 5. 五、汲古 UI 美化路线建议（分优先级）

### P0 —— 一致性修复批（**当天可改，零新依赖，建议下一批就做**）

> 这三件事解决的不是"好不好看"，而是"现在自相矛盾"。做完再谈风格，否则任何美化都被打回原形。

1. **A1 字体层次**：`Typography()` 全族接文楷；标题另立宋体样式；详情页标题去 `FontFamily.Serif`。（≈ 1 个文件 + 1 处调用）
2. **A2 转场**：`NavHost` 四个 transition 全 opacity；横竖切换加 `AnimatedContent`。（≈ 20 行）
3. **A6 空状态统一**：抽 `JiguEmptyState`（朱印 + 一行灰字），先接收藏/搜索无结果/准备态三处。

**验收方式**：真机对比截图（今日页 / 详情页 / 收藏空态 / 书库），重点看"标题与正文是否同一家族"、"切页是否还有硬跳"。

### P1 —— 气质批（1 周内，无新依赖）

4. **A4 书库去卡片化**（先用"圆角归零 + 描边替代填充"试水，再决定是否上界格细线）——这是"要不要换 UI"的**第一块试验田**，因为它最像现代 App、也最能看出纸感能否成立。
5. **A3 今日页坐标感**（日期竖排小字 + 节气朱印式角标 + 底部按钮去 Material 图标）。
6. **A7 28 色铺开**（先做①②：名句卡装饰线、书库分组头四部色线）。

### P2 —— 差异化批（需评估，单独立项）

7. **A5 竖排"最小改"**：补标点处理 + 列数自适应屏高（**不动依赖**）。
8. **A8 纸纹**：研究性实现 + 默认关闭 + 真机对比度实测后再议。

### P3 —— 需用户拍板的架构决策（不塞进美化批）

9. **是否升级 Compose 1.12 / Kotlin 2.2+**：换来官方 `text-vertical` 竖排 + 可选 kheti 组件；代价是全项目回归测试。
10. **是否换/加标题字体**（汇文明朝体 ✅可商用 / 京华老宋体 GJ 版 ◐ / 上图东观体 ⚠️非营利限定）：需**版权声明与许可副本入库**，且字体文件影响 APK 体积（现字体子集已 7.36MB，正文 42 万条生僻字已裁过——**标题字体须单独子集**）。

---

## 6. 六、需用户拍板的问题清单

1. **本轮目标是"修一致性"还是"换风格"？** —— 本文建议：先 P0 修一致性（1 天），再 P1 试一块（书库卡）看真机反应，**不要一次性大改**。
2. **书库卡片要不要去卡片化？** —— 这是"UI 是否要换"的分水岭：留卡片 = 现代 App 语感；去卡片 = 古书/纸签语感。**建议先做"圆角归零 + 描边"的低成本试水**再定。
3. **标题字体：维持文楷单字体，还是引入宋体标题？** —— 若引入，选哪款：**汇文明朝体**（许可最干净，✅可商用可嵌入）、**京华老宋体 GJ 古籍版**（最贴古籍字形，◐需核对条款）、**上图东观体**（字形最正，⚠️非营利限定，开源分发是否算非营利需确认）。
4. **竖排优先级**：是"现在就要好竖排"（→ 需 Compose 1.12 升级，单独立项），还是"接受现有竖排 + 补标点"？
5. **28 色的铺开边界**：本文建议"只做线/点/底、透明度 ≤ 12%、永不用于文字"。是否同意把它写成 D-0xx 纪律条（防止后续批次又把颜色铺开）？
6. **纸纹要不要做**：它是唯一能直接破坏"安静阅读"的一项（对比度风险）。建议"做但默认关"，是否接受？

---

## 附：信息来源与验证状态

### ✅ 本次实际 fetch / 下载验证

- **赫蹏预览页** https://sivan.github.io/heti/ （古文/诗词/竖排/标点挤压特性原文）
- **赫蹏仓库 README** https://raw.githubusercontent.com/sivan/heti/master/README.md
- **kheti README / NOTICE** https://raw.githubusercontent.com/IAmKings/kheti/master/README.md · [NOTICE](https://raw.githubusercontent.com/IAmKings/kheti/master/NOTICE)（MIT + 上游 heti 版权链完整）
- **kheti Maven 元数据与 POM** https://repo1.maven.org/maven2/io/github/iamkings/ · [kheti-compose-android POM](https://repo1.maven.org/maven2/io/github/iamkings/kheti-compose-android/0.1.0/kheti-compose-android-0.1.0.pom)（版本 0.1.0 / MIT / 依赖 Compose 1.11.1 + Kotlin 2.4.10）
- **kheti 项目页** https://klibs.io/project/IAmKings/kheti
- **提椠 Maven 元数据与 POM** https://repo1.maven.org/maven2/org/tiqian/ · [tiqian-compose POM](https://repo1.maven.org/maven2/org/tiqian/tiqian-compose/0.1.0-alpha05/tiqian-compose-0.1.0-alpha05.pom)（0.1.0-alpha05 / **MPL-2.0**）
- **AndroidX text-vertical Maven 元数据** https://dl.google.com/dl/android/maven2/androidx/text/text-vertical-compose/maven-metadata.xml（1.0.0-rc01，2026-12-02）+ module 依赖 Compose 1.12.1
- **Mobbin 定价** https://mobbin.com/pricing（Pro $10/月年付、Team $16/人/月）
- **UI Notes** https://uinotes.com（486 App / 183,207 截图）
- **Refero** https://refero.design + https://refero.design/upgrade（免费档 ~3%）
- **Land-book** https://land-book.com · **Collect UI** https://collectui.com
- **微诗开发者长文** https://sspai.com/post/116892 （8.0 方法论全文，含"让位给阅读""动效分寸"原话）
- **微诗官网** https://weshici.com （节气时间轴、五种画风、Duo 双栏）
- **几枝 widget 页** https://jizhi.yichenlab.com/zh-CN/widget
- **素扉 README（经 jsDelivr 取原文）** https://cdn.jsdelivr.net/gh/wceng/SuFei@main/README.md （MIT / Compose 1.7 / 竖排+妃红印章+宣纸 / 淡入淡出）
- **京墨 README** https://raw.githubusercontent.com/hefengbao/jingmo/master/README.md · 官网 https://jingmo.ruaruan.com
- **汇文明朝体授权原文** https://github.com/cntrump/imitation_typeface_fonts
- **上图东观体许可** https://www.library.sh.cn/special/dongguanti/ · https://fonts.zeoseven.com/items/488/
- **优设·西窗烛交互点评** https://www.uisdc.com/hunter/0221485281.html
- **UI中国《每日诗词【国风】》** http://m.ui.cn/details/599930
- **Ant Design 排版规范** https://ant.design/docs/spec/typography
- **古诗文网** https://www.gushiwen.cn
- 本地读码：`ui/theme/Theme.kt`、`ui/theme/TraditionalColors.kt`、`ui/detail/DetailScreen.kt`、`ui/detail/PoemLayout.kt`、`ui/today/TodayScreen.kt`、`ui/library/LibraryScreen.kt`、`ui/share/PoemCard.kt`、`ui/art/PaperInk.kt`、`ui/favorites/FavoritesScreen.kt`、`MainActivity.kt`、`gradle/libs.versions.toml`

### ◐ 仅搜索级（搜索摘要读到，正文页未打开）

- Pttrns（免费政策、7,000+ 模式）：https://www.pttrns.com
- Page Flows（原 Screenlane）定价与库量：https://pageflows.com
- ScreensDesign：https://screensdesign.com
- Android 16 `Paint.VERTICAL_TEXT_FLAG`（API 36）：https://android-developers.googleblog.com/2025/01/first-beta-android16.html
- AndroidX text-vertical release notes（`VerticalText` composable / `buildVerticalText` DSL / 旧 API fallback）
- M3 Expressive / Compose Material 3 1.5.0 稳定（2026-11）：https://m3.material.io/blog/compose-material-3-is-stable
- 京华老宋体 3.0 与字形版：https://zhuanlan.zhihu.com/p/1915922891633043436
- 水墨 UI shuimo-ui 与社区反馈：https://www.npmjs.com/package/shuimo-ui
- Zixiao Labs UI kits（新中式）：https://github.com/zixiao-labs/ui-kit
- Chinese Color Atlas 免费样包：https://chinesecoloratlas.com/resources/free
- 中国传统配色工作台：https://github.com/nevertoday/zhongguo-traditional-colors
- Figma Community 中文资源（字体集/竖排插件）：见 §1.5 各行
- pagecurl：https://github.com/oleksandrbalan/pagecurl
- Stipple 抖动引擎：https://dev.to/jn_tursk_0fd72ffe51c3cc/i-made-compose-ui-look-printed-a-dither-engine-in-commonmain-shaders-optional-1eg9
- 单读/ONE一个/岛读/观止 视觉与设计理念（豌豆荚设计奖、人人都是产品经理等二手分析）
- 西窗烛/几枝/观止 App Store 与商店文案（视觉描述部分）

### ⛔ 本机受阻（结论已降级，勿当已验证）

- Figma Community 全站 **HTTP 403** —— §1.5 全部结论为"搜索级"，未进入站内验证
- Dribbble / Behance / Awwwards / 知乎 / npm 详情页 —— 403 或超时
- 微信公众号文章（国风 Design Token 那篇）—— 仅搜索摘要
- `m3.material.io` 与 `developer.android.com` 正文页 —— fetch 失败（元数据经 dl.google.com 验证成功，正文未读）

---

> **一句话交付**：汲古不缺风格方向，缺的是**把已有的宣纸/墨/朱印从"主题色"变成"排版纪律"**。
> 先花一天修好字体层次与转场（P0），再拿书库卡做一次"去卡片化"的真机实验（P1），
> 竖排与纸纹等工具链/对比度有答案了再动（P2/P3）。**全程不加一张图片、不引一个依赖、不碰 M3 Expressive。**
