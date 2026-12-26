# ESP32-S3 导航固件（quandong-s3-dev-4g / 小智叠加导航分支）

本目录归档给 **AmapBridge** 配套的 ESP32-S3 固件二进制。源码不在本仓库，维护于：

- 仓库：`zoneBen/xiaozhi-esp32`（本机 `D:\works\esp32\xiaozhi-esp32`）
- 分支：`feat/navigation`（基于 `cat`）
- 提交：`36e86a6`（导航 MQTT + 导航覆盖页）+ `db25401`（导航页串口验证日志，同一份源码即本目录产物）
- 板卡：`quandong-s3-dev-4g`（ESP32-S3N16R8，ILI9341 320×240 横屏，FT6336 触摸，ES8311 音频，ML307R 4G）
- 构建：`cmd //c "call .\idf_env.bat && python scripts\build.py quandong-s3-dev-4g"`（ESP-IDF 6.1）

功能：小智固件 + 独立 MQTT 客户端（`mqtt.mrcong.cn:1883`，clientId `amapbridge-esp32-<MAC后6位>`）订阅
`amapbridge/+/snapshot`、`amapbridge/+/status`、`amapbridge/+/test`，在 320×240 屏上叠加全屏导航页
（转向箭头、距离、路名、车速/限速、红绿灯倒计时、车道、剩余行程、信号丢失横幅），
自动显示/隐藏，右上角 ✕ 关闭本次会话，并有 MCP 工具 `self.navigation.show/hide`。

## 文件与烧录地址（对应 `build/flash_args`）

| 文件 | 烧录偏移 | 说明 |
|---|---|---|
| `bootloader.bin` | `0x0` | 二级 bootloader |
| `partition-table.bin` | `0x8000` | 分区表（16MB，ota_0/ota_1 各 4032 KiB，assets 8 MiB） |
| `ota_data_initial.bin` | `0xd000` | OTA 引导数据（强制从 ota_0 启动） |
| `xiaozhi.bin` | `0x20000` | App 固件（3,271,616 B，余量约 837 KiB） |
| `generated_assets.bin` | `0x800000` | 资源包（字体/表情等） |
| `merged-binary.bin` | `0x0` | 0x0 起的整片连续镜像（仅首次/恢复出厂；**会覆盖 NVS 清掉 Wi-Fi 配置**） |

### 推荐：保留 NVS 的分段烧录（不动 0x9000–0xd000）

```bash
python -m esptool --chip esp32s3 --port COM36 --baud 921600 \
  --before default_reset --after hard_reset write_flash \
  0x0 bootloader.bin \
  0x8000 partition-table.bin \
  0xd000 ota_data_initial.bin \
  0x20000 xiaozhi.bin \
  0x800000 generated_assets.bin
```

### 整片烧录（会清 NVS，烧完需重新配网）

```bash
python -m esptool --chip esp32s3 --port COM36 --baud 921600 \
  --before default_reset --after hard_reset write_flash 0x0 merged-binary.bin
```

## 配网与使用

- 首次或 NVS 被清后，板子开热点 `Xiaozhi-<后缀>`，浏览器访问 `http://192.168.4.1` 填入 Wi-Fi。
- 配网后板子自动联网，导航 MQTT 连接到 `mqtt.mrcong.cn:1883`；
  手机端 AmapBridge 选 **MQTT** 传输并开始桥接，ESP32 屏幕即出现导航页（导航中）或保持在原猫脸界面（空闲）。
- 串口日志 115200（USB-Serial/JTAG，COM36）可见：`NavMqtt: 已订阅 ...`、`NavMqtt: 导航快照 ...`、`导航页显示/导航页刷新 ...`。

## 校验（SHA-256）

```
5a6c5fb4861f39c7b65ef2875bf10d750ef1419600a3849b7b43bf72de8d157f  bootloader.bin
3dbb0ebc1fce525b4281c7573612b85481a38941841b5dd8d9e7a2c2d99d7ee3  generated_assets.bin
919f3f0c12906567c30ee709adeedfb18811b1632528a663893202b3ebd5a747  merged-binary.bin
7d2c7ac4888bfd75cd5f56e8d61f69595121183afc81556c876732fd3782c62f  ota_data_initial.bin
4811619cacae08ef2e0e71b7220c6033a346ca5da7ca179082408c963ef530b5  partition-table.bin
e59cbfefa81b07f73e21a49df85c1fdf2fcdca99379a3ee168970eb1b44e6e16  xiaozhi.bin
```

## 已知限制

- 4G（ML307R）模式下第二个 MQTT 会话未实机验证；Wi-Fi 路径已验证可连接、订阅并收到手机快照。
- 任意生僻路名可能缺字（复用 `font_noto_sans_common_20_4` 字符集，未新增字体）。
- 导航页实际像素对齐/触摸 ✕ 待配网恢复后目视确认。
