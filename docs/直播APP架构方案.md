# 直播 APP 详细架构方案

> **对应题目**：湖南科技大学计算机科学与工程学院《综合实训二课程设计指导书（24 级软件工程、信息安全、物联网、潇湘）》——题目八「直播应用开发（高难度 + AI 题目）」
> **编写日期**：2026-12-15
> **课程安排**：第 15–16 周（2026-12-14 周一 ~ 2026-12-25 周五，共 10 个工作日；第 16 周星期五考查）
> **工程目录**：`/home/violet/webcast`
> **约束**：每人一组，独立完成；Android 原生 + Java；报告至少 8 页、双面打印；不能写成源码清单。

---

## 0. 一页结论（先看这里）

### 做什么
一个 Android 原生直播 App（Java），完成指导书 5 项编号功能：

1. **登录/注册与用户标识**（userId、角色：主播/观众）
2. **直播间列表页**（RecyclerView，条目含主播头像、标题、观看人数、封面）
3. **主播开播（推流端）**（创建房间、权限、本地预览、RTMP 推流、状态反馈、结束释放）
4. **观众观看（拉流端）**（按房间拉流播放、音画同步、退出释放、失败提示）
5. **弹幕**（实时文本、带昵称与主播/观众标识、自动滚动、性能可用）

### 怎么做（推荐方案 A：免费、可控、链路完整、答辩讲得清）

| 环节 | 选型 |
|---|---|
| 主播端采集/编码/推流 | **RootEncoder 2.8.2**（开源 Android SDK：Camera2 + 麦克风 → H.264/AAC 硬编 → RTMP 推流） |
| 流媒体服务器（分发） | **SRS 自建**（Docker，收 RTMP :1935，转 HTTP-FLV / HLS :8080） |
| 观众端拉流/解码/渲染 | **Media3 ExoPlayer**（HLS 为主，HTTP-FLV 作为低延迟备选） |
| 业务后端 | **Spring Boot 3 + MySQL 8 + JWT + WebSocket**（用户、房间、弹幕、SRS 回调） |
| Android 客户端 | Java + ViewModel/LiveData + Retrofit/OkHttp + Glide + RecyclerView + Material 3 |
| 部署 | 一台服务器（云服务器或实验室/宿舍电脑）跑 Docker Compose：SRS + MySQL，后端 8081 端口 |

### 核心闭环
`App 开播 → RTMP → SRS → HLS/FLV → App/ffplay 播放 → WebSocket 弹幕 → 下播/释放`

### 三条铁律
1. **先用 ffmpeg + SRS + ffplay 跑通媒体链路，再写 App**。媒体链路是最大不确定项，不要等 UI 写完才发现推不上去。
2. **先完成 5 个 P0 功能并做端到端联调，再做加分项**。连麦、礼物只在“用户体系是弹幕、礼物、连麦的前提”一句里出现，不是编号功能，列为 P1；连麦需要 RTC SDK，2 周内风险极高。
3. **服务器带宽是最大坑**：1–3 Mbps 的云服务器只能撑 1–3 个观众。演示优先用**局域网**（电脑跑 SRS，手机连同一 Wi-Fi 或手机热点），或降到 480p/600 kbps + 3–5 Mbps 服务器。

### 今天（12/15）先做的 5 件事
1. 建 Git 仓库与目录：`android/`、`server/`、`deploy/`，先写好 `.gitignore`（不提交 `local.properties`、`.env`、`*.jks`、数据库密码）。
2. 确认 Android Studio、JDK 17、真机 USB 调试可用。
3. `docker compose up` 起 SRS，用 ffmpeg 推测试流、ffplay 拉 HLS/FLV——10 分钟内验证媒体链路。
4. 起 Spring Boot 空工程，建库建表，先调通 `POST /api/auth/login`、`GET /api/rooms`。
5. 再建 Android 工程，先做登录 + 列表页。

---

## 1. 需求拆解与验收标准

### 1.1 指导书要求逐条对照

| 指导书要求 | 具体要求 | 本方案落实位置 |
|---|---|---|
| Android 核心能力 | Activity/Fragment 生命周期、RecyclerView、网络请求、权限管理、异步任务与线程调度 | 第 6 章（页面与生命周期、RecyclerView、Retrofit、运行时权限、线程模型） |
| 音视频直播链路 | 采集→编码→推流→分发→拉流→解码→渲染；RTMP 推流 + HTTP-FLV/HLS 拉流；区分主播端/观众端 | 第 2.3 节、第 4 章 |
| 第三方 SDK 集成 | 不要求从零实现编解码；集成成熟 SDK（如腾讯云 TUILiveKit / AtomicXCore、声网、即构、火山引擎等），读文档、配依赖与权限、按规范初始化与生命周期管理 | 第 3 章选型；方案 A 用 RootEncoder + Media3；第 4.9 节给出腾讯云 TUILiveKit/AtomicXCore 备选接入要点 |
| 功能（1）登录与身份标识 | 登录/注册（可本地模拟或简单后端）；唯一用户标识；区分主播/观众；主播可开播、观众默认观看 | 第 5.3 节 API、第 6.4 节；F1 |
| 功能（2）直播间列表页 | 列表展示正在直播的房间；条目含主播头像、标题、观看人数、封面/预览图；点击进入；数据来自后端/本地模拟；RecyclerView | 第 5.3、6.5 节；F2 |
| 功能（3）主播开播 | 创建直播间、输入标题、生成/分配直播间 ID；摄像头/麦克风权限、本地预览；调用推流 SDK 推 RTMP；推流状态 UI 反馈（推流中/失败/已结束）；结束直播并释放资源 | 第 4.2–4.6、6.6 节；F3 |
| 功能（4）观众观看 | 按直播间 ID/拉流地址拉流播放；画面渲染、音画同步；退出停止拉流、释放播放器；网络异常/拉流失败提示 | 第 4.7、6.7 节；F4 |
| 功能（5）弹幕 | 发送文本弹幕；实时展示在视频画面之上（滚动列表或浮层）；携带发送者昵称、区分主播/观众；自动滚动到最新；消息多时性能可用 | 第 5.4、6.8 节；F5 |
| 课程设计过程 | 需求分析、概念模型与逻辑模型（数据库概要/详细设计）、界面原型、详细设计、部署与测试、创新点与不足、报告 ≥8 页 | 第 8–11 章 |

### 1.2 功能清单与验收标准

#### P0：必须完成（验收项）

| 编号 | 功能 | 具体要求 | 验收标准（可逐条演示/截图） |
|---|---|---|---|
| **F1** | 登录/注册与用户标识 | 注册（用户名、密码、昵称，可选“我是主播”）、登录、登出；返回 `userId + JWT`；`role`：0=观众，1=主播；预置演示账号 `anchor01/123456`、`viewer01/123456` | ① 无 token 调接口返回 401 并跳登录页；② 观众账号看不到/禁用「开播」入口，直接调 `POST /api/rooms` 返回 403；③ 重启 App 仍保持登录；④ 弹幕中能正确显示发送者昵称与主播/观众标识 |
| **F2** | 直播间列表页 | RecyclerView 列表；条目：封面、主播头像、主播昵称、标题、观看人数、LIVE 标识；下拉刷新；空/加载/错误状态；点击进入观看页 | ① 主播开播后，刷新列表 5 秒内出现该房间，四项要素完整；② 下播后房间从列表消失；③ 断网时有错误提示与重试按钮，不白屏；④ 快速滑动不卡顿 |
| **F3** | 主播开播（推流端） | 输入标题 → 创建房间（服务端分配 roomId、streamName、pushUrl）→ 动态申请 CAMERA + RECORD_AUDIO → 本地预览 → 开始推流 → 状态 UI（准备中/推流中/重连中/失败/已结束）→ 结束直播并释放摄像头、麦克风 | ① 推流成功后，另一台设备（或 ffplay/VLC）能拉到并播放该流；② 结束直播后预览停止、无“相机被占用”、房间状态变 ENDED、从列表消失；③ 拒绝权限时有明确提示且不崩溃；④ 推流失败/断网时 UI 显示重连中或失败原因 |
| **F4** | 观众观看（拉流端） | 按 roomId 获取 HLS（主）/FLV（备选）地址；ExoPlayer 播放；画面 + 声音同步；退出停止拉流并 `release`；失败/已结束/无效房间有提示和重试 | ① 进入有效直播间 2–6 秒内出画面出声（HLS 首帧需等分片）；② 退出后无后台声音、再次进入正常；③ 进入已结束/不存在的房间显示“直播已结束/不存在”，不白屏；④ 断网恢复后点重试能继续播放 |
| **F5** | 弹幕 | 进入观看页建立 WebSocket；发送文本（1–50 字）；实时广播到房间内所有在线用户；弹幕以浮层/滚动列表显示在视频之上；含昵称 + 主播/观众标识；自动滚到最新；拉取历史消息；断线重连 | ① A 发 B 1 秒内看到；② 主播发送显示「主播」标识，观众显示「观众」标识；③ 连续发送 200 条不卡顿、列表有上限不持续增长；④ 退出房间 WebSocket 关闭；⑤ 断网恢复后自动重连并能补齐历史 |

#### P1：加分项（P0 闭环完成后，最多选 1–2 个）

| 功能 | 难度 | 说明 |
|---|---|---|
| 礼物 | 低 | 礼物列表 + WebSocket 广播礼物消息 + `t_gift_record` 落库 + 简单动画/横幅；不需要支付 |
| 点赞/热度 | 低 | 点赞计数 + 广播，复用弹幕通道 |
| 敏感词过滤/禁言 | 低 | 服务端替换敏感词、单用户发送频率限制；可写进报告“安全设计” |
| 我的直播记录/回放 | 低–中 | 房间历史列表；RootEncoder 支持推流同时本地录 MP4，可做回放文件 |
| 房间搜索/分类 | 低 | 列表接口加 `keyword` 参数 |
| 后台管理 | 中 | 简单 Web 页或接口：封禁用户、强制结束房间 |
| HTTP-FLV 低延迟播放 | 中 | 用支持 FLV 的播放器或验证 Media3 的 FLV 抽取器；答辩可对比 HLS/FLV 延迟 |
| WebRTC 超低延迟 | 高 | SRS 支持 WebRTC，但需要额外端口/信令/播放器适配，不建议课程阶段做 |
| 连麦 | 很高 | 需要 RTC SDK（TRTC/声网/即构）+ 麦位状态机 + 混流，2 周内风险极高；**除非老师明确要求，不做** |

#### 明确不做（范围边界）
- 自研 H.264/AAC 编解码、自研 RTMP 协议栈（指导书明确不要求）。
- 真实支付、真实实名认证、完整内容审核平台、iOS/Web 端。
- 后台持续推流/锁屏推流（Android 9+ 限制多，需要前台服务 + Android 14 FGS type；课程阶段切后台就停止推流并提示用户）。

### 1.3 角色与权限矩阵

| 操作 | 游客 | 观众（role=0） | 主播（role=1，房主） | 其他主播 |
|---|---|---|---|---|
| 浏览直播间列表 | 跳登录 | ✓ | ✓ | ✓ |
| 观看直播 / 发弹幕 | ✗ | ✓ | ✓ | ✓ |
| 创建直播间 / 推流 | ✗ | ✗（403） | ✓ | ✓ |
| 结束某房间直播 | ✗ | ✗ | 仅自己的房间 | ✗ |
| 收到「主播」弹幕标识 | - | - | 仅在自己的房间 | 在别人房间算观众 |

> **身份按房间判断**：`发送者 userId == 房间.anchor_id` 才是主播，否则都是观众。不要用用户表的全局 `role` 来判断弹幕身份——一个主播去别人直播间也是观众。

### 1.4 5 分钟验收演示脚本

1. 启动 SRS + 后端；打开 App，`viewer01` 登录，看到空列表（或已有直播）。
2. 切 `anchor01` 登录 → 点「开播」→ 输入标题 → 弹出相机/麦克风授权 → 本地预览 → 点「开始推流」→ 状态变「推流中」。
3. `viewer01` 下拉刷新列表 → 出现房间（封面/头像/标题/人数）→ 点击进入 → 2–6 秒出画面出声。
4. 双端互发弹幕 → 实时显示，带昵称和主播/观众标识，自动滚到最新。
5. `viewer01` 退出 → 人数 -1；`anchor01` 点「结束直播」→ 预览/麦克风释放、房间从列表消失。
6. 展示异常处理：拒绝权限提示、无效房间提示、断网重试提示、非主播账号无法开播（403）。

---

## 2. 总体架构

### 2.1 组件图

```text
┌─────────────────────────── Android App（Java） ──────────────────────────────┐
│  主播端 GoLiveActivity                     观众端 WatchActivity                │
│  ┌──────────────────────┐                 ┌───────────────────────────────┐  │
│  │ Camera2 + Microphone │                 │ Media3 ExoPlayer（HLS / FLV）  │  │
│  │ RootEncoder 2.8.2    │                 │ PlayerView / SurfaceView 渲染  │  │
│  │ H.264 + AAC 硬件编码  │                 │ 弹幕浮层（RecyclerView/浮层）   │  │
│  └──────────┬───────────┘                 └───────────────▲───────────────┘  │
│             │ RTMP / TCP 1935                             │ HTTP :8080       │
│  ┌──────────▼───────────┐   REST（Retrofit）  ┌───────────┴───────────────┐  │
│  │ 业务 API 客户端       │◄──────────────────►│ OkHttp WebSocket 客户端    │  │
│  │ JWT 拦截器 / TokenStore│                    │ 弹幕 / 人数 / 房间状态     │  │
│  └──────────┬───────────┘                    └───────────┬───────────────┘  │
└─────────────┼─────────────────────────────────────────────┼──────────────────┘
              │ HTTP :8081                                  │ WS :8081/ws/live
┌─────────────▼─────────────────────────────────────────────▼──────────────────┐
│                Spring Boot 业务后端（单体，Java 17，端口 8081）                │
│  AuthController · RoomController · SrsHookController · LiveWsHandler         │
│  JWT 鉴权 · 房间状态机 · 推流鉴权 · 在线观众计数 · 弹幕广播 · 限流/敏感词     │
└───────┬──────────────────────────────────────┬───────────────────────────────┘
        │ JDBC                                 │ HTTP 回调（SRS → 后端）
┌───────▼──────────┐                  ┌────────▼────────────────────────────────┐
│ MySQL 8          │                  │ SRS 流媒体服务器（Docker，ossrs/srs:6）   │
│ t_user           │                  │  RTMP :1935 收流 → 转封装                │
│ t_room           │                  │  HTTP-FLV / HLS :8080 分发               │
│ t_danmaku        │                  │  HTTP API :1985（仅本机/内网，不对外）     │
└──────────────────┘                  └─────────────────────────────────────────┘
```

