# Webcast 直播 APP

基于 Android 原生 + Spring Boot + SRS 的全栈直播项目（综合实训二 · 题目八），实现了从账号登录、开播推流、低延迟拉流观看到弹幕、礼物、关注互动的完整闭环，已完成 Docker 部署、Android 14 模拟器联调与真机双机联调。

## ✨ 功能特性

- **账号与身份**：注册 / 登录，BCrypt 密码加密 + JWT 鉴权；支持修改用户名与昵称；启动自动预置演示账号。
- **直播广场**：仿抖音暗色首页，卡片内嵌实时流预览；支持「推荐 / 关注」切换、下拉刷新、关注 / 取消关注主播。
- **主播开播**：摄像头预览与 RTMP 推流（RootEncoder）、权限申请与拒绝重试、开播状态按钮反馈、返回确认；主播端专属「我的直播间」可实时看弹幕、收礼物横幅、查看在线人数；模拟器自动接入电脑摄像头推流助手。
- **观众拉流**：优先 HTTP-FLV 低延迟拉流（起播缓冲 600 ms、最大缓冲 1500 ms），HLS 兜底；返回键 / 切后台处理、断流 10 秒宽限期、结束直播自动释放房间。
- **实时互动**：WebSocket 弹幕（主播粉色徽标 / 观众蓝色徽标、先落库再广播、500 ms 限流、50 字上限、指数退避重连）、进房欢迎提示与「xxx 来了」、9 种礼物打赏（余额扣款落库 + 全房间横幅广播）、观看人数实时统计。
- **个人中心**：白色主题「我的」页面，展示账号信息与钻石余额（初始 999999 钻），支持资料编辑与退出登录。
- **流媒体安全与运维**：SRS `on_publish` / `on_unpublish` HTTP 回调校验推流 token 并同步房间状态；未开播超时自动清理定时任务。

## 🏗️ 系统架构

```text
 主播端 (Android / 电脑 ffmpeg)                观众端 (Android 真机 / 模拟器)
        │  RTMP 推流 (1935)                          ▲  HTTP-FLV / HLS 拉流 (8080)
        ▼                                            │
 ┌─────────────────────┐   on_publish / on_unpublish 回调
 │  SRS 6 流媒体服务器  │ ──────────────────────────────┐
 │  转封装 FLV / HLS   │                                ▼
 └─────────────────────┘                   ┌───────────────────────────┐
        ▲                                  │  Spring Boot 后端 (8081)    │
        └──────── RTMP ────────────────────│  REST API + WebSocket 弹幕  │
                                           │  JWT 鉴权 / 礼物 / 关注     │
        业务与消息通道 (HTTP REST + WS)      └─────────────┬─────────────┘
   客户端 ◄──────────────────────────────────────────────┤ MyBatis-Plus
                                                          ▼
                                               ┌───────────────────┐
                                               │ MySQL 8 (3306)    │
                                               │ 用户/房间/弹幕/关注│
                                               │ /礼物记录         │
                                               └───────────────────┘
```

两条通道相互独立：
- **媒体流通道**：RTMP 推流 → SRS → HTTP-FLV（主用）/ HLS（兜底）。
- **业务与消息通道**：HTTP REST（Retrofit / OkHttp，JWT 鉴权）+ WebSocket 长连接（弹幕、人数、上下播、礼物、进房广播）。

## 🛠️ 技术栈

| 模块 | 技术选型 |
|---|---|
| Android 客户端 | Java、compileSdk 35 / minSdk 24 / targetSdk 34、Media3 (ExoPlayer)、RootEncoder、Retrofit 2 + OkHttp、Material Components |
| 后端服务 | Java 17、Spring Boot 3.5.16、Spring WebSocket、MyBatis-Plus、MySQL 8、JJWT、Spring Security Crypto (BCrypt)、Maven |
| 流媒体与部署 | SRS 6（RTMP / HTTP-FLV / HLS / http_hooks）、Docker Compose、FFmpeg（电脑摄像头/麦克风推流助手） |

## 📂 目录结构

