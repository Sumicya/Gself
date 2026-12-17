## 通行密钥 origin 元数据改为弱身份映射（2026-12-17）

- **触发证据**：PasskeyHook 使用 WeakHashMap 以 equals/hashCode 关联来源解析器实例。该元数据属于构造器创建的特定对象；若运行时类覆写相等性，不同实例可能共享 origin，导致一个对象的来源状态串到另一个对象。
- **顶尖实践还会补什么**：对象关联元数据应使用引用身份而非值相等；同时避免强引用表造成长期驻留，弱引用清理必须确定且线程安全。
- **原始材料**：Gms.kt、WeakIdentityMap.kt、WeakIdentityMapTest.kt；规范 Sumicya/selfs@2386e8e82c24a3e39f2c4225a5f950a2413c24d2；Ponytail Ultra DietrichGebert/ponytail@c01848810e995f356b91dfcf5d1d24fa8c5dda67。
- **方法与工具**：新增同步的弱身份映射，以 System.identityHashCode 固定哈希，以引用 === 判断身份，通过 ReferenceQueue 清理失效键；PasskeyHook 只从创建该解析器实例的构造器记录 origin，解析时只查询同一实例。
- **测试回归**：增加值相等但引用不同的对象隔离测试，以及同一对象更新测试。CI 应验证弱身份映射不改变 Passkey Hook 事务回滚与原有 DexKit 候选选择。
- **外部判据**：本次 main 提交的 JUnit、死码扫描、规范扫描、DEX/APK 预算和 APK 结构检查全部通过后，才认定 CI 合格；CI 不替代 GMS 真机通行密钥流程验收。
- **上游读证**：DietrichGebert/ponytail c01848810e995f356b91dfcf5d1d24fa8c5dda67；elder-plinius/CL4R1T4S 93a5847654；nagi-studio/skills 80c8cae1ff；morluto/rea 5a98cfbe75；storytold/craft-anything a348fd398b；Balanov/uncut e9864e42ee；Dodaios/ste80-humanizer 0d6f7994a5；openai/codex-security e038ad4fc4；agentes-chat/agentes-chat c790d27bf2；EL4CTEO/shrink-anything 49383f36ca。

