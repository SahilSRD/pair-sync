# Keep Supabase / Ktor / kotlinx.serialization metadata intact.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**

-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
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
