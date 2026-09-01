# R8 混淆规则。原则：凡是"按名字找"的链路（Gson 反射、Retrofit 运行时注解、JNI 双向绑定）
# 一律保住，其余类名照常混淆——全保等于白混淆。

# ========= 崩溃可读性 =========
# 堆栈保留行号；混淆对照表在 build/outputs/mapping/release/mapping.txt，发布时随包归档
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# ========= 反射基建 =========
# TypeToken<List<ChatSession>> 这类泛型签名靠 Signature；Retrofit/Gson 的运行时注解靠下面两条
-keepattributes Signature, InnerClasses, EnclosingMethod
-keepattributes RuntimeVisibleAnnotations, RuntimeVisibleParameterAnnotations, AnnotationDefault

# ========= JNI（cpp/llama-jni.cpp 按名字双向绑定）=========
# C++ 里的 Java_com_example_deepchat_data_LlamaBridge_* 和 GetMethodID("onToken","([B)Z")
# 都是按名字查找：类名、方法名一个都不能混淆
-keep class com.example.deepchat.data.LlamaBridge { *; }
-keep class com.example.deepchat.data.LlamaBridge$TokenCallback { *; }
-keepclasseswithmembernames class * { native <methods>; }

# ========= Gson 模型 =========
# Gson 反射按字段名读写 JSON：data 包里持久化/请求/响应模型的字段名不能变。
# （类名可以混淆——代码里引用的 Class 对象和运行时反序列化的是同一个）
-keepclassmembers class com.example.deepchat.data.** { <fields>; }

# Role.USER 序列化成字符串 "USER"，枚举常量名不能变
-keepclassmembers enum com.example.deepchat.data.Role { <fields>; }

# SettingsStore/SessionsStore 的 TypeToken 匿名子类带着泛型签名，不能被裁掉
-keep class * extends com.google.gson.reflect.TypeToken

# ========= Retrofit =========
# 官方推荐规则（R8 full mode 也需要）：接口方法靠运行时注解反射生成实现
-keepclassmembers,allowshrinking,allowobfuscation interface * {
    @retrofit2.http.* <methods>;
}
-if interface * { @retrofit2.http.* <methods>; }
-keep,allowobfuscation interface <1>
-keep,allowobfuscation,allowshrinking class kotlin.coroutines.Continuation
-keep,allowobfuscation,allowshrinking class retrofit2.Response

-dontwarn javax.annotation.**
-dontwarn kotlin.Unit
-dontwarn retrofit2.KotlinExtensions
-dontwarn retrofit2.KotlinExtensions$*
