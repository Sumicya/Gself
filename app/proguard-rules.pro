# LSPosed 从 META-INF/xposed/java_init.list 按类名加载入口，名称不可混淆或裁剪。
-keep class sumicya.gself.XposedMain { *; }

# libxposed API 由框架在运行期提供。
-dontwarn io.github.libxposed.api.**

# DexKit AAR 自带 JNI keep 规则；不保留整个 DexKit API 面。
-allowaccessmodification
