@file:Suppress("unused")

package com.deepdots.sdk

import com.deepdots.sdk.util.SdkLock
import com.deepdots.sdk.ui.parseBlockPage
import com.deepdots.sdk.ui.parsePopupSize
import com.deepdots.sdk.models.Action
import com.deepdots.sdk.models.AutoTrack
import com.deepdots.sdk.models.Actions
import com.deepdots.sdk.models.CooldownCondition
import com.deepdots.sdk.models.Event
import com.deepdots.sdk.models.Environment
import com.deepdots.sdk.models.EventData
import com.deepdots.sdk.models.FeedbackSession
import com.deepdots.sdk.models.FeedbackSessionStatus
import com.deepdots.sdk.models.InitOptions
import com.deepdots.sdk.models.resolveAppKey
import com.deepdots.sdk.models.LegacyCondition
import com.deepdots.sdk.models.PopupDefinition
import com.deepdots.sdk.models.PopupFont
import com.deepdots.sdk.models.Position
import com.deepdots.sdk.models.Segments
import com.deepdots.sdk.models.SessionEndReason
import com.deepdots.sdk.models.SessionStartReason
import com.deepdots.sdk.models.ShowOptions
import com.deepdots.sdk.models.Style
import com.deepdots.sdk.models.SurveyProgressState
import com.deepdots.sdk.models.Appearance
import com.deepdots.sdk.models.Theme
import com.deepdots.sdk.tracking.TrackingManager
import com.deepdots.sdk.storage.KeyValueStorage
import com.deepdots.sdk.storage.createDefaultStorage
import com.deepdots.sdk.analytics.AnalyticsManager
import com.deepdots.sdk.analytics.AnalyticsEnvelope
import com.deepdots.sdk.analytics.AnalyticsContext
import com.deepdots.sdk.analytics.AnalyticsFlushMeta
import com.deepdots.sdk.analytics.AnalyticsIdentity
import com.deepdots.sdk.analytics.FeedbackSink
import com.deepdots.sdk.analytics.collectGeoInfo
import com.deepdots.sdk.analytics.readCachedGeo
import com.deepdots.sdk.analytics.resolveLanguage
import com.deepdots.sdk.analytics.writeCachedGeo
import com.deepdots.sdk.contact.ContactManager
import com.deepdots.sdk.analytics.CrashReporter
import com.deepdots.sdk.tracking.AutoSignals
import com.deepdots.sdk.tracking.AutoTrackTarget
import com.deepdots.sdk.tracking.chooseContext
import com.deepdots.sdk.platform.detectedPlatformContext
import com.deepdots.sdk.platform.hasDetectedPlatformContext
import com.deepdots.sdk.platform.installPlatformAutoTracking
import com.deepdots.sdk.analytics.DeviceSnapshot
import com.deepdots.sdk.analytics.crashRecordToParams
import com.deepdots.sdk.analytics.installCrashHandlers
import com.deepdots.sdk.analytics.MessageGuard
import com.deepdots.sdk.analytics.MessageGuardVerdict
import com.deepdots.sdk.tracking.NavigationObserver
import com.deepdots.sdk.models.Trigger
import com.deepdots.sdk.models.TriggerConditionStatus
import com.deepdots.sdk.platform.PlatformContext
import com.deepdots.sdk.platform.dismissPopup
import com.deepdots.sdk.platform.isPopupShowing
import com.deepdots.sdk.renderer.PopupRenderer
import com.deepdots.sdk.service.DefaultPopupsService
import com.deepdots.sdk.service.PopupsService
import com.deepdots.sdk.service.PopupsResponse
import com.deepdots.sdk.util.currentTimeMillis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlin.math.roundToInt
import kotlin.math.roundToLong

private const val ANALYTICS_MAX_BATCH_SIZE = 20
/** DD-828: app key cuyo "Collect analytics" estaba apagado la última vez. */
private const val COLLECT_ANALYTICS_OFF_KEY = "deepdots_collect_analytics_off"
private const val ANALYTICS_FLUSH_INTERVAL_MS = 30_000L
/** Techo del buffer de disparos recibidos mientras se cargan las definiciones (descarta los más viejos). */
internal const val MAX_PENDING_TRIGGERS = 20
/**
 * Esperas entre intentos del GET de popups (3 intentos en total). En una red muy lenta (Android 8
 * en GSM con latencia GPRS) el primer intento caducaba conectando y el SDK tiraba los disparos ya
 * guardados: ese popup no salía en toda la sesión. Ahora se reintenta y el buffer se conserva
 * hasta el último intento.
 */
internal val POPUPS_FETCH_RETRY_DELAYS_MS = listOf(2_000L, 5_000L)
/**
 * DD-561: cuánto espera el GET de popups al POST de contact de `init(contactAttributes)`. El
 * servidor aplica las exclusiones por email, dominio y atributo (DD-333) desde el Contact, así que
 * en la primera pantalla el GET tiene que ir después del POST. Paridad con Web
 * `CONTACT_SYNC_TIMEOUT_MS`.
 */
internal const val CONTACT_SYNC_TIMEOUT_MS = 1_500L
/**
 * Latido: con la app en foreground, el flush periódico manda el engagement acumulado al menos
 * cada ANALYTICS_HEARTBEAT_MS. Sin él, una app abierta en una sola pantalla no enviaba nada
 * (el page_view sale al salir de la pantalla y el engagement al ir a background) y el backend
 * (Run_Jobs `incomplete-surveys`, 60 min sin lotes) daba la sesión por abandonada con solo su
 * session_start. Paridad con Web (`ANALYTICS_HEARTBEAT_MS` en deepdots-popups.ts).
 *
 * El latido lleva además la pantalla en curso (`screen`, `path`, `screen_seconds`, ver
 * `flushEngagement`): si la app muere en foreground, es lo último que se sabe de ella.
 */
private const val ANALYTICS_HEARTBEAT_MS = 5 * 60_000L

class DeepdotsPopups {

    @Serializable
    private data class DeferredExitPopup(
        val id: String,
        val surveyId: String,
        val dueAt: Long,
        val sourcePath: String,
    )

    @Serializable
    private data class ServerPopupDto(
        val id: String,
        val title: String? = "",
        val message: String? = "",
        val trigger: JsonElement? = null,
        val triggers: JsonElement? = null,
        val conditions: JsonElement? = null,
        val cooldown: JsonElement? = null,
        val actions: ServerActionsDto? = null,
        val style: JsonElement? = null,
        val segments: ServerSegmentsDto? = null,
        val surveyId: String,
        val productId: String? = null,
        val surveyFrontend: ServerSurveyFrontendDto? = null,
    )

    /** `surveyFrontend` de GET /sdk/{publicKey}/popups (DD-70). Solo se lee `sdkVersion`. */
    @Serializable
    private data class ServerSurveyFrontendDto(
        val version: String? = null,
        val sdkVersion: String? = null,
    )

    @Serializable
    private data class ServerActionsDto(
        val accept: ServerActionAcceptDto? = null,
        val decline: ServerActionDeclineDto? = null,
        val start: ServerActionLabelDto? = null,
        val complete: ServerActionLabelDto? = null,
        val back: ServerActionLabelDto? = null,
    )

    @Serializable
    private data class ServerActionAcceptDto(
        val label: String? = null,
        val surveyId: String? = null,
    )

    @Serializable
    private data class ServerActionDeclineDto(
        val label: String? = null,
        val cooldownDays: Int? = null,
    )

    @Serializable
    private data class ServerActionLabelDto(
        val label: String? = null,
    )

    @Serializable
    private data class ServerSegmentsDto(
        val lang: List<String> = emptyList(),
        val path: List<String> = emptyList(),
        val excludedPaths: List<String> = emptyList(),
    )

    @Serializable
    private data class ServerFontDto(
        val family: String? = null,
        val url: String? = null,
    )

    @Serializable
    private data class ServerStyleDto(
        val theme: String? = null,
        val position: String? = null,
        @SerialName("imageUrl") val imageUrl: String? = null,
        val font: ServerFontDto? = null,
        val size: String? = null,
        /** DD-334. `JsonElement`: un valor raro no debe tirar el resto del estilo. */
        val blockPage: JsonElement? = null,
    )

    /** Disparo del host recibido antes de que lleguen las definiciones de popups. */
    private sealed class PendingTrigger {
        data class Event(val name: String) : PendingTrigger()
        data class Click(val targetId: String) : PendingTrigger()
        /** Salida de `sourcePath` (ya normalizada): por `setPath` o por `onExit`. */
        data class Exit(val sourcePath: String) : PendingTrigger()
        /** Nivel de scroll de la pantalla actual: se guarda solo el máximo. */
        data class Scroll(val percentage: Int) : PendingTrigger()
    }

    private var initOptions: InitOptions? = null
    private var initialized = false
    private var popupsLoaded = false

    /**
     * Backend environment the SDK is talking to.
     *
     * Reflects the [Environment] passed in [InitOptions.environment]. Defaults to
     * [Environment.Production] before [init] is called. Useful for host apps that
     * want to assert at runtime which backend their public key is hitting and
     * surface it in their own diagnostics or logs.
     */
    var environment: Environment = Environment.Production
        private set
    private var pendingAutoLaunch = false
    /** El auto-launch ya corrió: al recargar las definiciones (setUserId) se rearma. */
    private var autoLaunchStarted = false
    /** Carga de popups en vuelo y su generación (bajo [pendingTriggersLock]); ver [refreshPopups]. */
    private var popupsFetchJob: Job? = null
    private var popupsGeneration = 0
    private val eventBus = EventBus()
    private val popupDefinitions = linkedMapOf<String, PopupDefinition>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val answeredSurveys = mutableSetOf<String>()
    private val surveyProgress = mutableMapOf<String, SurveyProgressState>()
    private val surveyToPopupId = mutableMapOf<String, String>()
    private val lastShown = mutableMapOf<String, Long>()
    private var currentPath: String? = null
    private var initOptionsContextCache: PlatformContext? = null
    /** `attachContext()` llamado: el contexto detectado deja de usarse (lo manual manda). */
    private var manualContext = false
    /** `InitOptions.autoTrack` / `screenName` en vigor. */
    private var autoTrack = AutoTrack()
    private var screenNameHook: ((String) -> String?)? = null
    /** El host llamó a `onForeground()`/`onBackground()`: el ciclo de vida detectado se ignora. */
    private var manualLifecycle = false
    /** El host llamó a `setPath()`: las pantallas detectadas se ignoran. */
    private var manualScreens = false
    /** La ruta en curso es una pantalla detectada (no de `setPath()`). */
    private var autoScreenActive = false
    /**
     * Puente con [AutoSignals]: la interfaz es interna y esta clase es pública, así que va en un
     * objeto aparte. Lo retiene la instancia; el registro solo guarda una referencia débil.
     */
    private val autoTarget = object : AutoTrackTarget {
        override fun autoForeground() = this@DeepdotsPopups.autoForeground()
        override fun autoBackground() = this@DeepdotsPopups.autoBackground()
        override fun autoInactive() = this@DeepdotsPopups.autoInactive()
        override fun autoScreen(name: String) = this@DeepdotsPopups.autoScreen(name)
        override fun autoContextAvailable() = this@DeepdotsPopups.autoContextAvailable()
    }
    private val triggerJobs = mutableListOf<Job>()
    private val popupQueue = ArrayDeque<String>()
    /** Popups que salieron de la cola sin contexto en el que pintar; vuelven con el siguiente. */
    private val awaitingContext = mutableListOf<String>()
    private var processingQueue = false
    /**
     * Protege la cola de popups y la de exits diferidos. Se tocan desde el hilo del host
     * (`setPath`) y desde las corrutinas de `scope` (Dispatchers.Default): sin cerrojo, un exit
     * sin retraso se perdia o se encolaba dos veces y corrompia el `ArrayDeque` (un `null` en la
     * cola). En Web no hace falta: JS es single-thread. Reentrante en las dos plataformas.
     */
    private val queueLock = SdkLock()
    private val scrollTriggeredPopupIds = mutableSetOf<String>()
    private val deferredExitJobs = mutableMapOf<String, Job>()
    /** Popups esperando su `delaySeconds` (uno por popup), bajo `queueLock`. Solo en memoria. */
    private val delayedPopupJobs = mutableMapOf<String, Job>()
    private var popupsService: PopupsService = DefaultPopupsService()
    /**
     * `true` mientras el `GET /sdk/{publicKey}/popups` de `init()` está en vuelo. En esa ventana
     * los disparos del host (`triggerEvent`, `triggerClick`, exit y scroll) no tienen contra qué
     * evaluarse, así que se guardan en [pendingTriggers] y se reproducen al cargar.
     */
    private var awaitingPopups = false
    private val pendingTriggers = ArrayDeque<PendingTrigger>()
    /** La carga corre en una corrutina de `Dispatchers.Default` y el host dispara desde su hilo. */
    private val pendingTriggersLock = SdkLock()
    /** Identidad + sesión (Fase 1 tracking). Null hasta init(). */
    private var tracking: TrackingManager? = null
    /** Capa de analytics (canal separado del feedback). Null hasta init(). */
    private var analytics: AnalyticsManager? = null
    /**
     * Transporte real de analytics (POST /sdk/feedback): dueño del feedbackSessionId cacheado.
     * Null en dry-run (sin `InitOptions.analytics`).
     */
    private var feedbackSink: FeedbackSink? = null
    /** `InitOptions.onFeedbackSession`: avisa al host al abrir y cerrar cada registro. */
    private var onFeedbackSession: ((FeedbackSession) -> Unit)? = null
    /** Observador de navegación (Fase 2): emite page_view por el canal de analytics. */
    private var navObserver: NavigationObserver? = null
    private var navStarted = false
    /**
     * `true` entre `session_start` y `session_end`. Hace idempotentes tanto la apertura como
     * el cierre (dos `onBackground()` seguidos no duplican el `session_end`).
     */
    private var sessionOpen = false
    /** Último `user_engagement` emitido (ms epoch): marca el latido. */
    private var lastEngagementAt = 0L
    /** userId del cliente en vigor (null = id anónimo del SDK). Cambia con `setUserId`. */
    private var clientUserId: String? = null
    /** Tiempo activo (engagement time, #8). */
    private var engagement: com.deepdots.sdk.analytics.EngagementTracker? = null
    /** Storage resuelto internamente: el del host si lo pasa, si no el persistente por defecto. */
    private var resolvedStorage: KeyValueStorage? = null
    /** `geolocation` de InitOptions: si es false no se usa ni la caché ni el lookup. */
    private var geoEnabled = true
    /** Solo se consulta a terceros si el país/ciudad se va a enviar (analytics configurado). */
    private var geoWanted = false
    /**
     * DD-828: interruptor "Collect analytics" de la app (paridad con Web).
     *  - ON: se envía como siempre (también sin publicKey o con una API sin la cabecera).
     *  - UNKNOWN: el GET de popups aún no respondió; se registra y se envía con normalidad.
     *  - CACHED_OFF: estaba apagado la última vez; se registra pero no se envía hasta que el
     *    GET confirme (true → sale lo acumulado; false → se tira).
     *  - OFF: confirmado apagado: no se registra ni se envía nada. Popups, respuestas y
     *    contacts siguen igual.
     */
    private var collectAnalytics = CollectAnalytics.UNKNOWN
    private enum class CollectAnalytics { UNKNOWN, ON, CACHED_OFF, OFF }
    private val analyticsHeld: Boolean
        get() = collectAnalytics == CollectAnalytics.OFF || collectAnalytics == CollectAnalytics.CACHED_OFF
    /** Evita más de un lookup por instancia (el consentimiento puede ir y venir). */
    private var geoLookupStarted = false
    /** Crash & error reporting (#14–17). Null hasta init(). */
    private var crashReporter: CrashReporter? = null
    /** Protecciones del funnel de Messaging (#18–22). Vigencia de sesión: se reinicia en init(). */
    private val messageGuard = MessageGuard()
    /** Atributos de contact del usuario identificado. Null si el host no pasó userId. */
    private var contact: ContactManager? = null
    /** Idioma resuelto en init (host > locale de la plataforma): fuente única para analytics y `segments.lang`. */
    private var language: String? = null
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private val lastShownStoragePrefix = "popup_last_shown_"
    private val exitQueueStorageKey = "__deepdots_exit_popup_queue__"
    private val dayInMs = 24L * 60L * 60L * 1000L

