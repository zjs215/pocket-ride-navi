# pocket-ride-navi 双端通信协议（v1.1）

传输通道：Xiaomi Vela `@system.interconnect` <-> Android `com.xiaomi.xms.wearable.Wearable`（UTF-8 JSON，单帧 < 300 字节）。

## 1. 手机 -> 手环

### 1.1 实时导航 + 码表帧 (`t = "nav"`)
```json
{
  "t": "nav",
  "state": 1,
  "turn": "left",
  "dist": "80米",
  "distM": 80,
  "road": "进入中关村大街",
  "remain": "剩余3.2公里 14分钟",
  "spd": 6.85,
  "avg": 21.4,
  "trip": 6.42,
  "paused": false,
  "ts": 1765070400
}
```
- `state`：`1` 导航中，`0` 导航结束（手环退出 HUD 并关闭常亮）。
- `turn`：`straight` | `left` | `right` | `slight_left` | `slight_right` | `uturn` | `roundabout` | `dest` | `reroute` | `unknown`。
- `distM`：距下一动作整数米数（无距离时为 `-1`）。
- `spd`：手机端当前速度（m/s，用于手环 500ms 距离平滑外推与时速展示；未授予定位权限时省略）。
- `avg`：本次骑行均速（km/h）。
- `trip`：本次骑行累计里程（km）。
- `paused`：静止自动暂停标记（速度 `< 1.5 km/h` 持续 5 秒触发）。

### 1.2 动态推送频率规范（近密远疏）
- 转向切换：最短 400ms 立即推送；
- 临近路口（`distM <= 150`）：1000ms（1Hz）；
- 长直路（`distM > 300`）：2500ms（间隔内由手环本地外推平滑倒数）；
- 等红灯静止（`paused = true`）：10000ms 心跳。

### 1.3 配置同步帧 (`t = "cfg"`)
```json
{ "t": "cfg", "keepOn": true, "vibe": true, "autoDim": true }
```

## 2. 手环 -> 手机

### 2.1 心跳 / 重同步请求 (`t = "ping"`)
```json
{ "t": "ping" }
```
