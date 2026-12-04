package com.pairsync.app.data.remote

import com.pairsync.app.BuildConfig
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.realtime.Realtime
import io.github.jan.supabase.serializer.KotlinXSerializer
import io.github.jan.supabase.storage.Storage
import io.ktor.client.engine.android.Android
import kotlinx.serialization.json.Json

/**
 * Owns the single Supabase client used by the whole application.
 *
 * The URL and the anonymous key are injected at build time through `BuildConfig` so no secret
 * ever ends up in the repository.
 *
 * The [KotlinXSerializer] with `encodeDefaults = true` and `isLenient = true` is explicitly
 * registered so kotlinx-serialization can resolve every Kotlin type used in the Supabase models
 * (including `java.util.List`-backed collections) instead of falling back to an unresolvable
 * serializer.
 */
object SupabaseProvider {

    /** True when the build contains Supabase credentials. */
    val isConfigured: Boolean
        get() = BuildConfig.SUPABASE_URL.isNotBlank() && BuildConfig.SUPABASE_ANON_KEY.isNotBlank()

    /** The shared Supabase client. Only access it when [isConfigured] is true. */
    val client: SupabaseClient by lazy {
        require(isConfigured) {
            "Supabase is not configured. Set SUPABASE_URL and SUPABASE_ANON_KEY before building."
        }
        createSupabaseClient(BuildConfig.SUPABASE_URL, BuildConfig.SUPABASE_ANON_KEY) {
            httpEngine = Android.create()
            defaultSerializer = KotlinXSerializer(
                Json {
                    ignoreUnknownKeys = true
                    encodeDefaults = true
                    isLenient = true
                }
            )
            install(Postgrest)
            install(Realtime)
            install(Storage)
        }
    }

    /** Returns the client or null when the application was built without credentials. */
    fun clientOrNull(): SupabaseClient? = if (isConfigured) client else null
}
