# 城市管理物联网中心 — 设备接入系统

面向「城市管理物联网中心」的设备接入与监测平台。生产级分层骨架 + 6 个业务模块 + 全链路国密。

## 一、范围

题目要求的 5 个模块全部实现，另加 1 个「报警管理」——报警是这套系统的核心产出，
只让它在概览页当个数字、点不进去，等于有数据没出口。侧边栏不再保留任何「未开放」占位项。

| # | 模块 | 核心能力 |
|---|---|---|
| 1 | 登录页面 | 图片轮播、滑块验证、SM2 加密口令、失败锁定 |
| 2 | 监测概览 | 设备实时概览、报警实时统计、重点问题设备、报警分析 |
| 3 | 设备地图 | 区域/行业筛选、点位状态着色、聚合、气泡详情、设备侧列表 |
| 4 | 设备管理 | 设备台账、设备类型管理、行业分组管理、批量操作 |
| 5 | 监测详情 | 多指标趋势图、时间范围与聚合粒度、报警记录、设备详情 |
| 6 | 报警管理 | 级别/状态/时间筛选、确认与处置流转、误报告警、处置时间线（见第十五节） |

## 二、技术栈

| 层 | 选型 | 版本建议 |
|---|---|---|
| 运行环境 | JDK | 21（本机已有 `C:\Users\27773\.jdks\msjdk21`） |
| 基础框架 | Spring Boot | 3.2.x |
| 微服务 | Spring Cloud / Spring Cloud Alibaba | 2023.0.x / 2023.0.1.2 |
| 注册与配置 | Nacos | 2.3.2 |
| 网关 | Spring Cloud Gateway | 随 SC 版本 |
| 服务调用 | OpenFeign + LoadBalancer | 随 SC 版本 |
| 主库 | MySQL | 8.0 |
| 缓存 | Redis | 7.2 |
| 消息 | EMQX（MQTT Broker） | 5.7 |
| 数据访问 | MyBatis-Plus | 3.5.x |
| 国密 | BouncyCastle（后端）+ sm-crypto（前端） | BC 1.78 |
| 前端 | Vue 3 + Vite + TypeScript + Element Plus + Pinia + ECharts | — |
| 地图 | 天地图（Leaflet 渲染 + markercluster） | — |

## 三、目录结构

```
iot-platform/
├── deploy/                 # 本地基础设施编排
│   ├── docker-compose.yml  # MySQL / Redis / Nacos / EMQX
│   └── .env.example
├── sql/                    # 初始化脚本，容器首次启动按序执行
│   ├── 01-schema.sql       # 12 张基础表
│   └── 02-data.sql         # 演示种子数据
├── docs/                   # 设计文档、答辩材料（后续补）
├── backend/                # Java 多模块工程（下一步）
│   ├── iot-common/         # 统一返回体、异常、国密工具、常量
│   ├── iot-gateway/        # 网关
│   ├── iot-auth/           # 认证
│   ├── iot-device/         # 设备管理
│   ├── iot-telemetry/      # 数据服务（接入 + 查询）
│   └── iot-alarm/          # 告警
├── simulator/              # MQTT 设备模拟器（Python）
└── web/                    # Vue 3 前端
```

## 四、环境准备

本机已装好 **JDK 21 + Maven 3.9.9 + Node 22**（`MAVEN_HOME`、`JAVA_HOME` 已写入用户环境变量），
后端 6 个模块 `mvn -DskipTests package` 已验证编译通过。

还差 **MySQL / Redis / Nacos / EMQX**，需要管理员权限安装 WSL2 + Docker Desktop，
详细步骤见 **[docs/环境安装手册.md](docs/环境安装手册.md)**（含逐条命令、验收清单与常见问题）。


## 五、启动基础设施

```bash
cd deploy
cp .env.example .env      # 首次执行，密码可按需改
docker compose up -d
docker compose ps         # 等四个容器都是 healthy / running
```

首次启动 MySQL 会自动建库建表灌种子数据，大约 40 秒。

### 端口与服务

| 服务 | 地址 | 账号 |
|---|---|---|
| **网关（唯一业务入口）** | http://localhost:9000 | — |
| 认证服务（内网） | http://localhost:8081 | — |
| MySQL | `127.0.0.1:13306`，库 `iot_platform` | `iot` / 见 `.env` |
| Redis | `127.0.0.1:6379` | 密码见 `.env` |
| Nacos | http://localhost:8848/nacos | `nacos` / `nacos` |
| EMQX Dashboard | http://localhost:18083 | `admin` / 见 `.env` |
| MQTT 接入 | `tcp://127.0.0.1:1883` | — |

> **MySQL 为什么要用 13306**：本机已装原生 **MySQL80 Windows 服务**并占用 IPv4 的 3306，
> 容器的端口转发只能绑到 IPv6 的 `[::]:3306`，程序连 `127.0.0.1:3306` 会打到原生库上，
> 表现为「Access denied for user 'iot'」但密码明明是对的。改用 13306 彻底避开。
>
> **网关为什么用 9000**：本机 8080 被另一个程序（`ApplicationWebServer`）占用。
> 网关不做业务，端口可自由指定，前端与 Nginx 只认这一个入口。

### 平台账号（种子数据）

