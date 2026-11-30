package com.deepdots.sdk

import com.deepdots.sdk.analytics.AnalyticsKeys
import com.deepdots.sdk.models.InitOptions
import com.deepdots.sdk.models.PopupOptions
import com.deepdots.sdk.models.resolveAppKey
import com.deepdots.sdk.storage.InMemoryStorage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

/** DD-592: one app key for analytics, popups and contacts. Paridad con Web `app-key.test.ts`. */
class AppKeyTest {

    @Test
    fun key_alone_fills_publicKey_and_analytics() {
        val out = resolveAppKey(InitOptions(key = "app-1"))
        assertEquals("app-1", out.popupOptions.publicKey)
        assertEquals(AnalyticsKeys("app-1", "app-1"), out.analytics)
    }

    @Test
    fun old_keys_win_over_key() {
        val out = resolveAppKey(
            InitOptions(
                key = "app-1",
                popupOptions = PopupOptions(publicKey = "pk-old"),
                analytics = AnalyticsKeys("prod-old", "int-old"),
            ),
        )
        assertEquals("pk-old", out.popupOptions.publicKey)
        assertEquals(AnalyticsKeys("prod-old", "int-old"), out.analytics)
    }

    @Test
    fun key_fills_only_what_is_missing() {
        val out = resolveAppKey(InitOptions(key = "app-1", popupOptions = PopupOptions(publicKey = "pk-old")))
        assertEquals("pk-old", out.popupOptions.publicKey)
        assertEquals(AnalyticsKeys("app-1", "app-1"), out.analytics)
    }

    @Test
    fun without_key_or_blank_the_options_are_untouched() {
        val opts = InitOptions(popupOptions = PopupOptions(publicKey = "pk-old"))
        assertSame(opts, resolveAppKey(opts))
        val blank = InitOptions(key = "  ", popupOptions = PopupOptions(publicKey = "pk-old"))
        assertSame(blank, resolveAppKey(blank))
    }

    @Test
    fun trims_the_key() {
        assertEquals("app-1", resolveAppKey(InitOptions(key = " app-1 ")).popupOptions.publicKey)
    }

    @Test
    fun init_with_only_key_uses_it_for_popups_and_analytics() {
        val sdk = DeepdotsPopups()
        sdk.init(InitOptions(key = "app-key-1", storage = InMemoryStorage()))
        assertEquals("app-key-1", SdkRuntime.publicKey)
        assertEquals("app-key-1", sdk.previewAnalytics().publicKey)
    }
}