    fun init(options: InitOptions) {
        // DD-592: la clave de la app rellena popupOptions.publicKey y analytics si faltan.
        @Suppress("NAME_SHADOWING")
        val options = resolveAppKey(options)
        if (initialized) {
            log("SDK already initialized")
            return
        }

        initialized = true
        initOptions = options
        autoTrack = options.autoTrack
        screenNameHook = options.screenName
        environment = options.environment ?: Environment.Production
        SdkRuntime.env = when (environment) {
            Environment.Development -> "dev"
            else -> "prod"
        }
        SdkRuntime.publicKey = options.popupOptions.publicKey
        SdkRuntime.metadata = options.metadata
        SdkRuntime.provideLang = options.provideLang
        SdkRuntime.renderChrome = options.renderChrome ?: true
        SdkRuntime.debug = options.debug == true
        SdkRuntime.showProgressBar = options.showProgressBar
        SdkRuntime.appearance = options.appearance
        SdkRuntime.userId = when (val userIdMeta = options.metadata?.get("userId")) {
            is String -> userIdMeta
            is Number -> userIdMeta.toString()
            else -> null
        }

        // Storage interno: host > persistente por defecto (SharedPreferences/NSUserDefaults).
        val storage = options.storage ?: createDefaultStorage()
        resolvedStorage = storage
        val appKey = options.popupOptions.publicKey
        collectAnalytics = when {
            appKey.isNullOrBlank() -> CollectAnalytics.ON
            runCatching { storage.getString(COLLECT_ANALYTICS_OFF_KEY) }.getOrNull() == appKey -> CollectAnalytics.CACHED_OFF
            else -> CollectAnalytics.UNKNOWN
        }
        // user_id lo gestiona el SDK (persistente); el session_id lo provee el backend
        // (respuesta de POST /sdk/popups) y se cachea — el SDK no genera ni expira sesiones.
        clientUserId = SdkRuntime.userId
        val tm = TrackingManager(storage = storage, clientUserId = clientUserId, enabled = options.trackingEnabled ?: true)
        tracking = tm
        // Expone el user_id resuelto para el builder del HTML del WebView (inyección §5).
        SdkRuntime.userId = tm.getUserId()

        // Contact: info interna del usuario que solo conoce el host (segmentación/targeting).
        // Solo trackeamos usuarios IDENTIFICADOS → se crea únicamente si hay userId del init.
        contact = buildContactManager(clientUserId, options.popupOptions.publicKey, storage)
        // Solo se envían si cambiaron. El GET de popups espera a este envío (DD-561, como mucho
        // CONTACT_SYNC_TIMEOUT_MS) para que las exclusiones por email, dominio o atributo apliquen
        // ya en la primera pantalla.
        val contactSync: Job? = options.contactAttributes?.let { attrs ->
            scope.launch { runCatching { contact?.setAttributes(attrs) } }
        }

        // Analytics: se envía como Feedback a la integración (POST /sdk/feedback) si se
        // pasan claves en options.analytics; si no, queda en dry-run: no envía nada y el payload
        // solo se imprime con `debug`, para no ensuciar la consola de la app host en producción.
        val analyticsKeys = options.analytics
        onFeedbackSession = options.onFeedbackSession
        feedbackSink = analyticsKeys?.let { keys ->
            FeedbackSink(
                keys = keys,
                scope = debugTransportScope ?: scope,
                post = { body -> popupsService.postFeedback(body) },
                log = { line -> log(line) },
                onSessionId = { id -> notifyFeedbackSession(id, FeedbackSessionStatus.Open) },
                onSessionClosed = { id -> notifyFeedbackSession(id, FeedbackSessionStatus.Closed) },
                // Espejo para el HTML del survey (correlación survey ↔ analytics).
                onCachedSessionIdChanged = { id -> SdkRuntime.analyticsFeedbackSessionId = id },
                // DD-55: el cierre se guarda antes de enviarse y se reenvía en el arranque siguiente.
                storage = storage,
            )
        }
        // Cierres de una ejecución anterior que no llegaron a salir (la app murió con el POST).
        feedbackSink?.resendPendingCloses()
        val analyticsSink: com.deepdots.sdk.analytics.AnalyticsSink? = feedbackSink?.sink
        val device = com.deepdots.sdk.analytics.collectDeviceInfo()
        messageGuard.reset()
        // Seam de test: deja observar cada lote (envelope + meta) sin tocar el transporte.
        val baseSink = analyticsSink ?: com.deepdots.sdk.analytics.createDryRunSink { line ->
            if (isDebug()) (debugDryRunLog ?: { println(it) })(line)
        }
        val instrumentedSink: com.deepdots.sdk.analytics.AnalyticsSink = { envelope, meta, requeue ->
            debugAnalyticsFlushListener?.invoke(envelope, meta)
            baseSink(envelope, meta, requeue)
        }
        language = resolveLanguage(options.provideLang.invoke())
        analytics = AnalyticsManager(
            sink = instrumentedSink,
            publicKey = analyticsKeys?.publicKey ?: options.popupOptions.publicKey,
            platform = SdkIdentity.platformName(),
            language = language,
            device = device,
            maxBatchSize = ANALYTICS_MAX_BATCH_SIZE,
            onFlushNeeded = { flushAnalytics() },
        )
        // Crash & error reporting (#14–17): captura uncaught (a disco, replay en el siguiente
        // arranque) y expone reportError() para el host (emite ya).
        val crash = CrashReporter(
            storage = storage,
            emit = { params -> track("deepdots_app_crash", params) },
            device = { DeviceSnapshot(appVersion = device.appVersion, osVersion = device.osVersion, deviceModel = device.deviceModel) },
            sessionId = { tracking?.getSessionId() },
            now = { currentTimeMillis() },
            enabled = { tracking?.isTrackingEnabled() == true },
        )
        crashReporter = crash
        if (tracking?.isTrackingEnabled() == true && autoTrack.errors) {
            installCrashHandlers(crash) { tracking?.isTrackingEnabled() == true }
        }
        // Marca de inicio de sesión (base para Crash-Free Users #14).
        openSession(SessionStartReason.COLD_START)
        // Drena SIEMPRE la cola (descarta pendientes si tracking off); solo reenvía si activo.
        val pendingCrashes = crash.drainPendingCrashes()
        if (tracking?.isTrackingEnabled() == true) {
            for (rec in pendingCrashes) track("deepdots_app_crash", crashRecordToParams(rec))
        }
        // Flush periódico: envía el lote cada 30 s mientras la app está activa (+ latido).
        scope.launch {
            while (isActive) {
                delay(ANALYTICS_FLUSH_INTERVAL_MS)
                analyticsFlushTick()
            }
        }

        // Geolocalización por IP: ver `resolveGeo()` para cuándo se consulta a terceros.
        geoEnabled = options.geolocation ?: true
        geoWanted = geoEnabled && analyticsKeys != null
        resolveGeo()

        // Fase 2: navegación → eventos page_view por el canal de analytics.
        // En KMP la navegación entra por setPath() (manual); ahí se alimenta el observador.
        // Mismo reloj que el engagement: el `screen_seconds` del latido y el `duration_seconds`
        // del page_view se miden igual.
        // The page_view is written when the screen is left, but belongs to the mini-service
        // active when it was entered: the host may enter or leave one just before `setPath()`
        // (Expo Router runs the screen's effects first), DD-674.
        navObserver = NavigationObserver(
            now = { nowMs() },
            miniService = { analytics?.getMiniService() },
        ).also { obs ->
            obs.onVisit { v ->
                if (tracking?.isTrackingEnabled() != true) return@onVisit
                if (collectAnalytics == CollectAnalytics.OFF) return@onVisit
                analytics?.track(
                    "deepdots_page_view",
                    mapOf("screen" to v.screen, "path" to v.path, "duration_seconds" to v.durationSeconds),
                    v.miniService,
                )
            }
        }
        // Engagement time (#8): cuenta tiempo activo en primer plano (resume al arrancar).
        engagement = com.deepdots.sdk.analytics.EngagementTracker(now = { nowMs() }).also { it.resume() }

        // Detección automática: ciclo de vida, pantallas y contexto llegan de la plataforma por
        // AutoSignals (Android ProcessLifecycleOwner + ActivityLifecycleCallbacks, iOS
        // NotificationCenter + viewDidAppear). Al registrarse recibe la pantalla actual si ya hay.
        installPlatformAutoTracking(lifecycle = autoTrack.lifecycle, screens = autoTrack.screens)
        AutoSignals.register(autoTarget)

        // Los popups se reciben SIEMPRE de la API (no se definen en init).
        val publicKey = options.popupOptions.publicKey
        if (publicKey.isNullOrBlank()) {
            log("Missing publicKey; cannot fetch popups from API")
            return
        }
        if (options.autoLaunch == true) pendingAutoLaunch = true
        refreshPopups(publicKey, contactSync)
    }

