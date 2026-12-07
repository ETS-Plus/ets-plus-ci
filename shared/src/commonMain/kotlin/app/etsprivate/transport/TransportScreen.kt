@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package app.etsprivate.transport

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.DirectionsWalk
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DirectionsBus
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material.icons.outlined.Train
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.etsprivate.cache.MemoryCache
import app.etsprivate.compat.Date
import app.etsprivate.compat.SimpleDateFormat
import app.etsprivate.res.R
import app.etsprivate.res.stringResource
import app.etsprivate.time.nowMillis
import app.etsprivate.ui.AppFeedback
import app.etsprivate.ui.Clock
import app.etsprivate.ui.ConfirmDialog
import app.etsprivate.ui.FullScreenDialog
import app.etsprivate.ui.GroupGap
import app.etsprivate.ui.GroupMargin
import app.etsprivate.ui.TopLoadingBar
import app.etsprivate.ui.groupColor
import app.etsprivate.ui.groupShape
import app.etsprivate.ui.pageColor
import app.etsprivate.ui.platform.platformContext
import app.etsprivate.ui.theme.Spacing
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

data class MapLeg(val points: List<LatLng>, val color: Color, val walking: Boolean)

object TransportPlatform {
    var map: @Composable (legs: List<MapLeg>, focus: LatLng?, modifier: Modifier) -> Unit = { _, _, modifier ->
        Box(modifier.background(MaterialTheme.colorScheme.surfaceContainer))
    }
}

private enum class TransportPage { HOME, PLANNER, ROUTE }

private const val PAGE_KEY = "transport/page"
private const val PLAN_ON_OPEN = "transport/planOnOpen"

@Composable
fun TransportScreen(visible: Boolean = true) {
    Chrono.language = if (app.etsprivate.platform.isFrench()) "fr" else "en"
    if (MemoryCache.get<String>("transport/language") != Chrono.language) {
        MemoryCache.put("transport/language", Chrono.language)
        MemoryCache.put("transport/results", null)
    }
    var page by remember {
        mutableStateOf(MemoryCache.get<String>(PAGE_KEY)?.let { runCatching { TransportPage.valueOf(it) }.getOrNull() } ?: TransportPage.HOME)
    }
    LaunchedEffect(page) { MemoryCache.put(PAGE_KEY, page.name) }

    LaunchedEffect(Unit) { if (!Here.granted()) Here.request() }
    val myPosition = stringResource(R.string.transit_my_position)
    var saved by remember { mutableStateOf(SavedTrips.load(myPosition)) }
    LaunchedEffect(page) { saved = SavedTrips.load(myPosition) }

    when (page) {
        TransportPage.HOME -> Box(Modifier.fillMaxSize()) {
            TransportPlatform.map(emptyList(), null, Modifier.fillMaxSize())
            MapSearch(
                saved = saved,
                onSearch = { page = TransportPage.PLANNER },
                onTrip = { trip ->
                    MemoryCache.put("transport/origin", trip.origin)
                    MemoryCache.put("transport/destination", trip.destination)
                    MemoryCache.put("transport/results", null)
                    MemoryCache.put(PLAN_ON_OPEN, true)
                    page = TransportPage.PLANNER
                },
            )
        }
        TransportPage.PLANNER -> {
            BackHandler(enabled = visible) { page = TransportPage.HOME }
            PlannerPage(
                visible = visible,
                onBack = { page = TransportPage.HOME },
                onSavedChange = { saved = it },
                onOpen = { trip ->
                    MemoryCache.put("transport/route", trip)
                    page = TransportPage.ROUTE
                },
            )
        }
        TransportPage.ROUTE -> {
            val trip = MemoryCache.get<Itinerary>("transport/route")
            if (trip == null) {
                page = TransportPage.PLANNER
            } else {
                BackHandler(enabled = visible) { page = TransportPage.PLANNER }
                RoutePage(trip, saved, onSavedChange = { saved = it }, onBack = { page = TransportPage.PLANNER })
            }
        }
    }
}

