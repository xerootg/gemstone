package io.github.xerootg.zunelauncher.navigation

/** Where a place is, read from what the owner typed. Nothing is looked up. */
sealed interface Destination {
    /** Words for the maps app to find, such as a street address. */
    data class Address(val text: String) : Destination

    /** A latitude and longitude, kept as typed (less any leading plus) so no digits change. */
    data class Point(val lat: String, val lng: String) : Destination
}

private val coordinates = Regex("""^\s*\+?(-?\d{1,2}(?:\.\d+)?)\s*(?:,\s*|\s+)\+?(-?\d{1,3}(?:\.\d+)?)\s*$""")

/**
 * [typed] as a destination: two numbers in range for a latitude and a longitude, apart by a
 * comma or a space, are a point; anything else is words for the maps app to find.
 */
fun destinationOf(typed: String): Destination {
    val match = coordinates.matchEntire(typed)
    if (match != null) {
        val (lat, lng) = match.destructured
        if (lat.toDouble() in -90.0..90.0 && lng.toDouble() in -180.0..180.0) return Destination.Point(lat, lng)
    }
    return Destination.Address(typed.trim())
}

/**
 * The generic address any maps app takes: a search for the address, or for a point the point
 * itself with the place's [name] as its label, so the pin carries the owner's own name for it.
 */
fun geoAddress(name: String, destination: Destination): String = when (destination) {
    is Destination.Address -> "geo:0,0?q=${encode(destination.text)}"
    is Destination.Point -> {
        val at = "${destination.lat},${destination.lng}"
        val label = name.trim().takeIf { it.isNotEmpty() }?.let { "(${encode(it)})" }.orEmpty()
        "geo:$at?q=$at$label"
    }
}

/** Google Maps and Waze, the two apps that offer an address that starts guidance at once. */
const val GOOGLE_MAPS = "com.google.android.apps.maps"
const val WAZE = "com.waze"

/**
 * The address that starts turn-by-turn guidance to [destination] in the maps app [pkg], for the
 * apps that offer one, or null for any other app, which is given [geoAddress] instead.
 */
fun guidanceAddress(pkg: String, destination: Destination): String? = when (pkg) {
    GOOGLE_MAPS -> when (destination) {
        is Destination.Address -> "google.navigation:q=${encode(destination.text)}"
        is Destination.Point -> "google.navigation:q=${destination.lat},${destination.lng}"
    }
    WAZE -> when (destination) {
        is Destination.Address -> "https://waze.com/ul?q=${encode(destination.text)}&navigate=yes"
        is Destination.Point -> "https://waze.com/ul?ll=${destination.lat},${destination.lng}&navigate=yes"
    }
    else -> null
}

/**
 * Percent-encodes [text] as UTF-8, leaving only letters, digits and `-._~` as they are, so no
 * character the owner typed (a comma, an ampersand, a bracket, a hash) can change the address's
 * meaning. Spaces become %20, which every maps app reads as a space.
 */
fun encode(text: String): String = buildString {
    for (byte in text.toByteArray(Charsets.UTF_8)) {
        val c = byte.toInt() and 0xff
        if (c in 'a'.code..'z'.code || c in 'A'.code..'Z'.code || c in '0'.code..'9'.code || c.toChar() in "-._~") {
            append(c.toChar())
        } else {
            append('%').append("0123456789ABCDEF"[c shr 4]).append("0123456789ABCDEF"[c and 0xf])
        }
    }
}