    /**
     * Baja las definiciones (`GET /sdk/{publicKey}/popups` con el userId de AHORA) y las carga.
     * Lo llaman `init()` y `setUserId()` (DD-714): el GET es el que crea en el backend las
     * sesiones NONE del contact, y sin ellas los SHOWED / PARTIAL / COMPLETED del usuario nuevo
     * acababan en 406 "Popup session not found". Mientras está en vuelo los disparos se guardan
     * y se reproducen con las definiciones nuevas. Una respuesta de una carga anterior (otra
     * generación) se descarta: no pisa las del usuario actual.
     */
    private fun refreshPopups(publicKey: String, contactSync: Job? = null) {
        val generation = pendingTriggersLock.withLock {
            awaitingPopups = true
            ++popupsGeneration
        }
        popupsFetchJob?.cancel()
        popupsFetchJob = scope.launch {
            if (contactSync != null) awaitContactSync(contactSync)
            val response = fetchPopupsWithRetry(publicKey)
            if (response != null) applyCollectAnalytics(publicKey, response.collectAnalytics)
            val responseText = response?.body
            if (pendingTriggersLock.withLock { generation != popupsGeneration }) {
                log("Stale popups response ignored")
                return@launch
            }
            if (responseText == null) {
                dropPendingTriggers()
                return@launch
            }
            try {
                log("API response (truncated)", responseText.take(512))
                val remoteDefinitions = parseServerPopups(responseText)
                loadPopupDefinitions(remoteDefinitions)
                // Auto-launch pedido antes de la carga, o ya en marcha con las definiciones
                // anteriores: se rearma con las nuevas (cancela los timers viejos).
                if (pendingAutoLaunch || autoLaunchStarted) {
                    startAutoLaunch()
                    pendingAutoLaunch = false
                }
            } catch (t: Throwable) {
                log("Error loading popups", t.message ?: "unknown")
                dropPendingTriggers()
            }
        }
    }

    /**
     * DD-561: el POST de contact de `init()` va antes del GET de popups, como mucho
     * [CONTACT_SYNC_TIMEOUT_MS]. Sin atributos nuevos el job termina enseguida (no hay POST).
     * Un POST lento o fallido nunca bloquea los popups.
     */
    private suspend fun awaitContactSync(job: Job) {
        val timeoutMs = debugContactSyncTimeoutMs ?: CONTACT_SYNC_TIMEOUT_MS
        if (withTimeoutOrNull(timeoutMs) { job.join() } == null) {
            log("contact · POST still pending, fetching popups anyway")
        }
    }

    /** GET de popups con reintentos ([POPUPS_FETCH_RETRY_DELAYS_MS]); null si fallan todos. */
    private suspend fun fetchPopupsWithRetry(publicKey: String): PopupsResponse? {
        val delays = debugPopupsFetchRetryDelaysMs ?: POPUPS_FETCH_RETRY_DELAYS_MS
        for (attempt in 0..delays.size) {
            try {
                return popupsService.fetchPopupsResponse(publicKey, buildFilterParam(), isAnonymousUser())
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                log("Error fetching popups (attempt ${attempt + 1}/${delays.size + 1})", t.message ?: "unknown")
                if (attempt < delays.size) delay(delays[attempt])
            }
        }
        return null
    }

    /**
     * DD-828: aplica el interruptor "Collect analytics" del GET de popups. `false` apaga
     * analytics (se tira lo acumulado, no sale nada más) y se recuerda para el arranque
     * siguiente; `true` o sin cabecera lo enciende y, si estaba retenido, envía lo acumulado.
     * Se reevalúa en cada GET: volver a encenderlo en el Admin funciona en la carga siguiente.
     */
    private fun applyCollectAnalytics(publicKey: String, collect: Boolean?) {
        val off = collect == false
        resolvedStorage?.let { storage ->
            runCatching {
                if (off) storage.putString(COLLECT_ANALYTICS_OFF_KEY, publicKey)
                else if (storage.getString(COLLECT_ANALYTICS_OFF_KEY) == publicKey) storage.remove(COLLECT_ANALYTICS_OFF_KEY)
            }
        }
        if (off) {
            if (collectAnalytics != CollectAnalytics.OFF) log("analytics · off for this app (Collect analytics): nothing is sent")
            collectAnalytics = CollectAnalytics.OFF
            analytics?.clear()
            return
        }
        val previous = collectAnalytics
        collectAnalytics = CollectAnalytics.ON
        if (previous == CollectAnalytics.OFF || previous == CollectAnalytics.CACHED_OFF) {
            log("analytics · on again for this app")
            // Apagado confirmado en esta instancia: el session_start no se registró.
            if (previous == CollectAnalytics.OFF && sessionOpen) {
                track("deepdots_session_start", mapOf("reason" to SessionStartReason.TRACKING_ENABLED.wire))
            }
            resolveGeo()
            flushAnalytics()
        }
    }

    /** User id actual (generado por el SDK o provisto por el cliente). Null si tracking off. */
    fun getUserId(): String? = tracking?.getUserId()

    /** Session id de navegación actual. Null si tracking off. */
    fun getSessionId(): String? = tracking?.getSessionId()

    /**
     * Id del registro de analytics abierto: el `sessionId` que devolvió `POST /sdk/feedback`, que
     * la API guarda como `sdkSessionId` en el Feedback en que se convierte la sesión. No es
     * [getSessionId]. Null hasta que el backend acepta el primer lote, de nuevo al cerrar la
     * sesión, y siempre en dry-run (sin `InitOptions.analytics`): para saber también qué registro
     * se cerró, usa `InitOptions.onFeedbackSession`. Paridad con Web `getFeedbackSessionId()`.
     */
    fun getFeedbackSessionId(): String? = feedbackSink?.currentSessionId()

    /** Avisa al host del registro abierto o cerrado; un fallo del host no corta el envío. */
    private fun notifyFeedbackSession(sessionId: String, status: FeedbackSessionStatus) {
        try {
            onFeedbackSession?.invoke(FeedbackSession(sessionId, status))
        } catch (t: Throwable) {
            log("analytics · onFeedbackSession threw", t.message)
        }
    }

    /**
     * Light or dark popup and survey from the app, at any time (for apps with their own dark mode
     * toggle). [Appearance.System] follows the device; `null` goes back to the survey Style
     * colours. An open popup's frame recolours right away; the survey takes the mode when the
     * next popup opens. Paridad con Web `setAppearance()`.
     */
    fun setAppearance(appearance: Appearance?) {
        SdkRuntime.appearance = appearance
    }

    /** The app's current [Appearance] (`null` = the survey Style colours decide). */
    fun getAppearance(): Appearance? = SdkRuntime.appearance

    /**
     * Activa/desactiva el tracking (identidad + sesión). Kill-switch del contrato §7bis.
     * Al revocar el consentimiento se cierra la sesión en curso (último lote con
     * `completed:true`); al concederlo se abre una nueva (`session_start`).
     */
    fun setTrackingEnabled(enabled: Boolean) {
        if (!enabled) closeSession(SessionEndReason.TRACKING_DISABLED)
        tracking?.setTrackingEnabled(enabled)
        if (enabled) openSession(SessionStartReason.TRACKING_ENABLED)
        // El lookup de geo se aplaza hasta que haya consentimiento.
        if (enabled) resolveGeo()
    }

    /**
     * Geolocalización por IP (país/ciudad para analytics). La caché persistente es local y se
     * aplica siempre que `geolocation` no esté desactivado. El lookup a terceros (ipapi.co →
     * ipwho.is → ipinfo.io, fallback con timeout) solo se hace si el dato se va a ENVIAR:
     * analytics configurado + tracking activo + caché ausente o caducada. Una vez por instancia.
     * Paridad con Web `resolveGeo()`.
     */
    private fun resolveGeo() {
        val storage = resolvedStorage ?: return
        val manager = analytics ?: return
        if (!geoEnabled) return
        val cached = readCachedGeo(storage, currentTimeMillis())
        if (cached != null) {
            manager.updateDevice(cached)
            return
        }
        if (!geoWanted || geoLookupStarted) return
        if (tracking?.isTrackingEnabled() != true) return
        if (analyticsHeld) return // DD-828: sin analytics no se consulta a terceros
        geoLookupStarted = true
        debugGeoLookupCount++
        val lookup = debugGeoLookup ?: { collectGeoInfo() }
        scope.launch {
            try {
                val geo = lookup()
                if (geo != null) {
                    analytics?.updateDevice(geo)
                    writeCachedGeo(storage, geo, currentTimeMillis())
                }
            } catch (_: Throwable) {}
        }
    }

    // ───────── Analytics (canal separado del feedback, vinculado por user_id) ─────────

    /** Registra un evento de analítica (modelo GA: nombre + params). No-op si tracking off. */
    fun track(name: String, params: Map<String, Any?>? = null) {
        if (tracking?.isTrackingEnabled() != true) return
        if (collectAnalytics == CollectAnalytics.OFF) return
        analytics?.track(name, params)
    }

    private fun trackSurveyEvent(name: String, popup: PopupDefinition) {
        track(name, mapOf("survey_id" to popup.surveyId, "popup_id" to popup.id))
    }

    /** User attributes para breakdowns (registration_status, pass_type, sector, pass_status…). */
    fun setUserAttributes(attributes: Map<String, Any?>) {
        if (tracking?.isTrackingEnabled() != true) return
        if (collectAnalytics == CollectAnalytics.OFF) return
        analytics?.setUserAttributes(attributes)
    }

    /**
     * Info interna del usuario que solo conoce el host (plan, edad, idioma preferido…), persistida
     * en el Contact del backend para segmentación/targeting de popups. Identificada por el
     * `userId` del init. Solo envía si los atributos cambiaron. No-op si tracking off o sin userId.
     *
     * @return `true` si se envió al backend, `false` si no hubo cambios o está deshabilitado.
     */
    suspend fun setContactAttributes(attributes: Map<String, Any?>): Boolean {
        if (tracking?.isTrackingEnabled() != true) return false
        val manager = contact ?: return false
        return runCatching { manager.setAttributes(attributes) }.getOrDefault(false)
    }

    /** Crea el ContactManager solo para usuarios identificados (userId del host). */
    private fun buildContactManager(
        userId: String?,
        publicKey: String?,
        storage: KeyValueStorage,
    ): ContactManager? {
        if (userId.isNullOrBlank()) return null
        return ContactManager(
            storage = storage,
            publicKey = publicKey ?: "",
            userId = userId,
            post = { body -> popupsService.postContact(body) },
        )
    }

    /**
     * Registra/actualiza una métrica (valor medible del host) → campo dedicado
     * `feedback.metrics` del body. Persistente (se reenvía en cada flush) y sobrescribe por key.
     */
    fun setMetric(key: String, value: Any?) {
        if (tracking?.isTrackingEnabled() != true) return
        if (collectAnalytics == CollectAnalytics.OFF) return
        analytics?.setMetric(key, value)
        log("analytics · setMetric:", "$key=$value")
    }

    /** Reporta un error del host (manejado o no) → evento `deepdots_app_crash`. No-op si tracking off. */
    fun reportError(
        error: Throwable,
        severity: String = "error",
        handled: Boolean = true,
        context: Map<String, Any?>? = null,
    ) {
        if (tracking?.isTrackingEnabled() != true) return
        crashReporter?.reportError(error, severity, handled, context)
    }

    /** Marca el inicio de un mini-service; etiqueta los eventos siguientes. No-op si tracking off. */
    fun enterMiniService(name: String, entryPointType: String? = null) {
        if (tracking?.isTrackingEnabled() != true) return
        analytics?.enterMiniService(name, entryPointType)
        SdkRuntime.miniService = analytics?.getMiniService() // se inyecta en la metadata del survey (#33)
    }

    /** Cierra el mini-service `name` (emite `mini_service_exit` con duración, #27). No-op si tracking off o si ese no está activo. */
    fun exitMiniService(name: String) {
        if (tracking?.isTrackingEnabled() != true) return
        analytics?.exitMiniService(name)
        SdkRuntime.miniService = analytics?.getMiniService() // el actual pasa a ser el siguiente más reciente (o null)
    }

    /** Findability (#31/#35): registra una búsqueda. `has_results` se deriva de `resultsCount`. */
    fun trackSearch(query: String, resultsCount: Int, params: Map<String, Any?>? = null) {
        track("deepdots_search", buildMap<String, Any?> {
            put("query", query)
            put("results_count", resultsCount)
            put("has_results", resultsCount > 0)
            params?.let { putAll(it) }
        })
    }

    /** Findability friction (#34/#35): señal de fricción con su `friction_topic`. */
    fun trackFindabilityFriction(frictionTopic: String, params: Map<String, Any?>? = null) {
        track("deepdots_findability_friction", buildMap<String, Any?> {
            put("friction_topic", frictionTopic)
            params?.let { putAll(it) }
        })
    }

    /** Funnel: un paso del embudo, correlacionado por `taskId`. El backend reconstruye conversión/drop-off/tiempo. */
    fun trackFunnelStep(funnel: String, step: String, taskId: String, params: Map<String, Any?>? = null) {
        track("deepdots_funnel_step", buildMap<String, Any?> {
            put("funnel", funnel)
            put("step", step)
            put("task_id", taskId)
            params?.let { putAll(it) }
        })
    }

    /**
     * Product Effectiveness: una interacción significativa del usuario (`interaction_type` es la
     * dimensión de agrupación, p. ej. `get_help`, `homepage`, `contact_support`).
     *
     * Existe como evento RESERVADO para que la convención no la invente cada host: un `track()`
     * custom acaba como `deepdots_event_…` y no lo cuenta la analítica de effectiveness.
     * Un `interactionType` vacío se descarta con warning (no aporta dato agrupable).
     */
    fun trackMeaningfulInteraction(interactionType: String, params: Map<String, Any?>? = null) {
        val type = interactionType.trim()
        if (type.isEmpty()) {
            // Siempre visible (como en `trackMessage`): es un error de integración del host.
            println("[DeepdotsPopups] trackMeaningfulInteraction discarded: empty interaction_type")
            return
        }
        track("deepdots_meaningful_interaction", buildMap<String, Any?> {
            put("interaction_type", type)
            params?.let { putAll(it) }
        })
    }

