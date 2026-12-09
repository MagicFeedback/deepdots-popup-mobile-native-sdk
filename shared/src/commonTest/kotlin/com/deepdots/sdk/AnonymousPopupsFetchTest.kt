package com.deepdots.sdk

import com.deepdots.sdk.analytics.AnalyticsFeedbackBody
import com.deepdots.sdk.contact.ContactBody
import com.deepdots.sdk.models.InitOptions
import com.deepdots.sdk.models.PopupOptions
import com.deepdots.sdk.service.PopupsResponse
import com.deepdots.sdk.service.PopupsService
import com.deepdots.sdk.storage.InMemoryStorage
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * DD-1060 (Lemu): el GET de popups con el id anónimo del SDK va con `anonymous=true`, para que el
 * API no cree un contacto CRM por cada móvil que abre la app. Con userId del host, no.
 * Espejo de los casos DD-1060 de `deepdots-popups.filter.test.ts` en Web.
 */
class AnonymousPopupsFetchTest {

    private class RecordingPopupsService : PopupsService {
        val calls = mutableListOf<Pair<String?, Boolean>>()

        override suspend fun fetchPopups(publicKey: String, filter: String?): String = "[]"

        override suspend fun fetchPopupsResponse(publicKey: String, filter: String?, anonymous: Boolean): PopupsResponse {
            calls += filter to anonymous
            return PopupsResponse("[]", collectAnalytics = null)
        }

        override suspend fun postPopupEvent(publicKey: String, status: String, popupId: String, userId: String?): String? = null

        override suspend fun postFeedback(body: AnalyticsFeedbackBody): String? = null

        override suspend fun postContact(body: ContactBody) = Unit
    }

    private fun createSdk(service: PopupsService, metadata: Map<String, Any>? = null) = DeepdotsPopups().apply {
        debugSetPopupsService(service)
        debugPopupsFetchRetryDelaysMs = listOf(0, 0)
        init(
            InitOptions(
                debug = true,
                popupOptions = PopupOptions(publicKey = "pk-anon"),
                storage = InMemoryStorage(),
                metadata = metadata,
            ),
        )
    }

    private suspend fun awaitCalls(service: RecordingPopupsService, count: Int) {
        var waited = 0L
        while (service.calls.size < count && waited < 2_000) {
            delay(20)
            waited += 20
        }
        assertTrue(service.calls.size >= count, "GET de popups no llegó")
    }

    @Test
    fun anonymous_sdk_id_is_marked() = runBlocking {
        val service = RecordingPopupsService()
        val sdk = createSdk(service)
        awaitCalls(service, 1)
        val (filter, anonymous) = service.calls.first()
        assertTrue(filter!!.contains(sdk.getUserId()!!), "el filtro lleva el id anónimo")
        assertEquals(true, anonymous)
    }

    @Test
    fun host_user_id_is_not_marked() = runBlocking {
        val service = RecordingPopupsService()
        createSdk(service, metadata = mapOf("userId" to "003AB00000XyZabQAB"))
        awaitCalls(service, 1)
        val (filter, anonymous) = service.calls.first()
        assertTrue(filter!!.contains("003AB00000XyZabQAB"))
        assertEquals(false, anonymous)
    }

    @Test
    fun login_refetch_is_not_marked() = runBlocking {
        val service = RecordingPopupsService()
        val sdk = createSdk(service)
        awaitCalls(service, 1)
        sdk.setUserId("salesforce-42")
        awaitCalls(service, 2)
        val (filter, anonymous) = service.calls.last()
        assertTrue(filter!!.contains("salesforce-42"))
        assertEquals(false, anonymous)
    }
}
