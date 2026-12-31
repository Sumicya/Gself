# Gself

## 是什么

Android 16+（API 36+）的 LSPosed Hook 模块，需 Root。针对 ColorOS 等 ROM 上的 Google 服务，提供 FCM 推送放行、通知保留、ColorOS 广播/自启动/防火墙处理、通行密钥解限四项功能。

模块无界面、无配置；作用域为 `system`、`com.google.android.gms`。[本地检查与真机验收](docs/probe.md)列出了构建命令和日志判据。项目采用 GPL-3.0-or-later，完整许可随 APK 附带。

## 从哪下

本仓不发 Release、不打 tag；APK 由 GitHub Actions 构建，产物保留 5 天。登录 `gh` 后，在任意目录执行下条命令，按版本号选择最新的有效包，下载到 `/storage/emulated/0/Download`。也可[打开 Gself Actions](https://github.com/Sumicya/Gself/actions) 手动下载：

```sh
cd /storage/emulated/0/Download && url=$(gh api 'repos/Sumicya/Gself/actions/artifacts?per_page=100' --jq '[.artifacts[] | select(.expired == false and (.name | test("^Gself-[0-9]{2}([.][1-9][0-9]*){4}$")))] | max_by(.name | ltrimstr("Gself-") | split(".") | map(tonumber)) | .archive_download_url // empty') && test -n "$url" && curl -4 -fL --retry 10 --retry-all-errors --retry-delay 2 -H "Authorization: Bearer $(gh auth token)" -o gself.zip "$url" && (unzip -o gself.zip || busybox unzip -o gself.zip || python3 -m zipfile -e gself.zip .) && rm gself.zip
```

## 怎么装

前提：Android 16+、Root、LSPosed（libxposed API 101+）。在 LSPosed 中启用 Gself，确认两个作用域已勾选，然后重启设备；安装命令与验收步骤见 [docs/probe.md](docs/probe.md)。

## 怎么删

```sh
su -c "pm uninstall sumicya.gself"
```

停用或卸载后重启一次，使 system_server 中的 Hook 完全退出。

规范：https://github.com/Sumicya/selfs/blob/main/GLOBAL.md
