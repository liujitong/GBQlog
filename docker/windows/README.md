# GBQlog 部署包（D:\gbqlog-deploy）

本目录是 GBQlog 的 **Windows + Docker Desktop 一键部署包**，所有部署文件、日志、备份都放在 D 盘，
Docker Desktop 的镜像/容器数据也放在 D 盘（`D:\Docker\data`），避免占用 C 盘。

```
D:\gbqlog-deploy\
├── docker-compose.yml      三容器编排（mysql + backend + nginx 前端）
├── .env                    环境变量（密钥已随机生成，端口 8088）
├── config\source-path.txt  源码位置（默认 E:\日志软件（GBQ)\gbqlog）
├── src\                    由 sync-source.ps1 同步过来的构建上下文（backend / frontend）
├── mysql\init\             数据库首次初始化脚本
├── installer\              WSL2 离线安装包（Microsoft.WSL_2.7.13.0_x64.msixbundle）
├── scripts\                安装 / 同步 / 启停 / 日志 / 备份 / 恢复
├── logs\                   容器日志（backend、nginx）
└── backup\                 数据库备份（.zip）
```

---

## 一、首次安装（一次性，约 10 分钟）

### 1. 安装 WSL2 运行时（**需要管理员权限**）

Docker Desktop 的 Linux 引擎完全依赖 WSL2。开始菜单搜索 `PowerShell` → 右键 **以管理员身份运行**：

```powershell
powershell -ExecutionPolicy Bypass -File D:\gbqlog-deploy\scripts\install-wsl.ps1
```

脚本直接安装 `installer\` 里的离线 MSIX 包（**不需要联网，也不调用 `wsl.exe`**），
完成后应能看到 `C:\Program Files\WSL\tools\kernel`。

> 这一步不能用 `wsl --update` 代替：在启用了程序黑名单/受限策略的机器上 `wsl.exe` 会被拒绝执行
> （报 `Access is denied`），Docker 引擎正好卡在这一步。离线包安装可以绕过这个限制。

### 2. 安装 Docker Desktop（**需要管理员权限**）

```powershell
powershell -ExecutionPolicy Bypass -File D:\gbqlog-deploy\scripts\install-docker.ps1
```

脚本会依次完成：

1. 启用 `WSL` 与 `VirtualMachinePlatform`（若未启用，**需要重启一次**）；
2. 调用 `install-wsl.ps1` 装好 WSL2 运行时（已装则跳过）；
3. 用 `winget` 安装 Docker Desktop（约 600 MB，自动接受协议）；
4. 把 Docker 数据目录改到 `D:\Docker\data`；
5. 写入国内镜像加速（`docker.m.daocloud.io` 等），否则拉基础镜像大概率失败。

> 如果你的账号没有管理员权限，或者 winget 拉取失败，可手动安装：
> <https://desktop.docker.com/win/main/amd64/Docker%20Desktop%20Installer.exe>
> 安装时勾选 **Use WSL 2 instead of Hyper-V**。

### 3. 重启并启动 Docker Desktop（**必须手动点图标**）

重启后**从开始菜单点击 Docker Desktop 图标**，等待左下角显示 `Engine running`，
首次会要求接受协议（Accept）。

> ⚠️ 这一步必须由你自己在桌面上启动。从受限/沙箱终端里 `Start-Process` 拉起来的
> Docker Desktop 拉不起 Linux 引擎（`wsl.exe` 被策略拒绝，日志里是
> `fork/exec C:\Windows\System32\wsl.exe: Access is denied`），进程随后会被回收。

若忘记在安装前改数据目录，打开：
`Settings → Resources → Advanced → Disk image location` 改成 `D:\Docker\data` → `Apply & restart`。

### 4. 检查环境

```powershell
powershell -ExecutionPolicy Bypass -File D:\gbqlog-deploy\scripts\check-env.ps1
```

期望看到：

```
[OK] docker found
[OK] engine running, server version 2x.x
[OK] data root: D:\Docker\data
[OK] port 8088 is free
```

### 5. 构建并启动

```powershell
powershell -ExecutionPolicy Bypass -File D:\gbqlog-deploy\scripts\start.ps1 -Open
```

脚本流程：检查引擎 → 同步源码 → `docker compose build` → `up -d` → 轮询 8088 直到可访问。
首次构建要拉取 maven / node / nginx 基础镜像，视网速 5~20 分钟；之后重建只需 1~2 分钟。

---

## 二、访问

| 项 | 值 |
| --- | --- |
| 地址 | <http://localhost:8088> |
| 默认管理员 | 见 `.env` 中 `GBQLOG_ADMIN_USER` / `GBQLOG_ADMIN_PASSWORD` |
| 接口文档 | <http://localhost:8088/swagger-ui.html> |

> 登录后请立即在「个人中心 → 修改密码」改掉默认密码。
> 局域网其他设备访问：把 `.env` 的 `GBQLOG_PUBLIC_URL` 改为 `http://<本机IP>:8088`，再 `docker compose up -d`。