```text
webcast/
├── android/                 # Android Studio 工程（Java）
│   └── app/src/main/        # UI（home / golive / watch / profile）、网络、WebSocket、推流封装
├── server/                  # Spring Boot 后端
│   ├── pom.xml
│   └── src/main/
│       ├── java/com/example/webcast/  # controller / service / mapper / entity / ws / task / config
│       └── resources/application.yml  # 支持环境变量覆盖数据源、JWT、媒体地址
├── deploy/                  # 流媒体与数据库部署
│   ├── docker-compose.yml   # SRS 6 + MySQL 8 一键启动
│   ├── srs.conf             # 容器内 SRS 配置（含 http_hooks、http_remux、HLS）
│   ├── srs.local.conf       # 无 Docker 时本机直跑 SRS 的配置
│   ├── init.sql             # 5 张核心表建表脚本（t_user / t_room / t_danmaku / t_follow / t_gift_record）
│   ├── .env.example         # 环境变量模板（复制为 .env，勿提交）
│   └── host_pusher_agent.py # 电脑摄像头 + 麦克风推流助手（供模拟器主播端调用）
└── docs/                    # 架构方案、联调记录、答辩资料与运行截图
```

## 🚀 快速开始

### 环境准备
- JDK 17、Maven 3.9+
- Docker + Docker Compose v2（或本机直装 SRS 6 与 MySQL 8）
- Android Studio（Android SDK 35），真机需与电脑处于同一局域网

### 1. 启动 SRS 与 MySQL

```bash
cd deploy
cp .env.example .env        # 按需修改 DB_PASSWORD / MYSQL_ROOT_PASSWORD（.env 不会进 git）
docker compose up -d
docker compose ps
```

> **无 Docker 方案**：可直接运行 `srs -c deploy/srs.local.conf`（回调指向 `127.0.0.1:8081`），数据库用本地 MySQL/MariaDB 执行 `deploy/init.sql` 建库建表。详见 [docs/本地联调记录.md](docs/本地联调记录.md)。

端口分配：RTMP `1935`、HTTP-FLV / HLS `8080`、SRS API `1985`（仅本机）、后端 `8081`、MySQL `3306`（仅本机）。

### 2. 启动后端

```bash
cd server
export DB_PASSWORD=change_me          # 与 deploy/.env 中的 DB_PASSWORD 保持一致
export JWT_SECRET=please-change-me-to-a-random-string-at-least-32-bytes
export MEDIA_HOST=192.168.1.100       # 改成手机能访问到的电脑/服务器局域网 IP
mvn spring-boot:run
```

如需调整数据库地址/账号或 JWT 有效期，还可设置 `DB_HOST`、`DB_PORT`、`DB_NAME`、`DB_USER`、`JWT_EXPIRE_HOURS` 等环境变量（见 `server/src/main/resources/application.yml`）。

启动后自动创建演示账号：

| 账号 | 密码 | 角色 |
|---|---|---|
| `anchor01` | `123456` | 主播（可开播） |
| `viewer01` | `123456` | 观众 |

自测登录：
```bash
curl -X POST http://127.0.0.1:8081/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"viewer01","password":"123456"}'
```

### 3. 配置并运行 Android 客户端

用 Android Studio 打开 `android/` 目录，在 `android/local.properties`（不进 git）中配置：

```properties
sdk.dir=/path/to/Android/Sdk
# 真机填电脑/服务器局域网 IP；模拟器单独使用时可填 10.0.2.2
API_BASE_URL=http://192.168.1.100:8081/
WS_BASE_URL=ws://192.168.1.100:8081/
```

然后点击 Run 或执行 `./gradlew assembleDebug` 生成 APK。Gradle wrapper 已配置腾讯云镜像，国内下载更快。

> **模拟器使用电脑摄像头开播（可选）**：Android 模拟器内 QEMU 默认以未压缩 YUYV 采集摄像头，USB 带宽受限易卡顿。可在电脑端启动推流助手，配合 `adb reverse tcp:18999 tcp:18999`，App 检测到模拟器会自动切换到电脑推流模式（主播页回显拉流画面）：
> ```bash
> export FFMPEG_BIN=/path/to/ffmpeg
> python3 deploy/host_pusher_agent.py   # 默认监听 127.0.0.1:18999，采集 /dev/video0 + PulseAudio 默认麦克风
> ```

### 4. 媒体链路自测（不依赖 App）

