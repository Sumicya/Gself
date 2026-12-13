# Gself

## 是什么

LSPosed 纯 Hook 模块（Android 16+ / API 36，bootloader 已解锁），把 Google 在国产 ROM 上被砍掉的语义补回来，五件事：

| 组 | 补回什么 |
| --- | --- |
| 推送 | 唤醒已停止（frozen / stopped）的应用 |
| 通知 | 「包变化」不再清掉通知（只认 `reason=5`） |
| ColorOS | 放行 Google 的防火墙与限制广播 |
| 通行密钥 | 不限特权浏览器 |
| Gboard | 剪贴板不限条数 |

无界面、无配置、不写文件——装上、勾作用域、重启。只在一台 Android 16 / ColorOS 真机上验证过；别的 ROM 上各挂载点独立 `hook skip`，推送之外的组可能不生效。通行密钥与 Gboard 剪贴板靠 DexKit 按字符串定位，宿主改版后可能定位失败（不影响推送）。许可 GPL-3.0-or-later，见 `LICENSE`（随 APK 附 `assets/LICENSE`）。本仓维护规范以 [Sumicya/selfs 的 GLOBAL.md](https://github.com/Sumicya/selfs/blob/main/GLOBAL.md) 为准。

## 从哪下

本仓不发版、不打 tag，**包只从 GitHub Actions 的 artifact 取**，保留 5 天。产物名 `Gself-<版本>`。
命令见下一节；浏览器路径见下一节末尾。

## 装

前提：Android 16+（API 36），已 root，已装 LSPosed（libxposed API 101+），bootloader 已解锁可侧载。

包只从 Actions 取（本仓不发版、不打 tag），产物名 `Gself-<版本>`，默认落到 `Download` 根：

```bash
cd /storage/emulated/0/Download
gh api repos/Sumicya/Gself/actions/artifacts --jq \
  '[.artifacts[] | select(.expired == false)] | sort_by(.created_at) | last | .id' \
  | xargs -I{} gh api repos/Sumicya/Gself/actions/artifacts/{}/zip > Gself.zip
unzip -o Gself.zip
su -c "pm install -r $(find . -maxdepth 2 -name 'Gself-*.apk' | head -1)"
```

按 artifact id 直取，不用 `gh run download`：后者绑「最新一次运行」，而最新一次可能被取消
（同一分支连推两次会取消前一次），取到空目录。**产物 id 是稳定的，运行序号不是。**

`sort_by(.created_at) | last` 而不是 `artifacts[0]`：接口不保证顺序，且要跳过 `expired: true`
的过期产物（保留 5 天）。

这套写的**没在手机上跑过**。开发沙箱到 `blob.core.windows.net` 的 302 跳转被 SSL 断连
（curl exit 35），所以只验到「artifact id 取得到、`{id}/zip` 返回 302 到签名地址」这一步。

浏览器路径：`https://github.com/Sumicya/Gself/actions` 打开最近一次成功运行，页面底部
「Artifacts」栏点名字下载。**不要用 `/actions/artifacts`——那是 404**（2026-12-06 实测，
2026-12-07 复核仍是 404）。

在 LSPosed 里启用「Gself」，作用域勾 `system`、`com.google.android.gms`、Gboard（`scope.list` 已预选），重启。`system` 进程里的挂载只能靠重启生效，停用或卸载同样要重启一次。

## 删

```bash
su -c "pm uninstall sumicya.gself"
rm -rf /storage/emulated/0/Download/Gself-*
```
