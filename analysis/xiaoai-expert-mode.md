# 专家模式（MiClaw）链路与接管边界

样本：小爱 `8.2.81.10409`（`508002081`）。本文记录 8.2.81 引入的「专家模式」在新架构里的位置，
以及当前模块为什么接管不到它。结论来自离线 DEX 结构核对，未经真机验证。

## 1. 专家模式是一套独立的 MiClaw 引擎

8.2.81 新增了完整的 MiClaw agent 前端与运行时，与主对话引擎并列：

| 角色 | 8.2.81 符号 | 说明 |
| --- | --- | --- |
| 引擎路由枚举 | `w31.e$b` 中的 `MICLAW_ENGINE` / `XIAOAI_CLAW` | 主引擎仍是 `MAIN_ENGINE`；专家模式使用独立路由 |
| 引擎实现 | `e51.v`（实现 `p31.b1`，171 个方法） | 由 `e51.w.create(p61.i)` 创建，`p31.p1.o()` 取得 |
| 请求入口 | `e51.v.startNlpStreaming(...)`（suspend，带 query/agentId/附件/skill 等参数） | 专家模式一次提问的发送入口 |
| 出站事件 | `e51.v.sendEvent(Event)` / `sendEvent(Event, Z)` / `sendEvent(p31.a1$d)` | 仍通过 AIVS `Event`，但走 MiClaw 引擎 |
| 入站指令 | `e51.v.E(Instruction, p31.v)` / `z0(Instruction)`、`setVoiceInstructionListener(p31.v)` | 仍消费 AIVS `Instruction` |
| 数据模型 | `com.xiaomi.voiceassist.miclaw.model.*`（`MiClawStreamingState`、`MiClawToolCall`、`MiClawChatSession` 等 49 个类） | 专家模式 UI 的流式状态与工具调用模型 |
| 持久化 | Room 表 `miclaw_agents` / `miclaw_files` / `miclaw_moments` | 与主对话历史分离 |
| 服务端 | `miclaw-ecology.developer.miui.com`、`/api/universal/proxy/miclaw/v1/image-task` 等 | 专家模式有自己的云服务与代理接口 |

AIVS API 侧同时新增了与专家模式相关的协议字段：

- `Application$ApplicationStatePayload.is_miclaw_expert_mode` / `is_xiaoai_miclaw_fusion`
  （主引擎事件上下文会带这两个标记）；
- 指令 `Nlp.MiClawIntentDecisionResult`（字段 `miclaw_decision`）用于路由决策；
- `Template$ToastStreamStyle.MICLAW_THINKING_CHAIN` 用于专家模式思考链卡片。

## 2. 当前模块为什么接不到

`AssistantVersion` / `DialogueHookDiscovery` 定位并 hook 的是主对话引擎 `p31.o0`
（`D0` 出站、`H0` 入站、`b0` 投递、`p31.g` session）。专家模式提问走 `e51.v`
（`MICLAW_ENGINE`）自身的 `sendEvent`/`startNlpStreaming`，不经过 `p31.o0.D0`；
回答由 MiClaw 引擎解析成 `MiClawStreamingState` 后交给专家模式 UI 渲染，也不经过
主引擎的 `H0`/`b0`。因此模块既拦不到出站问题，也没有可注入的原生卡片链路，
专家模式下始终是原厂（云端 MiClaw agent）回答。

另外，专家模式的 agent 工具（如 `voiceassist__controlApp` 终态 UIAgent 桥接命令）
由云端 agent 决策后下发，本地只执行；替换模型会同时影响工具调用语义，不能只替换文本回答。

## 3. 可选接管路线

| 方案 | 做法 | 代价/风险 |
| --- | --- | --- |
| A. 保持原厂（当前） | 文档+状态提示：专家模式不接管 | 无风险；用户需切回普通模式才用自选模型 |
| B. 中等：hook MiClaw 引擎 | 在 `e51.v.startNlpStreaming`/`sendEvent` 出站拦截 query，抑制原厂请求；把自选模型回答合成为 AIVS `Nlp.StartStream` / `Template.ToastStream` / `Nlp.FinishStream` 序列，注入 `e51.v` 的指令入口（`E`/`z0`）让专家模式 UI 渲染 | 需要处理 suspend 协程调用、区分 agent/附件/工具轮次；UI 是否只认 `MiClawStreamingState` 需真机验证；e51.v 混淆名随版本变化 |
| C. 长期：引擎适配器抽象 | 把「主引擎」与「MiClaw 引擎」都纳入 DEX 结构发现，定义统一的出站/入站/投递适配接口 | 工作量大，但能覆盖专家模式与后续新引擎 |

## 4. 待验证

- 专家模式是否在所有入口都先在主引擎做一次意图路由（`is_miclaw_expert_mode` 上下文 +
  `Nlp.MiClawIntentDecisionResult`），还是用户切换 AI 模式后直接走 MiClaw 引擎；
- MiClaw UI 是否只消费 `MiClawStreamingState`，还是也能回退渲染 AIVS `Template` 卡片；
- `e51.v.startNlpStreaming` 的公开调用方（usecase 层）是否有更稳定的 hook 点。

## 5. 证据

- 类/方法：`mt_apk_dex_list_classes`（`Le51/` 79 个类、`com/xiaomi/voiceassist/miclaw/` 49 个类）、
  `mt_apk_dex_read_class_outline`（`e51.v`）、`mt_apk_dex_xref`（`e51.v` 由 `e51.w.create` 创建、
  `p31.p1.o()` 返回、`ApplicationStatePayload.setIsMiclawExpertMode` 调用点）；
- 字符串：`e51.v` 引用 `Nlp.StartPreStream/StartStream/FinishStream/FinishPreStream`、
  `Template.ToastStreamStyle.MICLAW_THINKING_CHAIN`、`miclaw`、`MiclawFileAttachments` 等；
- 服务端/DB 字符串：`miclaw-ecology.developer.miui.com`、`/api/universal/proxy/miclaw/v1/image-task`、
  Room 表 `miclaw_agents`/`miclaw_files`/`miclaw_moments`。
