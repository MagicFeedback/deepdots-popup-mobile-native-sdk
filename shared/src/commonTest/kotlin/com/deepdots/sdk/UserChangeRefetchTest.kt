package com.deepdots.sdk

import com.deepdots.sdk.analytics.AnalyticsFeedbackBody
import com.deepdots.sdk.contact.ContactBody
import com.deepdots.sdk.models.InitOptions
import com.deepdots.sdk.models.PopupOptions
import com.deepdots.sdk.service.PopupsService
import com.deepdots.sdk.storage.InMemoryStorage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * DD-714 (Lemu, 0.7.14): el backend guarda las sesiones de popup por contact y las crea en el
 * `GET /sdk/{key}/popups`. Tras `setUserId()` (login) no se volvía a pedir, así que el SHOWED /
 * PARTIAL / COMPLETED del usuario identificado daba 406 "Popup session not found" y no se
 * guardaba ninguna impresión. Ahora `setUserId()` vuelve a pedir los popups con el id nuevo.
 */
class UserChangeRefetchTest {

    /** Cada GET queda en vuelo con su propio deferred; guarda el filtro con el que salió. */
    private class RecordingPopupsService : PopupsService {
        val filters = mutableListOf<String?>()
        val responses = mutableListOf<CompletableDeferred<String>>()

        override suspend fun fetchPopups(publicKey: String, filter: String?): String {
            val response = CompletableDeferred<String>()
            filters += filter
            responses += response
            return response.await()
        }

        override suspend fun postPopupEvent(publicKey: String, status: String, popupId: String, userId: String?): String? = null

        override suspend fun postFeedback(body: AnalyticsFeedbackBody): String? = null

        override suspend fun postContact(body: ContactBody) = Unit
    }

    private fun popupJson(id: String, event: String) = """
        [{"id":"$id","title":"","message":"","triggers":[{"type":"event","value":"$event"}],
          "actions":{},"style":{"theme":"light","position":"center"},"surveyId":"survey-$id","productId":"product-1"}]
    """.trimIndent()

    private fun createSdk(service: PopupsService): DeepdotsPopups = DeepdotsPopups().apply {
        debugSetPopupsService(service)
        debugPopupsFetchRetryDelaysMs = listOf(0, 0)
        init(
            InitOptions(
                debug = true,
                popupOptions = PopupOptions(publicKey = "pk-user-change"),
                storage = InMemoryStorage(),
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
    fun login_fetches_the_popups_again_with_the_new_user_id() = runBlocking {
        val service = RecordingPopupsService()
        val sdk = createSdk(service)
        awaitUntil { service.responses.size == 1 }
        service.responses[0].complete(popupJson("popup-a", "stores"))
        awaitUntil { sdk.debugLoadedPopup("popup-a") != null }

        sdk.setUserId("salesforce-42")

        awaitUntil { service.responses.size == 2 }
        val filter = service.filters[1]
        assertNotNull(filter)
        assertTrue(filter.contains("\"userId\":\"salesforce-42\""), "el GET va con el id nuevo: $filter")
    }

    @Test
    fun a_trigger_fired_during_the_refetch_is_replayed_with_the_new_definitions() = runBlocking {
        val service = RecordingPopupsService()
        val sdk = createSdk(service)
        awaitUntil { service.responses.size == 1 }
        service.responses[0].complete(popupJson("popup-a", "stores"))
        awaitUntil { sdk.debugLoadedPopup("popup-a") != null }

        sdk.setUserId("salesforce-42")
        sdk.triggerEvent("stores")
        assertTrue(sdk.debugQueuedPopupIds().isEmpty(), "se guarda hasta que el usuario nuevo tenga sus sesiones")
        assertEquals(1, sdk.debugPendingTriggerCount())

        awaitUntil { service.responses.size == 2 }
        service.responses[1].complete(popupJson("popup-a", "stores"))

        awaitUntil { sdk.debugQueuedPopupIds().isNotEmpty() }
        assertEquals(listOf("popup-a"), sdk.debugQueuedPopupIds())
        assertEquals(0, sdk.debugPendingTriggerCount())
    }

    @Test
    fun a_late_anonymous_response_does_not_overwrite_the_logged_in_one() = runBlocking {
        val service = RecordingPopupsService()
        val sdk = createSdk(service)
        awaitUntil { service.responses.size == 1 }

        // Login con el GET anónimo de init() aún en vuelo.
        sdk.setUserId("salesforce-42")
        awaitUntil { service.responses.size == 2 }
        service.responses[1].complete(popupJson("popup-user", "stores"))
        awaitUntil { sdk.debugLoadedPopup("popup-user") != null }

        service.responses[0].complete(popupJson("popup-anon", "stores"))
        delay(100)

        assertNotNull(sdk.debugLoadedPopup("popup-user"))
        assertNull(sdk.debugLoadedPopup("popup-anon"), "la respuesta vieja se descarta")
    }

    @Test
    fun the_same_user_id_does_not_fetch_again() = runBlocking {
        val service = RecordingPopupsService()
        val sdk = createSdk(service)
        awaitUntil { service.responses.size == 1 }
        service.responses[0].complete(popupJson("popup-a", "stores"))

        sdk.setUserId("salesforce-42")
        awaitUntil { service.responses.size == 2 }
        sdk.setUserId("salesforce-42")
        delay(100)

        assertEquals(2, service.responses.size)
    }

    @Test
    fun logout_fetches_again_with_the_anonymous_id() = runBlocking {
        val service = RecordingPopupsService()
        val sdk = createSdk(service)
        awaitUntil { service.responses.size == 1 }
        val anonFilter = service.filters[0]

        sdk.setUserId("salesforce-42")
        awaitUntil { service.responses.size == 2 }
        sdk.setUserId(null)
        awaitUntil { service.responses.size == 3 }

        assertEquals(anonFilter, service.filters[2], "vuelve al id anónimo persistente")
    }
}
