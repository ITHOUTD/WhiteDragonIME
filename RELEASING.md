# 小白龙输入法 GitHub 发布准备

## 检查源码

本地开发仓库保留历史。首次公开可从单独整理的源码快照开始，避免公开早期交接记录中的本机路径。配置 GitHub 远端前，确认站点和仓库归属以及公开范围。

- 检查待发布的 Git 树，保持签名文件、API Key、Android SDK 的本机配置、聊天、笔记、日志和私有备份在仓库之外。
- 运行 `pwsh -File scripts/check-local-paths.ps1`，再运行 `./gradlew :app:assembleDebug` 验证源码构建。
- 核对项目 MIT 授权的版权署名、第三方声明以及仍待确认的文件。发布 APK 时，根据届时实际打包的组件随附适用的许可证和版权声明，并按相关许可提供对应源码及生成材料。 [项目许可证](LICENSE) · [第三方开源声明](THIRD_PARTY_NOTICES.md)

## 发布签名包

日常覆盖安装版本使用 `:app:assembleDaily`，沿用此前日用包的应用 ID 与签名。GitHub 标签工作流使用 `:app:assembleRelease`，发行应用 ID 与日用版不同。

仅发布源码时无需配置签名。需要签名发布时，按工作流配置 GitHub Actions Secrets `KEYSTORE_BASE64`、`RELEASE_STORE_PASSWORD`、`RELEASE_KEY_ALIAS`、`RELEASE_KEY_PASSWORD`。签名包先核对包名、版本、证书指纹和要支持的升级路径，再推送版本标签。