> ⚠️ **这是随公开仓库提供的本地演示账号，不是生产凭据。** 口令明文写在这里
> 只是为了让面试官 /  reviewer 克隆后能直接登录看效果。**部署到任何公网或共享
> 环境前必须删除种子账号、改用随机口令与独立 salt，并替换 JWT / 数据库 / Redis
> 密钥**，详见[第二十三节：密钥与配置安全](#二十三密钥与配置安全公开仓库)。

| 账号 | 口令 | 角色 |
|---|---|---|
| admin | admin123 | 系统管理员 |
| operator | operator123 | 运维人员 |

> 口令摘要规则：`password = SM3(明文 + salt)`，salt 存在 `sys_user.salt`。

## 六、验收这一步（做完这 5 条才算通过）

1. `docker compose ps` 四个容器为 running / healthy
2. 浏览器打开 Nacos，能登录并看到「服务管理 - 服务列表」
3. 浏览器打开 EMQX Dashboard，能看到「连接」页面
4. 用客户端连 `mysql -h 127.0.0.1 -uiot -p iot_platform`，执行 `SHOW TABLES;` 得到 12 张表
5. `SELECT COUNT(*) FROM dev_device;` 返回 10

## 七、重置数据

```bash
cd deploy
docker compose down -v   # -v 会删掉数据卷，重新初始化
docker compose up -d
```

## 八、进度

- [x] 步骤 1：基础设施（docker-compose）+ 12 张表 + 种子数据 —— **本机已实际启动并验收通过**
- [x] 步骤 2：Maven 多模块骨架 + `iot-common`（统一响应体、全局异常、国密工具、10 个单元测试）
- [x] 步骤 3a：认证服务 —— 滑块验证码、SM2 解密、SM3 校验、JWT + Redis 白名单，**已跑通真实登录**
- [x] 步骤 3b：网关路由 + JWT 过滤器 + 身份透传 + 限流，**已跑通「网关 → 认证服务」全链路**
- [x] 步骤 3c：前端工程（Vue 3 + Vite + Element Plus）+ 登录页 + 布局骨架，**浏览器内已验证**
- [x] 地图通道前置：天地图 tk+sk 打通、`MapProvider` 抽象层、点位三态与聚合，**地图页已接真实接口**
- [x] 步骤 4：设备管理（模块 4）—— 台账 CRUD、类型、行业/区域分组、8 个统计卡、导出 CSV，**接口与页面均实测**
- [x] 报警管理（模块 6，原计划在步骤 9）—— `iot-alarm` 独立服务、状态机 + 条件更新防并发、6 个统计卡、确认/处置/误报、时间线抽屉，**全链路实测**
- [x] 步骤 5：MQTT 模拟器 + 接入服务 + 数据入库 —— `iot-simulator` → EMQX → `iot-telemetry`，
      三层规则过滤（阈值 / 持续时长 / 静默期）、离线巡检、趋势聚合查询，**全链路实测**（见第十六节）
- [x] 步骤 6：监测详情（模块 5）—— 设备列表 + 多指标曲线 + 报警记录 + 设备档案，**页面实测**（见第十七节）
- [x] 步骤 7：监测概览（模块 2）—— 6 个 KPI、报警趋势、处置分布、高发设备排行、链路自检，**页面实测**
- [x] 步骤 8：设备地图（模块 3）—— 天地图底图、点位三态、聚合、气泡详情、右侧设备列表，**已接真实接口**
- [x] 权限收口：设备 / 类型 / 分组的 11 个写接口与「标记误报」全部收归 ADMIN，前端按角色隐藏写入口，
      **operator 读写边界已实测**（见第十八节）
- [x] 步骤 9a：压测 —— `tools/bench.mjs` 走完整真实登录链路（SM2 加密 + 滑块 ticket 换 JWT），7 接口 × 5 并发梯度，
      **35 组 / 163,690 次请求 / 错误率 0%**；压测中发现并修复网关限流范围过大
      （`/auth/me` 429 率 97.57% → 0%，登录防撞库限流保留），详见 `docs/压测报告.md`、`docs/bench-result.csv`
- [x] 步骤 9b：答辩材料 —— `docs/答辩讲稿.md`（逐页台词 + 演示脚本 + 14 条问答预案）与
      `docs/课程设计答辩材料.docx`（Word 章节版：封面 / 目录 / 章-节-小节三级标题 / 页码），
      整理稿与源 HTML 保留在 `output/20261130-defense-doc/`
- [x] 步骤 9c：登录页视觉与展示数据校正 —— 三张背景与三条文案共用 `index` 交叉淡入（缺图自动回退渐变）、
      **两层结构**（底层全屏三图轮播 / 上层圆角浮层登录卡片，根治中间竖线）、
      三个展示数改成库中真实快照（10 / 15 / 20,774），**只改前端**（见第二十二节）

## 九、国密模块速查

`com.iot.common.crypto` 下三个工具类，**全系统只允许从这里调用国密算法**，
禁止在业务代码里手写 BouncyCastle 调用，否则算法参数（曲线、密文顺序、签名编码）很容易走偏。

| 类 | 职责 | 关键约定 |
|---|---|---|
| `Sm3Util` | 口令摘要、报文完整性、接口签名 | `hashPassword(明文, 盐)`，口径与 `02-data.sql` 一致 |
| `Sm4Util` | 遥测载荷、敏感字段落库 | 密文 = `Base64(IV[16] ‖ Cipher)`，CBC + PKCS7 |
| `Sm2Util` | 登录加密、密钥协商、设备签名 | 密文 **C1C3C2** 顺序；签名 **R‖S** 64 字节 |

跑单元测试（验证改动没破坏国密口径）：

```bash
cd backend
mvn -pl iot-common test
```

> 这两个约定是前后端联调最容易翻车的地方：C1C2C3 与 C1C3C2 解不出来只报「密文损坏」，
> DER 签名与 R‖S 签名长度对不上只报「验签失败」，两者都不会提示你参数错了。
>
> **第三个坑（实测踩到，比前两个更隐蔽）：C1 的 `04` 前缀。**
> 前端 `sm-crypto` 的 `doEncrypt` 返回的是 `C1(无前缀)‖C3‖C2`，
> 而标准与 BouncyCastle 要的是 `04‖C1‖C3‖C2`。少这 2 个十六进制字符，
> 后端报的是 `Invalid point encoding 0x2c`——`0x2c` 其实是 X 坐标的首字节，
> 被当成了点编码标志。8 字节口令：不补 04 是 **208** 位，补齐后 **210** 位。
> 现在由 `utils/sm2.js` 统一补齐（按长度精确判断，不靠猜），
> `Sm2Util.decrypt` 另有一层兜底，兼容不补前缀的第三方客户端。

## 十、认证接口（步骤 3，已跑通）

认证服务端口 **8081**，已注册到 Nacos，服务名 `iot-auth`。

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/api/v1/auth/captcha` | 取一张滑块验证码，返回两张图的 data URI |
| POST | `/api/v1/auth/captcha/verify` | 提交落点 x，通过后返回一次性 `ticket` |
| GET | `/api/v1/auth/public-key` | 取 SM2 公钥（130 位十六进制，04 开头） |
| POST | `/api/v1/auth/login` | 登录，返回 JWT + 角色 + 权限码 |
| GET | `/api/v1/auth/me` | 取当前登录用户信息（用于刷新页面后恢复会话） |
| POST | `/api/v1/auth/logout` | 退出，删除 Redis 白名单中的 jti |

> 业务调用一律走网关 `http://localhost:9000`，**不要直连 8081**：
> `/me` 依赖网关注入的 `X-User-Id`，绕过网关访问会被拒绝（这是防绕过的一道闸）。

### 验证码样例

带缺口背景图（`docs/images/captcha-bg.png`）与拼图块（`docs/images/captcha-piece.png`）
均为 Java2D 实时生成，随机建筑剪影 + 干扰线，每次不同。

### 登录链路的国密走向

```
前端 SM2 公钥加密口令  →  服务端 SM2 私钥解密
                              ↓
                   SM3(明文 + 盐) 与 sys_user.password 比对
                              ↓
                    签发 JWT，jti 写入 Redis 白名单
```

### 实测结果

| 场景 | 返回 |
|---|---|
| 滑块位置偏 40px / ticket 重放 | `40104` 验证码已过期或未通过 |
| 口令错误 | `40101` 用户名或口令错误（不区分账号是否存在） |
| 口令正确 | `code=0`，返回 token、`roles=["ADMIN"]`、6 条权限码 |
| 连续失败 5 次 | 账号锁定 15 分钟，`fail_count` 落库 |

> 注意：`fail_count` 必须落库且不能被回滚。登录方法加了 `@Transactional` 后，
> 抛业务异常会把失败计数的 UPDATE 一起回滚，防护直接失效——这是个很隐蔽的坑。

## 十一、网关（步骤 3b，已跑通）

网关端口 **9000**，服务名 `iot-gateway`，是**唯一对外暴露的业务入口**。
除白名单外，任何请求都要先过 JWT 验签 + Redis 白名单校验，才转发给下游。

### 路由表（运行中可直接查）

```bash
curl http://localhost:9000/actuator/gateway/routes
```

| 路由 ID | 路径 | 目标 |
|---|---|---|
| iot-auth | `/api/v1/auth/**` | `lb://iot-auth` |
| iot-device | `/api/v1/devices/**`、`/device-types/**`、`/device-groups/**` | `lb://iot-device` |
| iot-telemetry | `/api/v1/telemetry/**`、`/api/v1/overview/**` | `lb://iot-telemetry` |
| iot-alarm | `/api/v1/alarms/**`、`/api/v1/alarm-rules/**` | `lb://iot-alarm` |

`lb://` 表示从 Nacos 按服务名解析实例并做客户端负载均衡，
所以扩缩容不需要改网关配置——这是微服务网关相比 Nginx 静态 upstream 的核心价值。

### 免鉴权白名单

```
/api/v1/auth/login           /api/v1/auth/captcha
/api/v1/auth/captcha/verify  /api/v1/auth/public-key
/actuator/**                 /error        /favicon.ico
```

白名单写在 `iot.gateway.auth.whitelist`，**不在代码里硬编码**：
新增开放接口不改代码、不重新发版；评审时一眼能看清「哪些接口匿名可访问」。

### 身份透传

验签通过后，网关统一注入下面 4 个头，客户端自带的同名头会被**先删掉再写入**：

| 头 | 内容 |
|---|---|
| `X-User-Id` | 用户主键 |
| `X-Username` | 用户名（URL 编码，中文不会触发 Netty 头部非 ASCII 异常） |
| `X-User-Roles` | 角色码，逗号分隔，如 `ADMIN` |
| `X-Jti` | JWT ID，退出登录/踢人时按它定位 Redis 白名单记录 |

> 这套机制的前提是**下游服务不对外暴露**（Docker 内网 + 只映射网关端口）。
> 若服务端口能被外部直连，攻击者自己发 `X-User-Id: 1` 就能冒充管理员。
> 生产加固两条路：网络层限制访问源，或让网关对身份头做 HMAC 签名、下游验签。

### 实测结果（都是真跑出来的）

| 场景 | 结果 |
|---|---|
| 白名单接口（公钥） | `200`，无需 token |
| 无 token 访问 `/me` | `401`「未登录或登录已过期」 |
| 伪造 token | `401`，`code=40105` 登录凭证无效 |
| 只带 `X-User-Id: 1` 伪造身份 | `401`，头被网关清掉，不生效 |
| 完整链路：滑块 → 公钥 → SM2 加密 → 登录 → `/me` | `200`，userId=1、`roles=["ADMIN"]`、6 条权限码 |
| 退出登录后再用同一 token | `401`，`code=40105` 登录已失效（Redis 白名单已删） |
| 重启网关后用旧 token | 仍然有效（密钥一致 + 白名单在 Redis，网关本身无状态） |
| 80 个并发请求打到登录路由 | `40×200 + 40×429`，令牌桶 burst=40 精确生效 |
| 停掉 Redis 后用有效 token | `503`「鉴权服务暂时不可用」（fail-closed，不放行） |

### 三个刻意的设计

1. **关闭服务发现自动路由**（`discovery.locator.enabled=false`）。
   开启后会多出一批 `/IOT-AUTH/**` 这类隐式路径，而白名单匹配的是 `/api/v1/auth/**`，
   等于开了一个不受白名单约束的旁路——这类配置漏洞在真实项目里很常见。
2. **Redis 故障时 fail-closed**。白名单查不到就无法判断 token 是否被吊销，
   放行等于让已退出的凭证复活。管理后台用户量小，宁可 503 也不放宽。
   若将来接入海量 C 端设备，这个取舍需要重估（可降级为只验签 + 告警）。
3. **限流按 IP 放在登录路由上**。登录是最容易被撞库的入口；
   `replenishRate=20 / burst=40` 既不挡正常用户，也能把脚本爆破压到很低。
   注意 `X-Forwarded-For` 可伪造，部署在 Nginx/SLB 后面时必须由边缘代理覆写该头。

### 启动与验证

```bat
cd backend
mvn -pl iot-common,iot-auth,iot-gateway -am package
java -jar iot-auth\target\iot-auth-1.0.0.jar
java -jar iot-gateway\target\iot-gateway-1.0.0.jar
```

```bash
# 白名单直通
curl http://localhost:9000/api/v1/auth/public-key

# 未登录访问受保护接口，应返回 401
curl -i http://localhost:9000/api/v1/auth/me
```

## 十二、前端（步骤 3c，已跑通）

Vue 3 + Vite 6 + Element Plus + Pinia + vue-router，`sm-crypto` 负责 SM2。

```bash
cd frontend
npm install          # 首次，走 .npmrc 里的国内镜像
npm run dev          # http://localhost:5173
npm run build        # 产物在 dist/
```

> 开发期 `/api` 由 Vite 代理到网关 9000，所以**前端代码里的路径与生产完全一致**（都是 `/api/v1/...`），
> 且同源请求不触发 CORS，省掉一类只在开发期出现的问题。

### 目录结构

```
frontend/src/
├── api/        request.js（axios 拦截器）· auth.js（认证接口）
├── stores/     user.js（登录态、角色、权限）
├── router/     index.js（路由 + 守卫 + 刷新恢复会话）
├── layout/     AppLayout / SideMenu / AppHeader
├── views/      login（LoginView + SliderCaptcha）· overview · map · devices · monitor
├── components/ ModulePlaceholder.vue
├── utils/      sm2.js（SM2 加密封装）· token.js
└── styles/     index.css（主题变量 + 基础样式）
```

### 登录页做了什么

| 要素 | 实现 |
|---|---|
| 两层叠放布局 | 底层全屏三图轮播 + 上层浮层卡片（左侧品牌文案 / 右侧半透明登录卡片），中间无竖向分割线，窄屏隐藏左侧 |
| 图片轮播 | 3 张实景照片 + 3 屏文案共用 `index`，**10s 定时换张**、0.8s 横向滑动切换（相邻两张紧挨，无黑底 / 无空档），小导航栏进度同步、hover 暂停、可点击跳转（见第二十二节） |
| 滑块验证码 | Canvas 拖动拼图，失败抖动并**强制换一张**，成功后拿一次性 ticket |
| 口令加密 | 每次登录重新取 SM2 公钥 → `sm-crypto` 加密 → 只送密文 |
| 记住账号 | 只记用户名（**口令永不落盘**，这是有意的取舍，见下） |
| 会话恢复 | 刷新页面后凭 token 调 `/auth/me` 重建用户态，不用重新登录 |
| 顶栏探活 | 每 30s 打一次公钥接口，右侧显示「服务正常 / 异常」，答辩现场能看出服务是否在跑 |

![登录页](docs/images/login-page.png)

![登录后的布局](docs/images/overview-layout.png)

### 几个刻意的取舍

1. **「记住密码」改成「记住账号」**。参考图上是记住密码，但把口令（哪怕是密文）存进 localStorage，
   等于给 XSS 送一份可直接重放的凭证。token 本身有 2 小时有效期，够用。
   答辩被问到就说清这个取舍——比照着图做但留下隐患更好。
2. **滑块几何参数硬约束**：画布 320×120、拼图 52×52、纵向固定 y=24、容差 6px。
   这些数字全部来自后端 `CaptchaService` 的常量，前端只消费服务端返回的尺寸，不自己写死。
3. **失败即换图**。同一个 captchaId 的答案试过就不能再用，否则等于允许对同一张图暴力对齐。
4. **退出登录清两层**：Redis 删 jti（服务端）+ 前端清 token（客户端），
   只清一边会出现「点了退出，返回后又进去了」。
5. **侧边栏保留未开放菜单**。按截图保留「报警管理 / 规则引擎 / 通知中心 / 设备控制 / 统计分析」入口，
   点击提示「不在本期交付范围」。既与参考图对齐，又明确交付边界，比假装做过更稳。

### 天地图：两个密钥必须配对使用（已打通）

天地图 2024 年起要求 **`tk`（应用 Key）+ `sk`（安全密钥）** 同时携带，两个值都在
`frontend/.env.local` 里（由 `node tools/secrets.mjs materialize` 从加密保险箱还原，
**仓库里只有空模板**，见第二十三节），缺一个或填错都会 403，但错误码不同：

| 错误码 | 含义 | 真实原因 |
|---|---|---|
| `301001` | 非法key | `tk` 不对（比如把安全密钥当 tk 用了） |
| `301020` | 安全核验异常 / sk 码错误或丢失 | `tk` 对，但没带 `sk` |

实测结果（`vec_w` 第 3 级瓦片）：

| 请求 | 结果 |
|---|---|
| 仅 `tk` | 403 `301020` |
| 仅 `sk` | 418（服务端直接返回 HTML 拦截页） |
| `tk` + `sk` | **200，image/png，5255 字节** ✅ |
| `tk` + `SK`（大写） | 403 `301020`，参数名区分大小写 |

> `sk` 放在前端 URL 里，浏览器端一定可见——它的作用是把调用绑定到具体应用与域名，
> 不是真正的秘密。若要做到「sk 不暴露」，只能由后端代理瓦片请求；
> 本项目图省事直接放前端，答辩时把这个取舍说清楚即可。

### 地图抽象层（步骤 8 的地基，已可用）

```
src/map/
├── tianditu.js        URL 拼装、图层定义、subdomain 轮询、版权声明
├── MapProvider.js     接口定义 + 工厂（createMapProvider）
└── TiandituProvider.js  Leaflet 实现：瓦片、点位、聚合、气泡、定位、resize
```

![设备地图](docs/images/map-tianditu.png)

页面只依赖 `MapProvider` 的 7 个方法（`init / setDevices / updateState / focus /
fitDevices / resize / destroy`），换供应商只改工厂里的一个字符串。
这张截图里的底图、点位三态着色、聚合、气泡、列表联动都是**真实运行**的结果；
点位坐标取自 `dev_device` 种子数据，等步骤 8 接上 `/api/v1/devices/map?bbox=` 就换成真实接口数据。

几个实现细节：

- **`L.divIcon` 自绘 SVG**：默认蓝色水滴表达不了三态，换 png 又要处理 2x 屏；内联 SVG 只有几百字节
- **报警点外圈脉冲**：远距离扫一眼就能发现，不用逐点放大
- **`ResizeObserver` 主动 `invalidateSize`**：侧边栏收起/展开会改变容器宽度，Leaflet 自己感知不到，
  不处理就会出现「瓦片只画了左边一半」这种经典问题
- **底图 `filter: saturate(.86) contrast(1.04)`**：天地图默认偏艳，压一压后自定义点位更醒目


## 十三、设备管理（步骤 4，已跑通）

服务 `iot-device`，端口 **8082**，网关路由 `/api/v1/devices/**`、`/device-types/**`、
`/device-groups/**`、`/vendors/**`。

![设备管理](docs/images/device-manage.png)

### 接口

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/api/v1/devices` | 分页 + 关键字/类型/分组/状态/布防/校准筛选 |
| GET | `/api/v1/devices/stats` | 首页 8 个统计卡（30 秒 Redis 缓存） |
| GET | `/api/v1/devices/map` | 地图点位，支持 bbox 与筛选 |
| GET | `/api/v1/devices/export` | 导出 CSV（UTF-8 BOM，Excel 直接打开不乱码） |
| GET | `/api/v1/devices/{id}` | 详情 |
| POST | `/api/v1/devices` | 新增 |
| PUT | `/api/v1/devices/{id}` | 编辑 |
| DELETE | `/api/v1/devices/{id}` | 删除（**仅 ADMIN**） |
| POST | `/api/v1/devices/batch-delete` | 批量删除（**仅 ADMIN**） |
| POST | `/api/v1/devices/{id}/replace` | 设备替换（换表保留历史） |
| GET/POST/PUT/DELETE | `/api/v1/device-types` | 设备类型增删改查 |
| GET | `/api/v1/device-groups/tree?groupType=1\|2` | 行业 / 区域分组树（带设备数） |
| POST/PUT/DELETE | `/api/v1/device-groups` | 分组增删改（含移动子树） |
| GET | `/api/v1/vendors` | 厂商下拉 |

### 页面能力

- **8 个统计卡**：总数 / 在线 / 离线 / 禁用 / 告警设备 / 待校准 / 今日新增 / 24h 有上报
- **左侧分组树**：行业、区域两个维度切换，节点带「含子分组」的设备数，点击即筛选
- **筛选**：关键字（名称 / 编号 / 地址）、类型、状态、布防；分页可切 10/20/50/100
- **表格**：设备名称+编号、类型、分组、状态徽标、周期/校准、监测项（快照）、最后上报（相对时间）
- **操作**：新增 / 编辑 / 替换 / 删除 / 批量删除 / 导出 / 位置分享 / 类型管理

### 几个实现上的取舍

1. **「点父分组看全部设备」**：分组用物化路径 `path`，查询时转成
   `WHERE group_id IN (子树 id)`。不做这件事，用户点「排水」只看到直接挂的 2 台，
   子分组下十几台会凭空消失——这是同类后台最常见的体验缺陷。
2. **统计卡走 30 秒 Redis 缓存**，任何写操作主动删 key。8 个聚合值要扫全表，
   概览页高频访问；不缓存数据库会被自己的首页拖慢，缓存不清新用户改完设备看不到数字变化。
3. **设备替换 = 改原记录编号**，不新建记录。时序与告警都按 `device_id` 关联，
   id 不变历史天然连续；同时清空 `last_metrics` 与 `last_report_at`，
   避免新表还没上报就顶着旧表的数据。
4. **删除仅限 ADMIN**：网关只做认证，授权在服务内按网关注入的 `X-User-Roles` 判断。
   真正的按钮级权限需要把权限码也放进 JWT，当前只到角色粒度（已在代码注释里说明）。
5. **CSV 而不是 xlsx**：不引入 POI（10MB 依赖），Excel 双击可开；开头写 UTF-8 BOM，
   否则中文在 Excel 里必乱码。
6. **分页插件必须显式注册**：MyBatis-Plus 不注册 `PaginationInnerInterceptor` 时
   `selectPage` 不报错，而是静默返回全表——种子数据只有 10 条时根本测不出来。

### 这一轮顺手修掉的 5 个问题

| 问题 | 影响 | 修法 |
|---|---|---|
| `lock_until` 永远清不掉 | MyBatis-Plus 默认忽略 null 字段，登录成功后锁定时间仍留在库里 | 改用 `LambdaUpdateWrapper.set(field, null)` |
| 未知路径返回 500「系统繁忙」 | Boot 3.2 抛 `NoResourceFoundException`，被兜底处理器当成未预期异常 | 单独加 404 处理器 |
| 登录按钮可能连发两次请求 | 回车与点击各触发一次，`submitting` 在 `await` 之后才置位 | 同步置位 + 两个入口都绑定 |
| 登录失败后口令残留 | 用户容易反复点登录 | 失败即清空口令并换验证码 |
| `?redirect=` 可被指向站外 | 开放重定向 | 只放行以单个 `/` 开头的路径 |

## 十四、演示数据的地理真实性

### 数据从哪来

底图和地名注记全部来自**天地图官方 WMTS 服务**：

```
https://t{0-7}.tianditu.gov.cn/vec_w/wmts?SERVICE=WMTS&REQUEST=GetTile&VERSION=1.0.0
  &LAYER=vec&STYLE=default&TILEMATRIXSET=w&FORMAT=tiles
  &TILEMATRIX=16&TILEROW=25626&TILECOL=51642&tk=<应用Key>&sk=<安全密钥>
```

- `vec_w` 矢量底图 + `cva_w` 注记层，返回 `image/png`
- 用的是**浏览器端**那对 `tk` + `sk`（缺一个就 403，见第十二节）
- 把上面 URL 里的 `tk/sk` 换成自己的，粘到浏览器就能打开同一张瓦片

地名不是我编的，是注记层渲染出来的官方标注。

### 坐标怎么校准的

**先说结论：两种手段都要用，不能只信一种。**

最初地理编码调不通（后来发现是 User-Agent 问题，见下节），于是先用「看图读格」定位：

1. 把瓦片拼成 **z=16** 底图，叠加 **0.002°** 经纬度网格
2. 在图上逐字读出每个机构注记所在的格子
3. 把候选点画回同一张图，看是否压在注记上，偏了就修

地理编码通了之后，再拿它和看图结果**交叉验证**——
因为实测发现地理编码会匹配错（下文有 179 公里和 2 公里的反例），
看图也会读错（下文有 z=15 读偏 3 个点的反例）。
**两个都不可靠，但错法不同，互相能补上。**

证据图在 `docs/proof/`，每张都带请求 URL 和中心坐标：

| 图 | 覆盖区域 | 用于核对 |
|---|---|---|
| `z6_airport.png` | 中川机场 | 航站楼、贵清路、机场路 |
| `z6_cs.png` | 主城区中南 | 栖霞湖公园、瑞岭名郡学校、两家银行、体育公园 |
| `z6_mid.png` | 主城区中部 | 兰州电力科学研究院、纬四/六/八路、华山路 |
| `z6_ne.png` | 职教园区 | 甘肃卫生职业学院附属医院、纬二十六路、科教路 |
| `final_mid.png` | 主城区 6 点复核 | 微调后逐点确认，误差 < 100m |

### ⚠️ 一个必须记下的坑：看得见 ≠ 读得对

**第一版我是在 z=15 图上读的，10 个点位里错了 3 个**：

| 设备 | 曾填的坐标 | z=16 复核结果 |
|---|---|---|
| 萃珠湖公园液位计 | 103.680, 36.4795 | 实际是**纬三路×环湖西路**，旁边是栖霞湖 |
| 甘肃财贸职业学院 | 103.7295, 36.5495 | 科教路旁**空地**，图上无任何学院注记 |
| 第七小学井盖 | 103.713, 36.4765 | **水秦快速路**旁城郊，图上无学校 |
| 公共资源交易中心 | 103.686, 36.489 | 实际在 103.6685，**偏了 1.6 公里** |

原因：z=15 的注记字小且密集，把名字读到了相邻的格子里。**z=15 只能定位片区，
落到具体坐标必须 z=16 逐点复核**——这条写在这里，省得以后有人重走一遍。

### 现在的台账（全部 z=16 逐字确认）

| # | 设备 | 锚点 | 类型 | 行业 |
|---|---|---|---|---|
| 1 | 中川机场航站楼东区供水流量计 | 兰州中川国际机场 | 流量计 | 供水 |
| 2 | 中川机场航站楼西区回水流量计 | 同上西侧 | 流量计 | 供水 |
| 3 | 兰州新区公共资源交易中心供热隔压站 | 公共资源交易中心 | 供热隔压站 | 市政 |
| 4 | 兰州新区经济合作局供水流量计 | 经济合作局 | 流量计 | 供水 |
| 5 | 兰州新区瑞岭名郡学校污水检查井监测 | 瑞岭名郡学校 | 井盖监测 | 污水管网 |
| 6 | 中国农业银行兰州新区支行燃气报警器 | 农行新区支行 | 可燃气体报警器 | 燃气 |
| 7 | 栖霞湖公园雨水调蓄池液位计 | 栖霞湖公园 | 水位计 | 雨水管网 |
| 8 | 兰州新区体育公园污水检查井监测 | 体育公园 | 井盖监测 | 污水管网 |
| 9 | 兰州电力科学研究院食堂燃气压力表 | 电力科学研究院 | 燃气压力表 | 燃气 |
| 10 | 甘肃卫生职业学院附属医院供水流量计 | 学院附属医院 | 流量计 | 供水 |

分布跨度约 **15 公里**（机场 → 主城区 → 职教园区），坐标误差 **< 100m**。

### 服务端 Key：能用，但有一个很坑的前提

**我先前判断「服务端 Key 不可用」是错的**，真正的拦路条件是 **User-Agent**。

同一个 Key、同一个接口，只换请求头：

| User-Agent | 结果 |
|---|---|
| `Mozilla/5.0`（浏览器） | `403 {"code":301013,"msg":"权限类型错误","resolve":"Key权限类型为:服务器端，请使用服务器端访问！"}` |
| `curl/8.5.0` | **`200 {"msg":"ok","location":{"lon":"103.6151","lat":"36.50779"},...}`** |
| Chrome 直接打开该 URL | 同样 301013 |

天地图的服务端 Key 会检测 UA，**UA 里带 Mozilla 就判定为「浏览器在调服务端接口」直接拒绝**。
那句「请使用服务器端访问」是字面意思——它要的是「非浏览器的请求方式」，不是「换一种 Key」。
这个文案极易误导，我一开始就被它带偏，绕了一大圈。

顺带排除的其它可能：

| 怀疑点 | 验证结果 |
|---|---|
| IP 白名单没生效 | 出口 IP 连续 5 次都是 `36.142.45.162`，**稳定且在白名单内** |
| 网络被墙 / 代理干扰 | 响应头含 `HWWAFSESID`（华为云 WAF 会话），说明请求已到达天地图网关 |
| 服务端 Key 调瓦片也报同样错误 | 是的 → 证明 301013 是「类型与接口不匹配」的通用码，文案方向不可信 |
| `administrative` 接口 418 | 是 WAF 拦截（返回 HTML 不是 JSON），与 Key 无关 |

所以现在 `tools/geocode_check.py` 里固定写 `User-Agent: curl/8.5.0`，**别改成 Mozilla**。

### 地理编码 vs 看图：谁更准？

有了可用的地理编码，正好做一次对照。结论是 **地理编码并不比看图准**：

| 关键词 | 地理编码返回 | 图读值 | 偏差 |
|---|---|---|---|
| 甘肃卫生职业学院附属医院 | 103.73691, 36.54686 | 103.7370, 36.5465 | **41 m** ✓ |
| 兰州新区瑞岭名郡学校 | 103.68108, 36.48125 | 103.6805, 36.4805 | 98 m ✓ |
| 兰州电力科学研究院 | 103.70033, 36.50024 | 103.6985, 36.4995 | 183 m |
| 兰州中川国际机场 | 103.61510, 36.50779 | 103.6150, 36.5110 | 356 m |
| 栖霞湖公园 | 103.67399, 36.47460 | 103.6690, 36.4735 | 461 m |
| **兰州新区经济合作局** | **102.9146, 34.9924** | 103.6750, 36.4875 | **179 km** ✗ 匹配到甘南州 |
| **兰州新区体育公园** | 103.67395, 36.48920 | 103.6675, 36.4715 | **2047 m** ✗ 匹配到城区北部 |
| **中国农业银行兰州新区支行** | 103.68492, 36.47952 | 103.6885, 36.4785 | 338 m ✗ 落在**中国银行**旁 |

两条教训：

1. **地理编码返回的是「关键字匹配到的 POI」**，不是「这个机构在哪」。
   「兰州新区经济合作局」被匹配到 179 公里外，返回的 `level` 还标着「区县及以上级行政区划」，
   说明它根本没找到这个 POI，退化成行政区划匹配。**看 `level` 字段能识别这种劣化**。
2. **重名机构会被匹配错**。瑞岭名郡学校那一带同时有中国银行、中国建设银行、中国农业银行，
   地理编码给的点落在**中国银行**旁边——如果直接用，点位就标到别人家门口了。

所以最终采用了**交叉验证**策略：

- 两者差 < 300m → 视为互相印证，取地理编码值（官方 POI 更规范）
- 两者差 > 1km 或地理编码 `level` 是行政区划 → 判定地理编码失败，保留图读值
- 300m–1km 之间 → 上 z=16 看图片再定

成品见图 `docs/proof/final_mid.png`。校验工具：

```bash
python tools/geocode_check.py              # 全量校验，输出偏差与判定
python tools/geocode_check.py --kw 栖霞湖公园  # 单个关键词
```

> 答辩时这段可以讲成一个方法论：**两个独立的粗定位手段互相印证，冲突处人工仲裁**，
> 比只信一种手段可靠。同时也说明「有接口不等于有精度」。

### 顺带修掉的两处数据不自洽

1. **告警与设备类型对不上**：原数据里「水位计」上报 `pressure` 超限，
   而 `pressure` 不是水位计的物模型字段。现在五条告警都对得上：
   流量计报压力低、燃气表报超压、报警器与井盖报电池欠压。
2. **规则绑死设备类型**：`管网压力超上限/下限` 原只绑 `type_id=3`（燃气压力表），
   但供水流量计同样上报 `pressure`，规则永远不触发。改为 `device_type_id=NULL`。

### 前端指标映射同时补全

`last_metrics` 新增 `instantFlow` / `tilt` / `pressureIn` / `gasConcentration` 等字段码，
`utils/metrics.js` 已补齐中文名与单位，并新增 `metricEntries()`：

- 统一过滤「标志位为 0」的字段（`overPressure: 0` 摊在表格里会变成「超压 0」的噪音）
- 设备列表、地图气泡共用同一份逻辑，避免三处各写一遍、改规则时漏一处

## 十五、报警管理（模块 6，已跑通）

### 范围调整：删掉 4 个「未开放」占位项

侧边栏原来有 5 个标着「未开放」的按钮：报警管理 / 规则引擎 / 通知中心 / 设备控制 / 统计分析。
这一轮只保留**报警管理**并做成真实模块，其余 4 项删除。判断依据是「有没有数据基础」：

| 菜单 | 是否有表 / 接口 | 处理 |
|---|---|---|
| 报警管理 | `alarm_record` + `alarm_rule`，已有 5 条真实告警 | ✅ 做成模块 |
| 规则引擎 | 只有 `alarm_rule` 阈值字段，无规则编排能力 | 删（阈值在告警详情里可见） |
| 通知中心 | **无消息表、无发送通道** | 删 |
| 设备控制 | **无指令下发通道**（MQTT 只做上行） | 删 |
| 统计分析 | 与监测概览的「报警分析」重复 | 删 |

留着点不动的灰按钮，评审看到的不是「规划完整」，而是「做不完」。

### 为什么是独立服务而不是塞进 iot-device

网关在步骤 1 就预留了 `iot-alarm` 路由（`/api/v1/alarms/**`、`/api/v1/alarm-rules/**`），
服务名当时就定了。这次只是把空启动类填上业务，路由一行没改：

```yaml
- id: iot-alarm
  uri: lb://iot-alarm
  predicates:
    - Path=/api/v1/alarms/**,/api/v1/alarm-rules/**
```

> **端口是 8084 不是 8083**：宿主机 8083 已被 EMQX 容器占用
> （compose 里 `8083:8083` 是 MQTT over WebSocket），服务起在 8083 会直接
> `Port 8083 was already in use` 退出。

### 状态机（这个是本模块的核心）

```
  0 待处理 ──确认──> 1 处置中 ──处置完成──> 2 已处置（终态）
     └──────────────标记误报──────────────> 3 误报（终态）
                          ↑
                   1 处置中 也可直接标记误报
```

四个刻意的设计：

1. **「确认」与「处置」分开**。确认 = 我看到了、我认领；处置 = 我修好了、写清做了什么。
   合成一步就查不出「谁在看、谁在修」，值班交接接不上。
2. **允许从待处理直接处置**。现场常常一边打电话一边就修好了，强制先确认再处置只会让人多点一次。
   这种路径下会**自动补上确认时间**，否则时间线里出现「没确认就处置了」的断点。
3. **误报单独一个状态，不进「已处置」**。误报率高说明阈值设得不对，这个数字必须单独看得见，
   否则调规则时没有任何依据。这也是告警表不设 `del_flag`、不提供删除接口的原因——
   告警是审计数据，删掉等于销毁证据。
4. **误报仅管理员可操作**。它会进统计口径、并成为调整阈值的依据，属于影响全局判断的动作。
   前端按钮对非管理员置灰并给出原因，后端 `OperatorSupport.requireAdmin` 兜底。

### 并发怎么处理（面试常问）

所有状态变更都用**带条件的 UPDATE**，不是「先查再改」：

```sql
UPDATE alarm_record SET status = 1, confirm_time = NOW(), handler_id = ?
 WHERE id = ? AND status = 0
```

两个人同时点确认时，第二条影响行数是 0，据此返回 `40903 数据状态已变更，请刷新后重试`。

> 如果写成「先 select 判断状态再 update」，中间的时间窗足够让两个请求都通过检查，
> 同一条告警被处置两次、处置人互相覆盖——这是这类后台最典型的数据错乱来源。

为此在 `ResultCode` 里新增了 `STATE_CONFLICT(40903)`：既不是参数错（400）也不是服务端错（500），
单独给一个码，前端才能提示「刷新看看」而不是「系统繁忙」。

### 接口

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/api/v1/alarms` | 分页。支持 level / status / onlyOpen / deviceId / metricKey / keyword / startTime / endTime |
| GET | `/api/v1/alarms/stats` | 6 个统计卡 |
| GET | `/api/v1/alarms/{id}` | 详情（带设备名、类型、规则名、处置人） |
| POST | `/api/v1/alarms/{id}/confirm` | 0 → 1 |
| POST | `/api/v1/alarms/{id}/handle` | → 2，说明必填（≤500 字） |
| POST | `/api/v1/alarms/{id}/false-alarm` | → 3，仅 ADMIN |

`onlyOpen` 单独做一个参数而不是让前端传 `status=0,1`：**「未闭环」是会随状态机扩展而变化的业务概念**，
以后加了「挂起」也要算进来。让前端拼状态码列表，等于把业务定义漏到界面上。

### 列表为什么用 JOIN，而设备列表用内存补名称

设备服务是「查回来再在内存里补类型名/分组名」，理由是那几张表都是几十行的小表。
告警不一样：它是只增不删的流水表，一年几十万行，而且**历史告警关联的设备可能已被删除**。
所以这里 LEFT JOIN 四张表，并用 `COALESCE(d.device_name, a.device_no)` 兜底——
设备没了至少还能显示编号，比一行空白强。

### 实测记录（都是真跑出来的）

```
确认 #18（0→1）                  HTTP 200  code=0      已确认，告警进入处置中
重复确认 #18（应 40903）          HTTP 200  code=40903  该告警已确认、正在处置中，无需重复确认
处置 #18 空说明（应 400）          HTTP 400  code=400    remark: 请填写处置说明
处置 #18（1→2）                  HTTP 200  code=0      处置完成
重复处置 #18（应 40903）          HTTP 200  code=40903  该告警已处置完成，不能再处置
标记误报 #19（1→3）              HTTP 200  code=0      已标记为误报
未登录访问 /api/v1/alarms        HTTP 401
```

统计接口实测返回：

```json
{"total":5,"pending":2,"processing":1,"handled":1,"falseAlarm":1,
 "todayNew":2,"severeOpen":1,"openDevice":3,"avgHandleMinutes":52}
```

`avgHandleMinutes` 只统计 `handle_time` 非空的样本：把未处置的算进去，
平均值会随「积压多久」一起涨，指标就失去意义了。

### 顺手修掉的一个全局问题：时间格式带 `T`

接口返回的是 `2026-11-30T08:05:00`，表格里直接显示成 ISO 格式。
根因是各服务 `application.yml` 里的 `spring.jackson.date-format` **只对 `java.util.Date` 生效**，
对 JSR-310 的 `LocalDateTime` 无效。

在 `iot-common/config/JacksonConfig.java` 统一注册了 `LocalDateTimeSerializer`（`yyyy-MM-dd HH:mm:ss`），
**只改序列化不改反序列化**——出参格式是给人看的，入参格式是给机器用的，后者应该尽量宽容，
收紧入参会让老前端传 ISO 时直接 400。

放在 common 而不是各服务里，是因为写 4 遍必然会「改一次忘一处」，
最后出现「设备页正常、告警页还是 T」这种说不清是谁的问题。

> 调试中还踩到一个坑：`@Select` 里如果**没有** `<script>` 包裹，MyBatis 不按 XML 解析，
> 此时写 `&gt;=` 会原样发给 MySQL 报语法错误；**有** `<script>` 则必须写 `&gt;=`，
> 写裸 `>` 会被当成 XML 标签。两种情况的表现分别是「SQL 语法错误」和「条件永远不生效」。

### 页面

- 6 个统计卡：待处理 / 处置中 / 今日新增 / 严重未闭环 / 涉及设备 / 平均处置时长
- 筛选：关键字（设备名·编号）、级别、状态、时间范围、「只看未闭环」
- 表格：级别色标、设备名+编号、`实际值 vs 阈值` 双行展示、规则、发生时间、持续时长、状态、处置人
- 操作：确认 / 处置 / 误报 / 详情；已闭环的行只留「详情」
- 详情抽屉：`发生 → 确认 → 处置` 时间线，比堆字段更容易看懂来龙去脉
- 处置弹窗：常用理由快捷标签（现场已复位 / 更换电池 / 疏通探头……），避免人人都写「已处理」
- 侧边栏未闭环告警数角标：60 秒轮询 + 路由切换即刷新

> 「触发指标」列为什么显示两行 `0.05 MPa` / `阈值 0.1 MPa`：只给一个值，运维第一反应
> 都是「按这个阈值算到底超没超」，把阈值摆出来能省掉一次心算。

截图见 `docs/images/alarm-manage.png`、`docs/images/alarm-detail.png`。

## 十六、数据接入（步骤 5，已跑通）

### 链路

```
iot-simulator ──MQTT(QoS1)──> EMQX 5.7(1883) ──订阅 iot/+/telemetry──> iot-telemetry(8085)
                                                                        ├─> MySQL  ts_telemetry（时序）
                                                                        ├─> MySQL  dev_device（快照/在线态）
                                                                        ├─> Redis  快照缓存 + 告警计时/静默
                                                                        └─> MySQL  alarm_record（规则触发）
```

现在**页面上「最后上报」会真的跳、告警会真的新产生**，不再是一批写死的种子数据。

### 主题与报文

```
上行  iot/{deviceNo}/telemetry
报文  {"ts":1764490000000,"metrics":{"pressure":0.42,"battery":13.6,"signal":42}}
```

- **设备编号放在主题里，不放在报文里**。主题可以被 EMQX 的 ACL 精确约束
  （每台设备只能往自己的主题发），而报文里的编号是可以伪造的。
- 接入端同时兼容扁平报文 `{"pressure":0.42}`：现场模组厂商各有习惯，
  让接入层容忍两种形状，比要求每家电厂改固件现实。
- 布尔值自动转 1/0（不少模组把 `vibration` 报成 `true/false`，而时序表存 decimal）。

### 接入服务的四个关键点

**1. `cleanSession=true` 必须在 `connectComplete` 里重新订阅**

只用启动时 subscribe 一次的做法，断网重连后订阅关系全部失效，
表现是「服务健康检查正常、进程也在跑，但一条消息都收不到」——
监控上只能看到「数据曲线莫名停了」。所以订阅动作放在回调里，首连和每次重连都执行。

**2. MQTT 回调线程里绝不写库**

Paho 的回调只有一条线程，在上面做 JDBC 会阻塞后续消息确认，反向压死 Broker 推送窗口。
这里回调只把任务丢进队列，由独立线程池消费；队列满了用 `CallerRunsPolicy` 形成背压，
**宁可慢，也不静默丢数据**。

**3. 规则判断的三层过滤**（缺一层就会告警风暴或漏报）

| 层 | 规则字段 | 作用 |
|---|---|---|
| 阈值 | `compare_op` + `threshold` | GT / LT / EQ / GTE / LTE |
| 持续时长 | `duration_seconds` | 连续越界 N 秒才报，第一次越界只记起点 |
| 静默期 | `silence_minutes` | 同一设备同一规则不重复刷屏 |

状态放在 Redis（`iot:alarm:breach:*` / `iot:alarm:silence:*`）而不是内存 Map：
接入服务一旦扩成多实例，相邻两条消息可能落在不同实例上，内存态会让「连续 60 秒」永远凑不满。

静默期内**不删 breach 起点**：这样静默一结束、设备仍然异常时能立刻再报一条，
不会「报一次就永远哑掉」。

**4. 离线判定靠「扫」而不是靠「断开事件」**

设备挂掉的方式里，断电和断网在 TCP 层往往没有 FIN，要等 keepalive 超时才发现，
有的模组还会保留半开连接很久。统一按「多久没上报」判断，对所有故障方式都成立。
接入服务重启也不需要补偿逻辑——拿 `last_report_at` 一扫，该离线的自然被标离线。

### 模拟器（`iot-simulator`，独立进程）

不是业务服务，不注册 Nacos、不起 web 容器，单独成模块是为了**保证生产包里不会混进造数据的代码**。
`application.yml` 里的数据库口令是 `${IOT_DB_PASSWORD}` 且**无默认值**，所以启动前必须先注入保险箱环境变量。

```bat
REM 推荐：自动解密保险箱并注入环境变量，前台运行、Ctrl+C 停止
start-simulator.bat
```

```bash
# 等价的手工启动（先注入 IOT_* 环境变量）
java -jar iot-simulator/target/iot-simulator-1.0.0.jar

# 演示用：2 秒一轮、异常率 30%，几十秒就能看到告警
java -jar iot-simulator/target/iot-simulator-1.0.0.jar \
     --sim.interval-seconds=2 --sim.fault-rate=0.3

# 联调用：只发一轮就退出
java -jar iot-simulator/target/iot-simulator-1.0.0.jar --sim.once=true
```

- **每台设备一条独立 MQTT 长连接**，ClientID = `iot-simulator-<deviceNo>`，
  不是「一条连接换 10 个主题发」。EMQX 面板连接数因此 = 10 台设备 + 1 个订阅端 = **11**，
  详见第二十四节。
- **从 `dev_device.last_metrics` 读字段码**，而不是写死一批指标：台账改了、物模型加了新字段，
  模拟器下一轮自动跟上。写死的话，设备一改名，上报就会因「设备未登记」被整条丢弃。
- 数值不是均匀随机，而是按字段给「区间 + 步长」做随机游走：压力在 0.4 附近小幅抖动、
  累计流量按「瞬时流量 × 时长」累加、电池缓慢掉电。均匀随机画出来的是一条噪点带，一眼假。
- **异常注入持续 `fault-ticks` 轮**（默认 24 轮 ≈ 2 分钟），必须大于
  `duration_seconds / interval`，否则压力类规则永远不会触发——这不是 bug，
  正是持续时长过滤在起作用。
- 模拟器会**持续写入遥测与告警**，所以没有放进 `start-all.bat` 常驻；
  演示完关掉窗口即可。同一时刻只跑一个实例（相同 ClientID 会互相顶下线）。

### 实测记录

```
[一次性] 10 条消息 → 入库 50 个指标点，dropped=0，generatedAlarms=2（电池欠压，duration=0 立即报）
[持续]   220 条消息 → 1100 个指标点，规则触发 8 条告警，queueSize=0
[压力]   首次越界 19:02:47 → 告警 19:03:50，正好 60 秒后，与 duration_seconds=60 吻合
[离线]   把 last_report_at 改成 20 分钟前 → 15 秒后被判离线，dev_online_log 写入
         「超过 300 秒未上报」
```

同一时刻的 Redis 状态，能直接看出三层过滤在干什么：

```
iot:alarm:breach:2:2     ← 设备2 规则2 已越界，正在累计 60 秒
iot:alarm:breach:4:2     ← 同上
iot:alarm:silence:6:3    ← 设备6 电池欠压刚报过，60 分钟内不再报
iot:alarm:silence:8:3
```

### 接口

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/api/v1/telemetry/stats` | 接入自检：MQTT 是否连通、收到/入库/丢弃条数、队列长度、今日入库行数 |
| GET | `/api/v1/telemetry/series` | 指标趋势（按时间桶聚合 avg/min/max），粒度不传则按跨度自动选 |

`/stats` 的三组数字刻意分开给，用来回答「数据为什么不动了」：
`receivedMessages=0` 说明链路断了；`received` 与 `accepted` 差值大说明报文或台账有问题；
`todayPoints=0` 才是真的没写进去。

### 一个坑：`MAXVALUE` 是 MySQL 保留字

趋势查询最初写成 `MAX(metric_value) AS maxValue`，直接报
`line 4 附近语法错误`——因为 `MAXVALUE` 是分区语法的保留字
（`VALUES LESS THAN (MAXVALUE)`，而 `ts_telemetry` 正好是按时间分区建的表）。
换成 `max_value` 即可。报错信息完全指不到真正原因，这条值得记。

### 端口表（更新）

| 端口 | 用途 |
|---|---|
| 1883 | MQTT TCP（EMQX） |
| 8083 | MQTT over WebSocket（EMQX 容器映射，`8083:8083`） |
| 18083 | EMQX Dashboard |
| 13306 | MySQL（容器映射） |
| 6379 | Redis |
| 8848 | Nacos |
| 8081 / 8082 / 8084 / 8085 | 认证 / 设备 / 告警 / 数据接入 |
| 9000 | 网关（唯一对外入口） |

## 十七、监测概览与监测详情（步骤 6/7，已跑通）

两个页面原来都是 `ModulePlaceholder` 占位（只写「本版本未开放」和一堆计划条目）。
这一轮全部换成真实页面，数据全部来自真实接口，**没有一处写死的数字**。

### 新增的三个聚合接口

| 方法 | 路径 | 用途 |
|---|---|---|
| GET | `/api/v1/alarms/trend?days=7&unit=day\|hour` | 告警趋势，按天或按小时 |
| GET | `/api/v1/alarms/top-devices?days=7&limit=6` | 高发设备排行（未闭环优先） |
| GET | `/api/v1/telemetry/presence?deviceId=` | 本次在线时长与离线原因 |

### 监测概览

一屏回答四个问题：**有多少设备、多少告警、哪些设备最该先管、链路还活着吗。**

- 6 个 KPI：设备总数 / 在线率 / 离线设备 / 今日告警 / 未闭环告警 / 平均处置时长
- 报警趋势：柱=新增、线=当日未闭环，支持近 7 / 14 / 30 天
- 处置状态分布、设备状态分布（环形图）
- 高发设备排行：**点击直接跳到该设备的监测详情**
- 接入链路自检：MQTT 是否连通、今日入库点数、丢弃数、队列积压
- 最新未闭环告警 5 条，点击跳到报警管理的对应详情（`/alarms?id=`）
- 每 30 秒自动刷新一次计数，页面挂着不会停在进页面那一刻的数字上

### 监测详情

- 左侧设备列表（搜索 + 状态点 + 告警标记），选中项左侧有高亮条
- 头部：名称、编号、类型、**分组全名**、地址、最后上报、本次在线时长、安装日期
- 三个 Tab：
  - **监测数据**：每个指标一张曲线卡（信号 / 电量 / 一次侧压力 / 二次侧压力 / 温度），
    时间范围 1 小时 / 6 小时 / 24 小时 / 7 天，聚合粒度可手动指定
  - **报警记录**：该设备的全部告警，带级别色标与处置状态，底部可跳到报警管理
  - **设备详情**：档案字段 + 最近一次上报的指标快照
- 支持 `/monitor?deviceId=4&tab=alarm` 深链，从概览排行或报警页跳过来能直接落到对应视图

### 四个值得记的点

**1. 每个指标单独一张图，不叠在一张图上**

压力是 MPa、流量是 m³/h、温度是 ℃、电量是 %。四条量纲不同的线叠在一张图上，
读者只能看到「最陡的那条」，另外三条被压成直线，等于白画。
所以按指标拆卡，横轴对齐、纵向各自缩放，扫一眼就能看出哪项在异常。
`min/max` 不画线，放进 tooltip——三条线叠在一起反而看不清。

**2. 趋势查询不能用 `FLOOR(UNIX_TIMESTAMP/N)*N`**

第一版是这么写的，结果**整张趋势图全是 0**。原因：`UNIX_TIMESTAMP` 按 UTC 算，
对 UTC+8 来说「按天取整」得到的是北京时间 08:00，而 Java 侧补空桶用的是 00:00，
两边 key 对不上，所有真实数据都被丢掉。改用
`STR_TO_DATE(DATE_FORMAT(occur_time, #{fmt}), #{fmt})` 在会话时区里取整，当场正常。

> 这类「SQL 看着对、结果全空」的问题，最省时间的排查方式是**先看返回的桶时间**：
> 如果桶是 08:00:00 而代码按 00:00 补，基本就是时区问题。

**3. `groupPath` 存的是 id 链，不是名称**

`dev_group.path` 长这样：`/4/5/`。直接显示就是「2」「/2/」这种数字。
在 `DeviceService.enrich()` 里补了 `groupFullName`（用已查回来的 groupMap 把 id 翻成名称，
拼成「排水 / 污水管网」），前端直接用，不再各自解析。

**4. 小数位数：`0.0999` 显示成 `0.1` 会被当成假告警**

告警表格里「触发值 / 阈值」并排显示时，`0.0999` 按两位小数四舍五入就是 `0.1`，
和阈值 `0.1` 摆在一起，看起来就是「0.1 低于 0.1」——运维第一反应是规则配错了。
现在小于 1 的量（压力、液位、倾角）保留 4 位，其余仍按 2 位。

### 顺带做的两件小事

- **ECharts 按需引入**：`import * as echarts from 'echarts'` 会把地图、3D、关系图全打进来，
  产物 1037 KB（gzip 344 KB）。只注册折线/柱状/饼 + 必要组件后降到 **521 KB（gzip 176 KB）**。
- **删掉 `ModulePlaceholder.vue`**：两个占位页换掉后它已经没有任何引用，留着就是死代码。

### 实测

```
GET /api/v1/alarms/trend?days=7        → 7 个桶，11-27:1 / 11-28:1 / 11-29:1 / 11-30:17，空的天补 0
GET /api/v1/alarms/trend?days=24&unit=hour → 按整点分桶，19:00 有 15 条
GET /api/v1/alarms/top-devices?days=7  → 经济合作局 4/4、电力科学研究院 3/4、机场西区 2/3 …
GET /api/v1/telemetry/presence?deviceId=3 → online=true, since=08:00:05, minutes=682
```

截图：`docs/images/overview.png`、`monitor.png`、`monitor-alarm.png`、`monitor-info.png`。

---

## 十八、账号与权限边界（收口，已实测）

### 可登录账号

| 账号 | 口令 | 角色 | 姓名 | 部门 |
|---|---|---|---|---|
| `admin` | `admin123` | ADMIN 系统管理员 | 张管理员 | 兰州新区城市运行管理中心 |
| `operator` | `operator123` | OPERATOR 运维人员 | 李运维 | 兰州新区水务集团 |

口令传输用 SM2 加密，库内存的是 `SM3(明文 + salt)`（`salt = a1b2c3d4e5f60718`）。
明文只在 `sql/02-data.sql` 的注释里出现一次，代码里没有硬编码；连续失败 5 次锁定 15 分钟。
库里第 3 个角色 `VIEWER`（访客，只读）目前**没有账号**，只作为角色定义存在。

### 权限矩阵

| 操作 | ADMIN | OPERATOR | 判定位置 |
|---|---|---|---|
| 设备台账读 / 详情 / 地图点位 / 导出 CSV | ✅ | ✅ | 网关认证后即放行 |
| 设备类型、分组树、厂商读 | ✅ | ✅ | 同上 |
| 告警读 / 确认 / 处置 | ✅ | ✅ | 仅需 `X-User-Id` |
| 新增 / 修改 / 删除设备、批量删除、设备替换 | ✅ | ❌ 403 | `DeviceController` → `RoleGuard.requireAdmin` |
| 设备类型 / 分组的增改删 | ✅ | ❌ 403 | `DeviceMetaController` → 同上 |
| 标记误报 | ✅ | ❌ 403 | `AlarmController` → `OperatorSupport.requireAdmin` |

前端按 `useUserStore().isAdmin` 隐藏新增、批量删除、类型管理、行内编辑/删除按钮；
运维账号的行操作变成「查看」（跳监测详情），并显示灰色提示「当前为运维账号，仅可查看与导出」。
报警管理里「标记误报」对运维禁用并给出 tooltip。**前端隐藏只是体验，真正的拦截在服务端。**

### 收口前发现的问题

审计时发现 `DeviceController` 的 `create/update/delete/batchDelete/replace`、
`DeviceMetaController` 的类型与分组共 6 个写接口，都只做了网关认证、**没有判角色**——
`operator` 登录后可以直接新增设备、改类型名、删分组。类型和分组是全局共享字典，
改一个名字会波及所有引用它的设备，属于「影响面被低估」的写操作。
本轮给这 11 个写接口逐一在方法体第一行补上 `RoleGuard.requireAdmin(roles, action)`，
连同告警侧原有的误报校验，全部写操作收归 ADMIN。

> 一个容易漏的顺序：`@Valid` 在进入方法体**之前**执行，所以非管理员提交字段不合法的请求时，
> 拿到的是 400「设备编号不能为空」而不是 403。泄漏的只是「哪些字段必填」这类公开规则，可以接受；
> 若要严格先判角色，得去掉 `@Valid` 改为手工调用校验器。

### 实测（本轮重跑，全部使用不存在的 id，不产生任何数据残留）

```
读   设备分页 / 导出CSV（无角色头）      → code=0 / HTTP 200
写   OPERATOR 删设备 / 删类型 / 删分组    → code=403「没有权限执行「…」，请联系管理员」
写   ADMIN    删设备                    → code=0（放行）
写   ADMIN    删类型（id 不存在）        → code=404「设备类型不存在」← 证明已进方法体，不是 403
读   告警分页（无角色头）               → code=0
写   OPERATOR 确认告警（id 不存在）      → code=404「告警不存在」← 运维可进该接口
写   OPERATOR 标记误报                  → code=403
写   ADMIN    标记误报（id 不存在）      → code=404 ← 证明放行
网关 未登录访问 /api/v1/devices         → HTTP 401「未登录或登录已过期」
```

业务失败统一是 **HTTP 200 + body 里的 `code`**（403 / 404 / 40903），只有网关鉴权失败用真 401/503，
所以判断权限结果要读 `code`，不能只看 HTTP 状态码。

验证画面：`docs/images/devices-admin.png`、`devices-operator.png`。
本轮改完重新打了 `iot-device`（19:31）、`iot-alarm`（19:19）的 jar 并重启进程，
上述结果是**修复后运行中的服务**返回的，不是源码静态检查。
清理动作：验证期间产生的 `TEST_X` / `PERM_TEST_01` / `perm_type` / `tmp_type` 已物理删除，
告警 `id=38` 已回滚为待处理（status=0），库中仍是 10 台设备、10 个类型、9 个分组。

### 已知边界（答辩会被问）

- 身份完全依赖网关注入的 `X-User-Roles` 等头。**下游服务若能被绕过网关直连，
  攻击者伪造 `X-User-Roles: ADMIN` 就能提权**——本次验证正是直连 8082 模拟透传头，
  反过来印证了这一点。生产必须二选一：网络层禁止外部访问服务端口，或网关对身份头做
  HMAC 签名（带时间戳防重放）、下游验签通过才采信。当前是本机开发，只有 9000 对外。
- 授权按**角色**判断，没按权限码。种子里 `sys_role.permissions` 写了 `device:write` 等码，
  但只回传给前端、没有进 JWT；要做按钮级权限，应把权限码放进 claims、网关注入 `X-User-Perms`。

---

## 十九、数据库全景：数据在哪、怎么关联、索引怎么建

这一节回答「数据到底存在哪、表和表怎么连、为什么建这些索引」。行数与索引均取自
**运行中 MySQL 的 `information_schema`**（2026-12-01 实测），不是照抄建表脚本。

### 19.1 数据落在哪

| 位置 | 放什么 | 由谁写入 |
|---|---|---|
| MySQL 容器 `iot-mysql`，库 `iot_platform`，宿主 `127.0.0.1:13306` | 12 张业务表 | 4 个业务微服务 |
| `sql/01-schema.sql` | 12 张表的 DDL（含索引与分区定义） | 容器**首次启动**自动执行 |
| `sql/02-data.sql` | 账号 / 角色 / 厂商 / 类型 / 产品 / 分组 / 10 台设备 / 4 条规则 / 48 条告警 / 24 条上下线流水 / 遥测底数 | 容器首次启动自动执行 |
| `sql/03-real-devices.sql` | 10 台设备的真实地名与经纬度校正（全是 `UPDATE`，**可重复执行**） | 手动执行 |
| `ts_telemetry` | 运行期持续增长，不落 SQL 脚本 | `iot-telemetry` 经 MQTT 接入写入 |
| `dev_device.status` / `last_report_at` / `last_metrics` | 运行期随上报更新 | `IngestDeviceMapper` |
| `alarm_record` / `dev_online_log` | 运行期新增 | `RuleMapper` / `IngestDeviceMapper` |
| Redis `iot:*` | 验证码答案与 ticket、JWT 白名单、设备在线态与快照、统计卡缓存、规则 breach / silence | `iot-auth` / 网关 / `iot-telemetry` |
| EMQX | MQTT 消息本身，**不落库**，消费完即弃 | `iot-simulator` |

> 重置：`cd deploy && docker compose down -v && docker compose up -d`（`-v` 删数据卷，重新跑 01 → 02）。
> 只想重刷真实坐标：单独执行 `sql/03-real-devices.sql` 即可，它是幂等的。

Redis 键统一由 `iot-common` 的 `RedisKeys` 生成，格式 `iot:{模块}:{用途}:{标识}`：
`iot:auth:captcha:*`、`iot:auth:ticket:*`、`iot:auth:token:*`（JWT 白名单）、
`iot:device:online:*`、`iot:device:snapshot:*`、`iot:device:stats`（30 秒 TTL）、
`iot:alarm:breach:{deviceId}:{ruleId}`（持续时长起点）、`iot:alarm:silence:*`（静默期，靠 TTL 自动过期）。
认证服务**写** `token`、网关**读** `token`，共用一份常量就是为了避免两边前缀改歪导致「登录成功但全接口 401」。

### 19.2 12 张表清单（实测行数）

| 表 | 行数 | 作用 | 主要写入方 |
|---|---:|---|---|
| `sys_user` | 2 | 账号、SM3 口令摘要、失败次数与锁定时间 | 种子；`iot-auth` 更新登录态 |
| `sys_role` | 3 | 角色与权限码 JSON | 种子 |
| `sys_user_role` | 2 | 用户-角色关联 | 种子 |
| `dev_vendor` | 2 | 设备厂商 | 种子 |
| `dev_device_type` | 10 | 类型、三态图标、低电量阈值 | 种子 / 设备管理页 |
| `dev_product` | 2 | 产品与**物模型**（`thing_model` JSON 驱动指标列与曲线） | 种子 |
| `dev_group` | 9 | 行业 / 区域分组树（`parent_id` + `path`） | 种子 / 设备管理页 |
| `dev_device` | 10 | 设备台账（坐标、状态、密钥、`last_metrics`） | 种子 + `iot-telemetry` |
| `ts_telemetry` | 20,774 | 遥测时序，**一指标一行** | `iot-telemetry` 持续写入 |
| `dev_online_log` | 24 | 上下线流水，算掉线率与频繁掉线 | `iot-telemetry` |
| `alarm_rule` | 4 | 阈值 / 持续时长 / 静默期规则 | 种子 |
| `alarm_record` | 48 | 告警记录与处置状态机 | 种子 + `iot-telemetry` |

### 19.3 关联关系（**全部是逻辑关联，没有一条物理外键**）

```
sys_user ──< sys_user_role >── sys_role                 RBAC：一人可多角色
dev_device_type ──< dev_product                        产品归属类型
dev_device_type ──< dev_device >── dev_group           设备挂类型 + 分组
dev_device >── dev_vendor                              设备挂厂商
dev_device ──< ts_telemetry                            device_id，一设备多指标多时刻
dev_device ──< dev_online_log                          device_id，上下线流水
dev_device_type ──< alarm_rule                         device_type_id，NULL = 适用全部
dev_device ──< alarm_record >── alarm_rule             device_id + rule_id
sys_user ──< alarm_record                              handler_id，处置人
dev_group.parent_id → dev_group.id                     自关联；path 存 /2/7/ 物化路径
```

不用 `FOREIGN KEY` 的三个理由：① 服务按领域拆库后外键跨库失效；
② 接入链路是「先写遥测 / 告警、再补设备状态」，外键会卡住乱序写入；
③ 批量导入与在线 DDL 更麻烦。一致性由应用层保证（写入前查 `dev_device` 是否存在、
删除走 `del_flag` 软删而不是物理删）。

`dev_group` 的树查询是重点：`path LIKE '/2/%'` 一次索引扫描拿到全部子孙，
不需要递归 CTE；`idx_path(path)` 就是为它建的。

### 19.4 索引清单：每一个都对应一个真实查询

| 表 | 索引 | 列 | 服务于 |
|---|---|---|---|
| `sys_user` | `uk_username` UNIQUE | `username` | 登录按账号查、防重名 |
| `sys_user_role` | `uk_user_role` UNIQUE | `user_id, role_id` | 防重复授权 |
| `sys_user_role` | `idx_role_id` | `role_id` | 按角色反查用户 |
| `dev_device` | `uk_device_no` UNIQUE | `device_no` | 模拟器按编号反查设备、防重 |
| `dev_device` | `idx_type` / `idx_group` / `idx_status` | 单列 | 设备列表多条件筛选、概览按状态统计 |
| `dev_device` | `idx_geo` | `longitude, latitude` | 设备地图按视野范围取点 |
| `dev_device` | `idx_last_report` | `last_report_at` | `OfflineSweeper` 扫超时未上报设备 |
| `dev_group` | `idx_parent` / `idx_path` | `parent_id` / `path` | 分组树、子树筛选 |
| `dev_product` | `idx_type_id` | `type_id` | 按类型取产品与物模型 |
| `ts_telemetry` | `idx_device_metric_ts` | `device_id, metric_key, ts` | `/telemetry/series` 单指标曲线，吃满最左前缀 |
| `ts_telemetry` | `idx_ts` | `ts` | 按时间统计、过期清理 |
| `dev_online_log` | `idx_device_time` / `idx_time` | `device_id,event_time` / `event_time` | 单机流水、掉线率时间窗 |
| `alarm_rule` | `idx_type_metric` | `device_type_id, metric_key` | 上报时按「类型 + 指标」捞规则 |
| `alarm_record` | `idx_device_time` | `device_id, occur_time` | 监测详情页的该设备告警列表 |
| `alarm_record` | `idx_status` | `status` | 待处理筛选、概览状态饼图 |
| `alarm_record` | `idx_occur` | `occur_time` | `/alarms/trend` 按天 / 小时聚合 |

**两个容易被问到的点**：

- `ts_telemetry` 为什么「一指标一行」而不是一行存整个 JSON？
  监测详情按「单指标 + 时间范围」出曲线，单指标行能走 `idx_device_metric_ts` 的
  `(device_id, metric_key, ts)` 联合索引；宽 JSON 只能全表扫再在内存拆。
- 分区表的 `PRIMARY KEY (id, ts)` 为什么带上 `ts`？
  MySQL 要求**分区键必须包含在所有唯一键里**，否则 DDL 直接报错。这是分区的硬约束，不是设计偏好。

### 19.5 分区

`ts_telemetry` 按 `RANGE (TO_DAYS(ts))` 分 4 个区：`p2026` / `p2027` / `p2028` / `pmax`。
当前 20,774 行全在 `p2026`。演示数据量用不上分区，但这是必须能讲清的演进点：
按年 `DROP PARTITION` 清理过期数据，比 `DELETE FROM ... WHERE ts < ...` 快几个数量级，
也不会产生大量 undo / binlog。

### 19.6 四处刻意的冗余（都是为了避免 N+1）

| 冗余 | 省掉什么 |
|---|---|
| `dev_device.last_metrics` JSON 快照 | 地图右侧列表 / 气泡逐条回查时序表 |
| `alarm_record.device_no` 冗余设备编号 | 告警列表为显示编号而 JOIN 设备表 |
| `dev_group.path` 物化路径 | 递归 CTE 查子树 |
| Redis `device:snapshot` / `device:stats` | 高频读穿透到 MySQL；统计卡 30 秒 TTL，写操作主动删 key |

### 19.7 常用核对命令

```bash
docker exec iot-mysql mysql -uiot -p'<见 deploy/.env>' iot_platform -e "SHOW TABLES;"

# 表、行数、注释
docker exec iot-mysql mysql -uiot -p'<见 deploy/.env>' -N -e \
  "SELECT TABLE_NAME, TABLE_ROWS, TABLE_COMMENT FROM information_schema.TABLES
   WHERE TABLE_SCHEMA='iot_platform' ORDER BY TABLE_NAME;"

# 全部索引（含唯一标记）
docker exec iot-mysql mysql -uiot -p'<见 deploy/.env>' -N -e \
  "SELECT TABLE_NAME, INDEX_NAME, GROUP_CONCAT(COLUMN_NAME ORDER BY SEQ_IN_INDEX), NON_UNIQUE
   FROM information_schema.STATISTICS WHERE TABLE_SCHEMA='iot_platform'
   GROUP BY TABLE_NAME, INDEX_NAME, NON_UNIQUE;"

# 分区数据量
docker exec iot-mysql mysql -uiot -p'<见 deploy/.env>' -N -e \
  "SELECT PARTITION_NAME, TABLE_ROWS FROM information_schema.PARTITIONS
   WHERE TABLE_SCHEMA='iot_platform' AND TABLE_NAME='ts_telemetry';"
```

---

## 二十、一次点击的完整链路：界面 → 请求 → 接口 → 数据

这一节是「哪个页面、点了什么、发了什么请求、打到哪个类、读哪些表、返回什么」的总索引。
**36 个 HTTP 接口，与 `frontend/src/api/` 里 36 个方法一一对应，没有孤儿接口。**

### 20.1 四条统一约定（先看这个，后面表格才读得懂）

1. **唯一入口**：所有业务请求走 `http://localhost:9000`。开发期 Vite 把 `/api` 代理到网关
   （`frontend/vite.config.js`），生产由 Nginx 反代，前端代码不区分环境。
2. **统一响应体**：`R<T> = { code, message, data }`，`code=0` 成功。
   业务失败是 **HTTP 200 + body 里非 0 的 `code`**；只有网关鉴权 / 限流失败才是真
   `401` / `429` / `503`。`request.js` 同时处理这两层，并把 `body.data` 直接交给页面。
3. **身份透传**：`JwtAuthFilter` 验签后先**清除**客户端可能伪造的身份头，再注入
   `X-User-Id` / `X-Username` / `X-User-Roles` / `X-Jti`（常量在 `iot-common/AuthHeaders`）。
   白名单只有 7 条：`/api/v1/auth/login`、`/captcha`、`/captcha/verify`、`/public-key`、
   `/actuator/**`、`/error`、`/favicon.ico`——**登录页因此拿不到需要 JWT 的统计接口**。
4. **源码定位规则**：前端 `api/*.js` → 网关 `application.yml` 路由 →
   `{模块}/controller/*Controller.java` → `service/` → `mapper/*Mapper.java`（SQL 就以
   `@Select` / `@Insert` 注解写在 Mapper 里，没有 XML 文件）。

### 20.2 登录页 `views/login/`（免鉴权）

| 触发 | 前端方法 | 请求 | 后端入口 | 读写 | 返回 |
|---|---|---|---|---|---|
| 打开页面 | `fetchCaptcha()` | `GET /api/v1/auth/captcha` | `CaptchaController#captcha` | Redis `iot:auth:captcha:{id}` 写答案 | 背景图、缺口图、captchaId |
| 拖动滑块 | `verifyCaptcha()` | `POST /api/v1/auth/captcha/verify` | `CaptchaController#verify` | 读答案、写 `iot:auth:ticket:*` | 一次性 ticket |
| 提交前 | `fetchPublicKey()` | `GET /api/v1/auth/public-key` | `AuthController#publicKey` | 内存密钥对 | SM2 公钥（**每次重启会变，不能硬编码**） |
| 点「登录」 | `login()` | `POST /api/v1/auth/login` | `AuthController#login` | `sys_user` + `sys_user_role` + `sys_role`；Redis token 白名单 | JWT + 用户信息 + roles |
| 刷新恢复会话 | `fetchProfile()` | `GET /api/v1/auth/me` | `AuthController#me` | 网关透传头 | `UserProfile` |
| 退出 | `logout()` | `POST /api/v1/auth/logout` | `AuthController#logout` | 删 Redis 白名单 | 空 |

口令链路：`sm2.js` 用公钥加密 → `SM2` 解密 → `SM3(明文 + sys_user.salt)` 比对摘要 →
5 次失败锁 15 分钟（`fail_count` / `lock_until`）。登录路由单独挂
`RequestRateLimiter`（20/s + 40 突发）防撞库，其余 `/auth/**` 不限流。

### 20.3 监测概览 `views/overview/OverviewView.vue`

| 触发 | 前端方法 | 请求 | 后端入口 | 数据来源 | 返回 |
|---|---|---|---|---|---|
| 进入 / 刷新 | `fetchDeviceStats()` | `GET /api/v1/devices/stats` | `DeviceController#stats` | `dev_device` 聚合 + Redis `iot:device:stats` 缓存 | 8 个 KPI |
| 进入 / 刷新 | `fetchAlarmStats()` | `GET /api/v1/alarms/stats` | `AlarmController#stats` | `alarm_record` GROUP BY status | 总数 / 待处理 / 处置中 / 已处置 / 误报 |
| 选时间范围 | `fetchAlarmTrend()` | `GET /api/v1/alarms/trend` | `AlarmController#trend` | `idx_occur` 按天 / 小时桶 | `List<TrendPoint>` |
| 选时间范围 | `fetchTopDevices()` | `GET /api/v1/alarms/top-devices` | `AlarmController#topDevices` | `alarm_record` + `dev_device` | `List<TopDeviceVO>` |
| 链路自检 | `fetchTelemetryStats()` | `GET /api/v1/telemetry/stats` | `TelemetryController#stats` | 内存计数器 + `ts_telemetry` | `mqttConnected` / 收发 / 入库 / 丢弃 / 队列 |
| 最近告警 | `fetchAlarmPage()` | `GET /api/v1/alarms?onlyOpen=true` | `AlarmController#page` | 4 表 LEFT JOIN | `PageResult<AlarmVO>` |

### 20.4 设备地图 `views/map/MapView.vue`

| 触发 | 前端方法 | 请求 | 后端入口 | 数据来源 | 返回 |
|---|---|---|---|---|---|
| 进入 / 拖动视野 / 刷新 | `fetchMapPoints()` | `GET /api/v1/devices/map?minLng&maxLng&minLat&maxLat` | `DeviceController#map` | `dev_device` 走 `idx_geo`，状态取 `status` + `last_metrics` | `List<MapPoint>`（坐标 / 三态 / 名称 / 指标） |

底图不经过后端：前端 `src/map/tianditu.js` 直连天地图 WMTS `vec_w` + `cva_w`（z=16），
10 个坐标用官方注记 + 服务端地理编码双源校准，见第十四节。

### 20.5 设备管理 `views/devices/`

| 触发 | 前端方法 | 请求 | 后端入口 | 读写表 |
|---|---|---|---|---|
| 分页 / 筛选 | `fetchDevicePage()` | `GET /api/v1/devices` | `DeviceController#page` | `dev_device` + 内存补类型 / 分组名 |
| 统计卡 | `fetchDeviceStats()` | `GET /api/v1/devices/stats` | `DeviceController#stats` | 同上 + Redis 缓存 |
| 类型下拉 | `fetchDeviceTypes()` | `GET /api/v1/device-types` | `DeviceMetaController#types` | `dev_device_type` |
| 分组树 | `fetchGroupTree(1/2)` | `GET /api/v1/device-groups/tree` | `DeviceMetaController#groupTree` | `dev_group`（`path`） |
| 厂商下拉 | `fetchVendors()` | `GET /api/v1/vendors` | `DeviceMetaController#vendors` | `dev_vendor` |
| 新增 / 编辑 | `createDevice` / `updateDevice` | `POST` / `PUT /api/v1/devices` | `DeviceController#create/update` | 写 `dev_device`，删统计缓存 |
| 删除 / 批量删 | `deleteDevice` / `batchDeleteDevices` | `DELETE /{id}` / `POST /batch-delete` | `DeviceController#delete/batchDelete` | 软删 `del_flag` |
| 设备替换 | `replaceDevice()` | `POST /api/v1/devices/{id}/replace` | `DeviceController#replace` | 换 `device_no`，保留历史数据 |
| 导出 | `exportDevices()` | `GET /api/v1/devices/export` | `DeviceController#export` | `ResponseEntity<byte[]>` CSV |
| 类型 / 分组维护 | `createDeviceType` 等 8 个 | `/api/v1/device-types/**`、`/device-groups/**` | `DeviceMetaController` | `dev_device_type` / `dev_group` |

**权限**：以上 11 个写接口全部走 `RoleGuard.requireAdmin(roles, action)`；
前端 `user.isAdmin` 隐藏写按钮，OPERATOR 直连也返回 `code=403`（见第十八节）。
导出 CSV 用 `blob` 下载而不是 `window.open`——后者带不上 `Authorization` 头会被网关 401。

### 20.6 监测详情 `views/monitor/MonitorView.vue`

| 触发 | 前端方法 | 请求 | 后端入口 | 数据来源 | 返回 |
|---|---|---|---|---|---|
| 设备下拉 | `fetchDevicePage({pageSize:200})` | `GET /api/v1/devices` | `DeviceController#page` | `dev_device` | 设备列表 |
| 选设备 | `fetchDevice(id)` | `GET /api/v1/devices/{id}` | `DeviceController#detail` | `dev_device` + 物模型 | `DeviceVO` |
| 该设备告警 | `fetchAlarmPage({deviceId})` | `GET /api/v1/alarms` | `AlarmController#page` | `idx_device_time` | `PageResult<AlarmVO>` |
| 在线时长 | `fetchPresence(deviceId)` | `GET /api/v1/telemetry/presence` | `TelemetryController#presence` | `dev_online_log` + `dev_device.status` | `online / since / minutes / reason` |
| 切指标 / 时间 | `fetchSeries()` | `GET /api/v1/telemetry/series` | `TelemetryController#series` | `idx_device_metric_ts` 分桶聚合 | `SeriesVO{points:[{time,avg,min,max,count}]}` |

指标名不写死在前端：`utils/metrics.js` 按 `dev_product.thing_model` 映射，
`metricEntries()` 过滤 0 状态位，避免 `0.0999` 被四舍五入成阈值 `0.1` 造成误判。

### 20.7 报警管理 `views/alarms/AlarmView.vue`

| 触发 | 前端方法 | 请求 | 后端入口 | 读写 |
|---|---|---|---|---|
| 列表 / 筛选 | `fetchAlarmPage()` | `GET /api/v1/alarms` | `AlarmController#page` | 4 表 LEFT JOIN（设备 / 类型 / 规则 / 处置人） |
| 统计卡 | `fetchAlarmStats()` | `GET /api/v1/alarms/stats` | `AlarmController#stats` | GROUP BY status |
| 打开抽屉 | `fetchAlarm(id)` | `GET /api/v1/alarms/{id}` | `AlarmController#detail` | 同上 + 处置时间线 |
| 确认 | `confirmAlarm(id)` | `POST /{id}/confirm` | `AlarmController#confirm` | 条件更新 `status 0→1` |
| 处置 | `handleAlarm(id, remark)` | `POST /{id}/handle` | `AlarmController#handle` | `1→2`，写 `handle_remark` |
| 标记误报 | `markAlarmFalse()` | `POST /{id}/false-alarm` | `AlarmController#markFalseAlarm` | `0/1→3`，**仅 ADMIN** |

状态机 `0 待处理 → 1 处置中 → 2 已处置`，`0/1 → 3 误报`；所有流转用
`UPDATE ... WHERE id=? AND status=?` 条件更新防并发，受影响行数为 0 时返回
`STATE_CONFLICT(40903)`。告警**没有删除接口**——它是审计数据。

### 20.8 全量接口索引（36 个，按服务分组）

| 服务 / 端口 | 源码位置 | 路径 |
|---|---|---|
| `iot-auth` 8081 | `controller/AuthController.java` | `GET /public-key`、`POST /login`、`GET /me`、`POST /logout` |
| | `controller/CaptchaController.java` | `GET /captcha`、`POST /captcha/verify` |
| `iot-device` 8082 | `controller/DeviceController.java` | `GET /devices`、`/stats`、`/map`、`/export`、`/{id}`；`POST /devices`、`/batch-delete`、`/{id}/replace`；`PUT /{id}`；`DELETE /{id}` |
| | `controller/DeviceMetaController.java` | `GET /device-types`、`/device-groups/tree`、`/vendors`；`POST /device-types`、`/device-groups`；`PUT`、`DELETE` 两者 `/{id}` |
| `iot-alarm` 8084 | `controller/AlarmController.java` | `GET /alarms`、`/stats`、`/{id}`、`/trend`、`/top-devices`；`POST /{id}/confirm`、`/handle`、`/false-alarm` |
| `iot-telemetry` 8085 | `controller/TelemetryController.java` | `GET /telemetry/stats`、`/series`、`/presence` |

路由映射在 `iot-gateway/src/main/resources/application.yml`：
`/api/v1/auth/login` 是**精确路由且必须排在通配路由之前**（挂了限流），
其余按 `/auth/**` → auth、`/devices/** + /device-types/** + /device-groups/** + /vendors/**` → device、
`/telemetry/** + /overview/**` → telemetry、`/alarms/** + /alarm-rules/**` → alarm 分发，
全部走 Nacos `lb://` 负载均衡。运行中可查 `GET /actuator/gateway/routes`。

### 20.9 还有一条不走 HTTP 的链路

```
iot-simulator (独立进程)
   └─ MQTT QoS1 → topic iot/{deviceNo}/telemetry → EMQX 1883
        └─ MqttSubscriber（回调不写库，丢线程池 + CallerRunsPolicy）
             └─ RuleEngine：三层过滤（阈值 / duration_seconds 持续时长 / silence_minutes 静默期）
                  ├─ 命中 → INSERT alarm_record，Redis 打静默标记
                  └─ IngestService → INSERT ts_telemetry
                       ├─ UPDATE dev_device.last_metrics / last_report_at / status
                       ├─ Redis device:snapshot / device:online
                       └─ INSERT dev_online_log（上下线事件）
   └─ OfflineSweeper 定时扫 last_report_at 超时 → 置离线
```

所以「页面上看到的数字」有三类来源：**MySQL 业务表**（HTTP 接口查）、
**Redis 运行态**（在线 / 快照 / 抑制）、**内存计数器**（`/telemetry/stats` 的收发条数）。
排查"数字不对"时先分清是哪一类。

---

## 二十一、系统整体思路

### 21.1 一句话

> 用**一套可验证的微服务骨架**，把「设备台账（静态）— 遥测上报（实时）— 告警处置（闭环）」
> 三条线串起来，再用国密、权限和真实性校准把它们做到能拿去讲的程度。

### 21.2 五层结构

| 层 | 组件 | 职责 |
|---|---|---|
| 接入 | EMQX 1883 + `iot-simulator` | 模拟现场设备上报，QoS1 |
| 边缘 / 入口 | `iot-gateway` 9000（WebFlux） | 路由、JWT 验签、身份透传、CORS、登录限流。**唯一对外端口** |
| 业务 | `iot-auth` / `iot-device` / `iot-alarm` / `iot-telemetry` | 各自独立库表与端口，Nacos 注册 |
| 数据 | MySQL 13306 + Redis 6379 + Nacos 8848 | 持久化 / 运行态与缓存 / 服务发现 |
| 展现 | Vue 3 + Vite 5173 + Element Plus + ECharts | 6 个业务页面，只认网关 |

`iot-common` 横切所有模块：统一响应体 `R`、全局异常、国密工具、`RedisKeys` / `AuthHeaders` 常量。
**网关是 WebFlux，绝不能把 `spring-boot-starter-web` 传递进去**（common 里已设 optional）。

### 21.3 三条主线（理解系统的关键）

| 主线 | 起点 | 终点 | 关键设计 |
|---|---|---|---|
| **静态台账线** | `sql/01~03` 种子 | 设备地图 / 设备管理 | 天地图 z=16 真实坐标、物模型驱动指标、分组物化路径、软删 |
| **实时数据线** | 模拟器 MQTT | `ts_telemetry` + Redis + 曲线 | 一指标一行吃到联合索引、回调不写库、离线巡检、三层规则过滤 |
| **告警闭环线** | 阈值越界 | 已处置 / 误报 | 条件更新状态机、静默期防刷屏、审计不删、仅 ADMIN 可标误报 |

三条线共用同一台 `dev_device`，这是整个模型的中心节点。

### 21.4 为什么按这个顺序开发

基础设施 → 认证/网关 → 前端骨架 → 设备管理 → 数据接入 → 概览/详情 → 报警管理 → 权限 → 压测/文档。
逻辑是：**先让"能登录、能查到数据"成立，再让"数据自己流进来"，最后才做"数据出问题怎么办"**。
反过来先做告警，会因为没有真实数据流而只能造假数据，后面全得返工。
地图通道提前打通也是同理：坐标必须先真实，台账页才有意义。

### 21.5 关键取舍（面试最值得讲的 8 条）

| 决策 | 备选 | 为什么 |
|---|---|---|
| 网关只暴露 9000 | 每个服务各自对外 | 密钥只在一处验、权限只在一处收口、CORS 只配一次 |
| 身份用请求头透传 | 每个服务自己解 JWT | 下游不持有密钥，泄露面小；代价是必须保证下游不可直连 |
| 业务失败返回 HTTP 200 + `code` | 全用 4xx | 前端能分清「网关拦截」和「业务校验失败」，不会误跳登录 |
| 遥测一指标一行 + 联合索引 | 一行存 JSON | 曲线查询能吃满最左前缀，不必全表扫 |
| `last_metrics` 冗余快照 | 列表实时回查时序表 | 避免 N+1；代价是要保证写入时同步更新 |
| 告警条件更新 | 先查再改 | 并发下不会两人同时确认成功，返回 40903 让前端刷新 |
| 静默期用 Redis TTL | 存时间戳自己比 | 服务重启 / 多实例都不受影响，不留僵尸 key |
| 权限按角色而非权限码 | RBAC 全量 | 演示系统够用；按钮级权限需把 permissions 放进 JWT claims |

### 21.6 安全设计

- **国密全链路**：SM2 加密口令传输、SM3 加盐摘要存库、SM4 加密手机号 / 设备密钥；
  公钥每次重启变化，前端实时拉取；算法只在 `com.iot.common.crypto` 调用。
- **会话**：JWT + Redis 白名单（退出即失效，可按用户批量踢下线），TTL 7200s；
  5 次失败锁 15 分钟；滑块验证码 ticket 一次性消费。
- **限流**：只挂在 `/api/v1/auth/login` 精确路由（20/s + 40 突发）。
  压测发现过挂在整条 `/auth/**` 导致 `/auth/me` 429 率 97.57%，收窄后 QPS 39.8 → 490.3、错误率归零。
- **权限**：11 个写接口 + 标记误报收归 ADMIN，前端隐藏按钮，后端独立校验（不信任前端）。
- **已知边界**：身份头可伪造 → 生产需网络隔离或 HMAC 验签；坐标是可信度显著提升但**非测绘级**。

### 21.7 怎么定义"做完"

不看「代码写完了」，看四类证据：

1. **构建证据**：`mvn package` / Vite 编译通过，jar 内确实含改动（解压校验 class）。
2. **接口证据**：逐条 curl 实测，权限要看 body 里的 `code` 而不是只看 HTTP 状态码。
3. **数据证据**：SQL 核对行数、状态、验证后无残留（验证一律用不存在的 id 做无损测试）。
4. **性能证据**：`tools/bench.mjs` 走完整真实登录链路，7 接口 × 5 并发共 35 组、
   163,690 次请求、错误率 0%，详见 `docs/压测报告.md`。

### 21.8 已知边界与下一步

- 身份头可伪造（见 21.6）；授权按角色，未做按钮级权限码。
- 坐标来自官方注记读点 + 地理编码交叉验证，不是测绘成果。
- 登录页三个展示数是**静态快照**（登录页拿不到需 JWT 的统计接口）；要实时需加免鉴权公开统计接口。
- 生产化下一步：网络隔离 / HMAC 验签、权限码进 claims、`ts_telemetry` 自动分区滚动、告警通知渠道落地。

---

## 二十二、登录页视觉机制（本轮只改前端）

### 22.1 三张照片轮播（`views/login/LoginView.vue`）

**三张实拍裁剪图已接入** `frontend/public/login/`。底图是**整张视口**而不是左侧面板，因此按 16:9 裁，不再是 1:1 方图。

| 项 | 值 |
|---|---|
| 放图目录 | `frontend/public/login/`（含 `.gitkeep`，已放入 3 张实图） |
| 当前文件 | `login-bg-1.jpg`（裁剪2，1024×576）、`login-bg-2.png`（裁剪3，1024×576）、`login-bg-3.jpg`（裁剪后，867×488），均为 16:9 |
| **推荐尺寸** | **2560 × 1440 px（16:9 / 1.778）**；最低 1920 × 1080；当前素材是 1024 级，高分屏会略糊，有更清晰的原图可直接同名替换 |
| **比例** | 16:9，三张必须一致，**不要 1:1 方图、竖图**（方图在 16:9 视口下会被上下裁掉约 44%） |
| 格式 | 优先 `.jpg`（sRGB / 8bit / 质量 80~85 / 单张 300~800 KB）或 `.webp`；第 2 张当前是 PNG（约 944 KB，本机无可用转码工具，故保留原格式），生产环境建议转 WebP/JPG 减小体积 |
| 对应关系 | 1 → 全域感知 / 2 → 实时监测 / 3 → 安全可信，与三条文案共用 `index`，**每 10s 一起横向滑动切换** |
| 内容建议 | 偏暗冷色调（夜景 / 蓝调城市 / 晨雾鸟瞰）；主体放**画面中央偏上**，四周留 10~15% 余量；左侧中部压品牌白字、右侧压登录卡片，别把关键主体放最左或最右；不要自带文字 / 水印 / logo |

**「正好占满浏览器」靠 CSS 保证，不靠某个固定像素**：`.bg-tone` / `.bg-photo` 用
`position: absolute; inset: 0` + `background-size: cover` + `background-position: center`。
cover 会取 `scale = max(视口宽/图宽, 视口高/图高)` 等比放大后裁掉多余部分，
**永不拉伸变形、永不留白**。给 2560×1440 只是为了保证高分屏上不糊。

| 常见视口 | 比例 | 用 16:9 图时的实际裁切 |
|---|---|---|
| 1920×1080 / 2560×1440 / 3840×2160 | 16:9 | **零裁切，完整显示** |
| 1920×1200 / 1440×900 | 16:10 | 左右各裁约 5%，主体仍在画面内 |
| 3440×1440 / 2560×1080 | 21:9 超宽 | 上下各裁约 12.5%，保留中间 75% 高度 |
| 浏览器缩放 125% / 非全屏窗口 | 比例基本不变 | 等比缩放，不成比例时才轻微裁边 |

#### 本轮机制：定时换张 + 横向滑动（替换原先的交叉淡入 + 5.2s）

需求是「隔一段时间换一张 / 左右移动 / 和小导航栏同步 / 约 10 秒 / 文字也一起划着换」，
且**不要黑背景**。实现用「横向轨道」而不是逐张淡入：

- **底图轨道**：`.stage-bg`（`overflow:hidden`）里放一条 `.bg-track`（`display:flex`），
  3 个 `.bg-slide` 各 `flex: 0 0 100%`（= 一屏宽），紧挨着排成 300% 宽。
  `translateX(-index * 100%)` 一次正好平移一屏，`transition: transform .8s`。
  过渡期前后两张**同时可见**，所以全程有画面 —— 既没有黑底，也没有淡入淡出的空档。
- **文案轨道**：`.slide-viewport`（`overflow:hidden`）里放 `.slide-track`，同样 3 屏、同样规则，
  与底图**共用同一个 `computed trackStyle`**、同一个 `index`、同一条 easing，
  所以文字是跟着照片一起横向滑过去的（不是各自淡入）。
- **单一时钟**：`DURATION = 10000`，`setInterval(tick, 50)` 用 `Date.now()` 的真实时间差累加
  `progress`（0→1），到点 `index = (index + 1) % 3` 并把 `progress` 归零。
  进度条 / 换张时机 / `hover` 暂停三者由同一个 `tick()` 驱动，严格同源，不会「条走完了图还没换」。
  特意用真实时间差而不用 `requestAnimationFrame` 帧时间戳：无头浏览器和后台标签页不产生渲染帧时，
  rAF 会停摆，轮播照样要按 10s 换张；`dt` 限幅 200ms，避免切回前台时一次连跳几张。
- **小导航栏同步**：`dots` 共用 `index` 高亮（当前条拉长到 40px），当前条内部 `.dot-fill` 按
  `progress` 做 `scaleX(0→1)` 的进度填充；点 dot 调 `goTo(i)` 跳张并重置 `last` 计时，
  避免点完立刻被自动切走。鼠标悬停 `.slide-wrap` 时进度与换张一起暂停。
- **双 DOM 层兜底**：每个 slide 仍是 `.bg-tone`（渐变，一定渲染）+ `.bg-photo`（照片，条件渲染）。
  `onMounted` 用 `Image` 对象预加载探测，解码成功才把 `bgReady[i]` 置 true —— 避开 Vite 对
  `public` 下缺失文件返回 `200 text/html` 的 SPA fallback，缺图时不会白屏、也不影响轮播机制。
- `.bg-veil` 是**连续线性插值**的左深右浅渐变（无任何突变点），左侧压深保证品牌白字可读、
  右侧压浅让半透明卡片透出底图；`.stage-decor` 装饰层透明度已调低，不会把照片盖花。

想调节奏只改 `DURATION`；想改滑动速度只改两条轨道的 `transition` 时长（两处保持一致）。

### 22.2 中间那条线的根因与两层重构

前两版虽然把背景改成了全屏，但**页面仍然是左右并排的两栏**，所以中间始终有一条竖线：

| 版本 | 做法 | 为什么还有线 |
|---|---|---|
| 初版 | `.form-side` 纯白 `#ffffff`，`.visual` 占 58% | 纯白与深蓝直接相接，硬边界 |
| 第二版 | `.form-side` 改白色横向渐变 + `backdrop-filter: blur(12px)` | **主因**：`backdrop-filter` 作用于整个右栏矩形，左边界处「模糊 / 不模糊」突变；渐变再柔也消不掉这个贯穿全高的硬边。次要原因：`.visual` 的 `overflow:hidden` 把网格、光晕、天际线 SVG 在 58% 处硬裁断 |

**根治办法是改成叠放的两层，而不是把分界线做柔**：

- **底层**：`.stage-bg`（`z-index:0`，3 张照片 `cover` 铺满视口，横向轨道切换）+ `.stage-decor`（`z-index:1`，装饰全屏、不再半途截断）+ `.bg-veil`（`z-index:2`，连续渐变蒙层）。
- **上层**：`.login-page` 本身是 flex 容器，`.visual`（品牌文案，`flex:1`）与 `.form-side`（`z-index:3`）作为子项直接浮在底图上。
- `.form-side` **不再有任何背景和模糊**，它只是定位容器；真正的浮层是里面的 `.card`：
  `rgba(255,255,255,.58)`（**半透明玻璃**）+ `blur(26px) saturate(1.25)` + `border-radius:18px` + `box-shadow`。
  透明度从原来的 `.82` 降到 `.58`，底图纹理能透出来；模糊同步从 20px 提到 26px 把高频细节抹平，
  保证深色标题与输入框仍清晰 —— 只降透明度不加模糊，文字会被底图花纹吃掉。
  卡片内的 `.el-input__wrapper` 也一并降到 `rgba(255,255,255,.62)`，避免纯白输入框贴在玻璃上显得突兀。
  模糊只发生在这张圆角卡片内部，四周由圆角和投影自然收边，卡片上/下/左/右都能看到底图，
  因此不存在任何贯穿视口的边界。
- 窄屏（≤1024px）隐藏视觉区、`.login-page { justify-content:center }` 让卡片居中，仍是浮在底图之上；
  此时没有左侧品牌区压暗，卡片透明度回调到 `.72` 保可读性。

渲染验证：无头 Chrome 1600×900 截图 `docs/images/login-2layer.png` —— 无竖线、卡片四边露底图、文字与输入框对比度足够。

### 22.3 三个展示数改成真实快照

原来的 `2,334 接入设备 / 1,431 在线设备 / 98.6% 数据完整率` 与库里完全对不上，
改成 2026-12-01 实测值：

| 展示 | 值 | 来源 |
|---|---|---|
| 接入设备 | **10** | `SELECT COUNT(*) FROM dev_device` |
| 监测指标 | **15** | `SELECT COUNT(DISTINCT metric_key) FROM ts_telemetry` |
| 遥测数据点 | **20,774** | `SELECT COUNT(*) FROM ts_telemetry` |

登录页不在网关白名单里、拿不到需要 JWT 的 `/api/v1/devices/stats`，因此用静态快照并
在源码注释里写明取数 SQL 与日期；要实时化需另加免鉴权的公开统计接口（属后端改动）。

### 22.4 验证

- **编译**：`@vue/compiler-sfc` 解析 `LoginView.vue`，`parse` / `compileScript` / `compileTemplate`
  三个模块 0 错误；Vite dev server 返回编译产物 HTTP 200，含 `bg-track` / `slide-track` /
  `dot-fill` / `DURATION = 10000` 等新标识符。
- **静态截图**：无头 Chrome 1600×900 实渲染 `docs/images/login-glass-a.png`（半透明卡片，
  可透出背后建筑轮廓，标题 / 输入框 / 版权文字清晰）、`docs/images/login-2layer.png`（无竖线、
  卡片四边露底图）。三张照片全部加载，无黑背景、无拼接缝。
- **动态行为（真实时间 CDP）**：Chrome DevTools Protocol 在同一页面间隔 10.5s 读两次 DOM 状态 ——
  `photos: 3`、`cardBg: rgba(255, 255, 255, 0.58)`；
  T1 第 3 张高亮、进度 `scaleX(0.61)`、`bgTransform: matrix(1,0,0,1,-3164,0)`，
  T2 第 1 张高亮、进度 `scaleX(0.66)`、`slideTransform/bgTransform` 均归 0。
  两条轨道 transform 同步变化且中途出现 `-904.938` 之类的非整数值，证明 0.8s 横向滑动过渡真实发生；
  10.5s 内恰好换一张，与 `DURATION=10000` 吻合。
  注：`--virtual-time-budget` 截图测不了这个 —— 虚拟时间下不产渲染帧、也不推进 `Date.now()`，
  所以本轮改用真实时间验证，并把计时从 rAF 换成 `setInterval + Date.now()` 以提升稳健性。
- 服务恢复后 `tools/bench.mjs --smoke` 真实登录成功，7 个接口错误率 0%。

---

## 二十三、密钥与配置安全（公开仓库）

本项目已推送到公开 GitHub 仓库，因此这一节不是"建议"，而是**提交前必须满足的硬约束**。

### 23.1 为什么不能"把密钥加密后提交"

| 误区 | 实际情况 |
|---|---|
| 密钥写进仓库、以后再删 | Git 历史永久保留，删掉当前文件没用，任何人 `git log -p` 都能翻出来 |
| 把密钥加密后提交，运行时解密 | 解密口令要么也在仓库里（等于没加密），要么每台机器都要单独配；而且前端密钥根本不可能靠加密保住 |
| 只在 `.gitignore` 里加一行就够了 | 源码、模板文件、文档、测试代码、打包产物、文档生成中间稿都可能有明文，必须逐处改 |

**前端密钥的特殊性**：`VITE_*` 变量会被 Vite 静态打进浏览器 bundle，用户按 F12 就能看到。
对天地图 `tk/sk` 而言，真正有效的保护是**服务端类型 Key 的 IP 白名单**和**浏览器端 Key 的域名白名单**，
而不是"藏起来"。所以本项目把前端两个值也一并从仓库移走，生产方案见 23.8。

**结论**：真实密钥一律不入库；源码与配置只保留 `${ENV_VAR}` 占位符和空模板；
真实值只以 **AES-256-GCM 密文**形式留在本机。

### 23.2 敏感清单与落地位置

| 类别 | 变量 | 仓库内形态 | 本地真实值存放处 |
|---|---|---|---|
| MySQL | `MYSQL_ROOT_PASSWORD` / `MYSQL_PASSWORD` / `IOT_DB_PASSWORD` | `deploy/.env.example`、`secrets.example.json` 里的 `CHANGE_ME` / 空值 | `deploy/.env`（docker compose）、`deploy/local-env.bat`（后端 jar） |
| Redis | `REDIS_PASSWORD` / `IOT_REDIS_PASSWORD` | 同上 | 同上 |
| EMQX | `EMQX_DASHBOARD_PASSWORD` | 同上 | `deploy/.env` |
| JWT 签发/验签 | `IOT_JWT_SECRET` | `application.yml` 里 `${IOT_JWT_SECRET}`，无默认值 | `deploy/local-env.bat`（auth 与 gateway 共用同一个值） |
| 天地图服务端 Key | `TIANDITU_SERVER_KEY` | `geocode_check.py` 里从环境变量/`.env` 读，源码无字面量 | `deploy/.env` |
| 天地图浏览器端 tk/sk | `VITE_TIANDITU_KEY` / `VITE_TIANDITU_SECRET` | `frontend/.env.example` 空值 | `frontend/.env.local` |
| 非敏感地址 | `IOT_DB_HOST/PORT/NAME/USER`、`IOT_REDIS_HOST/PORT` | `application.yml` 里有安全默认值 | 可覆盖，不必加密 |

### 23.3 加密保险箱（`tools/secrets.mjs`）

一份密文 + 一条命令，覆盖上面全部敏感值。

| 命令 | 作用 |
|---|---|
| `node tools/secrets.mjs init` | 首次运行：从现有 `deploy/.env`、`frontend/.env.local`、`geocode_check.py` 收拢明文，生成 `secrets.plain.json` 并加密 |
| `node tools/secrets.mjs seal` | 改了 `secrets.plain.json` 后重新加密 |
| `node tools/secrets.mjs materialize` | 解密并还原三个本地明文文件（换机器 / 清了本地配置时用） |
| `node tools/secrets.mjs verify` | 提交前自检：GCM 认证、SHA-256 指纹、19 个字段齐全 |

加密参数与完整性保护：

- **AES-256-GCM**，随机 `salt(16B)` + `iv(12B)` + `authTag(16B)`，每次 seal 都不同；
  认证标签保证密文被改动会直接解密失败，而不是解出乱码。
- 密钥派生 **scrypt**（`N=2^14, r=8, p=1`，显式 `maxmem=64MB` 避开 Node 默认 32MB 上限）。
- 信封里另存明文 `SHA-256` 前 16 位作指纹，解密后二次比对。
- 主口令优先级：环境变量 `IOT_SECRETS_PASSPHRASE`（**推荐，口令不落盘**）
  → `deploy/.secrets.key`（`init` 时随机生成，仅本机）。两者都不入库。
- 字段白名单 `FIELDS` 固定 19 项，多一个未登记字段就拒绝 seal，防止误把无关数据塞进保险箱。

生成物（全部被 `.gitignore` 排除）：

```
deploy/secrets.plain.json   # 明文真相源（本地）
deploy/secrets.enc.json     # AES-256-GCM 密文（本地备份用）
deploy/.secrets.key         # 主口令（本地）
deploy/.env                 # docker compose 读
frontend/.env.local         # Vite 读
deploy/local-env.bat        # start-all.bat 注入后端环境变量
```

### 23.4 启动链路：密钥怎么到进程里

```
双击 start-all.bat
  └─ [0/4] 若 deploy/.env 不存在 → node tools/secrets.mjs materialize（解密还原）
  └─ call deploy\local-env.bat     → set IOT_DB_PASSWORD / IOT_REDIS_PASSWORD /
                                       IOT_JWT_SECRET / TIANDITU_SERVER_KEY ...
  └─ [1/4] docker compose --env-file deploy\.env -f ... up -d
  └─ [2/4] start java -jar ...\target\*.jar    ← 子进程继承上面 set 的环境变量
                                                   application.yml 的 ${IOT_*} 在此解析
  └─ [3/4] vite --host 0.0.0.0                ← 读 frontend/.env.local
```

`start-all.bat` 用的 node / java 都是绝对路径；`docker compose` 显式加 `--env-file`，
避免"当前工作目录不是 deploy/ 时读不到 .env"这个老问题。
如果四个敏感环境变量没注入，Spring Boot 会因为 `${IOT_DB_PASSWORD}` 无默认值而**启动即失败**——
这是有意的：宁可显式报错，也不要静默用弱口令连库。地址、端口、库名、用户名这类非敏感项保留默认值。

### 23.5 源码侧改动明细

| 文件 | 改动 |
|---|---|
| 6 个 `backend/*/src/main/resources/application.yml` | `password` / `secret` 全部换成 `${IOT_DB_PASSWORD}`、`${IOT_REDIS_PASSWORD}`、`${IOT_JWT_SECRET}`；JDBC URL 的 host/port/库名、Redis host/port 也占位化。JWT 密钥换成保险箱生成的 64 位强随机值，`iot-auth` 与 `iot-gateway` 共用同一变量，杜绝两边不一致 |
| `tools/geocode_check.py` | 删掉写死的 `TK` 与 `MYSQL_ROOT_PWD`；`load_secret()` 优先读环境变量、其次读本地 `deploy/.env`；缺值直接 `sys.exit` 并提示先 materialize |
| `deploy/.env.example` | 清掉历史遗留的真实口令，全部改为 `CHANGE_ME_*` |
| `frontend/.env.example` | 保持空值，补充"VITE_* 会进 bundle"的说明 |
| `deploy/secrets.example.json` | 新增：19 个字段的占位模板，敏感值留空 |
| `start-all.bat` | 新增 `[0/4] Local secrets` 步骤；步骤编号改为 0~4；compose 加 `--env-file`；登录提示加 DEMO 警告 |
| `.gitignore` | 补充保险箱明文/密文/主口令/注入脚本、`output/`（文档流水线中间稿，含演示账号明文）、`~$*`、`__pycache__/`，并显式放行三个模板 |
| `sql/02-data.sql`、README 账号表、`docs/答辩讲稿.md` | 加醒目的演示账号安全提示 |

`tools/bench.mjs` 本来就从 `deploy/.env` 读 `REDIS_PASSWORD`、从 SQL 注释解析演示口令，
没有新增硬编码，无需改动。

### 23.6 提交前自检（可复跑）

```bash
# 1) 保险箱完整性
node tools/secrets.mjs verify

# 2) 全仓明文扫描（应无输出；排除 node_modules / target / logs / output / .git）
git grep -nI -E 'MYSQL_ROOT_PASSWORD=[A-Za-z0-9@]+|REDIS_PASSWORD=[A-Za-z0-9@]+|iot-platform-jwt-secret|VITE_TIANDITU_KEY=.+|TIANDITU_SERVER_KEY=[A-Za-z0-9]{20,}' -- . ':!*.example*'

# 3) 确认该忽略的都被忽略、该提交的模板没被误伤
git check-ignore -v deploy/.env deploy/secrets.enc.json deploy/secrets.plain.json \
                    deploy/.secrets.key deploy/local-env.bat frontend/.env.local output/
git check-ignore -v deploy/.env.example frontend/.env.example deploy/secrets.example.json  # 应无输出

# 4) 首次推送前确认历史里没有敏感信息（本仓库是全新 init，无历史提交）
git log --all -p | grep -iE 'password|secret|tk=' | head
```

> 若以后误提交过密钥，**删文件和改代码都不够**：必须轮换密钥（作废旧值），
> 再用 `git filter-repo` / BFG 清理历史并强推。轮换优先于清理历史。

### 23.7 演示账号与上线前 checklist

`admin / admin123`、`operator / operator123` 是 `sql/02-data.sql` 里的固定种子数据，
README、答辩稿、`start-all.bat` 也写明了。**保留它们是为了让面试官克隆后能直接登录看效果**，
代价是任何拿到仓库的人都能登录一个照着本仓库部署的实例。上线前必须做完：

1. 删除 / 改写 `sql/02-data.sql` 的 `sys_user` 初始化数据，改由认证服务初始化接口生成随机口令；
2. 每个用户使用独立随机 `salt`（演示数据为统一盐）；
3. 用 `node tools/secrets.mjs seal` 重新生成 `IOT_JWT_SECRET`，并轮换 MySQL / Redis / EMQX 口令；
   轮换 JWT 密钥后**必须同时重启 `iot-auth` 与 `iot-gateway`**（`start-all.bat` 会跳过已在监听的端口），
   否则一个用新密钥签发、另一个用旧密钥验签，表现为所有接口 401；
   > 2026-12-02 实测过这个坑：只重启了 `iot-auth`，旧网关仍持有 51 字节的 dev 密钥，
   > 登录能成功但后续每个接口都返回 `code=40105`，网关日志是
   > `token 验签失败 ... verification key's size is 408 bits which is not secure enough for the HS512 algorithm`。
   > 原因不是「两个值不一样」这么简单——`Keys.hmacShaKeyFor` 对 51 字节会选 HS512，
   > 而 HS512 强制要求密钥 ≥ 512 bit（64 字节），旧值在验签阶段被 JJWT 直接拒掉。
   > 保险箱里的 64 字符新密钥才合法。**修法：把网关也用同一套环境变量重启**，
   > 或干脆双击 `start-all.bat` 前先关掉所有旧 java 进程。
4. 天地图浏览器端 Key 绑定真实部署域名，服务端 Key 绑定服务器出口 IP；
5. 关闭 `spring.cloud.gateway.globalcors` 的 `allowedOriginPatterns: "*"`、收敛为具体域名；
6. 关闭各模块 `mybatis-plus.configuration.log-impl` 的 SQL 打印。

### 23.8 天地图密钥的补充说明（面试常问）

- 本项目 `tianditu.js` 在**浏览器端**直接拼 WMTS URL，`tk` 与 `sk` 会出现在网络请求和 bundle 里。
  这不是实现缺陷，而是天地图浏览器端 Key 的设计前提：靠**域名白名单**防盗用，
  不靠保密。
- 服务端类型 Key（地理编码用）走 `TIANDITU_SERVER_KEY`，且必须带非浏览器 UA
  （`curl/8.5.0`），否则返回 `301013`；它绑的是 IP 白名单，泄露风险更高，因此同样不入库。
- 若要做到"前端完全看不到密钥"，正确做法是加一层**瓦片代理**：
  浏览器请求本站 `/tiles/vec/{z}/{x}/{y}`，后端用服务端 Key 向天地图取瓦片并回传，
  同时做鉴权、缓存与限流。这属于后端改造，本项目的定位是本地演示，未实现，
  但已在 `MapProvider` 里留出可替换的 provider 接口。

### 23.9 本轮验证记录

- 保险箱：`init → verify → materialize` 全链路通过，19 个字段齐全，GCM 认证与指纹一致；
  密文约 0.66 KB，主口令文件 43 B。
- 真实性：用保险箱里的口令实测 `docker exec iot-mysql mysql -uroot -p…` 连接成功，
  `SELECT COUNT(*) FROM dev_device` 返回 **10**，与 README 的展示数一致，证明收拢的不是错值。
- 链路：`geocode_check.py` 成功加载 32 位 `TIANDITU_SERVER_KEY` 与 MySQL root 口令；
  `python -m py_compile` 通过；`deploy/.env` 五个敏感字段与 `secrets.plain.json` 逐项 MATCH。
- 源码：6 个 `application.yml` 中旧明文数据库 / Redis 口令与固定 JWT 密钥残留为 0，
  Redis `port: 6379` 字面量残留为 0；暂存区 174 个文件里没有任何真实密钥字面量。
- 启动脚本：`[0/4] → [4/4]` 五步编号、`--env-file`、`call local-env.bat` 均已落地。
- **Spring 真实启动验证**：把保险箱里的 9 个 `IOT_*` 变量注入进程，用
  `--spring.config.additional-location=file:backend/iot-device/src/main/resources/application.yml`
  加载改造后的 yml，以 `--server.port=18082 --spring.cloud.nacos.discovery.enabled=false`
  起一个不注册 Nacos 的影子实例。日志 `Started DeviceApplication in 12.298 seconds`、
  `Tomcat started on port 18082`，无 `Could not resolve placeholder`、无 `Access denied`、
  无连接失败 —— 证明 YAML 语法、`${...}` 占位符解析、数据库口令注入三项都正确。
  进程随后由 `timeout` 自动结束，不影响正在运行的正式服务。

> 边界说明：`.secrets.key` 与 `secrets.enc.json` 同在本机时，本机上的其他用户仍可解密。
> 这套方案防的是「推送到公开仓库造成永久泄露」，不是「本机被入侵」。
> 需要更强保护时改用 `IOT_SECRETS_PASSPHRASE` 环境变量（口令不落盘）或系统密钥环。

## 二十四、EMQX 连接数：为什么只有 1，以及怎么变成 10 + 1

### 24.1 现象

EMQX Dashboard「集群概览」显示 **总连接数 1 / 在线连接数 1 / 主题数 1 / 订阅数 1**。
台账里明明有 10 台设备，网站也显示 10 台，为什么 Broker 只认 1 条链路？

> 一句话：**主题多 ≠ 连接多；消息多 ≠ 连接多**。
> EMQX 的「在线连接数」统计的是活着的 MQTT 客户端链路，不是被模拟出来的设备台数。

### 24.2 排障：先看客户端列表，不要猜

```bash
docker exec iot-emqx emqx_ctl clients list
```

结果只有一条：

```
Client(iot-telemetry-ingest-1, ..., subscriptions=1, ... connected=true, ...)
```

再查 Java 进程，发现只有 `iot-auth / iot-device / iot-alarm / iot-telemetry / iot-gateway`
五个业务服务在跑，**`iot-simulator` 根本没启动**。所以那 1 条连接是接入服务的**订阅端**
（订阅 `iot/+/telemetry`），不是任何一台模拟设备。

结论是两个问题叠加：① 模拟器进程没跑；② 即便跑了，旧代码也只建一条连接。

### 24.3 四类常见原因与本项目命中情况

| # | 原因 | 判据（客户端列表） | 本项目 |
|---|---|---|---|
| 1 | 全部设备共用一个 ClientID | 只有 1 条，且反复被顶下线、连接时间一直刷新 | 未命中（旧代码拼随机后缀，不撞车） |
| 2 | **单连接 + 换主题发数据** | 消息有 10 套，但只有 1 个客户端 | **命中** |
| 3 | 连上立刻断 / keepalive 超时 | 列表里 `connected=false` 或条目反复出现又消失 | 未命中 |
| 4 | 只造数据包，没有真正 connect | 设备侧 0 条连接 | 未命中（订阅端那条不是模拟器） |

旧版 `DeviceSimulator` 的关键证据：整个类只有一个 `private MqttClient client;`，
`connect()` 里用 `clientIdPrefix + UUID随机串` 建**一条**连接，
`publish()` 里 10 台设备轮流 `client.publish("iot/" + deviceNo + "/telemetry", ...)`。
数据本身是对的，但在 Broker 眼里自始至终只有一个客户端。

### 24.4 修复：每台设备一条独立长连接

| 项 | 改前 | 改后 |
|---|---|---|
| `MqttClient` | 全进程 1 个字段 | `SimDevice` 内每台 1 个 |
| ClientID | `iot-simulator-<8位随机>` | **`iot-simulator-<deviceNo>`**，列表里能直接对上台账 |
| 建连次数 | 1 次 | 10 次，各自独立 `MemoryPersistence` / keepalive |
| 发布 | `client.publish(topic)` | `device.client.publish(topic)`，用自己的链路发 |
| 断线恢复 | Paho `automaticReconnect` | 每 15 秒 `ensureConnections()` 统一检查重建，避免两套重连逻辑打架 |
| 单台连不上 | 抛异常导致整个进程启动失败 | 只记日志，交由守护下轮重试 |
| 配置 | 无 | 新增 `sim.keep-alive-seconds`（默认 30） |
| 启动 | 手工拼环境变量 | 新增 `start-simulator.bat`（自动解密保险箱并注入） |

`ClientID` 用设备编号而不是随机数，是为了排障时一眼看出哪台掉线；
代价是同一时刻只能跑一个模拟器实例，多开时用 `--sim.client-id-prefix=other` 换前缀。

### 24.5 为什么面板是 11 而不是 10

EMQX 的「连接数」统计**所有** MQTT 客户端，后端接入服务本身也是一个客户端：

| 客户端 | 数量 | 角色 |
|---|---|---|
| `iot-simulator-SAE_00676_CH1` … `SAE_00930_CH1` | **10** | 10 台模拟设备的发布端 |
| `iot-telemetry-ingest-1` | **1** | 接入服务的订阅端（`iot/+/telemetry`） |
| **总连接数 / 在线连接数** | **11** | `broker stats` 的 `connections.count` |

所以把模拟器改成 10 条独立连接后，面板会显示 **11**，不是 10。
要只看设备，在「客户端列表」按 `iot-simulator-*` 过滤；
要看业务口径的「在线设备 10 台」，看网站监测概览 / 设备地图（`dev_device.status = 1`）。

### 24.6 启动方式

双击项目根目录的 **`start-simulator.bat`**：它会先 `call deploy\local-env.bat`
注入 `${IOT_DB_PASSWORD}` 等环境变量，再前台启动 jar，日志直接可见，关窗口即停止。
`start-all.bat` **不自动拉起模拟器**（它会持续写库），只在 READY 提示里给出这个入口。

> 提醒：模拟器每 5 秒一轮、10 台设备，会持续写入 `ts_telemetry` 并在指标越界时产生告警；
> 演示结束后关掉窗口，避免数据库无谓增长。

### 24.7 实测证据（2026-12-02 15:20 ~ 15:23）

- 模拟器日志：10 行「设备 `SAE_xxx` 已连接（clientId=`iot-simulator-SAE_xxx`）」，
  随后 `连接建立完成：10/10 条在线`、`第 1 轮：已上报 10 台设备，在线连接 10/10`。
- `emqx_ctl clients list`：**11** 条，10 个 `iot-simulator-*` + 1 个 `iot-telemetry-ingest-1`。
- `emqx_ctl broker stats`：`connections.count = 11`、`live_connections.count = 11`、
  `sessions.count = 11`、`subscribers.count = 1`。
- 数据链路：近 5 分钟 `ts_telemetry` 新增 **1,900 行**、`COUNT(DISTINCT device_id) = 10`、
  `dev_device.last_report_at` 更新 **10** 台、`status = 1` 在线 **10** 台；
  `iot-telemetry` 日志出现规则引擎「告警触发」，证明「连接 → 发布 → 订阅 → 入库 → 规则」全链路通畅。

---

## 二十五、报警批量处理与管理员新增用户

### 25.1 报警批量处理：一个接口、四种动作

`POST /api/v1/alarms/batch`，请求体 `{ action, ids, remark? }`，`ids` 上限 200。

| action | 状态流转 | 说明 | 权限 |
|---|---|---|---|
| `confirm` | 0 → 1 | 批量确认，责任人记为当前账号 | 登录用户 |
| `handle` | 0 / 1 → 2 | 批量处置，**必须填说明**，同一份说明写入每条 | 登录用户 |
| `false-alarm` | 0 / 1 → 3 | 批量标记误报，必须填说明 | **ADMIN** |
| `restore` | 2 / 3 → 0 | **批量复原**：终态回退到待处理 | **ADMIN** |

另有单条复原 `POST /api/v1/alarms/{id}/restore`，与批量共用
`AlarmService.restore`，保证单条和批量走的是同一套规则。

**为什么四种动作收进一个接口**：前端只需要一组批量按钮，后端只维护一处
「ids 校验 / 上限 / 结果汇总 / 逐条明细」。动作字段用字符串而不是枚举，
是为了让未知动作走 `BizException(400, "不支持的批量操作")`，
而不是 Jackson 反序列化失败的框架异常（前端只会看到「请求格式错误」）。

**为什么不加 `@Transactional`**（这是本轮最关键的取舍）：
批量场景下「整批回滚」是错误语义。用户勾了 20 条，其中 3 条已被别人抢先处置，
正确结果是 **17 条成功 + 3 条明确告知原因**；包在一个事务里的话，
第 18 条抛异常会让前 17 条全部回滚，用户看到「一条都没处理」，还不知道该重选哪些。

实现上逐条复用 `confirm / handle / markFalseAlarm / restore` 四个单条方法，
每条都是「带条件的 UPDATE」自身原子，不需要事务也已保证并发安全。
代价是 N 条记录 2N 次 SQL（先查存在与状态，再更新），在 200 条上限内完全可接受，
换来的是**与单条操作完全一致的状态语义**——不会出现「单条点能过、批量点同一条却被放过」的两套规则。
`ids` 先经 `LinkedHashSet` 去重保序，重复勾选、重复 ID 不会让同一条被处理两次。

响应是逐条明细，不只是三个数字：

```json
{
  "total": 5, "success": 2, "failed": 3,
  "items": [
    { "id": 88, "success": false, "message": "该告警尚未闭环，无需复原" },
    { "id": 96, "success": true,  "message": "成功" }
  ]
}
```

前端把失败原因列成清单弹出来（用 Vue VNode 拼，不拼 HTML 字符串，避免把后端文案当 HTML 注入）。

### 25.2 「复原」为什么是唯一允许往回走的状态流转

`AlarmRecord` 原状态机把 2（已处置）/ 3（误报）定义为终态。本轮补了一条**受控**回退路径，
专用于纠正误点「处置完成」、把真实告警标成误报这类现场误操作。三条约束：

1. 只对终态生效，待处理 / 处置中的记录返回 `STATE_CONFLICT`，不会打断正常流程；
2. 仅 ADMIN 可调用，前端按钮、批量栏、后端 Service 三重校验；
3. **清空 `confirm_time` / `handle_time` / `handler_id` / `handle_remark`**。
   只改 `status` 会留下「现在是待处理，但时间线写着已处置」的自相矛盾记录。

记 WARN 而非 INFO 日志，便于单独筛查这类改写历史的操作。

### 25.3 前端交互

`views/alarms/AlarmView.vue` 在表格加 `type="selection"` 多选列（**不加 `reserve-selection`**：
翻页后还留着上一页的勾选，用户很容易在不知情的情况下把看不见的记录一起处置掉），
勾选后才浮出批量操作栏：批量确认 / 批量处置 / 批量误报 / 批量复原 / 清空选择。

- 处置与误报复用原有说明弹窗（`batchAction` 标记批量模式），一份说明提交给批量接口；
- 确认与复原先弹确认框，复原额外说明「会清空处置记录」；
- 操作列对已闭环行给 ADMIN 增加「复原」按钮；
- 批量误报 / 批量复原对 OPERATOR 置灰并 tooltip 说明原因，后端同样会返回 403。

### 25.4 管理员新增用户：写库链路与默认权限

`GET /api/v1/auth/users`（列表）与 `POST /api/v1/auth/users`（新增），**都要求 ADMIN**。
路径落在网关已有的 `/api/v1/auth/**` 路由下且**不在白名单**，所以到达前已经过 JWT 验签与 Redis 白名单。
后端 `UserAdminController.requireAdmin` 再判一次角色，前端的菜单隐藏 / 路由守卫只是第一道闸。

请求与落库：

| 环节 | 做法 |
|---|---|
| 口令传输 | 前端每次提交实时取 `/auth/public-key`，用 **SM2 公钥加密**；与登录同一条链路，不新开明文入口 |
| 口令校验 | 服务端 SM2 解密后校验 8~64 位且含字母与数字（前端校验之外再做一次，防绕过页面直调接口） |
| 口令存储 | `Sm3Util.randomSalt()` 生成 16 位随机盐 + `SM3(明文+盐)` 64 位摘要，与 `sql/02-data.sql` 种子账号同口径 |
| 写库 | 同一事务内插 `sys_user` 与 `sys_user_role`；`create_time` 交给数据库默认值 |
| 默认角色 | **OPERATOR（运维人员）**，`device:read` / `alarm:read` / `alarm:handle` / `overview:read` |
| 角色来源 | 按 `role_code` 查 `sys_role`，**不硬编码 `role_id`**；可选 VIEWER / ADMIN，选 ADMIN 时前端二次确认、后端记 WARN |
| 响应 | 回显 userId、角色名与实际权限码，便于管理员核对 |

**「一般的应该有的管理权限」= OPERATOR**：能看设备、能读告警、能处置告警、能看概览；
不含 `device:write` / `device:delete`，也不含标记误报、复原告警、新增用户。
新账号默认最小权限，需要更高权限由管理员显式选角色，而不是一建出来就是第二个超级管理员。

两个容易踩的边界已在代码里处理：

- **查重必须包含逻辑删除记录**：`sys_user.uk_username` 是唯一索引，不认 `del_flag`。
  若用 `BaseMapper.selectOne`（自动追加 `del_flag=0`）判重，删过的账号能通过 Java 校验，
  却在 INSERT 时撞唯一索引抛 500。所以 `countByUsernameAny` 是原生 SQL 不带软删除条件。
- **事务不能加在 `AuthService` 上**：`login` 明确不能加事务（否则「失败次数 +1」被回滚，
  暴力破解防护失效），而新增用户必须两表同事务。两种相反约束放进同一个类，
  迟早有人给类上加一个 `@Transactional` 把登录拖进去，所以拆成独立 `UserAdminService` Bean。

列表 VO 刻意不含 `password` / `salt` / `phone`——列表接口最容易被忽略，却是泄漏面最大的地方。

### 25.5 前端入口

| 入口 | 位置 | 可见性 |
|---|---|---|
| 侧边栏「系统管理 → 用户管理」 | `SideMenu.vue` 新增分组 | `v-if="user.isAdmin"` |
| 顶栏头像下拉「新增用户」 | `AppHeader.vue` → `/users?create=1` | `v-if="user.isAdmin"`，页面挂载后自动开弹窗 |
| 路由 `/users` | `router/index.js`，`meta.requiresAdmin` | 守卫放在 `restore()` **之后**（刷新时 roles 还是空的，放前面会把刚恢复会话的管理员挡回概览页） |

### 25.6 实测证据（2026-12-02 16:00 ~ 16:06）

`output/verify/verify-batch-users.mjs`（临时脚本，不入库）走真实
SM2 + 滑块 ticket + JWT 链路，**20 / 20 项通过**：

- 用户列表 ADMIN 可见 2 个账号、OPERATOR 被拒 `code=403`；
- ADMIN 新增 `demo_ops_01`（默认 OPERATOR，权限 4 项），数据库核对
  `sys_user` + `sys_user_role` + `sys_role` 三表落库、salt 16 位、摘要 64 位、状态 1；
  重复账号 `40901`、OPERATOR 新增被拒 `403`；**用新账号真实登录成功**且 `roles=[OPERATOR]`
  （这一条同时证明 SM3 摘要与盐的口径正确）；
- 批量确认 6/6、批量处置 6/6、OPERATOR 批量确认放行、
  OPERATOR 批量复原 / 批量误报均 `403`；
- 混合批次（3 条未闭环 + 2 条已处置）执行 `restore`：
  `total=5 success=2 failed=3`，失败项逐条给出「该告警尚未闭环，无需复原」——
  证明不整体回滚、逐条结果可用；
- 批量误报 2/2 → 批量复原 2/2；单条复原接口 `code=0`；
  复原后 `confirm_time / handle_time / handler_id / handle_remark` 全部为 NULL；
- 测试产生的状态变化已还原，残留终态记录 **0**。

无头 Chrome CDP 实渲染（1600×900）截图：
`docs/images/alarm-batch.png`、`alarm-batch-selected.png`、
`user-manage.png`、`user-create-dialog.png`。
DOM 断言：报警页 10 行、批量栏初始隐藏、全选后显示「已选 10 条」及 4 个动作按钮；
侧边栏出现「系统管理 / 用户管理」；用户管理页 3 行、新增弹窗 6 个字段、角色默认「运维人员」。
页面无 JS 异常（仅浏览器自动请求 `favicon.ico` 的一条 404 噪音）。

> 演示账号说明：`demo_ops_01 / Demo2026ops` 是本轮验证时**通过新增用户接口真实写入**的账号，
> 不属于 `sql/02-data.sql` 的种子数据，用来证明「添加后写入数据库」这条链路可复现。
> 不需要的话可在数据库里逻辑删除（`UPDATE sys_user SET del_flag=1`）。


