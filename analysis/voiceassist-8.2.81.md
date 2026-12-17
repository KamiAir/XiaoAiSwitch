# 小爱 8.2.81.10409 适配

静态样本：`com.miui.voiceassist`，versionName `8.2.81.10409`，versionCode `508002081`；APK
SHA-256 `18eb93ec3b439aa9aa014fe7346207bd55d803a1d384fbb9242ed6c19f32c14f`。
签名证书 SHA-256 `c9009d01ebf9f5d0302bc71b2fe9aa9a47a432bba17308a3111b75d7b2149025`，与模块内置
小米证书一致；32 个 `classes*.dex`、152968 个类，单 dex 均小于 64 MiB。
本文结论来自离线 DEX 解析与对 `AssistantVersion.matches` 条件的静态复核，**不是真机运行结果**。

## 1. 观察

### 1.1 对话引擎结构未变

`DialogueHookDiscovery` 在本机样本上推断出的布局与 8.2.70 基线完全一致：

```
p31.o0 | D0 | H0 | b0 | y | p31.g
```

即引擎类、`post`/`receive`/`deliver`、`Handler` 字段与 session 均保留原名，`8.2.81`
可以走「8.x 家族 + 运行时校验」路径；`FeatureHookDiscovery` 的旧规则也能重绑大部分功能。

### 1.2 随 8.2.81 变化的符号

| role | 8.2.70 基线 | 8.2.81 实际 |
| --- | --- | --- |
| tts / ttsSingleton | `p31.e1` / 字段 `a` | 同名，**类结构与字节码变化**（指纹失配） |
| producer | `sj1.b` | `tj1.b` |
| chainOwner | `dp1.d3` | `ep1.d3` |
| chain | `ap1.k` | `bp1.k` |
| gallery | `jf1.n1$b` | `kf1.n1$b` |
| glide | `je1.a` | `ke1.a` |
| markdownOperation | `zg1.jf` | `ah1.of` |
| renderer | `wn1.d` | `xn1.d` |
| streamedCard | `com.xiaomi.voiceassistant.instruction.card.stream.b` | 同名，指纹变化 |
| memoryQuery | `x51.m0` | 同名，指纹变化 |
| queryCard | `p31.y0` | 同名，指纹变化 |

未变化（直接沿用基线名即可通过校验）：`dialogContext`=`engine.context.j0`、`ttsCallback`=`g21.a`、
`prefs`=`baselibrary.utils.i1`、`cache`=`i1$f0`、`fullCard`=`card.k`、`duplex`=`a41.g`、
`memoryBuilder`=`x51.m0$e`、`memoryOrigin`=`utils.p6`、`fullFactory`/`floatingFactory`=`i0`/`k0`、
`galleryOpen`=`g`。

### 1.3 旧规则下的降级

8.2.81 上 `hook-layout-8.tsv` 的旧 25 条规则能命中 19 个 role；`streamedCard`、`chainOwner`、
`memoryQuery`、`queryCard`、`tts`、`ttsSingleton` 6 项因类结构变化失配。对应影响：

- `ATTACHMENTS`（识图/图片问答）关闭：`Images.discover` 需要 producer/prefs/chainOwner/chain/cache 齐全，
  `chainOwner` 缺失导致整体回退到 8.2.70 名字（`dp1.d3` 已不存在）；
- `MARKDOWN`（原生 Markdown 卡片补丁）关闭：`Markdown.discover` 需要 7 个 role 齐全，
  `streamedCard` 缺失导致回退到 8.2.70 名字（`zg1.jf` 已不存在）；
- 其余 `VOICE`、`DUPLEX`、`THINKING`、`DRAWING`、`NATIVE_MEMORY`、`QUERY_CARD` 仍能由发现的
  新名字或基线回退通过运行时校验。

### 1.5 图片附件调用点复核

`Images` 映射实际用于 `ImageBridge.install` 的成员与 8.2.81 调用点已核对：

| 成员 | 8.2.81 实际 | 调用点 |
| --- | --- | --- |
| `producer.saveImageLocalPath(String,String)` | `tj1.b` | `tj1.b$c.onSuccess`、`tj1.b$e.onSuccess`、`tj1.b.b(...)`、`AiImg2ImgActivity$j/m/q/u.onSuccess` |
| `chainOwner.setMultiModalChain(chain)` | `ep1.d3` | `ep1.d3$g.onProcessChainFinish`、`ep1.d3$g.onProcessFinish` |
| `prefs.getString(String,String)` | `baselibrary.utils.i1` | 原图路径读取 |
| `cache.getImageCacheIndex(String)` | `i1$f0` | 普通图片附件缓存索引 |

