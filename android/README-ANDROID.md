# MemoShot 安卓 App

两种用法，任选其一：

## 方式一：PWA 安装（推荐，免打包）
手机浏览器打开你的 MemoShot 地址，浏览器菜单 →「添加到主屏幕 / 安装应用」。图标、离线缓存、系统分享菜单（分享链接 → MemoShot）都走 PWA 的 share_target，不用装 APK。

## 方式二：原生 APK（本目录源码）
一个极简 Kotlin WebView 壳：
- 打开就是你的 MemoShot，支持系统「分享 → MemoShot」直接存书签（AndroidManifest 已注册 SEND intent）
- 支持返回键回退

**服务器地址不用改代码**：首次打开 App 会显示设置界面，填入你的 MemoShot 地址（默认已填 https://memo.333002.xyz，可改成自己的）保存即可，App 会记住；以后想换地址，点页面右上角的 ⚙ 按钮重新设置。

## 打包 APK

### GitHub Actions（推荐，不用装 Android Studio）
仓库带了 `.github/workflows/build-apk.yml`：
- 在 GitHub 仓库页 → **Actions** → **Build APK** → **Run workflow**，跑完在该次运行页面底部 **Artifacts** 里下载 `memoshot-apk`（就是 app-debug.apk）
- 推送代码到 main 分支（android/ 有改动时）也会自动打包
- 推送 `v*` 标签时，APK 会自动附加到对应的 Release 里

### 本地 Android Studio
用 Android Studio 打开 `android/` 目录 → Build → Build APK(s)，APK 在 `app/build/outputs/apk/debug/`。debug 版自用可直接安装，不需要签名。
