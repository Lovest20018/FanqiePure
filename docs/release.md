# 正式版发布步骤

1. 同步更新 Gradle、module.prop、update.json 和 CHANGELOG.md。提交到 debug 分支，确认 GitHub Actions 的无签名编译通过。CI 只有读取权限，不保管密钥、不上传构建产物。
2. 在本机设置 KEYSTORE_PATH 指向仓库外的正式密钥库，按需设置 KEYSTORE_ALIAS、KEYSTORE_PASSWORD 和 KEYSTORE_KEY_PASSWORD。执行 `./gradlew :app:assembleRelease`，在真机上测试签名后的 APK。私钥、密码和密钥库备份均留在本机。
3. 从干净的发布提交运行 `python scripts/verify_release.py app/build/outputs/apk/release/app-release.apk "$ANDROID_HOME/build-tools/35.0.0" --prepare`。Windows PowerShell 请使用 `$env:ANDROID_HOME`。脚本检查 v1.0.0 证书、包名、版本、更新链接和日志，在 build/release 中生成 APK、SHA256SUMS.txt 和 RELEASE_NOTES.md。
4. 用同一份 APK 和 RELEASE_NOTES.md 创建两份草稿。源码仓库使用 v版本号 标签，指向发布提交，附加 SHA256SUMS.txt。模块仓库使用 版本码-版本号 标签，同步 README（图片和链接改用绝对地址）与 SUMMARY。下载两份草稿的 APK，再次运行上述检查（去掉 --prepare），对比 SHA-256 与实测包。任何校验失败都应停止发布。
5. 先发布 GitHub 正式版，确认下载可用后将同一提交快进到 main，再公开模块仓库版本。检查两个公开下载、更新地址和 GitHub Actions。发布事件和手动运行均会重新验证 GitHub 上的签名与校验和。
