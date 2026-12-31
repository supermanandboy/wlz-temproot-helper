# WLZ TempRoot Helper

面向 **华为 nova 6 5G（WLZ-AN00，HarmonyOS 4.2.0.121 / Linux 5.10.43，Kirin 990）** 的手机端临时 Root 助手 APK。

在没有无线调试的机器上，通过 **Shizuku UserService + AIDL** 拿到 `uid=2000(shell)` 执行进程，由 App 直接触发社区 KernelSU 内存态适配脚本，并把每一条 shell 输出实时回传到界面，配合 8 阶段进度条与卡点计时，明确显示「正在执行什么 / 卡在哪一步」。

> **免责声明**：本项目仅用于自有设备的内核安全研究与可审计复现。不使用任何隐蔽逻辑，不申请网络权限，不修改/boot、不解锁 Bootloader、不刷写分区，所有提权效果均为内存态、重启即失效。

---

## 下载

安装包发布在 GitHub Releases：[v1.1.1 · WLZ-TempRoot-Helper.apk](https://github.com/supermanandboy/wlz-temproot-helper/releases/download/v1.1.1/WLZ-TempRoot-Helper.apk)（全部版本见 [Releases](https://github.com/supermanandboy/wlz-temproot-helper/releases)）。仓库内只保留源码，不含 APK / keystore。

---

## 更新记录

### v1.1.1（2026-12-31）— 标题自适应

- 顶栏标题 `WLZ-AN00 临时 Root 助手` 增加 `maxLines=1` 与 `autoSizeTextType=uniform`（14sp–21sp），修复 360dp 屏宽下标题被时钟挤成两行的问题；真机（WLZ-AN00）验证单行显示。
- versionName **1.1.1** / versionCode **3**。

### v1.1（2026-12-31）— 界面重制

- **XML 布局 + 新主题**：由代码拼控件改为 `res/layout/activity_main.xml`，深蓝渐变背景、圆角卡片（状态 / 进度 / 阶段 / 日志）、卡片描边与统一配色（`colors.xml`）。
- **状态卡**：Shizuku、KernelSU 各带状态圆点（绿=就绪 / 黄=待授权 / 灰=未连接）；「授权 / 重连 Shizuku」改为胶囊功能键。
- **进度卡**：当前阶段标题 + 右上角大号百分比 + 圆角渐变进度条 + 等待提示（超时变黄）。
- **阶段列表**：8 个阶段逐行显示，○ 待执行 → ◉ 进行中 → ✓ 完成 → ✗ 失败。
- **按钮区**：主按钮「开始提权」蓝紫渐变；「仅验证」「停止」「复制日志」三个次级按钮（停止为红调，未运行时禁用；「仅验证」运行期间同步禁用开始/验证）。
- **顶部时钟**：右上角实时时钟（等宽字体，每秒刷新）。
- **日志卡**：独立深色日志卡片，等宽字体、可选中、自动滚到底部。
- **应用图标**：新增矢量图标 `ic_wlz`（盾牌 + 闪电）。
- 版本号：versionName **1.1** / versionCode **2**。

### v1.0 — 首个版本

- Shizuku UserService + AIDL 执行 `/sdcard/KernelSU/setup.sh`，8 阶段进度条、等待计时、实时日志、复制日志。

---

## 原理

```
用户点击「开始提权」
        │
        ▼
MainActivity (com.wlz.temproot)
        │  Shizuku 授权 + bindUserService(RootShellService)
        ▼
RootShellService extends IRootRunner.Stub   ← 运行在 Shizuku shell UID 进程 (uid=2000)
        │  ProcessBuilder("sh", "-c", "/sdcard/KernelSU/setup.sh")
        │  逐行读取 stdout/stderr
        ▼
ILogCallback.onLine(String) → AIDL 跨进程回传 → UI 实时日志 + 8 阶段进度条
```

- **UserService 约束**：Shizuku 13.5 的 UserService 类必须**直接继承 `Binder` / AIDL Stub**，不能继承 `android.app.Service`。
- **API 同源**：Maven 上的 `api-13.1.5.aar` 与设备端 Shizuku server 13.5 的事务码不兼容，因此本仓库直接编译 `RikkaApps/Shizuku-API` master 同源源码（`api` / `provider` / `shared` + server AIDL）。
- **Provider 握手**：`ShizukuProvider` 必须 `android:exported="true"`，不设 `android:permission`，且 `moe.shizuku.client.V3_SUPPORT=true` 写在 `<provider>` 内。
- **状态判定**：KernelSU 内核模块 `kernelsu.ko` 会自隐藏（`kobject_del`），`/proc/modules` 看不到；状态检查统一使用 `/data/adb/su -c id`。

---

## 前置条件

1. 设备为 **WLZ-AN00 / HarmonyOS 4.2.0.121 / Linux 5.10.43**，且已开启 USB 调试。
2. 已安装并授权 **Shizuku 13.6.0**（`moe.shizuku.privileged.api`）。HKIP 机型须用原生 server starter 启动：
   ```bash
   adb shell "$(pm path moe.shizuku.privileged.api | sed 's|base.apk$|lib/arm64/libshizuku.so|')"
   ```
   daemon 化后 PPID=1，拔线仍存活至手机重启；重启后需重新插一次 USB 启动。
3. 设备 `/sdcard/KernelSU/` 下已放置社区一键包（含 `setup.sh`、`verify.sh`、`bin/`、`managers/`、`module/`），并安装官方 **KernelSU manager v3.3.2**（UAPI 7）。
   - 上游：`kknong/CVE-2026-43499-WLZ-AN00-KernelSU`
   - 一键包：`KernelSU-WLZ-AN00-oneclick-20261223.zip`（SHA256 `956379101c8ec163c290c22ffa06befdba885229380301ff9a2e6b31b4d8ef2c`）
4. 首次运行华为「不良应用 / 不兼容」提示时，需手动点击「继续使用」。

---

## 构建

仅需 Windows + PowerShell 5.1，无需 Gradle / Android Studio。

### 工具链布局

默认读取 `.\toolchain`，可通过环境变量覆盖：

```
toolchain/
├── jdk/jdk-17.0.21.1+2/                       # Microsoft JDK 17
├── buildtools/android-15/                     # aapt2, aapt, aidl, d8, zipalign, apksigner
└── platform/android-35/android.jar            # Android platform 35 r02
```

```powershell
$env:WLZ_TOOLCHAIN = 'D:\android\toolchain'   # 可选
powershell -ExecutionPolicy Bypass -File .\build.ps1
```

产物：`WLZ-TempRoot-Helper.apk`（包名 `com.wlz.temproot`，minSdk 26 / targetSdk 33，v2/v3 签名）。

### 签名

- 未设置 `WLZ_KEYSTORE` 时，脚本会在 `build/debug.jks` 自动生成仅用于本地调试的 keystore（已 `.gitignore`）。
- 正式分发请提供自己的 keystore：

```powershell
$env:WLZ_KEYSTORE = 'C:\path\to\release.jks'
$env:WLZ_KEYSTORE_PASS = 'your-passphrase'
$env:WLZ_KEY_ALIAS = 'wlz'
powershell -ExecutionPolicy Bypass -File .\build.ps1
```

> 注意：更换签名证书后与旧版 APK 不共签名，需先卸载旧版再安装。

---

## 目录结构

```
├── app/
│   ├── framework-aidl/                  # framework parcelable AIDL stub
│   └── src/main/
│       ├── AndroidManifest.xml          # ShizukuProvider + MainActivity
│       ├── aidl/com/wlz/temproot/       # IRootRunner.aidl, ILogCallback.aidl
│       ├── aidl/moe/shizuku/server/     # Shizuku 13.5 server AIDL（同源）
│       ├── java/com/wlz/temproot/       # 自研：MainActivity, RootShellService
│       ├── java/rikka/shizuku/          # Shizuku API 同源源码
│       ├── java/androidx/annotation/    # 编译期注解 stub
│       └── res/                         # layout/activity_main.xml、drawable（渐变/卡片/按钮/进度条/状态点/图标）、color、values
├── docs/DEVICE_NOTES.md                 # 设备探测、CVE 判定与适配记录
├── build.ps1                            # 9 步可复现构建脚本
├── LICENSE                              # Apache-2.0
└── NOTICE.md                            # 第三方来源与许可证
```

---

## 界面功能

| 按钮 | 作用 |
| --- | --- |
| 授权 / 重连 Shizuku | 请求 Shizuku 权限并绑定 UserService |
| 开始提权 | 执行 `/sdcard/KernelSU/setup.sh`，8 阶段进度条 + 逐行日志 |
| 仅验证 | 执行 `/sdcard/KernelSU/verify.sh`，输出 `VERIFY_OK` |
| 停止 | 终止当前执行进程（仅运行中可用） |
| 复制日志 | 复制完整实时日志便于排障 |

8 个阶段覆盖：环境检查 → KASLR slide 探测 → 漏洞触发 → root 通道建立 → STP 检测清除 → `kernelsu.ko` 加载 → 用户态与管理器就绪 → `VERIFY_OK` 校验。停滞时界面显示等待计时，便于定位卡点。

---

## 已知限制

- Bootloader 仍为 `locked`，`verifiedbootstate=green`；**不提供永久 root**。
- 手机完全断电重启后内核模块失效，需重新跑一次提权流程。
- 系统无无线调试，开机后不能纯 App 自启 shell；首次需插一次 USB 启动 Shizuku daemon。
- 无法使用 SukiSU 管理器：社区 `kernelsu.ko` 与官方 KernelSU v3.3.2 在包名、证书 size/hash、UAPI 三层强绑定（详见 `docs/DEVICE_NOTES.md`）。
- 华为 STP root 检测与「不良应用」风险提示存在；社区包已处理 `checkroot_ref`，但部分应用首次仍需手动确认。

---

## 致谢

- [RikkaApps/Shizuku-API](https://github.com/RikkaApps/Shizuku-API)
- [qwe28256/IonStack-HW](https://github.com/qwe28256/IonStack-HW)
- [kknong/CVE-2026-43499-WLZ-AN00-KernelSU](https://github.com/kknong/CVE-2026-43499-WLZ-AN00-KernelSU)
- [topjohnwu/KernelSU](https://github.com/topjohnwu/KernelSU)

许可证：Apache-2.0（自研部分）；第三方代码见 `NOTICE.md`。
