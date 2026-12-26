# VietFriendly — 越南跨国直聊交友平台全栈工程 (`Spring Boot 3 + MySQL 8 + Redis 7 + Vue 3`)

本项目是对标 ThaiFriendly 核心商业逻辑并针对**越南市场（胡志明市、河内、岘港）**深度本地化的完整前后端分离全栈工程。

## 一、 技术栈架构

* **后端 (`backend/`)**：Spring Boot 3.3.5 (Java 17+) + Spring Data JPA + Spring Security (无状态 JWT) + Spring Data Redis + 原生 WebSocket (`/ws/chat`)
* **数据库与缓存 (`database/`)**：MySQL 8.0 (`utf8mb4_unicode_ci` 完美支持越/中/韩/英四语) + Redis 7 (`vf:cooldown:{userId}` 10 分钟发信冷却 TTL、`vf:online:{userId}` 实时在线状态、`vf:metrics:*` 转化漏斗计数器)
* **前端 (`frontend/`)**：Vue 3.5 (`<script setup>`) + Vite 5 + Pinia + Vue Router 4 + Axios + TailwindCSS 3 + Lucide Icons
* **容器编排**：根目录提供一键启动的 `docker-compose.yml`

---

## 二、 已落地的核心业务特性

1. **双模式免匹配直聊（Explore & Play）**：目录网格按 `曝光加速 Boost > VIP > 当前在线 > 真人蓝标 > 最近活跃` 加权排序；Play 卡片流底部直接内嵌私信发送栏，无需等双向右滑匹配即可破冰。
2. **Redis 10 分钟冷却驱动型商业化漏斗**：全员免费阅读收到的消息；免费账号主动发信后写入 Redis 600 秒 TTL 倒计时，高频聊天时平滑拉起 VIP 收银台（主推 **$44.99 季卡** 首日现金流回正方案与 **7 天免费试用**）；开通 VIP 秒清 Redis 冷却并获享对方收件箱置顶（Top of Inbox）与已读回执（Read Receipts）。
3. **越南防 Zalo 私域截流引擎 (`VietnamRiskEngineService`)**：免费账号在前 N 轮（后台可热配，默认 5 轮）双向互动内，正则引擎自动拦截 Zalo、WeChat、WhatsApp、越南手机号（`+84`/`09...`）及越南语数字谐音词（`không một hai...`），守住 5%–6% 付费转化率生命线。
4. **越南反定金（Anti-Cọc）与反酒托（Booking Bar）实时预警**：私聊命中 `tiền cọc`、`chuyển khoản`、`定金`、`VIP club Bùi Viện` 等高危词时，会话顶部自动弹出防诈红色警示横幅，并自动向风控后台提交举报工单。
5. **端内四语口语互译 (`TranslationService`)**：支持中/韩/英/越全局切换与聊天气泡一键翻译（内置口语缓存词典，配置 `LLM_API_KEY` 后自动启用 Gemini / OpenAI 兼容实时大模型翻译）。
6. **多媒体核验、私人 CRM 与隐身特权**：活体人脸比对发放蓝标（更换主图自动冻结重验）、语音自我介绍试听、他人主页仅自己可见的私人备忘录（Private Notes）、免费 3 张 vs VIP 50 张相册扩容、VIP 隐身在线与无痕访问开关。

---

## 三、 快速启动指南

Google 和 Apple 登录使用独立的平台凭据。[配置登录域名、应用凭据与回调地址](docs/social-login.md)。未配置时可继续使用邮箱和密码登录。

### 当前 Windows 工作区

本机已配置项目专用的 MySQL 8.0（3308）、Redis 7.4（6381）、Java 17、Maven 3.9.9 和 Node.js 24。所有服务均监听 `127.0.0.1`。在项目根目录打开 PowerShell，运行以下命令。

| 命令 | 用途 |
| --- | --- |
| `.\dev.cmd start` | 启动缺少的服务，重复运行不会启动第二套实例 |
| `.\dev.cmd status` | 显示端口、进程和代理健康状态 |
| `.\dev.cmd check` | 检查浏览器依赖、演示登录、分页、列表、后台权限和 WebSocket 心跳。会刷新演示账号的在线时间 |
| `.\dev.cmd build` | 运行后端和前端测试，重新打包两个项目 |
| `.\dev.cmd api` | 用已构建的 JAR 重启后端，保留数据库和前端进程 |
| `.\dev.cmd restart` | 重启项目的四个服务 |
| `.\dev.cmd stop` | 停止本项目的服务，保留本地数据 |

