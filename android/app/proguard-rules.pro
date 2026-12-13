# kotlinx.serialization: keep generated serializers for @Serializable DTOs
-keepattributes *Annotation*, InnerClasses, Signature
-keepclassmembers @kotlinx.serialization.Serializable class com.healthplus.app.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
# Retrofit service interfaces
-keep,allowobfuscation interface com.healthplus.app.data.remote.** { *; }