即普通图片问答与拍照两条上传链路的成功回调都经过这两个 hook 点，`V8_81` 精确基线下
`ATTACHMENTS` 的安装条件与运行时取证路径完整。

### 1.4 手机控制

`VerifiedControlPayload.identity` 在本样本上为
`af710b5f5409689d86cb02bd89535327141d433481b6d67f3da0e13fa42572fd`，与已验收 8.2.70 的
`ce7f20a7…` 不同，因此动态发现路径不会自动复用控制后端。8.2.81 的控制后端符号也有变化：

| 角色 | 8.2.70 基线 | 8.2.81 实际 |
| --- | --- | --- |
| permissions | `com.xiaomi.voiceassistant.utils.o6` | 同名 |
| scope | `ws1.b$f` | `xs1.b$f` |
| callback | `u62.g` | `v62.g` |
| tasks | `r21.e` | 同名 |
| capture | `r21.t` | 同名 |
| window | `com.xiaomi.voiceassistant.utils.ba` | `com.xiaomi.voiceassistant.utils.aa` |
| input | `com.xiaomi.voiceassist.baselibrary.utils.h0` | 同名 |

按 `NativePhoneAccess.available` 与 `PhoneControl` 的实际调用逐项静态复核，新符号的
`hasAccessScreenContentPermission`/`hasAccessScreenControlPermission` 参数类型、`getBool`/
`getCode` 返回类型、`accept(Object)` 回调接口、`getTopTaskOfDisplay`、`takeScreenshotAndExcludeSelf`、
`insertFocusText`、`getWindowType`、`UiManager`/`FloatViewRootLayout` 形状均匹配
（`scope.VisibleWindow` 静态字段、`PAG/uiagent_progressing.pag` 素材也存在）。因此把 8.2.81
作为精确基线时使用表中的控制后端；手机控制仍需真机屏幕授权与输入投递验收。

## 2. 修复

1. `AssistantVersion` 增加 `V8_81` 精确基线（`forCode(508002081)`），使用 8.2.81 的功能符号与
   上表的控制后端，`resolve` 优先使用 `forCode` 命中项并进入 exact 路径；原 `8.2.70` 基线不变。
2. `core/src/main/resources/io/github/xiaoaiswitch/core/hook-layout-8.tsv` 追加由 8.2.81 样本生成的
   6 条指纹（`tts`、`ttsSingleton`、`chainOwner`、`streamedCard`、`memoryQuery`、`queryCard`），
   原有 25 条保留。同一 family 的多套规则按 shape/body 指纹区分，不同版本互不误判。
3. 未识别的主版本不再直接放弃：`LocalHookDiscovery` 允许 family 未知时扫描，`FeatureHookDiscovery`
   依次尝试 8/7 两套规则，`resolveDiscovered` 用「neutral」档案把每个功能限制为「符号发现 + 运行时
   probe」才启用，控制保持原厂。8.2.70/8.2.81 的正常路径不变。

离线复核结果：

- `FeatureHookDiscovery.find(8, apk)`：25/25 role 全部命中，且名字与上表一致；
- 以发现结果构造的映射逐项复核 `AssistantVersion.matches`：`VOICE`、`DUPLEX`、`THINKING`、
  `ATTACHMENTS`、`DRAWING`、`MARKDOWN`、`NATIVE_MEMORY`、`QUERY_CARD` 全部通过；
- 8.2.81 精确基线的控制后端按 §1.4 逐项通过 `NativePhoneAccess.available` 的静态等价检查；
- `family=0` 规则回退在 8.2.81 上与 `find(8)` 结果一致（25/25），`find(7)` 无命中；
- 8.2.70 的旧规则行未改动，旧版本走原有匹配路径。

## 3. 真机待验证

本记录未连接设备，以下仍需在 8.2.81 真机上逐项确认：识图（原图/缓存映射）、绘图预览、
原生 Markdown 卡片、双工语音与全局记忆的实际交互，以及手机控制的屏幕内容/操控授权、
输入投递与停止流程。控制后端虽通过静态形状检查，`NativePhoneAccess.available` 在失败时
会回退原厂，不会带病接管；但真机验收仍是启用精确基线的前提。

## 4. 关键结论

8.2.81 不是「模块完全失效」，而是 8.2.70 → 8.2.81 的一次混淆重排：对话引擎、session、TTS 回调、
prefs、卡片类、双工与记忆类大部分保留，图片链、Markdown 操作类与控制 scope/callback/window
名字变化。补 6 条指纹 + 一条精确基线后，静态核验下 9 项功能全部可由本机发现或精确基线覆盖。

