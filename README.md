# DeepChat —— 一个 App 里装下云端和本地大模型的 Android 聊天应用

> 个人技术路线「端侧 AI Agent」阶段一 + 阶段二交付物。
> 云端：多家 API 流式聊天；本地：llama.cpp 驱动的**飞行模式可用的离线对话**。

| 聊天（离线模型在回复） | 多会话侧栏 |
|---|---|
| ![chat](docs/screenshot_chat.png) | ![sessions](docs/screenshot_sessions.png) |

## 功能

**云端聊天**
- **多供应商**：DeepSeek / 智谱 GLM / 小米 MiMo / 任意 OpenAI 兼容平台（自定义）/ 电脑上的 Ollama，设置里一键切换
- **流式输出（SSE）**：回复像打字机一样逐字出现，可中途停止（协程取消）
- **全链路异常处理**：断网 / 超时 / 401 / 402 / 429 都有中文提示，App 不崩溃
- **崩溃自捕获**：未捕获异常写入本地文件，下次启动弹出可复制/分享的崩溃报告——"手机上的问题怎么带回电脑喂 AI"的标准答案

**本地离线（阶段二核心）**
- **手机内嵌推理**：llama.cpp（NDK 编译）+ Qwen2.5-1.5B Q4 量化模型，**开飞行模式正常对话**
- **引擎可插拔**：云端 SSE 和本地推理实现同一个 `ChatEngine` 接口，切换供应商只是换一个实现对象

**通用体验**
- **多会话**：侧栏新建/切换/删除会话，DataStore 持久化，重启不丢
- **Markdown 渲染**：自实现渲染器（无第三方依赖），代码块/标题/列表/粗体
- 深色模式自动适配

### 阶段三收尾：无障碍手机控制链路

AI 有了"眼睛和手指"：`read_screen` 读当前屏幕元素，`tap_ui` 按文字点按界面，`go_back` / `go_home` 执行返回和回桌面，另有 `get_current_time` 让模型知道"现在"是几点。

- 首次使用需手动开启：系统设置 → 无障碍 → 已安装的应用 → DeepChat 屏幕助手。
- 安全设计：模型只能点"屏幕上真实显示的文字"，不接受任意坐标；点按/返回属于变更操作，「变更前确认」档会先弹窗征求批准，`read_screen` / `read_file` / `get_current_time` 等只读工具直接放行。
- 屏幕摘要与目标查找是纯 Kotlin（`ScreenModel.kt`），有 JVM 单元测试；服务层只做节点转换与手势派发。

## 技术栈

| 层 | 选型 | 负责什么 |
|---|---|---|
| 界面层 | Jetpack Compose + Material 3 | 聊天气泡、会话抽屉、输入栏、错误横幅 |
| 状态层 | ViewModel + StateFlow | 单向数据流；协程管理流式任务与取消 |
| 云端数据层 | Retrofit + OkHttp + Gson | OpenAI 兼容 `chat/completions`，SSE 逐行解析 |
| 本地推理层 | **llama.cpp + JNI/NDK** | GGUF 模型加载、逐 token 生成、可中断回调 |
| 持久化 | DataStore + Gson | 多会话与供应商配置落盘 |

## 快速运行

### 路线 A：云端模式（5 分钟）

