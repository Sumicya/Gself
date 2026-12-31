# 本地检查与真机验收

## 本地检查

在仓库根目录执行。需要 JDK 21、Android SDK 36、Python 3.10+、PyYAML 和 Git。Gradle 从 `ANDROID_HOME` 或本机 `local.properties` 读取 SDK 位置。

```sh
python3 tools/check.py --local
python3 tools/deadcode.py
python3 -m unittest discover -s tools -v
./gradlew test assembleDebug
python3 tools/apkcheck.py --dev
```

本地包为 `app/build/outputs/apk/debug/app-debug.apk`，默认版本 `dev-1`。`--dev` 只接受开发版本；Actions 仍按五段版本、`versionCode` 和工作流环境值核对产物。不要用本地包覆盖手机上签名或版本不同的 CI 包。

完整规范检查用 `python3 tools/check.py`，另查 GitHub Release 和 tag。仓库身份取自 `GITHUB_REPOSITORY` 或 GitHub `origin`；源码压缩包可用 `--local` 检查本地文件。无登录时只能查公开记录；已登录时使用 `gh`，查询失败会报错。`--self-check` 只检查解析器。

## 真机准备

以下命令在手机上的 Root Shell / Termux 执行。读取 LSPosed 日志必须经 root；普通 Termux 用户直接 grep 会得到 Permission denied。

## 1. 安装并确认版本

首次安装可使用 Actions 包。覆盖安装要求签名兼容、`versionCode` 不降低。Actions 使用临时调试证书，跨次构建和本机构建的签名可能不同。遇到 `INSTALL_FAILED_UPDATE_INCOMPATIBLE` 时先停止，保留旧包和数据。若持有原签名密钥，可从同一提交按 Actions 版本重新构建，核对证书和包内文件后再安装。

把解压后的 APK 放到 `/storage/emulated/0/Download`，在 Root Shell 执行（文件名按实际版本替换）：

```sh
su -c "pm install -r /storage/emulated/0/Download/Gself-<版本>.apk"
su -c "dumpsys package sumicya.gself | grep -E 'versionCode=|versionName='"
```

确认版本与目标产物一致。检查 LSPosed 已启用 Gself，作用域包含 `system` 和 `com.google.android.gms`，保存工作并重启手机。重启后先解锁，再按本次启动时间核对新日志，避免把旧进程的记录算入验收结果。

## 2. 一次收集 Hook 安装结果

```sh
su -c "grep -ihE '注入：|Gself|已安装：|已跳过：|Hook 组失败|Hook 执行失败|Hook 命中|广播 Hook|广播判定|FCM 首次放行|keep notification|通行密钥|unfreeze|Hans GMS|Oplus FCM 自绑定放行|Oplus 闸门|Oplus 服务闸门|Oplus 广播代理判定' /data/adb/lspd/log/modules_*.log | tail -160"
```

`注入：<进程名>` 标出宿主进程。若缺少这行，先查 LSPosed 作用域和宿主是否重启。`Hook 命中：类#方法` 记录首次调用，同名重载共享一次记录。`广播判定[entry]` 和 `广播判定[locked]` 共用进程内前 20 次相关调用的日志配额。

按功能核对：

| 功能组 | 应看到的记录 |
| --- | --- |
| system_server 入口 | `Gself system_server：Android … / API …` |
| 包入口 | GMS 加载时出现 `包入口（early）：包名` |
| AMS 广播链 | `已安装：AMS FCM 广播与 ColorOS 限制广播`、`广播 Hook：entry=N，locked=M，去优化 K 个调用方`；收到推送时出现 `广播判定[entry]` 或 `广播判定[locked]` |
| 通知保留 | `已安装：通知保留` |
| Oplus 解冻 | `已安装：OplusProxyWakeLock 解冻`；真实调用后出现 `Oplus unfreeze 调用成功：包名` |
| Oplus 自启动 | `已安装：Oplus 自启动 FCM 闸门`；ROM 有可疑名单类时出现 `Oplus FCM 自绑定放行 Hook：N 个`，收到推送后出现 `Oplus FCM 自绑定放行：uid=…` |
| Oplus 广播代理 | `已安装：Oplus 广播代理` |
| Hans 限制 | `已安装：Hans GMS 观察器限制`；策略查询不可用时出现 `已跳过：Hans GMS 策略查询（原因）` |
| Google 防火墙 | `已安装：Oplus Google 防火墙` |
| GMS 通行密钥 | `已安装：Google 通行密钥解限`、`通行密钥解限 Hook 已安装` |