    /**
     * Messaging (#18–22): registra una etapa del funnel de una notificación (push/in-app).
     * No-op si tracking off. El evento se descarta (con warning) si el `channel` no es válido,
     * si ese `(message_id, stage)` ya se emitió en la sesión, o si el `message_id` ya se reportó
     * en otro canal — ver `MessageGuard`.
     */
    fun trackMessage(
        stage: String,
        id: String,
        title: String,
        channel: String,
        campaign: String? = null,
        value: Double? = null,
        currency: String? = null,
        params: Map<String, Any?>? = null,
    ) {
        val verdict = messageGuard.evaluate(stage, id, channel)
        if (verdict is MessageGuardVerdict.Discard) {
            println("[DeepdotsPopups] trackMessage discarded (${verdict.reason.name.lowercase()}): ${verdict.detail}")
            return
        }
        track("deepdots_message", com.deepdots.sdk.analytics.buildMessageParams(stage, id, title, channel, campaign, value, currency, params))
    }

    /**
     * Señal de "app a background" (el host la llama desde Activity.onStop /
     * applicationDidEnterBackground): FIN DE SESIÓN. Cierra la pantalla actual (page_view), los
     * mini-services (mini_service_exit), emite el engagement + `session_end` y envía el último
     * lote con `completed:true`.
     *
     * Es la única señal disponible en móvil: el kill de la app (swipe) NO da callback en ninguna
     * plataforma, así que esos registros nunca reciben el cierre y el backend necesita igualmente
     * su ventana de inactividad.
     *
     * ⚠️ NO la llames desde `applicationWillResignActive` / `onPause`: en iOS el estado
     * `inactive` es transitorio (llamada entrante, app switcher) y partiría la sesión en dos.
     */
    fun onBackground() {
        takeOverLifecycle()
        goBackground()
    }

    private fun goBackground() {
        cancelDelayedPopups("app to background")
        closeSession(SessionEndReason.BACKGROUND)
        engagement?.pause()
    }

    /**
     * Señal de "app a foreground" (Activity.onStart / applicationWillEnterForeground): reanuda
     * el engagement time y abre una sesión nueva si la anterior se cerró al ir a background. La
     * pantalla a la que vuelve el usuario (la última de `setPath()`) vuelve a contar desde ahora
     * y tendrá su `page_view` al salir de ella, aunque el host no vuelva a llamar a `setPath()`.
     */
    fun onForeground() {
        takeOverLifecycle()
        goForeground()
    }

    private fun goForeground() {
        engagement?.resume()
        openSession(SessionStartReason.FOREGROUND)
    }

    private fun takeOverLifecycle() {
        if (manualLifecycle) return
        manualLifecycle = true
        if (autoTrack.lifecycle) log("Manual onForeground/onBackground: automatic lifecycle off for this instance")
    }

    private fun autoLifecycleOn(): Boolean = initialized && autoTrack.lifecycle && !manualLifecycle

    /** Foreground detectado por la plataforma (no cuenta como llamada manual). */
    internal fun autoForeground() {
        if (!autoLifecycleOn()) return
        goForeground()
        processQueue()
    }

    /** Background detectado por la plataforma: fin de sesión, como `onBackground()`. */
    internal fun autoBackground() {
        if (!autoLifecycleOn()) return
        goBackground()
    }

    /**
     * `willResignActive` en iOS: llamada entrante, centro de control, selector de apps. Es
     * transitorio y NO cierra la sesión (la partiría en dos); solo se vacía el buffer por si la
     * app no vuelve.
     */
    internal fun autoInactive() {
        if (!autoLifecycleOn()) return
        flushAnalytics()
    }

    /**
     * Pantalla detectada (Activity / Fragment / view controller). Pasa por `screenName` y entra
     * como un `setPath()` que no cuenta como manual. Ignorada si el host ya usa `setPath()`.
     */
    internal fun autoScreen(detected: String) {
        if (!initialized || !autoTrack.screens || manualScreens) return
        val renamed = screenNameHook?.let { hook ->
            try {
                hook(detected)
            } catch (t: Throwable) {
                log("screenName threw; using the detected name", t.message ?: "unknown")
                null
            }
        }?.takeIf { it.isNotBlank() } ?: detected
        val path = if (renamed.startsWith("/")) renamed else "/$renamed"
        applyPath(path)
        autoScreenActive = true
    }

    /** Hay contexto otra vez (Activity resumed / app activa): la cola de popups puede seguir. */
    internal fun autoContextAvailable() {
        if (!initialized) return
        processQueue()
    }

    /** Devuelve a la cola los popups que esperaban contexto (antes de procesarla). */
    private fun releaseAwaitingContext() = queueLock.withLock {
        for (id in awaitingContext) if (!popupQueue.contains(id)) popupQueue.add(id)
        awaitingContext.clear()
    }

    /**
     * Cierre EXPLÍCITO de la sesión por parte del host (logout, fin de flujo…): emite
     * `session_end` y envía el último lote con `completed:true`.
     */
    fun endSession() {
        closeSession(SessionEndReason.MANUAL)
    }

    /**
     * Cambio de usuario (login / logout / cambio de cuenta). Cierra la sesión del usuario
     * anterior (`session_end` con `reason: user_change` + `completed:true`), cambia la identidad
     * y abre una sesión nueva. Sin `userId` vuelve al id anónimo del SDK.
     *
     * Equivale a un `init()` con otro `userId` (que por sí solo es un no-op: el SDK ya está
     * inicializado).
     */
    fun setUserId(userId: String? = null) {
        val next = userId?.takeIf { it.isNotBlank() }
        if (!initialized || next == clientUserId) return

        closeSession(SessionEndReason.USER_CHANGE)

        val enabled = tracking?.isTrackingEnabled() ?: true
        val storage = resolvedStorage ?: createDefaultStorage().also { resolvedStorage = it }
        clientUserId = next
        val tm = TrackingManager(storage = storage, clientUserId = next, enabled = enabled)
        tracking = tm
        SdkRuntime.userId = tm.getUserId()
        // El Contact solo existe para usuarios identificados.
        contact = buildContactManager(next, initOptions?.popupOptions?.publicKey, storage)
        SdkRuntime.sessionId = null
        // Atributos, métricas y protecciones de messaging pertenecían al usuario anterior.
        analytics?.resetUserScope()
        messageGuard.reset()

        log("tracking · user_change · user_id:", tm.getUserId() ?: "null")
        openSession(SessionStartReason.USER_CHANGE)
        // DD-714: las sesiones de popup del backend son por contact. Sin este GET con el id
        // nuevo, los eventos del popup del usuario recién identificado daban 406 y no se
        // guardaba ninguna impresión (ni arrancaba el cooldown del servidor).
        initOptions?.popupOptions?.publicKey?.takeIf { it.isNotBlank() }?.let { refreshPopups(it) }
    }

    /**
     * Cierra la sesión actual: vuelca todo lo que quedaba abierto y envía el último lote marcado
     * con `completed:true`, para que el backend cierre el registro. Los `sessionId` cacheados se
     * olvidan → el lote siguiente abre un registro nuevo.
     *
     * Idempotente: dos cierres seguidos no duplican el `session_end`.
     */
    private fun closeSession(reason: SessionEndReason) {
        if (!sessionOpen) return
        if (tracking?.isTrackingEnabled() != true) return
        sessionOpen = false

        navObserver?.stop() // cierra la pantalla actual → page_view
        navStarted = false
        analytics?.exitAllMiniServices() // → mini_service_exit con duración
        SdkRuntime.miniService = analytics?.getMiniService()
        // → user_engagement con el tiempo activo, SIN pantalla: el observador ya no tiene
        // (acaba de emitir su page_view), así que la última pantalla no se cuenta dos veces.
        flushEngagement()
        track("deepdots_session_end", mapOf("reason" to reason.wire))
        // El lote de cierre hace que el transporte olvide el feedbackSessionId (FeedbackSink).
        flushAnalytics(AnalyticsFlushMeta(final = true, sessionEnd = true))
        // El session_id de popups pertenecía a la sesión que se acaba de cerrar.
        tracking?.setSessionId(null)
        SdkRuntime.sessionId = null
        log("tracking · session_end:", reason.wire)
    }

    /**
     * Abre sesión (`session_start`) si no hay una abierta y el tracking está activo. Idempotente.
     * El `reason` dice por qué empieza (ver [SessionStartReason]):
     *  - `cold_start`: init() (arranque de la app).
     *  - `foreground`: onForeground() tras un cierre (onBackground() o endSession()).
     *  - `tracking_enabled`: setTrackingEnabled(true) (consentimiento concedido).
     *  - `user_change`: setUserId(), tras cerrar la sesión del usuario anterior.
     */
    private fun openSession(reason: SessionStartReason) {
        if (sessionOpen) return
        if (tracking?.isTrackingEnabled() != true) return
        sessionOpen = true
        lastEngagementAt = nowMs()
        track("deepdots_session_start", mapOf("reason" to reason.wire))
        log("tracking · session_start:", reason.wire)
        // El cierre anterior dejó sin pantalla al observador: sin esto, la pantalla en la que
        // está el usuario al reabrir (vuelta del background, cambio de usuario) no contaba hasta
        // el siguiente setPath(), que además la tomaba como la primera y no emitía su page_view.
        navObserver?.let { obs ->
            obs.restart()
            if (obs.current() != null) navStarted = true
        }
    }

    /**
     * Emite `user_engagement` con el tiempo activo acumulado (#8) y la pantalla en curso:
     * `screen` y `path` (los mismos que llevará su `page_view`) y `screen_seconds` (lo que lleva
     * en ella, medido como el `duration_seconds` del `page_view`). Los tres van juntos o ninguno.
     *
     * El `page_view` sale al SALIR de la pantalla; si el cierre no llega nunca (app matada en
     * foreground: crash, OOM, cerrada desde el selector de apps en iOS sin pasar por background;
     * o congelada por el sistema antes de que salga el lote de cierre), la última pantalla de la
     * sesión se perdía y una visita de una sola pantalla se quedaba sin ninguna. Con la pantalla
     * en el latido, el backend la reconstruye.
     *
     * En el cierre (`closeSession`) el observador ya emitió el `page_view` y no tiene pantalla,
     * así que ese engagement va sin `screen`: nunca se cuenta dos veces. Tampoco se emite un
     * `page_view` aquí, por lo mismo. Paridad con Web (`flushEngagement` en deepdots-popups.ts).
     */
    private fun flushEngagement() {
        if (tracking?.isTrackingEnabled() != true) return
        val ms = engagement?.consume() ?: 0L
        if (ms > 0) {
            val current = navObserver?.current()
            val params = buildMap<String, Any?> {
                put("engagement_time_msec", ms)
                if (current != null) {
                    put("screen", current.screen)
                    put("path", current.path)
                    put("screen_seconds", current.seconds)
                }
            }
            track("deepdots_user_engagement", params)
            lastEngagementAt = nowMs()
        }
    }

    /** Tick del flush periódico: latido de engagement si toca, y envío de lo acumulado. */
    private fun analyticsFlushTick() {
        if (sessionOpen && engagement?.isActive() == true &&
            nowMs() - lastEngagementAt >= ANALYTICS_HEARTBEAT_MS
        ) {
            flushEngagement()
        }
        flushAnalytics()
    }

    private fun nowMs(): Long = debugNow?.invoke() ?: currentTimeMillis()

    /** Payload que se ENVIARÍA al endpoint de analytics (no envía ni vacía el buffer). */
    fun previewAnalytics(): AnalyticsEnvelope =
        analytics?.buildPayload(analyticsIdentity())
            ?: AnalyticsEnvelope(context = AnalyticsContext(platform = "unknown"), events = emptyList())

    /**
     * Envía el lote acumulado de analytics y vacía el buffer. Un lote que falle por red o 5xx se
     * re-encola para el flush siguiente. `sessionEnd` marca el body con `completed:true`.
     */
    fun flushAnalytics(meta: AnalyticsFlushMeta = AnalyticsFlushMeta()) {
        if (tracking?.isTrackingEnabled() != true) return
        // DD-828: apagado (o apagado la última vez, hasta que el GET confirme): no sale nada.
        if (analyticsHeld) return
        analytics?.flush(analyticsIdentity(), meta)
    }

    private fun analyticsIdentity(): AnalyticsIdentity =
        AnalyticsIdentity(userId = tracking?.getUserId(), sessionId = tracking?.getSessionId())

    fun initialize(options: InitOptions) {
        init(options)
    }

    fun autoLaunch() {
        if (!ensureInitialized()) return
        if (!popupsLoaded) {
            pendingAutoLaunch = true
            log("Auto-launch deferred until popups are loaded")
            return
        }
        startAutoLaunch()
    }

