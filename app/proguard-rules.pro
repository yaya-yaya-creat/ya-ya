# RikkaHub 的 R8 规则
#
# 为什么需要这个文件：navigation3 的 back stack 靠 kotlinx.serialization
# 存盘恢复。NavKeySerializer 是通过反射去找每个路由类的 $serializer，
# R8 全自动模式看不见这条反射链，就把 @Serializable 类生成的序列化器
# 当死代码删了 —— 表现是切后台再回来直接崩：
#   SerializationException: Serializer for class 'Screen$PhoneControl' is not found
#
# 下面这组是 kotlinx.serialization 官方推荐的 keep 组合，范围收在本应用包内。

-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**

# 序列化器本体：每个 @Serializable 类编译出的 Xxx$$serializer
-keep,includedescriptorclasses class me.rerere.**$$serializer { *; }

# Companion 里挂着 serializer() 工厂方法
-keepclassmembers class me.rerere.** {
    *** Companion;
}
-keepclasseswithmembers class me.rerere.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# 导航路由：sealed interface Screen 及其全部实现，back stack 要按类名还原
-keep class me.rerere.rikkahub.RouteActivity$Screen { *; }
-keep class me.rerere.rikkahub.RouteActivity$Screen$* { *; }
-keep class me.rerere.rikkahub.** implements androidx.navigation3.runtime.NavKey { *; }

# 枚举也参与序列化
-keepclassmembers enum me.rerere.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
