# 📸 MemoShot

MemoShot 首个 Docker 自托管版本：把 Memos 的随手记和 Readeck 的稍后读合并成一个程序，数据全部在你自己的服务器上。

The first Docker self-hosted release of MemoShot: Memos-style quick notes and Readeck-style read-it-later bookmarks in one app, with all data on your own server.

## 功能 / Features

- 笔记：时间流快速记录、`#标签` 自动提取、置顶/收藏/归档、全文搜索 / Notes: timeline capture, automatic `#tag` extraction, pin/favourite/archive, full-text search
- 书签：抓取标题/摘要/正文、阅读时长、未读状态、纯正文离线快照与阅读器 / Bookmarks: fetched title/description/text, reading time, unread state, plain-text offline snapshots and reader mode
- 手机自适应 + PWA + 安卓 WebView 源码；单密码登录（可选）/ Responsive UI + PWA + Android WebView source; optional single-password login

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

### v1.0.0
- 首个 Docker 自托管版本：Memos 式笔记（#标签、时间流）+ Readeck 式书签（抓取标题/正文、阅读时长、未读状态、纯正文离线快照）；手机自适应 + PWA + 安卓 WebView 源码；单容器 Flask + SQLite；含 NPM 与 Caddy 两种反代配置。
- First Docker self-hosted release: Memos-style notes (#tags, timeline) + Readeck-style bookmarks (fetched title/text, reading time, unread state, plain-text offline snapshots); responsive UI + PWA + Android WebView source; single-container Flask + SQLite; reverse-proxy configs for both NPM and Caddy included.
