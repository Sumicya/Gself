## 验收：Actions 274 与 OPPO PLC110 重启实测（2026-12-31）

- **构建**：`main` 的代码提交 `05f70331641b2d605851c75fd7d73fc1c0489247` 已推送。[Actions #274](https://github.com/Sumicya/Gself/actions/runs/52902231686) 的构建和清理均通过。`gh run view 52902231686 -R Sumicya/Gself --log` 记录 Kotlin 2,845 → 3,047 行、JUnit 84 → 92 项（基线为推送前的远端提交），Python 20 项通过，规范和残留检查均为 0 处。
- **产物**：`Gself-26.12.31.1.274`，`versionCode=274`，产物 ID `18303629400`，ZIP 52,475 B。`gh run download 52902231686 -R Sumicya/Gself -n Gself-26.12.31.1.274` 下载后用 `python3 tools/apkcheck.py Gself-26.12.31.1.274.apk` 复核：APK 90,228 B、DEX 68,220 B、原生 0 B、13 个条目。CI APK 的 SHA-256 为 `861793e570a78b1dca4138646f9ea48c978e88b8a3165e9e1c4fbdb276570b3b`。
- **安装**：`apksigner verify --print-certs` 显示 CI 与已装包证书不同。保留旧 APK，用原本机签名和 `-PversionName=26.12.31.1.274 -PversionCode=274` 重新构建，逐项比对 13 个 ZIP 条目的文件名和解压字节，全部一致。`adb install -r` 覆盖成功，重启后 `sys.boot_completed=1`，已装 `base.apk` 的 SHA-256 与本机包一致：`0872f25ef1e00c5876108309b5e84fce6cc8716548a3f03ff6502b510de51e51`。README 和 `docs/probe.md` 补充覆盖安装的签名要求。
- **设备观测**：Android 17 / API 37，按 `docs/probe.md` 第 2 节核对本次启动的 LSPosed 日志（12:40:36–12:42:03，+08:00）。系统 8 组中安装 7 组，Hans GMS 策略查询因缺少 `isGoogleRestricInfoOn(int)` 跳过；广播 `entry=3`、`locked=3`，去优化 5 个调用方。GMS 通行密钥 Hook 已安装。窗口内有 15 条首次命中、1 次清除 ColorOS Google 限制广播，未见组安装或回调执行异常。尚未实测真实 FCM 唤醒收件、通行密钥交互、通知栏保留和防火墙效果。

## 复验：恢复 GitHub 和 ADB 访问，修正下载顺序（2026-12-31）

- **触发与变更**：12:32 +08:00 查询 `gh api repos/Sumicya/Gself/actions/artifacts`，首项是 272，五段版本最高的是 273。README 的下载命令改为过滤过期和非 Gself 产物后逐段按数字比较，下载 HTTP 出错时停止解压。构建号源规则不变。
- **复验**：`gh` 已登录并能访问仓库，`python3 tools/check.py` 经认证查询通过。OPPO PLC110（Android 17 / API 37）ADB 已连接；读取已装 APK，SHA-256 与重构前本地包 `26.12.31.1.1` 相同。该包启动日志中 system_server 八组安装七组，Hans GMS 策略查询因 ROM 缺方法跳过，未见组失败。这些读数属于旧包，新版仍须独立复验。

## 重构：按组撤销 Hook，统一 Gself 的本地与 CI 检查（2026-12-31）

- **需求与依据**：重构 Gself 并改进项目规范。`HookRuntime.kt` 原先只回滚显式批次，组内直接注册的句柄可能残留；`Broadcast.kt` 为四个入口名与调用方反复读取宿主方法表。`tools/check.py` 在改名目录误报并发组，`tools/deadcode.py` 将 Kotlin 导入本身计作引用，工作流统计漏掉其他包下的测试夹具。验收采用嵌套失败反例、反射枚举次数、真实 APK 和独立目录中的工作流统计。
- **运行时**：每组统一登记句柄，失败时按逆序撤销；保留未撤销句柄和异常，区分组安装失败与回调执行失败。每个广播宿主只读一次方法表，保持入口顺序与重载筛选。Oplus 布尔闸门探针记录实际参与判定的 Intent；`docs/probe.md` 更新限流与判读规则。未扩大作用域或调整放行条件。
- **项目检查（§5、§6、§7、§8、附录 B/C）**：按 GitHub 上下文或 origin 识别仓名，新增离线 `--local`，公开查询失败会报错；核对唯一工作流、外部 Action 完整提交、清理命令、检查步骤和 README 行数。分开统计 Python 主码与测试，按文件查导入，拒绝越界盲区路径。CI 用两版 Kotlin 路径并集统计行数，自动发现 Python 测试。`tools/apkcheck.py --dev` 专查开发包，默认仍严格检查五段版本；Xposed 配置逐行核对，拒绝多余作用域和重复条目。
- **基线**：`main` 为 `328d9d44c006d51c7b22a11d497338f5b225bc3d`；工作区另有上一条记录的未提交改动，保留并用其作本次对照。`app/src` 本地 Git 树由 `22e75430acb4bd7cf9838742dd63403d02cf08c8` 变为 `a8b92a1ff01f207ec06f921ca576ff42a774cb11`。2026-12-31 12:24 +08:00，分别执行 `find app/src/main/kotlin -name '*.kt' -print0 | xargs -0 wc -l` 与 `find app/src/test/kotlin -name '*.kt' -print0 | xargs -0 wc -l`，主码 1,840 → 1,824 行，测试 1,139 → 1,223 行。以远端 main 为基线试跑工作流统计：两组合计 2,845 → 3,047 行，包含 23 行框架夹具。
- **本地验收**：JDK 21、SDK 36，`./gradlew --offline --no-daemon --max-workers=2 --no-build-cache --rerun-tasks test assembleDebug` 通过，JUnit 88 → 92 个，0 失败、0 跳过。`HotPathTest` 的四项判据合计分配 64 → 64 B；只覆盖 JVM 判据。`python3 -m unittest discover -s tools -v` 通过 20 个测试；`python3 tools/deadcode.py`、`python3 tools/check.py --local`、`python3 tools/check.py` 均为 0 处，远端只查了公开 Release 与 tag。
- **产物**：同为 `dev-1`，`python3 tools/apkcheck.py --dev` 和 `apksigner verify --verbose app/build/outputs/apk/debug/app-debug.apk` 通过。`wc -c app/build/outputs/apk/debug/app-debug.apk` 为 91,144 → 90,220 / 150,000 B；`unzip -p app/build/outputs/apk/debug/app-debug.apk classes.dex | wc -c` 为 69,144 → 68,220 / 100,000 B。未提交或推送，未生成 Actions 版本。当前账户 `gh` 未登录，OPPO PLC110 在 ADB 显示 `no permissions`，未安装、未验证真机行为。

## 重构：统一框架回调参数提取（2026-12-31）

- **触发需求**：用户要求重构 Gself。
- **变更内容**：新增 `HookArguments.kt`，集中管理 `ProcessRecord`、`BroadcastRecord`、`ServiceRecord` 的类名与字段读取；用 inline 单遍扫描同时提取服务闸门所需的首个 Intent、FCM 闸门所需的末个 Intent、调用方 UID 与服务目标 UID，保留原有 UID 优先级、Intent 回退顺序和首个 ServiceRecord 规则。广播 UID 判据复用同一字段读取层；Oplus 自绑定闸门与布尔闸门共用参数扫描，删除重复的回调参数遍历和散落的 `ServiceRecord` 常量。
- **测试**：新增 `HookArgumentsTest` 与框架对象测试夹具，覆盖 ProcessRecord 优先、BroadcastRecord callerApp／callingUid 回退、直接 Intent 与记录字段的选择、ServiceRecord 目标 UID 提取。
- **验收**：`./gradlew --no-daemon test` 通过（88 个单测、0 失败）；`assembleDebug` 通过；`apkcheck.py` 通过（APK 91,148／150,000 B、DEX 69,144／100,000 B、原生 0）；`deadcode.py` 0 处、`check.py --self-check` 通过、`test_version_source.py` 11 OK、`python3 -m py_compile tools/*.py` 通过。
- **环境说明**：当前工作区由源码压缩包展开，目录名为「默认项目」且没有 Git remote；完整 `check.py` 因此无法读取仓名与 origin，CI 中的实际仓库环境仍需执行该项。真机上的 ColorOS 私有签名、FCM 投递与通行密钥流程仍需按 `docs/probe.md` 验收。

## 诊断：给 Oplus 闸门加真机探针，打印真实签名与调用判定（2026-12-29）

- **触发需求**：用户指出「还在猜」，要求上探针，用真机读数定位拦截点，不再靠推断。
- **事实**：此前只有广播层 `广播判定`；Oplus 自启动/服务/代理闸门在 `trusted=false` 时静默放行，真机日志看不出是哪道门拦的、callerUid 取到多少、trusted 为何为 false。
- **变更内容**：`OplusHooks.hookFcmBoolean` 改为逐目标安装：安装期打 `Oplus 闸门目标：类#方法(参数类型)`（暴露真实签名，`callerUid` 是 `ProcessRecord` 还是某个 `int` 参数一看便知），每次 FCM 相关调用打 `Oplus 闸门[类#方法]：action=…，target=…，callerUid(args)=…，binder=…，trusted=…，处置=…`（`FirstN(40)` 限流）；`installFcmSelfBindGate` 打 `Oplus 服务闸门目标/…：callerUid/targetUid/window/allowed`；`shouldProxy` 打 `Oplus 广播代理判定：…bypass`。`docs/probe.md` 采集命令与判读补上这些行。
- **验收**：本地 `./gradlew -PversionName=26.12.29.2.1 -PversionCode=1 test` 通过（84 单测、0 失败）；`assembleDebug` 通过；`apkcheck.py` 通过；`check.py` 0 处、`deadcode.py` 0 处、`test_version_source.py` 11 OK、`git diff --check` 通过。行数：主码 1,746→1,789（+43），测试不变 1,056，`@Test` 84。
- **分支与产物**：`main`，基线 `05971ef`；提交 `546c189` 已推送；Actions run `52531933430` 全绿，产物 `Gself-26.12.29.2.273`（zip `52,598 B`）。下载后 `apkcheck.py` 复核：APK `90,692/150,000 B`、dex `68,684/100,000 B`、原生 0、条目 13、versionName `26.12.29.2.273`、versionCode `273`。
- **待真机复核**：装新包发真实 FCM，`su -c "grep -ihE 'Oplus 闸门|Oplus 服务闸门|Oplus 广播代理判定|Oplus FCM 自绑定放行|广播判定' /data/adb/lspd/log/modules_*.log | tail -60"`。最后一条 `trusted=false`／`allowed=false` 的闸门即拦截点；据此再改判据，不再猜。

## 修复：补 FCM 投递窗口与目标应用自绑定放行（2026-12-29）

- **触发需求**：用户要求「修到能用、不重构」，指出此前反复重构/写文档却没修好；并判定未修到能用。
- **四问**：顶尖实践还会补什么：上游对「广播放行后目标应用自绑定 FirebaseMessagingService」这条被 ColorOS 服务闸门拦掉的路径有专门机制，本仓完全没有；原始材料：`ByteJuno/fcmfix-coloros` 的 `OplusProxyFix.beginFcmDeliveryWindow`、`OplusStartupFix.shouldPreventServiceByMaliciousCheck`、`XposedModule.trustedDelivery` 与 `app/src/main/kotlin/sumicya/gself/OplusHooks.kt`；方法：加一个按 uid 计时的投递窗口，只放行窗口内「目标应用自绑定自己」，GMS 可信投递同时开窗；外部指标：本地 Gradle 单测、`apkcheck.py`、`check.py`、`deadcode.py`、`test_version_source.py`。
- **事实**：本仓 `installOplusStartupGate` 的 `isAllowStartFromBindService`／`isAllowStartFromStartService` 与上游的 `shouldPreventServiceByMaliciousCheck` 信任判据都要求 callerUid 属于 GMS；而目标应用收到 FCM 后自己 bind `FirebaseMessagingService` 的 caller 是目标应用本身（≠GMS），因此被判不可信、被闸门拦下。这能解释 269/270 真机日志「`FCM wake` 有、目标应用却没有通知」。本仓此前没有任何投递窗口。
- **变更内容**：新增 `app/src/main/kotlin/sumicya/gself/FcmWindow.kt`：`DeliveryWindow`（uid→过期时刻，`FCM_DELIVERY_WINDOW_MS=30_000`）、`fcmDeliveryWindow`、`openFcmDeliveryWindow(packageName)`、纯判据 `shouldAllowFcmService`（可信 GMS 投递，或窗口内目标应用自绑定）。`Broadcast.grantFcmDelivery` 放行后 `openFcmDeliveryWindow(packageName)`。`OplusHooks.installOplusStartupGate` 末尾加 `installFcmSelfBindGate()`：可选挂 `MaliciousRestrictPolicy#shouldPreventServiceByMaliciousCheck`，用 `callerUidOf` 取 ProcessRecord.uid、`ServiceRecord.appInfo` 取 targetUid，窗口内自绑定返回 `false`（不拦），GMS 可信投递同时开窗并记 `Oplus FCM 自绑定放行`；类/方法不存在时静默跳过，不影响该组其余 Hook。`BroadcastPolicy` 新增 `intentArgument`（从参数或 `ServiceRecord`/`BroadcastRecord.intent` 字段取 Intent）。
- **验收**：本地 JDK 21 + Android SDK 36：`./gradlew --no-daemon -PversionName=26.12.29.1.1 -PversionCode=1 test` 通过（84 单测、0 失败、0 跳过，新增 `FcmWindowTest` 7 例）；`assembleDebug` 通过；`apkcheck.py` 通过（APK 88,680／150,000 字节、dex 66,676／100,000、原生 0、条目 13、versionName `26.12.29.1.1`）；`check.py` 0 处、`deadcode.py` 0 处、`test_version_source.py` 11 OK、`git diff --check` 通过。行数：主码 1,650→1,746（+96），测试 989→1,056（+67），`@Test` 77→84（+7）。采样 2026-12-29 21:15 +08:00。
- **分支与产物**：`main`，基线 `e3a654e`；提交 `69ae130` 已推送 `origin/main`；Actions run `52530982090` 全绿，产物 `Gself-26.12.29.1.272`（zip `51,633 B`）。下载后 `apkcheck.py` 复核：APK `88,684/150,000 B`、dex `66,676/100,000 B`、原生 0、条目 13、versionName `26.12.29.1.272`、versionCode `272`。**本修复为按上游机制推断，未真机验证**。
- **待真机复核**：装新包发真实 FCM，`su -c "grep -ihE 'Oplus FCM 自绑定放行|广播判定|FCM 首次放行' /data/adb/lspd/log/modules_*.log | tail -30"`。出现 `Oplus FCM 自绑定放行：uid=…` 且目标应用弹出通知＝生效；若日志无 `Oplus FCM 自绑定放行 Hook`（类不存在）则此路不适用，下一步需按 `isAllowStartFromBindService` 的参数位补 callerUid 归属后重试。

## 复核：271 启动日志显示安装链完整，三项缺的是功能证据（2026-12-29）

- **触发需求**：用户提供 2026-12-29 16:41–20:00 的完整 LSPosed 日志。
- **事实**：
  - system_server 注入成功；广播 Hook `entry=3，locked=3，去优化 5 个调用方`；AMS FCM 广播、通知保留、OplusProxyWakeLock、Oplus 自启动、Oplus 广播代理、Hans GMS 观察器、Oplus Google 防火墙七组均 `已安装`；只有 `Hans GMS 策略查询` 因 `当前 ROM 无 isGoogleRestricInfoOn(int)` 被跳过。
  - 命中记录覆盖 `broadcastIntentWithFeature`、`broadcastIntentLocked`、`broadcastIntentLockedTraced`、`cancelAllNotificationsInt`、`OplusProxyWakeLock`、自启动、Hans、防火墙、`OplusProxyBroadcast#shouldProxy`；GMS 侧 `odh#a` 解析器、1 个 origin 构造器、Hook 安装成功。
  - 16:42:13 出现 `广播判定[entry]：oplus.intent.action.google_restrict_change -> 清除 Google 限制（target=null，uid=1000）`，随后 `ColorOS Google 限制广播已清除`；同秒后续同 action 判定为忽略。通知保留多次命中。
  - 整段日志没有一条 FCM action 的 `广播判定`，没有 `FCM 首次放行`，也没有 `FCM wake`；GMS 多次冷启动，但通行密钥只有安装与构造器，没有 `通行密钥解析器首次命中`。
- **结论**：271 的安装链不是「全部失效」的原因；这份日志不能证明 FCM 失败或通行密钥失败，只能证明它们没有被本次捕获到功能事件。ColorOS 清除分支确实走过一次；若用户仍看到解锁后受限，当前唯一明确的安装缺口是 Hans 策略查询被跳过。下一步要分别触发真实 FCM、WebAuthn 和解锁限制变化，再按缺失的判定行定位。
- **复验命令**：`su -c "grep -ihE '广播判定|FCM 首次放行|FCM wake|通行密钥解析器首次命中|ColorOS Google|已安装：|已跳过：' /data/adb/lspd/log/modules_*.log | tail -300"`。预期 FCM 出现 `广播判定…c2dm` 或 `FCM 首次放行`，通行密钥出现 `通行密钥解析器首次命中`，ColorOS 出现 `广播判定…清除`；只有安装行时不能判定功能。
- **分支**：`main`，基线 `0ae63aa`；仅文档变更。

## 纠正：271 除通知外三功能真机失效，撤回恢复结论（2026-12-26）

- **触发需求**：用户安装 271 后报告「除通知保持外其他全部失效」，并要求两篇检讨。
- **事实**：用户真机复验结果是通知保留可用，FCM 推送放行、ColorOS 广播／自启动／防火墙、通行密钥解限均失效。此前 `f3a1e37` 把 `FCM wake`、单条 `ColorOS Google 限制广播已清除`、`Hook 命中：odh#odh` 当成恢复证据；这些分别只证明放行执行体被调用、单次清除分支被走过、构造器 Hook 被调用，不能证明推送送达、限制被真正解除或通行密钥解限成功。
- **代码边界**：271 相对 270 只改了 `hasFcmFix` 判断、测试和文档，没有改广播、Oplus、通行密钥主路径；因此 271 的失效不是这行改动引入，至少从 269／270 就存在，或安装／重启状态未让新 Hook 进入 system_server 与 GMS。当前没有 271 启动后的 `Gself system_server`／`已安装：` 日志，根因未定位。
- **影响**：271 不可用；此前的「功能已恢复」判断错误，用户按此判断浪费了安装与验证时间。
- **当场纠正**：把 271 标为不可用，不再宣称四项功能已恢复；在拿到启动日志前不发布新的功能结论。本条无代码变更。
- **复验命令**：`su -c "grep -ihE '注入：|Gself system_server|已安装：|已跳过：|Hook 组失败|广播 Hook|广播判定|FCM 首次放行|keep notification|通行密钥|unfreeze' /data/adb/lspd/log/modules_*.log | tail -200"`。预期至少能从 `Gself system_server`、八组 `已安装／已跳过／Hook 组失败` 和 FCM 的 `广播判定` 分辨是安装失败还是判定失败；当前结果：用户只报告通知保留可用，其余三项失效，启动日志尚未提供。
- **分支**：`main`，基线 `7c7fdd3`；仅文档变更。

## 纠正：撤回 FCM 修复模块检测「误判」的结论（2026-12-26）

- **触发需求**：复核 271 时重新核对 `PackageFacts.packageUid()` 的返回契约。
- **事实**：`cachedPackageUid()` 对未安装包先缓存 `-1`，但返回前统一 `takeIf { it >= 0 }`，所以公开的 `packageUid()` 返回 `null`，不是 `-1`；`hasFcmFix()` 原来的 `packageUid(it) != null` 本来就不会把未安装包判成已安装。`1ba3124` 新增的 `isInstalledUid` 与它等价，属于冗余改动，不是功能修复；此前「`-1 != null` 导致误报」的结论错误。
- **影响**：多了一次不必要的代码与测试改动；对另一位 agent 的判断不准确；没有改变 271 的功能行为。
- **当场纠正**：撤回该结论；保留等价 helper 仅为不制造新构建，不再把它计入功能修复。271 失效与这行判断无关。
- **复验命令**：`sed -n '45,75p' app/src/main/kotlin/sumicya/gself/PackageFacts.kt` 应看到 `cachedPackageUid()` 的 `takeIf { it >= 0 }`；`grep -n 'hasFcmFix' app/src/main/kotlin/sumicya/gself/*.kt` 应只看到 `XposedMain.kt` 的日志调用，不参与 Hook 计划。
- **分支**：`main`，基线 `7c7fdd3`；仅文档变更。

## 复核：269／270 真机日志判读与 Gboard 旧包混淆（2026-12-26）

- **触发需求**：用户提供 2026-12-26 10:18–16:11 的 LSPosed 真机日志，问看完另一位 agent 的代码后怎么想。
- **事实**：
  - 15:14 之后出现 `包入口（early）：com.google.android.gms`，是 269／270 的新挂载路径；10:42、11:32、13:51 的 `包入口：` 没有 `early`，且带 `Gboard layout`／`Gboard cursor`／`Gboard UI`，属于安装 269 前的旧包（264 及更早）。
  - 15:19、15:52 等出现 `keep notification：…`，证明 `cancelAllNotificationsInt` Hook 在新包上执行；15:13 出现 `ColorOS Google 限制广播已清除`；15:20 起多次出现 `FCM wake：fork.risin42.nagramx`，该行只在广播判定为 `AllowFcm` 后由 `grantFcmDelivery` 写出。
  - 日志没有 `FCM 首次放行` 与 `广播判定`，是因为进程启动早于这段日志、`FirstN(20)` 已耗尽；不能据此判定 FCM 失败。
  - 15:31 只有 `Hook 命中：odh#odh`（构造器），没有 `通行密钥解析器首次命中`；设置页不触发，仍未用 WebAuthn 验证。
- **结论**：新包的 FCM 放行路径、通知保留、ColorOS 清除都有真机执行证据，不是「功能全没了」；通行密钥仍是「已安装、未验证」；Gboard 不在当前 main，日志里的 Gboard 读数不能算到 269／270 头上。
- **变更内容**：无代码变更；本条只记录证据边界，供后续诊断引用。
- **验收**：`gh run view 51923876843 -R Sumicya/Gself` 预期 `completed success`；`check.py` 0 处、`git diff --check` 通过。
- **分支**：`main`，基线 `1ba3124`；仅文档变更。

## 修复：FCM 修复模块检测把未安装包当成已安装（2026-12-26）

- **触发需求**：用户要求查看另一位 agent 的 269／270 代码与真机日志。复核 `cb8d93d` 时发现检测判据把「查询失败」当成「已安装」。
- **事实**：`PackageFacts.packageUid()` 在 `NameNotFoundException` 时返回 `-1`，不是 `null`；`cb8d93d` 把 `hasFcmFix()` 从 `uid >= 0` 改成 `uid != null`，于是三个 FCM 修复包全未安装时 `-1 != null` 仍为真。system_server 启动日志会误报「另有 FCM 修复模块已安装」。该值只进日志，不参与 Hook 计划。
- **变更内容**：新增 `isInstalledUid(uid) = uid != null && uid >= 0`；`hasFcmFix(uidOf = PackageFacts::packageUid)` 只用它判断；`PackageFactsTest` 增加 `null`、`-1`、有效 UID 三例。
- **验收**：本地 `test` 77 单测、0 失败、0 跳过；`assembleDebug` 与 `apkcheck.py` 通过（APK 87,292／150,000 B、dex 65,288／100,000 B、原生 0、条目 13）；`check.py` 0 处。
- **分支与产物**：`main`，基线 `55cfc63`；提交 `1ba3124`；Actions run `51923876843`（`#271`）全绿；产物 `Gself-26.12.26.4.271`（artifact `17902198797`，zip `51,007 B`），下载后 `apkcheck.py` 复核通过：APK `87,296/150,000 B`、dex `65,288/100,000 B`、原生 `0/0`、条目 13、versionCode `271`。
- **产物获取**：任意目录执行 `gh run download 51923876843 -R Sumicya/Gself -n Gself-26.12.26.4.271 -D /storage/emulated/0/Download`，预期得到 `/storage/emulated/0/Download/Gself-26.12.26.4.271.apk`（artifact zip `51,007 B`）。
- **待真机复核**：system_server 启动时若未装三个 FCM 修复包，日志不应出现「另有 FCM 修复模块已安装」。

## 纠正：恢复 55cfc63 截断的变更历史（2026-12-26）

- **触发需求**：复核另一位 agent 的 `55cfc63` 时发现它删除了 389 行 CHANGELOG 并把旧记录改成 `git show a795758:CHANGELOG.md` 指针。
- **事实**：`Sumicya/selfs` 的 `GLOBAL.md` 第 77、102、111 行要求「错误更正另起新条，不删除旧记录」「历史记录只追加」「历史记录保留」。`55cfc63` 把 2026-12-24 13:46 之前的记录从文件中移除，文件只剩指针；旧内容虽仍在 git 历史，但文件本身不再保留历史。
- **变更内容**：从 `7c8df05:CHANGELOG.md` 取回被删条目，保留 `55cfc63` 新增的 269／270 条目，删除「更早记录」指针；不改历史事实。
- **验收**：`check.py` 0 处、`git diff --check` 通过；恢复 389 行被删记录；新增三条后 `grep -c '^## ' CHANGELOG.md` 为 48。
- **分支**：`main`，基线 `55cfc63`；本条仅文档变更；同推的修复提交由 Actions run `51923876843` 构建。

## 重构：拆出字段反射层，收敛广播调用方判据与 ColorOS 参数位（2026-12-26）

- **触发需求**：用户要求重构 Gself。
- **四问**：顶尖实践还会补什么：把按「类 + 字段名」缓存的反射查找从 Hook 生命周期里拆成独立层并直接单测；调用方 UID 判据改为单遍、零分配，不再为找 `BroadcastRecord` 重扫 `args`；私有签名的参数位具名化，避免回调里散落魔数。原始材料：未推送基线 `1a16cc2` 的 20 个主 Kotlin 文件与 16 个测试文件；方法：逐文件对照调用点，保持判定顺序、回退值与安装期签名校验不变，只移动职责与命名；外部指标：`deadcode.py`（0 处）、`check.py`（工作流与文档项通过；本机缺 `gh`，Release/tag 零项改用 GitHub API 复核为 0／0）、`test_version_source.py`（11 OK）、76 个 JUnit 单测、Actions 与 `apkcheck.py`。
- **事实与变更内容**：
  - 新增 `FieldAccess.kt`：`FieldSlot` 与 `ClassValue` 负缓存从 `HookRuntime` 原样迁出，`value`／`intValue` 由全局对象提供；`HookRuntime` 只保留类型、方法与 Hook 生命周期。
  - `BroadcastPolicy.kt`：`callerUidOf` 去掉 `runtime` 参数与第二遍 `args` 扫描，单遍记住首个可用 `BroadcastRecord` 的 UID；`broadcastRecordUid` 与 `trustedFcmArguments` 同步改用 `FieldAccess`，ProcessRecord 优先、`callerApp.uid` 次之、`callingUid` 兜底的顺序与回退值不变。
  - `Broadcast.kt`：`Ignore` 已在前面早退，回调里不可达的 `Ignore -> Unit` 分支删除，改为放行／清除两分支；清除限制广播的执行体抽成 `clearGoogleRestriction`，与 `grantFcmDelivery` 对称。
  - `OplusHooks.kt`：`shouldProxy` 的 8 参签名与防火墙 3 参签名在安装时已按类型校验，回调里的 0／2／5／6 与 1／2 改为具名下标。
  - 新增 `FieldAccessTest` 5 例：继承链、运行期类型、非 int 字段、缺失字段负缓存、同名字段遮蔽。
- **行数与门禁（采样 2026-12-26，基线 `1a16cc2`）**：主码 1,641→1,648（+7；新增 `FieldAccess.kt` 40 行，`HookRuntime.kt` -33 行，`BroadcastPolicy.kt` -10 行），测试 930→980（+50），合计 2,571→2,628（+57），`@Test` 71→76（+5）。`deadcode.py`（0 处）、`test_version_source.py`（11 OK）、`python3 -m py_compile tools/*.py`、`git diff --check` 通过；`check.py` 在本机跑到 `releases()` 时因缺 `gh` 中断，此前的 workflow／行数契约／脚本位置／文档项均无问题，Release 0、tag 0 由 GitHub API 复核，号源契约由 `test_version_source.py` 覆盖，CI 会跑完整 `check.py`。76 单测全过（`HotPathTest total: 64 B`，阳性对照 `2,265,448 B`）。
- **分支与产物**：`main`，基线 `1a16cc2`；提交 `93b5225` 推送 `origin/main`；Actions run `51917666218`（`#270`）全绿；产物 `Gself-26.12.26.3.270`（artifact `17899659666`，zip `50,929 B`），CI 的 `apkcheck.py` 通过；本机无 `gh` 凭据，未再下载 APK 复核体积。
- **待真机复核**：广播调用方 UID 顺序未变，仍需真实 FCM 验证 ProcessRecord 优先与 `Binder.getCallingUid()` 回退；Oplus 广播代理与防火墙只改参数位命名，真机行为应与上一版一致。

## 重构：拆分 DEX 格式层与扫描管线，收敛安装结果与放行执行层（2026-12-26）

- **触发需求**：用户要求重构 Gself。
- **四问**：顶尖实践还会补什么：把 DEX 字节原语、字符串表读取与 const-string 校验从分级扫描管线中拆成独立格式层，让扫描策略与格式细节各自可读；安装结果只由日志表达，不再返回调用方不用的布尔值；FCM 放行执行体从广播回调抽出，判定层与执行层分开。原始材料：基线 `cb8d93d` 的 18 个主 Kotlin 文件、15 个测试文件与上一轮 `CHANGELOG.md` 记录；方法：按「格式层／扫描管线／安装结果／放行执行」搬移职责，保持 tier 剪枝、候选唯一性断言与 Hook 回退行为不变；外部指标：`deadcode.py`（0 处）、`check.py`（工作流与文档项通过）、`test_version_source.py`（11 OK）、71 个 JUnit 单测，推送后由 Actions 与 `apkcheck.py` 复核。
- **事实与变更内容**：
  - 新增 `DexFormat.kt`：`DexMethodRef`、`DexProto`、`DexCursor`、`resolveMethod`、描述符还原、`containsBytes`／`matchesNullTerminated`／`hasDexMagic`／`u2`／`u4`／`skipUleb128`／`readString`／`hasAllStringIds` 全部迁入；`Dex.kt` 只保留 APK 遍历、tier 激活与 class_data 扫描。
  - `Broadcast.kt`：放行执行体抽成 `grantFcmDelivery`，回调只保留判定、日志与重入保护。
  - `HookRuntime.kt`：`install` 与 `installAll` 不再返回无人读取的 `Boolean`，安装结果统一由日志表达。
  - `tools/blindspots.json`：把 `DexFormat.kt` 与 `Dex.kt` 的盲区分开，格式层的单 dex 覆盖与扫描层的宿主布局风险各自记录。
- **行数与门禁（采样 2026-12-26，基线 `cb8d93d`）**：主码 1,634→1,641（+7），测试 930→930，`@Test` 71→71；`deadcode.py`（0 处）、`test_version_source.py`（11 OK）、`python3 -m py_compile tools/*.py`、`git diff --check` 通过；71 单测全过。
- **分支与产物**：`main`，基线 `cb8d93d`，提交 `1a16cc2`；该提交未单独推送，代码随 `93b5225` 一并推送，Actions run `51917666218`（`#270`）全绿，产物 `Gself-26.12.26.3.270`。
- **待真机复核**：真实 GMS 的多 dex、tier 命中与反射还原；通行密钥候选数不为 1 时该组仍按跳过处理。

## 重构：收敛热路径开销，通行密钥 DEX 扫描改为单遍惰性解析（2026-12-26）

- **触发需求**：用户要求重构 Gself。
- **四问**：顶尖实践还会补什么：热路径先做零反射／零哈希快路拒掉普通调用，安装期与运行期负结果都缓存，多级回退扫描合为单遍并惰性解码；原始材料：基线 `7c8df0524db141d962261b879e5326e7f7fee532` 的 18 个主 Kotlin 文件、15 个测试文件、`CHANGELOG.md` 历史恢复记录与 `selfs` 规范 `3ce75cb9ed20899662384d3d999b77cc3b36340b`；方法：逐文件消除 `system_server` 热路径的 Map 查找、原子递增、重复 `Push.isPush`／反射与 `WeakReference` 查询分配，并把 `Passkey` 的 5 遍 GMS APK 读取压成 1 遍；外部指标：`deadcode.py`／`check.py`／`test_version_source.py` 全过、GitHub Actions 全部 JUnit 单测（含 `HotPathTest` 与新增 `DexScannerTest` 多级优先级／子串防误匹配用例）与 `apkcheck.py` 产物核验。
- **事实与变更内容**：
  - `app/src/main/kotlin/sumicya/gself/HookRuntime.kt`：`hookHits`（每次调用做 `ConcurrentHashMap.getOrPut` 与 `AtomicInteger.incrementAndGet`）改为安装期取一次 `AtomicBoolean` 并先做易失读，保持按 `类#方法名` 只记首次命中；`field` 改为带 `FieldSlot(null)` 负缓存的 `findField`，避免缺失字段重复抛 `NoSuchFieldException` 并重扫继承链；`hookAll` 去掉未使用的 `Executable` 参数；`HookBatch.rollback()` 同步从 `retainedHooks` 移除已回滚句柄，正常安装的句柄强持保留不变。
  - `app/src/main/kotlin/sumicya/gself/Broadcast.kt`：`entry` 与 `locked` 合进同一 `targets` 与同一 `transaction`，消除半挂载风险；每个 Hook 直接捕获 `intentIndex` 与 `stage`，去掉每条广播的 `LinkedHashMap` 查找；非推送且非限制广播立即返回 `chain.proceed()`；`Binder.getCallingUid()` 仅在 `callerUidOf` 未取得有效 UID 时调用。
  - `app/src/main/kotlin/sumicya/gself/BroadcastPolicy.kt`：`callerUidOf` 抽取 `broadcastRecordUid`，在 0/1 个 `BroadcastRecord` 常见场景只扫一遍 `args`；`trustedFcmArguments` 先判 `Push.isPush(action)` 再做 `targetOf`／`callerUidOf`／`gmsAppId`，且仅在无直接 `Intent` 参数时反射读 `BroadcastRecord.intent`；`intentParameterIndex` 改为直接比较 `Intent::class.java`。
  - `app/src/main/kotlin/sumicya/gself/OplusHooks.kt`：`shouldProxy` 先判 `Push.isPush(action)` 与非空 `targetPackage` 再读 `targetOf`/`gmsAppId`，缺少 `NOT_INCLUDE` 枚举项时显式失败并放入 `transaction`；`setFirewallUidRuleForNetworkType` 先判 `rule == FIREWALL_REJECT` 且 `uid >= 0` 再读 Google 包缓存；各 `hookAll` 调用方去掉冗余 `_` 参数。
  - `app/src/main/kotlin/sumicya/gself/OplusPolicy.kt`：把签名 `Class<*>` 数组提到循环外，消除逐方法分配。
  - `app/src/main/kotlin/sumicya/gself/Dex.kt` 与 `app/src/main/kotlin/sumicya/gself/Passkey.kt`：新增 `findMethodsByTiers`，把 `Passkey` 的 4 遍分级扫描合为 1 遍并共享去重后的 UTF-8 字节探测与最高命中级别剪枝；`passkeyClassResolvers` 直接读 `resolver.declaringClass.declaredMethods`（排除 abstract/native/static），消除第 5 遍 GMS APK 重扫；DEX 解析改为 `DexCursor`、精确尺寸 ZIP 读取、独立空终止串 ID 查找、惰性 string/type/proto 解码及单串／位掩码 `const-string` 校验（无 `Uleb` 与 `HashSet` 分配）；移除仅被测试调用的 `findMethods`／`findMethodsInDex`。
  - `app/src/main/kotlin/sumicya/gself/WeakIdentityMap.kt`：`get`/`remove` 改用受 `@Synchronized` 保护并在 `finally` 置空的可复用 `LookupKey`，不再为每次查询分配 `WeakReference`。
  - `app/src/main/kotlin/sumicya/gself/LogGate.kt`、`PackageFacts.kt`、`NotifKeep.kt`：`FirstN.allow()` 先读 `count.get() < limit` 避免超限后继续原子写与整数溢出；`hasFcmFix()` 去掉与 `packageUid` 重复的非负判断；`NotifKeep` 对 null reason 早退。
  - `app/src/test/kotlin/sumicya/gself/DexScannerTest.kt`：改走真实入口 `findMethodsByTiers`，保留全部原断言并新增单遍高优先级覆盖与子串防误匹配 2 个用例。
- **行数与门禁（采样 2026-12-26 14:00 +08:00，基线 `7c8df0524db141d962261b879e5326e7f7fee532`）**：主码 1,435→1,634（+199，其中 `Dex.kt` 271→420 换取 GMS 单遍扫描与惰性零分配解析；`Passkey.kt` 111→94），测试 906→930（+24），合计 2,341→2,564（+223），`@Test` 69→71（+2）。本地门禁 `python3 tools/deadcode.py`（0 处）、`/usr/bin/python3 tools/check.py`（0 处）、`python3 tools/test_version_source.py`（11 OK）、`python3 -m py_compile tools/*.py`、`git diff --check` 全部通过；本地 `./gradlew` 因 Maven Central 返回 HTTP 429 未跑通，单测与 APK 由 Actions 验收。
- **分支与产物**：`main`，基线 `7c8df05`，提交 `cb8d93d5e298202e9e4c0820d488f5a1cf74a901` 推送 `origin/main`；Actions run `51906369874`（`#269`）全绿（`构建` 50s、`清理` 6s，`BUILD SUCCESSFUL in 34s`，0 告警，71 单测全过，`HotPathTest total: 64 B`、阳性对照 `2264568 B`）。产物 `Gself-26.12.26.2.269`（artifact `17895199801`，zip `50,896 B`），下载后本地 `wc -c` 与 `apkcheck.py` 复核通过：APK `87,104/150,000 B`（改前 `85,504 B`，`+1,600 B`）、dex `65,100/100,000 B`（改前 `63,500 B`，`+1,600 B`）、原生 `0/0`、条目 13、许可随包 True、versionCode `269`、去号哈希 `d154473a1969e2d37b7c117ac3ac4884b56fad46ff44a4f4258e0062562a2072`。
- **待真机复核**：GMS 冷启动耗时（`Passkey` 单遍扫描）、FCM 放行与 `trustedFcmArguments` 早退、Oplus 广播代理与防火墙。

## 诊断：现在「没用了」的可追溯原因与证据边界（2026-12-26）

- **触发需求**：用户指出「未发现功能恢复的可能」，要求查 CHANGELOG 找现在没用的原因。
- **事实**：
  - 最后一次有 FCM 真机成功读数的版本是 8.240（提交 `7fba1a9`，2026-12-22 14:18，artifact `17556966307`）：CHANGELOG 原文「system_server 八组…FCM 首次放行记录出现」。
  - 12-23 的 `c4cd46d` 在 `hasFcmFix()` 为真时过滤「OplusProxyWakeLock 解冻／Oplus 自启动 FCM 闸门／Oplus 广播代理」三组，并让 `Broadcast` 对 FCM 推送直接 `Ignore`。250 版（artifact `17753437467`）包含该提交，250 真机日志正好没有 `FCM 首次放行`／`keep notification`。
  - `b1e7612` 在 250 产物之后才去掉该门控；256（artifact `17756860019`）仍无 FCM 行，原因是当时没有真实推送，且 `eventLog` 还不写模块日志，`dc749a1` 才补上。
  - 12-24 的 `c6cfb37` 又撤回 `retainedHooks`、通行密钥同类候选与 FCM 模块检测；`fc1d484` 在 264 恢复。252 到 263 因此缺少 250 已有的句柄强持与同类候选。
  - 266 删除 Gboard 是用户主动要求；Gboard 是 12-24 日志里唯一有查询／UI／配置成功读数的功能。
  - `git diff 7fba1a9 HEAD` 显示：除 Gboard 外，8.240 的 system_server 各 Hook 与通行密钥 Hook 都还在，没有第二处仍缺失的功能。
- **结论**：现在没用的可追溯原因有两处：`c4cd46d` 的 FCM 门控拦住推送，`c6cfb37` 撤回句柄强持与通行密钥同类候选；两处都已在 264 恢复。8.240 之后没有新的 FCM 真机成功读数，因此当前「没恢复」是证据缺口，不是代码里还有被删掉的功能。Gboard 已按 12-24 的决定移除。
- **变更内容**：`docs/probe.md` 把过期的 `广播入口：…`／`包入口：…` 改成当前实际日志 `广播 Hook：entry=…，locked=…，去优化 …`／`包入口（early）：…`，并在两条采集命令中加入 `广播 Hook`。无代码变更。
- **验收**：`check.py` 问题 0 处，`git diff --check` 通过；产物沿用 `Gself-26.12.26.1.268`（artifact `17882985749`）。
- **分支**：`main`，基线 `d77a160`；诊断与文档提交随后推送。
- **待真机复核**：装 `Gself-26.12.26.1.268`，发真实 FCM 后抓 `广播 Hook|广播判定|FCM 首次放行|Hook 命中`。若只有 `广播判定[entry]：… -> 忽略`，按其中的 `target` 与 `uid` 回查 `Push.isTrustedFcm`；若连 `广播判定` 都没有，先看 `Hook 命中` 与 `注入：system`。

## 重构：统一调用方判据与可选类探测，收敛 Oplus Hook 重复（2026-12-25）

- **触发需求**：用户要求「重构并遵守规范」。
- **事实**：
  - `OplusHooks.kt` 有五处「可信 FCM 时返回固定布尔」的重复；`Broadcast.kt` 与 `BroadcastPolicy.kt` 各有一份调用方 UID 提取；`OplusHooks.kt` 的 `GOOGLE_CORE_PACKAGES` 与 `PackageFacts.kt` 的 `googlePackages` 是同一份四个包名的两处真相。
  - 基线 `d77a160` 主码 1,484 行、测试 914 行、`@Test` 70 个。
- **变更内容**：
  - `HookRuntime` 增加 `optionalType`/`firstType`；`OplusHooks` 用 `hookFcmBoolean` 合并五处重复，可选类统一探测；`installHansGmsRestrictions` 的观察器查找改用 `ifEmpty { error(...) }`；防火墙判据删去 `shouldDropGoogleFirewallReject` 已有的 `uid >= 0` 与 `rule == FIREWALL_REJECT` 重复判断。
  - 调用方 UID 只保留 `callerUidOf`：ProcessRecord → BroadcastRecord.callerApp → callingUid → 回退；`BroadcastTarget` 删除 `processIndex`；`trustedFcmArguments` 与广播判定共用该函数。此前 Oplus 闸门在 BroadcastRecord.callerApp 读取失败时会覆盖已读到的 ProcessRecord uid，可能把可信 FCM 判成不可信，现统一为 ProcessRecord 优先。
  - `GOOGLE_CORE_PACKAGES` 收敛到 `PackageFacts.kt` 一处；广播入口类每次安装只解析一次；推送目标在判定与日志间只算一次。
  - 删除只为 `requireBroadcastHookCount` 存在的 1 个测试与其 `assertThrows` 导入。
  - `.gitignore` 忽略本地代理记忆目录 `.openhands/`，保持工作树干净。
- **验收**：`git diff --check`、`python3 -m py_compile tools/*.py`、`check.py`（0 处）、`deadcode.py`（0 处）、`test_version_source.py`（OK）通过；本地 `./gradlew --no-daemon -PversionName=26.12.25.1.1 -PversionCode=1 test assembleDebug` 通过（69 单测、0 失败、0 跳过），`apkcheck.py` 通过（APK 85,504／150,000、dex 63,500／100,000、原生 0、条目 13）。主码 1,484→1,435（-49），测试 914→906（-8），合计 2,398→2,341（-57）。
- **分支**：`main`，基线 `d77a160`；提交 `9de111b` 推送 `origin/main`，Actions run `51872975860` 全绿，产物 `Gself-26.12.26.1.268`（artifact `17882985749`，APK 85,504 B、dex 63,500 B、versionCode 268）。产物下载后 `apkcheck.py` 复核通过。
- **待真机复核**：Oplus 自启动与广播代理闸门、FCM 放行；`trustedFcmArguments` 的调用方 UID 顺序改为 ProcessRecord 优先，若真机日志出现本该放行的推送被判「忽略」，按此条回查。

## 移除：Gboard 剪贴板功能（2026-12-24）

- **触发需求**：用户决定 Gboard 剪贴板不做了，要求删掉。
- **事实**：
  - Gboard 相关代码与文档分布在 `Gboard.kt`、`ClipboardQuery.kt`、`Sql.kt`、`GboardTest.kt`、`HookPlan.packageGroups(GBOARD)`、`XposedMain.onPackageReady`、`scope.list`、`module.prop`、`README.md`、`docs/probe.md`、`tools/apkcheck.py`、`tools/blindspots.json`。
  - 真机 21:31–21:36 日志已证明 Gboard 查询/配置/UI 可用：`cursor count=33/18`、`UI count=14`、`config true`、`rewrite` 生效；`layout` 因这版没有 `ainc` 的布局方法跳过。
  - 通行密钥的 `odh#a` 在 250 版是 `onPackageLoaded` 早挂；264 改到 `onPackageReady` 后构造器 Hook 抓不到 origin，日志没有 `首次命中`。
- **变更内容**：
  - 删除 `Gboard.kt`、`ClipboardQuery.kt`、`Sql.kt`、`GboardTest.kt`；`HookPlan` 只保留 GMS 组；`XposedMain` 删除 `GBOARD` 常量与 `onPackageReady`，GMS 通行密钥回到 `onPackageLoaded` + `defaultClassLoader` 早挂；`scope.list` 去掉 Gboard；`module.prop`、`README.md`、`docs/probe.md`、`tools/apkcheck.py`、`tools/blindspots.json` 同步；`DexScannerTest` 的 Gboard 测试改名为通用字符串匹配测试。
  - 通行密钥状态仍标「未验证（设备无 Google 通行密钥入口）」；本次早挂修复只恢复 250 版的挂载时机，是否真解限仍需 WebAuthn 触发。
- **验收**：`check.py` 0 处、`deadcode.py` 0 处、`test_version_source.py` OK；Gradle 单测与构建通过；`apkcheck.py` 通过（APK 87,372／150,000、dex 65,360／100,000、原生 0、条目 13）；`git diff --check` 通过。
- **分支**：`main`，基线 `c148bb0`；Actions run `51598839241` 全绿，产物 `Gself-26.12.24.12.266`（artifact `17773821636`）。
- **待真机复核**：不再有 Gboard 行；GMS 通行密钥与 system_server 四组不受影响。

## 补记：通行密钥在无 Google 入口的设备上标未验证（2026-12-24）

- **触发需求**：用户指出设备没有 Google 通行密钥入口，12.264 条要求去设置里登录无法执行。
- **事实**：264 日志只证明 Hook 安装（`error=1`、`odh#a`、候选 1 个、构造器 1 个），没有 `通行密钥解析器首次命中`；`odh#a` 只在 WebAuthn 断言/创建凭证时调用，设置页不触发。
- **变更内容**：通行密钥改为「未验证（设备无 Google 通行密钥入口）」；验证路径改为 Chrome 打开 `https://webauthn.io/` 注册一次，不再要求 Google 设置入口。Gboard、通知、ColorOS 清除已在真机验证，FCM 因无推送未触发。
- **验收**：仅状态更正，无代码变更；`check.py` 0 处。
- **分支**：`main`，基线 `53a2310`。
- **待真机复核**：若用 WebAuthn 页触发，抓 `通行密钥解析器首次命中`；不触发则保持未验证。

## 纠正：恢复 250 版被撤回的模块功能（2026-12-24）

- **触发需求**：用户指出「重构自己功能都没了」，要求查历史，不要等他催。
- **事实**：
  - `git diff 77dd304 HEAD` 显示 250 版到当前 HEAD 丢了四处：`HookRuntime.kt` 的 `retainedHooks`、`Passkey.kt` 的 `passkeyClassResolvers`、`Gboard.kt` 的 `installGboardLayoutProbe` 与 `HookPlan.kt` 的「Gboard 剪贴板布局」组、`PackageFacts.kt` 的 `FCM_FIX_PACKAGES`／`hasFcmFix` 与 `XposedMain.kt` 的检测日志。
  - 这些是 `c6cfb37`（arena 分支的「复核」提交）撤掉的，不是 `591e9cc`；`git diff 3417888 591e9cc` 只改了 `Gboard.kt`、`LogGate.kt`、`PackageFacts.kt`、两个测试和 `README.md`，没有这四处。
  - `c6cfb37` 的理由「三个 FCM 包名是凭空引入」不成立：`Xposed-Modules-Repo/com.kooritea.fcmfix`、`.../io.github.artifical0.fcmfix.coloros`、`.../io.github.zopulus.ffc` 都能在 GitHub 检索到。
  - `retainedHooks` 被撤的依据是「框架自己持有句柄」；API 文档只说明 `HotReloadedParam` 能拿到旧句柄，没有承诺安装后不回收。模块自己留强引用更稳。
  - `passkeyClassResolvers` 只在 `error` 标签下启用；250 版真机日志正是 `DEX 候选：error=1`、`解析器：odh#a`，撤掉后只剩单方法，GMS 若调用同类另一方法就解不了。
  - `installGboardLayoutProbe` 是诊断探针，找不到 `ainc` 时会自己跳过，不影响查询／配置／UI 三组。
- **变更内容**：`HookRuntime.kt` 恢复 `retainedHooks` 并在 `hook()` 里强引用句柄；`Passkey.kt` 恢复 `error` 标签下的同类候选；`Gboard.kt` 恢复 `installGboardLayoutProbe`（用 `FirstN(60)` 限流）；`HookPlan.kt` 恢复「Gboard 剪贴板布局」组与 8 组注释；`PackageFacts.kt` 恢复 `FCM_FIX_PACKAGES`／`hasFcmFix`；`XposedMain.kt` 恢复检测日志；`HookPlanTest.kt` 回到 Gboard 4 组。
- **验收**：`python3 -m py_compile tools/*.py`、`check.py`（0 处）、`deadcode.py`（0 处）、`test_version_source.py`（OK）、`git diff --check` 通过；`./gradlew -PversionName=26.12.24.1.1 -PversionCode=1 test assembleDebug` 通过（95 单测、0 失败、0 跳过）；`apkcheck.py` 通过（APK 98,704／150,000、dex 76,656／100,000、原生 0、条目 13）。主码 1,812→1,887（+75），测试 1,110（不变）。
- **分支**：`main`，基线 `5f54422`；`arena/88cf3df2-gself` 在 `c128f35`，同样基于 `c6cfb37`，main 验收后快进到 main；Actions run `51573428675` 全绿，产物 `Gself-26.12.24.11.264`（artifact `17762404309`）。
- **待真机复核**：`grep -ihE '另有 FCM 修复模块|通行密钥候选方法|通行密钥解析器首次命中|Gboard layout|Hook 命中|广播 Hook|FCM 首次放行' /data/adb/lspd/log/modules_*.log | tail -40`——重点看 `通行密钥候选方法：N 个`（N≥1）与 `通行密钥解析器首次命中` 是否出现。

## 修复：按上游补 onPackageReady 与 ColorOS 判据（2026-12-24）

- **触发**：用户报告 250 版「全部无效」，并指出此前没有查上游。
- **更正**：12-24 诊断条把 `com.kooritea.fcmfix`、`io.github.artifical0.fcmfix.coloros` 判为「凭空引入」不成立。GitHub 全站检索到 `Xposed-Modules-Repo/com.kooritea.fcmfix`（38★）与 `Xposed-Modules-Repo/io.github.artifical0.fcmfix.coloros`（8★）；上游仓库为 `kooritea/fcmfix`、`ByteJuno/fcmfix-coloros`、`yangFenTuoZi/GooglePasswordManagerUnlock`、`chenyue404/GboardHook`。旧条保留，本条更正。
- **上游事实**：`ByteJuno/fcmfix-coloros` 的 `KeepNotification.java` 保留 `REASON_PACKAGE_CHANGED` 与 `10020/10021`；`OplusStartupFix.java` 挂 `shouldPreventSendReceiver(Real)`、`isAllowStartFromBindService`、`isAllowStartFromStartService`、`validStartProcessFromBroadcast`、`isAppClassifyRestricted`；`OplusGoogleServiceFix.java` 挂 `isSysRestrictionCpn`、`isGmsRestricted`、`isGoogleRestricInfoOn`；`OplusProxyFix.java` 挂 `checkJobIfRestricted`、`enqueueProxyBroadcastLocked` 与三类包名；`XposedMain.java` 用 `onPackageReady` + `getClassLoader()`；`yangFenTuoZi/GooglePasswordManagerUnlock` 用 `loadApp(gmsPackage)`（等价 onPackageReady）。
- **本仓缺口**：`XposedMain.kt` 用 `onPackageLoaded` + `defaultClassLoader`；`NotifPolicy.kt` 只认 `REASON_PACKAGE_CHANGED`；`OplusHooks.kt` 只覆盖 5 个方法且只认单一包名。
- **变更**：`XposedMain.kt` 改 `onPackageReady` + `classLoader` + `isFirstPackage`；`NotifPolicy.kt` 增加 10020/10021；`OplusHooks.kt` 增加上述方法、Hans 决策、CpnProxy/Hans job 与三类包名候选；`Broadcast.kt` 在已推送的 entry+locked/traced 基础上，把 callerUid 改为优先取 `ProcessRecord`/`BroadcastRecord`（traced 在 handler 线程执行，`Binder.getCallingUid()` 已不是发送方）；`BroadcastPolicy.kt` 暴露 `BROADCAST_RECORD` 常量。
- **验收**：`py_compile`、`check.py`（0 处）、`deadcode.py`（0 处）、`test_version_source.py`（OK）、`git diff --check` 通过；`./gradlew -PversionName=26.12.24.1.1 -PversionCode=1 test assembleDebug` 通过（95 单测、0 失败、0 跳过）；`apkcheck.py` 通过（APK 95,936／150,000、dex 73,888／100,000、原生 0、条目 13）。合并后主码 1,812 行、测试 1,110 行。
- **分支**：`main`，基线 `d2822fd`；广播修复由远端 `c1118cb` 先到，本仓 `8c26fdd` 与 `0a8a8b4` 合并为 `e398ffd` 推送 `origin/main`；Actions run `51569901540` 全绿，产物 `Gself-26.12.24.10.263`（artifact `17761069918`）。
- **待真机复核**：重点看 `广播 Hook：entry=…，locked=…，去优化 …`、`广播判定[entry|locked]`、`Hook 命中：…cancelAllNotificationsInt`、`Oplus unfreeze 调用成功`、`通行密钥解析器首次命中`、`Gboard query`。
- **未覆盖**：上游的 FCM delivery window、`OplusDeviceIdleFix`（deep-sleep alarm/whitelist）、弱信号/夜间网络白名单尚未移植；这些是下一轮候选。

## 修复：按上游做法挂 Binder 入口与 locked／traced，并去优化调用方（2026-12-24）

- **触发需求**：用户指出「症状是全部无效」，并要求查上游而不是继续猜。
- **上游读证**：`ByteJuno/fcmfix-coloros@09d7341ad8eff23429df4aa181931f1822f3de00`（ColorOS 16/17 的 fcmfix 分支）；`app/src/main/java/com/kooritea/fcmfix/xposed/BroadcastFix.java` 10,291 B 全文读；`app/src/main/java/com/kooritea/fcmfix/XposedMain.java` 3,378 B 全文读；`LibXposed/API` 的 `api/src/main/java/io/github/libxposed/api/XposedInterface.java` 第 508–518 行 `deoptimize(Executable)` 的说明。
- **事实（上游与本仓的三处差异，都指向「装上了但不触发」）**：①上游注释写明「Android 16–17 / ColorOS 16–17 会在进入 `broadcastIntentLocked` 前校验并可能复制 Intent，在 locked 里加的 `FLAG_INCLUDE_STOPPED_PACKAGES` 会随复制丢掉」，因此它先挂 Binder 入口 `broadcastIntentWithFeature`；②它同时挂 `broadcastIntentLocked` 与 `broadcastIntentLockedTraced`（Android 15+ 把方法体搬进后者）；③它调用 `XposedBridge.deoptimize`，对 `broadcastIntentWithFeature`／`broadcastIntentInPackage`／`broadcastIntentLocked` 逐方法去优化，注释写明「AOT-compiled services.jar may inline the short broadcast wrappers into their callers, so hooks on those wrappers never run」。本仓此前只挂 `broadcastIntentLocked`（还要求带 `ProcessRecord`），从不挂入口、不挂 traced、不去优化——这与 256 版读数「七组 `已安装：`、却没有任何一条 `FCM 首次放行`／`keep notification`」一致。
- **变更内容**：`app/src/main/kotlin/sumicya/gself/Broadcast.kt` 改为两段式安装：`collectTargets(ENTRY_NAMES, "entry")` 收 `broadcastIntentWithFeature`／`broadcastIntent`，`collectTargets(LOCKED_NAMES, "locked")` 收 `broadcastIntentLocked`／`broadcastIntentLockedTraced`，两段都装；新增 `deoptimizeBroadcastCallers()`，按上游名单去优化并记录数量；`BroadcastTarget` 增加 `stage`，判定日志改为 `广播判定[entry|locked]：…`；`app/src/main/kotlin/sumicya/gself/HookRuntime.kt` 增加 `deoptimize(target)`（`api.deoptimize` 的非致命包装）；`app/src/main/kotlin/sumicya/gself/BroadcastPolicy.kt` 的 `BroadcastTarget` 同步加字段。
- **验收**：`python3 -m py_compile tools/*.py && python3 tools/check.py && python3 tools/deadcode.py && python3 tools/test_version_source.py && git diff --check` 全部通过（规范问题 0 处、残留 0 处、盲区 12 条）；单测与 APK 由 Actions 执行。
- **分支**：`main`，基线 `9092efc`；提交 `c1118cb` 推送到 `arena/88cf3df2-gself`，Actions run `51566550126` 全绿，产物 `Gself-26.12.24.9.261`（artifact `17759387589`）。
- **待真机复核**：`su -c "grep -ihE '广播 Hook|广播判定|FCM 首次放行|Hook 命中' /data/adb/lspd/log/modules_*.log | tail -30"`——应看到 `广播 Hook：entry=N，locked=M，去优化 K 个调用方`（K>0），收到推送时出现 `广播判定[entry]`／`[locked]` 与 `FCM 首次放行`。

## 诊断：system_server 七组装上、Gboard 未被注入，推送判定改为可读（2026-12-24）

- **触发需求**：用户贴出 256 版真机日志（`Gself-26.12.24.6.256`）。读数：system 进程 `注入：system（system_server=true）`，7 组 `已安装：`、1 组 `已跳过：Hans GMS 策略查询（当前 ROM 无 isGoogleRestricInfoOn(int)）`；GMS 与 `com.google.android.gms.unstable` 均注入并安装通行密钥组；**Gboard 一条 `注入：` 都没有**。
- **事实**：安装链路正常，缺的是 Gboard 进程的注入——宿主若从未被注入，后面的「包入口」「Gboard …」日志一概不会出现，过去无法与「注入了但没匹配到」区分。FCM 侧同样缺证据：`广播判定` 这一层以前不存在，判成「忽略」时没有任何输出。
- **变更内容**：`app/src/main/kotlin/sumicya/gself/Broadcast.kt` 增加 `广播判定：<action> -> 放行 FCM／清除 Google 限制／忽略（target=…，uid=…）`，只对推送与 ColorOS 限制广播，按 `LogGate.kt` 的 `FirstN(20)` 每进程最多 20 行（不另造计数器）；`callerUid` 提到判定之前计算，避免为普通广播调用 `Binder.getCallingUid()`；`docs/probe.md` 的两条收集命令加入 `注入：`、`Hook 命中`、`广播判定`，并说明三者各自能证明什么。
- **验收**：`python3 -m py_compile tools/*.py && python3 tools/check.py && python3 tools/deadcode.py && python3 tools/test_version_source.py && git diff --check` 全部通过（规范问题 0 处、残留 0 处、盲区 12 条）；单测与 APK 由 Actions 执行。
- **分支**：`main`，基线 `d2822fd`（含 `591e9cc` 的缓存与日志闸门重构）；提交 `3f4b3fb` 推送到 `arena/88cf3df2-gself`，Actions run `51564878322` 全绿，产物 `Gself-26.12.24.8.259`（artifact `17760080585`）。
- **待真机复核**：打开 Gboard 后再抓 `注入：|包入口：|Hook 命中|广播判定`——①若出现 `注入：com.google.android.inputmethod.latin`，说明作用域正常、问题在 Hook 目标；②若始终没有，则是 LSPosed 作用域未勾选或 Gboard 进程未重启。
## 重构：合并重复缓存与日志闸门，补产物获取命令（2026-12-24）

- **触发需求**：用户要求「重构并遵守规范」。按 §3「能复用就复用」与 §6「产物必须有一条当场可跑通的获取命令」逐项核对。
- **事实**：`app/src/main/kotlin/sumicya/gself/PackageFacts.kt` 同时存在三套缓存写法——`CachedInt`、`cachedBatterySwitchUnavailable`，以及 `googleAppIdsCache`／`batterySwitchCache` 两个 `AtomicReference`；语义都是「成功值缓存、失败下次再查」。`app/src/main/kotlin/sumicya/gself/Gboard.kt` 的五个诊断计数器各自 `AtomicInteger` 加 `incrementAndGet()` 判限。`README.md`「从哪下」只有浏览器链接与手工步骤，没有可直接执行的取产物命令。
- **四问**：顶尖实践还会补什么：同一种缓存语义只保留一个实现，缓存值类型用泛型表达，瞬时失败不写死；原始材料：`PackageFacts.kt`、`Gboard.kt`、`LogGate.kt`、`README.md` 与 `tools/check.py` 的固定结构断言；方法：用 `Cached<T>` 统一缓存，用 `FirstN` 统一「只放行前 N 条」日志，README 在 30 行内加入 `gh api` 命令；外部判据：仓库 Python 门禁、Gradle 单测、APK 结构与体积检查。
- **变更内容**：`PackageFacts.kt` 删除 `CachedInt` 与 `cachedBatterySwitchUnavailable`，新增 `Cached<T>`；`gmsAppId`／`batteryUid`／`googleAppIds`／`batterySwitchesUnavailable` 全部走它，`invalidate` 改调 `invalidate()`。`LogGate.kt` 新增 `FirstN`；`Gboard.kt` 五个计数器改用 `FirstN`，`bundlePath` 只算一次。`README.md`「从哪下」补 `gh api repos/Sumicya/Gself/actions/artifacts --jq '.artifacts[0] | "\(.workflow_run.id)\t\(.name)"'`，全文仍 29 行。`PackageFactsTest` 覆盖 `Cached` 的命中、false 缓存、瞬时失败不缓存；`OplusHookSelectionTest` 删除已不存在 helper 的两个用例，断言并入 `PackageFactsTest`。
- **验收**：`python3 -m py_compile tools/*.py`、`python3 tools/check.py`（问题 0 处）、`python3 tools/deadcode.py`（问题 0 处）、`python3 tools/test_version_source.py`（11 项 OK）、`git diff --check` 全部通过；`./gradlew -PversionName=26.12.24.1.1 -PversionCode=1 test assembleDebug` 通过（95 个单测、0 失败、0 跳过）；`python3 tools/apkcheck.py` 通过（APK 90,632／150,000 字节、dex 68,584／100,000、原生 0、条目 13、许可随包 True）。改前改后 `wc -l`：主码 1,685→1,680（−5），测试 1,119→1,108（−11），合计 −16。读数采样 2026-12-24 18:03 +08:00。
- **分支**：`main`，基线 `3417888`；重构提交 `591e9cc`，连同本条文档提交一并推送 `origin/main`；Actions 结果见本轮最终汇报。
- **待真机复核**：行为未改，真机日志格式不变；重点确认 Gboard 五类日志仍各出前 8 条（UI 40 条），FCM／防火墙／通知路径不受影响。

## 诊断：事件日志不进模块日志，Gboard 连「注入」都无从判断（2026-12-24）

- **触发需求**：用户贴出 250 版（`26.12.24.3.250`）真机日志：通行密钥链路完整（`DEX 候选：error=1`、`解析器：odh#a`、`解限 Hook 已安装`），但 Gboard 相关 **0 行**，`FCM 首次放行`／`Oplus unfreeze`／`keep notification` 也全是 0 行，并问「怎么之前能用的现在不能用」。
- **事实 1**：`app/src/main/kotlin/sumicya/gself/ModuleLog.kt` 里 `eventLog` 只有 `Log.i`，不调 `api.log`，所以 `FCM wake：…`、`Oplus unfreeze 调用成功：…`、`ColorOS Google 限制广播已清除` 这些行**从来不进** `/data/adb/lspd/log/modules_*.log`。按 probe 文档 grep 它们必然为空，这不构成「没生效」的证据。
- **事实 2**：`app/src/main/kotlin/sumicya/gself/XposedMain.kt` 只对 GMS／Gboard 记「包入口：…」；宿主进程根本没被注入时同样是 0 行，日志分不清「没注入」和「注入了但没匹配到目标」。
- **变更内容**：`ModuleLog.kt` 增加 `@Volatile logApi`（首次 `bootLog` 时记住引用），`eventLog` 改为同时写 logcat 与模块日志（INFO）；`NotifKeep.kt` 去掉与 `bootLog` 重复的那次事件日志；`XposedMain.kt` 覆写 `onModuleLoaded`，每个被注入的进程写一行「注入：<进程名>（system_server=…）」。
- **验收**：`python3 -m py_compile tools/*.py && python3 tools/check.py && python3 tools/deadcode.py && python3 tools/test_version_source.py && git diff --check` 全部通过；`onModuleLoaded` 的字段取自 `LibXposed/API` 的 `XposedModuleInterface.ModuleLoadedParam`（`getProcessName()`／`isSystemServer()`）；单测与 APK 由 Actions 执行。
- **分支**：`main`，基线 `c99396f`；提交 `dc749a1` 推送到 `arena/88cf3df2-gself`，Actions run `51557360753` 全绿，产物 `Gself-26.12.24.6.256`（artifact `17756860019`），随后快进 `main`。
- **待真机复核**：`su -c "grep -ihE '注入：|包入口：|已安装：|已跳过：|Hook 组失败' /data/adb/lspd/log/modules_*.log | tail -40"`——①有没有 `注入：com.google.android.inputmethod.latin`；②system_server 是否八组 `已安装：`。

## 修复：并发到达的 FCM 推送被判成同一条而丢掉（2026-12-24）

- **触发需求**：本轮自查（用户未点名这一处）。查 system_server 广播路径的重入保护。
- **事实**：`app/src/main/kotlin/sumicya/gself/Broadcast.kt` 的 `activeIntents` 是 `java.util.WeakHashMap<Intent, Boolean>`，`claimActiveIntent`（`BroadcastPolicy.kt`）用 `containsKey`／`put` 判重，走的是 `Intent.equals`。Android 文档写明 `Intent.equals` 比较 action／data／type／package／component／categories，**不比较 extras 与 flags**：两条只差 extras 的 FCM 推送只要有一次进入并发窗口，就会被判成同一条，第二条拿到 `first=false`，于是不解除 Oplus 冻结、不补 `FLAG_INCLUDE_STOPPED_PACKAGES`，直接 `chain.proceed()`——静默丢推送。仓里本来就有 `app/src/main/kotlin/sumicya/gself/WeakIdentityMap.kt`，注释写着「WeakHashMap uses equals/hashCode, which is incorrect when metadata belongs to one particular runtime object」，广播这条路径却没用它。
- **四问**：顶尖实践还会补什么：凡是「一次调用一条元数据」的临时表都必须按对象身份索引，且要有能区分真假的反例测试；原始材料：`Broadcast.kt`、`BroadcastPolicy.kt`、`WeakIdentityMap.kt` 及其测试、`Intent.equals` 的文档语义；方法：把重入表换成身份弱映射，并补一条「两个 equals 相等但不同实例」的断言；外部判据：python 门禁、CI 单测。
- **变更内容**：`WeakIdentityMap.kt` 增加 `remove`；`BroadcastPolicy.kt` 的 `claimActiveIntent`／`releaseActiveIntent` 改收 `WeakIdentityMap<T, Boolean>`，认领用 `put(...) == null`、释放用 `remove`；`Broadcast.kt` 的 `activeIntents` 改为 `WeakIdentityMap<Intent, Boolean>`；`app/src/test/kotlin/sumicya/gself/PushWakeTest.kt` 改用 `WeakIdentityMap`，新增 `equalButDistinctIntentsAreClaimedSeparately`（旧实现下第二条认领必为 `false`，能区分真假）。
- **验收**：`python3 -m py_compile tools/*.py && python3 tools/check.py && python3 tools/deadcode.py && python3 tools/test_version_source.py && git diff --check` 全部通过（规范问题 0 处、残留 0 处、盲区 12 条）；单测与 APK 由 Actions 执行（沙箱无 Maven 网络）。
- **分支**：`main`，基线 `be0651a`；提交 `3023160` 推送到 `arena/88cf3df2-gself`，Actions run `51554660567` 全绿，产物 `Gself-26.12.24.5.254`（artifact `17755252360`），随后快进 `main`。
- **待真机复核**：`su -c "grep -ihE 'FCM 首次放行|FCM wake' /data/adb/lspd/log/modules_*.log | tail -20"`，连续收多条推送时应每条各有一行，而不是只出现一次。

## 复核：撤回 12-23／12-24 引入的三处猜测（2026-12-24）

- **触发需求**：用户指出 openhands 在乱改，「FCM 的修复应该用之前的命名」，要求全部质疑。逐条复核 `4d65bc9`→`77dd304` 之间的九个提交（`a31e0d3`、`5e60862`、`c4cd46d`、`cfb0d6e`、`0817a4c`、`d184f7e`、`f0d62d1`、`048ec0f`、`b1e7612`）。
- **事实**：本仓的 FCM 线索一直是 `Push.isTrustedFcm`／`BroadcastDecision.AllowFcm`／`installBroadcastHooks`／wakelock tag `FCMXX`；`app/src/main/resources/META-INF/xposed/module.prop` 写明「本仓前身，源头 fcmfix」，`a8da72e` 的 diff 显示旧 namespace 是 `sumicya.fcmself`——**本模块自己就是推送修复**，不存在「与另一个 FCM 修复模块共存」这一层。`PackageFacts.kt` 里的 `com.kooritea.fcmfix`／`io.github.artifical0.fcmfix.coloros`／`io.github.zopulus.ffc` 在仓内没有任何来源（`gh api search/code -f q='artifical0 repo:Sumicya/Gself'` 命中 0 条），是凭空引入的外部包名，还决定了要撤掉本模块三个 Hook 组。
- **另外两处同样缺乏依据**：`Gboard.kt` 的 `installGboardLayoutProbe` 把混淆类名 `ainc` 写死，只对某一版 Gboard 成立；`Passkey.kt` 的 `passkeyClassResolvers` 在 `error` 标签下把同类同签名的所有方法一起挂，绕过「候选唯一才动手」的既有断言。
- **句柄长期持有同样不成立**：`LibXposed/example` 的 `ModuleMain.java` 直接 `hook(...).intercept(...)` 丢弃句柄，`HotReloadingParam.getOldHookHandles()` 说明框架自己保存句柄；`LibXposed/API` 的 `XposedInterface.java` 也没有「句柄被回收即撤 Hook」的要求。
- **变更内容**：删 `app/src/main/kotlin/sumicya/gself/PackageFacts.kt` 的 `FCM_FIX_PACKAGES`／`hasFcmFix`、`XposedMain.kt` 的检测日志（撤回上一轮保留的那行）、`HookPlan.kt` 的两行注释与「Gboard 剪贴板布局」组、`Gboard.kt` 的 `installGboardLayoutProbe`／`gboardLayoutLog`、`Passkey.kt` 的 `passkeyClassResolvers` 与多候选挂载、`HookRuntime.kt` 的 `retainedHooks` 与那句错误注释；保留 `Hook 命中：类#方法` 首命中日志与 `Hook 执行` 异常日志——这两条是「装上了到底有没有被调用」的唯一证据；`HookPlanTest` 回到 system 8 组、Gboard 3 组。
- **验收**：`python3 -m py_compile tools/*.py && python3 tools/check.py && python3 tools/deadcode.py && python3 tools/test_version_source.py && git diff --check` 全部通过（规范问题 0 处、残留 0 处、盲区 12 条）；沙箱无 Maven 仓库网络，`./gradlew test assembleDebug`、`tools/apkcheck.py` 由 Actions 执行。
- **分支**：`main`，基线 `77dd304`；提交 `c6cfb37` 推送到 `arena/88cf3df2-gself`，Actions run `51552378247` 全绿，产物 `Gself-26.12.24.4.252`（artifact `17753088431`），随后快进 `main`。
- **待真机复核**：换包后 `grep -ihE '已安装|已跳过|Hook 命中|包入口' /data/adb/lspd/log/modules_*.log | tail -30`——system_server 应为 8 组、Gboard 为 3 组，且不再出现任何 FCM 修复模块检测行。

## 修复：不再因「另一个 FCM 模块已安装」撤掉自己的 Hook 组（2026-12-24）

- **触发需求**：用户报告「删 so 库之后模块没用了」。先核 12-22 的真机读数（8.240 条目）：system_server 八组全部 `已安装`、通行密钥命中唯一解析器 `odh#a`、FCM 首次放行，说明去掉 `.so` 不是整体失效的原因；再看 12-23 的 `c4cd46d`，它在 `hasFcmFix()` 为真时把「OplusProxyWakeLock 解冻」「Oplus 自启动 FCM 闸门」「Oplus 广播代理」三组直接从计划里过滤掉，并让 AMS 广播 Hook 对 FCM 推送直接 `Ignore`。而 `hasFcmFix()`（`app/src/main/kotlin/sumicya/gself/PackageFacts.kt`）只查包是否**安装**，不查它是否在 LSPosed 里启用、是否作用于同一进程：装了却停用的 FCM 修复模块会让本模块也跟着不干活，日志仍是「八组已安装」少了三组。
- **四问**：顶尖实践还会补什么：共存判据必须区分「已安装」与「确实生效」，拿不到生效证据时应保守地做满自己那份，而不是把功能让给一个可能没启用的模块；原始材料：`c4cd46d`、`cfb0d6e`、`0817a4c` 三个提交的改动、`PackageFacts.kt` 的 `hasFcmFix`、`Broadcast.kt` 的 `isPush && fcmFixPresent -> Ignore`、8.240 真机条目；方法：去掉「按安装状态减组」的分支，检测结果只写日志；外部判据：python 门禁、CI 单测与 APK 体积。
- **变更内容**：`app/src/main/kotlin/sumicya/gself/Broadcast.kt` 去掉 `fcmFixPresent` 参数与 `isPush && fcmFixPresent -> BroadcastDecision.Ignore` 分支，`installBroadcastHooks`／`installAmsFallback`／`installBroadcastTargets` 恢复无参签名；`app/src/main/kotlin/sumicya/gself/HookPlan.kt` 的 `systemServer()` 固定返回 8 组；`app/src/main/kotlin/sumicya/gself/XposedMain.kt` 保留检测，但只记一行「另有 FCM 修复模块已安装：本模块仍装全组；若 FCM 行为异常，先停用其中一个模块」；`app/src/test/kotlin/sumicya/gself/HookPlanTest.kt` 删掉 `fcmFixSkipsOverlappingGroups` 断言（该行为已不存在）。
- **验收**：`python3 -m py_compile tools/*.py && python3 tools/check.py && python3 tools/deadcode.py && python3 tools/test_version_source.py && git diff --check` 全部通过（规范问题 0 处、残留 0 处、盲区 12 条）；沙箱无 Maven 仓库网络，`./gradlew test assembleDebug` 与 `tools/apkcheck.py` 由 Actions 执行。
- **分支**：`main`，基线 `048ec0f`；提交 `b1e7612` 推送到 `arena/88cf3df2-gself`，Actions run `51551381275` 全绿，产物 `Gself-26.12.24.3.250`（artifact `17753437467`），随后快进 `main`。
- **待真机复核**：新包装好后 `grep -ihE '已安装|已跳过|另有 FCM|Hook 命中' /data/adb/lspd/log/modules_*.log | tail -20`，应能看到 8 组安装记录（旧包在装了 FCMFix 的设备上只有 5 组）。

## 诊断：Gboard 剪贴板 UI 适配器计数探针（2026-12-22）

- **触发需求**：10.242 真机日志已显示 `Gboard cursor[5]：count=8`，查询返回 8 条，但 Gboard 剪贴板面板仍只显示 5 条；此前只给查询与配置探针，缺 UI 层探针，导致多轮猜测。
- **四问**：顶尖实践还会补什么：在 UI 适配器入口记录 `getItemCount`／`getCount` 的类名、方法名和返回值，直接判断是适配器截成 5，还是布局只显示 5 行；原始材料：用户 2026-12-22 23:42 的 `Gboard cursor count=8` 日志、`Gboard.kt`、`Dex.kt`、`HookPlan.kt`；方法：增加按方法名扫描 DEX 的能力，挂载 Gboard 内零参数、返回 `int` 的计数方法，记录首次 40 条；外部判据：94 个单测、编译 0 告警、lint 0 error、APK／dex 体积。
- **变更内容**：`Dex.kt` 新增 `findMethodsByName`，并允许 `findMethodsInDex` 在空字符串集下按方法名扫描；`Gboard.kt` 新增 `installGboardUiProbe`，优先匹配类名含 `clipboard`／`adapter` 的 `getItemCount`／`getCount`，最多挂载 40 个，日志格式为 `Gboard UI[类名#方法名]：count=N`；`HookPlan` 增加 `Gboard 剪贴板 UI` 组；`DexScannerTest` 增加按方法名扫描断言；`HookPlanTest` 更新 Gboard 组数量与顺序。
- **验收**：`python3 -m py_compile tools/*.py && python3 tools/check.py --self-check && python3 tools/check.py && python3 tools/deadcode.py && python3 tools/test_version_source.py && git diff --check` 全部通过（规范问题 0 处、残留 0 处、盲区 12 条）；`./gradlew -PversionName=26.12.22.11.243 -PversionCode=243 test assembleDebug` 通过（94 个单测全部通过，编译 0 告警）；`./gradlew :app:lintDebug` 0 error、10 条已知提示；`python3 tools/apkcheck.py` 通过。读数采样 2026-12-22 23:55 +08:00：APK 87,080→88,868 B、dex 65,024→66,808 B、原生 0 B；主码 1,617→1,658 行；测试 93→94；测试文件 16 个；盲区 12 条。
- **分支**：`main`，基线 `6cf02c2`；本轮提交并推送到 `origin/main`，由 Actions 构建 `Gself-26.12.22.11.243`（artifact `17565910099`）。
- **回退**：上一版 `Gself-26.12.22.10.242`（artifact `17562890819`）。
- **待真机复核**：若 `Gboard UI[...]：count=5`，改对应适配器；若 `count=8`，改面板布局／可见行数。

## 诊断：Gboard 查询结果计数与配置旗标实测（2026-12-22）

- **触发需求**：9.241 真机日志显示 Gboard 只走 5 参 `query`，`sortOrder` 已经是 `timestamp DESC limit 100`，说明查询入口已命中；但界面仍只显示 5 条。需要区分是查询结果只有 5 条，还是 UI／配置层截断。
- **四问**：顶尖实践还会补什么：只看输入 SQL 无法判断改写是否生效，必须记录改写后的 `sortOrder` 与 `Cursor.count`；配置 Hook 一直把 `enable_clipboard_query_refactoring` 强制为 `false`，会干扰对照，应先记录旗标实际值并放行；原始材料：用户 2026-12-22 23:21 的 Gboard 日志、`Gboard.kt`、`ClipboardQuery.kt`；方法：增加改写后与结果计数日志，把配置 Hook 改为只观察不修改，再用 10.242 构建复核；外部判据：93 个单测、编译 0 告警、lint 0 error、APK／dex 体积。
- **变更内容**：`Gboard.kt` 增加 `Gboard rewrite[N]` 与 `Gboard cursor[N]：count=` 日志，首次各 8 条；`installGboardConfig` 不再把 `enable_clipboard_entity_extraction`／`enable_clipboard_query_refactoring` 强制为 `false`，改为调用原方法后记录实际返回值；`docs/probe.md` 增加 `rewrite`、`cursor`、`config` 三类日志说明，并解释 `count=5` 与 `count=10` 的分支。
- **验收**：`python3 -m py_compile tools/*.py && python3 tools/check.py --self-check && python3 tools/check.py && python3 tools/deadcode.py && python3 tools/test_version_source.py && git diff --check` 全部通过（规范问题 0 处、残留 0 处、盲区 12 条）；`./gradlew -PversionName=26.12.22.10.242 -PversionCode=242 test assembleDebug` 通过（93 个单测全部通过，编译 0 告警）；`./gradlew :app:lintDebug` 0 error、10 条已知提示；`python3 tools/apkcheck.py` 通过。读数采样 2026-12-22 23:40 +08:00：APK 86,464→87,080 B、dex 64,408→65,024 B、原生 0 B；主码 1,601→1,617 行；测试 93；测试文件 16 个；盲区 12 条。
- **分支**：`main`，基线 `1d3b855`；本轮提交并推送到 `origin/main`，由 Actions 构建 `Gself-26.12.22.10.242`（artifact `17562890819`）。
- **回退**：上一版 `Gself-26.12.22.9.241`（artifact `17561080299`）。
- **待真机复核**：若 `cursor count` 为 10 而界面仍 5 条，下一轮改 UI／配置层；若 `cursor count` 为 5，下一轮查 Gboard 存储裁剪。

## 修正：Gboard 查询重载覆盖与通行密钥命中日志（2026-12-22）

- **触发需求**：真机 8.240 已显示 Gboard 两个 Hook 安装成功，但复制 10 条后列表仍只有 5 条；通行密钥真实场景较少，需要一条命中日志确认流程进入 Hook。
- **四问**：顶尖实践还会补什么：Gboard 可能走 5 参 `query`、6 参 `query(..., CancellationSignal)` 或 4 参 `query(..., Bundle, CancellationSignal)`，只挂 5 参会漏掉后两者；Bundle 路径的 `QUERY_ARG_SQL_LIMIT`／`QUERY_ARG_LIMIT` 也要移除；诊断日志只记查询形状，不记剪贴板内容；原始材料：用户 2026-12-22 22:51 的 Gboard 日志、`Gboard.kt`、`ClipboardQuery.kt`、`Passkey.kt`；方法：补齐三种重载、Bundle 限额键、首次查询与配置旗标日志，再用 9.241 构建复核；外部判据：93 个单测、编译 0 告警、lint 0 error、APK／dex 体积。
- **变更内容**：`installGboardQuery` 改为匹配并挂载 5 参、6 参与 Bundle 4 参三种 `query` 重载，任一重载命中即改写；`ClipboardQuery.kt` 新增纯函数 `rewriteClipboardQuery` 与 `ClipboardQueryRewrite`，统一处理 selectionArgs、sortOrder 与显式 limit；`Gboard.kt` 新增 `rewriteClipboardQueryBundle`，移除 `android:query-arg-sql-limit` 与 `android:query-arg-limit`；新增 `Gboard query[N]` 首次 8 条查询形状日志、`Gboard config：旗标 -> false` 日志，以及 `通行密钥解析器首次命中` 日志；`GboardTest` 增加显式 limit 断言；`docs/probe.md` 增加 Gboard 查询形状抓取与通行密钥测试场景。
- **验收**：`python3 -m py_compile tools/*.py && python3 tools/check.py --self-check && python3 tools/check.py && python3 tools/deadcode.py && python3 tools/test_version_source.py && git diff --check` 全部通过（规范问题 0 处、残留 0 处、盲区 12 条）；`./gradlew -PversionName=26.12.22.9.241 -PversionCode=241 test assembleDebug` 通过（93 个单测全部通过，编译 0 告警）；`./gradlew :app:lintDebug` 0 error、10 条已知提示；`python3 tools/apkcheck.py` 通过。读数采样 2026-12-22 23:05 +08:00：APK 83,868→86,464 B、dex 61,812→64,408 B、原生 0 B；主码 1,487→1,601 行；测试 92→93；测试文件 16 个；盲区 12 条。
- **分支**：`main`，基线 `fc17d68`；本轮提交并推送到 `origin/main`，由 Actions 构建 `Gself-26.12.22.9.241`（artifact `17561080299`）。
- **回退**：上一版 `Gself-26.12.22.8.240`（artifact `17556966307`）。

## 修正：可选组跳过日志、通行密钥候选回退与 DEX 去重（2026-12-22）

- **触发需求**：真机日志显示 system_server 八组都报 `已安装`，但 Hans 策略查询实际走了跳过分支；GMS 通行密钥组报 `Hook 组失败` 但原因缺失；Gboard 入口记录缺失。按日志逐项修，不把跳过写成安装成功。
- **四问**：顶尖实践还会补什么：可选组需要独立的 `已跳过` 语义；错误日志必须带异常类型与消息；通行密钥候选要在 GMS 字符串变化时按更宽松但仍唯一的集合回退；DEX 扫描器要按字符串值匹配并跨 dex／split 去重，避免重复候选把唯一断言顶掉；原始材料：用户 2026-12-22 22:07 的 `modules_*.log`、`HookRuntime.kt`、`OplusHooks.kt`、`Passkey.kt`、`Dex.kt`、`ModuleLog.kt`；方法：先复现日志语义，再补候选回退、去重、异常详情与入口日志，最后用 8.240 构建复核；外部判据：92 个单测、编译 0 告警、lint 0 error、APK／dex 体积。
- **变更内容**：新增 `HookSkipped`，`HookRuntime.install` 捕获后记录 `已跳过：组名（原因）`，不再把 Hans 策略查询的跳过写成 `已安装`；`bootError` 把 `error.toString()` 写进日志正文，`XposedMain` 增加 `包入口：包名`，通行密钥增加候选集合、解析器类名／方法名、origin 构造器数量三类诊断；`Passkey.kt` 增加 `PASSKEY_ALT`（allowlist+cert）与 `PASSKEY_ERROR`（仅错误串）回退，顺序为 primary→alt→fallback→error，命中即停并保持唯一断言；`Dex.kt` 的候选结果按 `DexMethodRef` 去重，`const-string` 改为按字符串值匹配，兼容重复字符串表；`DexScannerTest` 增加重复 dex 去重、缺少 `apps` 串、仅错误串三条断言；`docs/probe.md` 增加 `包入口` 与 `已跳过` 记录说明，grep 模式同步加入 `已跳过：`。
- **验收**：`python3 -m py_compile tools/*.py && python3 tools/check.py --self-check && python3 tools/check.py && python3 tools/deadcode.py && python3 tools/test_version_source.py && git diff --check` 全部通过（规范问题 0 处、残留 0 处、盲区 12 条）；`./gradlew -PversionName=26.12.22.8.240 -PversionCode=240 test assembleDebug` 通过（92 个单测全部通过，编译 0 告警）；`./gradlew :app:lintDebug` 0 error、10 条已知提示；`python3 tools/apkcheck.py` 通过。读数采样 2026-12-22 22:30 +08:00：APK 82,952→83,868 B、dex 60,896→61,812 B、原生 0 B；主码 1,460→1,487 行；测试 89→92；测试文件 16 个；盲区 12 条。
- **分支**：`main`，基线 `d5b9782`；本轮提交并推送到 `origin/main`，由 Actions 构建 `Gself-26.12.22.8.240`（artifact `17556966307`）。
- **回退**：上一版 `Gself-26.12.22.7.239`（artifact `17553601157`）。
- **真机复核（8.240）**：system_server 八组中 Hans 策略查询显示 `已跳过`；GMS 通行密钥 `error=1` 命中唯一解析器 `odh#a`，origin 构造器 1 个，Hook 安装成功；FCM 首次放行记录出现；Gboard 待打开键盘后复核。

## 补记：SQL 括号标识符、非致命捕获测试与测试告警（2026-12-22）

- **触发需求**：自查继续向下，补 SQLite 括号标识符边界、非致命捕获的直接测试，并清掉测试源码里的 6 条 `UNCHECKED_CAST` 编译告警。
- **四问**：顶尖实践还会补什么：Gboard 的 selection 可能用 `[identifier]` 引用列名，`[timestamp]` 与 `[LIMIT]` 不应被当成真实列名或关键字；`runCatchingNonFatal` 需要一条普通异常断言，防止以后误改成吞掉一切；Google 应用 ID 集合应排除缺失包的负 UID；原始材料：`Sql.kt`、`GboardTest`、`HookRuntimeTest`、`PackageFacts.kt`、`./gradlew :app:compileDebugKotlin --warning-mode all`；方法：先补失败断言，再改 tokenizer 与集合过滤，最后用 6.239 构建复核；外部判据：89 个单测、测试编译 0 告警、lint 0 error、APK／dex 体积。
- **变更内容**：`Sql.kt` 增加 `[identifier]` 跳过逻辑，`tokenizeSql` 不再把括号内的 `timestamp` 或 `LIMIT` 暴露给下游；`PackageFacts.googleAppIds` 对 `packageUid` 结果加 `takeIf { it >= 0 }`，缺失包不再贡献 `-1`；`HookRuntimeTest` 增加 `runCatchingNonFatal` 普通异常返回 `Result.failure` 的断言；`GboardTest` 增加括号标识符两条断言，并在类上 `@Suppress("UNCHECKED_CAST")` 清掉测试源码的 6 条编译告警。
- **验收**：`python3 -m py_compile tools/*.py && python3 tools/check.py --self-check && python3 tools/check.py && python3 tools/deadcode.py && python3 tools/test_version_source.py && git diff --check` 全部通过（规范问题 0 处、残留 0 处、盲区 12 条）；本地预检 `./gradlew -PversionName=26.12.22.6.239 -PversionCode=239 test assembleDebug` 通过（89 个单测全部通过，测试编译 0 告警）；Actions 产物为 `Gself-26.12.22.7.239`，下载后 `tools/apkcheck.py` 复核通过；`./gradlew :app:lintDebug` 0 error、10 条已知提示；`python3 tools/apkcheck.py` 通过。读数采样 2026-12-22 20:10 +08:00：APK 82,868→82,952 B、dex 60,812→60,896 B、原生 0 B；主码 1,450→1,460 行；测试 86→89；测试文件 16 个；盲区 12 条。
- **分支**：`main`，基线 `c2fc872`；本轮提交并推送到 `origin/main`，由 Actions 构建 `Gself-26.12.22.7.239`（artifact `17553601157`）。
- **回退**：上一版 `Gself-26.12.22.6.238`（artifact `17553556159`）。

## 自查：编译告警、DEX 扫描器边界、文档与 APK 预算（2026-12-22）

- **触发需求**：用户要求主动自查，不等逐项指出。检查范围：Kotlin 编译告警、Android lint、DEX 扫描器边界、Hook 计划顺序、APK 元数据与体积预算、README／probe／盲区／模块注释的措辞与时效。
- **四问**：顶尖实践还会补什么：编译告警清零、反射读取只吞普通异常、DEX 扫描器对空字符串集与重复路径有明确边界、Hook 安装顺序有测试锁定、APK 检查覆盖 Xposed 元数据三件套并用更紧的预算挡住体积回退；原始材料：基线 `cb7c30a2e8f144c41b3e572ae705c28100c79a3b`、`./gradlew :app:compileDebugKotlin --warning-mode all`、`./gradlew :app:lintDebug`、`tools/apkcheck.py`、`docs/probe.md`、`tools/blindspots.json`；方法：先跑编译与 lint 收集真实告警，再逐项修代码、补测试、收紧预算，最后用同一版本参数构建对比；外部判据：86 个单测、lint 0 error、APK／dex 体积、热路径分配、中文字符串集合。
- **变更内容**：`ClipboardQuery.kt` 的 `String[]` 强转加 `@Suppress("UNCHECKED_CAST")`，`PackageFacts.kt` 的 `Bundle.get` 改为 `getString`，编译告警清零；新增 `runCatchingNonFatal`，反射字段读取、广播入口探测、系统 Context 解析与 Hook 回滚只吞普通异常，`VirtualMachineError`／`ThreadDeath` 继续上抛；`Dex.kt` 对空 `requiredStrings` 返回空、对重复 APK 路径去重、`classes*.dex` 正则提为常量、`ZipFile`／DEX 解析改为非致命捕获，并补 DEX 头偏移与 MUTF-8 注释；`XposedMain` 对非 GMS／Gboard 包直接返回，拆分 APK 路径过滤空白；`HookPlanTest` 增加 system_server 八组顺序与 Gboard 查询先于配置的断言，`CachedInt` 测试移到 `PackageFactsTest`；`tools/apkcheck.py` 增加 `java_init.list`／`module.prop`／`scope.list` 三件套断言，体积预算从 APK 700,000／dex 250,000／原生 400,000 收紧到 150,000／100,000／0；`docs/probe.md`、`tools/blindspots.json`、`module.prop`、`AndroidManifest.xml` 与 `.gitignore` 改写否定措辞与过期路径，工作流 APK 核验步骤改称「入口类／元数据／许可／图标／体积」，盲区新增 `Dex.kt` 条目（12 条）。
- **验收**：`python3 -m py_compile tools/*.py && python3 tools/check.py --self-check && python3 tools/check.py && python3 tools/deadcode.py && python3 tools/test_version_source.py && git diff --check` 全部通过（规范问题 0 处、残留 0 处、盲区 12 条）；`./gradlew -PversionName=26.12.22.6.238 -PversionCode=238 test assembleDebug` 通过（86 个单测全部通过）；`./gradlew :app:compileDebugKotlin --warning-mode all` 0 条告警；`./gradlew :app:lintDebug` 0 error、10 条已知提示（targetSdk 36、私有 API 反射、Gradle／AGP 新版本、monochrome 已移除、dataExtractionRules、v26 资源目录）；`python3 tools/apkcheck.py` 通过。读数采样 2026-12-22 19:50 +08:00：APK 82,356→82,868 B、dex 60,292→60,812 B、原生 0→0 B；热路径 320,000 次判据分配 224→224 B、阳性对照 2,264,568 B；中文字符串字面量 43→43 个，8 条错误文案改为肯定式表述。APK 增加的 512 B 来自非致命捕获、路径去重、`classes*.dex` 常量与错误文案，预算仍保留约 45% 余量。
- **规模**：主码 1,425→1,450 行，文件 21 个；测试 80→86，测试文件 16 个；盲区 11→12 条。
- **分支**：`main`，基线 `cb7c30a2e8f144c41b3e572ae705c28100c79a3b`；本轮提交并推送到 `origin/main`。
- **待真机确认**：DEX 扫描器的真实 GMS／Gboard 输入仍需目标设备验证；候选数不为 1 时该组跳过，其余 Hook 继续。回退包仍是 `Gself-26.12.22.5.237`（artifact `17539521927`）。

## 重写：去掉 DexKit 原生库，改用内置 DEX 扫描器（2026-12-22）

- **触发需求**：用户指出包体积没有大变，认为上一轮重构不激进。上一轮 APK 501,280 B 中 `lib/arm64-v8a/libdexkit.so` 占 381,024 B（76%），Kotlin 代码只占 dex 88,736 B；DexKit 只用于按字符串找两个方法，却把整包体积锁在 500 KB。
- **四问**：顶尖实践还会补什么：只按字符串与方法签名定位时，原生库不是必需；把 DEX 头、字符串表、类型表、proto 表、method 表、class_data 与 code_item 读出来，按 `const-string`/`const-string/jumbo` 找目标字符串，再用唯一候选断言拒绝猜测；原始材料：`Sumicya/selfs/GLOBAL.md`@3ad5b85010998da66feea6cd4f25cae8793a37d8（19,258 B，2026-12-22 19:02 +08:00 复核）、基线 `bb4703b7be482ed4d218de08a646221eb334315f`、DexKit 2.2.0 AAR 的 `jni/arm64-v8a/libdexkit.so`（381,024 B）、`tools/apkcheck.py`；方法：用 `d8` 生成 1,380 B 的测试 DEX（`test.Resolver.resolve` 与 `test.Resolver.readConfig`），先让扫描器在 JVM 单测里通过，再删依赖并构建对比；外部判据：仓库门禁、80 个单测、APK/dex/原生体积、热路径分配、中文字符串集合。
- **变更内容**：新增 `Dex.kt`，纯 Kotlin 解析 DEX 头、字符串表、类型表、proto 表、method 表、`class_data_item` 与 `code_item`，扫描 `const-string`（0x1A）与 `const-string/jumbo`（0x1B），按 `requiredStrings` 与调用方给的签名谓词筛方法；`findMethods` 接收 base APK 与 `splitSourceDirs`，逐个 `classes*.dex` 读取，先做 ASCII 字节预筛，再解析；`resolveMethod` 用类名、方法名与参数描述符反射取方法。`Passkey.kt` 改为 `findMethods(apkPaths, PASSKEY_PRIMARY/FALLBACK, PASSKEY_SIGNATURE)` + `preferPrimaryDexCandidates` + 唯一候选断言，去掉 `DexKitBridge`/`MethodMatcher`；`Gboard.kt` 的 `installGboardConfig(apkPaths)` 改为按 `"Invalid flag: "` 与 `Ljava/lang/Object;` 返回类型找 `readConfig`；`HookPlan.packageGroups` 改为接收 `apkPaths`，`XposedMain` 传入 `sourceDir` 与 `splitSourceDirs`。删除 `DexKit.kt`、`gradle/libs.versions.toml` 的 `dexkit`、`app/build.gradle.kts` 的依赖与 `abiFilters`、proguard 的 DexKit 注释；`tools/apkcheck.py` 把原生库改为可选（存在时仍必须 `ZIP_STORED` 且只 arm64-v8a），`tools/blindspots.json` 改称“内置 DEX 扫描器”。新增 `DexScannerTest` 与 `app/src/test/resources/passkey-test.dex`（1,380 B）。
- **验收**：`python3 -m py_compile tools/*.py && python3 tools/check.py --self-check && python3 tools/check.py && python3 tools/deadcode.py && python3 tools/test_version_source.py && git diff --check` 全部通过（规范问题 0 处、残留 0 处、盲区 11 条）；`./gradlew -PversionName=26.12.22.5.237 -PversionCode=237 test assembleDebug` 通过（80 个单测、0 失败）；`python3 tools/apkcheck.py` 通过。读数采样 2026-12-22 19:02 +08:00：APK 501,280→82,356 B（-83.6%）、dex 88,736→60,292 B、原生 381,024→0 B（`python3 tools/apkcheck.py`）；热路径 320,000 次判据分配 224→224 B、阳性对照 2,264,568 B（`./gradlew :app:testDebugUnitTest --tests '*HotPathTest*' --rerun-tasks`）；中文字符串字面量 43→43 个且集合相同。体积下降来自删掉 381,024 B 的 `libdexkit.so` 与其 Kotlin API，纯 Kotlin 扫描器增加的代码远小于被删部分。
- **规模**：主码 1,187→1,425 行，文件 21 个（删 `DexKit.kt`、加 `Dex.kt`）；测试 78→80（新增 `DexScannerTest` 两个用例，`HookPlanTest` 跟随 `apkPaths` 参数更新）。
- **分支**：`main`，基线 `bb4703b7be482ed4d218de08a646221eb334315f`；本轮提交并推送到 `origin/main`。
- **待真机确认**：测试 DEX 只证明解析器与反射路径可用；真实 GMS/Gboard 的 DEX 版本、拆分 APK 与字符串形态仍需目标设备验证。候选数不为 1 时安装器会记录“候选数为 N，拒绝猜测”并跳过该组，其余 Hook 不受影响；回退包仍是 `Gself-26.12.22.4.236`（artifact `17536824266`）。

## 重写：Hook 计划、包事实与广播决策全量重排（2026-12-22）

- **触发需求**：用户要求重写全部 Hook，允许改变判定语义，失败时自行回退旧包。上一版仍有五处职责混合：`XposedMain` 直接列安装顺序、`OplusRuntime` 同时管包缓存与解冻、`Broadcast` 同时算信任与改 Intent、`NotifKeep`/`Passkey` 把纯判据放在安装器里、`Sql` 用字符状态机而不是词法单元。
- **四问**：顶尖实践还会补什么：安装顺序变成可检查的数据、包查询与解冻分离、广播先决策再改 Intent、纯判据可脱离 Xposed 测试、SQL 先词法再子句；原始材料：`Sumicya/selfs/GLOBAL.md`@3ad5b85010998da66feea6cd4f25cae8793a37d8（19,258 B，2026-12-22 18:44 +08:00 复核）、基线 `583c0e69bb2794d5c003625832f39b84e8a3a8ac`；方法：先列全部安装点与调用点，再按「计划 / 日志 / 包事实 / 决策 / 安装」分层重排，最后用同一版本参数构建对比；外部判据：仓库门禁、78 个单测、APK 体积、热路径分配、中文字符串集合。
- **变更内容**：新增 `HookPlan.kt`，用 `HookGroup` 声明 system_server 8 组与包级 2 组，`XposedMain` 只调 `installAll`，安装顺序与原实现一致；新增 `ModuleLog.kt`，把 `bootLog`/`bootError`/`eventLog` 从 `HookRuntime` 移出；新增 `PackageFacts.kt`，集中系统 Context、UID/Google appId/电池开关缓存与失效，新增 `CachedInt`，`OplusRuntime` 只留 wake lock 与 unfreeze；`BroadcastPolicy.kt` 新增 `BroadcastDecision`（`Ignore`/`AllowFcm`/`ClearGoogleRestriction`）与 `decideBroadcast`，`Broadcast.kt` 只做入口探测、决策应用、去重与日志；新增 `NotifPolicy.kt` 与 `PasskeyPolicy.kt`，纯判据从安装器移出，新增 `shouldKeepNotification`；`Sql.kt` 从字符状态机改为词法单元（`WORD`/`OPERATOR`/`PLACEHOLDER`/`NUMBER`/`PUNCTUATION`），引号与注释在词法阶段跳过，`ClipboardQuery.kt` 用 token 位置计算占位符序号。本轮以结构重写为主，判定语义保持不变；剪贴板的通用 `LIMIT` 与时间下限解析改由词法单元实现。
- **验收**：`python3 -m py_compile tools/*.py && python3 tools/check.py --self-check && python3 tools/check.py && python3 tools/deadcode.py && python3 tools/test_version_source.py && git diff --check` 全部通过（规范问题 0 处、残留 0 处、盲区 11 条）；`./gradlew -PversionName=26.12.22.4.236 -PversionCode=236 test assembleDebug` 通过（78 个单测、0 失败）；`python3 tools/apkcheck.py` 通过。读数采样 2026-12-22 18:44 +08:00：主码 1,118→1,187 行（`wc -l app/src/main/kotlin/sumicya/gself/*.kt`）；APK 501,280→501,280 B、dex 86,320→88,736 B、原生 381,024→381,024 B（`python3 tools/apkcheck.py`）；热路径 320,000 次判据分配 224→224 B、阳性对照 2,264,568 B（`./gradlew :app:testDebugUnitTest --tests '*HotPathTest*' --rerun-tasks`）；中文字符串字面量 43→43 个且集合相同。dex 增加的 2,416 B 来自计划表、决策类型与词法单元，APK 总量与热路径未变。
- **规模**：主码 1,118→1,187，文件 16→21；测试 70→78（新增 `BroadcastDecisionTest`、`HookPlanTest`，并在 `GboardTest`、`NotifKeepTest` 各补 1 个用例，旧断言未改）。
- **分支**：`main`，基线 `583c0e69bb2794d5c003625832f39b84e8a3a8ac`；本轮提交并推送到 `origin/main`。

## 功能：Gboard 剪贴板去掉任意 LIMIT 与时间下限（2026-12-22）

- **触发需求**：真机反馈剪贴板仍受复制条数与时间窗限制。旧实现只识别字面量 `timestamp >= ?` 和 `timestamp DESC limit 5`；大小写、空格、`LIMIT 20`、`OFFSET`、`timestamp > ?`、`BETWEEN` 都会漏掉，Gboard 换查询后限制仍在。
- **四问**：顶尖实践还会补什么：按 SQL 子句而不是整串字面量判断，引号与注释内的文本不参与；原始材料：`Sumicya/selfs/GLOBAL.md`@3ad5b85010998da66feea6cd4f25cae8793a37d8（19,258 B，2026-12-22 18:34 +08:00 复核）、基线 `355b020bf1caa637a8164efe5d7cac53d9918c7f`、`GboardTest.kt` 现有 14 个边界用例；方法：把扫描器独立成 `Sql.kt`，在可执行 SQL 上解析 `LIMIT` 与 `timestamp` 比较符，再补 6 个反例测试；外部判据：70 个单测、APK 体积、热路径分配、中文字符串集合。
- **变更内容**：`ClipboardQuery.kt` 重写为子句级判据。`stripLimitClause` 在引号/注释之外按大小写不敏感找到 `LIMIT` 并截断整段（含 `OFFSET`），不再依赖数字 `5`；`relaxTimestampLowerBound` 解析 `timestamp` 后的 `>=`、`>`、`BETWEEN`，只把对应 `?` 参数替换为 SQLite 最小整数 `-9223372036854775808`，其他参数原样保留；新增 `Sql.kt` 承载引号/注释状态机、`sqlCodeMask`、占位符计数与大小写不敏感 token 查找；`Gboard.kt` 仍只负责安装。
- **验收**：`python3 -m py_compile tools/*.py && python3 tools/check.py --self-check && python3 tools/check.py && python3 tools/deadcode.py && python3 tools/test_version_source.py && git diff --check` 全部通过（规范问题 0 处、残留 0 处、盲区 11 条）；`./gradlew -PversionName=26.12.22.3.235 -PversionCode=235 test assembleDebug` 通过（70 个单测、0 失败）；`python3 tools/apkcheck.py` 通过。读数采样 2026-12-22 18:34 +08:00：主码 1,075→1,118 行（`wc -l app/src/main/kotlin/sumicya/gself/*.kt`）；APK 501,280→501,280 B、dex 85,296→86,320 B、原生 381,024→381,024 B（`python3 tools/apkcheck.py`）；热路径 320,000 次判据分配 224→224 B、阳性对照 2,264,568 B（`./gradlew :app:testDebugUnitTest --tests '*HotPathTest*' --rerun-tasks`）；中文字符串字面量 43→43 个且集合相同。dex 增加的 1,024 B 换来任意 `LIMIT`/时间比较符解析，APK 总量与热路径未变。
- **规模**：`ClipboardQuery.kt` 102→58 + `Sql.kt` 87；主码 1,075→1,118，文件 15→16；测试 64→70（新增 6 个反例，未改旧断言）。
- **分支**：`main`，基线 `355b020bf1caa637a8164efe5d7cac53d9918c7f`；本轮提交并推送到 `origin/main`。

## 重构：分离策略与副作用，合并 SQL 扫描器（2026-12-22）

- **触发需求**：上一轮把文件按运行时/Hook 拆分后，仍有三个文件把纯判据和安装副作用混在一起：`Gboard.kt` 同时放剪贴板 Hook 与 SQL 改写，且 `sqlTokenIndexOutsideQuotes`、`sqlPlaceholderCount` 各写一份引号/注释状态机；`Broadcast.kt` 同时放广播安装、去重状态与 FCM 信任判定；`OplusHooks.kt` 同时放六组安装与四个纯选择器。要求继续拆分，不改任何 Hook 判定与日志。
- **四问**：顶尖实践还会补什么：让纯判据可以脱离 Xposed 单独测试、让安装文件只负责挂载；原始材料：`Sumicya/selfs/GLOBAL.md`@3ad5b85010998da66feea6cd4f25cae8793a37d8（19,258 B，2026-12-22 18:15 +08:00 复核）与上一轮提交 `afb777617a95c7548f4cfbb83a264a745bdb8c5b`；方法：按「策略 / 运行时 / 安装」三层重新分文件，SQL 扫描器合并为一个状态机，再用同一版本参数构建对比；外部判据：仓库门禁、64 个单测、APK 体积、热路径分配、中文字符串集合。
- **变更内容**：新增 `ClipboardQuery.kt`（`rewriteClipboardQueryArgs` 与共享 `scanSql`），`Gboard.kt` 只留两个安装器；新增 `BroadcastPolicy.kt`（去重、入口计数、`trustedFcmArguments`），`Broadcast.kt` 只留探测、回退与挂载；新增 `OplusPolicy.kt`（`selectUnfreezeMethod`、`selectGoogleRestrictionChecks`、防火墙判据），`OplusHooks.kt` 只留六组安装。`PROCESS_RECORD` 与 `FIREWALL_REJECT` 改为同包 `internal`，避免两份常量。
- **验收**：`python3 -m py_compile tools/*.py && python3 tools/check.py --self-check && python3 tools/check.py && python3 tools/deadcode.py && python3 tools/test_version_source.py && git diff --check` 全部通过（规范问题 0 处、残留 0 处、盲区 11 条）；`./gradlew -PversionName=26.12.22.2.234 -PversionCode=234 test assembleDebug` 通过（64 个单测、0 失败）；`python3 tools/apkcheck.py` 通过。读数采样 2026-12-22 18:15 +08:00：主码 1,074→1,075 行（`wc -l app/src/main/kotlin/sumicya/gself/*.kt`）；APK 501,280→501,280 B、dex 85,284→85,296 B、原生 381,024→381,024 B（`python3 tools/apkcheck.py`）；热路径 320,000 次判据分配 224→224 B、阳性对照 2,264,568 B（`./gradlew :app:testDebugUnitTest --tests '*HotPathTest*' --rerun-tasks`）；中文字符串字面量 43→43 个且集合相同。dex 增加的 12 B 来自三个新文件的类头，热路径与 APK 总量未变。
- **复算字符串**（修正上一轮正则：字符字面量 `'"'` 会被旧正则当成字符串开头，故排除换行）：
  ```sh
  python3 - <<'PY'
  import re, glob, subprocess, collections as c
  f=lambda t:[s for s in re.findall(r'"((?:[^"\\\n]|\\.)*)"',t) if re.search('[\u4e00-\u9fff]',s)]
  o=''.join(subprocess.check_output(['git','show','120e3e0:'+p]).decode() for p in subprocess.check_output(['git','ls-tree','-r','--name-only','120e3e0','app/src/main/kotlin']).decode().split())
  n=''.join(open(p).read() for p in glob.glob('app/src/main/kotlin/sumicya/gself/*.kt'))
  print(c.Counter(f(o))-c.Counter(f(n)), c.Counter(f(n))-c.Counter(f(o)))
  PY
  ```
- **规模**：`Gboard.kt` 156→48 + `ClipboardQuery.kt` 102、`Broadcast.kt` 172→123 + `BroadcastPolicy.kt` 53、`OplusHooks.kt` 164→129 + `OplusPolicy.kt` 38；主码 1,074→1,075，文件 12→15。上一轮 `afb7776` 已推送，CI 产物 `Gself-26.12.22.1.233`（253,030 B）可直接安装；本轮提交后再次推送，触发新的构建。
- **分支**：`main`，基线 `afb777617a95c7548f4cfbb83a264a745bdb8c5b`；本轮提交并推送到 `origin/main`。

## 重构：按职责拆分主码，统一反射读取与安装回滚（2026-12-22）

- **触发需求**：主码 10 个文件、1,048 行里职责混杂：`Oplus.kt` 306 行同时放运行时 UID/开关缓存、反射解冻与六组 ColorOS Hook 安装；反射取值和失败回滚在 `PasskeyHook`、`PushWake.kt` 各写一份；`Gms.kt`、`PushWake.kt` 的文件名与内容不符；各安装入口有的收 `HookRuntime` 参数、有的是扩展函数。要求只重写代码结构，不改变 Hook 判定、日志文本、安装顺序、失败隔离与回滚语义。
- **四问**：顶尖实践还会补什么：把安装失败回滚收敛为单一事务、把反射读取收敛为单一入口、让文件职责与名称一致；原始材料：`Sumicya/selfs/GLOBAL.md`@3ad5b85010998da66feea6cd4f25cae8793a37d8（19,258 B，2026-12-22 13:50 +08:00 读取全文）与基线 `Sumicya/Gself`@120e3e01e329a76d71016f840b49d06a47f2d0ae；方法：先按职责列出旧文件与调用点，再用共享读取/回滚入口消除重复，最后用同一源码基线 worktree 与改后工作树各构建一次对比；外部判据：仓库门禁命令、64 个单测、APK 结构与体积检查、热路径分配计数、中文字符串字面量集合一致。
- **变更内容**：`Hook.kt` 改为 `HookRuntime.kt`，新增 `value`/`intValue`/`parameterNames` 共享读取入口，并用 `HookBatch` 与 `transaction` 收敛整组安装失败回滚，`hookAll` 复用同一回滚且不再返回无人使用的句柄；`Oplus.kt` 拆为 `OplusRuntime.kt`（上下文、UID 与电池开关缓存、解冻调用）和 `OplusHooks.kt`（六组安装与纯选择器），`proxyWakeLock`、`unfreezeMethod` 等状态收进 `OplusRuntime`，安装器改走 `registerWakeLock`/`registerUnfreezeMethod`；`PushWake.kt` 改为 `Broadcast.kt`，把广播入口探测、AMS 回退、目标安装拆成私有扩展，`trustedFcmArguments` 改用共享反射读取；`Gms.kt` 改为 `Passkey.kt`，DexKit 载入与候选优先级移到 `DexKit.kt`；`GboardHooks` 对象改为 `installGboardQuery`/`installGboardConfig` 扩展，`NotifKeep` 改用 `parameterNames`，所有安装入口统一为 `HookRuntime` 扩展；`tools/blindspots.json` 跟随改名更新路径；README 按 §8 压到 30 行以内，功能表与设计说明移出，安装命令与细节留在 `docs/probe.md`（95→98 行）。
- **验收**：`python3 -m py_compile tools/*.py && python3 tools/check.py --self-check && python3 tools/check.py && python3 tools/deadcode.py && python3 tools/test_version_source.py && git diff --check` 全部通过（规范问题 0 处、残留 0 处、号源 11 项）；`./gradlew -PversionName=26.12.22.1.999 -PversionCode=999 test assembleDebug` 通过（64 个单测、0 失败）；`python3 tools/apkcheck.py app/build/outputs/apk/debug/app-debug.apk` 通过。读数采样 2026-12-22 13:44–13:50 +08:00，基线 `120e3e01e329a76d71016f840b49d06a47f2d0ae`：主码 1,048→1,074 行（`wc -l app/src/main/kotlin/sumicya/gself/*.kt`；改前按 `git show 120e3e0:app/src/main/kotlin/sumicya/gself/<旧文件>.kt | wc -l` 逐份相加）；README 55→29 行（`wc -l README.md`）；APK 501,280→501,280 B、dex 85,384→85,284 B、原生 381,024→381,024 B（`python3 tools/apkcheck.py`，基线在 `120e3e0` worktree 用同一版本参数构建）；热路径 320,000 次纯判据分配 224→224 B、阳性对照 2,264,568 B（`./gradlew :app:testDebugUnitTest --tests '*HotPathTest*' --rerun-tasks`）；中文字符串字面量 43→43 个且多重集合相同（下段命令输出两个空 Counter）。这些数字证明：结构重写没有增加包体或热路径分配，日志与错误文本未变。
- **复算字符串**：
  ```sh
  python3 - <<'PY'
  import re, glob, subprocess, collections as c
  f=lambda t:[s for s in re.findall(r'"((?:[^"\\]|\\.)*)"',t) if re.search('[\u4e00-\u9fff]',s)]
  o=''.join(subprocess.check_output(['git','show','120e3e0:'+p]).decode() for p in subprocess.check_output(['git','ls-tree','-r','--name-only','120e3e0','app/src/main/kotlin']).decode().split())
  n=''.join(open(p).read() for p in glob.glob('app/src/main/kotlin/sumicya/gself/*.kt'))
  print(c.Counter(f(o))-c.Counter(f(n)), c.Counter(f(n))-c.Counter(f(o)))
  PY
  ```
- **规模**：只动 Kotlin 结构、README 与盲区路径，不改 Hook 判定、号源算法与工作流。行数（`wc -l`）：`Hook.kt` 94→`HookRuntime.kt` 122、`Gms.kt` 84→`Passkey.kt` 68 + `DexKit.kt` 15、`PushWake.kt` 183→`Broadcast.kt` 172、`Oplus.kt` 306→`OplusRuntime.kt` 156 + `OplusHooks.kt` 164、`Gboard.kt` 158→156、`NotifKeep.kt` 54→52；主码合计 1,048→1,074（+26，换来拆文件后的单一职责与统一回滚，热路径分配与 dex 均未上升）；`README.md` 55→29、`docs/probe.md` 95→98（补回安装命令）。本轮只改源码与文档，未推送、未触发 CI，因此不出新版本号。
- **分支**：本轮在 `main` 上直接修改，未创建分支、未推送；恢复点为基线提交 `120e3e01e329a76d71016f840b49d06a47f2d0ae`。

## 对齐 2026-12-21 规范：号源说明改引 §6、撤附录 A 齐读门禁、合并用户区间常量（2026-12-21）

- **触发需求**：`Sumicya/selfs/GLOBAL.md` 生效提交 `9f58b1cc643bd60db09539e1b4f18e3e59b681ca`（`wc -c` 19,099 B，采样 2026-12-21 21:20 +0800）把当日号算法写进 §6、删掉 §7 的六仓授权。本仓四处口径仍停在旧版本：`tools/version_source.py` 开篇按不存在的 §13 说「第四段由去版本号后的内容决定」；`tools/cleanup.py` 判据四注释说总序号与 run_number 不再相等，并把裁决指向已删除的 `tools/version.py`；`tools/check.py` 的 `read_proof()` 要求每个变更条目齐读附录 A 十份上游，与 §2「按需读取，不要求每轮齐读」和 §8「禁止过程表」冲突；`Push.kt` 与 `Oplus.kt` 各自定义一份 100000。
- **变更内容**：号源模块开篇按 §6 重述（当日号读最新未过期产物名，与它同日加 1、跨日归 1；去号哈希只决定这一轮是否出包；第五段恒为本次 run_number）；清理脚本判据四只留「名字总序号不得超过来源 run 的 run_number」这一必要条件，改写注释与无合规产物时的过渡分支说明；`tools/check.py` 删掉 `read_proof()` 与 `REQUIRED_READS`，改为核 CHANGELOG 的 §8 禁用词（待办标记）；用户区间常量合并为 `Push.kt` 的 `internal const val ANDROID_USER_RANGE`，`Oplus.kt` 三处引用改用它。
- **验收**：`python3 -m py_compile tools/*.py && python3 tools/check.py --self-check && python3 tools/check.py && python3 tools/deadcode.py && python3 tools/test_version_source.py && git diff --check` 全部通过（规范问题 0 处、残留问题 0 处、盲区 11 条、号源 11 项测试）。反例两条：变更条目去掉上游列表后检查仍通过（齐读门禁确已撤）；CHANGELOG 末尾追加一行待办标记后 `tools/check.py` 报 `§8 CHANGELOG.md 出现禁用词` 并退出 1。Kotlin 改动由 CI 的 `./gradlew test assembleDebug` 编译与单测验收，本地无 Gradle 依赖网络，未运行。
- **规模**：只改说明、检查门禁与常量来源，不动 Hook 判定、号源算法、README 结构和工作流字段。行数（`wc -l`）：`tools/version_source.py` 279→282、`tools/cleanup.py` 232→231、`tools/check.py` 455→442、`Push.kt` 56→57、`Oplus.kt` 307→306、`CHANGELOG.md` 164→172；总量下降来自删掉齐读门禁与重复常量。
- **分支**：上轮工作分支 `arena/05711a45-gself` 的头与 `main` 同为 `461d8edcc88de7374e00864730cd45c08bd00f08`，其内容已在本轮基线内；按本轮指令删除该远端分支，恢复点即上述 SHA。

## 同步统一 README、失败摘要与当日号规则（2026-12-21）

- **触发需求**：按 `Sumicya/selfs/GLOBAL.md` 8d5f38d 的统一规则，README 标题及末行、构建 job 名和失败摘要格式需跨仓一致；§6 最新算法以最新未过期产物名决定当日号，并在下载实际旧 APK 后重新计算去号哈希。本仓早前仍用旧口径。规范读证：`Sumicya/selfs/GLOBAL.md`，生效提交 `9f58b1cc643bd60db09539e1b4f18e3e59b681ca`；所有 heads 中 `main` 与 `arena/a9ad8f17-selfs` 均为该 SHA，open PR 为 0；文件 19,099 B，SHA-256 `fd5d81f99e4a268eaffdf262b5a304bd62fc5ea063607d18850bde8f31dd2d67`。采样 2026-12-21 19:05:16 +0800。首行 `# Sumicya 规范`；中间第 77 行是关于 CHANGELOG 记录现行决定与历史、错误更正另起新条及不留待办/过程表的要求。；末行以 `LICENSE 使用 GPL-3.0 全文（35,149 B）` 开头，含许可、字体和仓库约束。
- **变更内容**：README 标题现在依次为 `## 是什么`、`## 从哪下`、`## 怎么装`、`## 怎么删`，文件末行改为规范规定的固定指针。构建 job 保持「构建」，清理 job 保持「清理」。失败摘要改为三项 Markdown 列表：结论、包在行内代码中的命令、`text` 代码块中的未合并摘录。号源脚本改为用系统 `sha256sum` 对去号内容流计算摘要；候选号同日从最新有效产物第四段加 1、跨日从 1 起；同一 run 重跑复用原候选名。README 与 workflow 的产物判定继续使用真实构建 APK 和下载的最新有效 Artifact，不读取 API 摘要字段。
- **四问与方法**：最佳实践是让 README、CI 名称和摘要采用单一字面格式，并用最终 APK 内容而非源码树决定是否上传；原始材料为上述 GLOBAL.md、当前 README、`.github/workflows/build.yml`、`tools/version_source.py` 与既有 `tools/test_version_source.py`；方法是复用去号解析、latest、candidate、settle 入口，只修订号源算法、规范检查和失败摘要，不新增测试；外部判据为 CI 构建及 APK 核验成功，去号哈希相同不上传、不同则上传，失败摘要显示三个独立 Markdown 项。
- **项目读证**：基线为 Gself 提交 `3929da9a208082dfe7792880ef8f99b80a4c525a`，采样 2026-12-21 19:08:50 +0800。`README.md` 2,700 B（55 行），首行 `# Gself`、第 28 行为空行、末行旧规范链接；`.github/workflows/build.yml` 13,007 B（287 行），首行说明 push/手动触发与产物，第 144 行 `set -euo pipefail`，末行为 cleanup 命令；`tools/version_source.py` 13,478 B（269 行），首行为 shebang、第 135 行解析 AndroidManifest、末行为 `sys.exit(main())`；`tools/check.py` 19,789 B（441 行），首行为 shebang、第 221 行收集清理组、末行为 `sys.exit(main())`。
- **验收与规模**：本地 `python3 -m py_compile tools/*.py`、`python3 tools/check.py --self-check`、`python3 tools/check.py`、`python3 tools/deadcode.py`、`python3 tools/test_version_source.py`（既有 11 项）和 `git diff --check` 均通过；另手动验证同 run 重跑复用候选号、同日递增、跨日归 1。预检整条命令：`python3 -m py_compile tools/*.py && python3 tools/check.py --self-check && python3 tools/check.py && python3 tools/deadcode.py && python3 tools/test_version_source.py && git diff --check`。基线提交为上列 SHA；改前→改后行数：README 55→55，workflow 287→291，`version_source.py` 269→279，`check.py` 441→455，CHANGELOG 155→164。统计命令 `git show HEAD:<path> | wc -l` 与 `wc -l <path>`，证明本次格式与号源逻辑变更规模；未改 Kotlin、测试文件或 README 文本围栏。远端 CI 构建结果在该提交推送后以实际 run 记录。
- **上游读证**：本条使用的规范正文已从 `Sumicya/selfs/GLOBAL.md`@9f58b1cc643bd60db09539e1b4f18e3e59b681ca 全文读取；附录 A 其他上游本轮未读取。上游保留读证：DietrichGebert/ponytail@c01848810e995f356b91dfcf5d1d24fa8c5dda67；elder-plinius/CL4R1T4S@93a5847654；nagi-studio/skills@80c8cae1ff；morluto/rea@5a98cfbe75；storytold/craft-anything@a348fd398b；Balanov/uncut@e9864e42ee；Dodaios/ste80-humanizer@0d6f7994a5；openai/codex-security@e038ad4fc4；agentes-chat/agentes-chat@c790d27bf2；EL4CTEO/shrink-anything@49383f36ca。

## APK 去号摘要排除 AGP Git revision 元数据并恢复可复现构建（2026-12-20）

- **触发问题**：Run 216 与 Run 217 的 APK 去号摘要不同。按 `tools/version_source.py` 规范化逐条比较后，15 个计入条目中仅 `META-INF/version-control-info.textproto` 不同；其内容分别写入两个 Git commit SHA。该条目是 AGP 自动生成的版本控制元数据，不承载模块运行逻辑，却把提交身份带入去号内容。
- **顶尖实践还会补什么**：先以最终 APK 的规范化条目哈希定位差异，再从打包入口排除无运行价值的可变元数据，并在 APK 检查中拒绝其重新出现；连续两次相同源码构建必须得到相同去号摘要，第二次应跳过上传。
- **原始材料**：Run 216 artifact 17359147286（APK 501,365 B，去号 SHA-256 `b6df4c591a4dcaed38dc806a4691ae8e18833b71648eb85d98fa4698bd16d2ff`）；Run 217 artifact 17358294918（APK 501,369 B，去号 SHA-256 `1db2287669a7db7246657ea2833a33e3938f0209b570ea3565c74110807a46bc`）；`tools/version_source.py`、`app/build.gradle.kts`、`tools/apkcheck.py`；规范 `Sumicya/selfs/GLOBAL.md`@61eed20e584a66ad1fe1f25a6fe00f0f9148dfb9。
- **方法与工具**：首次尝试 packaging.resources.excludes 无法移除 AGP 在 APK 打包阶段直接生成的元数据，Run 224 已实测该方法无效；改用 AGP `BuildType.vcsInfo { include = false }` 正式关闭 VCS 信息生成，APK 检查保留禁止该条目的断言。失败摘要复用 Qself `.github/workflows/build.yml` 的 ERR trap、`$BASH_COMMAND`、逐步日志 tee 和末尾 12 行摘录，写入 `$GITHUB_STEP_SUMMARY`。 同时复用 Qself 的顶层 workflow 并发锁，保证 build 与 cleanup 串行且不会取消下一轮构建。
- **回归测试**：`python3 tools/test_version_source.py`、`python3 tools/check.py`、`python3 tools/apkcheck.py`；同一分支提交连续两次构建，逐条比对规范化条目与去号 SHA-256，第二次 CI 必须判定 `GSELF_UPLOAD=false` 且不产生新 artifact。
- **外部判据**：APK 中不再含 `META-INF/version-control-info.textproto`；除版本元数据与签名外的规范化条目完全一致；两次相同源码构建的去号 SHA-256 相同，第二次上传步骤 skipped；失败 job 的 Step Summary 正好三行，命令来自失败步骤 ERR trap 记录的 `BASH_COMMAND`，摘录来自日志末尾。
- **范围**：只排除不参与运行的 AGP Git revision 元数据、增加 APK 防回归断言并修复 CI 失败摘要；不改 Kotlin/Hook 行为、版本算法或既有上传判据。
- **上游读证**：规范 Sumicya/selfs@61eed20e584a66ad1fe1f25a6fe00f0f9148dfb9；Sumicya/Qself/.github/workflows/build.yml@25ab2d927c5ca2463d2c5b8bbe55879bbd6c4656；DietrichGebert/ponytail@c01848810e995f356b91dfcf5d1d24fa8c5dda67；elder-plinius/CL4R1T4S@93a5847654；nagi-studio/skills@80c8cae1ff；morluto/rea@5a98cfbe75；storytold/craft-anything@a348fd398b；Balanov/uncut@e9864e42ee；Dodaios/ste80-humanizer@0d6f7994a5；openai/codex-security@e038ad4fc4；agentes-chat/agentes-chat@c790d27bf2；EL4CTEO/shrink-anything@49383f36ca。

## 失败摘要摘录保留原始字符（2026-12-20）

- **触发问题**：复核三行失败摘要时发现，摘录管道对 `head -n 1` 已经输出的单行文本再次执行 `tr`，转义字符可能把原文中的普通字母一并替换，破坏错误摘录。
- **顶尖实践还会补什么**：摘要应只截断长度，不改写错误内容；单行来源不需要再做换行转换，避免转义层次造成字符集损坏。
- **原始材料**：`.github/workflows/build.yml` 的失败摘要步骤；规范 `Sumicya/selfs/GLOBAL.md`（`fda5eb617926f0ddf76a37fbd70d0e73de6d53f9`）。
- **方法与工具**：移除多余 `tr`，保留 `head -n 1 | cut -c1-240`；结论、命令、摘录仍各输出一次且顺序固定。
- **回归测试**：`python3 tools/check.py` 检查三个摘要标签恰好各出现一次；CI 构建成功路径应跳过失败摘要，失败路径由固定三行 shell 步骤输出。
- **外部判据**：`python3 tools/check.py` 通过；故障时摘录保持首个错误行原字符，最多 240 字符，不进行字母替换。
- **范围**：只修正失败摘要摘录文本处理，不改 APK 构建、去号摘要、上传条件或 Hook 行为。
- **上游读证**：规范 Sumicya/selfs@fda5eb617926f0ddf76a37fbd70d0e73de6d53f9；DietrichGebert/ponytail@c01848810e995f356b91dfcf5d1d24fa8c5dda67；elder-plinius/CL4R1T4S@93a5847654；nagi-studio/skills@80c8cae1ff；morluto/rea@5a98cfbe75；storytold/craft-anything@a348fd398b；Balanov/uncut@e9864e42ee；Dodaios/ste80-humanizer@0d6f7994a5；openai/codex-security@e038ad4fc4；agentes-chat/agentes-chat@c790d27bf2；EL4CTEO/shrink-anything@49383f36ca。
## APK 去号摘要决定 Gself 是否上传（2026-12-20）

- **触发问题**：`tools/version.py` 用源码树指纹近似 APK 内容，不能识别构建后的实际包是否与最新产物相同；原上传步骤无条件执行。失败摘要也不是附录 B 要求的固定三行。
- **顶尖实践还会补什么**：版本判定应读取最终 APK，按 AndroidManifest AXML 结构剔除 versionName/versionCode 后对其余内容求摘要；检查 dex 等其他条目是否残留版本串；无法比较时失败关闭，不把下载或解析错误当成相同。
- **原始材料**：`Sumicya/Qself/tools/version_source.py`（提交 `f3b4bfcd9ab38d70fd04430ac04fafafc49a51dd`）及 `tools/test_version_source.py`；本仓 `tools/version.py`、`.github/workflows/build.yml`、`tools/check.py`、`tools/apkcheck.py`、`app/build.gradle.kts`；规范 `Sumicya/selfs/GLOBAL.md`（`fda5eb617926f0ddf76a37fbd70d0e73de6d53f9`）。
- **方法与工具**：复用 Qself 去号摘要、候选号和 settle 算法，仅把产物标识改为 Gself，并使用 `GSELF_VERSION/GSELF_UPLOAD`；构建前 candidate，构建后运行 `digest` 和 `settle`，只有 `GSELF_UPLOAD == 'true'` 才上传；删除源码树版本入口。失败摘要只输出结论、命令、摘录三行。README 规范指针移至文件末行。
- **回归测试**：移植 Qself 号源测试并替换 Gself 包名/产物前缀，覆盖版本号变化但去号摘要相同、包内容变化摘要不同、dex 残留版本串拒绝、签名文件排除、模块文件计入、manifest 缺版本拒绝、Gself 最新产物识别、相同内容不上传、不同内容上传、run_number 不匹配拒绝。
- **外部判据**：`python3 tools/test_version_source.py` 全部通过；`python3 tools/check.py` 确认 candidate/digest/settle 均接入、上传步骤必须受 `GSELF_UPLOAD` 控制、失败摘要各标签恰好一次；GitHub Actions 构建成功且产物只在去号摘要变化时上传。
- **范围**：只改变版本号来源、APK 产物命名与是否上传的判定；不改模块运行逻辑、Hook 行为、APK 结构预算或已有功能。
- **上游读证**：规范 Sumicya/selfs@fda5eb617926f0ddf76a37fbd70d0e73de6d53f9；Sumicya/Qself/tools/version_source.py@f3b4bfcd9ab38d70fd04430ac04fafafc49a51dd；DietrichGebert/ponytail@c01848810e995f356b91dfcf5d1d24fa8c5dda67；elder-plinius/CL4R1T4S@93a5847654；nagi-studio/skills@80c8cae1ff；morluto/rea@5a98cfbe75；storytold/craft-anything@a348fd398b；Balanov/uncut@e9864e42ee；Dodaios/ste80-humanizer@0d6f7994a5；openai/codex-security@e038ad4fc4；agentes-chat/agentes-chat@c790d27bf2；EL4CTEO/shrink-anything@49383f36ca。
## 日志限流测试覆盖启动后首个时间窗（2026-12-20）

- **触发问题**：首次 CI 运行显示测试把 `LogGate.lastAt` 初始值为 0 的语义误判为已记录过日志；当 elapsedRealtime 首次达到间隔时，gate 应允许一次记录并更新时间戳。
- **顶尖实践还会补什么**：时间窗测试必须覆盖未初始化状态、首次限流记录、记录后的间隔边界，不能只覆盖已有时间戳。
- **原始材料**：`app/src/main/kotlin/sumicya/gself/LogGate.kt`、`app/src/test/kotlin/sumicya/gself/LogGateTest.kt`。
- **方法与工具**：把测试时钟序列调整为 1,000、4,999、5,000、9,999、10,000 毫秒，明确验证初始零时间戳与首次记录后的 5,000 毫秒间隔。
- **回归测试**：`firewallRejectLogsAreRateLimited` 继续验证前两次记录、窗口内抑制、首次间隔到达时记录，以及后续间隔边界。
- **外部判据**：`./gradlew :app:testDebugUnitTest` 通过；测试不修改 `LogGate` 生产逻辑。
- **范围**：仅修正测试时序，不改变限流参数或 Hook 行为。
- **上游读证**：DietrichGebert/ponytail@c01848810e995f356b91dfcf5d1d24fa8c5dda67；elder-plinius/CL4R1T4S@93a5847654；nagi-studio/skills@80c8cae1ff；morluto/rea@5a98cfbe75；storytold/craft-anything@a348fd398b；Balanov/uncut@e9864e42ee；Dodaios/ste80-humanizer@0d6f7994a5；openai/codex-security@e038ad4fc4；agentes-chat/agentes-chat@c790d27bf2；EL4CTEO/shrink-anything@49383f36ca。
## 广播去重表移除重复监视器包装（2026-12-20）

- **触发问题**：广播热路径在 `synchronized(activeIntents)` 内调用 `Collections.synchronizedMap` 的 `containsKey`、`put` 和 `remove`；包装方法会对同一监视器再次进入，复合操作已经由外层同步保护，内层重入没有提供额外线程安全。
- **顶尖实践还会补什么**：复合读写应由一个明确的锁边界保护；不要同时叠加同步容器包装与外层同步。弱键仍用于避免 Intent 生命周期结束后长期保留条目。
- **原始材料**：`app/src/main/kotlin/sumicya/gself/PushWake.kt`、`app/src/test/kotlin/sumicya/gself/PushWakeTest.kt`；Java `WeakHashMap` 与同步监视器语义。
- **方法与工具**：改用普通 `WeakHashMap`，将 claim 与 release 操作封装为各自单次 `synchronized` 临界区；所有 map 访问仍由同一监视器保护，不更改去重键和值。
- **回归测试**：新增同一对象重复 claim 被抑制、release 后可再次 claim 的测试。
- **外部判据**：`./gradlew :app:testDebugUnitTest` 必须通过；源码确认每次 claim/release 仅保留一层显式监视器，不再经同步包装器重入。
- **范围**：只减少广播去重簿记的重复锁进入，不改变 FCM/ColorOS 信任判定、Intent 修改、放行条件或 Hook 链调用。
- **上游读证**：DietrichGebert/ponytail@c01848810e995f356b91dfcf5d1d24fa8c5dda67；elder-plinius/CL4R1T4S@93a5847654；nagi-studio/skills@80c8cae1ff；morluto/rea@5a98cfbe75；storytold/craft-anything@a348fd398b；Balanov/uncut@e9864e42ee；Dodaios/ste80-humanizer@0d6f7994a5；openai/codex-security@e038ad4fc4；agentes-chat/agentes-chat@c790d27bf2；EL4CTEO/shrink-anything@49383f36ca。
## Google 防火墙拒绝日志限流（2026-12-20）

- **触发问题**：防火墙拒绝规则命中时原实现每次都拼接 UID 日志并调用 `Log.d`；高频规则更新会把非必要日志 I/O 和字符串分配带入 system_server 热路径。
- **顶尖实践还会补什么**：保留少量首发诊断信息，同时对持续重复事件做时间窗限流；日志策略独立于规则判定，不能改变拦截结果。
- **原始材料**：`app/src/main/kotlin/sumicya/gself/Oplus.kt`、`app/src/main/kotlin/sumicya/gself/LogGate.kt`、`app/src/test/kotlin/sumicya/gself/LogGateTest.kt`。
- **方法与工具**：复用现有 `LogGate`，前 5 次记录，之后每 5 分钟最多记录一次；只有 gate 命中时才构造日志字符串。未增加线程、队列或新锁。
- **回归测试**：新增防火墙日志 gate 测试，验证前 2 次放行、窗口内抑制、到达间隔后恢复记录；既有 `LogGateTest` 同时覆盖计数和时间窗边界。
- **外部判据**：`./gradlew :app:testDebugUnitTest` 必须通过；代码路径中防火墙规则的返回/`chain.proceed()` 分支保持不变，限流只包围日志调用。
- **范围**：只限制重复日志频率，不改变 Google UID 集合、开关判定、拒绝规则拦截或其他 Hook 行为。
- **上游读证**：DietrichGebert/ponytail@c01848810e995f356b91dfcf5d1d24fa8c5dda67；elder-plinius/CL4R1T4S@93a5847654；nagi-studio/skills@80c8cae1ff；morluto/rea@5a98cfbe75；storytold/craft-anything@a348fd398b；Balanov/uncut@e9864e42ee；Dodaios/ste80-humanizer@0d6f7994a5；openai/codex-security@e038ad4fc4；agentes-chat/agentes-chat@c790d27bf2；EL4CTEO/shrink-anything@49383f36ca。
## ColorOS 电池开关缺失查询负缓存（2026-12-20）

- **触发问题**：Google 防火墙 Hook 的高频规则入口会调用 `batterySwitchesUnavailable()`；当 `com.oplus.battery` 不存在时，原实现每次都重新调用 `PackageManager.getApplicationInfo()`，重复支付系统服务查询成本。
- **顶尖实践还会补什么**：负缓存必须区分确定不存在与瞬态故障；确定缺失可缓存，系统 Context 不可用或运行时异常不得固化；包安装/卸载事件必须使结果失效。
- **原始材料**：`app/src/main/kotlin/sumicya/gself/Oplus.kt`、`app/src/test/kotlin/sumicya/gself/OplusHookSelectionTest.kt`；Android `PackageManager.NameNotFoundException` 契约。
- **方法与工具**：对 `NameNotFoundException` 缓存 `false`，其他 `RuntimeException` 和 Context 未就绪仍返回未缓存结果；复用现有 `batterySwitchCache` 与 `invalidatePackageUid()` 的电池包失效路径，不增加新状态或锁。
- **回归测试**：新增缺失结果只查询一次、缓存清除后重新查询，以及瞬态失败后可成功重试的反例测试。
- **外部判据**：`./gradlew :app:testDebugUnitTest` 必须通过；测试查询计数从未缓存路径的每次调用降为缓存后一次。CI 只证明逻辑与构建，不把代码层计数等同于设备续航数据。
- **范围**：只减少缺失电池包时的重复 PackageManager 查询，不改变防火墙判定、UID 范围、规则拦截结果或其他 Hook 行为。
## PackageManager 缺失 UID 查询负缓存（2026-12-20）

- **触发问题**：`getPackageUid` 对不存在或尚未安装的目标包会持续抛出 `NameNotFoundException`；广播热路径可能重复触发相同的 PackageManager 查询。
- **方法**：仅对明确的 `NameNotFoundException` 缓存负结果；系统 Context 暂不可用或其他运行时异常不缓存，避免把启动期瞬态故障固化。现有包变更通知仍通过 `invalidatePackageUid` 清除对应缓存。
- **回归测试**：验证缺失包只查询一次、失效后重新查询，以及瞬态失败不会被缓存。
- **范围**：只减少重复的 PackageManager 查询，不改变 UID 信任判定、广播放行条件或 Hook 行为。

## Gboard SQL 扫描跳过注释并识别标识符边界（2026-12-20）

- **触发问题**：引号感知扫描仍会把 SQL 行注释或块注释中的 `timestamp >= ?` 当作真实谓词；占位符计数也会把注释中的 `?` 算入参数索引。另一个边界是 `last_timestamp >= ?` 中的后缀文本不应被当成独立的 `timestamp` 列。
- **顶尖实践还会补什么**：轻量 SQL 词法扫描至少要排除字符串/标识符引号、行注释、块注释，并在标识符边界识别关键字段；注释里的占位符不能改变绑定参数索引。
- **原始材料**：`app/src/main/kotlin/sumicya/gself/Gboard.kt`、`app/src/test/kotlin/sumicya/gself/GboardTest.kt`。
- **方法与工具**：时间谓词扫描和问号计数都加入 `--` 行注释与 `/* ... */` 块注释状态；谓词匹配要求前一字符不是字母、数字、下划线或 `$`。不引入 SQL 解析依赖。
- **测试回归**：新增行/块注释伪谓词、注释占位符计数、注释后真实谓词参数重写、标识符后缀不匹配四类回归；保留原始参数数组不可变断言。CI Run 203（`50520137699`，head `0e1cb81d276ce750dd27af80ac79d7181fe250e0`）构建、单元测试、APK 检查、产物上传与清理均成功；相对基线 `b41b895dc8df598a27ff3157438a63eb0cd7d897`，Kotlin 总行数 `1685→1653`（`-32`），JUnit `57→57`（`0`）。
- **外部判据**：`./gradlew :app:testDebugUnitTest` 中注释伪匹配不得改变任何参数；真实谓词必须只改写对应参数；标识符后缀不得触发改写。
- **上游读证**：规范 Sumicya/selfs@36f7f46a8cd48729b891dec320ab52d2f51aeadf；DietrichGebert/ponytail c01848810e995f356b91dfcf5d1d24fa8c5dda67；elder-plinius/CL4R1T4S 93a5847654；nagi-studio/skills 80c8cae1ff；morluto/rea 5a98cfbe75；storytold/craft-anything a348fd398b；Balanov/uncut e9864e42ee；Dodaios/ste80-humanizer 0d6f7994a5；openai/codex-security e038ad4fc4；agentes-chat/agentes-chat c790d27bf2；EL4CTEO/shrink-anything 49383f36ca。

## Hans 可选策略查询隔离到独立 Hook 组（2026-12-20）

- **触发问题**：`installHansGmsStrategyOverride` 在 `installOplusHooks` 中直接执行，类查找与反射方法枚举位于 `HookRuntime.install` 保护之外。ROM 私有策略类存在链接、验证或访问异常时，可能向上传播并中断后续 Oplus Hook 安装。
- **顶尖实践还会补什么**：ROM 私有 API 的可选能力必须有独立故障边界；可选分支失败只影响自身，不应阻断同一模块内其他必需 Hook。异常隔离不能吞掉虚拟机级错误或线程终止信号。
- **原始材料**：`app/src/main/kotlin/sumicya/gself/Oplus.kt`、`app/src/main/kotlin/sumicya/gself/Hook.kt`、`app/src/main/kotlin/sumicya/gself/XposedMain.kt`。
- **方法与工具**：把 Hans 策略类加载、签名选择和 Hook 安装整体放入 `runtime.install("Hans GMS 策略查询")`；移除 helper 内部重复的安装包装。Oplus unfreeze 反射调用仍记录普通失败，但显式向上传播 `VirtualMachineError` 与 `ThreadDeath`。
- **测试回归**：已有 `OplusHookSelectionTest` 覆盖精确签名、缺失签名与 3/4 参数回退；CI Run 203（`50520137699`）对包含本修复的 main 头提交完成单元测试、规范扫描、APK 检查、产物上传与清理，全部成功。
- **外部判据**：在目标 ROM 缺少策略类、缺少精确方法或反射失败时，应只出现 Hans 策略 Hook 组失败/跳过记录，后续 `Oplus Google 防火墙` 仍应尝试安装；虚拟机级错误不被当作普通 ROM 兼容失败吞掉。
- **上游读证**：规范 Sumicya/selfs@36f7f46a8cd48729b891dec320ab52d2f51aeadf；DietrichGebert/ponytail c01848810e995f356b91dfcf5d1d24fa8c5dda67；elder-plinius/CL4R1T4S 93a5847654；nagi-studio/skills 80c8cae1ff；morluto/rea 5a98cfbe75；storytold/craft-anything a348fd398b；Balanov/uncut e9864e42ee；Dodaios/ste80-humanizer 0d6f7994a5；openai/codex-security e038ad4fc4；agentes-chat/agentes-chat c790d27bf2；EL4CTEO/shrink-anything 49383f36ca。
- **上游读证**：本仓库 HookRuntime 的独立安装边界与 `XposedMain.onSystemServerStarting` 的逐组安装结构；以本次 CI 与真机日志验证实际行为。

## Gboard 时间条件定位排除 SQL 字面量（2026-12-19）

- **触发问题**：剪贴板查询重写用字符串的首次 `indexOf("timestamp >= ?")` 定位时间谓词；当用户内容或其他 SQL 字面量包含同样文本时，会把时间下限参数索引算到错误位置，可能覆盖别的查询条件参数。
- **顶尖实践还会补什么**：SQL 条件定位必须区分语法文本与单引号、双引号、反引号包裹的字面量/标识符；测试应覆盖假匹配在真实谓词之前、只有假匹配、以及原始参数数组不可变。
- **原始材料**：`app/src/main/kotlin/sumicya/gself/Gboard.kt`、`app/src/test/kotlin/sumicya/gself/GboardTest.kt`；SQLite SQL 引号与参数占位符语义。
- **方法与工具**：增加轻量扫描器，逐字符跟踪引号状态并跳过成对转义引号，只在引号外匹配时间谓词；原有占位符计数继续只统计真实谓词之前的问号。无 SQL 解析依赖，不改变 Gboard Hook 入口和参数复制策略。
- **测试回归**：增加纯字面量假匹配、假匹配后跟真实谓词、以及完整参数重写反例；完整反例要求首个查询参数保持不变、真实时间参数变为 `Long.MIN_VALUE`，原始数组保持不变。CI Run 195（`50457212338`）于 2026-12-19 完成，单元测试、构建、APK 检查与产物上传均成功。
- **外部判据**：`./gradlew :app:testDebugUnitTest` 中新增用例通过；把唯一的 `timestamp >= ?` 放入 SQL 字面量时不得改写任何选择参数，真实谓词必须只改写其对应参数。
- **上游读证**：规范 Sumicya/selfs@36f7f46a8cd48729b891dec320ab52d2f51aeadf；DietrichGebert/ponytail c01848810e995f356b91dfcf5d1d24fa8c5dda67；elder-plinius/CL4R1T4S 93a5847654；nagi-studio/skills 80c8cae1ff；morluto/rea 5a98cfbe75；storytold/craft-anything a348fd398b；Balanov/uncut e9864e42ee；Dodaios/ste80-humanizer 0d6f7994a5；openai/codex-security e038ad4fc4；agentes-chat/agentes-chat c790d27bf2；EL4CTEO/shrink-anything 49383f36ca。

## APK Manifest 版本元数据纳入构建验收（2026-12-17）

- **触发需求**：规范已要求 APK 内 versionName 第五段与 versionCode 均等于对应 workflow run_number；此前 apkcheck.py 只核结构、体积、DEX、原生库、许可和图标，没有读取 AndroidManifest.xml 中实际编译出的版本字段。
- **顶尖实践还会补什么**：不能只检查 Gradle 参数或 GITHUB_ENV；必须解析最终 APK 的二进制 Manifest，并将编译产物、CI 期望值和 workflow run_number 三方比较。
- **原始材料**：tools/apkcheck.py、Android 二进制 XML chunk 格式、run 190 的 APK；规范 Sumicya/selfs@36f7f46a8cd48729b891dec320ab52d2f51aeadf。
- **方法与工具**：使用 Python 标准库 struct 解析 string pool 和 manifest start-element attributes，读取 versionName/versionCode；校验五段格式、末段与 versionCode 一致，并在 CI 环境存在 VERSION_NAME/VERSION_CODE 时逐一比对。无需新增第三方依赖。
- **测试回归**：run 190 的 APK Manifest 实际读数为 versionName=26.12.17.4.190、versionCode=190；apkcheck.py 输出该读数并通过。CI run 50068494033 构建与清理均成功。
- **外部判据**：对下载后的 APK 运行 `python3 tools/apkcheck.py /path/to/Gself-26.12.17.4.190.apk`，应输出实际版本字段且退出码为 0；修改 APK 任一版本字段或破坏 Manifest 解析时必须非零退出。
- **上游读证**：规范 Sumicya/selfs@36f7f46a8cd48729b891dec320ab52d2f51aeadf；DietrichGebert/ponytail c01848810e995f356b91dfcf5d1d24fa8c5dda67；elder-plinius/CL4R1T4S 93a5847654；nagi-studio/skills 80c8cae1ff；morluto/rea 5a98cfbe75；storytold/craft-anything a348fd398b；Balanov/uncut e9864e42ee；Dodaios/ste80-humanizer 0d6f7994a5；openai/codex-security e038ad4fc4；agentes-chat/agentes-chat c790d27bf2；EL4CTEO/shrink-anything 49383f36ca。

## 五段版本号末段绑定 CI run_number（2026-12-17）

- **触发事故**：规范修订前 run 186 的 APK 被命名为 `26.12.17.4.7`，第五段来自历史产物序号，而 `versionCode` 为 186，造成同一构建两个总序号。
- **顶尖实践还会补什么**：版本名末段与安装序号应共用唯一单调来源；失败运行留下空档而不重排；重跑同一 workflow run 保持相同名称，避免同一 run 产生多套编号。
- **原始材料**：`tools/version.py`、`tools/check.py`、`.github/workflows/build.yml`；全局规范 Sumicya/selfs@36f7f46a8cd48729b891dec320ab52d2f51aeadf；历史 run 186。
- **方法与工具**：第四段仍由去版本号内容指纹判定；第五段直接使用 `RUN_NUMBER`；`write_env` 在写入环境前强制检查第五段等于 run_number，并把 `VERSION_CODE` 写成同值；规范扫描锁定生成表达式并拒绝旧的 artifact-sequence 算法。
- **测试回归**：`tools/version.py` 抽出 `compose_version` 作为唯一五段组合函数；`tools/check.py` 动态执行 `26.12.17.4 + run_number 186 → 26.12.17.4.186` 的反例，并验证 run_number=0 被拒绝。静态契约同时检查最新产物复用和当日内容查重两条路径都使用该函数，并检查版本第五段与 versionCode 同值。
- **外部判据**：CI 成功后从 APK 元数据读取 `versionName`、`versionCode`，要求版本名第五段＝versionCode＝该 workflow run 的 `run_number`；失败 run 不产生 APK，不补号。
- **上游读证**：规范 Sumicya/selfs@36f7f46a8cd48729b891dec320ab52d2f51aeadf；DietrichGebert/ponytail c01848810e995f356b91dfcf5d1d24fa8c5dda67；elder-plinius/CL4R1T4S 93a5847654；nagi-studio/skills 80c8cae1ff；morluto/rea 5a98cfbe75；storytold/craft-anything a348fd398b；Balanov/uncut e9864e42ee；Dodaios/ste80-humanizer 0d6f7994a5；openai/codex-security e038ad4fc4；agentes-chat/agentes-chat c790d27bf2；EL4CTEO/shrink-anything 49383f36ca。

## CI 重构基线与真机探针同步（2026-12-17）

- **触发证据**：main 上 run 185 的构建日志显示 Kotlin 与 JUnit 的“before/after”完全相同；工作流在 push 后读取 origin/main，而此时 origin/main 已指向本次提交，统计实际是在拿当前版本与自身比较。真机探针还残留旧 Hans 日志名，且没有区分解冻 Hook 安装与真实反射调用。
- **顶尖实践还会补什么**：重构指标必须以事件发生前的不可变提交为基线；手动触发必须有确定的父提交回退；基线不可读取时应失败而不是静默比较当前分支。设备探针必须与代码中的实际日志字符串一致，并区分调用返回与系统效果。
- **原始材料**：.github/workflows/build.yml、tools/check.py、docs/probe.md、CI run 49982299830；规范 Sumicya/selfs@2386e8e82c24a3e39f2c4225a5f950a2413c24d2；Ponytail Ultra DietrichGebert/ponytail@c01848810e995f356b91dfcf5d1d24fa8c5dda67。
- **方法与工具**：行数统计改用 github.event.before；workflow_dispatch 使用 HEAD^；checkout 保留两层历史，缺少事件基线时显式获取并验证，无法验证则终止；规范扫描增加基线契约。真机探针同步 Hans GMS 观察器限制、可选策略查询和 Oplus unfreeze 调用日志的准确名称与证据边界。
- **测试回归**：tools/check.py 新增行数基线契约，要求 push 前 SHA、手动触发父提交回退，并拒绝 origin/main 自比较。后续 CI 应报告真实的行数与测试增量。
- **外部判据**：本次 main 提交的规范扫描、死码扫描、JUnit、DEX/APK 预算、APK 结构和清理 job 全部成功；行数统计必须与父提交实际差异一致。
- **上游读证**：DietrichGebert/ponytail c01848810e995f356b91dfcf5d1d24fa8c5dda67；elder-plinius/CL4R1T4S 93a5847654；nagi-studio/skills 80c8cae1ff；morluto/rea 5a98cfbe75；storytold/craft-anything a348fd398b；Balanov/uncut e9864e42ee；Dodaios/ste80-humanizer 0d6f7994a5；openai/codex-security e038ad4fc4；agentes-chat/agentes-chat c790d27bf2；EL4CTEO/shrink-anything 49383f36ca。

## 通行密钥 origin 元数据改为弱身份映射（2026-12-17）

- **触发证据**：PasskeyHook 使用 WeakHashMap 以 equals/hashCode 关联来源解析器实例。该元数据属于构造器创建的特定对象；若运行时类覆写相等性，不同实例可能共享 origin，导致一个对象的来源状态串到另一个对象。
- **顶尖实践还会补什么**：对象关联元数据应使用引用身份而非值相等；同时避免强引用表造成长期驻留，弱引用清理必须确定且线程安全。
- **原始材料**：Gms.kt、WeakIdentityMap.kt、WeakIdentityMapTest.kt；规范 Sumicya/selfs@2386e8e82c24a3e39f2c4225a5f950a2413c24d2；Ponytail Ultra DietrichGebert/ponytail@c01848810e995f356b91dfcf5d1d24fa8c5dda67。
- **方法与工具**：新增同步的弱身份映射，以 System.identityHashCode 固定哈希，以引用 === 判断身份，通过 ReferenceQueue 清理失效键；PasskeyHook 只从创建该解析器实例的构造器记录 origin，解析时只查询同一实例。
- **测试回归**：增加值相等但引用不同的对象隔离测试，以及同一对象更新测试。CI 应验证弱身份映射不改变 Passkey Hook 事务回滚与原有 DexKit 候选选择。
- **外部判据**：本次 main 提交的 JUnit、死码扫描、规范扫描、DEX/APK 预算和 APK 结构检查全部通过后，才认定 CI 合格；CI 不替代 GMS 真机通行密钥流程验收。
- **上游读证**：DietrichGebert/ponytail c01848810e995f356b91dfcf5d1d24fa8c5dda67；elder-plinius/CL4R1T4S 93a5847654；nagi-studio/skills 80c8cae1ff；morluto/rea 5a98cfbe75；storytold/craft-anything a348fd398b；Balanov/uncut e9864e42ee；Dodaios/ste80-humanizer 0d6f7994a5；openai/codex-security e038ad4fc4；agentes-chat/agentes-chat c790d27bf2；EL4CTEO/shrink-anything 49383f36ca。


## Gboard 剪贴板历史取消数量上限（2026-12-20）

- **调整**：移除查询参数中的 `limit 5`，改为仅按 `timestamp DESC` 排序；同时保留时间下限放宽逻辑，避免旧记录被时间条件截断。
- **边界**：仅改写 Gboard 已识别的原始查询，不修改其他查询参数，也不改变原始参数数组。
- **测试**：覆盖无时间参数、仅数量限制、其他参数保持不变等场景。
- **验收边界**：CI 通过后仍需确认目标 Gboard 版本的 Provider 接受无 LIMIT 查询，并实际显示完整历史。
