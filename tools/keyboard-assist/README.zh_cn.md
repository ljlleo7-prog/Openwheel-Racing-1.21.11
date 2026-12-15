# Openwheel 键盘辅助开发工作区

[English](README.md)

配套模组适用于 Minecraft 1.21.11、NeoForge 21.11.44 或更高版本，以及 Java 21。
工作区还需要 Python 3 和支持 Wasm 的 Clang 及 `wasm-ld`，后二者由 WASI SDK 提供。
使用 `--clang` 指定 Clang，或将 `WASI_SDK_PATH` 设为 SDK 目录。
Windows 用户也可用 `py -3` 启动 Python。

在 `controller.c` 中编辑逻辑，在 `controller_setup.h` 中调整油门、刹车、转向和拖刹设置。

## 编译与单人测试

1. 将 `mod/` 中的 JAR 安装到 NeoForge 实例的 `mods/` 目录，只保留一份 Openwheel Racing。
2. 关闭 Minecraft，在解压的工作区中运行以下命令。

   ```sh
   python3 workspace.py build --clang "/path/to/wasi-sdk/bin/clang"
   python3 workspace.py install --instance "/path/to/game-directory"
   python3 workspace.py serve
   ```

   最后一条命令启动监听 `127.0.0.1:28967` 的适配器，驾驶时请保持其运行。
3. 打开单人世界，确认出现**技术检查通过**提示。使用 `/owrinput status` 检查自定义辅助
   是否启用。单人世界的拥有者无需赛事密钥即可测试。

修改后请重新编译并重启适配器。使用 `/owrinput custom off` 后重新进入世界，
即可恢复原有控制。

## 提交与参赛

运行 `python3 workspace.py package`，提交 `build/` 中生成的 ZIP。根目录须保留
`openwheelracing-assist.wasm`。将赛事负责人提供的
密钥存为文本文件。在 `build/` 中保留已审核的 ZIP，然后运行
`python3 workspace.py install --instance "/path/to/game-directory" --key-file "/path/to/approval.key"`。
请勿将密钥纳入提交包或版本库。参赛时 Minecraft 从审核包执行控制器。ZIP 修改后须重新申请密钥。

本地开发时可使用其他语言实现控制器。监听 `127.0.0.1:28967`，每次连接读取一行再回复。

```text
OWR1 <会话 UUID> <帧号> <左前> <右前> <左后> <右后> <车身侧滑角> <按键掩码>
```

车轮角速度为 rad/s，侧滑角为弧度，均带符号。油门、刹车、左转和右转分别对应
1、2、4 和 8。回复一位十六进制字符并换行。会话 UUID 变化时重置状态。
回复缺失或超时时，游戏使用原始键盘输入。