## 5. 复现方式

需要 8.2.81 与 8.2.70 两个样本 APK（不随仓库发布）：按 `FeatureRuleGenerator` 的 `symbols()` 填入
8.2.81 实际符号，运行 `rulesFor` 生成规则；与现有 `hook-layout-8.tsv` 按 role 合并、去重后自检
`find` 能唯一解析全部 role。规则只输出类结构/方法体指纹，不导出 APK 内容。

## 6. 8.2.81 补充：Markdown 映射、识屏截图与“翻译屏幕”

- **Markdown 映射顺序**：`V8_81` 的 `Markdown` 记录把 `renderer` 与 `streamedCard` 顺序写反，导致
  `ReplyMarkdown.install` 在 `xn1.d` 上找不到 `bindView` 而抛错，`MARKDOWN` 被 `installOptional`
  摘除（Hook 状态显示“保留原厂：Markdown”）。0.10.18 已按
  `operation / fullCardFactory / floatingCardFactory / fullCard / renderer / streamedCard / rendererSingleton`
  的字段顺序修正为 `ah1.of / i0 / k0 / card.k / xn1.d / stream.b / a`。
- **识屏“解答题目”**：`ImageNlpAction.execute` → `vr1.e0.takePictureAndSend` → `vr1.e0.q` →
  `x51.m0.startQuery`；queryOrigin 为 `com.miui.voiceassist.query&&screen_recognition`，路由
  `FORCE_MAIN`，事件 `MultiModalState.image_info` 只带 fileId。裁剪后的截图 Uri 保存在
  `com.xiaomi.voiceassistant.za` 的 screenInfo（静态字段 `c`，`zq1.f.getScreenContent()`），
  不走普通附件的 `saveImageLocalPath` / `image_cache_index` 映射，所以旧 `ImageBridge` 找不到原图。
  0.10.18 在 `outbound` 检测 `screen_recognition` origin（`utils.p6.getLastQueryOrigin` 或事件
  `General.RequestState.origin`），从 `za.screenInfo` 取 Uri 作为识图输入；未启用识图模型或取不到
  截图时保留原厂链路。
- **识屏“翻译屏幕”**：`ImageTranslateAction.execute` → `vr1.e0.launchTranslateFromRecognition` →
  `vr1.v.launchTranslateFromRecognition` → `MultiModalBridge.startScreenTranslationActivity` →
  小爱自家 `ScreenTranslationActivity`；请求事件是 `Application.ImageTranslation`（经主引擎
  `p31.g.sendEvent`），响应 `Template.ImageTranslation` 由 `ah1.ud` 分发回
  `ScreenTranslationActivity` / `ScreenTranslationService`。该路径没有调用
  `com.xiaomi.aiasst.vision`；翻译应用只出现在选中文本“翻译”气泡
  （`TextTranslateAction → utils.o8.startAiVisionTranslateText`）、翻译卡片退出时
  `translation.l.startAiTranslateService` 以及桌面快捷方式更新（`x51.v0.updateShortcut`）。
  “翻译屏幕”故障需真机日志进一步确认，暂未归因于模块。

## 7. 0.10.19：识屏“翻译”动作的分流

真机日志（8.2.81）确认：识屏左下角“翻译屏幕”提示气泡走的是
`ImageNlpAction(CONTENT_NLP, content=翻译屏幕)` → `vr1.e0.takePictureAndSend` → `x51.m0.startQuery`
（origin=`com.miui.voiceassist.query&&screen_recognition`），原厂流程依赖云侧指令（`Launcher.LaunchApp`
等）调用 `com.xiaomi.aiasst.vision` 的屏幕翻译。模块此前把它当普通识图请求截走，导致模型收到
“翻译屏幕”文本/截图而翻译应用不启动。0.10.19 起按以下规则分流（仅 `V8_81` 精确基线）：

| 气泡/动作 | 原厂实现 | 模块行为 |
| --- | --- | --- |
| 识屏“翻译屏幕”提示 | `ImageNlpAction(CONTENT_NLP, 翻译屏幕)` → 云侧 | **保留原厂**（`outbound` 检测 `screen_recognition` + 文本为翻译屏幕时直接放行） |
| 识屏“解答题目”提示 | `ImageNlpAction(CONTENT_NLP, 解答题目)` | 自选识图模型 + 屏幕截图（`za.screenInfo`） |
| 框选图片“翻译” | `ImageTranslateAction` → `vr1.e0.launchTranslateFromRecognition` → 小爱翻译页 | hook `launchTranslateFromRecognition`，改为 `takePictureAndSend(rect, CONTENT_NLP, "翻译这张图片中的文字")` → 识图模型 |
| 选择文字“翻译” | `TextTranslateAction` → `utils.o8.startAiVisionTranslateText` → 翻译应用词典窗 | hook `startAiVisionTranslateText`，改为 `x51.m0.startQuery("翻译以下文字：…")` → 对话模型 |
| 问小爱 / 复制 / 打开 / 记一下 | 原厂 | 不变（问小爱仍由现有 `Nlp.Request*` / 识屏截图链路接管） |