```bash
# 先用主播账号调用 POST /api/rooms 拿到带 token 的 pushUrl，再替换下方地址
ffmpeg -re -f lavfi -i testsrc2=size=640x360:rate=15 -f lavfi -i sine=frequency=440:sample_rate=44100 \
  -c:v libx264 -preset veryfast -tune zerolatency -pix_fmt yuv420p -b:v 600k -g 30 \
  -c:a aac -b:a 64k -f flv "rtmp://192.168.1.100:1935/live/room_1?token=xxxx"

ffplay http://192.168.1.100:8080/live/room_1.flv     # HTTP-FLV 低延迟拉流
ffplay http://192.168.1.100:8080/live/room_1.m3u8    # HLS 拉流
```

## 📡 接口概览

统一响应格式：`{"code":0,"msg":"ok","data":...}`；除登录/注册/SRS 回调外需携带请求头 `Authorization: Bearer <jwt>`。

| 模块 | 接口 |
|---|---|
| 认证 | `POST /api/auth/register`、`POST /api/auth/login` |
| 用户与关注 | `GET /api/users/me`、`PUT /api/users/me`、`GET /api/users/me/following`、`POST /api/users/{id}/follow`、`DELETE /api/users/{id}/follow` |
| 直播间与弹幕 | `GET /api/rooms`、`POST /api/rooms`、`GET /api/rooms/{id}`、`POST /api/rooms/{id}/end`、`GET /api/rooms/{id}/danmaku`、`POST /api/rooms/{id}/danmaku` |
| 礼物 | `GET /api/gifts`、`POST /api/rooms/{id}/gifts` |
| SRS 回调 | `POST /api/srs/hooks/on_publish`、`POST /api/srs/hooks/on_unpublish`（返回 `{"code":0}` 放行） |

- **WebSocket 地址**：`ws://{host}:8081/ws/live?token={jwt}&roomId={id}`
- **服务端下行消息类型**：`danmaku`、`viewer_count`、`room_status`、`join`、`gift`，以及定向发送的 `error`。

字段细节与流程设计见 [docs/直播APP架构方案.md](docs/直播APP架构方案.md)。

## 📸 运行截图

部分联调实测截图（完整 39 张见 [docs/screenshots/](docs/screenshots/)）：

| 首页与卡片预览 | 观看与进房提示 | 礼物面板与横幅 |
|---|---|---|
| ![首页](docs/screenshots/20_new_home_feed.png) | ![观看](docs/screenshots/21_new_watch_welcome.png) | ![礼物](docs/screenshots/23_new_gift_sent_banner.png) |

| 主播开播推流 | 主播直播间（弹幕/礼物） | 个人中心（白色主题） |
|---|---|---|
| ![开播](docs/screenshots/34_dual_emulator_golive_webcam_pushing.png) | ![主播间](docs/screenshots/36_dual_emulator_anchor_gift_banner.png) | ![我的](docs/screenshots/37_white_profile_anchor.png) |

## 📚 文档索引

- [docs/直播APP架构方案.md](docs/直播APP架构方案.md)：需求拆解、技术选型、数据库与接口设计
- [docs/本地联调记录.md](docs/本地联调记录.md)：Docker、模拟器、真机双机联调全过程与踩坑记录
- [docs/五大功能讲解稿-按功能顺序.md](docs/五大功能讲解稿-按功能顺序.md)：五大核心功能「功能 → 逻辑 → 代码」讲解稿
- [docs/答辩问答-核心功能实现详解.md](docs/答辩问答-核心功能实现详解.md) / [docs/答辩源码阅读清单.md](docs/答辩源码阅读清单.md)：答辩问答与源码导读

## ⚠️ 注意事项

- **敏感信息**：切勿提交 `deploy/.env`、`android/local.properties`、签名文件（`*.jks` / `*.keystore`）或真实数据库密码；生产部署务必修改默认密码与 `JWT_SECRET`。
- **网络与带宽**：SRS 的 `http_hooks` 容器回调依赖 `host.docker.internal`（Linux 已在 compose 中配置 `host-gateway`）。云服务器带宽 1–3 Mbps 仅够 1–3 个观众同时观看，演示建议用局域网（电脑跑服务 + 手机连同一热点）。
- **待补测项**：真机作为主播端的摄像头方向与厂商 ROM 权限差异尚未补测（主播端已在模拟器 + 电脑摄像头链路验证）。