### 2.2 组件职责

| 组件 | 职责 | 不负责 |
|---|---|---|
| Android 主播端 | 采集音视频、编码、推 RTMP、展示推流状态、创建/结束房间、连接弹幕 WS | 分发、转码、观众管理 |
| Android 观众端 | 拉 HLS/FLV、解码渲染、播放控制、弹幕展示与发送、人数/房间状态展示 | 推流 |
| 业务后端 | 用户与鉴权、房间 CRUD 与状态机、推流 token 校验（SRS 回调）、弹幕 WebSocket 广播与持久化、在线人数、限流 | 音视频数据转发（媒体流不经过后端） |
| SRS | RTMP 收流、一路流转 HTTP-FLV/HLS、调用 HTTP 回调、提供 HTTP API | 业务逻辑、用户鉴权（鉴权委托给后端回调） |
| MySQL | 用户、房间、弹幕（可选礼物记录）持久化 | 存媒体文件 |

### 2.3 直播主链路（采集 → 编码 → 推流 → 分发 → 拉流 → 解码 → 渲染）

| 环节 | 技术 | 本项目实现 | 说明 |
|---|---|---|---|
| 采集 | Camera2 API + AudioRecord | RootEncoder 默认 `Camera2Source` + `MicrophoneSource`，`SurfaceView` 预览 | 需运行时 CAMERA + RECORD_AUDIO 权限 |
| 编码 | MediaCodec 硬件编码 H.264 + AAC | RootEncoder 内部完成 | 不自己写编解码 |
| 推流 | RTMP over TCP（1935） | `GenericStream.startStream("rtmp://host:1935/live/room_1001?token=...")` | 推流地址由后端签发 |
| 分发 | SRS | RTMP 输入 → 同时输出 HTTP-FLV（`/live/room_1001.flv`）和 HLS（`/live/room_1001.m3u8`） | 同一路流多协议分发 |
| 拉流 | HTTP（8080） | Media3 ExoPlayer 播放 HLS；可选 FLV | 观众端按 roomId 取地址 |
| 解码 | MediaCodec | ExoPlayer 内部完成 | 硬解优先，兼容软解 |
| 渲染 | SurfaceView + AudioTrack | `PlayerView` + 弹幕层 | 音画同步由播放器时间戳保证 |

### 2.4 两条通道

| 通道 | 协议 | 流量特征 | 内容 |
|---|---|---|---|
| 媒体流通道 | RTMP（推）、HTTP-FLV/HLS（拉） | 大带宽、持续 | 音视频帧，不经过 Spring Boot |
| 业务信令通道 | REST（HTTP/JSON）+ WebSocket | 小流量、突发 | 登录、房间列表/创建/结束、弹幕、在线人数、房间状态 |

**为什么弹幕不走 RTMP/媒体服务器**：RTMP 是单向媒体流，弹幕需要双向、实时广播、持久化与身份校验，用 WebSocket 最合适（指导书也允许轮询，本方案以 WebSocket 为主、REST 轮询兜底）。

### 2.5 核心时序

```text
主播App                业务后端                     SRS                     观众App
  │  POST /api/rooms     │                          │                         │
  ├─────────────────────►│ 插入 room(status=0)       │                         │
  │◄─────────────────────┤ roomId, pushUrl(token)    │                         │
  │ startStream(pushUrl) │                          │                         │
  ├────────────────────────────────────────────────►│ on_publish 回调          │
  │                      │◄─────────────────────────┤ (stream, param)         │
  │                      │ 校验 token → status=LIVE   │                         │
  │                      │ 广播 room_status=LIVE      │                         │
  │                      ├───────────────────────────────────────────────────►│ (刷新列表可见)
  │                      │                          │                         │
  │                      │                          │◄── GET /live/room_1.m3u8│
  │                      │                          ├─── m3u8 + ts ──────────►│
  │                      │◄──── WS connect(token, roomId) ────────────────────┤
  │                      │ 在线人数 +1，广播 viewer_count                       │
  │  WS 发送弹幕 ──────────────────────────────────────────────────────────────►│
  │                      │ 校验/落库/广播 danmaku（含昵称、身份、时间）          │
  │                      ├───────────────────────────────────────────────────►│
  │ stopStream()         │                          │                         │
  ├────────────────────────────────────────────────►│ on_unpublish 回调        │
  │                      │◄─────────────────────────┤                         │
  │                      │ (宽限 10s) status=ENDED → 广播 room_status=ended     │
  │                      ├───────────────────────────────────────────────────►│ 提示“直播已结束”
```

### 2.6 部署拓扑与端口

单机部署（云服务器或局域网电脑）即可：

| 端口 | 协议 | 服务 | 是否对外 | 说明 |
|---|---|---|---|---|
| 1935 | TCP | SRS | 局域网/公网开放 | RTMP 推流（以及可选 RTMP 播放） |
| 8080 | TCP | SRS HTTP | 开放 | HLS（`.m3u8`/`.ts`）、HTTP-FLV（`.flv`） |
| 1985 | TCP | SRS HTTP API | **仅本机/内网** | 调试、可选踢流；不要暴露公网 |
| 8081 | TCP | Spring Boot | 开放 | REST API + WebSocket |
| 3306 | TCP | MySQL | **仅本机/内网** | 数据库 |

> **端口冲突**：SRS 默认占用 8080，所以后端用 8081，不要用 8080。
>
> **MEDIA_HOST**：服务端生成推拉流地址时用的主机名/IP，必须是手机能访问到的地址（电脑局域网 IP 或云服务器公网 IP）。**绝不能写 `localhost`**——手机上的 `localhost` 是手机自己。

---

## 3. 技术选型

### 3.1 选型原则
1. **匹配指导书链路**：必须能讲清并实际使用 RTMP 推流 + HTTP-FLV/HLS 拉流。
2. **2 周单人可完成**：优先文档全、示例多、免费、无需审批的组件。
3. **可验证**：任何一层出问题都能用 ffmpeg/ffplay/curl/logcat 单独定位。
4. **答辩讲得清**：尽量少黑盒；用到的 SDK 要知道它替你做了什么。

### 3.2 方案对比

| 维度 | **方案 A（推荐）**：SRS + RootEncoder + Media3 | 方案 B：腾讯云 TUILiveKit / AtomicXCore | 方案 C：声网 / 即构 / 火山引擎等 |
|---|---|---|---|
| 协议链路 | 完全匹配：RTMP 推 → FLV/HLS 拉 | 默认基于 IM + TRTC（RTC 链路），不是经典 RTMP/FLV/HLS；要用经典链路得另接腾讯云直播 CSS + 旧版 MLVB 推拉流 SDK | 多为 RTC/CDN 套餐，链路与指导书描述不完全一致 |
| 费用 | 免费（只需服务器/电脑） | 依赖 IM + TRTC 付费 PaaS；每个 SDKAppID 有 7 天体验版（可体验 2 次，具体以官方文档为准），到期/超量需付费 | 试用/按量付费 |
| 账号门槛 | 无 | 需腾讯云账号、实名、开通 IM + TRTC 并创建 SDKAppID | 需注册开通、实名 |
| 集成速度 | 中（组件多，但可控） | 快（含 UI 组件库可 30 分钟级接入） | 中 |
| 学习/答辩价值 | 高：整条链路自己搭，原理清楚 | 中：UI 和连麦现成，但推拉流细节被封装 | 中 |
| 主要风险 | 服务器需自己维护、带宽有限 | 体验期到期、计费、审核、依赖网络 | 同 B |

**结论**：首选 **方案 A**。只有当老师明确指定云厂商 SDK、或时间极紧且已开通腾讯云账号时，才选方案 B（接入要点见 4.9 节）。如果时间不够用后端，也可把 Spring Boot 换成 Node.js/Express + SQLite + `ws`，第 5 章的接口契约不变。

### 3.3 推荐技术栈清单

| 层次 | 技术/库 | 版本（2026-12 查证） | 用途/理由 |
|---|---|---|---|
| 语言 | Java | JDK 17（AGP 8 要求） | 指导书要求 Java |
| IDE | Android Studio | 最新稳定版 | 自带模拟器、Layout Inspector、Logcat |
| 构建 | Gradle + AGP | Gradle 8.10.2 + AGP 8.7.3 | `compileSdk 35`，`minSdk 24`，`targetSdk 34`（避开 Android 15 强制 edge-to-edge） |
| UI | AppCompat + Material 3 + ViewBinding + ConstraintLayout | 最新稳定版 | 界面美观、少写 findViewById |
| 列表 | RecyclerView + ListAdapter/DiffUtil + SwipeRefreshLayout | 最新稳定版 | 指导书明确要求 RecyclerView |
| 架构 | ViewModel + LiveData + Repository（MVVM-lite） | lifecycle 2.8.x | 生命周期安全、配置变更不丢数据 |
| 网络 | Retrofit 2 + OkHttp 4 + Gson | Retrofit 2.11.0 / OkHttp 4.12.0 | REST + WebSocket 同一套 OkHttp |
| 图片 | Glide | 4.16.0 | 封面/头像加载、占位图、缓存 |
| 推流 SDK | **RootEncoder**（原 rtmp-rtsp-stream-client-java） | **2.8.2**（JitPack） | 开源、Java/Kotlin、支持 RTMP + 相机预览 + 硬件编码 |
| 拉流 SDK | **Media3 ExoPlayer**（`media3-exoplayer` + `media3-exoplayer-hls` + `media3-ui`） | 1.5.1（compileSdk 35 可用的稳定版） | 官方播放器，HLS 稳定，生命周期清晰 |
| 后端框架 | Spring Boot 3（Web + WebSocket + Validation） | 3.5.16 | 与 Java 课程一致 |
| ORM | MyBatis-Plus 或 Spring Data JPA | 最新稳定版 | 简单 CRUD；SQL 可控选 MyBatis-Plus |
| 鉴权 | jjwt 0.12.x + `spring-security-crypto`（BCrypt） | - | JWT + 密码哈希 |
| 数据库 | MySQL 8.0 | - | 指导书推荐 SQLite，但服务端用 MySQL 更合适；Android 本地只存 token |
| 流媒体 | **SRS**（Simple Realtime Server） | Docker 镜像 `ossrs/srs:6`（v6.0.48） | RTMP + HTTP-FLV + HLS + HTTP 回调 |
| 部署 | Docker + Docker Compose | - | 一条命令起 SRS/MySQL |
| 调试 | ffmpeg / ffplay、VLC、OBS、Postman/Apifox、adb logcat | - | 分层定位问题 |

### 3.4 依赖配置示例

**`settings.gradle`**（国内网络可加阿里云镜像；JitPack 必须有）：

```gradle
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        maven { url 'https://jitpack.io' }
        // 国内慢时可加：
        // maven { url 'https://maven.aliyun.com/repository/google' }
        // maven { url 'https://maven.aliyun.com/repository/public' }
    }
}
```

**`app/build.gradle`**（版本号以 Android Studio 实际能拉到的最新稳定版为准，不必死磕）：

```gradle
plugins {
    id 'com.android.application'
}

android {
    namespace 'com.example.webcast'
    compileSdk 35

    defaultConfig {
        applicationId "com.example.webcast"
        minSdk 24
        targetSdk 34   // Android 15（API 35）强制 edge-to-edge；课程演示先用 34 省去 insets 适配
        versionCode 1
        versionName "1.0"
    }

    buildFeatures {
        viewBinding true
        buildConfig true
    }

    compileOptions {
        sourceCompatibility JavaVersion.VERSION_17
        targetCompatibility JavaVersion.VERSION_17
    }
}

def media3Version = "1.5.1"   // compileSdk 35 可用的稳定版；以实际能拉到的最新稳定版为准

dependencies {
    implementation 'androidx.appcompat:appcompat:1.7.0'
    implementation 'com.google.android.material:material:1.12.0'
    implementation 'androidx.constraintlayout:constraintlayout:2.2.0'
    implementation 'androidx.recyclerview:recyclerview:1.3.2'
    implementation 'androidx.swiperefreshlayout:swiperefreshlayout:1.1.0'
    implementation 'androidx.lifecycle:lifecycle-viewmodel:2.8.7'
    implementation 'androidx.lifecycle:lifecycle-livedata:2.8.7'

    implementation 'com.squareup.retrofit2:retrofit:2.11.0'
    implementation 'com.squareup.retrofit2:converter-gson:2.11.0'
    implementation 'com.squareup.okhttp3:okhttp:4.12.0'
    implementation 'com.github.bumptech.glide:glide:4.16.0'

    // 拉流（HLS）
    implementation "androidx.media3:media3-exoplayer:$media3Version"
    implementation "androidx.media3:media3-exoplayer-hls:$media3Version"
    implementation "androidx.media3:media3-ui:$media3Version"

    // 推流（RootEncoder 2.8.2，JitPack）
    implementation 'com.github.pedroSG94.RootEncoder:library:2.8.2'
}
```

**`AndroidManifest.xml` 关键项**：

```xml
<uses-permission android:name="android.permission.INTERNET" />
<uses-permission android:name="android.permission.ACCESS_NETWORK_STATE" />
<uses-permission android:name="android.permission.CAMERA" />
<uses-permission android:name="android.permission.RECORD_AUDIO" />
<!-- 只有做“后台继续推流”才需要（课程阶段不建议做）：
<uses-permission android:name="android.permission.FOREGROUND_SERVICE" />
<uses-permission android:name="android.permission.FOREGROUND_SERVICE_CAMERA" />
<uses-permission android:name="android.permission.FOREGROUND_SERVICE_MICROPHONE" />
-->

<uses-feature android:name="android.hardware.camera" android:required="false" />
<uses-feature android:name="android.hardware.microphone" android:required="false" />

<application
    android:name=".App"
    android:usesCleartextTraffic="true">   <!-- 仅开发调试；上线改 HTTPS/WSS，或用 networkSecurityConfig 只放行开发 IP -->
    <activity android:name=".ui.watch.WatchActivity"
        android:screenOrientation="portrait"
        android:windowSoftInputMode="adjustResize" />
    <activity android:name=".ui.live.GoLiveActivity"
        android:screenOrientation="portrait" />
</application>
```

