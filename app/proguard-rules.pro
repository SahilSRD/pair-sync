# Keep Supabase / Ktor / kotlinx.serialization metadata intact.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-dontnote kotlinx.serialization.SerializationKt

-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Keep PairSync serializers and companion objects so kotlinx-serialization can resolve
# every @Serializable model at runtime under R8 minification.
-keep,includedescriptorclasses class com.pairsync.app.**$$serializer { *; }
-keepclassmembers class com.pairsync.app.** {
    *** Companion;
}
-keepclasseswithmembers class com.pairsync.app.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Supabase SDK uses reflection-free serializers, but plugin classes are looked up dynamically.
-keep class io.github.jan.supabase.** { *; }
-keep class io.ktor.** { *; }
-dontwarn io.ktor.**
-dontwarn org.slf4j.**

# Keep service entry points.
-keep class com.pairsync.app.service.** { *; }

# Tink (used by androidx.security:security-crypto) references ErrorProne annotations that are
# compile-time only and are not shipped inside the app.
-dontwarn com.google.errorprone.annotations.**
-keep class com.google.crypto.tink.** { *; }
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
# Optional Tink integrations (remote key sets) that PairSync does not use.
-dontwarn com.google.api.client.**
-dontwarn org.joda.time.**
