-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.flowzx.android.model.**$$serializer { *; }
-keepclassmembers class com.flowzx.android.model.** {
    *** Companion;
}
-keepclasseswithmembers class com.flowzx.android.model.** {
    kotlinx.serialization.KSerializer serializer(...);
}
