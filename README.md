# 📸 MemoShot

MemoShot：把 Memos 的随手记和 Readeck 的稍后读合并成一个可 Docker 自托管的程序，数据全部在你自己的服务器上。

MemoShot merges Memos-style quick notes and Readeck-style read-it-later bookmarks into one self-hosted Docker app, with all data on your own server.

## 功能 / Features

- 笔记与书签共用时间流、标签和搜索 / Notes and bookmarks share one timeline, tags and search
- 书签本地缩略图、保留样式的快照 v2、阅读器模式 / Local bookmark thumbnails, styled snapshot v2, reader mode
- 笔记/书签可添加附件，笔记可添加链接 / Attachments for notes/bookmarks; links for notes
- 用户名+密码登录、用户注册、系统设置、多语言（简/繁/英/日）/ Username+password login, user registration, system settings, i18n (zh-CN/zh-TW/en/ja)

## 部署 / Deployment

```bash
# 改 docker-compose.yml 里的 MEMOSHOT_PASSWORD 和端口（默认 8025）后：
docker compose up -d --build
# 或 Caddy + Cloudflare 方案见 docker-compose.caddy.yml 里的注释
# After setting MEMOSHOT_PASSWORD and the port (default 8025) in docker-compose.yml:
docker compose up -d --build
# For the Caddy + Cloudflare setup, see the comments in docker-compose.caddy.yml
```

全部数据在 `./data/`（SQLite 数据库 + 快照），备份打包该目录即可。

All data lives in `./data/` (SQLite database + snapshots); back up by archiving that directory.

## 技术栈 / Tech Stack

Python Flask + SQLite + BeautifulSoup + 原生 JS PWA，镜像基于 `python:3.12-slim`。

Python Flask + SQLite + BeautifulSoup + vanilla-JS PWA, image based on `python:3.12-slim`.

## 更新日志 / Changelog

### v2.1.0
- 笔记（和书签）可添加附件：上传图片/文件（单个最大 20MB，存 `data/uploads/`），图片在卡片中预览；笔记可添加链接，保存后自动抓取标题、封面和快照，按链接预览展示。
- Notes (and bookmarks) can add attachments: upload images/files (max 20 MB each, stored in `data/uploads/`), images previewed in cards; notes can add a link, which fetches its title, cover image and snapshot and renders as a link preview.

### v2.0.0
- 列表缩略图（抓取 og:image 并下载到本地）；快照 v2（保留原网页结构、内联 CSS）；界面美化（卡片布局、深色模式）；用户注册与用户名+密码登录、每用户数据隔离；系统设置页（站点名、默认语言、注册开关、改密码、用户管理）；多语言（简/繁/英/日）。
- List thumbnails (og:image downloaded locally); snapshot v2 (original page structure preserved, CSS inlined); prettier UI (card layout, dark mode); user registration and username+password login with per-user data isolation; a system settings page (site title, default language, registration toggle, password change, user management); i18n (Simplified/Traditional Chinese, English, Japanese).

### v1.0.0
- 首个 Docker 自托管版本：Memos 式笔记（#标签、时间流）+ Readeck 式书签（抓取标题/正文、阅读时长、未读状态、纯正文离线快照）；手机自适应 + PWA + 安卓 WebView 源码；单容器 Flask + SQLite；含 NPM 与 Caddy 两种反代配置。
- First Docker self-hosted release: Memos-style notes (#tags, timeline) + Readeck-style bookmarks (fetched title/text, reading time, unread state, plain-text offline snapshots); responsive UI + PWA + Android WebView source; single-container Flask + SQLite; reverse-proxy configs for both NPM and Caddy included.
