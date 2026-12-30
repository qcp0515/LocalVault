# 构建记录

## 2.0.0（构建 18）

- 包名 `com.localvault`，最低 API 28，目标 API 36。使用 JDK 17、Gradle 8.13、AGP 8.13.2 和 Kotlin 2.2.21。
- 离线 Release 构建通过，包括 R8、`lintVitalRelease` 与 `verifyReleaseOffline`。APK 未开启调试，禁用系统备份，不含网络或网络状态权限。
- 通过 APK 签名校验，签名证书与 1.5.2 一致。核对了 228 条离线图标索引及其引用的图片资源。
- 数据库沿用 Room 自动迁移链 1 → 2 → 3 → 4。新版加密备份采用 v2 格式，并保留 v1 读取路径。
- 本次打包未运行单元测试或设备自动化测试。构建和包检查不代表所有系统版本、厂商设备及实际迁移场景均已验证。

发布文件为 `LocalVault-2.0.0-update.apk`，共 13,879,216 字节。

SHA-256 `216c943e59c3df4cc3aa9abe7e7e85447ad2b4f56fcba75f48cc3b7b9bda6f7c`

[查看 1.5.2 及更早版本的验证记录](https://github.com/qcp0515/LocalVault/blob/v1.5.2/VALIDATION.md)