@Composable
private fun BoxScope.MapSearch(saved: List<SavedTrip>, onSearch: () -> Unit, onTrip: (SavedTrip) -> Unit) {
    Column(modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(top = 12.dp)) {
        Surface(
            onClick = onSearch,
            shape = CircleShape,
            color = groupColor,
            shadowElevation = 3.dp,
            modifier = Modifier.padding(horizontal = 16.dp).fillMaxWidth().height(48.dp),
        ) {
            Row(modifier = Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Search, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    stringResource(R.string.transit_where_to),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 16.dp),
                )
            }
        }
        if (saved.isNotEmpty()) {
            var picking by remember { mutableStateOf(false) }
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Chip(stringResource(R.string.transit_favorites), Icons.Outlined.Star, raised = true, trailingArrow = true) { picking = true }
            }
            if (picking) FavoritesPicker(saved, onDismiss = { picking = false }, onPick = { picking = false; onTrip(it) })
        }
    }
}

@Composable
private fun FavoritesPicker(trips: List<SavedTrip>, onDismiss: () -> Unit, onPick: (SavedTrip) -> Unit) {
    var typed by remember { mutableStateOf("") }
    FullScreenDialog(onDismissRequest = onDismiss) {
        Surface(modifier = Modifier.fillMaxSize(), color = pageColor) {
            Column(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
                Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                    Box(modifier = Modifier.weight(1f).padding(horizontal = 8.dp)) {
                        BasicTextField(
                            value = typed,
                            onValueChange = { typed = it },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (typed.isEmpty()) {
                            Text(stringResource(R.string.transit_favorites_search), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    if (typed.isNotEmpty()) {
                        IconButton(onClick = { typed = "" }) { Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.action_clear)) }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                val needle = typed.trim().lowercase()
                val shown = if (needle.isEmpty()) trips else trips.filter { it.label.lowercase().contains(needle) }
                Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    shown.forEach { trip ->
                        SuggestionRow(
                            title = trip.name?.takeIf { it.isNotBlank() } ?: trip.destination.name.substringBefore(", "),
                            subtitle = "${trip.origin.name.substringBefore(", ")} → ${trip.destination.name.substringBefore(", ")}",
                            icon = Icons.Outlined.Star,
                            accent = true,
                            onClick = { onPick(trip) },
                        )
                    }
                    Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.ime))
                }
            }
        }
    }
}

private enum class End { FROM, TO }

