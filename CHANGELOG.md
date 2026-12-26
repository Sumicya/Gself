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


## 更早记录

2026-12-22 及更早的变更记录见 git 历史：`git show a795758:CHANGELOG.md`。
