# pocket-ride-navi 双端通信协议（v1.0）

传输通道：Xiaomi Vela `@system.interconnect` <-> Android `com.xiaomi.xms.wearable.Wearable`（UTF-8 JSON，单帧 < 280 字节）。

## 1. 手机 -> 手环

### 1.1 实时导航帧 (`t = "nav"`)
```json
{
  "t": "nav",
  "state": 1,
  "turn": "left",
  "dist": "80米",
  "distM": 80,
  "road": "进入中关村大街",
  "remain": "剩余3.2公里 14分钟",
  "ts": 1765070400
}
```
- `state`：`1` 导航中，`0` 导航结束（手环退出 HUD 并关闭常亮）。
- `turn`：`straight` | `left` | `right` | `slight_left` | `slight_right` | `uturn` | `roundabout` | `dest` | `reroute` | `unknown`。
- `distM`：距下一动作整数米数（无距离时为 `-1`）。

### 1.2 配置同步帧 (`t = "cfg"`)
```json
{
  "t": "cfg",
  "keepOn": true,
  "vibe": true,
  "autoDim": true
}
```

## 2. 手环 -> 手机

### 2.1 心跳 / 重同步请求 (`t = "ping"`)
```json
{ "t": "ping" }
```
手环冷启动、重连或超过 15 秒未收到新帧时发送 `ping`，手机端立即回推最近缓存的 `NavPayload`。