    fun attachContext(context: PlatformContext) {
        if (!manualContext) {
            manualContext = true
            log("Manual attachContext: the detected context is no longer used")
        }
        useContext(context)
    }

    /** Contexto explícito (attachContext / show / trigger) sin fijarlo como manual. */
    private fun useContext(context: PlatformContext) {
        initOptionsContextCache = context
        log("Context attached")
        processQueue()
    }

    /** Contexto para la cola: el manual si lo hay; si no, el detectado o el último usado. */
    private fun queueContext(): PlatformContext? =
        chooseContext(manualContext, initOptionsContextCache, if (manualContext) null else detectedPlatformContext())

    fun on(event: Event, listener: (EventData) -> Unit) {
        scope.launch { eventBus.on(event, listener) }
    }

    fun off(event: Event, listener: (EventData) -> Unit) {
        scope.launch { eventBus.off(event, listener) }
    }

    fun show(options: ShowOptions, context: PlatformContext) {
        if (!ensureInitialized()) return
        useContext(context)
        val popup = findPopupDefinition(options.surveyId)
        if (popup == null) {
            log("Popup not found for surveyId", options.surveyId)
            return
        }
        showDefinition(popup, context, options.data ?: emptyMap())
    }

    fun showByPopupId(popupId: String, context: PlatformContext) {
        if (!ensureInitialized()) return
        useContext(context)
        val popup = popupDefinitions[popupId]
        if (popup == null) {
            log("Popup definition not found", popupId)
            return
        }
        showDefinition(popup, context)
    }

    fun triggerSurvey(surveyId: String, context: PlatformContext, popupId: String? = null) {
        if (!ensureInitialized()) return
        useContext(context)
        val popup = findPopupDefinition(surveyId, popupId)
        if (popup == null) {
            log("No popup definition for trigger", "surveyId=$surveyId popupId=$popupId")
            return
        }
        if (!shouldShow(popup)) {
            log("Conditions prevented showing popup", popup.id)
            return
        }
        showDefinition(popup, context)
    }

    fun triggerEvent(eventName: String) {
        if (!ensureInitialized()) return
        val normalized = eventName.trim()
        if (normalized.isEmpty()) {
            log("Ignoring empty event trigger name")
            return
        }
        if (bufferIfAwaitingPopups(PendingTrigger.Event(normalized))) return
        evaluateEvent(normalized)
    }

    private fun evaluateEvent(normalized: String) {
        val matched = popupDefinitions.values.firstOrNull { popup ->
            popup.triggers.any { trigger ->
                trigger is Trigger.Event && trigger.name.trim() == normalized
            } && shouldShow(popup)
        }

        if (matched == null) {
            log("No eligible event popup", normalized)
            return
        }
        val trigger = matched.triggers.firstOrNull { it is Trigger.Event && it.name.trim() == normalized }
        enqueueAfterDelay(matched, trigger?.delaySeconds ?: 0.0)
    }

    fun triggerClick(targetId: String) {
        if (!ensureInitialized()) return
        val normalized = targetId.trim()
        if (normalized.isEmpty()) {
            log("Ignoring empty click trigger id")
            return
        }
        if (bufferIfAwaitingPopups(PendingTrigger.Click(normalized))) return
        evaluateClick(normalized)
    }

    private fun evaluateClick(normalized: String) {
        val matched = popupDefinitions.values.firstOrNull { popup ->
            popup.triggers.any { trigger ->
                trigger is Trigger.Click && trigger.targetId.trim() == normalized
            } && shouldShow(popup)
        }

        if (matched == null) {
            log("No eligible click popup", normalized)
            return
        }
        val trigger = matched.triggers.firstOrNull { it is Trigger.Click && it.targetId.trim() == normalized }
        enqueueAfterDelay(matched, trigger?.delaySeconds ?: 0.0)
    }

    /**
     * Records that a survey has been completed for the current user.
     *
     * You normally do **not** need to call this from host code: the SDK invokes it
     * automatically when the underlying survey emits `survey_completed` or when the
     * user taps the "Complete" action. It is exposed publicly only for unusual
     * integrations that bypass the normal completion flow.
     */
    fun markSurveyAnswered(surveyId: String) {
        answeredSurveys += surveyId
        markSurveyProgress(surveyId, TriggerConditionStatus.COMPLETED)
        log("Marked survey answered", surveyId)
    }

    fun close(context: PlatformContext) {
        dismissPopup(context)
    }

    fun setPath(path: String?) {
        if (!manualScreens) {
            manualScreens = true
            if (autoScreenActive) {
                // La pantalla detectada no era del host: se descarta sin page_view ni trigger
                // `exit` (un host que ya llamaba a setPath no ve datos nuevos).
                navObserver?.discard()
                navStarted = false
                currentPath = null
                autoScreenActive = false
            }
            if (autoTrack.screens) log("Manual setPath: automatic screens off for this instance")
        }
        applyPath(path)
    }

    private fun applyPath(path: String?) {
        // Fase 2: alimentar el observador de navegación (su propia dedup/normalización).
        path?.let { feedNavigation(it) }
        val normalizedPath = normalizeUrl(path ?: "")
        if (normalizedPath == currentPath) return

        val previousPath = currentPath
        // Un popup esperando su retraso pertenece a la pantalla en la que saltó el trigger.
        cancelDelayedPopups("route changed")
        if (!previousPath.isNullOrBlank()) {
            queueExitPopups(previousPath)
        }

        currentPath = normalizedPath.ifBlank { null }
        scrollTriggeredPopupIds.clear()
        forgetPendingScroll()
        log("Path updated", currentPath ?: "null")
        processDeferredExitQueue()

        if (initOptions?.autoLaunch == true) {
            startAutoLaunch()
        }
    }

    private fun feedNavigation(path: String) {
        val obs = navObserver ?: return
        if (!navStarted) {
            obs.begin(path)
            navStarted = true
        } else {
            obs.visit(path)
        }
    }

    fun onScroll(percentage: Int) {
        if (!ensureInitialized()) return
        val pct = percentage.coerceIn(0, 100)
        if (bufferIfAwaitingPopups(PendingTrigger.Scroll(pct))) return
        evaluateScroll(pct)
    }

    private fun evaluateScroll(pct: Int) {
        popupDefinitions.values.forEach { popup ->
            popup.triggers.forEach { trigger ->
                if (trigger is Trigger.Scroll) {
                    if (scrollTriggeredPopupIds.contains(popup.id)) return@forEach
                    if (pct >= trigger.percentage && shouldShow(popup)) {
                        scrollTriggeredPopupIds += popup.id
                        enqueueAfterDelay(popup, trigger.delaySeconds)
                    }
                }
            }
        }
    }

    fun onExit() {
        if (!ensureInitialized()) return
        val sourcePath = currentPath ?: return
        queueExitPopups(sourcePath)
    }

    fun surveyCompletedFromJs(surveyId: String) {
        val popup = findPopupDefinition(surveyId) ?: return
        completeSurvey(popup, dismissAfter = false)
    }

    fun debugListPopups(): List<PopupDefinition> = popupDefinitions.values.toList()

    /** Solo test: carga definiciones directamente (los popups vienen de la API en producción). */
    internal fun debugLoadPopups(defs: List<PopupDefinition>) = loadPopupDefinitions(defs)

    /** Solo test: la definición tal como quedó cargada (tras la normalización de la carga). */
    internal fun debugLoadedPopup(popupId: String): PopupDefinition? = popupDefinitions[popupId]

    /** Solo test: reloj del latido y del engagement (null = reloj real). */
    internal var debugNow: (() -> Long)? = null

    /** Solo test: un tick del flush periódico, sin esperar a los 30 s del bucle. */
    internal fun debugAnalyticsFlushTick() = analyticsFlushTick()

    /** Test seam: sustituye el lookup de geo por IP (sin red). Se fija ANTES de `init()`. */
    internal var debugGeoLookup: (suspend () -> com.deepdots.sdk.analytics.GeoInfo?)? = null

    /** Test seam: lookups de geo arrancados por esta instancia (se cuenta de forma síncrona). */
    internal var debugGeoLookupCount = 0
        private set

    /** Solo test: techo de la espera del GET de popups al POST de contact (por defecto [CONTACT_SYNC_TIMEOUT_MS]). */
    internal var debugContactSyncTimeoutMs: Long? = null

    /** Solo test: esperas entre reintentos del GET de popups (por defecto [POPUPS_FETCH_RETRY_DELAYS_MS]). */
    internal var debugPopupsFetchRetryDelaysMs: List<Long>? = null

    /** Solo test: observa cada lote de analytics (envelope + meta) antes de que salga por el sink. */
    internal var debugAnalyticsFlushListener: ((AnalyticsEnvelope, AnalyticsFlushMeta) -> Unit)? = null

    /** Seam de test: recibe las líneas del dry-run en vez de `println` (solo se llama con `debug`). */
    internal var debugDryRunLog: ((String) -> Unit)? = null

    /**
     * Solo test: scope del transporte de analytics (p. ej. `Dispatchers.Unconfined` para que cada
     * flush termine de enviar antes de volver). Se fija ANTES de `init()`.
     */
    internal var debugTransportScope: CoroutineScope? = null

    /** Solo test: sustituye el cliente HTTP por un doble (para observar los bodies enviados). */
    internal fun debugSetPopupsService(service: PopupsService) {
        popupsService = service
    }

    internal fun debugQueuedPopupIds(): List<String> = queueLock.withLock { popupQueue.toList() }

    internal fun debugDelayedPopupIds(): List<String> = queueLock.withLock { delayedPopupJobs.keys.toList() }

    /** Solo test: disparos guardados a la espera de que lleguen las definiciones. */
    internal fun debugPendingTriggerCount(): Int = pendingTriggersLock.withLock { pendingTriggers.size }

    internal fun debugDeferredExitQueue(): List<String> = getDeferredExitQueue().map { "${it.id}@${it.sourcePath}" }

    internal fun debugProgressStatus(surveyId: String): TriggerConditionStatus? = surveyProgress[surveyId]?.status

    internal fun debugLastShownAt(popupId: String): Long? = getLastShown(popupId)

    internal fun debugShouldShowPopup(
        popupId: String,
        pathOverride: String? = null,
        skipPathCheck: Boolean = false,
    ): Boolean {
        val popup = popupDefinitions[popupId] ?: return false
        return shouldShow(popup, pathOverride = pathOverride, skipPathCheck = skipPathCheck)
    }

    internal fun debugHandleSurveyRuntimeEvent(popupId: String, name: String, payload: String? = null) {
        val popup = popupDefinitions[popupId] ?: return
        handleSurveyRuntimeEvent(popup, name, payload)
    }

    internal fun debugParseServerPayload(payload: String): List<PopupDefinition> = parseServerPopups(payload)

    /** Lo que acepta `GET /sdk/popups` por popup: el schema de release se genera de aquí (MF-3242). */
    internal fun debugServerPopupDescriptor(): SerialDescriptor = ServerPopupDto.serializer().descriptor
    internal fun debugServerStyleDescriptor(): SerialDescriptor = ServerStyleDto.serializer().descriptor

    private fun startAutoLaunch() {
        autoLaunchStarted = true
        triggerJobs.forEach { it.cancel() }
        triggerJobs.clear()

        popupDefinitions.values.forEach { popup ->
            popup.triggers.forEach { trigger ->
                when (trigger) {
                    is Trigger.TimeOnPage -> scheduleTimeOnPage(popup, trigger)
                    is Trigger.Scroll -> log("Registered Scroll trigger", popup.id)
                    is Trigger.Exit -> log("Registered Exit trigger", popup.id)
                    is Trigger.Event -> log("Registered Event trigger", "${popup.id}:${trigger.name}")
                    is Trigger.Click -> log("Registered Click trigger", "${popup.id}:${trigger.targetId}")
                }
            }
        }
    }

    private fun scheduleTimeOnPage(popup: PopupDefinition, trigger: Trigger.TimeOnPage) {
        val delayMs = (trigger.seconds * 1000.0).toLong().coerceAtLeast(0L)
        val job = scope.launch {
            delay(delayMs)
            if (shouldShow(popup)) {
                enqueueAfterDelay(popup, trigger.delaySeconds)
            }
        }
        triggerJobs += job
    }

    private fun loadPopupDefinitions(definitions: List<PopupDefinition>) {
        val normalized = definitions.mapNotNull(::normalizePopupDefinition)
        // Definiciones y fin de la espera bajo el mismo lock: un disparo concurrente o se guarda
        // (y entra en este replay) o ya ve las definiciones. Nunca se queda en el buffer sin replay.
        val replay = pendingTriggersLock.withLock {
            popupDefinitions.clear()
            normalized.forEach { popup -> popupDefinitions[popup.id] = popup }
            awaitingPopups = false
            pendingTriggers.toList().also { pendingTriggers.clear() }
        }
        popupsLoaded = true
        processDeferredExitQueue()
        log("Loaded popups", popupDefinitions.keys.joinToString())
        replayPendingTriggers(replay)
    }

