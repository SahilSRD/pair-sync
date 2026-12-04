package com.pairsync.app.data.remote

import android.content.Context
import com.pairsync.app.BuildConfig
import com.pairsync.app.PairSyncApp
import io.ktor.client.engine.android.Android

/**
 * Owns the Supabase REST client used by the whole application.
 *
 * Uses [SupabaseRestApi] with direct Ktor HTTP calls and compile-time kotlinx.serialization
 * serializers — zero runtime reflection, so there is no
 * `Unresolved class: interface java.util.List` crash.
 */
object SupabaseProvider {

    /** True when the build contains Supabase credentials. */
    val isConfigured: Boolean
        get() = BuildConfig.SUPABASE_URL.isNotBlank() && BuildConfig.SUPABASE_ANON_KEY.isNotBlank()

    /** The shared Supabase REST API client. Only access it when [isConfigured] is true. */
    val rest: SupabaseRestApi by lazy {
        require(isConfigured) {
            "Supabase is not configured. Set SUPABASE_URL and SUPABASE_ANON_KEY before building."
        }
        SupabaseRestApi(PairSyncApp.instance)
    }

    /** Returns the client or null when the application was built without credentials. */
    fun restOrNull(): SupabaseRestApi? = if (isConfigured) rest else null
}
