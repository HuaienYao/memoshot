# 📸 MemoShot

MemoShot 把 Memos 的随手记和 Readeck 的稍后读合并成一个可 Docker 自托管的程序：笔记像 Memos 一样快，书签像 Readeck 一样能存正文、能离线看快照，数据全部在你自己的服务器上。

MemoShot merges Memos-style quick notes and Readeck-style read-it-later bookmarks into one self-hosted Docker app: notes as fast as Memos, bookmarks with full text and offline snapshots like Readeck, with all data on your own server.

## 灵感来源 / Inspiration

MemoShot 借鉴了 **Memos** 和 **Readeck** 的设计理念：随手记的时间流与标签来自 Memos 的思路，稍后读、正文提取与离线快照来自 Readeck 的思路，并把两者合并到一个程序里。MemoShot 是独立重新实现的项目，不是 Memos 或 Readeck 的源码合并、分支或官方项目。

MemoShot is inspired by **Memos** and **Readeck**: the quick-note timeline and tagging follow Memos, while read-it-later, full-text extraction and offline snapshots follow Readeck — combined into a single app. MemoShot is an independent re-implementation; it is not a source-code merge, fork, or official project of Memos or Readeck.

## 功能 / Features

- **笔记（Memos 式）/ Notes (Memos-style)**：统一时间流快速记录，`#标签` 自动提取，置顶 / 收藏 / 归档，全文搜索，随机回顾 / Unified timeline, automatic `#tag` extraction, pin / favourite / archive, full-text search, random review
- **书签（Readeck 式）/ Bookmarks (Readeck-style)**：保存链接自动抓取标题、摘要、正文和预计阅读时长，未读 / 在读 / 已读状态，列表显示本地缩略图 / Saving a link fetches its title, description, full text and estimated reading time; unread / reading / read states; local thumbnails in the list
- **离线快照 / Offline snapshots**：保存时生成保留原网页样式（CSS 内联）的快照存入 `data/snapshots/`，断网可看；另有纯正文阅读器模式 / A snapshot preserving the original page styling (inlined CSS) is stored in `data/snapshots/` and works offline; a clean reader mode is also available
- **附件与链接 / Attachments & links**：笔记和书签可添加附件（图片/文件，存 `data/uploads/`，图片直接预览），笔记也可挂链接并自动抓取预览 / Notes and bookmarks can carry attachments (images/files, stored in `data/uploads/`, images previewed inline); notes can also attach a link with an auto-fetched preview
- **用户与设置 / Users & settings**：用户名 + 密码登录、用户注册（管理员可关闭）、每用户数据隔离；管理员可添加/管理用户、改站点设置 / Username + password login, user registration (can be disabled by the admin), per-user data isolation; admins can add/manage users and change site settings
- **管理页 / Management pages**：附件管理、链接管理、全站总览（管理员），服务器状态（CPU/内存/硬盘/网络，仅管理员可见）/ Attachment manager, link manager, admin overview, and server status (CPU/memory/disk/network, admin only)
- **多语言 / i18n**：简体中文 / 繁體中文 / English / 日本語，右上角切换 / Switchable in the top bar
- **手机与安卓 / Mobile & Android**：响应式界面 + PWA 可安装并支持系统分享存书签；`android/` 内含 Kotlin WebView 原生壳源码 / Responsive UI + installable PWA with Web Share Target; a Kotlin WebView shell source is included in `android/`

## 截图 / Screenshots

主页时间流（笔记 + 书签，含置顶、标签和附件预览）/ Home timeline (notes + bookmarks, with pinning, tags and attachment previews)

![MemoShot 主页 / Home](docs/screenshots/home.png)

手机端主页 / Mobile home

![MemoShot 手机端 / Mobile](docs/screenshots/home-mobile.png)

阅读器模式 / Reader mode

![MemoShot 阅读器 / Reader](docs/screenshots/reader.png)

附件管理（管理员可见服务器磁盘状态）/ Attachment manager (server disk status, admin only)

![MemoShot 附件管理 / Attachments](docs/screenshots/attachments.png)

设置页 / Settings

![MemoShot 设置 / Settings](docs/screenshots/settings.png)

登录页 / Login

![MemoShot 登录 / Login](docs/screenshots/login.png)

## 部署 / Deployment

### Docker Compose（本机）/ Local

```bash
# 先改 docker-compose.yml 里的 MEMOSHOT_PASSWORD 和端口（默认 8025）
docker compose up -d --build
# 打开 http://服务器IP:8025
```

### Caddy + Cloudflare（推荐，域名 memo.333002.xyz）/ Caddy + Cloudflare (recommended)

```bash
# 1. Cloudflare 后台 → SSL/TLS → Origin Server → Create Certificate
#    主机名 memo.333002.xyz，有效期 15 年，PEM 格式：
#    证书存 certs/origin.pem，私钥存 certs/origin-key.pem（私钥不要提交到仓库）
# 2. Cloudflare DNS：A 记录 memo → 服务器 IP，必须开小黄云（Proxied）
#    SSL/TLS 模式设为 Full (Strict)（Origin CA 证书只被 Cloudflare 信任）
# 3. 启动（MemoShot 只绑 127.0.0.1:8025，对外只有 Caddy 的 80/443）
docker compose -f docker-compose.caddy.yml up -d --build
# 打开 https://memo.333002.xyz
```

1. In the Cloudflare dashboard → SSL/TLS → Origin Server → Create Certificate for `memo.333002.xyz`, valid 15 years, PEM format: save the certificate as `certs/origin.pem` and the private key as `certs/origin-key.pem` (never commit the key).
2. Cloudflare DNS: an A record `memo` → your server IP, **proxied (orange cloud)**, SSL/TLS mode **Full (Strict)** — an Origin CA certificate is only trusted through Cloudflare's proxy.
3. Start with the command above (MemoShot binds only to `127.0.0.1:8025`; only Caddy exposes 80/443), then open https://memo.333002.xyz

