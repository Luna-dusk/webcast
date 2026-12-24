# Webcast 直播 APP（综合实训二 · 题目八）

Android 原生直播 App 课程设计工程骨架：主播端 RTMP 推流、观众端 HLS 拉流、WebSocket 弹幕、Spring Boot 业务后端、SRS 流媒体服务器。

完整架构与实施说明见 [docs/直播APP架构方案.md](docs/直播APP架构方案.md)。

## 当前进度（2026-12-15 骨架已搭好）

- [x] 目录结构、`.gitignore`、README
- [x] `deploy/`：`docker-compose.yml`、`srs.conf`、`init.sql`、`.env.example`
- [x] `server/`：Spring Boot 3.5.16 后端骨架（JWT 登录/注册、房间 CRUD、SRS 回调、WebSocket 弹幕、在线人数、限流、定时清理）；`mvn package` 编译通过，`JwtUtilTest` 3 项通过
- [x] `android/`：Android 工程骨架（登录/注册、直播间列表、主播开播、观众观看、弹幕、WebSocket 重连、ExoPlayer、RootEncoder）；`assembleDebug` 编译通过，生成 `app-debug.apk`
- [x] 本地端到端联调（预编译 SRS 6 + 便携 MariaDB 10.11 + Android 14 模拟器）：登录/列表/HLS 观看/弹幕双向/模拟器推流/结束释放/10 秒断流宽限全部验证通过，详见 [docs/本地联调记录.md](docs/本地联调记录.md)，截图在 [docs/screenshots/](docs/screenshots/)
- [x] `deploy/docker-compose.yml` 实测通过（已安装 Docker 29.1.3 + Compose v2.40.3；srs + mysql 容器、SRS 回调、HLS/FLV、WebSocket、10 秒宽限均验证；期间修复了 SRS 默认命令和 MySQL 时区两个坑，见联调记录第 5 节）
- [x] Android 14 模拟器补充回归（Docker Compose 栈）：注册新主播、权限弹窗拒绝/重试/允许、推流、返回键确认、列表下拉刷新、HLS 观看、弹幕、断流宽限全部通过，见联调记录第 6 节
- [x] 仿抖音暗色 UI 改版 + 新功能：直播卡片/关注 tab/我的（账号信息）；账户余额 999999 钻石；礼物打赏（爱心 1 钻起共 9 种礼物，扣款落库 + WS 广播 + 横幅）；关注/取消关注/我的关注/关注 tab 过滤；进房蓝色欢迎提示与「xxx 来了」；全部在模拟器验证通过，见联调记录第 7 节
- [x] 界面细节二轮：首页卡片内嵌直播预览播放；「我的」支持修改账户名（用户名+昵称，`PUT /api/users/me`）；底部导航去图标只留文字并放大；背景改灰黑半透明渐变（联调记录第 8 节）
- [x] 真机双机联调（2026-12-24）：Android 真机（OPPO PKB110 / Android 17）作为观众端，电脑作主播端（ffmpeg 摄像头推流 + Android 模拟器主播端），同一热点下注册/登录/列表/HLS 观看/弹幕双向/礼物/关注/断流宽限全部跑通，见联调记录第 9 节
- [x] 开播页反馈优化 + 电脑摄像头透传（2026-12-24）：创建中/已创建/预览/推流中按钮文案与置灰状态区分明显；模拟器 `-camera-back webcam0` 透传电脑摄像头，手机端观看真实动态画面（联调记录第 9.4 节）
- [x] 主播端直播间页面（2026-12-24）：开播后显示「我的直播间」（主播信息/观看人数/弹幕聊天区/底部弹幕输入/礼物横幅），复用观众端 WebSocket 与 ChatAdapter；观众弹幕、主播弹幕、礼物、人数双机验证通过（联调记录第 9.5 节）
- [x] 修复主播端预览黑屏（2026-12-24）：去掉 `SurfaceView` 的黑色 `background`，避免 View 层背景盖住独立 Surface 上的摄像头预览；模拟器窗口和 `adb screencap` 均可看到实时画面（联调记录第 9.6 节）
- [x] 「我的」页面白色主题（2026-12-24）：白底/深色文字/浅灰卡片与胶囊按钮，修改账户名与退出确认弹窗同步白底，切到「我的」时底部导航栏与系统栏变白底深色图标；首页保持原暗色不变（联调记录第 10 节）
- [ ] 真机作为主播端（摄像头方向/厂商 ROM 权限差异）仍待补测（主播端目前用 Android 模拟器验证）
- [ ] 剩余可选：点赞/回放/榜单（用户已说明榜单不用做）

## 目录结构

```text
webcast/
├── docs/直播APP架构方案.md   # 架构方案（需求、选型、设计、计划、注意事项）
├── deploy/                    # SRS + MySQL 部署配置
│   ├── docker-compose.yml
│   ├── srs.conf
│   ├── init.sql
│   └── .env.example
├── server/                    # Spring Boot 3 后端（端口 8081）
│   ├── pom.xml
│   └── src/main/java/com/example/webcast/...
└── android/                   # Android Studio 工程（Java）
    ├── settings.gradle
    ├── build.gradle
    └── app/src/main/...
```

