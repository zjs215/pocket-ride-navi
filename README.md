# pocket-ride-navi（口袋骑行）

面向 **小米手环 10 Pro** 的高德地图骑行导航同步应用：**Android 伴侣端 + 小米手环 Vela JS 快应用（`.rpk`）**。

保留手机高德地图原生算路、路况与语音播报体验，无需高德开放平台 API Key；通过 Android `NotificationListenerService` 捕获高德实时导航通知，经小米官方 `interconnect` 蓝牙通道推送至手环，在 1.74 英寸 `336×480`（2000 nit）AMOLED 屏幕上提供纯黑高对比度大字骑行 HUD 与关键路口分级震动提醒。

## 架构概览

```mermaid
flowchart LR
    A["高德地图 (com.autonavi.minimap)"] -->|"通知栏更新"| B["口袋骑行 Android 伴侣 App"]
    B -->|"解析 + 去重节流 + JSON"| C["Xiaomi Wearable SDK (xms-wearable-lib)"]
    C -->|"小米运动健康蓝牙互联"| D["小米手环 10 Pro Vela .rpk"]
    D -->|"ping 重同步"| C
```

## 目录结构

```text
pocket-ride-navi/
├── README.md                       # 项目说明与构建指南
├── AGENT_SYNC_GUIDE.md             # 供自动化 Agent / 开发者执行 GitHub 同步的操作手册
├── LICENSE                         # MIT 开源协议
├── .gitignore                      # 严格排除 .jks/.pem/build 产物
├── .github/workflows/
│   └── android-ci.yml              # GitHub Actions 单元测试流水线
├── docs/
│   └── protocol.md                 # 双端 UTF-8 JSON 通信协议规范（v1.0）
├── scripts/
│   └── extract_cert.sh             # 一键从 Android .jks 导出 Vela 所需证书
├── android-companion/              # Android Kotlin 伴侣端（包名 com.pocket.ridenavi）
│   └── app/src/main/java/com/pocket/ridenavi/
│       ├── model/                  # NavPayload / BandConfig 数据模型
│       ├── parser/                 # AmapNotificationParser 多场景正则解析器
│       ├── service/                # 通知监听服务 + 前台保活服务
│       ├── wearable/               # 反射自适应 XiaomiWearableTransport + WearableBridge
│       └── ui/                     # Material 3 控制台（状态/实时日志/5步骑行模拟器）
└── vela-band-app/                  # 小米手环 10 Pro Vela JS 快应用（336x480）
    └── src/
        ├── manifest.json           # 包名 com.pocket.ridenavi
        ├── common/arrows/          # 10 张 2x 超采样抗锯齿 AMOLED 转向箭头 PNG
        └── pages/
            ├── index/index.ux      # 骑行大字 HUD（变色距离、分级震动、自动降亮、断连重同步）
            └── settings/index.ux   # 设置与连接诊断页（@system.storage 持久化）
```

## 核心功能

- **零改代码自适应 SDK**：`XiaomiWearableTransport` 通过反射动态绑定 `com.xiaomi.xms.wearable.Wearable`。未放入小米官方 AAR 时可直接编译并用内置 5 步模拟器调试；将 `xms-wearable-lib_1.4_release.aar` 放入 `android-companion/app/libs/` 重新编译即自动启用真机蓝牙通信。
- **高德多格式通知解析**：同时兼容标准 `Notification.extras` 与自定义 `RemoteViews`，覆盖直行、左右转、稍向左/右、掉头、环岛、偏航重算、到达目的地，并自动过滤优惠券/打车广告等非导航推送。
- **App 内实时原始日志面板**：无需连接电脑开 `adb logcat`，在手机 App 内直接查看并复制高德通知抓取原文。
- **手环端专业骑行 HUD**：
  - 距离阶梯变色：`>100m` 亮绿、`<=100m` 琥珀黄、`<=30m` 警示红。
  - 分级震动提醒：100m 单短震预警、30m 双震提醒、偏航三短震、到达长震（同路口自动去重）。
  - 续航优化：支持「远距自动降亮（`>500m` 调低亮度，`<=150m` 自动提亮）」与一键切换常亮模式。

## v1.1 新增：手机端码表与手环间隔平滑外推

- **手机端原生码表（`RideTelemetryTracker`）**：基于 Android 原生 `LocationManager`（不依赖 GMS），顺手计算实时时速、均速、累计里程与红灯静止自动暂停，手环无需开启独立 GNSS 即可获得完整码表体验。
- **动态变速推送（近密远疏）**：长直路 2.5s 推送省电，临近路口（`<=150m`）自动切至 1s 高频同步，静止自动降为 10s 心跳。
- **手环 500ms 本地平滑外推 + 防回跳**：两次手机推送间隔内按 `distM - spd * dt` 平滑倒数（最长外推 5 秒，超时冻结；新帧对齐防 1–5m 轻微回跳），兼顾省电与丝滑观感。

## 本地构建与真机部署

### 1. 生成双端一致签名证书
Xiaomi Vela `interconnect` 要求 Android APK 与手环 `.rpk` 的 **包名（`com.pocket.ridenavi`）与签名证书完全一致**：
```bash
# 先在 Android Studio 生成 release.jks，然后执行：
bash scripts/extract_cert.sh /path/to/release.jks
```
脚本会自动提取 `private.pem` 和 `certificate.pem` 到 `vela-band-app/sign/{debug,release}/`（已被 `.gitignore` 排除，不会泄露私钥）。

### 2. 放入小米穿戴 SDK（AAR）
从小米 IoT 开发者平台 [设备通信 interconnect 文档页](https://iot.mi.com/vela/quickapp/zh/features/network/interconnect.html) 下载「interconnect 开发测试 demo」，将其中的 `xms-wearable-lib_1.4_release.aar`（或新版）放入 `android-companion/app/libs/`。

### 3. 编译并安装双端
- **手机端**：Android Studio 打开 `android-companion/`，使用同一 `release.jks` 签名安装；在 App 内依次开启「通知使用权」、「电池无限制」与「骑行保活同步服务」。
- **手环端**：小米 **AIoT-IDE** 打开 `vela-band-app/`，构建 `.rpk`，通过「小米运动健康」Debug 通道或社区侧载工具推送到小米手环 10 Pro。