    /**
     * Guarda [trigger] si las definiciones aún no han llegado. Devuelve `true` si lo guardó (el
     * llamador no debe evaluarlo ahora) y `false` si no hay carga en vuelo (se evalúa ya, como
     * siempre: tras cargar, o tras un fallo, o sin publicKey).
     */
    private fun bufferIfAwaitingPopups(trigger: PendingTrigger): Boolean {
        var dropped: PendingTrigger? = null
        val buffered = pendingTriggersLock.withLock {
            if (!awaitingPopups) return@withLock false
            if (trigger is PendingTrigger.Scroll) {
                // El scroll es un nivel, no un suceso: basta con el máximo alcanzado en la pantalla.
                val index = pendingTriggers.indexOfFirst { it is PendingTrigger.Scroll }
                if (index >= 0) {
                    val current = pendingTriggers[index] as PendingTrigger.Scroll
                    if (trigger.percentage > current.percentage) pendingTriggers[index] = trigger
                    return@withLock true
                }
            }
            if (pendingTriggers.size >= MAX_PENDING_TRIGGERS) dropped = pendingTriggers.removeFirst()
            pendingTriggers.addLast(trigger)
            true
        }
        if (buffered) log("Popups not loaded yet; trigger buffered", trigger)
        dropped?.let { log("Pending trigger buffer full; dropped oldest", it) }
        return buffered
    }

    /** El nivel de scroll guardado era de la pantalla que se deja: no aplica a la nueva. */
    private fun forgetPendingScroll() {
        pendingTriggersLock.withLock { pendingTriggers.removeAll { it is PendingTrigger.Scroll } }
    }

    /** La carga falló: sin definiciones no habrá replay, así que se descarta y se deja de guardar. */
    private fun dropPendingTriggers() {
        val dropped = pendingTriggersLock.withLock {
            awaitingPopups = false
            pendingTriggers.size.also { pendingTriggers.clear() }
        }
        if (dropped > 0) log("Popups failed to load; dropped pending triggers", dropped)
    }

    /** Reproduce por la evaluación normal (segmentos, cooldowns y condiciones con el estado de AHORA). */
    private fun replayPendingTriggers(triggers: List<PendingTrigger>) {
        if (triggers.isEmpty()) return
        log("Replaying triggers received before popups loaded", triggers.size)
        triggers.forEach { trigger ->
            when (trigger) {
                is PendingTrigger.Event -> evaluateEvent(trigger.name)
                is PendingTrigger.Click -> evaluateClick(trigger.targetId)
                is PendingTrigger.Exit -> queueExitPopups(trigger.sourcePath)
                is PendingTrigger.Scroll -> evaluateScroll(trigger.percentage)
            }
        }
        // Una salida sin retraso no programa corrutina: la muestra processDeferredExitQueue(), que
        // setPath() llama con la ruta ya nueva. Aquí la ruta actual ya es la de destino, pero la
        // pasada de loadPopupDefinitions() fue ANTES de este replay, así que hay que repetirla.
        if (triggers.any { it is PendingTrigger.Exit }) processDeferredExitQueue()
    }

    private fun normalizePopupDefinition(definition: PopupDefinition): PopupDefinition? {
        val normalizedTriggers = normalizeTriggers(definition)
        if (normalizedTriggers.isEmpty()) {
            log("Ignoring popup without valid triggers", definition.id)
            return null
        }

        // `distinct()`: el parser ya da `conditions` y `legacyConditions` con la misma lista, y una
        // definición normalizada vuelve a pasar por aquí al cargarse.
        val normalizedLegacyConditions = (definition.legacyConditions + definition.conditions)
            .filter { it.cooldownDays >= 0 }
            .distinct()
        val normalizedCooldown = definition.cooldown.filter { it.cooldownDays >= 0 }

        return definition.copy(
            trigger = normalizedTriggers.firstOrNull(),
            triggers = normalizedTriggers,
            conditions = normalizedLegacyConditions,
            legacyConditions = normalizedLegacyConditions,
            cooldown = normalizedCooldown,
        )
    }

    private fun normalizeTriggers(definition: PopupDefinition): List<Trigger> {
        // La normalización tiene que ser idempotente: `parseServerPopups` ya devuelve el popup
        // normalizado (con `trigger` = el primero de `triggers`) y `loadPopupDefinitions` lo
        // normaliza otra vez. Antes `trigger` se sumaba de nuevo a `triggers`: un `time_on_page`
        // que la API manda una vez programaba dos temporizadores que saltaban a la vez, y sin la
        // comprobación de "un popup a la vez" (≤ 0.7.5) el popup salía dos veces al arrancar.
        val rawTriggers = buildList {
            definition.trigger?.takeIf { it !in definition.triggers }?.let(::add)
            addAll(definition.triggers)
        }

        return rawTriggers.mapNotNull { trigger ->
            when (trigger) {
                is Trigger.TimeOnPage -> Trigger.TimeOnPage(trigger.seconds.coerceAtLeast(0.0), safeDelay(trigger.delaySeconds))
                is Trigger.Scroll -> Trigger.Scroll(trigger.percentage.coerceIn(0, 100), safeDelay(trigger.delaySeconds))
                is Trigger.Exit -> Trigger.Exit(delaySeconds = safeDelay(trigger.delaySeconds))
                is Trigger.Event -> trigger.name.trim().takeIf { it.isNotEmpty() }?.let { Trigger.Event(it, safeDelay(trigger.delaySeconds)) }
                is Trigger.Click -> trigger.targetId.trim().takeIf { it.isNotEmpty() }?.let { Trigger.Click(it, safeDelay(trigger.delaySeconds)) }
            }
        }
    }

    /**
     * Encola `popup` ya, o tras el "Delay (seconds)" del Admin (paridad con Web `showAfterDelay`).
     * Mientras espera: el mismo popup no se programa dos veces (manda el primer vencimiento), y
     * cambiar de ruta (`setPath`) o pasar a background lo cancela. Al vencer se vuelve a evaluar
     * todo (segmentos, idioma, cooldowns); si el popup se mostró entretanto, se descarta; y si hay
     * otro abierto, `showDefinition` lo salta sin efectos, igual que hoy.
     */
    private fun enqueueAfterDelay(popup: PopupDefinition, delaySeconds: Double) {
        val delayMs = (safeDelay(delaySeconds) * 1000.0).roundToLong()
        if (delayMs <= 0L) {
            enqueuePopup(popup.id)
            return
        }
        val firedAt = currentTimeMillis()
        val path = currentPath
        val scheduled = queueLock.withLock {
            if (delayedPopupJobs[popup.id]?.isActive == true) {
                false
            } else {
                delayedPopupJobs[popup.id] = scope.launch {
                    delay(delayMs)
                    val stillPending = queueLock.withLock { delayedPopupJobs.remove(popup.id) != null }
                    if (stillPending) showDelayedPopup(popup.id, firedAt, path)
                }
                true
            }
        }
        log(if (scheduled) "Popup delayed ${delayMs}ms" else "Popup already waiting for its delay", popup.id)
    }

    private fun showDelayedPopup(popupId: String, firedAt: Long, path: String?) {
        val popup = popupDefinitions[popupId] ?: return
        if (currentPath != path) {
            log("Delayed popup dropped: route changed", popupId)
            return
        }
        if (!shouldShow(popup)) {
            log("Delayed popup dropped by conditions at due time", popupId)
            return
        }
        if ((getLastShown(popupId) ?: 0L) >= firedAt) {
            log("Delayed popup dropped: already shown while waiting", popupId)
            return
        }
        enqueuePopup(popupId)
    }

    private fun cancelDelayedPopups(reason: String) {
        val cancelled = queueLock.withLock {
            val ids = delayedPopupJobs.keys.toList()
            delayedPopupJobs.values.forEach { it.cancel() }
            delayedPopupJobs.clear()
            ids
        }
        cancelled.forEach { log("Delayed popup cancelled ($reason)", it) }
    }

    private fun enqueuePopup(popupId: String) {
        val added = queueLock.withLock {
            if (popupQueue.contains(popupId)) false else popupQueue.add(popupId)
        }
        if (added) processQueue()
    }

    private fun processQueue() {
        // En iOS el contexto detectado se resuelve en el hilo principal (showDefinition); aquí
        // solo se mira si puede haberlo.
        if (initOptionsContextCache == null && (manualContext || !hasDetectedPlatformContext())) return
        releaseAwaitingContext()
        val start = queueLock.withLock {
            if (processingQueue) false else true.also { processingQueue = true }
        }
        if (!start) return

        scope.launch {
            while (true) {
                // Sacar y apagar el flag en el mismo bloque: si no, un enqueue entre el ultimo
                // removeFirst y `processingQueue = false` se quedaba en la cola sin procesar.
                val popupId = queueLock.withLock {
                    popupQueue.removeFirstOrNull().also { if (it == null) processingQueue = false }
                } ?: break
                val popup = popupDefinitions[popupId] ?: continue
                showDefinition(popup, null)
                delay(300L)
            }
        }
    }

    /** [explicit] null = el de la cola ([queueContext]), resuelto en el hilo principal. */
    private fun showDefinition(
        popup: PopupDefinition,
        explicit: PlatformContext?,
        extra: Map<String, Any?> = emptyMap(),
    ) {
        if (explicit != null) initOptionsContextCache = explicit
        // Un popup a la vez (paridad con Web 1.17.2, MF-3245/MF-3246): con otro abierto, este se
        // salta SIN efectos (ni `PopupShown`, ni SHOWED, ni cooldown). Antes el mismo trigger con
        // su popup abierto lo pintaba otra vez encima y contaba dos SHOWED. La comprobación mira
        // la ventana real (contenedor / view controller del SDK), en el hilo principal, y en el
        // mismo bloque que pinta: dos disparos seguidos no pueden pasar los dos.
        scope.launch(Dispatchers.Main) {
            val context = explicit ?: queueContext() ?: run {
                // Sin pantalla en la que pintar (app en background, entre Activities): vuelve a
                // la cola y sale cuando la plataforma avise de que hay contexto.
                queueLock.withLock { if (!awaitingContext.contains(popup.id)) awaitingContext += popup.id }
                log("No context to show the popup yet; queued", popup.id)
                return@launch
            }
            initOptionsContextCache = context
            if (isPopupShowing(context)) {
                log("Another popup is open; skipped", popup.id)
                return@launch
            }
            surveyToPopupId[popup.surveyId] = popup.id
            setLastShown(popup.id, currentTimeMillis())

            // A analítica para la participación (contestados / mostrados), DD-633: el SHOWED de
            // la API de popups no llega a App Analytics. Espejo del SDK Web.
            trackSurveyEvent("deepdots_survey_shown", popup)

            scope.launch {
                eventBus.emit(
                    Event.PopupShown,
                    EventData(
                        popupId = popup.id,
                        surveyId = popup.surveyId,
                        productId = popup.productId,
                        extra = extra,
                    ),
                )

                val publicKey = initOptions?.popupOptions?.publicKey
                if (!publicKey.isNullOrBlank()) {
                    try {
                        val returnedSessionId = popupsService.postPopupEvent(
                            publicKey = publicKey,
                            status = "SHOWED",
                            popupId = popup.id,
                            userId = tracking?.getUserId() ?: SdkRuntime.userId,
                        )
                        // El backend devuelve el sessionId (lo cose por user_id); lo cacheamos.
                        if (returnedSessionId != null) {
                            tracking?.setSessionId(returnedSessionId)
                            SdkRuntime.sessionId = tracking?.getSessionId()
                        }
                    } catch (t: Throwable) {
                        log("Error posting showed event", t.message ?: "unknown")
                    }
                }
            }

            PopupRenderer.show(
                popup = popup,
                context = context,
                onAction = { action -> handleAction(popup, action) },
                onSurveyEvent = { name, payload -> handleSurveyRuntimeEvent(popup, name, payload) },
                onDismiss = { },
            )
        }
    }

    private fun handleAction(popup: PopupDefinition, action: Action) {
        val extra = mutableMapOf<String, Any?>()
        val context = initOptionsContextCache

        when (action) {
            is Action.Accept -> {
                extra["action"] = "accept"
                extra["surveyId"] = action.surveyId
                emitPopupClicked(popup, extra)
            }

            is Action.Decline -> {
                extra["action"] = "decline"
                extra["cooldownDays"] = action.cooldownDays
                setLastShown(popup.id, currentTimeMillis())
                emitPopupClicked(popup, extra)
                if (context != null) {
                    scope.launch(Dispatchers.Main) { dismissPopup(context) }
                }
            }

            is Action.Start -> {
                extra["action"] = "start"
                emitPopupClicked(popup, extra)
            }

            is Action.Complete -> {
                extra["action"] = "complete"
                emitPopupClicked(popup, extra)
                completeSurvey(popup, dismissAfter = true)
            }

            is Action.Back -> {
                extra["action"] = "back"
                emitPopupClicked(popup, extra)
            }
        }
    }

