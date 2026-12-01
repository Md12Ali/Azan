package com.md12ali.sakinah.ui.prayer

import android.Manifest
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddLocationAlt
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.Directions
import androidx.compose.material.icons.outlined.Mosque
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.md12ali.sakinah.core.location.NearbyMosque
import com.md12ali.sakinah.data.settings.LocationMode
import com.md12ali.sakinah.ui.components.IconBadge
import com.md12ali.sakinah.ui.components.Pill
import com.md12ali.sakinah.ui.components.SoftCard
import com.md12ali.sakinah.ui.theme.Gold

/**
 * Mosques near you – anywhere in the world.
 * Each card shows distance, whether the mosque publishes its own timetable, today's times (if published),
 * "Follow" (use its times for the Azan) and "Directions".
 */
@Composable
fun MosquesScreen(vm: PrayerViewModel) {
    val ui by vm.nearby.collectAsStateWithLifecycle()
    val s by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { vm.findNearby(force = true) }

    LaunchedEffect(Unit) { if (!ui.searched) vm.findNearby() }
    var showAdd by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    val openGoogleMaps = {
        val lat = ui.latitude; val lon = ui.longitude
        val uri = if (lat != null && lon != null) Uri.parse("geo:$lat,$lon?q=mosque") else Uri.parse("geo:0,0?q=mosque+near+me")
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
        Unit
    }

    val followingId = when (s.settings.mode) {
        LocationMode.MOSQUE -> s.settings.mosqueId?.let { if (NearbyMosque.isFound(it)) it else "central_$it" }
        LocationMode.AUTO_GPS -> s.place?.mosque?.id?.let { if (NearbyMosque.isFound(it)) it else "central_$it" }
        else -> null
    }

    LazyColumn(
        Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 120.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Mosques near you", style = MaterialTheme.typography.headlineMedium)
                    Text("Anywhere in the world · within 5 miles · nearest first", style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
                }
                IconButton(onClick = {
                    launcher.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION))
                }) { Icon(Icons.Outlined.Refresh, "Search again", tint = cs.primary) }
            }
            ui.accuracyM?.let {
                Text("Your location: accurate to about $it m", style = MaterialTheme.typography.labelMedium,
                    color = if (it <= 100) cs.primary else cs.error)
            }
            Spacer(Modifier.height(10.dp))
            // Google Maps knows the most mosques – two one-tap ways to use it.
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { showAdd = true }, shape = RoundedCornerShape(50)) {
                    Icon(Icons.Outlined.AddLocationAlt, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Add from Google Maps")
                }
                OutlinedButton(onClick = openGoogleMaps, shape = RoundedCornerShape(50)) {
                    Icon(Icons.Outlined.Map, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Open map")
                }
            }
            Spacer(Modifier.height(10.dp))
            SoftCard(selected = s.settings.mode == LocationMode.AUTO_GPS && s.settings.followNearestMosque) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconBadge(Icons.Outlined.MyLocation, cs.onPrimary, cs.primary, 40.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Follow the nearest mosque automatically", style = MaterialTheme.typography.titleSmall)
                        Text("Wherever you travel, the Azan follows the timetable of the closest mosque that publishes one. Otherwise times are calculated for your exact location.",
                            style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                    }
                    Switch(
                        checked = s.settings.mode == LocationMode.AUTO_GPS && s.settings.followNearestMosque,
                        onCheckedChange = { on -> if (on) { vm.useAutoGps(); vm.setFollowNearest(true) } else vm.setFollowNearest(false) }
                    )
                }
            }
        }

        if (ui.loading && ui.mosques.isNotEmpty()) item(key = "still_searching") {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 4.dp)) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text("Still searching for more mosques…", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
            }
        }

        ui.nearest?.let { n ->
            item(key = "nearest") {
                NearestMosqueCard(
                    m = n, day = ui.nearestDay, loading = ui.nearestLoading, now = s.now,
                    following = n.id == followingId,
                    onFollow = { vm.followMosque(n) },
                    onDirections = {
                        val uri = Uri.parse("geo:0,0?q=${n.latitude},${n.longitude}(${Uri.encode(n.name)})")
                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
                    }
                )
            }
            item(key = "all_header") {
                Text("All mosques near you", style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = 6.dp, start = 4.dp))
            }
        }

        when {
            ui.loading && ui.mosques.isEmpty() -> item {
                Column(Modifier.fillMaxWidth().padding(40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(12.dp))
                    Text("Finding mosques around you…", color = cs.onSurfaceVariant)
                }
            }
            ui.error != null && ui.mosques.isEmpty() -> item {
                SoftCard {
                    Text(ui.error.orEmpty(), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = { launcher.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION)) },
                        shape = RoundedCornerShape(50)) { Text("Try again") }
                }
            }
        }

        if (ui.mosques.isNotEmpty()) item(key = "count") {
            val inside = ui.mosques.count { it.distanceKm <= com.md12ali.sakinah.core.location.NearbyMosqueParsers.FIVE_MILES_KM }
            Text(
                if (inside > 0) "$inside ${if (inside == 1) "mosque" else "mosques"} within 5 miles"
                else "No mosques found within 5 miles – showing the nearest ones",
                style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 6.dp, start = 4.dp)
            )
        }

        val today = java.time.LocalDate.now()
        val method = s.settings.effectiveMethod
        val madhab = s.settings.effectiveMadhab
        itemsIndexed(ui.mosques, key = { _, m -> m.id }) { index, m ->
            val calc = androidx.compose.runtime.remember(m.id, today, method, madhab) {
                if (m.todayTimes.size >= 5) null else runCatching {
                    val d = com.md12ali.sakinah.core.prayer.PrayerCalculator.calculate(
                        today, m.latitude, m.longitude, java.time.ZoneId.systemDefault(),
                        com.md12ali.sakinah.core.prayer.CalcParams(method, madhab))
                    val f = java.time.format.DateTimeFormatter.ofPattern("HH:mm")
                    com.md12ali.sakinah.core.prayer.Prayer.adhanPrayers.mapNotNull { p -> d.begins[p]?.format(f) }
                }.getOrNull()
            }
            MosqueCard(
                m = m,
                closest = index == 0,
                calcTimes = calc,
                following = m.id == followingId,
                onFollow = { vm.followMosque(m) },
                onRemove = if (m.source == "mine") ({ vm.removeMyMosque(m); Unit }) else null,
                onDirections = {
                    val uri = Uri.parse("geo:0,0?q=${m.latitude},${m.longitude}(${Uri.encode(m.name)})")
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
                }
            )
        }

        if (ui.mosques.isNotEmpty()) item {
            Text("Mosque data: Google Maps, © OpenStreetMap contributors (ODbL), Photon and Mawaqit. Gold mosques publish their own timetable; others show calculated times.",
                style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp), textAlign = TextAlign.Center)
        }
    }
    if (showAdd) AddFromGoogleMapsDialog(onDismiss = { showAdd = false }, onAdd = { vm.addMosqueFromGoogleMaps(it) }, onOpenMaps = openGoogleMaps)
}