@Composable
private fun PlannerPage(visible: Boolean, onBack: () -> Unit, onSavedChange: (List<SavedTrip>) -> Unit, onOpen: (Itinerary) -> Unit) {
    val context = platformContext()
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val myPosition = stringResource(R.string.transit_my_position)
    var origin by remember { mutableStateOf<Place?>(MemoryCache.get<Place>("transport/origin") ?: Place(myPosition, null, null, null)) }
    var destination by remember { mutableStateOf(MemoryCache.get<Place>("transport/destination")) }
    var saved by remember { mutableStateOf(SavedTrips.load(myPosition)) }
    var confirmingRemove by remember { mutableStateOf<SavedTrip?>(null) }
    var results by remember { mutableStateOf(MemoryCache.get<List<Itinerary>>("transport/results").orEmpty()) }
    var tripTime by remember { mutableStateOf(TripTime()) }
    var pickingTime by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var planning by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<End?>(if (destination == null) End.TO else null) }
    var originText by remember { mutableStateOf(origin?.name.orEmpty()) }
    var destText by remember { mutableStateOf(destination?.name.orEmpty()) }
    var suggestions by remember { mutableStateOf<List<Place>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var answeredFor by remember { mutableStateOf<String?>(null) }
    val originFocus = remember { FocusRequester() }
    val destFocus = remember { FocusRequester() }
    val savedMessage = stringResource(R.string.transit_trip_saved)
    val noItineraries = stringResource(R.string.transit_no_itineraries)
    val planFailed = stringResource(R.string.transit_error_plan)
    val timeInPast = stringResource(R.string.transit_time_in_past)
    val noPosition = stringResource(R.string.transit_no_position)

    fun plan(from: Place?, to: Place?, at: TripTime = tripTime) {
        if (from == null || to == null) return
        if (at.at != null && at.at < nowMillis() / 1000) {
            results = emptyList()
            MemoryCache.put("transport/results", null)
            status = timeInPast
            return
        }
        planning = true
        status = null
        saved = SavedTrips.touch(from.name, to.name, myPosition)
        onSavedChange(saved)
        scope.launch {
            try {
                val start = Here.refreshed(from, myPosition)
                val end = Here.refreshed(to, myPosition)
                if ((Here.isHere(start, myPosition) && start.lat == null) || (Here.isHere(end, myPosition) && end.lat == null)) {
                    status = noPosition
                    return@launch
                }
                results = Chrono.itineraries(start, end, departAt = at.at?.takeIf { !at.arriving }, arriveBy = at.at?.takeIf { at.arriving })
                MemoryCache.put("transport/results", results)
                if (results.isEmpty()) status = noItineraries
            } catch (e: Exception) {
                status = planFailed
            } finally {
                planning = false
            }
        }
    }

    fun choose(end: End, place: Place) {
        suggestions = emptyList()
        if (end == End.FROM) {
            origin = place
            originText = place.name
            MemoryCache.put("transport/origin", place)
        } else {
            destination = place
            destText = place.name
            MemoryCache.put("transport/destination", place)
        }
        when {
            origin == null -> { editing = End.FROM; runCatching { originFocus.requestFocus() } }
            destination == null -> { editing = End.TO; runCatching { destFocus.requestFocus() } }
            else -> { editing = null; focus.clearFocus(); plan(origin, destination) }
        }
    }

    fun chooseHere(end: End) {
        if (!Here.granted()) {
            Here.request()
            return
        }
        choose(end, Place(myPosition, null, null, null))
    }

    val query = when (editing) {
        End.FROM -> originText.takeIf { it != origin?.name }
        End.TO -> destText.takeIf { it != destination?.name }
        null -> null
    }.orEmpty()
    LaunchedEffect(query) {
        if (query.length < 3) {
            suggestions = emptyList()
            searching = false
            return@LaunchedEffect
        }
        delay(300)
        searching = true
        suggestions = runCatching { Chrono.suggestPlaces(query) }.getOrDefault(emptyList())
        answeredFor = query
        searching = false
    }
    LaunchedEffect(Unit) {
        if (MemoryCache.get<Boolean>(PLAN_ON_OPEN) == true) {
            MemoryCache.put(PLAN_ON_OPEN, null)
            plan(origin, destination)
        } else if (editing == End.TO) {
            runCatching { destFocus.requestFocus() }
        }
    }
    BackHandler(enabled = visible && editing != null && destination != null) {
        originText = origin?.name.orEmpty()
        destText = destination?.name.orEmpty()
        editing = null
        focus.clearFocus()
    }

    Column(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        val currentTrip = origin?.let { o -> destination?.let { d -> SavedTrip(o, d) } }
        val savedTrip = currentTrip?.let { trip -> saved.firstOrNull { it.origin.name == trip.origin.name && it.destination.name == trip.destination.name } }
        val outline = MaterialTheme.colorScheme.outline
        Row(modifier = Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 12.dp), verticalAlignment = Alignment.Top) {
            Column(modifier = Modifier.padding(top = 6.dp)) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = stringResource(R.string.action_back)) }
            }
            Column(
                modifier = Modifier
                    .padding(horizontal = 4.dp)
                    .weight(1f)
                    .clip(RoundedCornerShape(24.dp))
                    .background(groupColor)
                    .drawBehind {
                        val x = 4.dp.toPx() + 22.dp.toPx()
                        drawLine(
                            outline,
                            Offset(x, 4.dp.toPx() + 26.dp.toPx() + 11.dp.toPx()),
                            Offset(x, 4.dp.toPx() + 79.dp.toPx() - 14.dp.toPx()),
                            strokeWidth = 2.5.dp.toPx(),
                            cap = StrokeCap.Round,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(0.1f, 5.dp.toPx())),
                        )
                    }
                    .padding(4.dp),
            ) {
                EndField(End.FROM, stringResource(R.string.transit_from), originText, isHere = origin?.let { Here.isHere(it, myPosition) } == true && originText == origin?.name, editing = editing == End.FROM, focusRequester = originFocus, onText = { originText = it }, onFocus = { editing = End.FROM })
                HorizontalDivider(modifier = Modifier.padding(start = 44.dp, end = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
                EndField(End.TO, stringResource(R.string.transit_to), destText, isHere = destination?.let { Here.isHere(it, myPosition) } == true && destText == destination?.name, editing = editing == End.TO, focusRequester = destFocus, onText = { destText = it }, onFocus = { editing = End.TO })
            }
            Column(modifier = Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                IconButton(
                    onClick = {
                        if (savedTrip != null) {
                            confirmingRemove = savedTrip
                        } else if (currentTrip != null) {
                            saved = SavedTrips.add(currentTrip, myPosition)
                            onSavedChange(saved)
                            AppFeedback.show(savedMessage)
                        }
                    },
                    enabled = currentTrip != null,
                ) {
                    Icon(
                        if (savedTrip != null) Icons.Filled.Star else Icons.Outlined.StarOutline,
                        contentDescription = stringResource(if (savedTrip != null) R.string.transit_remove_trip else R.string.transit_save_trip),
                        tint = if (savedTrip != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = {
                    val swapped = origin
                    origin = destination
                    destination = swapped
                    originText = origin?.name.orEmpty()
                    destText = destination?.name.orEmpty()
                    MemoryCache.put("transport/origin", origin)
                    MemoryCache.put("transport/destination", destination)
                    editing = null
                    focus.clearFocus()
                    plan(origin, destination)
                }) {
                    Icon(Icons.Outlined.SwapVert, contentDescription = stringResource(R.string.transit_swap))
                }
            }
        }

        confirmingRemove?.takeIf { visible }?.let { trip ->
            ConfirmDialog(
                title = stringResource(R.string.transit_remove_trip_title),
                onDismissRequest = { confirmingRemove = null },
                confirmLabel = stringResource(R.string.transit_remove_trip),
                onConfirm = {
                    saved = SavedTrips.remove(trip, myPosition)
                    onSavedChange(saved)
                    confirmingRemove = null
                },
                dismissLabel = stringResource(R.string.action_cancel),
            )
        }

        val end = editing
        if (end != null) {
            if (searching) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).clip(CircleShape))
            } else {
                Spacer(Modifier.height(12.dp))
            }
            Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                SuggestionRow(myPosition, null, Icons.Outlined.MyLocation, accent = true) { chooseHere(end) }
                suggestions.forEach { place ->
                    SuggestionRow(
                        title = place.name.substringBefore(", "),
                        subtitle = place.name.substringAfter(", ", "").ifBlank { null },
                        icon = if (place.isTransitStop) Icons.Outlined.DirectionsBus else Icons.Outlined.Place,
                    ) { choose(end, place) }
                }
                if (!searching && suggestions.isEmpty() && query.length >= 3 && answeredFor == query) {
                    Text(
                        stringResource(R.string.transit_no_place),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                }
                Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.ime))
            }
            return@Column
        }

        Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Row(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip(tripTimeLabel(tripTime), Icons.Outlined.Schedule, selected = !tripTime.isNow, trailingArrow = true) { pickingTime = true }
                if (saved.isNotEmpty()) {
                    var picking by remember { mutableStateOf(false) }
                    Chip(stringResource(R.string.transit_favorites), Icons.Outlined.Star, trailingArrow = true) { picking = true }
                    if (picking) {
                        FavoritesPicker(saved, onDismiss = { picking = false }, onPick = { trip ->
                            picking = false
                            origin = trip.origin
                            destination = trip.destination
                            originText = trip.origin.name
                            destText = trip.destination.name
                            MemoryCache.put("transport/origin", trip.origin)
                            MemoryCache.put("transport/destination", trip.destination)
                            plan(trip.origin, trip.destination)
                        })
                    }
                }
            }
            if (pickingTime && visible) {
                TripTimeSheet(
                    current = tripTime,
                    onDismiss = { pickingTime = false },
                    onPick = {
                        tripTime = it
                        pickingTime = false
                        plan(origin, destination, it)
                    },
                )
            }
            if (planning && results.isEmpty()) TopLoadingBar()
            status?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = GroupMargin + 16.dp, vertical = 8.dp),
                )
            }
            if (results.isNotEmpty()) {
                Column(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(GroupGap)) {
                    results.forEachIndexed { index, itinerary ->
                        RouteRow(itinerary, groupShape(index, results.size)) { onOpen(itinerary) }
                    }
                }
            }
            Spacer(Modifier.height(Spacing.default))
        }
    }
}

