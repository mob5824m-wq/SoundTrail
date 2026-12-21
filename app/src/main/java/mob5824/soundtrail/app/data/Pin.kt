package mob5824.soundtrail.app.data

import mob5824.soundtrail.app.integrations.MusicProvider
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/** Coordinates never leave this device; only the provider link is opened externally. */
data class GeoPoint(val latitude: Double, val longitude: Double) {
    fun isValid(): Boolean = latitude.isFinite() && longitude.isFinite() &&
        latitude in -90.0..90.0 && longitude in -180.0..180.0

    fun distanceTo(other: GeoPoint): Double {
        val lat1 = Math.toRadians(latitude)
        val lat2 = Math.toRadians(other.latitude)
        val deltaLat = Math.toRadians(other.latitude - latitude)
        val deltaLon = Math.toRadians(other.longitude - longitude)
        val a = sin(deltaLat / 2).pow(2) + cos(lat1) * cos(lat2) * sin(deltaLon / 2).pow(2)
        return 6_371_000.0 * 2 * asin(kotlin.math.sqrt(a.coerceIn(0.0, 1.0)))
    }
}

/** Optional icon chosen for a soundspot so places stand out at a glance on the map. */
enum class PinIcon(val key: String, val label: String) {
    DEFAULT("default", "Pin"),
    CHURCH("church", "Church"),
    GYM("gym", "Gym"),
    COFFEE("coffee", "Coffee"),
    PARK("park", "Park"),
    WORK("work", "Work"),
    CAR("car", "Car"),
    HOME("home", "Home"),
    BEACH("beach", "Beach"),
    MUSIC("music", "Music");

    companion object {
        fun fromKey(raw: String?): PinIcon {
            val clean = raw?.trim().orEmpty()
            return entries.firstOrNull { it.key.equals(clean, ignoreCase = true) } ?: DEFAULT
        }
    }
}

data class MusicPin(
    val id: String,
    val title: String,
    val artist: String,
    val place: String,
    val note: String,
    val url: String,
    val provider: MusicProvider,
    val point: GeoPoint,
    val createdAt: Long,
    /** True when pre-approved to play this place's playlist automatically on arrival without asking. */
    val autoPlayOnArrival: Boolean = false,
    /** Visual marker icon on the map (defaults to the standard pin dot). */
    val icon: PinIcon = PinIcon.DEFAULT
)
