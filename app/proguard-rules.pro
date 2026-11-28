# CoreLens ProGuard / R8 Rules
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod
-keep class com.example.data.local.** { *; }
-keep class com.plaid.** { *; }
-dontwarn com.plaid.**
-dontwarn okhttp3.**
-dontwarn okio.**
