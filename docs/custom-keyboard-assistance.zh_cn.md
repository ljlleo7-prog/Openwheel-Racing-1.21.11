# 自定义键盘辅助

[English](custom-keyboard-assistance.md)

运行 `./gradlew keyboardAssistWorkspace`，可在 `build/distributions/`
生成开发工作区 ZIP。参见[工作区说明](../tools/keyboard-assist/README.zh_cn.md)。

## 单人测试与赛事审批

开启控制器监听 `127.0.0.1:28967`，在游戏中使用 `/owrinput custom on`
并重新进入。单人世界的拥有者无需密钥。局域网访客及专用服务器上的车手必须通过赛事审批。

1. 车队提交完整 ZIP，根目录须有 `openwheelracing-assist.wasm`，并附源代码、设置、
   依赖及可复现的编译步骤。审核后保留同一文件。
2. 在 Minecraft 执行 `/owr gp status "<周末名称>"`，取得周末 UUID。赛事监控的
   **锦标赛 → 编辑成绩 → 键盘辅助审批**中，董事会主管选择已排期的赛事，填写
   Minecraft 周末和车手 UUID，然后选取已审核的 ZIP。浏览器在本地计算 SHA-256。
   请私下发送签发的密钥。
3. 车手将 ZIP 放入 `config/openwheelracing-assist-package.zip`，将密钥写入
   `config/openwheelracing-assist.key`，然后重新连接。Minecraft 从审核包内加载并执行
   控制器。车手必须已报名开放的
   Minecraft 周末，并在对应维度进入。

网站只保存随机 256 位密钥的哈希。密钥七天后过期，可再次签发或撤销。
服务器经现有认证桥接在登录时验证，并约每 30 秒复查活跃授权。无法确认时拒绝自定义辅助。
部署时更新模组，运行 `node private/race-monitor/build.mjs` 构建并部署网站，保留桥接配置。

客户端对同一份 ZIP 快照计算哈希并加载控制器，连接期间只执行内存中已加载的模块。
修改 ZIP 后须重新申请密钥。赛事技术检查依赖车手使用官方模组。

## 本地开发 TCP 协议 v1

Minecraft 为每个采样连接一次，发送下面这一行 ASCII 并关闭写入端。

```text
OWR1 <会话 UUID> <帧号> <左前> <右前> <左后> <右后> <车身侧滑角> <按键掩码>
```

车轮角速度单位为 rad/s，侧滑角单位为弧度，均带符号。油门、刹车、左转、右转分别
为 1、2、4、8。回复一位十六进制字符并换行。会话 UUID 变化时重置控制器状态。
帧号递增，允许跳号。若下一帧未及时收到有效回复或按键变化，使用原始键盘输入。

自定义模式保留数字控制边界，禁用内置油门、刹车、转向曲线以及 ABS 和牵引力控制等
驾驶辅助。车辆物理及赛事限制继续生效。工作区的 C 示例通过数字脉冲实现曲线与拖刹，
工程师可在 `controller_setup.h` 中设置曲线点和拖刹参数。
