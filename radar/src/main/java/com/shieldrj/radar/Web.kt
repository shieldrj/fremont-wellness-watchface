package com.shieldrj.radar

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlin.math.cos

/** Every address the app asks. All are free, public and need no account. */
object Web {
    /** The radar picture is this many squares across, and this many kilometers. Wider than the watch shows, to see what is coming. */
    const val SQUARES = 480
    const val KM = 240.0
    const val SQUARES_PER_KM = (SQUARES / KM).toFloat()

    fun bytes(url: String): ByteArray {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 12000
        c.setRequestProperty("User-Agent", "radar-ring-watch-face")
        try {
            check(c.responseCode == 200) { "HTTP ${c.responseCode} from ${c.url.host}" }
            return c.inputStream.use { it.readBytes() }
        } finally {
            c.disconnect()
        }
    }

    private fun box(center: Place, km: Double): String {
        val h = km * 500 / cos(Math.toRadians(center.lat))
        val x = Mercator.x(center.lon)
        val y = Mercator.y(center.lat)
        return listOf(x - h, y - h, x + h, y + h).joinToString(",") { Math.round(it).toString() }
    }

    private fun stamp(minute: Long) =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:'00Z'").withZone(ZoneOffset.UTC).format(Instant.ofEpochSecond(minute * 60))

    /** NOAA's radar for the lower 48 states, a new picture about every 2 minutes. [center] must already be rounded. */
    fun radar(center: Place, minute: Long) = "https://opengeo.ncep.noaa.gov/geoserver/conus/conus_bref_qcd/ows" +
        "?SERVICE=WMS&VERSION=1.1.1&REQUEST=GetMap&LAYERS=conus_bref_qcd&STYLES=&SRS=EPSG:3857&BBOX=${box(center, KM)}" +
        "&WIDTH=$SQUARES&HEIGHT=$SQUARES&FORMAT=image/png&TRANSPARENT=TRUE&TIME=${stamp(minute)}"

    /** NASA's copy of the weather satellite picture, every 10 minutes and about 50 minutes late. */
    fun satellite(center: Place, minute: Long) = "https://gibs.earthdata.nasa.gov/wms/epsg3857/best/wms.cgi" +
        "?SERVICE=WMS&VERSION=1.1.1&REQUEST=GetMap&LAYERS=GOES-${if (center.lon < -105) "West" else "East"}_ABI_GeoColor&STYLES=" +
        "&SRS=EPSG:3857&BBOX=${box(center, KM)}&WIDTH=$SQUARES&HEIGHT=$SQUARES&FORMAT=image/png&TIME=${stamp(minute)}"

    fun terrain(z: Int, x: Int, y: Int) = "https://s3.amazonaws.com/elevation-tiles-prod/terrarium/$z/$x/$y.png"

    /** The Census Bureau's highways inside one square degree. */
    fun roads(south: Int, west: Int): String {
        fun q(s: String) = URLEncoder.encode(s, "UTF-8")
        return "https://tigerweb.geo.census.gov/arcgis/rest/services/TIGERweb/Transportation/MapServer/2/query" +
            "?where=${q("RTTYP IN ('I','U','S')")}&geometry=${q("$west,$south,${west + 1},${south + 1}")}" +
            "&geometryType=esriGeometryEnvelope&inSR=4326&outSR=4326&spatialRel=esriSpatialRelIntersects" +
            "&outFields=BASENAME,RTTYP&returnGeometry=true&maxAllowableOffset=0.001&geometryPrecision=4&f=json"
    }
}

/** One stretch of highway. [points] is longitude, latitude, longitude, latitude... */
class Road(val number: String, val kind: Char, val points: DoubleArray) {
    companion object {
        fun parse(json: String): List<Road> {
            val features = JSONObject(json).getJSONArray("features") // an error page has none, and must not be kept
            return (0 until features.length()).flatMap { i ->
                val f = features.getJSONObject(i)
                val about = f.getJSONObject("attributes")
                val paths = f.optJSONObject("geometry")?.optJSONArray("paths") ?: return@flatMap emptyList()
                (0 until paths.length()).map { p ->
                    val path = paths.getJSONArray(p)
                    Road(
                        about.optString("BASENAME"), about.optString("RTTYP").firstOrNull() ?: 'S',
                        DoubleArray(path.length() * 2) { path.getJSONArray(it / 2).getDouble(it % 2) }
                    )
                }
            }
        }
    }
}

class City(val name: String, val place: Place, val people: Int) {
    companion object {
        /** Largest first, as the file is. */
        fun parse(csv: String) = csv.lineSequence().filter { it.isNotBlank() }.map {
            val (name, lat, lon, people) = it.split(',')
            City(name, Place(lat.toDouble(), lon.toDouble()), people.toInt())
        }.toList()

        /**
         * The town the watch is in or next to, if there is one within 15 km. A big city reaches further from its
         * middle than a small one: downtown Cincinnati is nearer the middle of Covington, Kentucky.
         */
        fun nearest(cities: List<City>, place: Place): City? {
            fun far(c: City): Double {
                val north = (c.place.lat - place.lat) * 111.2
                val east = (c.place.lon - place.lon) * 111.2 * cos(Math.toRadians(place.lat))
                return Math.hypot(north, east)
            }
            return cities.filter { far(it) < 15 }.minByOrNull { far(it) / Math.pow(it.people.toDouble(), .25) }
        }
    }
}