### 管理员账号 / 忘记密码

首个管理员由 `.env` 的 `GBQLOG_ADMIN_USER` / `GBQLOG_ADMIN_PASSWORD` 在**数据库为空时**创建：

```powershell
Select-String -Path D:\gbqlog-deploy\.env -Pattern '^GBQLOG_ADMIN'
```

> `admin / admin123` 只适用于 `dev` profile（`run-local.ps1` 那种本地跑法）。
> **Docker 部署用的是 `.env` 里的随机密码**，两者不一样，这是最常见的登录失败原因。

管理员已存在时，改 `.env` 里的密码**不会**自动生效（初始化器只在账号不存在时创建）。
要重置密码：

1. 改 `.env`：`GBQLOG_ADMIN_PASSWORD=<新密码>`，并把 `GBQLOG_ADMIN_RESET_PASSWORD` 改成 `true`
2. `docker compose up -d backend`（启动日志会打印"已按 GBQLOG_ADMIN_RESET_PASSWORD=true 重置管理员"）
3. 用新密码登录
4. **把 `GBQLOG_ADMIN_RESET_PASSWORD` 改回 `false`，再 `docker compose up -d backend`**
   —— 否则每次重启都会把密码覆盖回 `.env` 里的值

---

## 三、日常运维

| 操作 | 命令 |
| --- | --- |
| 启动 / 重建 | `powershell -ExecutionPolicy Bypass -File .\scripts\start.ps1` |
| 只重启（不重新构建） | `...\start.ps1 -NoBuild` |
| 停止（保留数据） | `...\scripts\stop.ps1` |
| 移除容器与网络 | `...\scripts\stop.ps1 -Down` |
| 查看日志 | `...\scripts\logs.ps1` / `...\logs.ps1 backend` |
| 数据库备份 | `...\scripts\backup.ps1` → `backup\gbqlog-时间戳.zip` |
| 数据库恢复 | `...\scripts\restore.ps1 -File .\backup\gbqlog-xxx.zip` |
| 查看容器状态 | `docker compose ps` |
| 无 Docker 时本机跑 | `...\scripts\run-local.ps1` / `...\run-local.ps1 -Stop` |

### 不想用 Docker？本机直接跑（临时验证用）

Docker 引擎一时起不来时，可以用进程方式把整套跑起来看效果：

```powershell
powershell -ExecutionPolicy Bypass -File D:\gbqlog-deploy\scripts\run-local.ps1
# 停止
powershell -ExecutionPolicy Bypass -File D:\gbqlog-deploy\scripts\run-local.ps1 -Stop
```

- 后端：`java -jar target\gbqlog-server.jar --spring.profiles.active=dev`（**H2 文件库**，数据在 `src\backend\data`）
- 前端：`vite preview` 托管 `dist`，8088 端口反代 `/api` → 8080
- 默认账号 `admin / admin123`（仅 dev profile）

> 这只适合本机验收：用的是 H2 而不是 MySQL，也没有容器隔离。
> 正式部署请走 Docker（数据在 MySQL 8，可备份/恢复/迁移老库）。

### 更新代码后重新部署
1. 在 `E:\日志软件（GBQ)\gbqlog` 里改代码并提交；
2. 执行 `scripts\start.ps1`（会自动 `sync-source` + 重建镜像，数据库数据保留）。

