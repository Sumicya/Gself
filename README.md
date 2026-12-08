# Gself

## 是什么

LSPosed 纯 Hook 模块（Android 16+ / API 36），把 Google 在国产 ROM 上被砍掉的语义补回来，五件事：

| 组 | 补回什么 |
| --- | --- |
| 推送 | 唤醒已停止（frozen / stopped）的应用 |
| 通知 | 「包变化」不再清掉通知（只认 `reason=5`） |
| ColorOS | 放行 Google 的防火墙与限制广播 |
| 通行密钥 | 不限特权浏览器 |
| Gboard | 剪贴板不限条数 |

无界面、无配置、不写文件——装上、勾作用域、重启。

## 从哪下

本仓不发版、不打 tag，**包只从 GitHub Actions 的 artifact 取**，保留 5 天。产物名 `Gself-<版本>`。
命令见下一节；浏览器路径见下一节末尾。

## 装

前提：Android 16+（API 36），已 root，已装 LSPosed（libxposed API 101+）。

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

## 项目限制

- 不支持锁 bootloader 的 User Product 设备：按「可侧载」前提出包，GPL-3 §6 的安装信息义务不由本仓承担。
- 只在一台 Android 16 / ColorOS 真机上验证过；别的 ROM 上各挂载点独立 `hook skip`，推送之外的组可能不生效。
- 通行密钥解限与 Gboard 剪贴板靠 DexKit 运行期按字符串定位混淆方法，宿主改版后可能定位失败（各打一条 `hook skip`，不影响推送）。
- 名字只有一套：仓名、artifact 名、`applicationId`、`namespace`、入口类 `sumicya.gself.XposedMain`；入口类名同时写在 `META-INF/xposed/java_init.list`、`proguard-rules.pro` 与 CI 的 dex 断言里，改名必须同一提交。

## 许可证

GNU General Public License v3.0 or later：`LICENSE` 为 GPL-3.0 全文，APK 内 `assets/LICENSE` 随包附同一份。选它是因为合并了 GPL-3.0 的 `yangFenTuoZi/GooglePasswordManagerUnlock`（通行密钥解限）与 `chenyue404/GboardHook`（Gboard 剪贴板），推送线源自 `fcmfix`；改上游处与日期见 `CHANGELOG.md`。

规范：[Sumicya/selfs](https://github.com/Sumicya/selfs) 的 `GLOBAL.md`。生效提交按 §2 取：有 open 规范 PR 取 head，无则 `main`（2026-12-08 取样为 `c84adc066e`，文件 blob `d7ac4910b7`，10,322 B）。