@Composable
private fun AddFromGoogleMapsDialog(onDismiss: () -> Unit, onAdd: (String) -> Unit, onOpenMaps: () -> Unit) {
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    var text by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf("") }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add your mosque from Google Maps") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("1. Tap Open map and find your mosque.\n2. Open it and tap Share.\n3. Choose Azan in the share list – or Copy link and paste it below.",
                    style = MaterialTheme.typography.bodySmall)
                androidx.compose.material3.OutlinedTextField(
                    text, { text = it }, Modifier.fillMaxWidth(), singleLine = false, maxLines = 3,
                    placeholder = { Text("https://maps.app.goo.gl/…") }, shape = RoundedCornerShape(16.dp)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    androidx.compose.material3.TextButton(onClick = { clipboard.getText()?.text?.let { text = it } }) { Text("Paste") }
                    androidx.compose.material3.TextButton(onClick = onOpenMaps) { Text("Open map") }
                }
            }
        },
        confirmButton = { androidx.compose.material3.TextButton(onClick = { onAdd(text); onDismiss() }, enabled = text.isNotBlank()) { Text("Add & use for Azan") } },
        dismissButton = { androidx.compose.material3.TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

/**
 * "Nearest mosque" spotlight: the closest mosque whose own timetable is in the app,
 * with today's begin + jamaat times and the next prayer highlighted.
 */
@Composable
private fun NearestMosqueCard(
    m: NearbyMosque, day: com.md12ali.sakinah.core.prayer.PrayerDay?, loading: Boolean,
    now: java.time.ZonedDateTime, following: Boolean, onFollow: () -> Unit, onDirections: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val hm = java.time.format.DateTimeFormatter.ofPattern("HH:mm")
    val next = day?.nextAfter(now, adhanOnly = true)
    SoftCard(selected = true) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(Icons.Outlined.Mosque, Gold, cs.primaryContainer, 44.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("NEAREST MOSQUE", style = MaterialTheme.typography.labelSmall, color = Gold, fontWeight = FontWeight.Bold)
                Text(m.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(listOfNotNull(distanceLabel(m.distanceKm), m.address).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, maxLines = 2)
            }
        }
        Spacer(Modifier.height(10.dp))
        when {
            day != null -> {
                next?.let { (p, t) ->
                    val mins = java.time.Duration.between(now, t).toMinutes()
                    val inText = if (mins >= 60) "${mins / 60} h ${mins % 60} min" else "$mins min"
                    Text("Next: ${p.english} at ${t.format(hm)} · in $inText",
                        style = MaterialTheme.typography.titleSmall, color = cs.primary)
                    Spacer(Modifier.height(8.dp))
                }
                Column(Modifier.fillMaxWidth().background(cs.surfaceVariant, RoundedCornerShape(16.dp)).padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val hasJamaat = day.jamaat.isNotEmpty()
                    Row(Modifier.fillMaxWidth()) {
                        Text("Prayer", Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                        Text("Begins", Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant, textAlign = TextAlign.End)
                        if (hasJamaat) Text("Jamaat", Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant, textAlign = TextAlign.End)
                    }
                    com.md12ali.sakinah.core.prayer.Prayer.entries.forEach { p ->
                        val begin = day.begins[p] ?: return@forEach
                        val isNext = next?.first == p
                        val color = if (isNext) cs.primary else cs.onSurface
                        val weight = if (isNext) FontWeight.Bold else FontWeight.Normal
                        Row(Modifier.fillMaxWidth()) {
                            Text(p.english, Modifier.weight(1f), color = color, fontWeight = weight)
                            Text(begin.format(hm), Modifier.weight(1f), color = color, fontWeight = weight, textAlign = TextAlign.End)
                            if (hasJamaat) Text(day.jamaat[p]?.format(hm) ?: "–", Modifier.weight(1f), color = color, fontWeight = weight, textAlign = TextAlign.End)
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(day.sourceDetail, style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
            }
            loading -> Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(10.dp))
                Text("Loading this mosque's timetable…", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
            }
            else -> Text("Couldn't download this mosque's timetable right now – check your internet and tap refresh.",
                style = MaterialTheme.typography.bodySmall, color = cs.error)
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (following) Pill("Your Azan follows this mosque", container = Gold, content = Color(0xFF2A2210))
            else Button(onClick = onFollow, shape = RoundedCornerShape(50)) {
                Icon(Icons.Outlined.Schedule, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Use for Azan")
            }
            OutlinedButton(onClick = onDirections, shape = RoundedCornerShape(50)) {
                Icon(Icons.Outlined.Directions, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Directions")
            }
        }
    }
}

@Composable
private fun MosqueCard(m: NearbyMosque, closest: Boolean, calcTimes: List<String>?, following: Boolean, onFollow: () -> Unit, onRemove: (() -> Unit)?, onDirections: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    SoftCard(selected = following) {
        Row(verticalAlignment = Alignment.Top) {
            IconBadge(Icons.Outlined.Mosque, if (m.mawaqitSlug != null || m.source == "uk-central") Gold else cs.primary,
                cs.primaryContainer, 44.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(m.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    listOfNotNull(distanceLabel(m.distanceKm), m.address).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, maxLines = 2
                )
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    when {
                        m.mawaqitSlug != null || m.source == "uk-central" ->
                            Pill("Own timetable", container = cs.primary, content = cs.onPrimary)
                        m.website != null -> Pill("Website – checking timetable")
                        else -> Pill("Calculated times", container = cs.surfaceVariant, content = cs.onSurfaceVariant)
                    }
                    when (m.source) {
                        "google" -> Pill("Google Maps", container = cs.surfaceVariant, content = cs.onSurfaceVariant)
                        "mine" -> Pill("Added by you", container = cs.surfaceVariant, content = cs.onSurfaceVariant)
                    }
                    if (following) Pill("Following", container = Gold, content = Color(0xFF2A2210))
                }
                if (closest) {
                    Spacer(Modifier.height(4.dp))
                    Pill("Closest to you", container = Gold, content = Color(0xFF2A2210))
                }
            }
            if (following) Icon(Icons.Outlined.CheckCircle, null, tint = cs.primary)
        }
        val times = if (m.todayTimes.size >= 5) m.todayTimes else calcTimes.orEmpty()
        if (times.size >= 5) {
            Spacer(Modifier.height(10.dp))
            if (m.todayTimes.size < 5) Text("Today's start times (calculated for this location)",
                style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant, modifier = Modifier.padding(bottom = 4.dp))
            val names = if (times.size == 6) listOf("Fajr", "Sunrise", "Dhuhr", "Asr", "Maghrib", "Isha")
                        else listOf("Fajr", "Dhuhr", "Asr", "Maghrib", "Isha")
            Row(Modifier.fillMaxWidth().background(cs.surfaceVariant, RoundedCornerShape(16.dp)).padding(horizontal = 8.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween) {
                names.zip(times).filter { it.first != "Sunrise" }.forEach { (n, t) ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(n, style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                        Text(t, style = MaterialTheme.typography.titleSmall)
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!following) Button(onClick = onFollow, shape = RoundedCornerShape(50)) {
                Icon(Icons.Outlined.Schedule, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Use for Azan")
            }
            OutlinedButton(onClick = onDirections, shape = RoundedCornerShape(50)) {
                Icon(Icons.Outlined.Directions, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Directions")
            }
            if (onRemove != null) IconButton(onClick = onRemove) { Icon(Icons.Outlined.DeleteOutline, "Remove", tint = cs.onSurfaceVariant) }
        }
    }
}

private fun distanceLabel(km: Double): String {
    val mi = km * 0.621371
    val miles = if (mi < 10) "%.1f miles".format(mi) else "%.0f miles".format(mi)
    val metric = if (km < 1) "${(km * 1000).toInt()} m" else "%.1f km".format(km)
    return "$miles away ($metric)"
}
