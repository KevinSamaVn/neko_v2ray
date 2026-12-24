package com.v2ray.ang.ui.mobile.tour

import androidx.annotation.StringRes
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.toSize
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.handler.MmkvManager

/** Places of the main screen that the guide can light up. */
enum class TourSpot(val inDrawer: Boolean = false) {
    Add, Paste, Tabs, Info, Server, Edit, Test, Connect, Speed, Sound, More, Menu, Help,
    Subscriptions(true), Address(true), Settings(true), Website(true)
}

/** One bubble of the guide. {name} in the text stands for a pixel icon. */
enum class TourStep(
    val spot: TourSpot?,
    @StringRes val title: Int,
    @StringRes val text: Int,
    val pose: String,
    val face: String
) {
    Welcome(null, R.string.tour_welcome_title, R.string.tour_welcome, "wave", "open"),
    Add(TourSpot.Add, R.string.tour_add_title, R.string.tour_add, "point", "grin"),
    Paste(TourSpot.Paste, R.string.tour_paste_title, R.string.tour_paste, "present", "cute"),
    Tabs(TourSpot.Tabs, R.string.tour_tabs_title, R.string.tour_tabs, "stand", "happy"),
    Info(TourSpot.Info, R.string.tour_info_title, R.string.tour_info, "cheer", "star"),
    Server(TourSpot.Server, R.string.tour_server_title, R.string.tour_server, "point", "grin"),
    Edit(TourSpot.Edit, R.string.tour_edit_title, R.string.tour_edit, "think", "wink"),
    Test(TourSpot.Test, R.string.tour_test_title, R.string.tour_test, "present", "cute"),
    Connect(TourSpot.Connect, R.string.tour_connect_title, R.string.tour_connect, "cheer", "star"),
    Speed(TourSpot.Speed, R.string.tour_speed_title, R.string.tour_speed, "hug", "uwu"),
    Sound(TourSpot.Sound, R.string.tour_sound_title, R.string.tour_sound, "shy", "shy"),
    More(TourSpot.More, R.string.tour_more_title, R.string.tour_more, "point", "wink"),
    Menu(TourSpot.Menu, R.string.tour_menu_title, R.string.tour_menu, "wave", "open"),
    Subscriptions(TourSpot.Subscriptions, R.string.tour_subs_title, R.string.tour_subs, "stand", "cute"),
    Address(TourSpot.Address, R.string.tour_address_title, R.string.tour_address, "present", "star"),
    Settings(TourSpot.Settings, R.string.tour_settings_title, R.string.tour_settings, "think", "wink"),
    Website(TourSpot.Website, R.string.tour_website_title, R.string.tour_website, "hug", "love"),
    Help(TourSpot.Help, R.string.tour_help_title, R.string.tour_help, "cheer", "uwu");

    companion object {
        /** What can only be shown once there is a server, for those who started without one. */
        val servers = listOf(Tabs, Info, Server, Edit, Test, Connect)

        /** What can only be shown once connected. */
        val connected = listOf(Speed, Test)
    }
}

/** The running guide, and where the things it talks about are. */
class TourState {
    private class Place(val view: BringIntoViewRequester, var at: LayoutCoordinates? = null)

    private val places = HashMap<TourSpot, LinkedHashMap<Any, Place>>()
    private var onEnd: () -> Unit = {}

    /** The overlay's own position; everything is measured from it. */
    internal var overlay: LayoutCoordinates? = null

    var steps by mutableStateOf(emptyList<TourStep>())
        private set
    val isRunning get() = steps.isNotEmpty()

    /** Where [spot] is, or null while it is not wholly visible. Of several, the topmost. */
    fun find(spot: TourSpot): Rect? {
        val root = overlay?.takeIf { it.isAttached } ?: return null
        val screen = Rect(androidx.compose.ui.geometry.Offset.Zero, root.size.toSize())
        return places[spot].orEmpty().values.mapNotNull { place ->
            val at = place.at?.takeIf { it.isAttached && it.size.width > 0 && it.size.height > 0 } ?: return@mapNotNull null
            val seen = root.localBoundingBoxOf(at).intersect(screen)
            seen.takeIf { it.width >= at.size.width * 0.9f && it.height >= at.size.height * 0.9f }
        }.minByOrNull { it.top }
    }

    suspend fun bringIntoView(spot: TourSpot) {
        places[spot]?.values?.firstOrNull()?.view?.bringIntoView()
    }

    /** Runs through those of [wanted] that can be shown now. */
    private fun start(wanted: List<TourStep>, onEnd: () -> Unit) {
        if (isRunning) return
        this.onEnd = onEnd
        steps = wanted.filter { it.spot == null || it.spot.inDrawer || find(it.spot) != null }
    }

    fun startAll() {
        val withServers = find(TourSpot.Server) != null
        val connected = find(TourSpot.Speed) != null
        start(TourStep.entries) {
            MmkvManager.encodeSettings(AppConfig.PREF_TOUR_MAIN, true)
            if (withServers) MmkvManager.encodeSettings(AppConfig.PREF_TOUR_SERVERS, true)
            if (connected) MmkvManager.encodeSettings(AppConfig.PREF_TOUR_CONNECTED, true)
        }
    }

    /** Starts the part of the guide that is due, if any: each shows by itself only once. */
    fun startIfDue() {
        fun seen(key: String) = MmkvManager.decodeSettingsBool(key, false)
        when {
            !seen(AppConfig.PREF_TOUR_MAIN) -> startAll()
            !seen(AppConfig.PREF_TOUR_SERVERS) && find(TourSpot.Server) != null ->
                start(TourStep.servers) { MmkvManager.encodeSettings(AppConfig.PREF_TOUR_SERVERS, true) }

            !seen(AppConfig.PREF_TOUR_CONNECTED) && find(TourSpot.Speed) != null ->
                start(TourStep.connected) { MmkvManager.encodeSettings(AppConfig.PREF_TOUR_CONNECTED, true) }
        }
    }

    fun end() {
        steps = emptyList()
        onEnd()
    }

    internal fun put(spot: TourSpot, key: Any, view: BringIntoViewRequester) {
        places.getOrPut(spot) { LinkedHashMap() }[key] = Place(view)
    }

    internal fun move(spot: TourSpot, key: Any, at: LayoutCoordinates) {
        places[spot]?.get(key)?.at = at
    }

    internal fun remove(spot: TourSpot, key: Any) {
        places[spot]?.remove(key)
    }
}

/** Null on screens without a guide, such as those of a TV. */
val LocalTour = staticCompositionLocalOf<TourState?> { null }

/** Lets the guide light this element up as [spot]. */
fun Modifier.tourSpot(spot: TourSpot): Modifier = composed {
    val tour = LocalTour.current ?: return@composed Modifier
    val key = remember { Any() }
    val view = remember { BringIntoViewRequester() }
    DisposableEffect(tour, spot) {
        onDispose { tour.remove(spot, key) }
    }
    remember(tour, spot) { tour.put(spot, key, view) }
    Modifier
        .bringIntoViewRequester(view)
        .onGloballyPositioned { tour.move(spot, key, it) }
}
