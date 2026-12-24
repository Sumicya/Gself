# Gself

## 是什么

Android 16+（API 36+）的 LSPosed Hook 模块，需 Root。针对 ColorOS 等 ROM 上的 Google 服务，提供 FCM 推送放行、通知保留、ColorOS 广播/自启动/防火墙处理、通行密钥解限和 Gboard 剪贴板扩容五项功能。

模块无界面、无配置；作用域为 `system`、`com.google.android.gms`、`com.google.android.inputmethod.latin`。实现细节与真机验收见 [docs/probe.md](docs/probe.md)。许可以 GPL-3.0-or-later 发布，完整许可随 APK 附带。

## 从哪下

本仓不发 Release、不打 tag；APK 由 GitHub Actions 构建，产物保留 5 天。任意目录执行下条命令，APK 直接落到 `/storage/emulated/0/Download`；也可[打开 Gself Actions](https://github.com/Sumicya/Gself/actions) 手动下载：

```sh
cd /storage/emulated/0/Download && name=$(gh api repos/Sumicya/Gself/actions/artifacts --jq '.artifacts[0].name') && run=$(gh api repos/Sumicya/Gself/actions/artifacts --jq '.artifacts[0].workflow_run.id') && gh run download "$run" -R Sumicya/Gself -n "$name" && mv "$name"/*.apk . && rmdir "$name"
```

## 怎么装

前提：Android 16+、Root、LSPosed（libxposed API 101+）。在 LSPosed 中启用 Gself，确认三个作用域已勾选，然后重启设备；安装命令与验收步骤见 [docs/probe.md](docs/probe.md)。

## 怎么删

```sh
su -c "pm uninstall sumicya.gself"
```

停用或卸载后重启一次，使 system_server 中的 Hook 完全退出。

规范：https://github.com/Sumicya/selfs/blob/main/GLOBAL.md
