# MemoShot 安卓 App（原生版 v2.0）

原生 Kotlin App，直连 MemoShot 服务器的 API——不是网页套壳：
原生登录、原生时间流列表（卡片、缩略图、标签）、原生详情页和编辑页、
搜索与筛选（全部/笔记/书签/未读/收藏/归档）、下拉刷新、分享到 MemoShot 存书签。

只有文章的「阅读器 / 离线快照」两个页面用内置小浏览器打开（文章 HTML 排版需要），其余全是原生界面。

## 使用
1. 首次打开先填服务器地址（默认 `https://memo.333002.xyz`），再用你的 MemoShot 账号登录。
2. 登录状态保存在手机上，下次打开直接进时间流；顶栏可退出登录、换服务器。
3. 右下角 **+** 写笔记 / 存书签；点卡片进详情：标已读、收藏、置顶、归档、删除、重新抓取都在详情页。
4. 在浏览器里「分享 → MemoShot」可直接把当前网页存为书签。

## 自己打包（GitHub Actions）
仓库已带 `.github/workflows/build-apk.yml`：推送到 main 或手动 Run workflow 都会打包，
产物在 Actions 运行页的 Artifacts 里（`memoshot-apk`），解压即 `app-debug.apk`。
本地打包则：Android Studio 打开 `android/` 目录直接运行/构建即可。
