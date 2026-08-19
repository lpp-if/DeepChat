# cpp 目录说明

`llama.cpp/` 是 vendored 的第三方源码（b4500，约 67MB），**不入 Git**。
新环境拉代码后先补齐它，再编译：

```bash
# 国内走 gitcode 镜像（GitHub 直连大概率超时）
cd app/src/main/cpp
git -c http.proxy= -c https.proxy= clone --depth 1 --branch b4500 \
    https://gitcode.com/gh_mirrors/ll/llama.cpp.git llama.cpp
```

- `CMakeLists.txt`：入口。关掉了 llama.cpp 的测试/示例/服务器，只编推理内核
- `llama-jni.cpp`：JNI 桥，对应 Kotlin 侧 `data/LlamaBridge.kt`
- 模型文件（.gguf）也绝不入库，用 adb push 放进 App 外部目录（见 LlamaEngine.kt）
