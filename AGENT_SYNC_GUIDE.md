# Agent 自动同步 GitHub 执行指南（pocket-ride-navi）

本指南专供后续具备 GitHub / 终端权限的 AI Agent 读取并一键完成仓库创建与代码同步。

## 1. 目标 GitHub 仓库元数据

- **Repository Name**: `pocket-ride-navi`
- **Display / Chinese Name**: 口袋骑行
- **Visibility**: `public`（公开仓库）
- **Description**: `口袋骑行 - 小米手环 10 Pro 高德地图骑行导航同步应用（Android 伴侣端 + Xiaomi Vela JS 快应用）`
- **Default Branch**: `main`
- **Topics（建议标签）**: `xiaomi-band-10-pro`, `xiaomi-vela`, `quickapp`, `amap`, `cycling-navigation`, `android`, `kotlin`
- **Initialize on GitHub**: 保持空仓库（不要在 GitHub 网页端勾选 README / .gitignore / License，本压缩包已全部内置）

## 2. 源文件来源

从当前 Google 云盘 `pocket-ride-navi` 目录下载完整压缩包：
- 文件名：`pocket-ride-navi-v1.1.0.zip`（内含 44 个完整项目文件（v1.1.0，含手机码表、动态变速推送与手环平滑外推），顶层目录名为 `pocket-ride-navi/`）

## 3. Agent 执行步骤

### 步骤 A：解压并核验安全项
```bash
unzip pocket-ride-navi-v1.1.0.zip
cd pocket-ride-navi
ls -la
# 确认 .gitignore、LICENSE、.github/workflows/android-ci.yml 均存在
# 确认不包含任何真实 .jks / .p12 / .pem 私钥文件
find . -maxdepth 4 \( -name "*.jks" -o -name "*.p12" -o -name "*.pem" \)
```

### 步骤 B：创建公开仓库并推送（推荐 `gh` CLI）
```bash
git init -b main
git add .
git commit -m "feat: initial pocket-ride-navi (Android companion + Xiaomi Band 10 Pro Vela HUD)"

# 使用 GitHub CLI 一键建仓并推送
gh repo create pocket-ride-navi   --public   --source=.   --remote=origin   --description "口袋骑行 - 小米手环 10 Pro 高德地图骑行导航同步应用（Android 伴侣端 + Xiaomi Vela JS 快应用）"   --push

# 可选：添加仓库标签
gh repo edit --add-topic xiaomi-band-10-pro,xiaomi-vela,quickapp,amap,cycling-navigation,android,kotlin
```

如果使用 GitHub REST API + `git push`（无 `gh` CLI）：
1. 调用 `POST /user/repos`，请求体：
   ```json
   {
     "name": "pocket-ride-navi",
     "description": "口袋骑行 - 小米手环 10 Pro 高德地图骑行导航同步应用（Android 伴侣端 + Xiaomi Vela JS 快应用）",
     "private": false,
     "auto_init": false
   }
   ```
2. 添加远程并推送：
   ```bash
   git remote add origin https://github.com/<OWNER>/pocket-ride-navi.git
   git push -u origin main
   ```

### 步骤 C：推送后校验清单
1. 确认 GitHub 仓库主页正常渲染 `README.md` 与 Mermaid 架构图。
2. 确认 `vela-band-app/src/common/arrows/` 下的 10 张 PNG 转向箭头图标和 `logo.png` 均以二进制完整上传、未损坏。
3. 确认 `.github/workflows/android-ci.yml` 已触发运行（执行 `AmapNotificationParserTest` 单元测试）。
4. 向用户汇报仓库 HTTPS 链接、初始 Commit SHA 与 CI 状态。
