# Gself

## 是什么

LSPosed Hook 模块，面向 Android 16+（API 36+）及已 Root 设备。针对 Google 服务在 ColorOS 等 ROM 上的推送与后台限制，提供五项功能：

| 功能 | 行为 |
| --- | --- |
| FCM 推送 | 识别真实 GMS 进程发出的 FCM 广播，为显式目标补 stopped 标志并尝试解冻 |
| 通知保留 | 忽略通知取消原因 `REASON_PACKAGE_CHANGED`（5） |
| ColorOS | 处理 Oplus 广播代理、自启动、Hans GMS 限制和 Google 防火墙 |
| 通行密钥 | 绕过 Google 密码管理器的特权浏览器来源允许列表 |
| Gboard | 将剪贴板查询上限提高到 10 条，并取消时间下限 |

模块没有桌面界面和用户配置。LSPosed 作用域为 `system`、`com.google.android.gms`、`com.google.android.inputmethod.latin`。缺失或不匹配的 ROM 挂载点独立失败，不影响其他功能。FCM 旁路只接受真实 GMS UID 和显式目标，不把普通应用伪造的 action 当作推送。

通知保留只拦 reason 5，因此应用卸载、更新或禁用时可能暂时留下通知。ColorOS 私有类和方法随固件变化，必须以设备日志与实际行为验证。Hook 安装状态、首次 FCM 放行和限流后的通知保留事件写入 LSPosed 模块日志；高频 FCM 事件仅限流写入 logcat。此前旧实现曾在 Android 17 / API 37 设备上验证 system_server 广播入口与 ColorOS 解冻路径；本次完整重写仍须重新安装复验，不能沿用旧版真机结论。

许可：GPL-3.0-or-later，完整许可随 APK 附带。

## 从哪下

本仓不发 Release、不打 tag。APK 由 GitHub Actions 构建，产物保留 5 天：

[打开 Gself Actions](https://github.com/Sumicya/Gself/actions)

打开最近一次成功运行，在页面底部的 Artifacts 下载 `Gself-<版本>.zip`，解压得到 APK。

## 装

前提：Android 16+、Root、LSPosed（libxposed API 101+）。

将解压后的 APK 放到 `/storage/emulated/0/Download`，在 Root Shell 执行（把文件名替换为实际版本）：

```sh
su -c "pm install -r /storage/emulated/0/Download/Gself-<版本>.apk"
```

在 LSPosed 中启用 Gself，确认三个作用域已勾选，然后重启设备。详细真机验收步骤见 [docs/probe.md](docs/probe.md)。

排查 Hook 安装状态：

```sh
su -c "grep -ihE 'Gself|已安装：|Hook 组失败|FCM 首次放行|keep notification|Gboard|通行密钥' /data/adb/lspd/log/modules_*.log | tail -160"
```

## 删

```sh
su -c "pm uninstall sumicya.gself"
```

停用或卸载后重启一次，使 system_server 中的 Hook 完全退出。

维护规范：[Sumicya/selfs GLOBAL.md](https://github.com/Sumicya/selfs/blob/main/GLOBAL.md)。
