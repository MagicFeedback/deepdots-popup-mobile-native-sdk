package com.deepdots.sdk

import com.deepdots.sdk.analytics.AnalyticsEnvelope
import com.deepdots.sdk.analytics.AnalyticsEvent
import com.deepdots.sdk.models.InitOptions
import com.deepdots.sdk.models.PopupOptions
import com.deepdots.sdk.storage.InMemoryStorage
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The `page_view` carries the mini-service active when its screen was ENTERED, not when it is
 * written (on leaving the screen). Parity with Web, test "page_view lleva el mini-service activo
 * al ENTRAR en la pantalla" in src/core/deepdots-popups.rn.test.ts (DD-674).
 */
class DeepdotsPopupsMiniServicePageViewTest {

    private val flushes = mutableListOf<AnalyticsEnvelope>()

    private fun sdk(): DeepdotsPopups = DeepdotsPopups().apply {
        init(
            InitOptions(
                debug = true,
                popupOptions = PopupOptions(publicKey = "pk-1"),
                storage = InMemoryStorage(),
            ),
        )
        debugAnalyticsFlushListener = { envelope, _ -> flushes += envelope }
    }

    private fun AnalyticsEvent.str(key: String): String? = params?.get(key)?.jsonPrimitive?.content

    /** screen → mini_service tag (null = untagged) of every page_view so far. */
    private fun tags(s: DeepdotsPopups): Map<String?, String?> =
        (flushes.flatMap { it.events } + s.previewAnalytics().events)
            .filter { it.name == "deepdots_page_view" }
            .associate { it.str("screen") to it.str("mini_service") }

    @Test
    fun page_view_carries_the_mini_service_active_when_the_screen_was_entered() {
        val s = sdk()

        // Expo Router order: the screen enters/leaves the mini-service before setPath.
        s.setPath("/home")
        s.enterMiniService("News", "carousel")
        s.setPath("/news-detail")
        s.exitMiniService("News")
        s.setPath("/task")
        assertEquals(mapOf<String?, String?>("/home" to null, "/news-detail" to "News"), tags(s))

        // Inverse order (enter before setPath, exit after): also right.
        s.enterMiniService("Jobs", "menu")
        s.setPath("/jobs")
        s.setPath("/jobs-detail")
        s.exitMiniService("Jobs")
        s.setPath("/home")
        val t = tags(s)
        // /task was entered before Jobs: untagged (a service started mid-screen counts from the next one).
        assertEquals(true, t.containsKey("/task"))
        assertEquals(null, t["/task"])
        assertEquals("Jobs", t["/jobs"])
        assertEquals("Jobs", t["/jobs-detail"])
    }
}
