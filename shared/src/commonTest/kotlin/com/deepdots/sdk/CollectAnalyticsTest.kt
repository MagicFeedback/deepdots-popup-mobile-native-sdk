package com.deepdots.sdk

import com.deepdots.sdk.analytics.AnalyticsFeedbackBody
import com.deepdots.sdk.analytics.AnalyticsKeys
import com.deepdots.sdk.contact.ContactBody
import com.deepdots.sdk.models.InitOptions
import com.deepdots.sdk.models.PopupOptions
import com.deepdots.sdk.service.PopupsResponse
import com.deepdots.sdk.service.PopupsService
import com.deepdots.sdk.service.parseCollectAnalytics
import com.deepdots.sdk.storage.InMemoryStorage
import com.deepdots.sdk.storage.KeyValueStorage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * DD-828: el interruptor "Collect analytics" de la app llega en la cabecera
 * `X-Deepdots-Collect-Analytics` del GET de popups. Apagado: ningún POST /sdk/feedback, y los
 * popups y contacts siguen. Paridad con Web `deepdots-popups.collect-analytics.test.ts`.
 */
class CollectAnalyticsTest {

    private class Service(var collect: Boolean?, private val hang: Boolean = false) : PopupsService {
        val feedback = mutableListOf<AnalyticsFeedbackBody>()
        var gets = 0
        var contacts = 0
        override suspend fun fetchPopups(publicKey: String, filter: String?): String = "[]"
        override suspend fun fetchPopupsResponse(publicKey: String, filter: String?): PopupsResponse {
            gets++
            if (hang) CompletableDeferred<Unit>().await()
            return PopupsResponse("[]", collect)
        }
        override suspend fun postPopupEvent(publicKey: String, status: String, popupId: String, userId: String?): String? = null
        override suspend fun postFeedback(body: AnalyticsFeedbackBody): String? {
            feedback += body
            return "fbk-1"
        }
        override suspend fun postContact(body: ContactBody) { contacts++ }
    }

    private fun sdk(service: PopupsService, storage: KeyValueStorage = InMemoryStorage(), userId: String = "u-1") =
        DeepdotsPopups().apply {
            debugSetPopupsService(service)
            debugTransportScope = CoroutineScope(Dispatchers.Unconfined)
            debugPopupsFetchRetryDelaysMs = listOf(0)
            init(
                InitOptions(
                    debug = true,
                    popupOptions = PopupOptions(publicKey = "app-1"),
                    storage = storage,
                    geolocation = false,
                    analytics = AnalyticsKeys(publicKey = "app-1", integration = "app-1"),
                    metadata = mapOf("userId" to userId),
                    contactAttributes = mapOf("email" to "a@b.co"),
                ),
            )
        }

    private suspend fun awaitUntil(timeoutMs: Long = 2_000, condition: () -> Boolean) {
        var waited = 0L
        while (!condition() && waited < timeoutMs) {
            delay(20)
            waited += 20
        }
        assertTrue(condition(), "condición no cumplida en ${timeoutMs}ms")
    }

    @Test
    fun header_parsing() {
        assertNull(parseCollectAnalytics(null))
        assertNull(parseCollectAnalytics(""))
        assertEquals(false, parseCollectAnalytics("false"))
        assertEquals(false, parseCollectAnalytics(" FALSE "))
        assertEquals(true, parseCollectAnalytics("true"))
    }

    @Test
    fun off_sends_nothing_but_popups_and_contact_still_load() = runBlocking {
        val service = Service(collect = false)
        val s = sdk(service)
        awaitUntil { service.gets == 1 }
        delay(50)
        s.track("cta")
        s.setMetric("m", 1)
        s.setPath("/home")
        s.setPath("/cart")
        s.flushAnalytics()
        s.endSession()
        assertTrue(service.feedback.isEmpty(), "sin POST /sdk/feedback")
        assertEquals(0, s.previewAnalytics().events.size)
        assertEquals(1, service.contacts)
    }

    @Test
    fun on_or_missing_header_sends_as_before() = runBlocking {
        for (value in listOf(true, null)) {
            val service = Service(collect = value)
            val s = sdk(service)
            awaitUntil { service.gets == 1 }
            delay(50)
            s.track("cta")
            s.flushAnalytics()
            assertTrue(service.feedback.isNotEmpty(), "con $value se envía")
        }
    }

    @Test
    fun remembered_off_holds_until_the_get_confirms() = runBlocking {
        val storage = InMemoryStorage()
        val first = Service(collect = false)
        sdk(first, storage)
        awaitUntil { first.gets == 1 }
        delay(50)

        val hanging = Service(collect = true, hang = true)
        val s = sdk(hanging, storage)
        s.track("cta")
        s.flushAnalytics()
        assertTrue(hanging.feedback.isEmpty(), "nada sale antes de que el GET confirme")
    }

    @Test
    fun turned_on_again_sends_what_was_held() = runBlocking {
        val storage = InMemoryStorage()
        val first = Service(collect = false)
        sdk(first, storage)
        awaitUntil { first.gets == 1 }
        delay(50)

        val second = Service(collect = true)
        val s = sdk(second, storage)
        s.track("cta")
        awaitUntil { second.feedback.isNotEmpty() }
        assertEquals(0, s.previewAnalytics().events.size)
    }

    @Test
    fun off_then_on_after_login_sends_a_new_session_start() = runBlocking {
        val service = Service(collect = false)
        val s = sdk(service)
        awaitUntil { service.gets == 1 }
        delay(50)
        assertTrue(service.feedback.isEmpty())

        service.collect = true
        s.setUserId("u-2")
        awaitUntil { service.gets == 2 }
        awaitUntil { service.feedback.isNotEmpty() }
        val names = service.feedback.flatMap { b -> b.feedback.metadata.map { it.key } }
        assertTrue(names.contains("deepdots_session_start"), "session_start enviado: $names")
    }
}
