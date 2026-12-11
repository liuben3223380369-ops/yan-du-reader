# v3.0 开启 R8。以下类通过反射 / JNI / 序列化访问，必须保留。

# ---- Compose ----
-keep class androidx.compose.** { *; }
-keepclassmembers class androidx.compose.** { *; }
-dontwarn androidx.compose.**

# ---- Rhino JS 沙箱（脚本可动态访问 Java 类，禁止裁剪）----
-keep class org.mozilla.javascript.** { *; }
-keep class org.mozilla.classfile.** { *; }
-dontwarn org.mozilla.javascript.**
-keepnames class org.mozilla.javascript.** { *; }

# ---- OkHttp / Okio ----
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-keepnames class okhttp3.internal.publicsuffix.PublicSuffixDatabase

# ---- jsoup DOM 选择器（v4.5，按类名反射加载解析器）----
-keep class org.jsoup.** { *; }
-dontwarn org.jsoup.**

# ---- 数据模型：JSONObject 按字段名读写，不做混淆 ----
-keep class com.yuanbao.reader.model.** { *; }
-keepclassmembers class com.yuanbao.reader.model.** { *; }
-keep class com.yuanbao.reader.ui.ThemePack { *; }
-keep class com.yuanbao.reader.ui.A11yState { *; }

# ---- Manifest 声明的组件 ----
-keep class com.yuanbao.reader.MainActivity { *; }
-keep class com.yuanbao.reader.ReaderApp { *; }
-keep class com.yuanbao.reader.widget.** { *; }
-keep class com.yuanbao.reader.tts.TtsForegroundService { *; }

# ---- 通用 ----
-keepattributes *Annotation*, InnerClasses, Signature, EnclosingMethod
-keepattributes SourceFile, LineNumberTable
-dontwarn java.lang.invoke.**
-dontwarn javax.**
-keep class kotlin.** { *; }
-dontwarn kotlin.**