> `usesCleartextTraffic="true"` 只影响 HTTP/WS（API、WebSocket、HLS）；RTMP 不走 HTTP，不受 Android 明文策略影响。更规范的做法是 `res/xml/network_security_config.xml` 只对开发服务器 IP 放行明文。

**后端 `pom.xml` 主要依赖**：

```xml
<parent>
  <groupId>org.springframework.boot</groupId>
  <artifactId>spring-boot-starter-parent</artifactId>
  <version>3.5.16</version> <!-- 3.x 最新稳定版（骨架已按此版本编译通过） -->
</parent>
<dependencies>
  <dependency><groupId>org.springframework.boot</groupId><artifactId>spring-boot-starter-web</artifactId></dependency>
  <dependency><groupId>org.springframework.boot</groupId><artifactId>spring-boot-starter-websocket</artifactId></dependency>
  <dependency><groupId>org.springframework.boot</groupId><artifactId>spring-boot-starter-validation</artifactId></dependency>
  <dependency><groupId>com.mysql</groupId><artifactId>mysql-connector-j</artifactId><scope>runtime</scope></dependency>
  <dependency><groupId>com.baomidou</groupId><artifactId>mybatis-plus-spring-boot3-starter</artifactId><version>3.5.19</version></dependency>
  <dependency><groupId>io.jsonwebtoken</groupId><artifactId>jjwt-api</artifactId><version>0.12.6</version></dependency>
  <dependency><groupId>io.jsonwebtoken</groupId><artifactId>jjwt-impl</artifactId><version>0.12.6</version><scope>runtime</scope></dependency>
  <dependency><groupId>io.jsonwebtoken</groupId><artifactId>jjwt-jackson</artifactId><version>0.12.6</version><scope>runtime</scope></dependency>
  <dependency><groupId>org.springframework.security</groupId><artifactId>spring-security-crypto</artifactId></dependency>
</dependencies>
```

### 3.5 关键选型说明
- **RootEncoder 而不是腾讯/声网 SDK**：开源免费、无需账号/License、代码可控、支持 RTMP + 相机预览 + 硬件编码，满足“集成成熟 SDK”的要求；`GenericStream` 一套 API 同时支持 RTMP/RTSP/SRT。
- **Media3 ExoPlayer 而不是 ijkplayer**：官方维护、HLS 稳定、AndroidX、生命周期清楚；ijkplayer 年久失修，只适合做 FLV 备选。
- **HLS 为主、FLV 备选**：HLS 与 ExoPlayer 配合最稳，缺点是延迟 5–15 秒；HTTP-FLV 延迟 1–3 秒，SRS 默认开启 `http_remux` 即可输出。答辩时说明两者差异就是加分点。
- **SRS 而不是 Nginx-RTMP**：SRS 原生支持 HTTP-FLV + HLS + HTTP 回调 + HTTP API，配置和排错资料多。
- **为什么不用 WebRTC**：延迟最低但需要 UDP 端口、信令、WebRTC 播放器适配，超出课程要求，列 P1。

---

## 4. 流媒体与推拉流设计（核心）

### 4.1 地址与命名规范

| 名称 | 格式 | 示例 |
|---|---|---|
| streamName | `room_{roomId}` | `room_1001` |
| 推流地址 pushUrl | `rtmp://{MEDIA_HOST}:1935/live/{streamName}?token={pushToken}` | `rtmp://192.168.1.100:1935/live/room_1001?token=9f2c...` |
| HTTP-FLV 地址 | `http://{MEDIA_HOST}:8080/live/{streamName}.flv` | `http://192.168.1.100:8080/live/room_1001.flv` |
| HLS 地址 | `http://{MEDIA_HOST}:8080/live/{streamName}.m3u8` | `http://192.168.1.100:8080/live/room_1001.m3u8` |
| SRS HTTP API | `http://{MEDIA_HOST}:1985/api/v1/...` | 仅内网调试/运维 |

- `pushToken`：创建房间时后端生成 32 位随机十六进制字符串，存 `t_room.push_token`；**只**在主播创建房间的响应里返回。观众的房间详情接口不返回 `pushToken` 和 `pushUrl`。
- `MEDIA_HOST`：后端配置项（`app.media-host`），不要写死 `localhost`。
- 推流鉴权默认用 URL query 传 token（SRS 会把 `?token=...` 作为 `param` 字段传给 `on_publish` 回调，官方配置注释已说明）。如果个别客户端/版本对 query 解析异常，可退化为把 token 拼进 streamName 或查表，回调校验逻辑不变。

### 4.2 房间/流生命周期状态机

```text
                 POST /api/rooms
                      │
                      ▼
               ┌─────────────┐   SRS on_publish（token 校验通过）   ┌─────────────┐
               │ CREATED (0) │ ───────────────────────────────────► │  LIVE (1)   │
               │ 已创建未开播 │                                      │   直播中     │
               └──────┬──────┘                                      └──┬───────┬──┘
                      │ 30 分钟未开播（定时清理）                        │       │
                      │                                               │       │ on_unpublish（断流）
                      ▼                                               │       ▼
               ┌─────────────┐ ◄──── 宽限 10s 内无 on_publish ────────┘  ┌──────────────┐
               │ ENDED (2)   │ ◄──── 主播调用 /end 接口 ────────────────  │ 宽限等待 10s  │
               │  已结束      │                                           │ (仍为 LIVE)   │
               └─────────────┘                                           └──────┬───────┘
                                                                               │ 期间 on_publish
                                                                               └──► 回到 LIVE
```

- 房间状态**只由后端维护**；App 通过 REST 和 WebSocket 获知。
- 列表页只查询 `status = LIVE` 的房间。
- **on_unpublish 宽限 10 秒**（推荐）：弱网导致推流短暂断开时，SRS 会立刻触发 `on_unpublish`，若马上置 ENDED，RootEncoder 自动重连后的 `on_publish` 会被拒。做法：收到 `on_unpublish` 后启动 10 秒定时任务；期间若同一房间收到 `on_publish` 则取消定时任务、保持 LIVE；超时才置 ENDED。实现用 `ConcurrentHashMap<Long, ScheduledFuture<?>>` 即可。
- 结束清理：`status=ENDED`、`ended_at=now`、`viewer_count=0`，WebSocket 广播 `room_status=ended`，观看页提示“直播已结束”。

### 4.3 推流鉴权流程

1. 主播 `POST /api/rooms`（JWT，`role=1`）→ 后端插入 `t_room(status=0, stream_name="room_"+id, push_token=random32)` → 返回 `roomId/streamName/pushUrl/flvUrl/hlsUrl`。
2. App 用 `pushUrl` 调 RootEncoder `startStream(url)`。
3. SRS 收到 publish → POST 后端 `/api/srs/hooks/on_publish`，请求体含 `"app":"live"`、`"stream":"room_1001"`、`"param":"?token=9f2c..."`。
4. 后端解析 `stream` 与 `param`，查房间，校验：房间存在、token 一致、`status ∈ {CREATED, LIVE}` → 更新 `status=LIVE, started_at=now`，广播 `room_status=live` → 返回 **HTTP 200 + `{"code":0}`**。
5. 校验失败：返回 **HTTP 200 + `{"code":1}`**（SRS 认为回调失败，拒绝推流）。

> SRS 的 `http_hooks` 约定：HTTP 200 且响应为 `{"code":0}`（或纯数字 `0`）才放行，非 0 拒绝。

### 4.4 SRS 部署

**目录**：`deploy/docker-compose.yml`

```yaml
services:
  srs:
    image: ossrs/srs:6          # 或固定 v6.0.48
    container_name: srs
    restart: unless-stopped
    # 镜像默认命令加载的是 conf/docker.conf，必须指定加载挂载进去的 conf/srs.conf
    command: ["./objs/srs", "-c", "conf/srs.conf"]
    ports:
      - "1935:1935"             # RTMP
      - "8080:8080"             # HTTP-FLV / HLS
      - "127.0.0.1:1985:1985"   # HTTP API，仅本机访问
    volumes:
      - ./srs.conf:/usr/local/srs/conf/srs.conf:ro
    extra_hosts:
      - "host.docker.internal:host-gateway"   # Linux 下让容器能回调宿主机上的后端

  mysql:
    image: mysql:8.0
    container_name: webcast-mysql
    restart: unless-stopped
    # 与后端 Asia/Shanghai 时区一致，避免 CURRENT_TIMESTAMP 差 8 小时
    command: ["--default-time-zone=+08:00"]
    environment:
      TZ: Asia/Shanghai
      MYSQL_DATABASE: webcast
      MYSQL_USER: webcast
      MYSQL_PASSWORD: ${DB_PASSWORD:-change_me}
      MYSQL_ROOT_PASSWORD: ${MYSQL_ROOT_PASSWORD:-change_me_root}
    ports:
      - "127.0.0.1:3306:3306"   # 只给本机访问
    volumes:
      - ./mysql-data:/var/lib/mysql
      - ./init.sql:/docker-entrypoint-initdb.d/init.sql:ro
```

**`deploy/srs.conf`**（基于 SRS v6 配置语法）：

```conf
listen              1935;
max_connections     1000;
daemon              off;
srs_log_tank        console;

http_api {
    enabled         on;
    listen          1985;
}

http_server {
    enabled         on;
    listen          8080;
    dir             ./objs/nginx/html;
}

vhost __defaultVhost__ {
    http_hooks {
        enabled      on;
        on_publish   http://host.docker.internal:8081/api/srs/hooks/on_publish;
        on_unpublish http://host.docker.internal:8081/api/srs/hooks/on_unpublish;
    }

    http_remux {
        enabled      on;
        mount        [vhost]/[app]/[stream].flv;
    }

    hls {
        enabled          on;
        hls_fragment     2;
        hls_window       12;
        hls_path         ./objs/nginx/html;
        hls_m3u8_file    [app]/[stream].m3u8;
        hls_ts_file      [app]/[stream]-[seq].ts;
    }
}
```

**说明**：
- 如果后端也跑在同一个 compose 网络里，回调地址改成 `http://backend:8081/api/srs/hooks/on_publish`；如果后端在宿主机（IDE 里直接跑），用 `host.docker.internal` + `extra_hosts`，或者写宿主机的局域网 IP。
- 只验证媒体链路（D1，后端还没写）时，可先把 `http_hooks` 的 `enabled` 设为 `off` 或注释掉；接入后端后再打开。
- **Docker 镜像默认命令的坑**：`ossrs/srs:6` 镜像默认 CMD 是 `-c conf/docker.conf`，不是 `conf/srs.conf`。compose 里必须写 `command: ["./objs/srs", "-c", "conf/srs.conf"]`，否则挂载进去的 `srs.conf` 根本不生效（没有 `http_hooks`，HLS 配置也可能不同）。
- **MySQL 容器时区的坑**：官方 `mysql:8.0` 容器默认时区是 UTC，后端用 `Asia/Shanghai`，DB 的 `CURRENT_TIMESTAMP` 会慢 8 小时（导致 `created_at` 比后端 `LocalDateTime.now()` 早 8 小时，30 分钟僵尸房间清理会误杀刚创建的房间）。compose 里给 mysql 加 `command: ["--default-time-zone=+08:00"]` 和 `TZ: Asia/Shanghai`，同时后端创建房间时显式 `setCreatedAt(LocalDateTime.now())` 双保险。
- 不用 Docker、直接在本机跑 SRS 时，用 `deploy/srs.local.conf`（内容同上，只是回调地址写成 `http://127.0.0.1:8081/...`）。
- `hls_fragment 2` + `hls_window 12`：约 3–5 个 2 秒分片，延迟约 6–12 秒。
- 云服务器安全组/ufw 放行 `1935`、`8080`、`8081`；`1985` 不要对公网开放。
- 启动与检查：

```bash
cd deploy && docker compose up -d
docker logs -f srs            # 看 on_publish/on_unpublish 回调日志
curl http://127.0.0.1:1985/api/v1/versions
```

### 4.5 推流参数与带宽预算

| 档位 | 分辨率 | 帧率 | 视频码率 | 音频 | 适用 |
|---|---|---|---|---|---|
| 省流（推荐演示） | 360×640（竖屏） | 15 fps | 500–800 kbps | AAC 44.1 kHz 立体声 64 kbps | 弱网、手机热点、低带宽服务器 |
| 标准 | 540×960 | 20 fps | 1000–1200 kbps | AAC 64–96 kbps | 4G/Wi-Fi 良好 |
| 高清（慎用） | 720×1280 | 30 fps | 1500–2500 kbps | AAC 128 kbps | 只建议局域网演示 |

- 关键帧间隔：2 秒（`iFrameInterval = 2`），HLS 切片和首帧更快。
- 带宽估算：
  - 推流上行 ≈ 视频码率 + 音频码率 + 10% 开销（800 kbps 档 ≈ 1 Mbps）。
  - 每个 HLS/FLV 观众下行 ≈ 码率 + 10–20% 开销。
  - 例：800 kbps 流，3 Mbps 出带宽服务器最多 2–3 个观众；1 Mbps 服务器只能 1 个且会卡。
- **演示首选局域网**：电脑跑 SRS，手机开热点（电脑和测试手机连同一个热点），`MEDIA_HOST` 填电脑在该热点的 IP。校园网可能有 AP 隔离/防火墙，热点最稳。

### 4.6 主播端实现要点（RootEncoder 2.8.2）

**初始化与生命周期**（封装成 `PusherManager`，避免 Activity 里散落 SDK 调用）：

```java
public class PusherManager implements ConnectChecker {
    public interface Callback {
        void onState(String state, String msg); // CONNECTING/PUSHING/RETRYING/FAILED/STOPPED
    }

    private final GenericStream stream;
    private final SurfaceView surfaceView;
    private final Callback callback;
    private final Handler main = new Handler(Looper.getMainLooper());

    public PusherManager(Context ctx, SurfaceView surfaceView, Callback callback) {
        this.surfaceView = surfaceView;
        this.callback = callback;
        this.stream = new GenericStream(ctx.getApplicationContext(), this); // 默认 Camera2Source + MicrophoneSource
        this.stream.getStreamClient().setReTries(5);
    }

    public boolean prepare() {
        // 竖屏：width=640, height=360, rotation=90 → 输出 360x640
        boolean v = stream.prepareVideo(640, 360, 800_000, 15, 2, 90); // w,h,bitrate,fps,iFrameInterval,rotation
        boolean a = stream.prepareAudio(44100, true, 64_000, true, true); // sampleRate,stereo,bitrate,echo,noise
        return v && a;
    }

    public void startPreview() { stream.startPreview(surfaceView); }
    public void startStream(String url) { stream.startStream(url); }

    public void stop() {
        if (stream.isStreaming()) stream.stopStream();
        if (stream.isOnPreview()) stream.stopPreview();
    }

    public void release() { stream.release(); }

    @Override public void onConnectionStarted(String url) { post("CONNECTING", "正在连接服务器…"); }
    @Override public void onConnectionSuccess() { post("PUSHING", "推流中"); }
    @Override public void onConnectionFailed(String reason) {
        if (stream.getStreamClient().reTry(3000, reason, null)) {
            post("RETRYING", "连接失败，正在重连：" + reason);
        } else {
            post("FAILED", "推流失败：" + reason);
        }
    }
    @Override public void onDisconnect() { post("STOPPED", "推流已结束"); }
    @Override public void onAuthError() { post("FAILED", "推流鉴权失败（token 无效）"); }
    @Override public void onAuthSuccess() { }
    @Override public void onNewBitrate(long bitrate) { /* 可选：更新 UI 码率 */ }

    private void post(String state, String msg) { main.post(() -> callback.onState(state, msg)); }
}
```

