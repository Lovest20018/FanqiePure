# LSPosed 模块的 R8 保留规则

# ── 1. 模块入口与设置页 ────────────────────────────────────────────────────────
-keep class io.github.lovest20018.fanqiehook.FanqieModule { *; }
-keep class io.github.lovest20018.fanqiehook.** { *; }

# ── 2. libxposed API & Service ────────────────────────────────────────────────
-dontwarn io.github.libxposed.**
-keep class io.github.libxposed.** { *; }
-keepclassmembers class * extends io.github.libxposed.api.XposedModule {
    public <init>(...);
    public void onModuleLoaded(...);
    public void onPackageLoaded(...);
    public void onPackageReady(...);
    public boolean onHotReloading(...);
    public void onHotReloaded(...);
}

# ── 3. DexKit ─────────────────────────────────────────────────────────────────
-keep class org.luckypray.dexkit.** { *; }
-keepclassmembers class org.luckypray.dexkit.** { *; }
-dontwarn org.luckypray.dexkit.**

-keep class com.google.gson.** { *; }
-keepclassmembers class com.google.gson.** { *; }
-keepattributes Signature
-keepattributes *Annotation*
-keepattributes InnerClasses,EnclosingMethod
-dontwarn com.google.gson.**

# ── 4. Kotlin ─────────────────────────────────────────────────────────────────
-dontwarn kotlin.**
-dontwarn kotlinx.**
-keep class kotlin.Metadata { *; }
-keepclassmembers class **$WhenMappings {
    <fields>;
}

# ── 5. 行号 ───────────────────────────────────────────────────────────────────
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
