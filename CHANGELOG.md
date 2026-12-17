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