1. 安装 [Android Studio](https://developer.android.com/studio)，打开本项目，等 Gradle 同步（已配腾讯/阿里云镜像，国内可直连）
2. 获取任一家的 API Key（[DeepSeek](https://platform.deepseek.com) / [智谱](https://open.bigmodel.cn) 等）
3. 二选一：
   - 在 `local.properties` 加一行 `DEEPSEEK_API_KEY=sk-你的Key`（编译时预填）
   - 或者什么都不做，装上 App 后点右上角 ⚙ 直接把 Key 粘贴进设置
4. Run ▶ ——Key 只存本机（SharedPreferences / local.properties 均不入 Git）

### 路线 B：离线模式（进阶）

1. **补齐 llama.cpp 源码**（约 67MB，被 .gitignore 排除，不补编不过）：
   ```bash
   cd app/src/main/cpp
   git clone --depth 1 --branch b4500 \
       https://gitcode.com/gh_mirrors/ll/llama.cpp.git llama.cpp
   # GitHub 直连顺畅的地区可换 https://github.com/ggml-org/llama.cpp
   ```
2. **下载量化模型**（[ModelScope · Qwen2.5-1.5B-Instruct-GGUF](https://modelscope.cn/models/Qwen/Qwen2.5-1.5B-Instruct-GGUF)，选 `q4_k_m`，约 1.1GB）
3. **推进模拟器/手机**（App 外部私有目录，免 root）：
   ```bash
   adb push qwen2.5-1.5b-instruct-q4_k_m.gguf \
       /sdcard/Android/data/com.example.deepchat/files/
   ```
4. Run ▶，设置里选「**本地模型（手机内嵌·离线）**」，发消息即离线推理（首次加载 2~3 秒）
5. 验收：开飞行模式，照样聊

> 真机（ARM）需在 `app/build.gradle.kts` 的 `abiFilters` 里加 `"arm64-v8a"`。
> 模拟器是 x86_64，默认只编了 x86_64。

## 项目结构（同时是学习地图）

```
app/src/main/
├── java/com/example/deepchat/
│   ├── MainActivity.kt       # 入口
│   ├── DeepChatApp.kt        # 崩溃自捕获（学 UncaughtExceptionHandler 看这里）
│   ├── data/                 # ── 数据层 ──
│   │   ├── ChatEngine.kt     # 统一引擎接口：云端/本地可插拔的抽象核心
│   │   ├── ChatRepository.kt # 云端实现：SSE 流式解析（本项目最核心的 50 行）
│   │   ├── LlamaEngine.kt    # 本地实现：ChatML 拼接 + UTF-8 增量解码
│   │   ├── LlamaBridge.kt    # JNI 声明：Kotlin ↔ C++ 的边界
│   │   ├── Providers.kt      # 供应商预设档案
│   │   ├── SessionsStore.kt  # 多会话持久化（含旧版单会话自动迁移）
│   │   ├── SettingsStore.kt  # 供应商配置持久化（含新预设补位迁移）
│   │   ├── Models.kt         # 消息/会话模型 + API 的 JSON 结构
│   │   └── DeepSeekApi.kt    # Retrofit 接口声明
│   └── ui/                   # ── 界面层 + 状态层 ──
│       ├── ChatViewModel.kt  # 多会话状态机、错误翻译（学 ViewModel 看这里）
│       ├── ChatScreen.kt     # 全部界面：抽屉/气泡/设置/崩溃对话框
│       └── MarkdownText.kt   # 自实现 Markdown 渲染（流式安全：未闭合代码块）
└── cpp/                      # ── 本地推理原生层 ──
    ├── CMakeLists.txt        # 关掉测试/示例只编内核；x86_64 开 AVX2
    ├── llama-jni.cpp         # JNI 桥：加载/逐 token 回调/可中断生成
    └── llama.cpp/            # vendored 第三方源码（不入 Git，见 cpp/README.md）
```

## 核心原理一：流式输出（SSE）

服务端开了 `stream: true` 后不返回完整回复，而是持续推送一行行文本：

```
data: {"choices":[{"delta":{"content":"你"}}]}
data: {"choices":[{"delta":{"content":"好"}}]}
data: [DONE]
```

`ChatRepository.kt` 三步：**逐行读**（`readUtf8Line()` + `@Streaming` 防缓冲）→ **解析**（去 `data:` 前缀，Gson 取 `delta.content`）→ **发射**（`emit()` 给 ViewModel 往同一气泡追加）。

## 核心原理二：手机里的离线推理

```
Kotlin (ChatViewModel)
  └─ ChatEngine 接口 ──┬─ ChatRepository（云端：Retrofit + SSE）
                      └─ LlamaEngine（本地：↓ JNI 边界）
                           └─ llama-jni.cpp（C++）
                               └─ llama.cpp C API（加载 GGUF / 逐 token 采样）
```

- 模型懒加载：首次发消息才载入内存（2~3 秒），同款模型复用不重复加载
- 生成循环每吐一个 token 回调一次 Kotlin，汉字被切成两半时缓存残缺字节等下一片拼齐
- 停止按钮 = 协程取消 → 回调返回 false → native 循环立即退出

## 实测性能（MuMu x86_64 模拟器 · 4 线程 · Q4_K_M）

| 指标 | 数值 |
|---|---|
| 首字延迟（模型驻留后） | 18 ~ 21 ms |
| 冷启动（含模型加载） | 2.1 ~ 3.0 s |
| 生成速度 | 2.8 ~ 4.9 tok/s（真机 ARM NEON 预计 10~20，待测） |
| 内存（PSS） | 1.1 GB |

## 留给自己的改造练习（从易到难）

1. 只有滚动条在底部时才自动滚动（现在会强制拉到底部）
2. 支持 `deepseek-reasoner`：把"思考过程"（`reasoning_content`）用灰色小字显示
3. ~~流式输出中途加"停止"按钮~~ ✅ 已完成（协程取消 + native 回调中断）
4. ~~用 DataStore 把对话存到本地，重开 App 不丢~~ ✅ 已完成（升级为多会话）
5. 长按消息：复制 / 重新生成
6. ~~崩溃自捕获 + 分享日志~~ ✅ 已完成（`DeepChatApp.kt` + 启动时崩溃对话框）
7. 会话重命名 + 导出为 Markdown 文件
8. 离线模式首次启动自动下载模型（断点续传），替代手动 adb push
9. 端云协同：简单问题走本地、复杂问题自动升级云端（阶段四主线）

## License

MIT