两个“翻译”拦截点先读取模块配置（`content://io.github.xiaoaiswitch.config` 的 `config`）确认总开关与
对应通道（文字→chat，图片→vision）已启用；未启用或配置读取失败时保留原厂路径。转换后的请求都通过
`x51.m0.startQuery` 进入主引擎，由现有的 `outbound`/`inbound` 逻辑统一处理与回填。

## 8. 0.10.20：模型 LaTeX 定界符归一

真机反馈：0.10.19 下自定义模型回答里的数学公式仍显示为原文，`\(`/`\[` 的反斜杠被 Markdown
当转义吃掉，`\le` 等命令外露。8.2.81 原厂渲染链路复核：

- `t61.f.n` 创建 `a71.i`（JLatexMathPlugin）时同时启用 `inlinesEnabled`、`blocksEnabled`、
  `blocksLegacy`；`a71.e` 解析单 `$...$`（可跨行，`assets/mock_latex.txt` 124 处单 `$`、无 `$$`），
  `a71.f` 是 legacy `$$` 块解析器（行首 `$$` 开始、行尾 `$$` 结束）。原厂没有 `\(...\)`、
  `\[...\]` 定界符支持。
- 模块侧及原厂流式链路（`rh1.c0.B0` → `w71.e.handleMarkdown` → `stream.g.updateText` → `l22.e`）
  未发现会改写命令反斜杠或插入空格的逻辑；`w71.e$a` 只把 `{align*` 归一为 `{align`，`w71.e$c`
  做表格合并。
- 用户样本（deepseek-flash 1214，2026-12-17）：
  - 原小爱 `$...$` 回答（48 个 `$`、0 个 `\(`/`\[`、11 个 `\ `，含 `\boxed{1.6\ \text{A}}`）显示正常，
    确认原厂 `$` 路径可用；
  - 未正常渲染的 deepseek 回答（0 个 `$`）中 `\le`/`\omega`/`\sum` 原文没有空格，`\ ` 仅 5 处
    （如 `x[-1]=2,\ x[0]=0`）；截图中的 `\ le` 更像是公式未被识别时的纯文本显示差异。两份样本的
    `_` 缺失为复制/导出丢字，不作为归一化依据。

0.10.20 处理（`core/.../LatexText.java`）：

- 卡片发出前把 `\(...\)` 归一为 `$...$`；`\[...\]` 归一为列 0 的 legacy `$$` 块（块前后保证换行，
  不改公式内部 `\\[...]`、`\begin{...}` 等）；已有 `$...$`/`$$...$$` 保持原样。
- 跳过围栏代码、行内代码和转义反斜杠（`\\(`、`\\[2pt]` 不转）；跨 delta 缓冲尾部 `\`、
  反引号与围栏前缀，`Stream` 的输出与整段 `normalize` 一致。
- `ReplyStream.delta`/`finish` 的流式卡片、非流式控制回答与 `finish` 兜底都走 `display`；
  仅在 `Feature.MARKDOWN` 生效时启用；chat 历史与 TTS 仍用模型原文。
- 用户确认模型用 `$...$`/`$$...$$` 时显示正常；样本显示模型原文为 `\le`，故不做反斜杠后空格合并。

单测：`core/.../LatexTextTest.java`（定界符、块、代码、转义、表格，以及所有二分/逐字符分片输出
与整段 `normalize` 一致）。

## 9. 常见问题：纯文本提示“请先添加图片，再使用识图模型。”

- 现象：在 App 主输入框只发文本（不带图片）时出现该提示。
- 原因：设置 → 通用设置 →「普通输入默认通道」被设为「识图」。`QueryRouter.select` 在无图且
  `useVision=false` 时直接采用默认通道，纯文本因此进入 vision 通道；`HookEntry.start()` 因没有
  附件给出该提示。图片、识屏和显式 `/vision ` 仍会走识图，不受影响。
- 处理：把「普通输入默认通道」改回「文本」即可；与 0.10.19/0.10.20 无关，不是回归。
- 可选改进（未实施）：`defaultRoute="vision"` 且无图时自动回退文本通道；待用户确认是否需要。
