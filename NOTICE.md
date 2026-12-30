# NOTICE / 第三方来源与许可证

本仓库中 **自研代码** 位于以下路径，采用 Apache-2.0 许可证：

- `app/src/main/java/com/wlz/temproot/`
- `app/src/main/aidl/com/wlz/temproot/`
- `app/src/main/AndroidManifest.xml`
- `app/src/main/res/`
- `build.ps1`
- `docs/`

其余目录中的代码来自上游开源项目，**版权归原作者所有**，在此仅作同源编译集成，不主张 authorship：

| 路径 | 上游项目 | 许可证 |
| --- | --- | --- |
| `app/src/main/java/rikka/shizuku/` | [RikkaApps/Shizuku-API](https://github.com/RikkaApps/Shizuku-API) (master 同源源码) | Apache-2.0 |
| `app/src/main/java/rikka/sui/` | [RikkaApps/Shizuku-API](https://github.com/RikkaApps/Shizuku-API) | Apache-2.0 |
| `app/src/main/java/moe/shizuku/api/` | [RikkaApps/Shizuku-API](https://github.com/RikkaApps/Shizuku-API) | Apache-2.0 |
| `app/src/main/aidl/moe/shizuku/server/` | [RikkaApps/Shizuku-API](https://github.com/RikkaApps/Shizuku-API) | Apache-2.0 |
| `app/src/main/java/androidx/annotation/` | 本地编译期 stub（仅 `@NonNull` / `@Nullable` / `@RestrictTo` 注解声明） | Apache-2.0 |
| `app/framework-aidl/` | Android framework parcelable AIDL 声明 stub | Apache-2.0 |

运行时依赖（**不包含在本仓库中**）：

- Shizuku 13.6.0 / server 13.5 (`moe.shizuku.privileged.api`) — Apache-2.0
- KernelSU 官方管理器 v3.3.2 (`me.weishu.kernelsu`, UAPI 7) — GPL-3.0
- 社区 WLZ-AN00 KernelSU 内存态适配（`kknong/CVE-2026-43499-WLZ-AN00-KernelSU`）— 见其仓库 `LICENSE` / `NOTICE.md`
- `qwe28256/IonStack-HW`（CVE-2026-43499 / GhostLock 初始提权载荷）— 见其仓库许可证

本仓库不包含任何第三方 APK、内核模块 `.ko`、预编译二进制、Android NDK、platform-tools 或签名私钥。