首次启动时，管理员账号由环境变量创建：用户名 `MEMOSHOT_ADMIN_USER`（默认 `admin`），密码 `MEMOSHOT_PASSWORD`（在 compose 文件里改）。

On first start, the admin account is created from environment variables: username `MEMOSHOT_ADMIN_USER` (default `admin`), password `MEMOSHOT_PASSWORD` (set it in the compose file).

## 数据与备份 / Data & Backup

全部数据在 `./data/`：`memoshot.db`（SQLite）、`snapshots/`（快照）、`thumbnails/`（缩略图）、`uploads/`（附件）。备份就是打包这个目录；迁移时把整个项目 + `data/` 拷到新机器重新 `up -d` 即可。根目录的 `clean-orphans.py` 可清理未被引用的孤儿文件（先 dry-run 列清单，带 `delete` 参数才真删）。

All data lives in `./data/`: `memoshot.db` (SQLite), `snapshots/`, `thumbnails/`, `uploads/`. Backing up means archiving that directory; to migrate, copy the project plus `data/` to the new machine and run `up -d` again. `clean-orphans.py` in the project root removes unreferenced orphan files (dry-run first; pass `delete` to actually delete).

## API 简要 / API Summary

`GET/POST /api/items`、`PATCH/DELETE /api/items/<id>`、`POST /api/items/<id>/refetch`、`POST /api/upload`、`GET /api/attachments`、`/api/links`、`/api/system`（仅管理员 / admin only）、`/api/stats`、`/api/export`、`GET /snapshot/<id>`、`GET /reader/<id>`、`GET /thumb/<id>`、`GET /healthz`

## 技术栈 / Tech Stack

Python Flask + SQLite + BeautifulSoup（抓取/正文提取/CSS 内联）+ 原生 JS PWA，无前端构建步骤；镜像基于 `python:3.12-slim`，反向代理用 Caddy 2。安卓端为 Kotlin WebView 壳。

Python Flask + SQLite + BeautifulSoup (fetching / text extraction / CSS inlining) + vanilla-JS PWA, no frontend build step; the image is based on `python:3.12-slim` with Caddy 2 as the reverse proxy. The Android app is a Kotlin WebView shell.

## 更新日志 / Changelog

### v2.3.0
- 注册页删除管理员环境变量说明那一行；顶部栏改回一行布局，搜索栏在同一行内弹性加宽，手机端附件/链接/设置/退出按钮恢复为紧凑小字显示（一行可横向滑动）；磁盘/服务器状态改为仅管理员可见（接口 403、页面不渲染）；删除带附件的笔记/书签时自动删除附件文件并释放空间（带引用检查）；新增 `clean-orphans.py` 清理孤儿文件脚本。
- Removed the admin environment-variable note from the register page; restored a one-row top bar with the search field flexing wider in the same row, and restored the mobile Attachments/Links/Settings/Logout buttons as compact small-font links in one scrollable row; disk/server status is now admin-only (403 from the API, sections not rendered); deleting a note/bookmark now also deletes its attachment files and frees space (with a reference check); added the `clean-orphans.py` orphan-cleanup script.

### v2.2.0
- 顶部搜索栏加宽；新增附件管理页与链接管理页；管理员可查看/管理所有用户的附件、链接与笔记（全站总览）；用户管理增强（后台添加用户、设为/取消管理员、重置密码）；新增修改用户名；设置页顶部 UI 美化并对所有用户开放；新增服务器状态显示（CPU、内存、硬盘、网络速率），附件管理页重点显示磁盘空间。
- Widened the top search bar; added attachment and link management pages; admins can view/manage all users' attachments, links and notes (site-wide overview); improved user management (add users from the backend, toggle admin, reset passwords); added change-username; prettier settings top UI, open to all users; added server status (CPU, memory, disk, network rate), with disk space highlighted on the attachment page.

### v2.1.0
- 笔记（和书签）可添加附件：上传图片/文件（单个最大 20MB，存 `data/uploads/`），图片在卡片中预览；笔记可添加链接，保存后自动抓取标题、封面和快照，按链接预览展示。
- Notes (and bookmarks) can add attachments: upload images/files (max 20 MB each, stored in `data/uploads/`), images previewed in cards; notes can add a link, which fetches its title, cover image and snapshot and renders as a link preview.

### v2.0.0
- 列表缩略图（抓取 og:image 并下载到本地）；快照 v2（保留原网页结构、内联 CSS）；界面美化（卡片布局、深色模式）；用户注册与用户名+密码登录、每用户数据隔离；系统设置页（站点名、默认语言、注册开关、改密码、用户管理）；多语言（简/繁/英/日）。
- List thumbnails (og:image downloaded locally); snapshot v2 (original page structure preserved, CSS inlined); prettier UI (card layout, dark mode); user registration and username+password login with per-user data isolation; a system settings page (site title, default language, registration toggle, password change, user management); i18n (Simplified/Traditional Chinese, English, Japanese).

### v1.0.0
- 首个 Docker 自托管版本：Memos 式笔记（#标签、时间流）+ Readeck 式书签（抓取标题/正文、阅读时长、未读状态、纯正文离线快照）；手机自适应 + PWA + 安卓 WebView 源码；单容器 Flask + SQLite；含 NPM 与 Caddy 两种反代配置。
- First Docker self-hosted release: Memos-style notes (#tags, timeline) + Readeck-style bookmarks (fetched title/text, reading time, unread state, plain-text offline snapshots); responsive UI + PWA + Android WebView source; single-container Flask + SQLite; reverse-proxy configs for both NPM and Caddy included.
