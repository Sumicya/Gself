# 真机探针

模块没有界面，唯一的观测手段是日志与系统侧计数。本文件只列**手机端能直接跑**的命令，
不依赖电脑。全部命令都在 ColorOS 16 / Android 16 上用 `su -c` 跑过。

## 0. 你现在装的是哪一版

先认版本，再谈读数。两条判据互斥：

```bash
# 出现「语义层」= 117 或更早（语义层还在）
# 出现「AMS 广播入口已挂」= 118 及以后（语义层已删）
su -c "grep -hE '推送达标' /data/adb/lspd/log/*.log | sort -u | tail -3"
```

| 输出 | 版本 |
| --- | --- |
| `推送达标：语义层在｜标志层在` | ≤ `Gself-26.11.24.4.117` |
| `推送达标：AMS 广播入口已挂` | ≥ `Gself-26.11.26.1.118` |

## 1. 模块在不在（10 秒）

```bash
su -c "grep -hE '载入 system_server|推送达标|hook active|hook skip' /data/adb/lspd/log/*.log | sort -u"
```

期望至少两行：`Gself 载入 system_server（…）` 与 `推送达标：…`。
`hook active: AMS 广播入口 N 个重载` 里的 N 随 ROM 变，只看有没有，不看是几。

**必须没有**：`hook skip 推送入口（AMS）` —— 出现就是这台 ROM 上推送线整条不工作。

## 2. 推送通不通（3 分钟）

```bash
PKG=<你的包名>
su -c "am force-stop $PKG"
su -c "dumpsys package $PKG | grep -E 'stopped='"     # ① 要 stopped=true
su -c "pidof $PKG"                                    # ② 要空
su -c "logcat -c"
# —— 这里推一条推送 ——
# 等 60 秒
su -c "pidof $PKG"                                    # ③ 要有一个新 pid
su -c "grep -a 'wake 首条' /data/adb/lspd/log/modules_*.log | tail -3"  # ④ 要含 wake 首条：$PKG
su -c "logcat -b events -d | grep am_proc_start | grep -E 'c2dm|firebase'"   # ⑤ 平台旁证
```

③④⑤ 全中才算通。④ 是模块自述，⑤ 是平台 EventLog，两者分开看。

④ 为什么读框架日志而不是 `logcat -s Gself`：2026-12-05 在 Android 17 上实测，
`logcat -d -s Gself` 与 `logcat -d -b all | grep Gself` 都是 0 行，而同一条内容在
`/data/adb/lspd/log/modules_*.log` 里查得到，同期 `system_server` 有 97 行。
主 buffer 只有 256 KiB，开机那几行几分钟就被转掉。**查不到不等于没执行。**

`wake:` 逐条仍只走 logcat，前 5 条无条件、之后每 5 分钟一条；`wake 首条：` 一辈子一条，
落在框架日志里，就是 ④ 要查的那行。

## 3. 耗电（这是本轮真正要的读数）

模块自己报不了耗电，只能问系统。三条命令，**装新版前后各跑一次**才可比：

```bash
# ① 先记窗口长度（占比的分母，必须有）
su -c 'cat /proc/uptime'

# ② 系统侧：哪个进程在耗
su -c "dumpsys batterystats | grep -E 'Estimated power|system_server|uid ' | head -30"

# ② 唤醒锁：有没有人拿着锁不放
su -c "dumpsys power | grep -E 'Wake Locks|mWakefulness|mHoldingWakeLockSuspendBlocker'"

# ③ 待机：进 doze 用了多久
su -c "dumpsys deviceidle | grep -E 'mState|mLightState|mLastIdleEntryTime'"
```

读法：

- ① 里 `system_server` 的 estimated power 是模块代价的上界（模块跑在里面）。比值比绝对值有用：
  记下「system_server 占比 / 总电量」。
- ② 里如果 `FCMXX`（本模块的唤醒锁 tag）长时间挂在表里，说明解冻没释放，这才是真问题。
  **但 `dumpsys power` 只给瞬时值**，看不到累计时长；要看累计时长必须用下面那条
  `batterystats` 的 partial wake locks 段。
- ③ 里 `mState=IDLE` 占比低说明根本没进待机，那时量什么都在噪音里。

**判读 partial wake locks 段的三条铁律**（2026-12-07 踩出来的，每条都真错过一次）：

