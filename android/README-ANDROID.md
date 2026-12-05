# MemoShot 安卓 App

两种用法，任选其一：

## 方式一：PWA 安装（推荐，免打包）
手机浏览器打开你的 MemoShot 地址（如 http://服务器IP:8025），浏览器菜单 →「添加到主屏幕 / 安装应用」。图标、离线缓存、系统分享菜单（分享链接 → MemoShot）都走 PWA 的 share_target，不用装 APK。

## 方式二：原生 APK（本目录源码）
一个极简 Kotlin WebView 壳：
- 打开就是你的 MemoShot，支持系统「分享 → MemoShot」直接存书签（AndroidManifest 已注册 SEND intent）
- 支持文件下载、返回键回退

改地址：打开 `app/src/main/java/com/memoshot/app/MainActivity.kt`，把 `SERVER_URL` 改成你的地址。
打包：用 Android Studio 打开 `android/` 目录 → Build → Build APK(s)。或命令行 `./gradlew assembleDebug`，APK 在 `app/build/outputs/apk/debug/`。