@Composable
private fun SuggestionRow(title: String, subtitle: String?, icon: ImageVector, accent: Boolean = false, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = if (accent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
        }
        Column(modifier = Modifier.weight(1f).padding(start = 16.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        }
    }
}

@Composable
private fun EndField(
    mark: End,
    label: String,
    text: String,
    isHere: Boolean,
    editing: Boolean,
    focusRequester: FocusRequester,
    onText: (String) -> Unit,
    onFocus: () -> Unit,
) {
    Row(modifier = Modifier.fillMaxWidth().height(52.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(modifier = Modifier.width(44.dp), contentAlignment = Alignment.Center) {
            when (mark) {
                End.FROM -> Box(modifier = Modifier.size(14.dp).border(2.5.dp, MaterialTheme.colorScheme.primary, CircleShape))
                End.TO -> Icon(Icons.Outlined.Place, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(22.dp))
            }
        }
        BasicTextField(
            value = text,
            onValueChange = onText,
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = if (isHere) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            decorationBox = { field ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (text.isEmpty()) Text(label, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    field()
                }
            },
            modifier = Modifier.weight(1f).padding(vertical = 14.dp).focusRequester(focusRequester).onFocusChanged { if (it.isFocused) onFocus() },
        )
        if (editing && text.isNotEmpty()) {
            IconButton(onClick = { onText("") }) {
                Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.action_clear), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            Spacer(Modifier.width(12.dp))
        }
    }
}

@Composable
private fun Chip(label: String, icon: ImageVector, selected: Boolean = false, raised: Boolean = false, trailingArrow: Boolean = false, onClick: () -> Unit) {
    val container = if (selected) MaterialTheme.colorScheme.secondaryContainer else groupColor
    val content = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface
    Surface(onClick = onClick, shape = CircleShape, color = container, shadowElevation = if (raised) 2.dp else 0.dp) {
        Row(modifier = Modifier.heightIn(min = 36.dp).padding(start = 12.dp, end = if (trailingArrow) 8.dp else 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(18.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, color = content, maxLines = 1, modifier = Modifier.padding(start = 8.dp))
            if (trailingArrow) Icon(Icons.Outlined.ArrowDropDown, contentDescription = null, tint = content, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun clockFormat(): SimpleDateFormat {
    val context = platformContext()
    return remember { SimpleDateFormat(Clock.pattern(context), app.etsprivate.compat.Locale.getDefault()) }
}

private fun SimpleDateFormat.at(seconds: Long): String = if (seconds <= 0) "--:--" else format(Date(seconds * 1000))

@Composable
private fun RouteRow(itinerary: Itinerary, shape: androidx.compose.ui.graphics.Shape, onOpen: () -> Unit) {
    val clock = clockFormat()
    val firstRide = itinerary.milestones.firstOrNull { it.isTransit }
    Column(
        modifier = Modifier.fillMaxWidth().clip(shape).background(groupColor).clickable(onClick = onOpen).padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Legs(itinerary, Modifier.weight(1f).padding(end = 8.dp))
            Text(durationLabel(itinerary), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        }
        Text("${clock.at(itinerary.departureTime)} – ${clock.at(itinerary.arrivalTime)}", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 6.dp))
        val from = firstRide?.departureStop?.takeIf { it.isNotBlank() }
        if (firstRide != null && from != null && firstRide.departureTime > 0) {
            Text(
                stringResource(R.string.transit_leaves_from, clock.at(firstRide.departureTime), from),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Legs(itinerary: Itinerary, modifier: Modifier = Modifier) {
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        val legs = itinerary.milestones.filter { it.isTransit || it.durationSeconds >= 60 }
        legs.forEachIndexed { index, leg ->
            if (index > 0) Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
            LegChip(leg)
        }
    }
}

@Composable
private fun LegChip(leg: Milestone) {
    if (!leg.isTransit) {
        Row(verticalAlignment = Alignment.Bottom) {
            Icon(Icons.AutoMirrored.Outlined.DirectionsWalk, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
            Text("${(leg.durationSeconds / 60).roundToInt().coerceAtLeast(1)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    val line = leg.routeColor()
    val container = line ?: MaterialTheme.colorScheme.surfaceContainerHighest
    val content = when {
        line == null -> MaterialTheme.colorScheme.onSurface
        line.luminance() > 0.45f -> Color.Black
        else -> Color.White
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(leg.icon(), contentDescription = null, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(20.dp))
        leg.routeLabel()?.let {
            Text(
                it,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = content,
                maxLines = 1,
                modifier = Modifier.padding(start = 3.dp).clip(RoundedCornerShape(5.dp)).background(container).padding(horizontal = 6.dp, vertical = 1.dp),
            )
        }
    }
}

@Composable
private fun RoutePage(itinerary: Itinerary, saved: List<SavedTrip>, onSavedChange: (List<SavedTrip>) -> Unit, onBack: () -> Unit) {
    val clock = clockFormat()
    val myPosition = stringResource(R.string.transit_my_position)
    val origin = MemoryCache.get<Place>("transport/origin")
    val destination = MemoryCache.get<Place>("transport/destination")
    val primary = MaterialTheme.colorScheme.primary
    val walk = MaterialTheme.colorScheme.outline
    val legs = remember(itinerary) {
        itinerary.milestones.map { m ->
            val points = m.polyline?.let(::decodePolyline)?.takeIf { it.size >= 2 }
                ?: listOfNotNull(m.departPoint, m.arrivePoint)
            MapLeg(points, m.serverColor() ?: if (m.isTransit) primary else walk, walking = !m.isTransit)
        }
    }
    var focus by remember(itinerary) { mutableStateOf<LatLng?>(null) }
    val firstRide = itinerary.milestones.firstOrNull { it.isTransit }
    var next by remember(itinerary) { mutableStateOf<List<Long>>(emptyList()) }
    LaunchedEffect(itinerary) {
        if (firstRide != null) next = runCatching { Chrono.nextDepartures(firstRide) }.getOrDefault(emptyList())
    }
    val trip = if (origin != null && destination != null) SavedTrip(origin, destination) else null
    val favorite = trip != null && saved.any { it.origin.name == trip.origin.name && it.destination.name == trip.destination.name }
    var confirmingRemove by remember { mutableStateOf(false) }
    val savedMessage = stringResource(R.string.transit_trip_saved)

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        Box(Modifier.fillMaxWidth().weight(0.45f)) {
            TransportPlatform.map(legs, focus, Modifier.fillMaxSize())
            Surface(
                onClick = onBack,
                shape = CircleShape,
                color = groupColor,
                shadowElevation = 3.dp,
                modifier = Modifier.padding(12.dp).size(44.dp),
            ) {
                Box(contentAlignment = Alignment.Center) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = stringResource(R.string.action_back)) }
            }
        }
        Column(Modifier.fillMaxWidth().weight(0.55f).verticalScroll(rememberScrollState()).padding(bottom = 12.dp)) {
            Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, top = 16.dp, bottom = 16.dp)) {
                Legs(itinerary)
                Text(durationLabel(itinerary), style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 12.dp))
                if (itinerary.arrivalTime > 0) Text(stringResource(R.string.transit_arrives, clock.at(itinerary.arrivalTime)), style = MaterialTheme.typography.bodyLarge)
                val from = firstRide?.departureStop?.takeIf { it.isNotBlank() }
                if (firstRide != null && from != null && firstRide.departureTime > 0) {
                    Text(
                        stringResource(R.string.transit_leaves_from, clock.at(firstRide.departureTime), from),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val later = next.filter { it != firstRide?.departureTime }
                if (later.isNotEmpty()) {
                    Text(
                        stringResource(R.string.transit_next_departures, later.joinToString(" · ") { clock.at(it) }),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (trip != null) {
                    FilledTonalButton(
                        onClick = {
                            if (favorite) {
                                confirmingRemove = true
                            } else {
                                onSavedChange(SavedTrips.add(trip, myPosition))
                                AppFeedback.show(savedMessage)
                            }
                        },
                        modifier = Modifier.padding(top = 14.dp).heightIn(min = 48.dp),
                    ) {
                        Icon(if (favorite) Icons.Filled.Star else Icons.Outlined.StarOutline, contentDescription = null, modifier = Modifier.size(20.dp))
                        Text(stringResource(R.string.transit_favorite), maxLines = 1, modifier = Modifier.padding(start = 8.dp))
                    }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Spacer(Modifier.height(8.dp))
            Steps(itinerary, legs, clock) { focus = it }
        }
    }

    if (confirmingRemove && trip != null) {
        ConfirmDialog(
            title = stringResource(R.string.transit_remove_trip_title),
            onDismissRequest = { confirmingRemove = false },
            confirmLabel = stringResource(R.string.transit_remove_trip),
            onConfirm = {
                onSavedChange(SavedTrips.remove(trip, myPosition))
                confirmingRemove = false
            },
            dismissLabel = stringResource(R.string.action_cancel),
        )
    }
}

@Composable
private fun Steps(itinerary: Itinerary, legs: List<MapLeg>, clock: SimpleDateFormat, onFocus: (LatLng) -> Unit) {
    val starts = remember(itinerary) {
        var previousEnd = itinerary.departureTime
        itinerary.milestones.map { leg ->
            val start = if (leg.departureTime > 0) leg.departureTime else previousEnd
            previousEnd = if (leg.arrivalTime > 0) leg.arrivalTime else start + leg.durationSeconds.toLong()
            start
        }
    }
    itinerary.milestones.forEachIndexed { index, milestone ->
        val leg = legs[index]
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { leg.points.firstOrNull()?.let(onFocus) }
                .height(IntrinsicSize.Min)
                .padding(start = 12.dp, end = 20.dp),
        ) {
            Text(
                clock.at(starts.getOrElse(index) { 0L }),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.width(52.dp).padding(top = 14.dp),
            )
            Canvas(modifier = Modifier.width(20.dp).fillMaxHeight()) {
                val x = size.width / 2
                val top = 18.dp.toPx()
                drawCircle(leg.color, radius = 6.dp.toPx(), center = Offset(x, top))
                drawCircle(Color.White, radius = 3.dp.toPx(), center = Offset(x, top))
                drawLine(
                    leg.color,
                    Offset(x, top + 7.dp.toPx()),
                    Offset(x, size.height),
                    strokeWidth = 4.dp.toPx(),
                    cap = StrokeCap.Round,
                    pathEffect = if (leg.walking) PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 6.dp.toPx())) else null,
                )
            }
            Column(modifier = Modifier.weight(1f).padding(start = 12.dp, top = 8.dp, bottom = 16.dp)) {
                milestone.departureStop?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.titleSmall) }
                Row(modifier = Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    LegChip(milestone)
                    Text(milestone.summary, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 8.dp))
                }
                val detail = listOfNotNull(
                    milestone.stopCount?.let { stringResource(R.string.transit_map_stops, it) },
                    milestone.arrivalStop?.takeIf { it.isNotBlank() },
                ).joinToString(" · ")
                if (detail.isNotEmpty()) {
                    Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
                }
            }
        }
    }
}

internal fun durationLabel(itinerary: Itinerary): String {
    val seconds = if (itinerary.departureTime > 0 && itinerary.arrivalTime > itinerary.departureTime) {
        itinerary.arrivalTime - itinerary.departureTime
    } else {
        itinerary.milestones.sumOf { it.durationSeconds }.toLong()
    }
    val minutes = (seconds / 60).toInt().coerceAtLeast(1)
    return if (minutes < 60) "$minutes min" else "${minutes / 60} h ${(minutes % 60).toString().padStart(2, '0')} min"
}

internal fun Milestone.routeColor(): Color? = if (isRail()) serverColor() else null

internal fun Milestone.serverColor(): Color? {
    val raw = color?.trim()?.removePrefix("#") ?: return null
    if (raw.length != 6) return null
    val value = raw.toLongOrNull(16) ?: return null
    return Color(0xFF000000 or value)
}

internal fun Milestone.routeLabel(): String? {
    val short = routeShortName?.trim().orEmpty()
    val looksLikeCode = short.isEmpty() ||
        short.equals(vehicleType?.trim(), ignoreCase = true) ||
        short.equals(mode?.trim(), ignoreCase = true) ||
        short.uppercase() in setOf("LOC", "BUS", "METRO", "MÉTRO", "TRAIN", "REM")
    if (!looksLikeCode) return short
    return title?.trim()?.takeIf { it.isNotEmpty() } ?: short.takeIf { it.isNotEmpty() }
}

internal fun Milestone.isRail(): Boolean {
    val type = (vehicleType ?: mode).orEmpty()
    return listOf("METRO", "MÉTRO", "TRAIN", "REM", "SUBWAY", "RAIL").any { type.contains(it, ignoreCase = true) }
}

internal fun Milestone.icon(): ImageVector = when {
    !isTransit -> Icons.AutoMirrored.Outlined.DirectionsWalk
    isRail() -> Icons.Outlined.Train
    else -> Icons.Outlined.DirectionsBus
}