## 快速开始

### 1. 部署 SRS + MySQL

```bash
cd deploy
cp .env.example .env        # 修改密码（.env 不进 git）
docker compose up -d
docker logs -f srs
```

> 本机已安装 Docker（`docker.io` 29.1.3 + `docker-compose-v2` 2.40.3），并在 `/etc/docker/daemon.json` 配置了镜像加速（`docker.m.daocloud.io` 等）。`violet` 已加入 `docker` 组：重新登录后可直接 `docker`/`docker compose`，当前会话可用 `sg docker -c "docker compose up -d"` 或 `sudo docker ...`。

> 没有 Docker 时也可本机直跑 SRS：`srs -c deploy/srs.local.conf`（回调地址指向 `127.0.0.1:8081`）；数据库可用便携 MariaDB/MySQL，建表脚本同为 `deploy/init.sql`。本次联调即用这种方式，见 [docs/本地联调记录.md](docs/本地联调记录.md)。

端口：RTMP `1935`、SRS HTTP（HLS/FLV）`8080`、SRS API `1985`（仅内网）、后端 `8081`、MySQL `3306`（仅本机）。

### 2. 启动后端

需要 JDK 17 + Maven。

```bash
cd server
export DB_PASSWORD=change_me          # 与 deploy/.env 一致
export JWT_SECRET=your-own-secret-at-least-32-bytes
export MEDIA_HOST=192.168.1.100       # 手机能访问到的服务器/电脑 IP
mvn spring-boot:run
```

启动后自动创建演示账号：

| 账号 | 密码 | 角色 |
|---|---|---|
| `anchor01` | `123456` | 主播（可开播） |
| `viewer01` | `123456` | 观众 |

自测：`curl -X POST http://127.0.0.1:8081/api/auth/login -H 'Content-Type: application/json' -d '{"username":"viewer01","password":"123456"}'`

### 3. 运行 Android 工程

用 Android Studio 打开 `android/` 目录，或在 `android/local.properties` 中配置：

```properties
sdk.dir=/path/to/Android/Sdk
# 真机填电脑/服务器局域网 IP；模拟器访问宿主机用 10.0.2.2
API_BASE_URL=http://192.168.1.100:8081/
WS_BASE_URL=ws://192.168.1.100:8081/
```

然后 `./gradlew assembleDebug` 或直接 Run。

> Gradle wrapper 已指向腾讯云镜像（`mirrors.cloud.tencent.com/gradle`），国内下载更快；如果网络环境不同，可改回 `services.gradle.org`。
> 本机调试用的工具链装在 `~/.local/webcast-tools/`（JDK 17、Maven 3.9.16、Gradle 8.10.2、Android SDK 35），未加入仓库。

### 4. 媒体链路自测（不依赖 App）

```bash
# 先调用 POST /api/rooms 拿到带 token 的 pushUrl，或临时关闭 srs.conf 的 http_hooks
ffmpeg -re -f lavfi -i testsrc2=size=640x360:rate=15 -f lavfi -i sine=frequency=440:sample_rate=44100 \
  -c:v libx264 -preset veryfast -tune zerolatency -pix_fmt yuv420p -b:v 600k -g 30 \
  -c:a aac -b:a 64k -f flv "rtmp://192.168.1.100:1935/live/room_1?token=xxxx"

ffplay http://192.168.1.100:8080/live/room_1.flv
ffplay http://192.168.1.100:8080/live/room_1.m3u8
```

## 接口约定

- 统一响应：`{"code":0,"msg":"ok","data":...}`；鉴权头 `Authorization: Bearer <jwt>`。
- REST：`/api/auth/register`、`/api/auth/login`、`/api/users/me`、`/api/rooms`、`/api/rooms/{id}`、`/api/rooms/{id}/end`、`/api/rooms/{id}/danmaku`。
- WebSocket：`ws://{host}:8081/ws/live?token={jwt}&roomId={id}`，消息 `{"type":"danmaku|viewer_count|room_status|error","data":{...}}`。
- SRS 回调：`POST /api/srs/hooks/on_publish`、`POST /api/srs/hooks/on_unpublish`，返回 `{"code":0}` 放行。

详细字段见架构方案第 5 章。

## 注意

- 不要提交 `deploy/.env`、`android/local.properties`、签名文件、数据库密码等敏感信息。
- 服务器带宽有限（1–3 Mbps 云服务器只够 1–3 个观众）；演示优先局域网（电脑跑 SRS + 手机热点）。
- 推流端演示用真机最真实；Android 模拟器的 `virtualscene` 摄像头是一张静态 3D 房间图（流是实时的，但画面不动），想用电脑摄像头给模拟器可加 `-camera-back webcam0`（`emulator -webcam-list` 查看可用摄像头）。