**要点**：
- `prepare()` 必须在 `startPreview()` / `startStream()` 之前调用；推流/预览/录制中不能再 `prepare*`（会抛 `IllegalStateException`）。
- `GenericStream` 要求 API 21+，本方案 `minSdk 24` 没问题。
- 回调可能不在主线程，统一 `Handler(Looper.getMainLooper())` 切回 UI 线程。
- 结束顺序：`stopStream()` → `stopPreview()` → `release()`（在 `onDestroy` 里兜底再调一次，内部状态是幂等的）。
- 推流失败时用 `reTry(3000, reason, null)` 自动重连；重试耗尽再展示失败 UI。是否重连由 `onConnectionFailed` 的返回值决定。
- 竖屏直播 `rotation=90`；预览方向不对时先检查 `prepareVideo` 的 rotation 与 SurfaceView 尺寸。

### 4.7 观众端实现要点（Media3 ExoPlayer）

```java
public class PlayerManager {
    private final ExoPlayer player;

    public PlayerManager(Context ctx, PlayerView playerView, Player.Listener listener) {
        player = new ExoPlayer.Builder(ctx).build();
        player.addListener(listener);
        playerView.setPlayer(player);
    }

    public void play(String url) {               // 传入 hlsUrl
        player.setMediaItem(MediaItem.fromUri(url));
        player.setPlayWhenReady(true);
        player.prepare();
    }

    public void stop() {
        player.setPlayWhenReady(false);
        player.stop();
    }

    public void release() {
        player.release();                         // 必须在页面销毁时调用
    }
}
```

**页面中的生命周期**：

```java
@Override protected void onStart() {
    super.onStart();
    if (player == null && hlsUrl != null) {
        player = new PlayerManager(this, binding.playerView, playerListener);
        player.play(hlsUrl);
    }
}

@Override protected void onStop() {
    super.onStop();
    if (player != null) { player.release(); player = null; }
    binding.playerView.setPlayer(null);
}
```

**错误处理**：

```java
Player.Listener listener = new Player.Listener() {
    @Override public void onPlaybackStateChanged(int state) {
        if (state == Player.STATE_READY) hideLoading();
    }
    @Override public void onPlayerError(PlaybackException error) {
        showError("播放失败：" + error.getErrorCodeName(), /*retry=*/true);
    }
};
```

- 进入页面先显示 loading；`STATE_READY` 后隐藏。
- 房间不存在/已结束（接口返回 40402/40901）：显示提示 + 返回按钮，不创建播放器。
- 拉流 404/超时（常见于刚开播 HLS 还没有分片）：最多自动重试 3 次（间隔 2 秒），再失败给「重试」按钮。
- 退出页面（`onStop`/`onDestroy`）必须 `release()`，否则会继续解码/出声、浪费流量。
- 直播 HLS 无需手动 `seekTo`，ExoPlayer 会自动贴直播边缘；`PlayerView` 可隐藏进度条或设 `useController` 视需要。

### 4.8 HLS vs HTTP-FLV vs WebRTC

| 协议 | 延迟 | 优点 | 缺点 | 本项目定位 |
|---|---|---|---|---|
| HLS | 6–15 s | ExoPlayer 原生支持、最稳、穿透性好（HTTP） | 延迟高；开播后要等首个分片 | **默认拉流方案** |
| HTTP-FLV | 1–3 s | 延迟低、SRS 默认开启 `http_remux` 就有 | 需要 FLV 播放器；Media3 可用 `ProgressiveMediaSource` + `FlvExtractor` 尝试，但直播 FLV 兼容性需自测 | 可选加分项（对比延迟） |
| WebRTC | < 1 s | 超低延迟 | 需 UDP 8000、信令、播放器适配 | 不做（P1） |

> 答辩提醒：不要拿“弹幕与画面严格同步”当验收点。HLS 延迟 6–15 秒，弹幕是实时的，两者本来就不在同一时间轴上。

### 4.9 备选：腾讯云 TUILiveKit / AtomicXCore 接入要点（方案 B）

如果老师明确要求用腾讯云直播 SDK，按官方文档走以下路线（2026-12 查证，具体以官方最新文档为准）：

1. **开通服务**：TUILiveKit 基于腾讯云 **即时通信 IM + 实时音视频 TRTC** 两项 PaaS 服务。需要腾讯云账号、实名认证，开通 IM 和 TRTC，创建 **SDKAppID**。每个 SDKAppID 有在线直播体验版 **7 天**（可体验 2 次，具体次数以官方“开通服务”文档为准），到期需购买正式版。
2. **两种接入方式**：
   - **含 UI 组件库（TUILiveKit）**：从 GitHub 下载/克隆示例，把 `live-v2/tuilivekit` 模块目录拷贝到工程根目录（与 `app` 同级），在 `settings.gradle` 注册 `project(":tuilivekit").projectDir = File(settingsDir, "tuilivekit")`，配置 JitPack 仓库，在 `app/build.gradle` 添加依赖；按文档初始化 SDKAppID。含推流、观看、连麦、弹幕、送礼、房间管理等现成 UI。
   - **无 UI（AtomicXCore 核心层）**：需要自定义 UI 时用。主播端创建 `AtomicLiveView` 并指定 `AtomicLiveViewType.PUSH_VIEW` 作为推流视图；观众端用对应的拉流视图/核心 API；自定义页面、列表、弹幕都自己写。
3. **与本题要求的匹配度**：TUILiveKit 的底层是 IM + TRTC（RTC 链路），**不是**指导书写的“RTMP 推流 + HTTP-FLV/HLS 拉流”。如果老师同时要求 RTMP/FLV/HLS，需要另外开通腾讯云**云直播 CSS** 并用旧版 MLVB SDK（`TXLivePusher` / `TXLivePlayer`）——注意新版 SDK 已升级为 TUILiveKit，旧版文档在“升级前旧版”入口。选方案 B 前先确认老师要求。
4. **风险**：体验期短（7 天）、依赖外网与账号、计费不透明、黑盒多不利于讲链路。**务必提前录演示视频**。

### 4.10 用 ffmpeg/ffplay 自测媒体链路

**模拟主播推流**（不依赖 App，D1 就能验证 SRS；若开了 `http_hooks`，需先通过 `POST /api/rooms` 拿到带 token 的 pushUrl）：

```bash
ffmpeg -re \
  -f lavfi -i testsrc2=size=640x360:rate=15 \
  -f lavfi -i sine=frequency=440:sample_rate=44100 \
  -c:v libx264 -preset veryfast -tune zerolatency -pix_fmt yuv420p \
  -b:v 600k -g 30 -c:a aac -b:a 64k \
  -f flv "rtmp://192.168.1.100:1935/live/room_1?token=xxxx"
```

**拉流验证**：

```bash
ffplay http://192.168.1.100:8080/live/room_1.flv      # 低延迟（1-3s）
ffplay http://192.168.1.100:8080/live/room_1.m3u8     # HLS（6-15s）
```

**用 OBS 模拟主播**（可选）：OBS 设置 → 推流 → 自定义服务，服务器填 `rtmp://IP:1935/live/`，串流密钥填 `room_1?token=xxxx`。

**判断问题在哪一层**：
- ffplay 能播、App 不能播 → 问题在 App（播放器/URL/网络配置/明文策略）。
- ffplay 也不能播 → 问题在 SRS/推流端（看 `docker logs srs`、`curl` SRS API、防火墙）。
- ffmpeg 推流失败 → 看 SRS 回调是否拒绝（token/后端不可达）或端口不通。

---

## 5. 业务后端设计

### 5.1 架构与模块

单体 Spring Boot 应用（端口 **8081**），包结构：

```text
server/src/main/java/com/example/webcast/
├── WebcastApplication.java
├── config/
│   ├── WebMvcConfig.java          # JWT 拦截器注册
│   ├── WebSocketConfig.java       # 注册 /ws/live 与 HandshakeInterceptor
│   └── GlobalExceptionHandler.java
├── controller/
│   ├── AuthController.java
│   ├── RoomController.java
│   └── SrsHookController.java
├── ws/
│   ├── LiveWsHandler.java         # 连接管理、弹幕广播、人数统计
│   └── AuthHandshakeInterceptor.java
├── service/
│   ├── AuthService.java
│   ├── RoomService.java           # 状态机、SRS 回调、宽限定时器
│   └── DanmakuService.java
├── mapper/  (或 repository/)
│   ├── UserMapper.java
│   ├── RoomMapper.java
│   └── DanmakuMapper.java
├── model/  entity / dto / vo
└── util/  JwtUtil.java, IdUtil.java
```

### 5.2 数据库设计（概念模型 → 逻辑模型）

**实体关系（E-R 概念）**：

```text
  ┌────────┐ 1      N ┌────────┐ 1      N ┌──────────┐
  │ 用户    │──────────│ 房间    │──────────│ 弹幕      │
  │ t_user │  创建/主播 │ t_room │  包含     │ t_danmaku│
  └────────┘          └────────┘          └──────────┘
       │ 1                                    │ N
       └──────────────── 发送 ────────────────┘
```

**DDL（`deploy/init.sql`）**：

```sql
CREATE TABLE t_user (
  id            BIGINT       NOT NULL AUTO_INCREMENT,
  username      VARCHAR(32)  NOT NULL,
  password_hash VARCHAR(100) NOT NULL,              -- BCrypt
  nickname      VARCHAR(32)  NOT NULL,
  avatar_url    VARCHAR(255) NOT NULL DEFAULT '',
  role          TINYINT      NOT NULL DEFAULT 0,    -- 0=观众 1=主播
  created_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_username (username)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE t_room (
  id           BIGINT       NOT NULL AUTO_INCREMENT,
  anchor_id    BIGINT       NOT NULL,
  title        VARCHAR(64)  NOT NULL,
  cover_url    VARCHAR(255) NOT NULL DEFAULT '',
  stream_name  VARCHAR(64)  NOT NULL,               -- room_{id}
  push_token   CHAR(32)     NOT NULL,               -- 推流鉴权
  status       TINYINT      NOT NULL DEFAULT 0,     -- 0=已创建 1=直播中 2=已结束
  viewer_count INT          NOT NULL DEFAULT 0,
  created_at   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  started_at   DATETIME     NULL,
  ended_at     DATETIME     NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_stream_name (stream_name),
  KEY idx_status_created (status, created_at),
  KEY idx_anchor (anchor_id),
  CONSTRAINT fk_room_anchor FOREIGN KEY (anchor_id) REFERENCES t_user(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE t_danmaku (
  id         BIGINT       NOT NULL AUTO_INCREMENT,
  room_id    BIGINT       NOT NULL,
  user_id    BIGINT       NOT NULL,
  nickname   VARCHAR(32)  NOT NULL,                 -- 发送时昵称快照
  role       TINYINT      NOT NULL DEFAULT 0,       -- 发送时身份：0=观众 1=主播（按房间判断）
  content    VARCHAR(100) NOT NULL,
  created_at DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  KEY idx_room_id (room_id, id),
  CONSTRAINT fk_danmaku_room FOREIGN KEY (room_id) REFERENCES t_room(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 可选（P1 礼物）
CREATE TABLE t_gift_record (
  id         BIGINT      NOT NULL AUTO_INCREMENT,
  room_id    BIGINT      NOT NULL,
  user_id    BIGINT      NOT NULL,
  gift_name  VARCHAR(32) NOT NULL,
  gift_count INT         NOT NULL DEFAULT 1,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  KEY idx_room (room_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
```

**演示账号**：启动时用 `CommandLineRunner` 插入（密码用 BCrypt 生成，不要明文存库）：`anchor01/123456`（role=1）、`viewer01/123456`（role=0）。

### 5.3 REST API

统一响应：`{"code":0,"msg":"ok","data":...}`；鉴权头：`Authorization: Bearer <jwt>`。

| 方法 | 路径 | 鉴权 | 请求体/参数 | 响应 data | 说明 |
|---|---|---|---|---|---|
| POST | `/api/auth/register` | 否 | `{username,password,nickname,role?}` | `{token,user}` | 用户名唯一；密码 BCrypt；role 默认 0 |
| POST | `/api/auth/login` | 否 | `{username,password}` | `{token,user}` | JWT 有效期 7 天 |
| GET | `/api/users/me` | 是 | - | `User` | 校验 token、恢复登录态 |
| GET | `/api/rooms?status=live&page=1&size=20` | 是 | 分页参数 | `{list:[RoomItem],total,page,size}` | 只返回 LIVE；`RoomItem` 含 id、title、coverUrl、anchorId、anchorNickname、anchorAvatar、viewerCount、status |
| POST | `/api/rooms` | 是（role=1） | `{title,coverUrl?}` | `{roomId,streamName,pushUrl,flvUrl,hlsUrl}` | 创建 room(status=0)，生成 pushToken；title 1–64 字 |
| GET | `/api/rooms/{id}` | 是 | - | `RoomDetail` | 含 anchor 信息、status、viewerCount、hlsUrl、flvUrl；**不含 pushUrl/pushToken** |
| POST | `/api/rooms/{id}/end` | 是（仅房主） | - | `{}` | 幂等；置 ENDED，广播 room_status |
| GET | `/api/rooms/{id}/danmaku?limit=50&afterId=0` | 是 | - | `[Danmaku]` | 历史消息；`afterId` 用于断线补齐/轮询兜底 |
| POST | `/api/rooms/{id}/danmaku` | 是 | `{content}` | `Danmaku` | 可选：轮询模式下的发送兜底（WS 不可用时） |
| POST | `/api/srs/hooks/on_publish` | SRS 内网 | SRS 回调 JSON | `{"code":0}` | 校验 token；status→LIVE |
| POST | `/api/srs/hooks/on_unpublish` | SRS 内网 | SRS 回调 JSON | `{"code":0}` | 启动 10s 宽限定时器，超时置 ENDED |

