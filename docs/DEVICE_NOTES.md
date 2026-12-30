# WLZ-AN00 设备探测与适配记录

本文件记录本项目在真实设备上完成的可审计探测结果，用于解释设计决策。所有数据来自 `adb shell` 只读查询、开源源码审计与真机实测。

## 1. 设备基线

| 项 | 值 |
| --- | --- |
| 型号 | `HUAWEI WLZ-AN00`（华为 nova 6 5G） |
| 芯片 | `kirin990` |
| 系统 | HarmonyOS `4.2.0.121C00`（`104.2.0.121C00`，Android SDK 31 底层） |
| 内核 | `Linux 5.10.43`，2025-11-25 编译 |
| 安全补丁字段 | `2021-10-05` |
| 启动状态 | `ro.boot.flash.locked=1`，`verifiedbootstate=green` |
| 用户态 | `ro.secure=1`，`ro.debuggable=0`，`ro.build.type=user` |
| 初始权限 | `uid=2000(shell)` |

## 2. 内核配置与缓解项

从 `/proc/config.gz` 拉取并核对：

```
CONFIG_FUTEX_PI=y
CONFIG_RT_MUTEXES=y
CONFIG_USER_NS=y
CONFIG_KALLSYMS_ALL=y
CONFIG_OVERLAY_FS=y
CONFIG_RANDOMIZE_BASE=y
CONFIG_SLAB_FREELIST_RANDOM=y
CONFIG_SLAB_FREELIST_HARDENED=y
CONFIG_HARDENED_USERCOPY=y
CONFIG_KPROBES=n
CONFIG_MODULE_SIG_FORCE=y        # 华为签名密钥 huawei_signing_key.pem
```

其他：`perf_event_paranoid=-1`，`/dev/ashmem` 与 `/sys/kernel/tracing` 可访问，SELinux `Enforcing`，`kptr_restrict` 受限，`dmesg` 被禁。

## 3. CVE-2026-43499 / GhostLock

- 类型：futex PI / `remove_waiter()` UAF 提权；上游修复晚于该机内核编译时间。
- 只读诊断：`LD_PRELOAD=/data/local/tmp/cve.so SLIDE_ONLY=1 EXP_LOG=1 /system/bin/true`
  - 走 tracefs 侧信道，零内核写入；实测 `base=ffffffe9ade80000`，2 个站点 67 票一致，约 280 ms。
- 完整利用：`LD_PRELOAD=/data/local/tmp/cve.so EXP_LOG=1 EXPLOIT_ATTEMPTS=1 /system/bin/true`
  - 约 49.4 s，`done=1 root=1`；生成 `/dev/.hagisk_dev/hu`，`/dev/.hagisk_dev/hu -c id` 返回 `uid=0(root)`。
- 源码编译：使用 Android NDK r27c 本地编译 `qwe28256/IonStack-HW` 的 `WLZ-AN00` 目标（注意主模块需包含 `src/vmemmap.c`）。

## 4. 为什么不能用 SukiSU 管理器

解析 SukiSU APK v2 签名证书与社区 `kernelsu.ko` 绑定常量，三层硬冲突：

| 层 | SukiSU (`com.sukisu.ultra` v4.3.0-r2) | 社区 WLZ-AN00 适配 |
| --- | --- | --- |
| 包名 | `com.sukisu.ultra` | `me.weishu.kernelsu` |
| 证书 size / SHA256 | `0x35c (860)` / `947ae944f3de4ed4c21a7e4f7953ecf351bfa2b36239da37a34111ad29993eef` | `0x33b` / `c371061b19d8c7d7d6133c6a9bafe198fa944e50c1b31c9d8daa8d7f1fc2d2d6` |
| 版本 / UAPI | SukiSU-Ultra 内核侧 | KernelSU v3.3.2，`versionCode=32767`，`uapi_version=7` |

结论：现成适配只能配官方 KernelSU v3.3.2；若要 SukiSU 必须完整移植其内核侧到 5.10.43，不现实。

## 5. 社区 KernelSU 内存态适配要点

`kknong/CVE-2026-43499-WLZ-AN00-KernelSU v1.0.1`（同源早期基线 `djakh564`）：

- 免解锁 BL、不刷分区，内存态 late-load `kernelsu.ko`，软重启保留、完全断电重启失效。
- `CONFIG_KPROBES=n` + HKIP：改用 `sys_enter` tracepoint（优先级 `INT_MIN`）+ `task_work` 注入 manager fd 与 su 路径重定向。
- `CONFIG_MODULE_SIG_FORCE=y`：提权后临时清 `sig_enforce` → 加载 → 恢复；模块自隐藏 `kobject_del`。
- CFI / LTO / MODVERSIONS：按目标固件编译，130 个 UND 符号、131 条 `__versions` CRC、`__cfi_check` + `.cfi_jt` 66 项。
- HKIP cred 位图：补调 `hkip_update_xid_root`。
- `CONFIG_HARDENED_USERCOPY=y`：常驻 RW 通道 `@wlz_rw_v1`，root-only `SO_PEERCRED`。
- SELinux：4 域精准 permissive 位图，自管 `0x278` 字节 `selinux_policy` 副本，RCU 发布，AVC 恢复。
- 华为 STP root 检测：清零 `checkroot_ref` 16 字节并回读校验。
- `/dev/ashmem` 假 fops 风险改用 `/dev/uhid`；zygote64 fd 继承用 `/dev/.dd_done` 指向 `/dev/null` 并 CLOEXEC。

## 6. 真机验证结果

- `sh /sdcard/KernelSU/setup.sh`：`attempt=1/3` 成功，耗时 `15.3s`，`slide=0x0000002071080000`，`checkroot_ref cleared`，`load_ko` 成功，`rc=0`。
- `sh /sdcard/KernelSU/verify.sh`：`VERIFY_OK`。
- `/data/adb/su -c id`：`uid=0(root)`，context `u:r:system_server:s0`。
- 模块生态：Magic Mount-rs、ZygiskNext 1.5.3、LSPosed 2.2.3 (7982)。
- APK 实机：Shizuku 已授权，执行 UID `2000(shell)`；点「仅验证」输出 `VERIFY_OK`，总进度 100%，逐行日志实时回传。
