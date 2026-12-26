# 真机广播样本

## m1-2026-12-26-amapauto-9.5.0.600013.jsonl

- 来源：2026-12-26 真机（PLQ110，Android 16）高德车机版 `com.autonavi.amapauto` 9.5.0.600013 导航中，M1 版本 AmapBridge 抓取的原始广播日志（`bridge-YYYY-MM-DD.jsonl` 格式）。
- 内容：每个出现的 `(KEY_TYPE[, trafficLightStatus])` 取一条，共 6 条（含 1 条 note）。
- 已脱敏：坐标、POI 名称/地址/编码、cameraID 等替换为 `***`；道路名替换为 `示例道路`；TMC 载荷隐藏。
- 字段名、类型（`t`）与结构保持原样，用于对照 `03-高德广播协议.md` §13 与单测。
- 未脱敏原始日志不提交（`.tools/` 已 gitignore）。