**示例**：

```json
// POST /api/auth/login 响应
{"code":0,"msg":"ok","data":{
  "token":"eyJhbGciOiJIUzI1NiJ9...",
  "user":{"id":2,"username":"viewer01","nickname":"观众一号","avatarUrl":"","role":0}
}}

// GET /api/rooms?status=live 响应
{"code":0,"msg":"ok","data":{"total":1,"page":1,"size":20,"list":[
  {"id":1001,"title":"今晚聊聊天","coverUrl":"","anchorId":1,"anchorNickname":"主播一号",
   "anchorAvatar":"","viewerCount":3,"status":1}
]}}

// POST /api/rooms 响应
{"code":0,"msg":"ok","data":{
  "roomId":1001,"streamName":"room_1001",
  "pushUrl":"rtmp://192.168.1.100:1935/live/room_1001?token=9f2c...",
  "flvUrl":"http://192.168.1.100:8080/live/room_1001.flv",
  "hlsUrl":"http://192.168.1.100:8080/live/room_1001.m3u8"
}}
```

**错误码**：

| code | 含义 |
|---|---|
| 0 | 成功 |
| 40001 | 参数错误（缺字段、标题超长等） |
| 40101 | 未登录 / token 失效 |
| 40301 | 无权限（非主播开播、非房主结束房间） |
| 40401 | 用户不存在 |
| 40402 | 房间不存在 |
| 40901 | 房间已结束 |
| 42901 | 请求过于频繁（弹幕限流） |
| 50000 | 服务器内部错误 |

### 5.4 WebSocket 协议（弹幕 / 人数 / 房间状态）

- **连接地址**：`ws://{API_HOST}:8081/ws/live?token={jwt}&roomId={roomId}`（token 做 URL 编码；上线用 `wss://`）。
- **握手鉴权**：`AuthHandshakeInterceptor` 解析 query，校验 JWT 与房间存在，把 `userId`、`roomId` 放入 session attributes；失败拒绝握手（HTTP 401/403）。
- **连接生命周期**：进入观看页建立连接；退出页面 `close(1000, "leave")`；主播开播页也可连同一个 WS 接收弹幕（服务端按 `userId == anchor_id` 识别身份，且不计入观看人数）。

**消息格式**（统一 `{"type": "...", "data": {...}}`）：

| 方向 | type | data | 说明 |
|---|---|---|---|
| 客户端 → 服务端 | `danmaku` | `{"content":"主播好！"}` | 发送弹幕（1–50 字） |
| 服务端 → 客户端 | `danmaku` | `{"id":88,"roomId":1001,"userId":2,"nickname":"观众一号","role":0,"content":"主播好！","ts":1797312345678}` | 广播给房间内所有连接（含发送者，保证顺序一致） |
| 服务端 → 客户端 | `viewer_count` | `{"count":3}` | 在线人数变化时广播 |
| 服务端 → 客户端 | `room_status` | `{"status":2}` | 开播/结束广播；status=2 时客户端提示“直播已结束”并停止拉流 |
| 服务端 → 客户端 | `error` | `{"code":42901,"msg":"发送太快了"}` | 仅发给触发者 |

**服务端处理规则**：
1. 校验内容：`trim()` 后 1–50 字符；拒绝空消息；可选敏感词替换为 `***`。
2. 限流：同一用户最小发送间隔 500 ms（内存 `Map<Long, Long> lastSendAt`），超限回 `error 42901`。
3. 身份：`role = (userId == room.anchorId) ? 1 : 0`（按房间判断）。
4. 落库 `t_danmaku`，拿到自增 `id`，再广播；`ts` 用服务器时间。
5. 在线人数：每个房间维护 `Map<Long /*roomId*/, Map<String /*sessionId*/, Long /*userId*/>>`；去重用户（同一用户多端只算 1），排除主播；连接/断开时重新计算并广播 `viewer_count`，同时更新 `t_room.viewer_count`。
6. 广播时注意线程安全：`ConcurrentHashMap<Long, Set<WebSocketSession>>`；发送失败（session 已关闭）要移除，避免泄漏。
7. 心跳：客户端 OkHttp 设置 `pingInterval(30, SECONDS)`（协议层 ping/pong，Tomcat 自动回应）；也可加应用层 `{"type":"ping"}` → `{"type":"pong"}`。服务端空闲超时断开由容器/业务定时任务处理。

**客户端重连**：断线后指数退避（1s、2s、4s、8s…最大 30s）；重连成功后调 `GET /api/rooms/{id}/danmaku?afterId={lastId}` 补齐断线期间的弹幕。

### 5.5 SRS 回调接口

SRS 发来的 JSON（节选字段）：

```json
{
  "action": "on_publish",
  "client_id": "9308h583",
  "ip": "192.168.1.50",
  "vhost": "__defaultVhost__",
  "app": "live",
  "stream": "room_1001",
  "param": "?token=9f2c...",
  "stream_url": "192.168.1.100/live/room_1001",
  "stream_id": "vid-124q9y3"
}
```

**后端处理逻辑**：

```java
@PostMapping("/api/srs/hooks/on_publish")
public Map<String, Object> onPublish(@RequestBody Map<String, Object> body) {
    String app = (String) body.get("app");
    String stream = (String) body.get("stream");   // room_1001
    String param = (String) body.get("param");     // ?token=9f2c...
    if (!"live".equals(app) || stream == null || !stream.startsWith("room_")) {
        return Map.of("code", 1);
    }
    long roomId = Long.parseLong(stream.substring("room_".length()));
    String token = parseQueryParam(param, "token");
    boolean ok = roomService.onPublish(roomId, token);  // 校验 token、状态 CREATED/LIVE；置 LIVE；取消宽限定时器；广播
    return Map.of("code", ok ? 0 : 1);                  // HTTP 200 + JSON
}
```

- `on_unpublish`：解析 `stream`，调用 `roomService.onUnpublish(roomId)`：若房间当前 LIVE，启动 10 秒定时器；10 秒后仍为 LIVE 则置 ENDED、`viewer_count=0`、广播 `room_status=2`。若期间收到 `on_publish`，取消定时器。
- 幂等：重复回调直接返回 `{"code":0}`，不报错。
- 回调来源校验（可选）：只允许 SRS 主机 IP 访问 `/api/srs/hooks/**`（防火墙或拦截器），因为 SRS 回调没有 JWT。
- 定时兜底任务（`@Scheduled(fixedDelay = 60_000)`）：`CREATED` 超过 30 分钟 → ENDED；`LIVE` 但 SRS 已无该流（可查 `GET http://MEDIA_HOST:1985/api/v1/streams`）→ ENDED。

### 5.6 状态一致性与并发

| 问题 | 处理 |
|---|---|
| `on_unpublish` 与主播 `/end` 并发 | 状态更新用条件更新 `UPDATE t_room SET status=2 ... WHERE id=? AND status IN (0,1)`；幂等 |
| 推流短暂断开误杀房间 | `on_unpublish` 10 秒宽限 + 定时器可取消（4.2） |
| 同一用户多端进入房间 | 人数按 `userId` 去重（排除主播）；session 断开时仅当该用户无其他 session 才减 1 |
| App 崩溃未调离开接口 | WebSocket 断开自动清理（`afterConnectionClosed`）；人数以 WS 连接为准 |
| 服务重启内存计数丢失 | 启动时把 `status=LIVE` 房间的 `viewer_count` 清零（或保留 DB 值，等待新连接刷新） |
| 房间已结束仍有人拉流 | HLS 分片文件可能残留；观看页以接口 `status` + WS `room_status` 为准，结束后提示并停止播放 |
| 弹幕顺序 | 以数据库自增 `id` 为准；客户端按 `id` 去重/排序 |

### 5.7 安全设计

- **密码**：BCrypt 哈希（`BCryptPasswordEncoder`），不存明文、不返回给前端。
- **JWT**：HMAC-SHA256，secret 来自环境变量 `JWT_SECRET`，过期时间 7 天；拦截器校验 `Authorization: Bearer`。
- **推流鉴权**：随机 `pushToken` + SRS `on_publish` 校验，防止别人向 `live/room_1001` 推流冒充；`pushToken` 不出现在观众接口里。
- **权限校验**：`POST /api/rooms` 校验 `role=1`；`/end` 校验 `room.anchor_id == currentUserId`。
- **输入校验**：标题 1–64 字、弹幕 1–50 字、用户名 3–32 位；SQL 用参数化（MyBatis `#{}` / JPA），防注入。
- **限流**：弹幕 500 ms/条；登录失败可加简单内存计数（可选）。
- **敏感信息**：数据库密码、JWT secret、服务器地址不进仓库；`.gitignore` 加 `local.properties`、`.env`、`*.jks`、`*.keystore`、`build/`、`.idea/`、`mysql-data/`；提供 `.env.example` 模板。
- **生产合规说明**（报告里写一句即可）：正式直播需实名认证、内容审核、HTTPS/WSS、日志留存；课程 demo 只做基础限流与敏感词。

### 5.8 配置示例（敏感信息走环境变量）

`server/src/main/resources/application.yml`：

```yaml
server:
  port: 8081

spring:
  datasource:
    url: jdbc:mysql://127.0.0.1:3306/webcast?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai
    username: ${DB_USER:webcast}
    password: ${DB_PASSWORD:change_me}
  jackson:
    time-zone: Asia/Shanghai

app:
  jwt-secret: ${JWT_SECRET:dev-only-change-me-please}
  jwt-expire-hours: 168
  media-host: ${MEDIA_HOST:192.168.1.100}   # 手机能访问到的服务器 IP/域名
  srs-rtmp-port: 1935
  srs-http-port: 8080
```

Android 端地址放 `local.properties`（不进 git），构建时写入 `BuildConfig`：

```properties
# local.properties（不提交）
API_BASE_URL=http://192.168.1.100:8081/
WS_BASE_URL=ws://192.168.1.100:8081/
```

```gradle
// app/build.gradle 中读取 local.properties
def localProps = new Properties()
def lp = rootProject.file('local.properties')
if (lp.exists()) localProps.load(new FileInputStream(lp))
def apiBase = localProps.getProperty('API_BASE_URL', 'http://10.0.2.2:8081/') // 模拟器用 10.0.2.2 访问宿主机
buildConfigField "String", "API_BASE_URL", "\"${apiBase}\""
```

---

## 6. Android 客户端架构设计

### 6.1 工程结构与包结构

```text
android/app/src/main/java/com/example/webcast/
├── App.java                          # Application：初始化 OkHttp/Retrofit 单例
├── ui/
│   ├── login/
│   │   ├── LoginActivity.java
│   │   └── RegisterActivity.java
│   ├── home/
│   │   ├── HomeActivity.java         # 顶栏（开播/退出）+ RoomListFragment
│   │   ├── RoomListFragment.java
│   │   └── RoomAdapter.java          # ListAdapter + DiffUtil
│   ├── live/
│   │   └── GoLiveActivity.java       # 主播：创建房间、预览、推流、状态、结束
│   ├── watch/
│   │   ├── WatchActivity.java        # 观众：播放器 + 弹幕 + 人数 + 状态
│   │   └── DanmakuAdapter.java
│   └── widget/
│       └── DanmakuOverlayView.java   # 可选：自定义浮层弹幕
├── data/
│   ├── api/
│   │   ├── ApiClient.java            # Retrofit + OkHttp + AuthInterceptor
│   │   └── ApiService.java
│   ├── model/
│   │   ├── ApiResponse.java, User.java, Room.java, RoomDetail.java
│   │   ├── Danmaku.java, LoginResp.java, CreateRoomResp.java
│   │   └── WsMessage.java
│   ├── repo/
│   │   ├── AuthRepository.java
│   │   └── RoomRepository.java
│   └── local/
│       └── TokenStore.java           # SharedPreferences 存 token + user
├── ws/
│   └── DanmakuSocketClient.java      # OkHttp WebSocket + 重连 + 心跳
├── media/
│   ├── PusherManager.java            # RootEncoder 封装
│   └── PlayerManager.java            # Media3 ExoPlayer 封装
└── util/
    ├── PermissionHelper.java
    └── UiUtil.java
```

### 6.2 页面清单与原型

| 页面 | 类型 | 主要内容 |
|---|---|---|
| 登录页 | Activity | 用户名、密码、登录按钮、去注册、演示账号提示 |
| 注册页 | Activity | 用户名、密码、昵称、`我是主播` 复选框、注册按钮 |
| 首页/列表 | Activity + Fragment | 顶栏（标题、当前昵称/角色、「开播」按钮（仅主播可见）、退出）；RecyclerView；下拉刷新；空/错误态 |
| 主播开播页 | Activity | 标题输入框、创建房间按钮、SurfaceView 预览、状态条、开始/结束推流按钮、计时/码率（可选） |
| 观众观看页 | Activity | 顶部返回 + 标题 + 主播名 + 人数；中间 PlayerView（或全屏）；底部弹幕列表浮层 + 输入框 + 发送；错误/重试/已结束遮罩 |
| （可选）我的/历史 | Activity | 我的直播记录、回放（P1） |

**线框示意**：

```text
登录页                      列表页                         开播页
┌─────────────────┐        ┌─────────────────┐            ┌─────────────────┐
│      直播 APP    │        │ 直播广场   [开播] │            │ ← 开播           │
│                 │        ├─────────────────┤            ├─────────────────┤
│ 用户名 [_______] │        │┌───────────────┐│            │ 标题 [_________] │
│ 密码   [_______] │        ││  封面图  LIVE  ││            │ [创建房间]       │
│                 │        ││ 标题          ││            ├─────────────────┤
│ [   登  录   ]   │        ││ ●主播 头像 3人 ││            │                 │
│   没有账号？注册  │        │└───────────────┘│            │   SurfaceView   │
└─────────────────┘        │┌───────────────┐│            │   本地预览       │
                           ││  ...          ││            │                 │
                           └─────────────────┘            ├─────────────────┤
                                                          │ 状态：推流中 00:12│
                                                          │ [  结束直播  ]   │
                                                          └─────────────────┘

观看页
┌──────────────────────────────┐
│ ← 标题      主播名 · 3人观看   │
├──────────────────────────────┤
│                              │
│        PlayerView 视频        │
│                              │
│   弹幕浮层（视频之上）          │
├──────────────────────────────┤
│ 观众A：主播好！               │
│ 主播B [主播]：欢迎            │
│ 观众C：666                   │
├──────────────────────────────┤
│ [输入弹幕……      ] [发送]     │
└──────────────────────────────┘
```