    private fun handleSurveyRuntimeEvent(popup: PopupDefinition, name: String, payload: String?) {
        when (name) {
            // `loaded` (PopupReveal.LOADED_EVENT) no tiene rama a propósito: es el aviso de que
            // el survey cargó, no una interacción, y no debe llegar al host como PopupClicked.
            "popup_clicked" -> {
                val extra = parseEventPayload(payload)
                val action = extra["action"] as? String
                // Un click del puente siempre dice qué se pulsó. Sin `action` es la forma del
                // aviso de carga antiguo, que el host recibía como un click falso.
                if (action.isNullOrBlank()) {
                    log("Ignoring bridge popup_clicked without action", payload ?: "")
                    return
                }
                emitPopupClicked(popup, extra)
                if (action == "partial") {
                    recordSurveyPartial(popup)
                }
            }

            // A successful, non-final step submission means the user answered a
            // question and advanced. Treat the first such event as PARTIAL progress.
            // (after_submit is also emitted on validation errors with a non-empty
            // `error`; those must not count as a partial answer.)
            "after_submit" -> {
                val data = parseEventPayload(payload)
                val err = data["error"] as? String
                if (err.isNullOrBlank()) {
                    recordSurveyPartial(popup)
                }
            }

            "survey_completed" -> {
                completeSurvey(popup, dismissAfter = false)
            }
        }
    }

    private fun completeSurvey(popup: PopupDefinition, dismissAfter: Boolean) {
        val alreadyCompleted = surveyProgress[popup.surveyId]?.status == TriggerConditionStatus.COMPLETED
        if (alreadyCompleted) {
            if (dismissAfter) {
                initOptionsContextCache?.let { context ->
                    scope.launch(Dispatchers.Main) { dismissPopup(context) }
                }
            }
            return
        }

        markSurveyAnswered(popup.surveyId)
        setLastShown(popup.id, currentTimeMillis())
        trackSurveyEvent("deepdots_survey_completed", popup)

        scope.launch {
            eventBus.emit(
                Event.SurveyCompleted,
                EventData(
                    popupId = popup.id,
                    surveyId = popup.surveyId,
                    productId = popup.productId,
                    extra = mapOf("action" to "completed"),
                ),
            )

            val publicKey = initOptions?.popupOptions?.publicKey
            if (!publicKey.isNullOrBlank()) {
                try {
                    val returnedSessionId = popupsService.postPopupEvent(
                        publicKey = publicKey,
                        status = "COMPLETED",
                        popupId = popup.id,
                        userId = tracking?.getUserId() ?: SdkRuntime.userId,
                    )
                    // El backend devuelve el sessionId (lo cose por user_id); lo cacheamos.
                    if (returnedSessionId != null) {
                        tracking?.setSessionId(returnedSessionId)
                        SdkRuntime.sessionId = tracking?.getSessionId()
                    }
                } catch (t: Throwable) {
                    log("Error posting completed event", t.message ?: "unknown")
                }
            }

            if (dismissAfter) {
                initOptionsContextCache?.let { context ->
                    withContext(Dispatchers.Main) { dismissPopup(context) }
                }
            }
        }
    }

    /**
     * Records the first partial progress for a survey and reports it to the API
     * (status `PARTIAL`). Only the first partial per survey is sent: once the local
     * progress is PARTIAL (or already COMPLETED) this is a no-op, so repeated
     * `after_submit` events do not generate duplicate calls.
     */
    private fun recordSurveyPartial(popup: PopupDefinition) {
        val current = surveyProgress[popup.surveyId]?.status
        if (current == TriggerConditionStatus.PARTIAL || current == TriggerConditionStatus.COMPLETED) {
            return
        }
        markSurveyProgress(popup.surveyId, TriggerConditionStatus.PARTIAL)

        scope.launch {
            val publicKey = initOptions?.popupOptions?.publicKey
            if (!publicKey.isNullOrBlank()) {
                try {
                    val returnedSessionId = popupsService.postPopupEvent(
                        publicKey = publicKey,
                        status = "PARTIAL",
                        popupId = popup.id,
                        userId = tracking?.getUserId() ?: SdkRuntime.userId,
                    )
                    // El backend devuelve el sessionId (lo cose por user_id); lo cacheamos.
                    if (returnedSessionId != null) {
                        tracking?.setSessionId(returnedSessionId)
                        SdkRuntime.sessionId = tracking?.getSessionId()
                    }
                } catch (t: Throwable) {
                    log("Error posting partial event", t.message ?: "unknown")
                }
            }
        }
    }

    private fun emitPopupClicked(popup: PopupDefinition, extra: Map<String, Any?>) {
        scope.launch {
            eventBus.emit(
                Event.PopupClicked,
                EventData(
                    popupId = popup.id,
                    surveyId = popup.surveyId,
                    productId = popup.productId,
                    extra = extra,
                ),
            )
        }
    }

    private fun queueExitPopups(sourcePath: String) {
        val normalizedSource = normalizeUrl(sourcePath)
        if (bufferIfAwaitingPopups(PendingTrigger.Exit(normalizedSource))) return
        popupDefinitions.values.forEach { popup ->
            popup.triggers.forEach { trigger ->
                if (trigger is Trigger.Exit) {
                    queueExitPopup(popup, trigger.delaySeconds, normalizedSource)
                }
            }
        }
    }

    private fun queueExitPopup(popup: PopupDefinition, delaySeconds: Double, sourcePath: String) {
        if (!shouldShow(popup, pathOverride = sourcePath)) return

        val delayMs = (delaySeconds * 1000.0).toLong().coerceAtLeast(0L)
        val item = DeferredExitPopup(
            id = popup.id,
            surveyId = popup.surveyId,
            dueAt = currentTimeMillis() + delayMs,
            sourcePath = sourcePath,
        )

        queueLock.withLock {
            val updatedQueue = getDeferredExitQueue()
                .filterNot { it.id == item.id && it.sourcePath == item.sourcePath } + item
            setDeferredExitQueue(updatedQueue)
        }
        // Sin retraso NO se programa una corrutina: setPath() todavia no ha actualizado la ruta
        // actual, y la corrutina podia ganar la carrera, ver la ruta de origen y descartar el
        // popup. Lo muestra el processDeferredExitQueue() que setPath llama con la ruta ya nueva.
        if (delayMs > 0) scheduleDeferredExit(item)
    }

    private fun processDeferredExitQueue() {
        val queue = queueLock.withLock { getDeferredExitQueue() }
        if (queue.isEmpty()) return

        val now = currentTimeMillis()
        queue.forEach { item ->
            if (item.dueAt <= now) {
                tryShowDeferredExit(item)
            } else {
                scheduleDeferredExit(item)
            }
        }
    }

    private fun scheduleDeferredExit(item: DeferredExitPopup) = queueLock.withLock {
        val key = deferredExitKey(item)
        if (deferredExitJobs[key]?.isActive == true) return@withLock

        deferredExitJobs[key] = scope.launch {
            val delayMs = (item.dueAt - currentTimeMillis()).coerceAtLeast(0L)
            delay(delayMs)
            tryShowDeferredExit(item)
        }
    }

    private fun tryShowDeferredExit(item: DeferredExitPopup) = queueLock.withLock {
        // Lo puede intentar a la vez la corrutina programada y processDeferredExitQueue(): solo
        // actua quien lo encuentra aun en la cola, para no encolarlo dos veces.
        val stillQueued = getDeferredExitQueue().any { it.id == item.id && it.sourcePath == item.sourcePath }
        if (!stillQueued) return@withLock
        tryShowDeferredExitLocked(item)
    }

    private fun tryShowDeferredExitLocked(item: DeferredExitPopup) {
        val popup = popupDefinitions[item.id]
        if (popup == null) {
            removeDeferredExit(item)
            return
        }

        val destinationPath = currentPath
        if (destinationPath.isNullOrBlank() || normalizeUrl(destinationPath) == normalizeUrl(item.sourcePath)) {
            removeDeferredExit(item)
            log("Exit popup dropped because route did not change", item.id)
            return
        }

        if (!shouldShow(popup, skipPathCheck = true)) {
            removeDeferredExit(item)
            return
        }

        removeDeferredExit(item)
        enqueuePopup(popup.id)
    }

    private fun removeDeferredExit(item: DeferredExitPopup) = queueLock.withLock {
        deferredExitJobs.remove(deferredExitKey(item))?.cancel()
        val updatedQueue = getDeferredExitQueue()
            .filterNot { it.id == item.id && it.sourcePath == item.sourcePath }
        setDeferredExitQueue(updatedQueue)
    }