打开 [登录页](http://127.0.0.1:5173/login) 或 [后端健康检查](http://127.0.0.1:8080/api/health)。右上角头像可切换演示账号和语言。前端源码修改会自动刷新，修改 Java 后依次运行 `.\dev.cmd build` 和 `.\dev.cmd api`。在 IDEA 中单独调试后端时，工作目录设为 `backend`，程序参数设为 `--spring.config.additional-location=file:../.local/application.properties`，避免与正在运行的后端争用 8080 端口。

本机启动器依赖当前工作区的 `.local/`、已安装的 MySQL 工具和 Maven 缓存。`.local/` 包含数据库、上传文件、本地凭据及日志，不应提交或公开。启动报错时查看 `.local/logs/` 中对应的 `.log` 和 `.err.log`。如需在其他电脑部署，请使用下方 Docker 或手动方式，另行设置本地凭据。演示账号、验证码预览和本地沙盒支付仅适合开发测试。

### 方式 A：Docker Compose 一键全栈启动（推荐极速体验）

```bash
docker compose up --build -d
```
启动完成后浏览器访问：`http://localhost:5173`（后端 API 运行在 `http://localhost:8080`）。

### 方式 B：IntelliJ IDEA + 本地命令行开发联调

1. **启动本地 MySQL 8 与 Redis 7**
   * 确保本地 MySQL 运行在 `localhost:3306`（默认账号密码可在 `backend/src/main/resources/application.yml` 或环境变量 `DB_USER` / `DB_PASS` 中修改；连接串已开启 `createDatabaseIfNotExist=true`，`DataInitializer` 会在首次启动时自动建表并灌入完整越南双边测试数据）。
   * 启动本地 Redis（`localhost:6379`）。注：`RedisCooldownAndPresenceService` 内置了高可用降级保护，即使本地临时未开 Redis 进程也能自动降级到内存 TTL 容器正常调试。
2. **启动 Spring Boot 后端**
   * 用 IntelliJ IDEA 打开 `backend/` 目录（纯 Java 17 标准代码，零 Lombok 插件依赖，导入 Maven 即编译通过），直接运行 `com.vietfriendly.VietFriendlyApplication`；或终端执行：
   ```bash
   cd backend
   mvn spring-boot:run
   ```
3. **启动 Vue 3 前端**
   ```bash
   cd frontend
   npm ci
   npm run dev
   ```
   打开浏览器访问 `http://localhost:5173`（Vite 已自动配置 `/api` 与 `/ws` 代理转发至 `localhost:8080`）。

---

## 四、 预置联调测试账号（点击右上角头像切换）

| 角色定位 | 登录邮箱 | 密码 | 重点验证场景 |
| :--- | :--- | :--- | :--- |
| **免费外籍游客 (Alex)** | `expat@demo.com` | `Demo1234!` | 体验 10 分钟 Redis 冷却弹窗、Zalo 外导拦截、`Bella_SG99` 定金酒托预警横幅、模糊访客解锁 |
| **VIP 海外越侨 (David)** | `vip@demo.com` | `Demo1234!` | 体验无限畅聊、收件箱置顶、消息已读回执、清晰访客清单、VIP 高级筛选与无痕隐身开关 |
| **越南本地女生 (Khánh Linh)** | `linh@demo.com` | `Demo1234!` | 胡志明市第一郡蓝标+语音认证供给视角，验证零门槛收发消息与跨语言气泡翻译 |
| **风控管理员 (Trust Ops)** | `admin@demo.com` | `Admin1234!` | 查看 Redis 漏斗指标、热更新发信冷却秒数与安全轮数、一键封禁诈骗/酒托账号 |


---

## 五、 v2 生产级增强模块说明 (`vietfriendly-springboot-vue3-v2`)

1. **真实二进制多媒体上传与魔数安全校验 (`MediaStorageService` + `MediaUploadController`)**：
   * 支持 `MultipartFile` 真实二进制照片上传（JPG/PNG/WebP 文件头魔数签名校验、Java `ImageIO` 自动缩放超大图至 1600px 并剥离危险载荷）、私聊 7 天自动销毁照片上传，以及前端 `MediaRecorder` 麦克风原声录音（WebM/OGG/MP3/M4A）直传播放。
   * `MediaCleanupScheduler` 每日凌晨 03:00 自动清理满 7 天的私聊原图并归档超 365 天历史消息。
2. **WebRTC 摄像头实拍活体核验 (`BiometricFaceVerifyService`)**：
   * 前端通过 `navigator.mediaDevices.getUserMedia` 调起前置摄像头抓拍帧上传，后端校验画面亮度方差（拦截黑屏/遮挡镜头翻拍）与人像肤色色度特征，并将核验审计流水写入 `face_verification_logs` 表。
3. **Stripe 正式收银台会话 + `Stripe-Signature` HMAC-SHA256 Webhook 幂等验签 (`StripeAndIapPaymentService`)**：
   * 配置 `STRIPE_SECRET_KEY` 与 `STRIPE_WEBHOOK_SECRET` 后自动启用真实 Stripe Hosted Checkout 跳转与防重放 HMAC-SHA256 回调验签，依托 `payment_transactions(external_event_id UNIQUE)` 保障幂等发货；未配置密钥时自动无缝切换至本地沙盒秒通模式。
4. **越南 Decree 147 手机号 (`+84`) Redis OTP 实名验证 (`OtpVerificationService`)**：
   * 支持越南 `09xx`/`+84` 手机号规范化、Redis 300 秒验证码有效期、60 秒防刷限流与连续 5 次输错锁定保护。
5. **MySQL 复合索引真分页检索与 JUnit 5 自动化测试套件**：
   * `DiscoveryService.searchMembersPaged` 基于 Spring Data JPA `Specification` + `Pageable` 直接在 MySQL 层执行多维过滤与分页排序；`backend/src/test` 覆盖风控引擎、Stripe Webhook 验签、分页排序、访客资料隔离、收件箱已读和管理后台操作。运行 `mvn test` 时使用隔离的 H2 测试库。前端可用 Node.js 24 运行 `npm test` 检查 WebSocket 重连与账号切换。
