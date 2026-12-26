# 梅间本机中文推理服务

克隆项目后，如需启用 Qwen，请按下方来源准备 `Qwen3-4B-Q4_K_M.gguf`，并编译支持 Apple Silicon 的 `llama-server`，将两者放在本目录。权重和服务程序按本机依赖管理。

在本目录执行 `shasum -a 256 -c SHA256SUMS` 校验文件。应用启动器负责启动服务。单独调试时执行 `./serve.command`，服务只监听本机 127.0.0.1:8766，空闲四分钟后释放模型，收到请求时重新加载。

## 来源与授权

- [Qwen/Qwen3-4B-GGUF](https://modelscope.cn/models/Qwen/Qwen3-4B-GGUF) 的 Q4_K_M 量化权重，Apache-2.0，见 QWEN-LICENSE。已用作者在 [Hugging Face 发布的 SHA-256](https://huggingface.co/Qwen/Qwen3-4B-GGUF/blob/main/Qwen3-4B-Q4_K_M.gguf) 和魔搭文件清单双重核对。
- [llama.cpp v1.2.0](https://github.com/ggml-org/llama.cpp/releases/tag/v1.2.0)，MIT，见 LLAMA-LICENSE 及 third-party-licenses。Apple Silicon 原生编译，使用系统 Metal 和 Accelerate，关闭内置网络界面与在线下载。
- 源码固定为 [7b923e60af99239b876f33c192b736623ab573cf](https://github.com/ggml-org/llama.cpp/commit/7b923e60af99239b876f33c192b736623ab573cf)。[下载的源码归档](https://codeload.github.com/ggml-org/llama.cpp/tar.gz/7b923e60af99239b876f33c192b736623ab573cf) SHA-256 为 `f9de435f3b356d0be32198a3db551c100dcf2f6a4c85afb9c0f69a986a422fc0`。解压前按 GitHub 已验证提交中的树 `a9bae5759585c4ddb18a0978dbae7bb74018ecb4` 核对全部 5233 个文件的 Git 对象 ID。
- 构建工具 [CMake 4.5.1](https://pypi.org/project/cmake/4.5.1/#files) 来自清华 PyPI 镜像，macOS universal2 wheel SHA-256 为 `0186dbbe478778bf84be5285ae3ed7efdf16cd7956aa10b150b52d3d3846c853`，已与 PyPI 核对。

## 本机编译参数

源码目录为 llama-src，使用 CMake 4.5.1 和 AppleClang 21.0.0。编译完成后只保留服务程序、授权、模型和本地运行文件。

```sh
cmake -S llama-src -B build -DCMAKE_BUILD_TYPE=Release -DLLAMA_BUILD_IS_DEV=OFF -DLLAMA_BUILD_COMMIT=7b923e60 -DLLAMA_BUILD_TESTS=OFF -DLLAMA_BUILD_TOOLS=ON -DLLAMA_BUILD_EXAMPLES=OFF -DLLAMA_BUILD_APP=OFF -DLLAMA_BUILD_UI=OFF -DLLAMA_BUILD_SERVER=ON -DLLAMA_OPENSSL=OFF -DGGML_NATIVE=ON -DGGML_METAL=ON -DGGML_METAL_EMBED_LIBRARY=ON -DGGML_OPENMP=OFF -DGGML_CCACHE=OFF -DBUILD_SHARED_LIBS=OFF
cmake --build build --target llama-server --parallel 4
```

## 应用接口

[服务 API](https://github.com/ggml-org/llama.cpp/blob/v1.2.0/tools/server/README.md) 遵循 OpenAI 风格。用 GET /health 检查就绪，首次加载时可返回 503。GET /v1/models 返回 meijian-qwen。POST /v1/chat/completions 示例请求如下。

```json
{"model":"meijian-qwen","messages":[{"role":"system","content":"用一句自然的中文回复。"},{"role":"user","content":"我今天想写一段给春天的话。"}],"temperature":0.65,"top_p":0.8,"top_k":20,"min_p":0,"max_tokens":300,"stream":false}
```

读取 choices[0].message.content，检查 finish_reason 为 stop。服务端已关闭深度思考模式，整个推理流程只使用本地文件。