### 6.3 分层与线程模型

- **UI 层**（Activity/Fragment）：只做展示与交互，观察 `ViewModel.getLiveData()`。
- **ViewModel**：持有页面状态（loading/error/list/roomState），调用 Repository；配置变更不丢数据。
- **Repository**：调用 `ApiService`（Retrofit `enqueue`，回调在主线程）；WebSocket 事件转成 `LiveData`。
- **线程规则**：
  - Retrofit `enqueue` 回调在主线程，可直接更新 UI。
  - OkHttp WebSocket 回调在 OkHttp 线程 → `Handler(Looper.getMainLooper()).post(...)` 或 `LiveData.postValue(...)`。
  - RootEncoder `ConnectChecker` 回调可能在工作线程 → 统一 post 到主线程。
  - ExoPlayer 创建/操作必须在主线程（或带 Looper 的线程）。
  - 任何文件/SharedPreferences 大量读写放后台线程（`Executors.newSingleThreadExecutor()`）；token 读写很小，可直接用 `apply()`。

### 6.4 登录与用户状态

- `TokenStore`：`SharedPreferences` 保存 `token`、`user`（id、nickname、role）。
- `AuthInterceptor`：有 token 时自动加 `Authorization: Bearer xxx`。
- 401 处理：`Authenticator` 或统一响应判断 → 清 token → 跳登录页。
- 启动流程：`Splash`/`LoginActivity` 检查 token → 调 `GET /api/users/me` → 有效进首页，无效留登录页。
- 角色：注册时可选「我是主播」；首页「开播」按钮按 `user.role == 1` 显示/启用；**后端仍要校验**（前端隐藏不是安全措施）。

### 6.5 直播间列表页实现细节

- `HomeActivity` 顶栏：标题、当前用户昵称、`开播` 按钮（主播可见）、`退出登录`。
- `RoomListFragment`：`SwipeRefreshLayout` + `RecyclerView`（`LinearLayoutManager`）+ `RoomAdapter`。
- `RoomAdapter extends ListAdapter<Room, VH>` + `DiffUtil.ItemCallback`：`areItemsTheSame` 比 `id`，`areContentsTheSame` 比 `title/viewerCount/coverUrl/status`（人数变化才刷新该条）。
- 图片：Glide 加载 `coverUrl`/`anchorAvatar`，设置 `placeholder`/`error` 为本地默认图（**不依赖外网图片**，防止演示时加载失败）。
- 空状态/错误状态：用 `TextView` 或 `EmptyView` 切换；错误态给「重试」按钮。
- 人数刷新：`onResume` 下拉刷新即可；想更实时可每 5 秒轮询列表接口，或在列表页也连一个全局 WS（不必要，课程用下拉刷新足够）。
- 点击条目：`startActivity(WatchActivity.newIntent(this, room.id))`。

**Adapter 骨架**：

```java
public class RoomAdapter extends ListAdapter<Room, RoomAdapter.VH> {
    public interface OnItemClick { void onClick(Room room); }

    private static final DiffUtil.ItemCallback<Room> DIFF = new DiffUtil.ItemCallback<Room>() {
        @Override public boolean areItemsTheSame(Room a, Room b) { return a.id == b.id; }
        @Override public boolean areContentsTheSame(Room a, Room b) {
            return a.viewerCount == b.viewerCount
                && Objects.equals(a.title, b.title)
                && Objects.equals(a.coverUrl, b.coverUrl);
        }
    };

    private final OnItemClick onClick;
    public RoomAdapter(OnItemClick onClick) { super(DIFF); this.onClick = onClick; }

    @Override public VH onCreateViewHolder(ViewGroup parent, int viewType) {
        RoomItemBinding b = RoomItemBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false);
        return new VH(b);
    }

    @Override public void onBindViewHolder(VH holder, int position) {
        Room r = getItem(position);
        holder.b.tvTitle.setText(r.title);
        holder.b.tvAnchor.setText(r.anchorNickname);
        holder.b.tvViewers.setText(r.viewerCount + " 人观看");
        Glide.with(holder.b.ivCover).load(r.coverUrl)
             .placeholder(R.drawable.bg_cover_placeholder)
             .error(R.drawable.bg_cover_placeholder)
             .into(holder.b.ivCover);
        Glide.with(holder.b.ivAvatar).load(r.anchorAvatar)
             .placeholder(R.drawable.ic_avatar_default)
             .error(R.drawable.ic_avatar_default)
             .circleCrop()
             .into(holder.b.ivAvatar);
        holder.itemView.setOnClickListener(v -> onClick.onClick(r));
    }

    static class VH extends RecyclerView.ViewHolder {
        final RoomItemBinding b;
        VH(RoomItemBinding b) { super(b.getRoot()); this.b = b; }
    }
}
```

### 6.6 主播开播页实现细节

**流程状态机**：

```text
IDLE（输入标题）
  │ 点「创建房间」→ POST /api/rooms 成功
  ▼
CREATED（已拿到 pushUrl，未预览）
  │ 申请 CAMERA + RECORD_AUDIO 权限
  ├─ 拒绝/永久拒绝 → 提示 + 跳设置，停留 CREATED
  ▼
PREVIEWING（SurfaceView 预览中，prepareVideo/prepareAudio 已成功）
  │ 点「开始推流」→ stream.startStream(pushUrl)
  ▼
PUSHING（onConnectionSuccess）
  │ onConnectionFailed 且可重试 → RETRYING（reTry）
  │ 重试耗尽 → FAILED（可点「重新开始」或结束）
  │ 点「结束直播」→ stopStream/stopPreview/release + POST /end
  ▼
ENDED → finish()
```

**权限申请（Java）**：

```java
private final ActivityResultLauncher<String[]> permLauncher =
    registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), result -> {
        boolean cam = Boolean.TRUE.equals(result.get(Manifest.permission.CAMERA));
        boolean mic = Boolean.TRUE.equals(result.get(Manifest.permission.RECORD_AUDIO));
        if (cam && mic) {
            startPreviewAndPrepare();
        } else {
            boolean never = !shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)
                         || !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO);
            showPermissionDeniedUi(never); // 说明用途；永久拒绝时引导去应用设置
        }
    });

private void requestPermissions() {
    permLauncher.launch(new String[]{
        Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO
    });
}
```

**页面生命周期与资源释放**：

- `onCreate`：绑定 ViewBinding；读取标题；「创建房间」调接口拿 `pushUrl`。
- 预览：`SurfaceHolder.Callback.surfaceCreated` 时 `pusher.startPreview()`；`surfaceDestroyed` 时如果还在预览/推流先停。
- `onStop`：**停止推流并提示**（课程阶段不后台推流；否则 Android 9+ 后台访问相机/麦克风会被系统掐断，Android 14 还需前台服务类型声明）。也可以在 `onStop` 时弹确认框，用户取消则留在页面。
- `onDestroy`：`pusher.stop(); pusher.release();`（幂等）；若房间还在 LIVE 且不是正常结束，尝试调 `POST /api/rooms/{id}/end`（用 `OkHttp` 同步/异步发一次，失败也没关系，SRS `on_unpublish` 会兜底）。
- 返回键：推流中返回 → `AlertDialog` 确认「结束直播？」。
- 屏幕常亮：`GoLiveActivity.onCreate` 里 `getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)`（Manifest 没有 keepScreenOn 属性，别写错）。
- 预览时序：权限回调成功后再 `pusher.prepare()` → `pusher.startPreview()`；`SurfaceHolder.Callback.surfaceCreated` 里只有在已授权且已 prepare 时才调用 `startPreview()`，避免权限还没同意就启动相机。
- 状态 UI：状态文字 + 颜色（准备中灰、推流中绿、重连中橙、失败红、已结束灰）；显示已直播时长（`Handler` 每秒更新，`onDestroy` removeCallbacks）。

### 6.7 观众观看页实现细节

**进入流程**：
1. 收到 `roomId` → 显示 loading。
2. `GET /api/rooms/{id}`：404/409 → 显示“房间不存在/直播已结束” + 返回；`status != LIVE` → 同样处理。
3. 拿到 `hlsUrl` → `PlayerManager.play(hlsUrl)`；同时建立弹幕 WebSocket（5.4）。
4. 拉历史弹幕：`GET /api/rooms/{id}/danmaku?limit=50` → 填充 `DanmakuAdapter`。
5. 播放器 `STATE_READY` → 隐藏 loading；`onPlayerError` → 显示错误 + 重试（最多自动重试 3 次，间隔 2s，之后手动重试）。
6. WS 收到 `room_status=2` → 弹「直播已结束」→ 停止播放（可选 2 秒后自动退出）。
7. 退出/`onStop` → `player.release()`、`wsClient.close()`、移除所有 Handler 回调。

**页面布局要点**：
- 根布局用 `ConstraintLayout`：顶部信息栏、`PlayerView`（16:9 或适配竖屏全屏）、底部弹幕区 + 输入框。
- 弹幕列表高度固定（如 180dp），半透明背景，`clipToPadding=false`，不遮挡输入框和退出按钮。
- 输入框使用 `EditText`（`imeOptions=actionSend`、`maxLength=50`）；软键盘 `adjustResize`，发送后清空。
- 点击视频区域可切换显示/隐藏控制器（可选）；退出按钮常驻。
- 直播结束/错误遮罩层：居中提示 + 「重试/返回」按钮，避免白屏。

### 6.8 弹幕模块

**客户端 WebSocket 封装**（OkHttp）：

```java
public class DanmakuSocketClient {
    public interface Listener {
        void onOpen();
        void onClosed();
        void onDanmaku(Danmaku d);
        void onViewerCount(int count);
        void onRoomStatus(int status);
    }

    private final OkHttpClient client = new OkHttpClient.Builder()
            .pingInterval(30, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build();
    private final String wsUrl;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private WebSocket ws;
    private boolean closedByUser;
    private int retry;

    public DanmakuSocketClient(String wsUrl, Listener listener) {
        this.wsUrl = wsUrl;
        this.listener = listener;
    }

    public void connect() {
        closedByUser = false;
        Request req = new Request.Builder().url(wsUrl).build();
        ws = client.newWebSocket(req, new WebSocketListener() {
            @Override public void onOpen(WebSocket webSocket, Response response) {
                retry = 0;
                main.post(listener::onOpen);
            }
            @Override public void onMessage(WebSocket webSocket, String text) {
                WsMessage m = GsonHolder.get().fromJson(text, WsMessage.class);
                main.post(() -> dispatch(m));
            }
            @Override public void onFailure(WebSocket webSocket, Throwable t, Response response) {
                main.post(listener::onClosed);
                scheduleReconnect();
            }
            @Override public void onClosed(WebSocket webSocket, int code, String reason) {
                main.post(listener::onClosed);
                if (!closedByUser) scheduleReconnect();
            }
        });
    }

    public void sendDanmaku(String content) {
        if (ws == null) return;
        String json = "{\"type\":\"danmaku\",\"data\":{\"content\":"
                + GsonHolder.get().toJson(content) + "}}";
        ws.send(json);
    }

    public void close() {
        closedByUser = true;
        if (ws != null) { ws.close(1000, "leave"); ws = null; }
    }

    private void scheduleReconnect() {
        if (closedByUser) return;
        long delay = Math.min(30_000L, 1000L << Math.min(retry++, 5)); // 1,2,4,8,16,30s
        main.postDelayed(this::connect, delay);
    }

    private void dispatch(WsMessage m) {
        switch (m.type) {
            case "danmaku": listener.onDanmaku(m.data.toDanmaku()); break;
            case "viewer_count": listener.onViewerCount(m.data.count); break;
            case "room_status": listener.onRoomStatus(m.data.status); break;
            default: break;
        }
    }
}
```

**弹幕列表性能**：
- 用 `RecyclerView` + `LinearLayoutManager`（`stackFromEnd = true`）；只保留最近 200 条，超出时移除头部并 `notifyItemRangeRemoved`。
- 新消息用 `notifyItemInserted(last)`，**不要** `notifyDataSetChanged`。
- 自动滚动节流：收到消息不立刻 `smoothScrollToPosition`（高频调用会卡），用 `Handler` 100–200ms 合并一次，调用 `scrollToPosition(last)`；用户手动上滑查看历史时暂停自动滚动（可选）。
- 列表项布局尽量扁平（一个 `TextView` + `SpannableString` 给昵称/身份标识上色），避免复杂嵌套。
- 视频上方浮层方案（可选加分）：`DanmakuOverlayView` 自绘多条从右向左移动的弹幕，使用对象池；课程时间不够用 RecyclerView 列表即可（指导书允许“滚动列表或浮层”）。

**弹幕展示示例**：`[主播] 主播一号：欢迎来到直播间`（主播用橙色徽标）/ `观众一号：666`（观众灰色）。

**发送**：
- 点击发送：`trim()` 后非空、长度 ≤ 50；调 `sendDanmaku`；输入框清空。
- 是否乐观显示：建议等服务器广播回来再显示（保证所有端顺序一致、id 一致）；网络慢时可先禁用按钮 300ms 防重复点击。
- 服务端 `error 42901` → Toast「发送太快了」。

### 6.9 权限与 Android 版本适配

| Android 版本 | 注意点 | 本方案处理 |
|---|---|---|
| 6.0+ (API 23+) | 运行时权限 | `ActivityResultContracts.RequestMultiplePermissions` 申请 CAMERA + RECORD_AUDIO |
| 8.0+ (API 26+) | 后台限制 | 直播页保持前台；`onStop` 停止推流 |
| 9.0+ (API 28+) | 默认禁止明文 HTTP | 开发期 `usesCleartextTraffic="true"` 或 network_security_config；RTMP 不受影响 |
| 9.0+ (API 28+) | 后台应用不能访问相机/麦克风 | 不做后台推流；`onStop` 停止并提示 |
| 10+ (API 29+) | 分区存储 | 本方案不写公共存储（可选本地录制用应用私有目录） |
| 13+ (API 33+) | 通知权限 `POST_NOTIFICATIONS` | 本方案不发通知，无需申请 |
| 14+ (API 34+) | 前台服务类型（camera/microphone） | 不做后台推流则不需要；如要做，声明 `FOREGROUND_SERVICE_CAMERA/MICROPHONE` + 启动前台服务 |