`Oplus 闸门目标：类#方法(参数类型)` 记录安装时的真实签名。布尔闸门日志中的 `action` 和 `target` 来自实际参与判定的同一个 Intent；`callerUid(args)=-1` 表示未取得有效调用方，`binder` 只用于诊断。各目标的判定日志最多记录 40 次。

`trusted=false`、`allowed=false` 或 `bypass=false` 表示模块把调用交回 ROM。要确认是否被拦截，按时间、包名和 UID 对照 ROM 日志、目标进程和收件结果，不能只看最后一条 `false`。

通行密钥配置由内置 DEX 扫描器定位；日志出现 `候选数为 0` 或 `候选数为 N` 时，该组安装中止，其余 Hook 继续。

`通行密钥 DEX 候选：error=1` 表示主集合、alt、fallback 都为空，最终用错误串定位到唯一方法；`odh#a` 这类混淆名是正常的，唯一断言仍然生效。

`Hook 组失败` 表示该组安装中断，框架会逆序撤销组内已经登记的 Hook。查看「回滚后剩余 N 个句柄」；非零时还有未成功撤销的句柄，在异常堆栈中查 `Suppressed`。`Hook 执行失败` 表示已安装的回调执行时抛出了异常。各组独立安装。

安装日志只证明框架找到目标并安装 Hook，功能行为仍需真机验证。

## 3. 验证 FCM 唤醒

使用真实 FCM 服务端向目标应用发送推送。不要用 `am broadcast` 伪造 FCM：新实现会校验发送者 UID，shell UID 的手工广播应当被拒绝。

```sh
PKG=fork.risin42.nagramx
su -c "am force-stop $PKG"
su -c "dumpsys package $PKG | grep -E 'stopped='"
su -c "pidof $PKG"
```

确认目标处于 stopped 状态且进程已退出后，发送真实 FCM，再执行：

```sh
su -c "pidof $PKG"
su -c "grep -ih 'FCM 首次放行' /data/adb/lspd/log/modules_*.log | tail -5"
su -c "logcat -d -s OplusHansManager Gself | tail -100"
```

判据：
- 目标进程重新出现。
- LSPosed 日志出现 `FCM 首次放行：包名`。
- `Oplus unfreeze 调用成功：包名` 只证明反射调用正常返回，不证明 ROM 最终解冻状态；仍需观察目标进程和实际推送效果。

首次放行日志是进程生命周期内的一条记录；后续 FCM 事件受限流控制。单条记录缺失时，以首次放行与功能结果为准。

## 4. 验证 Google 通行密钥

先确认第 2 节中的 GMS 安装记录，再使用 Google 密码管理器发起一次真实通行密钥流程。测试浏览器应是原允许列表之外的来源；否则成功结果无法区分是否由 Hook 解限。

可用非允许列表浏览器访问 WebAuthn 测试站点（如 `webauthn.io`），创建或使用保存到 Google 密码管理器的通行密钥；Chrome 常在允许列表内，优先 Firefox、Brave 等。出现 `通行密钥解析器首次命中` 说明真实流程已进入 Hook。

安装记录证明定位与挂载成功；只有真实流程成功，才证明当前 GMS 版本的行为通过。

## 5. 验证通知保留

`REASON_PACKAGE_CHANGED`（5）会在应用更新、禁用或卸载相关流程中触发。不要为了测试而卸载关键应用；可以在可恢复的测试应用上执行更新，再查：

```sh
su -c "grep -ih 'keep notification' /data/adb/lspd/log/modules_*.log | tail -30"
```

命中日志证明取消调用被拦截，不等同于用户界面一定保留了通知；还要检查通知栏实际状态。reason=5 也可能在更新或禁用时留下短暂通知，这是当前策略的已知副作用。

## 6. 复验异常项

如果某组安装记录缺失，把以下输出完整贴回：

```sh
su -c "grep -ihE '注入：|Gself|已安装：|已跳过：|Hook 组失败|Hook 执行失败|Hook 命中|广播 Hook|广播判定|FCM 首次放行|keep notification|通行密钥|Oplus FCM 自绑定放行|Oplus 闸门|Oplus 服务闸门|Oplus 广播代理判定' /data/adb/lspd/log/modules_*.log | tail -200"
```

不要先清空 LSPosed 日志或改权限。日志文件由框架管理，直接读取即可。
