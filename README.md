# DeepChat —— 阶段一作品：支持流式输出的 Android AI 聊天 App

> 个人技术路线「端侧 AI Agent」阶段一交付物。
> 一个装进手机、连接 DeepSeek 大模型、打字机式流式输出的聊天 App。

（演示视频/GIF 位置——发布前录好后补在这里）

## 功能

- **真实多轮对话**：带上下文（最近 20 条），AI 记得你上一句说了什么
- **流式输出（SSE）**：回复像打字机一样逐字出现，不是憋半天一次性弹出
- **全链路异常处理**：断网 / 超时 / Key 失效(401) / 余额不足(402) / 限流(429) 都有中文提示，不崩溃
- 深色模式自动适配；API Key 未配置时显示新手引导页

## 技术栈

| 层 | 选型 | 负责什么 |
|---|---|---|
| 界面层 | Jetpack Compose + Material 3 | 聊天气泡、输入栏、错误横幅 |
| 状态层 | ViewModel + StateFlow | 界面与逻辑分离，单向数据流 |
| 数据层 | Retrofit + OkHttp + Gson | 调 DeepSeek `chat/completions`，解析 SSE 流 |

## 快速运行

1. 安装 [Android Studio](https://developer.android.com/studio)（最新稳定版即可）
2. 打开本项目目录，等待 Gradle 同步完成（已预配腾讯/阿里云镜像，国内网络可直接同步）
3. 到 [platform.deepseek.com](https://platform.deepseek.com) 注册并创建一个 API Key
4. 在项目根目录 `local.properties`（Android Studio 打开项目后会自动生成此文件）里加一行：
   ```
   DEEPSEEK_API_KEY=sk-你的Key
   ```
5. 选一个模拟器或真机，点 Run ▶

> `local.properties` 已被 `.gitignore` 排除——Key 永远不会进 Git。

## 项目结构（同时是学习地图）

```
app/src/main/java/com/example/deepchat/
├── MainActivity.kt          # 入口：只做一件事——把界面挂上去
├── data/                    # ── 数据层 ──
│   ├── Models.kt            # 消息模型 + API 的 JSON 结构（学 Kotlin 数据类看这里）
│   ├── DeepSeekApi.kt       # Retrofit 接口声明（学"声明式网络接口"看这里）
│   └── ChatRepository.kt    # SSE 流式解析——本项目最核心的 50 行
└── ui/                      # ── 界面层 + 状态层 ──
    ├── ChatViewModel.kt     # 状态管理、错误翻译（学 ViewModel/StateFlow/协程看这里）
    └── ChatScreen.kt        # 全部界面（学 Compose 看这里）
```

## 核心原理：流式输出（SSE）是怎么实现的

DeepSeek 开了 `stream: true` 后，不会一次性返回完整回复，而是持续推送一行行文本：

```
data: {"choices":[{"delta":{"content":"你"}}]}
data: {"choices":[{"delta":{"content":"好"}}]}
data: [DONE]
```

`ChatRepository.kt` 做了三件事：

1. **逐行读**：`source.readUtf8Line()` 读一行处理一行（`@Streaming` 注解保证 OkHttp 不会先把整个响应攒完再给你）
2. **解析**：去掉 `data:` 前缀，用 Gson 取出 `delta.content` 这一小段字
3. **发射**：`emit(piece)` 把每个字片段抛给 ViewModel，ViewModel 往同一个气泡里追加——界面就"打起字来"了

## 与路线图验收标准对照

| 验收标准 | 对应实现 | 怎么自测 |
|---|---|---|
| 能跟大模型真实对话 | Retrofit 接 DeepSeek API | 问"用一句话介绍你自己" |
| 网络出错不崩溃、有提示 | `friendlyError()` + ErrorBanner | 开飞行模式发消息，应出现红色横幅且 App 不闪退 |
| 仓库公开、README 可懂 | 本文件 | 找个同学照着跑一遍 |

## 留给自己的改造练习（从易到难）

1. 只有滚动条在底部时才自动滚动（现在会强制拉到底部）
2. 支持 `deepseek-reasoner` 模型：把"思考过程"（`reasoning_content`）用灰色小字显示
3. 流式输出中途加"停止"按钮（提示：取消协程）
4. 用 DataStore 把对话存到本地，重开 App 不丢
5. 长按消息：复制 / 重新生成
6. 崩溃自捕获：用 `Thread.setDefaultUncaughtExceptionHandler` 把崩溃堆栈写进本地文件，下次启动时提供"分享日志"按钮——这就是"App 部署到手机后，问题怎么带回电脑喂 AI"的标准答案

## License

MIT
