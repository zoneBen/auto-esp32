# AmapBridge — 高德导航广播 → ESP32 桥接 App 设计文档

> 状态：**设计阶段，待确认，未开始编码**
> 更新日期：2026-12-26

## 1. 项目是什么

一个 Android App（暂定名 **AmapBridge**，包名暂定 `com.mrcong.amapbridge`），监听高德地图车机版（`com.autonavi.amapauto`，本机版本 9.5.0.600013）导航时发出的标准广播 `AUTONAVI_STANDARD_BROADCAST_SEND`，把广播内容解析并聚合成一份**导航状态快照**，通过 **WiFi UDP / BLE / 经典蓝牙 SPP / MQTT** 发送出去，由 ESP32 做转向灯、屏幕显示等定制化联动；MQTT 同时也为后期网页/看板订阅查看预留标准数据出口。

ESP32 硬件到位之前，App 自带**原始广播日志页**与**测试帧**，可以先在真机上完整看到高德广播内容，并用 UDP/BLE/SPP 接收端或 MQTT 客户端验证。

## 2. 已确认的设计决策

| 项 | 决定 |
|---|---|
| 首期传输链路 | **UDP + BLE + 经典蓝牙 SPP + MQTT 四种都做**，统一传输层抽象，设置页四选一 |
| 数据形态 | **聚合快照 JSON**：变化即推 + 定时心跳；原始广播只记录日志（不默认转发） |
| MQTT 定位 | App 作 Publisher 发布到 MQTT Broker；ESP32 或后期网页/看板作为 Subscriber 订阅同一份 JSON（Retain + LWT 在线状态） |
| 技术栈 | **Kotlin + Jetpack Compose + Material3**，协程 + `StateFlow` |
| 蓝牙策略 | 两种都支持：BLE（手机作 GATT Client 连 ESP32）+ 经典蓝牙 SPP（RFCOMM 串口流） |
| 无 ESP32 时的调试 | 完整原始广播日志（内存 + 文件）+ 发送测试帧 + “最近发送的 Payload”预览 |

## 3. 默认值（2026-12-26 已确认）

以下默认值已与用户确认，开发按此实现：

| 项 | 默认值 |
|---|---|
| App 名称 / 包名 | `AmapBridge` / `com.mrcong.amapbridge` |
| 语言 | 界面与文档中文 |
| minSdk / targetSdk / compileSdk | 26（Android 8.0）/ 36 / 36 |
| UDP 目标端口 | `4210`（IP 在 App 内填写，支持单播与受限广播 `255.255.255.255` 开关） |
| BLE 服务 | 复用 Nordic UART Service UUID（`6E400001-B5A3-F393-E0A9-E50E24DCCA9E`，写特征 `6E400002-...`），ESP32 生态兼容最好 |
| 快照推送节流 | 变化聚合 150 ms；心跳 1 s；ESP32 端超过 3 s 无包视为信号丢失 |
| 快照大小上限 | ≤ 1200 字节（UDP 单包安全，无需分片） |
| MQTT Broker | 默认 `mqtt.mrcong.cn:1883`（设置页可改）；TLS 可选（端口 `8883`，默认关）；用户名/密码默认空、可填 |
| MQTT Topic | `<prefix>/snapshot`、`<prefix>/test`、`<prefix>/status`；`prefix` 默认 `amapbridge/<deviceId>`，`deviceId` 默认 = Android ID 前 8 位小写十六进制（可在设置覆盖） |
| 发布经纬度 | 默认开（设置页可关） |
| MQTT 选项 | `snapshot` 默认 QoS 0 + Retain 开；`test` QoS 1；`status` Retain + LWT（断开自动标 offline）；keepalive 30 s，cleanSession true |
| MQTT 客户端库 | Eclipse Paho Java 客户端 `org.eclipse.paho.client.mqttv3`（纯 Java、在 App 自己的前台服务里运行，不用已废弃的 Paho Android Service） |
| 日志文件 | 默认开启，JSONL，位于 `Android/data/com.mrcong.amapbridge/files/logs/`，可在设置中关闭 |
| 原始广播透传 | 不做（仅记录日志）；后续如有需要再加开关 |

## 4. 文档索引

| 文档 | 内容 |
|---|---|
| [01-需求与范围.md](01-需求与范围.md) | 背景、目标/非目标、用户场景、首期范围、验收标准 |
| [02-架构设计.md](02-架构设计.md) | 总体架构、组件职责、数据流、状态模型、生命周期、权限、可靠性、UI、日志、测试策略 |
| [03-高德广播协议.md](03-高德广播协议.md) | `AUTONAVI_STANDARD_BROADCAST_SEND` 的 KEY_TYPE、字段表、请求广播、adb 回放、真机核对清单 |
| [04-ESP32通信协议.md](04-ESP32通信协议.md) | 快照 JSON 规范、字段来源映射、UDP / SPP / BLE / MQTT 四种承载、主题与分帧、心跳与超时、版本演进 |
| [05-工程目录结构.md](05-工程目录结构.md) | 仓库目录树、包职责、依赖、构建配置 |
| [06-开发计划与测试.md](06-开发计划与测试.md) | 里程碑 M1–M5、测试矩阵、风险与对策 |
| [07-ESP32固件与资源分析.md](07-ESP32固件与资源分析.md) | 真机 ESP32-S3（COM36）实测、小智固件叠加导航的资源分析与分支实现、保留 NVS 的烧录方法、实机验证记录 |

## 5. 参考资料（已核对的真实来源）

- 高德车机版广播协议与字段整理（GitHub wiki）：<https://github.com/zuo-qirun/amap-auto-patch/wiki/广播协议与字段>
- Amap-for-ESP32（Android 转发器 + ESP32 接收端参考实现）：<https://github.com/zuo-qirun/Amap-for-ESP32>
- Navi-Link `AmapNaviReceiver.java`（真实在用的广播接收与字段使用）：<https://github.com/shuhao1022/Navi-Link/blob/main/app/src/main/java/com/navi/link/receiver/AmapNaviReceiver.java>
- BYDMate `HudAmapBroadcaster.kt`（`NEW_ICON` 图标编码参考表）：<https://github.com/AndyShaman/BYDMate/blob/main/app/src/main/kotlin/com/bydmate/app/hud/HudAmapBroadcaster.kt>
- 用户提供的 CSDN 文章：<https://blog.csdn.net/weixin_39729840/article/details/114408346>（当前环境无法直接抓取，字段表以 GitHub 上的真实实现为准，M1 真机日志再做最终核对）

> 说明：高德没有公开发布这份广播协议的官方文档，字段会随版本略有差异。所以 M1 的第一件事就是**真机抓日志**，把本机高德车机版 9.5.0.600013 实际发出的字段核对并冻结进映射表。
