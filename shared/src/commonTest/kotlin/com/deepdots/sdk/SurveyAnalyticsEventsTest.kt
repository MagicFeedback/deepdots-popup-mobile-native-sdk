package com.deepdots.sdk

import com.deepdots.sdk.models.Actions
import com.deepdots.sdk.models.InitOptions
import com.deepdots.sdk.models.PopupDefinition
import com.deepdots.sdk.models.PopupOptions
import com.deepdots.sdk.models.Position
import com.deepdots.sdk.models.Style
import com.deepdots.sdk.models.Theme
import com.deepdots.sdk.models.Trigger
import com.deepdots.sdk.storage.InMemoryStorage
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Completar un survey va a analítica como `deepdots_survey_completed` (DD-633), espejo de
 * `deepdots-popups.survey-shown.test.ts` en Web. `deepdots_survey_shown` sale del mismo helper en
 * `showPopup`, que necesita una pantalla de plataforma y no se puede montar en commonTest.
 */
class SurveyAnalyticsEventsTest {

    @Test
    fun completing_a_survey_sends_deepdots_survey_completed_with_survey_and_popup() {
        val sdk = createSdk()

        sdk.debugHandleSurveyRuntimeEvent("popup-1", "survey_completed")

        val events = sdk.previewAnalytics().events.filter { it.name == "deepdots_survey_completed" }
        assertEquals(1, events.size)
        assertEquals("survey-1", events[0].params?.get("survey_id")?.jsonPrimitive?.content)
        assertEquals("popup-1", events[0].params?.get("popup_id")?.jsonPrimitive?.content)
    }

    @Test
    fun completing_twice_sends_it_once() {
        val sdk = createSdk()

        sdk.debugHandleSurveyRuntimeEvent("popup-1", "survey_completed")
        sdk.debugHandleSurveyRuntimeEvent("popup-1", "survey_completed")

        assertEquals(1, sdk.previewAnalytics().events.count { it.name == "deepdots_survey_completed" })
    }

    @Test
    fun with_tracking_off_nothing_goes_to_analytics() {
        val sdk = createSdk(trackingEnabled = false)

        sdk.debugHandleSurveyRuntimeEvent("popup-1", "survey_completed")

        assertTrue(sdk.previewAnalytics().events.none { it.name == "deepdots_survey_completed" })
    }

    private fun createSdk(trackingEnabled: Boolean = true): DeepdotsPopups = DeepdotsPopups().apply {
        init(
            InitOptions(
                debug = true,
                popupOptions = PopupOptions(),
                storage = InMemoryStorage(),
                trackingEnabled = trackingEnabled,
            ),
        )
        debugLoadPopups(
            listOf(
                PopupDefinition(
                    id = "popup-1",
                    title = "popup-1",
                    message = "message",
                    triggers = listOf(Trigger.Event("search")),
                    cooldown = emptyList(),
                    actions = Actions(),
                    surveyId = "survey-1",
                    productId = "product-1",
                    style = Style(theme = Theme.Light, position = Position.Center),
                ),
            ),
        )
    }
}
