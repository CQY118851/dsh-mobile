# Local vision tool (MiniCPM-V 4.7 1B + llama.cpp mtmd)

This directory contains the source of the `vision` MCP server used by DSH Mobile.
It runs entirely on the phone (no network/API), using:

- Runtime: Termux `llama-cpp` 1.2.0 (aarch64, built 2026-12-16), renamed and bundled
  into `lib/arm64-v8a` as `libllama_mtmd_cli.so` and its libraries.
- Model: OpenBMB `MiniCPM-V 4.7 1B` (about 1B parameters), Q4_K_M, plus the F16
  multimodal projector.

Model files are **not** in the APK (about 1.78 GB). They live in the App's
`files/models/` directory:

| File | Bytes | Source |
| --- | ---: | --- |
| `MiniCPM-V-4_7-1B-Q4_K_M.gguf` | 672003680 | [ModelScope `OpenBMB/MiniCPM-V-4.7-1B-gguf`](https://www.modelscope.cn/models/OpenBMB/MiniCPM-V-4.7-1B-gguf) |
| `mmproj-model-f16.gguf` | 1110117984 | same repository |

To populate the model on another device:

```sh
mkdir -p /data/data/dev.dsh.mobile/files/models
cd /data/data/dev.dsh.mobile/files/models
B=https://www.modelscope.cn/models/OpenBMB/MiniCPM-V-4.7-1B-gguf/resolve/master
curl -L -O "$B/MiniCPM-V-4_7-1B-Q4_K_M.gguf"
curl -L -O "$B/mmproj-model-f16.gguf"
```

The runtime files in the APK's `lib/arm64-v8a` are:

`libllama_mtmd_cli.so` (the `llama-mtmd-cli` executable),
`libllama.so`, `libllama-common.so`, `libmtmd.so`, `libggml.so`,
`libggml-base.so`, and the `libggml-cpu-android_*.so` CPU backends.
Existing APK libraries provide `libc++_shared.so`, `libssl.so.4` and
`libcrypto.so.4`.

The MCP server exposes `vision_status` and `analyze_image`; the profile row
`mcp-vision` launches it over stdio. The server itself loads no model: each
`analyze_image` call starts a short-lived `llama-mtmd-cli` process and releases
it on exit, so the 1B model is not kept resident in memory. CPU inference is
relatively slow (tens of seconds to minutes); it is intended as an on-demand
tool rather than a continuous pipeline. Image paths may be absolute or relative
to `files/home`.