**权限被拒绝的处理**：
- 第一次拒绝：Toast/对话框解释“直播需要相机和麦克风权限”，可再次点击申请。
- 永久拒绝（不再弹窗）：引导到系统设置页 `Settings.ACTION_APPLICATION_DETAILS_SETTINGS`。
- 任何情况下不能因权限失败崩溃；预览区域显示占位提示。

### 6.10 网络与错误处理

- OkHttp 超时：连接 5s、读 10s、写 10s；Retrofit 统一 `ApiResponse<T>` 解析，`code != 0` 抛业务异常转成 UI 提示。
- 断网/服务器不可达：列表页错误态 + 重试；登录页提示“网络异常”；推流页显示失败原因；观看页错误遮罩。
- 地址切换：局域网/云服务器切换只改 `local.properties` 的 `API_BASE_URL` 和后端 `MEDIA_HOST`，不改代码。
- 模拟器访问宿主机用 `http://10.0.2.2:8081/`；真机必须用电脑局域网 IP 或服务器公网 IP。

---

## 7. 关键流程与异常处理

### 7.1 状态汇总

| 对象 | 状态 | 维护方 | 持久化 |
|---|---|---|---|
| 房间 | CREATED(0) / LIVE(1) / ENDED(2) | 后端（SRS 回调驱动） | MySQL `t_room.status` |
| 推流端 | IDLE / PREVIEWING / PUSHING / RETRYING / FAILED / ENDED | App（RootEncoder 回调驱动） | 内存 |
| 拉流端 | LOADING / PLAYING / ERROR / ENDED | App（ExoPlayer 回调驱动） | 内存 |
| 弹幕连接 | CONNECTING / OPEN / RECONNECTING / CLOSED | App（OkHttp 回调驱动） | 内存 |

### 7.2 异常场景矩阵

| 场景 | 预期表现 | 处理 |
|---|---|---|
| 用户拒绝相机/麦克风权限 | 不崩溃，提示授权用途；永久拒绝引导设置 | 6.6 权限流程 |
| 创建房间时断网 | 提示“网络异常，请重试”，停留在输入页 | Retrofit `onFailure` 处理 |
| 推流连接失败（token 错/SRS 不可达） | 状态「重连中」→ 重试耗尽「失败：原因」 | `onConnectionFailed` + `reTry`；`onAuthError` 提示鉴权失败 |
| 推流中 Wi-Fi 断 | 状态「重连中」；SRS `on_unpublish` 宽限 10s；恢复后 `on_publish` 回到 LIVE | RootEncoder 自动重试 + 后端宽限定时器 |
| 主播强杀 App | SRS 检测连接断开 → `on_unpublish` → 10s 后 ENDED | 后端宽限 + 定时兜底 |
| 观众进入已结束/不存在房间 | 提示“直播已结束/房间不存在”，可返回 | `GET /api/rooms/{id}` 判断 + `room_status` 推送 |
| 刚开播 HLS 还没分片（404） | loading + 自动重试 3 次（2s 间隔），之后手动重试 | ExoPlayer `onPlayerError` |
| 观众断网 | 播放错误遮罩 + 重试；WS 进入重连 | Player 错误监听 + WS 退避重连 |
| 后端挂掉但 SRS 活着 | 已有推流可能继续（回调失败会拒绝新推流）；App 接口报错提示 | 演示前确认后端已启动；SRS 回调失败看日志 |
| WebSocket 断开 | 弹幕区提示“连接断开，正在重连”；恢复后用 `afterId` 补历史 | `DanmakuSocketClient` 重连 + REST 补齐 |
| 弹幕发送过快 | 收到 `error 42901`，Toast 提示 | 服务端 500ms 限流 |
| 切后台/锁屏 | 推流停止并提示；观看页暂停/释放，回来重新加载 | `onStop` 生命周期处理 |
| 多台设备同时观看 | 带宽足够时正常；带宽不足卡顿 | 降码率/限制演示设备数/局域网演示 |

### 7.3 恢复策略
- **推流**：`setReTries(5)` + `reTry(3000, reason, null)`，每次 3 秒；UI 显示「重连中」；重试耗尽显示失败原因 + 重新开始按钮。
- **拉流**：HLS 404/超时自动重试 3 次（2s 间隔）；之后手动重试；播放器 `release` 后再重建。
- **WebSocket**：指数退避 1→2→4→8→16→30s；重连后拉历史补齐。
- **后端**：无状态 JWT，重启不影响已登录用户；房间状态在 MySQL；内存里的宽限定时器重启丢失由定时兜底任务纠正。

---

## 8. 实施计划（10 个工作日）

> 课程设计时间：第 15–16 周（按 2026-12-14 周一 ~ 2026-12-25 周五，共 10 个工作日；12/25 周五考查）。你从 12/15 周二开始，把 D1 的调研/环境部分压缩到今天上午，D2–D10 照排。

### 8.1 里程碑

| 里程碑 | 时间 | 验收物 |
|---|---|---|
| M1 媒体链路 | D1 | ffmpeg 推流 → SRS → ffplay 播 HLS/FLV 成功 |
| M2 后端 API | D2 | 登录/房间/回调/WS 接口 Postman 自测通过 |
| M3 App 推流 | D4 | 真机开播成功，ffplay 能播放，列表出现房间 |
| M4 App 拉流（端到端闭环） | D5 | 另一台设备观看页正常播放 |
| M5 弹幕闭环 | D6 | 双端弹幕实时互通、人数/状态同步 |
| M6 测试通过 | D7 | 测试用例通过率 ≥ 90% |
| M7 报告完成 | D9 | 报告 ≥ 8 页、双面打印检查 |

### 8.2 每日计划

| 天 | 日期 | 任务 | 当天验收物 |
|---|---|---|---|
| D1 | 12/14 周一（今天补） | 环境准备：Android Studio 新建空工程跑通；部署 SRS + MySQL（Docker）；ffmpeg 推流 + ffplay/VLC 拉流验证；建 Git 仓库、`.gitignore`、目录结构 | ffplay 能播 HLS/FLV；SRS 日志正常 |
| D2 | 12/15 周二 | 后端：建表、注册/登录/JWT、房间创建/列表/详情/结束、SRS 回调（含宽限）、WebSocket 弹幕；Postman/curl 自测 | 接口全部可用；ffmpeg 用真实 pushUrl 能推流并触发 status=LIVE |
| D3 | 12/16 周三 | Android：登录/注册页、TokenStore、AuthInterceptor、RoomList（Retrofit + RecyclerView + Glide + 下拉刷新 + 空/错态） | 登录后看到真实列表 |
| D4 | 12/17 周四 | Android：GoLiveActivity——权限、SurfaceView 预览、RootEncoder 推流、状态 UI、结束释放、返回确认；与后端/SRS 联调 | 真机开播，ffplay 可播，列表出现房间，结束后消失 |
| D5 | 12/18 周五 | Android：WatchActivity——ExoPlayer HLS 拉流、loading/错误/重试、生命周期释放、退出清理 | 另一台设备可正常观看，退出无后台声音 |
| D6 | 12/21 周一 | Android：WebSocket 弹幕客户端、弹幕列表/自动滚动/裁剪、历史消息、人数与房间状态同步、断线重连 | 双端弹幕互通、人数变化、结束提示 |
| D7 | 12/22 周二 | 联调与异常处理：权限拒绝、断网、推流失败、房间结束、弱网、内存泄漏检查；UI 美化（颜色、图标、空态） | 测试用例 T01–T23 通过 ≥ 90% |
| D8 | 12/23 周三 | 缓冲/加分项（最多选 1 个：礼物/点赞/回放）；补测试；录 3–5 分钟演示视频 | 演示视频 + 测试记录 |
| D9 | 12/24 周四 | 撰写课程设计报告（≥8 页）：需求分析、概念/逻辑模型、架构图、界面原型、详细设计、测试、创新与不足、心得；打印检查页数 | 报告初稿 |
| D10 | 12/25 周五 | 上午最后回归测试 + 报告定稿装订；下午考查答辩 | 提交报告 + 现场演示 |

### 8.3 降级预案

| 风险 | 预案 |
|---|---|
| 没有云服务器/带宽不够 | 局域网：电脑跑 Docker SRS + 后端，手机开热点，`MEDIA_HOST` 填电脑热点 IP；或 480p 600kbps 限 2 台设备 |
| RootEncoder 集成卡住 | 先用 ffmpeg/OBS 推流顶替主播端，保证列表/观看/弹幕可演示；同时排查 RootEncoder（先跑官方 demo 工程） |
| 后端时间不够 | 先做最小接口（login、rooms、danmaku WS），砍分页/历史/礼物；甚至 Node.js + SQLite 重写，接口不变 |
| 弹幕 WebSocket 卡住 | 退化为 1.5 秒轮询 `GET /api/rooms/{id}/danmaku?afterId=`（指导书允许轮询），接口已预留 |
| 腾讯云体验到期（若选方案 B） | 提前录屏；或切回方案 A |
| 报告时间不够 | 从 D7 开始每天写 1 小时报告，不要把报告留到最后一天；图表优先（架构图、ER、时序、测试表） |

### 8.4 今天 2 小时启动清单
1. `mkdir -p /home/violet/webcast/{android,server,deploy}`，`git init`，写 `.gitignore`。
2. 写 `deploy/docker-compose.yml` + `srs.conf`，`docker compose up -d`。
3. `ffmpeg` 推测试流 → `ffplay` 播 `.flv` 和 `.m3u8`，截图留存（报告要用）。
4. `curl` SRS HTTP API 看流是否在线。
5. 建 Spring Boot 工程（或先用 `start.spring.io` 生成），建表 `init.sql`。

---

## 9. 测试方案

### 9.1 测试环境与工具

- 设备：2 台 Android 真机（推荐，一台主播一台观众；或 1 台真机 + 模拟器/电脑 ffplay）；Android 8–14 各一台更佳。
- 服务器：局域网电脑或云服务器（2C2G 起，带宽 ≥ 3 Mbps 或局域网）。
- 工具：`ffmpeg`/`ffplay`、VLC、OBS、Postman/Apifox、`adb logcat`、`docker logs srs`、`curl`。
- 网络场景：正常 Wi-Fi、手机热点、4G、断网恢复、关闭 SRS/后端模拟故障。

### 9.2 功能测试用例

| 编号 | 模块 | 测试步骤 | 预期结果 |
|---|---|---|---|
| T01 | 登录 | 正确账号登录 | 进入首页，显示昵称；token 已保存 |
| T02 | 登录 | 错误密码登录 | 提示“用户名或密码错误”，不崩溃 |
| T03 | 鉴权 | 清除 token 后访问列表 | 返回 401，自动跳登录页 |
| T04 | 列表 | 无直播时打开首页 | 显示空状态提示，可下拉刷新 |
| T05 | 列表 | 主播开播后下拉刷新 | 出现房间条目：封面、头像、昵称、标题、人数 |
| T06 | 列表 | 点击条目 | 进入观看页并开始加载播放 |
| T07 | 开播 | 首次点开播，拒绝权限 | 显示权限说明/引导，不崩溃 |
| T08 | 开播 | 授权后 | 本地预览正常，竖屏方向正确 |
| T09 | 开播 | 点开始推流 | 状态变「推流中」；SRS 日志有 on_publish；房间 status=LIVE |
| T10 | 开播 | 推流中关闭 SRS 或断网 | 状态变「重连中」→ 失败提示；恢复后能重新推流 |
| T11 | 开播 | 点结束直播 | 预览停止、摄像头释放、房间 ENDED、列表消失 |
| T12 | 观看 | 进入有效直播间 | 2–6 秒内出画面出声，音画同步 |
| T13 | 观看 | 进入已结束/不存在房间 | 提示“直播已结束/房间不存在”+ 返回，不白屏 |
| T14 | 观看 | 观看中断网再恢复 | 显示错误 + 重试，重试成功继续播放 |
| T15 | 观看 | 退出观看页 | 停止拉流、无后台声音、可再次进入 |
| T16 | 弹幕 | 观众发送弹幕 | 1 秒内双端显示，昵称 + 「观众」标识 |
| T17 | 弹幕 | 主播发送弹幕 | 显示「主播」标识 |
| T18 | 弹幕 | 连续发送 200 条 | 滚动流畅，列表只保留最近 200 条，内存不持续增长 |
| T19 | 弹幕 | 关闭网络再恢复 | 自动重连，历史补齐，可继续收发 |
| T20 | 人数 | 进入/退出房间 | 列表与观看页人数 ±1（排除主播，同一用户多端去重） |
| T21 | 安全 | 用观众 token 调 `POST /api/rooms` | 返回 403 |
| T22 | 安全 | 用错误 token 推流 | SRS 拒绝，App 显示鉴权失败 |
| T23 | 稳定性 | 连续直播 30 分钟 + 观看 | 无崩溃、无内存持续增长、画面不卡死 |

### 9.3 性能与稳定性
- 弹幕：200 条列表滚动帧率目测/`adb shell dumpsys gfxinfo`；内存用 Android Studio Profiler 看无持续增长。
- 推流：连续 30 分钟观察 `onNewBitrate`、手机发热、SRS 日志无断流。
- 拉流：切换 Wi-Fi/4G、锁屏/解锁、旋转（若允许）后恢复。
- 服务端：`docker stats` 看 CPU/内存；`nload`/`iftop` 看带宽。
- 启动时间、列表滑动、图片加载缓存（Glide）。

### 9.4 答辩现场演示步骤（5 分钟）
见 1.4 节。提前 10 分钟到场：检查热点、服务器 IP、SRS/后端进程、演示账号、备用录屏。

---

## 10. 注意事项与踩坑清单（重点）

### 10.1 工程与构建
1. **JDK 版本**：AGP 8.x 需要 JDK 17；Android Studio 自带 JDK，不要用系统旧 JDK。
2. **依赖拉取慢**：`settings.gradle` 加阿里云镜像 + JitPack；RootEncoder 在 JitPack，漏配会报 `Could not find com.github.pedroSG94.RootEncoder`。
3. **Media3 模块别漏**：只加 `media3-exoplayer` 播 HLS 会报错，必须加 `media3-exoplayer-hls`；`PlayerView` 在 `media3-ui`。
4. **版本号**：本文版本是 2026-12-15 查证值，Android Studio 提示有更新时可升；RootEncoder 升级后先看 README/Wiki 的 API 是否变化（2.2.6 及以前依赖坐标不同）。
5. **不要提交敏感信息**：`local.properties`（含服务器 IP）、`.env`、`*.jks`、数据库密码、JWT secret 一律进 `.gitignore`；仓库里只放 `.env.example`。
6. **网络权限**：`INTERNET` 是普通权限但要写；`ACCESS_NETWORK_STATE` 用于判断网络。