只想重建某个服务：

```powershell
cd D:\gbqlog-deploy
docker compose build backend
docker compose up -d backend
```

### 老版本数据迁移

服务起来后，用管理员登录 → 「系统管理 → 旧库迁移」填老库 JDBC 连接，
**先勾选"试运行"**核对计数，再正式迁移。详见项目 `docs/03-迁移指南.md`。

---

## 四、常见问题

| 现象 | 处理 |
| --- | --- |
| `docker` 命令找不到 | Docker Desktop 未装好或未启动；装完需重启一次让 PATH 生效 |
| `WSL 2 installation is incomplete` | 管理员跑 `scripts\install-wsl.ps1`（离线包，不依赖 `wsl.exe`）；或安装 [WSL2 内核更新包](https://aka.ms/wsl2kernel) |
| Docker 启动即崩，日志含 `wsl.exe ... Access is denied` | `wsl.exe` 被执行策略/程序黑名单拦了。从桌面手动启动 Docker Desktop；仍失败则在安全中心 → 命令安全 → 程序黑名单里移除 `wsl.exe` |
| 登录/接口报 `Invalid CORS request` | 浏览器 POST 会带 `Origin`，nginx 透传给后端，后端不在白名单就拒。把 `.env` 的 `GBQLOG_PUBLIC_URL` 改成实际访问地址（如 `http://192.168.1.10:8088`），再 `docker compose build backend && docker compose up -d backend`。本地回环地址已不限端口 |
| 提示「用户名或密码错误」 | Docker 环境的密码是 `.env` 里的 `GBQLOG_ADMIN_PASSWORD`，不是 `admin123`；见上文「管理员账号 / 忘记密码」 |
| 端口 8088 被占用 | 改 `.env` 的 `HTTP_PORT`（如 8090），再 `docker compose up -d` |
| 构建卡在拉镜像 | 已默认写入国内加速源；若仍失败，`Settings → Docker Engine` 里换一个可用源后 `Apply & restart` |
| `no space left on device` | 数据目录没迁到 D 盘，见第一节第 2 步 |
| 数据库连不上 / 后端重启 | `scripts\logs.ps1 mysql` 看是否初始化未完成；首次启动需等 MySQL healthy（约 30~60 秒） |
| 页面能开但接口 502 | `docker compose ps` 看 backend 是否 healthy；`logs.ps1 backend` 看启动异常 |
| 想彻底重来 | `stop.ps1 -Purge`（**会删除全部 QSO 数据**），再 `start.ps1` |

---

## 五、数据在哪

| 内容 | 位置 |
| --- | --- |
| MySQL 数据 | Docker 命名卷 `gbqlog-mysql-data`，物理上位于 Docker 的磁盘镜像 `docker_data.vhdx` 内（见下方说明） |
| 后端日志 | `D:\gbqlog-deploy\logs\backend` |
| Nginx 日志 | `D:\gbqlog-deploy\logs\nginx` |
| 备份 | `D:\gbqlog-deploy\backup` |
| 构建上下文 | `D:\gbqlog-deploy\src`（由脚本从 E 盘同步，可随时删除重建） |

**关于 `docker_data.vhdx` 的位置**（很容易误判）：

- Docker Desktop **4.30+** 的 WSL2 引擎只认 `WslDataFolder`，`DataFolder` 已被忽略；
- 默认落在 `%LOCALAPPDATA%\Docker\wsl\disk\docker_data.vhdx`（**C 盘**）；
- `docker info --format '{{.DockerRootDir}}'` 返回 `/var/lib/docker` 是容器内路径，**不能**用来判断宿主机位置；
- 已有数据不会被配置改动自动搬走。要迁到 D 盘请用：
  `Settings → Resources → Advanced → Disk image location → D:\Docker\data → Apply & restart`
  （Docker 会自动搬运，容器和镜像都保留）。

> 备份请用 `scripts\backup.ps1`（逻辑备份，可跨版本恢复），而不是直接拷贝 vhdx
> —— 后者只能在完全相同的 MySQL 版本下使用。