    private fun getDeferredExitQueue(): List<DeferredExitPopup> {
        val raw = resolvedStorage?.getString(exitQueueStorageKey) ?: return emptyList()
        return try {
            json.decodeFromString<List<DeferredExitPopup>>(raw)
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun setDeferredExitQueue(queue: List<DeferredExitPopup>) {
        val storage = resolvedStorage ?: return
        if (queue.isEmpty()) {
            storage.remove(exitQueueStorageKey)
            return
        }
        storage.putString(exitQueueStorageKey, json.encodeToString(queue))
    }

    private fun shouldShow(
        popup: PopupDefinition,
        pathOverride: String? = null,
        skipPathCheck: Boolean = false,
    ): Boolean {
        // La exclusión se evalúa SIEMPRE, también cuando `skipPathCheck` levanta la
        // restricción de "dónde PUEDE mostrarse" (popup de exit ya encolado): decir
        // "no en /cart" es una regla sobre la pantalla en la que se va a pintar.
        if (isPathExcluded(popup, pathOverride ?: currentPath)) {
            return false
        }

        if (!skipPathCheck && !matchesSegmentsPath(popup, pathOverride ?: currentPath)) {
            return false
        }

        if (!matchesSegmentsLang(popup)) {
            return false
        }

        if (popup.cooldown.isNotEmpty() && !popup.cooldown.all { evaluateCooldown(popup, it) }) {
            return false
        }

        if (popup.legacyConditions.isNotEmpty() && !popup.legacyConditions.all { evaluateLegacyCondition(popup, it) }) {
            return false
        }

        return true
    }

    /**
     * `segments.lang`: idiomas para los que el popup PUEDE mostrarse. Sin lista, en todos. Espejo
     * de `matchesSegmentsLang` (Web): el idioma es el mismo que reporta analytics (host >
     * locale de la plataforma) y vale por prefijo sin distinguir mayúsculas (`en-US` entra en
     * `en`). Sin idioma resuelto no se puede comparar y no filtra.
     */
    private fun matchesSegmentsLang(popup: PopupDefinition): Boolean {
        val langs = popup.segments?.lang.orEmpty()
        if (langs.isEmpty()) return true

        val currentLang = language?.lowercase().orEmpty()
        if (currentLang.isEmpty()) {
            log("No language available for lang comparison", "popup=${popup.id} langs=$langs")
            return true
        }

        val matches = langs.any { it.isNotBlank() && currentLang.startsWith(it.trim().lowercase()) }
        if (!matches) log("Lang mismatch for popup", "popup=${popup.id} langs=$langs currentLang=$currentLang")
        return matches
    }

    /** `segments.path`: rutas donde el popup PUEDE mostrarse. Sin lista, en todas. */
    private fun matchesSegmentsPath(popup: PopupDefinition, pathValue: String?): Boolean {
        val paths = popup.segments?.path.orEmpty()
        if (paths.isEmpty()) return true

        val normalizedHref = normalizeUrl(pathValue ?: "")
        if (normalizedHref.isEmpty()) return false
        val normalizedPath = normalizePathName(normalizedHref)

        return paths.any { matchesPathCandidate(it, normalizedHref, normalizedPath) }
    }

    /**
     * `segments.excludedPaths`: rutas donde el popup NO debe mostrarse. Gana sobre
     * `segments.path` y se aplica también cuando no hay `path` (= en todas menos las
     * excluidas). Sin ruta conocida no se puede evaluar, así que no bloquea.
     */
    private fun isPathExcluded(popup: PopupDefinition, pathValue: String?): Boolean {
        val excluded = popup.segments?.excludedPaths.orEmpty()
        if (excluded.isEmpty()) return false

        val normalizedHref = normalizeUrl(pathValue ?: "")
        if (normalizedHref.isEmpty()) return false
        val normalizedPath = normalizePathName(normalizedHref)

        return excluded.any { matchesPathCandidate(it, normalizedHref, normalizedPath) }
    }

    /**
     * Compara UN candidato de `segments.path`/`segments.excludedPaths` con la ruta
     * actual. Mismas reglas para incluir y para excluir:
     *  - URL absoluta  → href completo exacto
     *  - empieza por / → subcadena del href (así entran las rutas con hash: `/#/home`)
     *  - resto         → pathname exacto
     */
    private fun matchesPathCandidate(rawCandidate: String, normalizedHref: String, normalizedPath: String): Boolean {
        val candidate = normalizeUrl(rawCandidate)
        if (candidate.isEmpty()) return false
        return when {
            candidate.startsWith("http://") || candidate.startsWith("https://") -> normalizedHref == candidate
            candidate.startsWith("/") -> normalizedHref.contains(candidate)
            else -> normalizedPath == candidate
        }
    }

    private fun evaluateCooldown(popup: PopupDefinition, condition: CooldownCondition): Boolean {
        return when (condition.answered) {
            TriggerConditionStatus.SHOWED -> hasCooldownElapsed(getLastShown(popup.id), condition.cooldownDays)
            TriggerConditionStatus.PARTIAL,
            TriggerConditionStatus.COMPLETED -> {
                val progress = surveyProgress[popup.surveyId]
                if (progress?.status != condition.answered) {
                    true
                } else {
                    hasCooldownElapsed(progress.timestamp, condition.cooldownDays)
                }
            }
        }
    }

    private fun evaluateLegacyCondition(popup: PopupDefinition, condition: LegacyCondition): Boolean {
        if (condition.answered == false && answeredSurveys.contains(popup.surveyId)) {
            return false
        }
        return hasCooldownElapsed(getLastShown(popup.id), condition.cooldownDays)
    }

    private fun hasCooldownElapsed(timestamp: Long?, cooldownDays: Int): Boolean {
        if (timestamp == null || cooldownDays <= 0) return true
        return currentTimeMillis() - timestamp >= cooldownDays * dayInMs
    }

    private fun markSurveyProgress(surveyId: String, status: TriggerConditionStatus) {
        val current = surveyProgress[surveyId]
        if (current?.status == TriggerConditionStatus.COMPLETED && status != TriggerConditionStatus.COMPLETED) {
            return
        }
        surveyProgress[surveyId] = SurveyProgressState(status = status, timestamp = currentTimeMillis())
    }

    private fun findPopupDefinition(surveyId: String, popupId: String? = null): PopupDefinition? {
        if (!popupId.isNullOrBlank()) {
            popupDefinitions[popupId]?.let { return it }
        }
        return popupDefinitions.values.firstOrNull { it.surveyId == surveyId }
    }

    private fun getLastShown(popupId: String): Long? {
        return lastShown[popupId] ?: resolvedStorage?.getLong(lastShownStoragePrefix + popupId)
    }

    private fun setLastShown(popupId: String, timestamp: Long) {
        lastShown[popupId] = timestamp
        resolvedStorage?.putLong(lastShownStoragePrefix + popupId, timestamp)
    }

    /**
     * DD-1060: el userId del GET es el anónimo del SDK (el host no pasó ninguno). Espejo del
     * `anonymous` de `fetchPopupsFromServer` en Web.
     */
    private fun isAnonymousUser(): Boolean {
        val tm = tracking ?: return false
        val userId = SdkRuntime.userId
        return !userId.isNullOrBlank() && tm.isAnonymous() && userId == tm.getUserId()
    }

    private fun buildFilterParam(): String? {
        val userId = SdkRuntime.userId
        return if (!userId.isNullOrBlank()) {
            "{" + "\"where\":{" + "\"userId\":\"$userId\"" + "}}"
        } else {
            null
        }
    }

    private fun parseServerPopups(payload: String): List<PopupDefinition> {
        val root = json.parseToJsonElement(payload)
        val items = root as? JsonArray ?: return emptyList()
        return items.mapNotNull { item ->
            val obj = item as? JsonObject ?: return@mapNotNull null
            mapServerPopup(obj)
        }
    }

    private fun mapServerPopup(source: JsonObject): PopupDefinition? {
        val dto = runCatching {
            json.decodeFromJsonElement(ServerPopupDto.serializer(), source)
        }.getOrElse { error ->
            log("Skipping malformed popup payload", error.message ?: "unknown")
            return null
        }
        return mapServerPopup(dto, source)
    }

    private fun mapServerPopup(dto: ServerPopupDto, source: JsonObject): PopupDefinition? {
        val rawTriggerItems = rawTriggerItems(source["trigger"] ?: dto.trigger, source["triggers"] ?: dto.triggers)
        val triggers = rawTriggerItems.mapNotNull(::mapTrigger)
        if (triggers.isEmpty()) return null

        val legacyConditions = buildList {
            addAll(parseLegacyConditions(source["conditions"] ?: dto.conditions))
            rawTriggerItems.forEach { triggerItem ->
                if (triggerItem is JsonObject) {
                    addAll(parseLegacyConditions(triggerItem["condition"]))
                }
            }
        }

        return normalizePopupDefinition(
            PopupDefinition(
                id = dto.id,
                title = dto.title ?: "",
                message = dto.message ?: "",
                trigger = null,
                triggers = triggers,
                conditions = legacyConditions,
                legacyConditions = legacyConditions,
                cooldown = parseCooldown(source["cooldown"] ?: dto.cooldown),
                actions = mapActions(dto.actions),
                surveyId = dto.surveyId,
                productId = dto.productId ?: "",
                style = mapStyle(parseServerStyle(source["style"] ?: dto.style)),
                segments = mapSegments(dto.segments),
                surveySdkVersion = dto.surveyFrontend?.sdkVersion,
            ),
        )
    }

    private fun rawTriggerItems(trigger: JsonElement?, triggers: JsonElement?): List<JsonElement> {
        val raw = triggers ?: trigger ?: return emptyList()
        return when (raw) {
            is JsonArray -> raw.toList()
            else -> listOf(raw)
        }
    }

    private fun mapTrigger(element: JsonElement): Trigger? {
        val obj = element as? JsonObject ?: return null
        val type = obj["type"]?.jsonPrimitive?.content?.trim()?.lowercase() ?: return null
        // "Delay (seconds)" del Admin. Opcional: ausente o inválido = 0, nunca invalida el popup.
        val delay = safeDelay(parseDouble(obj["delaySeconds"]))
        return when (type) {
            "time_on_page" -> parseDouble(obj["value"])?.let { Trigger.TimeOnPage(it.coerceAtLeast(0.0), delay) }
            "scroll" -> parseDouble(obj["value"])?.let { Trigger.Scroll(it.roundToInt().coerceIn(0, 100), delay) }
            // El Admin guarda el retraso del exit en `delaySeconds` (y `value` = 0); los popups de
            // antes de ese campo lo llevaban en `value`.
            "exit" -> Trigger.Exit(if (delay > 0.0) delay else safeDelay(parseDouble(obj["value"])))
            "event" -> parseString(obj["value"])?.trim()?.takeIf { it.isNotEmpty() }?.let { Trigger.Event(it, delay) }
            "click" -> parseString(obj["value"])?.trim()?.takeIf { it.isNotEmpty() }?.let { Trigger.Click(it, delay) }
            else -> null
        }
    }

    private fun safeDelay(seconds: Double?): Double =
        seconds?.takeIf { it.isFinite() && it > 0.0 } ?: 0.0

    private fun parseCooldown(element: JsonElement?): List<CooldownCondition> {
        val array = element as? JsonArray ?: return emptyList()
        return array.mapNotNull { item ->
            val obj = item as? JsonObject ?: return@mapNotNull null
            val answered = when (obj["answered"]?.jsonPrimitive?.content?.uppercase()) {
                "SHOWED" -> TriggerConditionStatus.SHOWED
                "PARTIAL" -> TriggerConditionStatus.PARTIAL
                "COMPLETED" -> TriggerConditionStatus.COMPLETED
                else -> null
            } ?: return@mapNotNull null

            CooldownCondition(
                answered = answered,
                cooldownDays = parseDouble(obj["cooldownDays"])?.roundToInt()?.coerceAtLeast(0) ?: 0,
            )
        }
    }

    private fun parseLegacyConditions(element: JsonElement?): List<LegacyCondition> {
        val array = element as? JsonArray ?: return emptyList()
        return array.mapNotNull { item ->
            val obj = item as? JsonObject ?: return@mapNotNull null
            val answered = obj["answered"]?.let { primitive ->
                (primitive as? JsonPrimitive)?.booleanOrNull
            }
            LegacyCondition(
                answered = answered,
                cooldownDays = parseDouble(obj["cooldownDays"])?.roundToInt()?.coerceAtLeast(0) ?: 0,
            )
        }
    }

    /**
     * Mapea las acciones que llegan de la API. Las etiquetas se guardan **tal cual**, en blanco
     * incluidas: la traducción por defecto NO se hornea aquí porque en este punto todavía no se
     * conoce el idioma del survey, que manda sobre el del dispositivo. La resuelve `PopupView`
     * al pintar, con la misma prioridad que el SDK Web (`resolveActionLabels`):
     * etiqueta de la API > idioma del survey > idioma del host > inglés.
     */
    private fun mapActions(actions: ServerActionsDto?): Actions {
        val accept = actions?.accept?.let {
            Action.Accept(label = it.label.orEmpty(), surveyId = it.surveyId ?: "")
        }
        val decline = actions?.decline?.let {
            Action.Decline(label = it.label.orEmpty(), cooldownDays = it.cooldownDays ?: 0)
        }
        val start = actions?.start?.let { Action.Start(label = it.label.orEmpty()) }
        val complete = actions?.complete?.let { Action.Complete(label = it.label.orEmpty()) }
        val back = actions?.back?.let { Action.Back(label = it.label.orEmpty()) }
        return Actions(accept = accept, decline = decline, start = start, complete = complete, back = back)
    }

    private fun mapSegments(segments: ServerSegmentsDto?): Segments? {
        if (segments == null) return null
        return Segments(lang = segments.lang, path = segments.path, excludedPaths = segments.excludedPaths)
    }

    private fun parseServerStyle(styleField: JsonElement?): ServerStyleDto? {
        if (styleField == null || styleField is JsonNull) return null
        return try {
            when (styleField) {
                is JsonObject -> json.decodeFromJsonElement(ServerStyleDto.serializer(), styleField)
                is JsonPrimitive -> {
                    val content = styleField.content.trim()
                    val inner = if (content.startsWith("\"") && content.endsWith("\"")) {
                        json.decodeFromString<String>(content)
                    } else {
                        content
                    }
                    json.decodeFromString<ServerStyleDto>(inner)
                }
                else -> null
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun mapStyle(style: ServerStyleDto?): Style {
        val theme = when (style?.theme?.lowercase()) {
            "dark" -> Theme.Dark
            else -> Theme.Light
        }
        val position = when (style?.position?.lowercase()) {
            "top-left" -> Position.TopLeft
            "top-right" -> Position.TopRight
            "bottom-left" -> Position.BottomLeft
            "bottom-right" -> Position.BottomRight
            "top" -> Position.Top
            "bottom" -> Position.Bottom
            else -> Position.Center
        }
        val font = style?.font?.family?.takeIf { it.isNotBlank() }?.let { family ->
            PopupFont(family = family, url = style.font.url)
        }
        return Style(
            theme = theme,
            position = position,
            imageUrl = style?.imageUrl,
            font = font,
            size = parsePopupSize(style?.size),
            blockPage = parseBlockPage(style?.blockPage),
        )
    }

    private fun parseEventPayload(payload: String?): Map<String, Any?> {
        if (payload.isNullOrBlank()) return emptyMap()
        return try {
            val root = json.parseToJsonElement(payload)
            val obj = root as? JsonObject ?: return emptyMap()
            val payloadElement = obj["payload"] ?: root
            val normalized = when (payloadElement) {
                is JsonObject -> payloadElement
                else -> obj
            }
            normalized.mapValues { (_, value) -> jsonValueToAny(value) }
        } catch (_: Throwable) {
            emptyMap()
        }
    }

    private fun jsonValueToAny(element: JsonElement): Any? {
        return when (element) {
            is JsonNull -> null
            is JsonPrimitive -> {
                when {
                    element.isString -> element.content
                    element.booleanOrNull != null -> element.booleanOrNull
                    element.longOrNull != null -> element.longOrNull
                    element.doubleOrNull != null -> element.doubleOrNull
                    else -> element.content
                }
            }
            is JsonObject -> element.mapValues { (_, value) -> jsonValueToAny(value) }
            is JsonArray -> element.map { jsonValueToAny(it) }
        }
    }

    private fun parseString(element: JsonElement?): String? {
        return (element as? JsonPrimitive)?.content
    }

    private fun parseDouble(element: JsonElement?): Double? {
        val primitive = element as? JsonPrimitive ?: return null
        return primitive.doubleOrNull ?: primitive.content.toDoubleOrNull()
    }

    private fun normalizeUrl(value: String): String {
        if (value.isBlank()) return ""
        val withoutIndex = value.replace(Regex("/index\\.html(?=($|[?#]))", RegexOption.IGNORE_CASE), "")
        return if (withoutIndex.length > 1 && withoutIndex.endsWith("/")) {
            withoutIndex.dropLast(1)
        } else {
            withoutIndex
        }
    }

    private fun normalizePathName(value: String): String {
        val withoutOrigin = value
            .replace(Regex("^https?://[^/]+"), "")
            .substringBefore("?")
            .substringBefore("#")
        return normalizeUrl(withoutOrigin.ifBlank { "/" })
    }

    private fun deferredExitKey(item: DeferredExitPopup): String = "${item.id}::${item.sourcePath}"

    private fun ensureInitialized(): Boolean {
        if (!initialized) {
            log("SDK not initialized")
            return false
        }
        return true
    }

    private fun isDebug(): Boolean = initOptions?.debug == true

    private fun log(msg: String, detail: Any? = null) {
        if (isDebug()) {
            println("[DeepdotsPopups] $msg" + (detail?.let { ": $it" } ?: ""))
        }
    }
}