### 10.2 权限与生命周期
7. **运行时权限**：CAMERA、RECORD_AUDIO 必须动态申请；拒绝/永久拒绝都要有 UI，不能崩溃；永久拒绝跳应用设置。
8. **模拟器摄像头**：模拟器是虚拟场景，可能没有硬件编码或性能很差；**推流端务必用真机**。
9. **切后台**：Android 9+ 后台不能访问摄像头/麦克风；课程阶段 `onStop` 就停止推流并提示，别做后台推流（要做需前台服务 + Android 14 FGS type 声明）。
10. **资源释放**：`SurfaceView` 销毁、Activity 销毁时按顺序 `stopStream → stopPreview → release`；播放器 `release` + `setPlayer(null)`；WebSocket `close`；移除 Handler 回调，否则内存泄漏或“相机被占用”。
11. **屏幕常亮**：开播页 `keepScreenOn`；观看页可按需设置。
12. **返回键/旋转**：推流中返回要确认；页面锁竖屏，避免旋转重建导致预览/推流异常。

### 10.3 推流端
13. **先跑通媒体链路**：先 ffmpeg → SRS → ffplay，再接 App；否则 App 出问题分不清是播放器、网络还是 SRS。
14. **推流地址带 token**：`rtmp://IP:1935/live/room_1001?token=xxx`；RootEncoder 直接把完整 URL 传给 `startStream`。
15. **参数别贪高**：演示用 360×640 / 15fps / 600–800kbps；码率过高手机 Wi-Fi 上行撑不住，卡顿+延迟累积；关键帧 2s。
16. **方向**：竖屏 `prepareVideo(640, 360, bitrate, 15, 2, 90)` 输出 360×640；预览不对先查 rotation。
17. **重连**：`setReTries(5)` + `onConnectionFailed` 里 `reTry(3000, reason, null)`；UI 要显示重连中，别静默失败。
18. **`prepare` 时机**：只能在未预览/未推流时调用；否则 `IllegalStateException`。
19. **`onConnectionFailed` 线程**：回调可能不在主线程，UI 操作必须 post 到主线程。

### 10.4 拉流端
20. **HLS 延迟**：6–15 秒是正常现象；刚开播要等第一个分片（2–4 秒）才可播，404 时自动重试。
21. **首帧与错误**：必须显示 loading 和错误遮罩 + 重试，不能白屏。
22. **退出释放**：`onStop` 里 `player.release()`；否则退到后台还在解码/出声、耗流量。
23. **已结束房间**：以接口 `status` 和 WS `room_status` 为准，结束后停止播放并提示。
24. **Media3 播放 HTTP-FLV**：可尝试 `ProgressiveMediaSource` + 默认 `FlvExtractor`，但直播 FLV 稳定性需实测；不稳就只演示 HLS。

### 10.5 弹幕与 WebSocket
25. **线程**：OkHttp 回调在子线程，更新 UI 用 `Handler(Looper.getMainLooper())` 或 `runOnUiThread`。
26. **连接生命周期**：进观看页连接，退出页面必须 `close`；`onDestroy` 取消重连的 `postDelayed`，避免退出后还在重连。
27. **心跳与重连**：`pingInterval(30s)`；指数退避重连；重连后拉 `afterId` 历史补齐。
28. **性能**：不要 `notifyDataSetChanged`；用 `notifyItemInserted` + 列表上限 200；滚动节流；`stackFromEnd`。
29. **限流与内容**：服务端 500ms/条、1–50 字；客户端也要做空内容和长度校验；敏感词替换（可选）。
30. **身份**：弹幕身份按房间判断（房主=主播），不是用户表 role；主播去别人房间是观众。
31. **人数统计**：按 WebSocket 连接 + 用户去重 + 排除主播；连接断开自动清理；App 崩溃不会留下僵尸人数。

### 10.6 后端与数据库
32. **端口**：后端 8081，别和 SRS 8080 冲突。
33. **状态机**：房间状态只由后端维护；`on_unpublish` 加 10 秒宽限防弱网误杀；`on_publish`/`on_unpublish`/`/end` 都要幂等。
34. **SRS 回调响应**：HTTP 200 + `{"code":0}` 放行，非 0 拒绝；回调失败先看 SRS 日志，再在服务器上 `curl` 后端回调地址。
35. **回调可达性**：容器内 `127.0.0.1` 是容器自己；用 `host.docker.internal` + `extra_hosts: host-gateway`，或局域网 IP / compose 服务名。
36. **推流鉴权**：随机 token 存库、回调校验；观众接口不返回 pushToken/pushUrl。
37. **时间**：弹幕 `ts`、房间时间用服务器时间（`Asia/Shanghai`）；客户端不要用本地时间排序。
38. **密码**：BCrypt，不存明文；登录失败信息不要区分“用户不存在/密码错”。
39. **SQL**：参数化查询；`t_room.status` 更新用条件 WHERE 防并发覆盖。
40. **定时兜底**：`CREATED` 超 30 分钟清理；`LIVE` 但 SRS 无流清理；重启后内存计数归零处理。

### 10.7 服务器、SRS 与网络
41. **带宽是最大坑**：云服务器公网出带宽 1–3 Mbps；800 kbps 流 1 Mbps 服务器只够 1 人看。演示优先局域网（手机热点），或降码率 + 3–5 Mbps 服务器 + 限设备数。
42. **校园网 AP 隔离**：手机和电脑可能互 ping 不通；用手机热点组局域网最稳。手机和电脑要在同一网段，`MEDIA_HOST` 填电脑热点 IP。
43. **防火墙/安全组**：放行 1935、8080、8081；1985 和 3306 不要对公网；本机 `ufw` 也要放行。
44. **SRS 版本与配置**：本文配置按 `ossrs/srs:6`（v6.0.48）语法；v7/v8 的 `rtmp {}` 块语法不同，不要混用；容器内 `daemon off` + `srs_log_tank console` 才能看 `docker logs`。
45. **HLS 缓存/残留**：结束后 m3u8/ts 文件可能短时间残留；房间状态以接口为准。
46. **不要写死 localhost**：手机访问的地址必须是电脑/服务器的局域网或公网 IP；模拟器访问宿主机用 `10.0.2.2`。
47. **Android 明文 HTTP**：API/WS/HLS 是 HTTP，Android 9+ 默认禁止；开发期开 `usesCleartextTraffic` 或 network_security_config；上线用 HTTPS/WSS。
48. **时钟/时区**：服务器时区设为 Asia/Shanghai，避免房间时间显示差 8 小时。

### 10.8 安全与合规
49. **敏感信息不进仓库**：数据库密码、JWT secret、服务器 IP、签名文件全部走环境变量/`local.properties`，提供 `.env.example`。
50. **推流鉴权与权限校验**：后端校验主播角色、房主身份；前端隐藏按钮不是安全。
51. **限流/长度/敏感词**：弹幕限流、长度限制；生产直播还需实名、内容审核、HTTPS/WSS、日志留存——报告里说明即可。

### 10.9 范围、报告与答辩
52. **控制范围**：5 个 P0 是验收底线；礼物/连麦不是编号要求，别先做连麦；加分项最多选 1–2 个。
53. **报告要求**：≥ 8 页、双面打印、装订整齐；**不能写成源程序清单**；内容要覆盖需求分析、概念模型与逻辑模型（ER 图/表结构）、界面原型、详细设计（架构图、时序图、状态图）、测试、创新点与不足、心得体会；代码和截图只作参考；**雷同抄袭直接不及格**。
54. **提前写报告**：D7 开始每天写一点；图表、截图（SRS 日志、Postman、App 页面、测试结果）边做边存。
55. **答辩准备**：能解释每一层（为什么用 RTMP/FLV/HLS、RootEncoder 做了什么、SRS 回调怎么鉴权、WebSocket 为什么不用轮询、状态机/宽限设计）；准备 3–5 分钟录屏防现场网络故障。
56. **AI 辅助**：题目标注“高难度 + AI 题目”，可用 AI 生成代码/查错，但要能讲清楚；保留关键提示词与修改记录（若老师要求），不要把不理解的代码直接提交。
57. **演示环境**：提前 10 分钟到场；检查热点、IP、SRS/后端进程、演示账号、备用录屏；关闭手机省电/自动锁屏/微信占用摄像头。

---

## 11. 课程设计报告撰写映射

| 报告章节 | 内容 | 本方案对应 | 需产出的图表/截图 |
|---|---|---|---|
| 1 需求分析 | 题目理解、功能/非功能需求、用例、角色权限 | 第 1 章 | 功能清单表、用例表/角色权限矩阵 |
| 2 概念模型 | 用户、房间、弹幕、观看关系 | 5.2 | E-R 图 |
| 3 逻辑模型/数据库设计 | 表结构、字段、约束、索引 | 5.2 DDL | 表结构说明表 |
| 4 总体设计 | 架构图、技术选型对比、模块划分、部署拓扑 | 第 2、3 章 | 系统架构图、部署拓扑图、技术选型表 |
| 5 详细设计 | 推流鉴权、状态机、时序、接口、类/包结构、页面流程 | 第 4、5、6 章 | 开播/观看时序图、房间状态机图、API 表、页面流程图 |
| 6 界面设计 | 页面原型与运行截图 | 6.2 | 登录/列表/开播/观看页截图（含弹幕、人数、状态） |
| 7 系统测试 | 测试环境、用例、结果、异常场景 | 第 9 章 | 测试用例表、测试结果截图（SRS 日志、Postman、双机演示） |
| 8 创新点与不足 | 推流 token 鉴权 + SRS 回调状态机；on_unpublish 宽限；弹幕裁剪与节流；WS+轮询兜底；不足：HLS 延迟、无连麦、单机后端 | 第 10 章 | 文字 |
| 9 心得体会 | 遇到的问题与解决（例如带宽、权限、回调、生命周期） | 自己的调试记录 | 文字 |

**可写的创新点/亮点**：
- 推流 token 鉴权 + SRS `on_publish` 回调驱动房间状态机（房间状态由媒体服务器真实事件驱动，而不是前端自说自话）。
- `on_unpublish` 10 秒宽限窗口，弱网重连不误杀直播。
- 弹幕列表 200 条上限 + `notifyItemInserted` + 滚动节流，保证长时间弹幕性能。
- WebSocket 主通道 + REST 轮询兜底 + `afterId` 断线补齐。
- 默认封面/头像本地资源，演示不依赖外网；本地录制 MP4 回放（如做）。

**报告的不足与优化思路（诚实写，加分）**：
- HLS 延迟 6–15 秒，可升级 HTTP-FLV/WebRTC 降低延迟。
- 单机后端/内存态 WebSocket，无法水平扩展，可加 Redis 发布订阅。
- 无连麦/礼物/内容审核/实名，生产环境需补充。
- 房间列表人数为近实时，可改为 WS 推送。

---

## 12. 待确认事项与下一步

在动手前只需确认 4 件事（都不阻塞今天先跑通 SRS）：

1. **部署环境**：有云服务器吗？带宽多少？没有就用局域网电脑 + 手机热点。
2. **测试设备**：有 2 台 Android 真机吗？还是 1 台真机 + 模拟器/电脑？
3. **SDK 要求**：老师是否明确指定必须用腾讯云 TUILiveKit/AtomicXCore 等云 SDK？没有就按方案 A（RootEncoder + SRS + Media3）。
4. **加分项**：是否要做礼物/点赞/回放？连麦是否必须（建议不做）？

确认后按第 8 章 D1–D10 推进；今天先完成 8.4 节的启动清单。

---

## 附录 A：仓库目录结构建议

```text
/home/violet/webcast/
├── README.md
├── .gitignore
├── docs/
│   └── 直播APP架构方案.md          # 本文档
├── deploy/
│   ├── docker-compose.yml
│   ├── srs.conf
│   ├── init.sql
│   └── .env.example                # DB_PASSWORD / MYSQL_ROOT_PASSWORD / JWT_SECRET / MEDIA_HOST
├── server/                         # Spring Boot 后端
│   ├── pom.xml
│   └── src/main/java/com/example/webcast/...
└── android/                        # Android Studio 工程
    ├── settings.gradle
    ├── build.gradle
    ├── local.properties            # 不提交
    └── app/src/main/...
```

**`.gitignore` 建议**：

```gitignore
# Android / Gradle
android/.gradle/
android/build/
android/app/build/
android/local.properties
*.jks
*.keystore

# 服务端 / 部署敏感配置
deploy/.env
deploy/mysql-data/
server/target/
*.log

# IDE
.idea/
*.iml
.vscode/
```

## 附录 B：一页速查

| 项 | 值 |
|---|---|
| 后端端口 | 8081（REST + WS：`ws://IP:8081/ws/live?token=...&roomId=...`） |
| SRS RTMP | 1935（`rtmp://IP:1935/live/room_{id}?token=...`） |
| SRS HTTP | 8080（HLS：`http://IP:8080/live/room_{id}.m3u8`，FLV：`...flv`） |
| SRS API | 1985（仅内网） |
| 推荐推流参数 | 640×360 → 竖屏 360×640，15fps，800kbps，关键帧 2s，AAC 44.1k 64kbps |
| 推荐 HLS 参数 | `hls_fragment 2`，`hls_window 12` |
| 演示账号 | `anchor01/123456`（主播），`viewer01/123456`（观众） |
| 模拟器访问宿主机 | `10.0.2.2` |
| 关键日志 | `docker logs -f srs`、`adb logcat`、后端控制台 |

**自测命令**：

```bash
# 起服务
cd deploy && docker compose up -d && docker logs -f srs

# 模拟推流（替换为真实 pushUrl）
ffmpeg -re -f lavfi -i testsrc2=size=640x360:rate=15 -f lavfi -i sine=frequency=440:sample_rate=44100 \
  -c:v libx264 -preset veryfast -tune zerolatency -pix_fmt yuv420p -b:v 600k -g 30 \
  -c:a aac -b:a 64k -f flv "rtmp://192.168.1.100:1935/live/room_1?token=xxxx"

# 拉流验证
ffplay http://192.168.1.100:8080/live/room_1.flv
ffplay http://192.168.1.100:8080/live/room_1.m3u8
```