1. **用 `actual=` 那栏，不要用前面那个 `7h 32m 52s` 可读栏。** 锁可以重叠持有，
   `actual=` 是累计墙钟时间，比按次相加的可读栏更大。差过一次 45 分钟（452.9 对 498.0 分）。
2. **先算出窗口长度再谈占比。** `cat /proc/uptime` 秒数 ÷ 60 是分母。
   没有分母时「59 秒」和「7 小时」没法比。`--charged` 在充电状态给的是充电周期统计，
   不能与上一个放电周期对比；要「装前装后」对比就必须都在放电态。
3. **大锁先问它是不是用户自己造的。** 2026-12-07 实测 `AudioMix` 498 分＝窗口 57.3%，
   一开始判成「音频焦点泄漏、要修的大问题」；主人一句「昨晚闭屏听了一晚上 ASMR」就推翻了——
   那是正常播放。**亮屏/闭屏听流媒体产生的 `AudioMix` 和 wifi 流量都不是故障。**
   判这一类之前先问「这段时间主人在干什么」。
   闭环：`dumpsys package u0a337` 刷不出结果（它不认 uid、排版也不一样），
   正解是 `cmd package list packages -U | grep "uid:10337"` → `tv.danmaku.bili`。
   8 次、单次最长 90 分、合计 8.3 小时，与「闭屏听一晚上 ASMR」逐项对得上。**这条线到此关闭。**

同一份读数里，本模块相关的是 `NotificationManagerService:post:<包名>`，
2026-12-07 实测 4.9 分 / 869.1 分 = **0.56%**（剔除 ASMR 那段后 1.32%）。
拿它当「模块耗电」的量级参照。

**对比口径**：同一台机、同一段时长（比如都放 6 小时）、同一块电量区间（比如都从 100% 到 80%），
换版本前后各跑一次 ①，看 `system_server` 那一行的变化。绝对值没有意义，只看同条件前后的差。

### 实测记录与判读（2026-11-26，117）

主人跑回来三条，读数如下，逐条说它们能证明什么、不能证明什么：

| 命令 | 实测输出 | 能证明什么 |
| --- | --- | --- |
| `grep 推送达标 /data/adb/lspd/log/*.log` | **空** | **什么都不能证明**。117 会写框架日志，但真机日志轮转快，启动行已滚出窗口；更要紧的是空输出不能推出「模块没加载」 |
| `dumpsys batterystats --charged \| grep 'Estimated power'` | 只有表头 `Estimated power use (mAh):`，**无数据行** | 电量统计还没积累够，或者已充满电、没有放电区间。这条命令在刚充满时永远是空的 |
| `dumpsys power \| grep 'Wake Locks'` | `size=1`，只有 `AudioMix` | **模块没有持锁**。这是好消息：没有泄漏的唤醒锁。`FCMXX` 不在表里说明解冻后确实释放了 |
| 同上的 `Proxy uid infos` | 三个 uid 都在，`ProxyButDropTypes:[26,10,32,6]`，`ProxyEnable: true` | ColorOS 的代理唤醒锁**在工作**。这是 ROM 侧的行为，本模块只 hook 了构造器抓引用、不改行为，所以这行读数是 ROM 原样 |
| `dumpsys deviceidle` | `mState=ACTIVE mLightState=ACTIVE` | **没进待机**。这时量耗电是在噪音里量，mAh 数字不可比 |

**结论**：这五条读数合起来说的是「没有唤醒锁泄漏、代理在正常干活、电量统计没数据、设备没待机」，
而不是「耗电多少」。要能回答耗电，前提是设备先真正进过 `IDLE`（屏幕灭、放着不动几小时），
且 `batterystats` 有放电区间。

## 4. 一次跑完

```bash
{ echo "=== 版本"; su -c "grep -hE '推送达标' /data/adb/lspd/log/*.log | sort -u | tail -1"
  echo "=== 载入"; su -c "grep -hE '载入 system_server|hook active|hook skip' /data/adb/lspd/log/*.log | sort -u"
  echo "=== 唤醒锁"; su -c "dumpsys power | grep -E 'Wake Locks' -A12"
  echo "=== 待机"; su -c "dumpsys deviceidle | grep -E 'mState|mLightState'"
} > /storage/emulated/0/Download/gself-probe.txt 2>&1
```

产物落 `Download/gself-probe.txt`，直接贴回来。
