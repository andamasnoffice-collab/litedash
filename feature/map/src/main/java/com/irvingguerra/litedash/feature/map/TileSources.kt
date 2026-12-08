package com.irvingguerra.litedash.feature.map

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.File
import java.util.zip.GZIPInputStream
import org.json.JSONObject
import kotlin.math.pow

/** De dónde salen las teselas del mapa y cómo se vuelven imagen. */
interface TileSource {
    /** Carpeta de su caché en `filesDir`. */
    val folder: String

    /** Los créditos que se muestran en la esquina (lo piden las licencias) y su versión corta para vistas angostas. */
    val attribution: String
    val attributionShort: String get() = attribution

    /** El cielo del mapa inclinado (ARGB); null = el gris claro u oscuro de siempre. */
    val sky: Int? get() = null

    /** Los nombres de las calles y su halo (ARGB); null = los grises de siempre. */
    val label: Int? get() = null
    val halo: Int? get() = null

    /** Pedir comprimido y guardarlo así (se descomprime al usarlo). */
    val gzip: Boolean

    /** Lo más cerca que se puede ver (las vectoriales se dibujan a cualquier zoom). */
    val maxZoom: Int get() = MAX_ZOOM

    /** La tesela que hay que bajar para mostrar [key] (las vectoriales llegan hasta el zoom 14). */
    fun origin(key: Long): Long = key

    /** Su dirección; null = por ahora no se puede (sin red para saber la versión de los datos). */
    fun url(origin: Long): String?

    /**
     * La imagen de [key] a partir de lo bajado de [origin]; null = lo bajado no sirve (o vino vacío y no hay qué dibujar).
     * [roads] = de dónde salen las calles cuando el mapa bajado no las trae (formato nuevo: el archivo de ruta).
     */
    fun decode(data: ByteArray, key: Long, origin: Long, roads: RoadGraph? = null): ImageBitmap?

    /** Dibuja [key] con lo ya leído de [origin], sin bytes; null = no lo tiene en memoria. */
    fun draw(key: Long, origin: Long): ImageBitmap? = null

    /**
     * Las calles con nombre de la tesela [origin] (ya leída para dibujarla), con su lado en unidades ([VectorTile.extent]);
     * null = no se sabe.
     */
    fun names(origin: Long): TileNames? = null

    /** Nadie ve el mapa: suelta lo que guarda en memoria para dibujar más rápido. */
    fun trim() {}

    /**
     * Cambiaron los datos de donde dibuja (llegó o se cambió un mapa bajado o sus calles): olvida lo leído de las teselas
     * origen que pasen [affected].
     */
    fun forget(affected: (Long) -> Boolean) = trim()
}

/** Las calles con nombre de una tesela y el lado de la tesela en sus unidades. */
class TileNames(val extent: Int, val roads: List<RoadName>)

/**
 * El mapa minimalista: los datos de OpenFreeMap (vectoriales, esquema OpenMapTiles, sin cuenta; para ver el mapa no
 * hay tope, para bajar zonas sí: ver OfflineMaps) dibujados por LiteDash con solo calles, agua y parques, en los colores de
 * [palette] (orillas abajo; rellenos encima, de las chicas a las grandes; puntas redondas).
 * Nítido a cualquier zoom: del 15 al [MAX_ZOOM] se dibuja la parte que toca de la tesela del 14.
 */
class VectorTiles(
    context: Context,
    private val palette: MapPalette,
    private val sizePx: Int,
    private val density: Float,
    private val userAgent: String,
    /**
     * Calles a escala real (la vista de tu auto en la guía): una calle normal mide esto (dp) en el zoom [realZoom] y las
     * demás en proporción; al alejarse se achican como en la vida real. 0 = grosores de mapa (fijos en pantalla).
     */
    private val realRoadDp: Float = 0f,
    private val realZoom: Int = 20,
) : TileSource {
    private val app = context.applicationContext
    override val folder = "map_vector"
    override val attribution = "OpenFreeMap © OpenMapTiles © OpenStreetMap"
    override val attributionShort = "© OpenMapTiles © OpenStreetMap"
    override val sky = palette.land
    override val label = palette.label
    override val halo = palette.halo
    override val gzip = true

    /**
     * Las teselas ya leídas (una del 14 sirve a todas las suyas del 15 en adelante). [TileStore] llama a [draw] y [decode] con
     * el candado del archivo: la misma tesela no se lee dos veces a la vez. Ocho porque el mapa inclinado
     * mezcla orígenes del 12 al 14 (lo lejano con menos detalle) y con cuatro se volvían a leer.
     */
    private val parsed = LruCache<Long, VectorTile>(8)

    /** Los nombres de las calles por tesela origen: pesan poco y se guardan más que las teselas leídas. */
    private val names = LruCache<Long, TileNames>(NAMES_KEPT)

    override fun names(origin: Long): TileNames? = names.get(origin)

    /** Parsed vector geometry for a tile already decoded by this source. */
    fun vectorTile(origin: Long): VectorTile? = parsed.get(origin)

    /** Las leídas pesan (miles de formas); los nombres, poco: esos se quedan. */
    override fun trim() = parsed.evictAll()

    override fun forget(affected: (Long) -> Boolean) {
        for (origin in parsed.snapshot().keys) if (affected(origin)) parsed.remove(origin)
        for (origin in names.snapshot().keys) if (affected(origin)) names.remove(origin)
    }

    /** La dirección de los datos (de [template]) en memoria, cuándo se supo y el último intento fallido. */
    private var template: String? = null
    private var templateRead = false
    private var templateAt = 0L
    private var templateFailedAt = 0L
    /** Un hilo está preguntando por la dirección (los demás no esperan). */
    private var templateFetching = false

    override fun origin(key: Long): Long = dataOrigin(key)

    override fun url(origin: Long): String? =
        template()?.replace("{z}", "${keyZ(origin)}")?.replace("{x}", "${keyX(origin)}")?.replace("{y}", "${keyY(origin)}")

    override fun decode(data: ByteArray, key: Long, origin: Long, roads: RoadGraph?): ImageBitmap? {
        // Nombres solo de las teselas del 14 (cerca); las del 12–13 son lo lejano del mapa inclinado.
        val near = keyZ(origin) == DATA_ZOOM
        val tile = parsed.get(origin) ?: (parseVectorTile(unzip(data)) ?: return null).let {
            if (roads == null) it else it.withRoads(GraphTiles.roads(roads, origin, it.extent))
        }.also {
            parsed.put(origin, it)
            if (near) names.put(origin, TileNames(it.extent, it.names))
        }
        return render(tile, key, origin)
    }

    override fun draw(key: Long, origin: Long): ImageBitmap? = parsed.get(origin)?.let { render(it, key, origin) }

    /** El pedazo [key] de la tesela [origin] ya leída. */
    private fun render(tile: VectorTile, key: Long, origin: Long): ImageBitmap {
        val z = keyZ(key)
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.RGB_565)
        drawMinimal(Canvas(bitmap), tile, 1 shl (z - keyZ(origin)), pieceX(key, origin), pieceY(key, origin), z)
        return bitmap.asImageBitmap()
    }

    /** La parte ([sx], [sy]) de 1/[sub] de la tesela, con grosores de calle según el zoom [z]. */
    private fun drawMinimal(canvas: Canvas, t: VectorTile, sub: Int, sx: Int, sy: Int, z: Int) {
        canvas.drawColor(palette.land)
        val scale = sizePx.toFloat() * sub / t.extent
        canvas.translate(-sx * sizePx.toFloat(), -sy * sizePx.toFloat())
        canvas.scale(scale, scale)
        // Grosor en px de pantalla → en unidades de la tesela; un poco más delgado al alejarse.
        val zoomFactor = 2.0.pow(0.7 * (z - 16)).toFloat().coerceIn(0.35f, 4.5f)
        // Solo lo que toca este pedazo (más el grosor de la calle más ancha): del 17 son 64 pedazos por tesela.
        val window = t.extent.toFloat() / sub
        // A escala real: el grosor de la calle normal en este zoom (px de pantalla), del mismo tamaño que tu auto.
        val real = if (realRoadDp > 0f) realRoadDp * density * 2.0.pow(z - realZoom).toFloat() else 0f
        val margin = (if (real > 0f) real * REAL_RATIO[0] * 1.2f else (ROAD_WIDTH[0] + CASING) * density * zoomFactor) / scale
        val l = sx * window - margin
        val tp = sy * window - margin
        val r = (sx + 1) * window + margin
        val b = (sy + 1) * window + margin
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val path = Path()
        fun area(shapes: List<Shape>, color: Int) {
            fill.color = color
            for (s in shapes) if (s.touches(l, tp, r, b)) canvas.drawPath(s.toPath(path, close = true), fill)
        }
        // A escala real (la vista de tu auto) solo calles: sin manzanas, parques ni agua.
        if (realRoadDp <= 0f) {
            // Land use gives the base map visible urban and natural color zones.
            for (feature in t.landAreas) {
                val color = when (feature.type) {
                    LandAreaType.RESIDENTIAL -> palette.residential
                    LandAreaType.COMMERCIAL -> palette.commercial
                    LandAreaType.INDUSTRIAL -> palette.industrial
                    LandAreaType.FARMLAND -> palette.farmland
                    LandAreaType.GRASS -> palette.grass
                    LandAreaType.WOOD, LandAreaType.PARK -> palette.park
                    LandAreaType.OTHER -> palette.land
                }
                fill.color = color
                if (feature.shape.touches(l, tp, r, b)) canvas.drawPath(feature.shape.toPath(path, close = true), fill)
            }
            area(t.parks, palette.park)
            if (z >= 15) drawParkCanopies(canvas, t.parks, l, tp, r, b, scale, density)
            area(t.water, palette.water)
            if (z >= BUILDING_ZOOM) {
                fill.color = palette.building
                val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = palette.buildingEdge
                    style = Paint.Style.STROKE
                    strokeWidth = 0.7f * density / scale
                }
                // Extrusión isométrica ligera: primero la cara lateral desplazada, después la cubierta.
                // El desplazamiento se expresa en píxeles de la tesela para mantener altura visual al cambiar el zoom.
                val side = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = palette.buildingSide
                    style = Paint.Style.FILL
                }
                val roof = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = palette.building
                    style = Paint.Style.FILL
                }
                val roofEdge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = palette.buildingEdge
                    style = Paint.Style.STROKE
                    strokeWidth = 0.8f * density / scale
                }
                val roofHighlight = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = if (palette.building == 0xFFD8D4CE.toInt()) 0xFFF7F4EE.toInt() else 0xFF8297AA.toInt()
                    style = Paint.Style.STROKE
                    strokeWidth = 0.7f * density / scale
                }
                val buildingShadow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = 0x38000000
                    style = Paint.Style.FILL
                }
                for (building in t.buildings) {
                    // Extrusion follows real height/levels when tagged. The larger vertical component makes
                    // facades legible after the map's 50-degree camera projection on 1280x720 head units.
                    val extrusionPx = (building.heightMeters / 9f * 4.8f * density * zoomFactor).coerceIn(3f, 48f)
                    val dx = extrusionPx * 0.38f / scale
                    val dy = extrusionPx * 0.92f / scale
                    if (!building.shape.touches(l - dx * 1.5f, tp - dy * 1.5f, r, b)) continue
                    val footprint = building.shape.toPath(path, close = true)
                    // A short ground shadow separates the footprint from nearby roads and parks.
                    canvas.save()
                    canvas.translate(dx * 1.25f, dy * 1.25f)
                    canvas.drawPath(footprint, buildingShadow)
                    canvas.restore()
                    // Two facade tones add directional light and make individual walls easier to distinguish.
                    drawBuildingSides(canvas, building.shape, dx, dy, side)
                    canvas.drawPath(footprint, roof)
                    canvas.drawPath(footprint, roofEdge)
                    canvas.drawPath(footprint, roofHighlight)
                }
            }
        }
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        fun lines(shapes: List<Shape>, widthDp: Float, color: Int, realPx: Float = 0f) {
            if (shapes.isEmpty()) return
            stroke.color = color
            stroke.strokeWidth = if (realPx > 0f) realPx / scale else widthDp * density * zoomFactor / scale
            for (s in shapes) if (s.touches(l, tp, r, b)) canvas.drawPath(s.toPath(path, close = false), stroke)
        }
        if (realRoadDp <= 0f) lines(t.rivers, 2.4f, palette.water)
        // De las chicas a las grandes (las grandes encima); primero el borde de todas, luego el relleno.
        val tiers = if (z >= SERVICE_ZOOM) TIERS_ALL else TIERS_NO_SERVICE
        if (real > 0f) {
            drawRealRoads(canvas, t, tiers, real, z, scale, path, stroke, l, tp, r, b)
            return
        }
        for (tier in tiers) lines(t.roads[tier.ordinal], ROAD_WIDTH[tier.ordinal] + CASING, palette.casings[tier.ordinal])
        for (tier in tiers) lines(t.roads[tier.ordinal], ROAD_WIDTH[tier.ordinal], palette.roads[tier.ordinal])
    }

    /**
     * Las calles a escala real (la vista de tu auto, como Tesla): banqueta, orilla clara, asfalto y, encima, la raya del
     * centro (una amarilla delgada en las de doble sentido, blanca punteada en las anchas de un solo sentido). Por tipo, de las
     * chicas a las grandes: el asfalto de una grande tapa las rayas de la chica en el cruce. [real] = ancho en px de
     * pantalla de una calle con [REAL_RATIO] 1.
     */
    private fun drawRealRoads(
        canvas: Canvas, t: VectorTile, tiers: List<RoadTier>, real: Float, z: Int, scale: Float,
        path: Path, stroke: Paint, l: Float, tp: Float, r: Float, b: Float,
    ) {
        val dark = luminance(palette.land) < 0.2
        val look = if (dark) REAL_DARK else REAL_LIGHT
        // Las rayas y orillas se adelgazan al alejarse, pero nunca menos de un px.
        val line = (1.6f * density * 2.0.pow((z - realZoom).coerceAtMost(0)).toFloat()).coerceAtLeast(1f)
        fun draw(shapes: List<Shape>, widthPx: Float, color: Int, only: BooleanArray? = null, want: Boolean = true) {
            if (shapes.isEmpty() || widthPx <= 0f) return
            stroke.color = color
            stroke.strokeWidth = widthPx / scale
            for ((i, s) in shapes.withIndex()) {
                if (only != null && only[i] != want) continue
                if (s.touches(l, tp, r, b)) canvas.drawPath(s.toPath(path, close = false), stroke)
            }
        }
        // Las banquetas de todas primero: así en los cruces no quedan bordes atravesados.
        for (tier in tiers) draw(t.roads[tier.ordinal], real * REAL_RATIO[tier.ordinal] * (1f + SIDEWALK), look[0])
        for (tier in tiers) {
            val shapes = t.roads[tier.ordinal]
            val w = real * REAL_RATIO[tier.ordinal]
            draw(shapes, w, look[1])
            draw(shapes, w - 2 * line, look[2])
            // Las rayas solo donde la calle es bastante ancha para verse (lejos serían ruido).
            if (tier == RoadTier.SERVICE || w < 14f * density) continue
            val oneway = t.oneway[tier.ordinal]
            // Doble sentido: una sola raya amarilla, delgada.
            draw(shapes, line * 1.1f, look[3], oneway, want = false)
            // Un solo sentido y ancha (dos carriles o más): una raya blanca punteada.
            if (tier.ordinal <= RoadTier.SECONDARY.ordinal) {
                val dash = w * 0.9f / scale
                stroke.pathEffect = android.graphics.DashPathEffect(floatArrayOf(dash, dash * 1.6f), 0f)
                draw(shapes, line, look[4], oneway, want = true)
                stroke.pathEffect = null
            }
        }
    }

    /**
     * La dirección de las teselas: OpenFreeMap publica los datos por versión (su TileJSON dice
     * cuál es la actual). Se guarda una semana; sin red, la última conocida, y no se vuelve a
     * preguntar antes de [TEMPLATE_RETRY_MS]. La red va fuera del candado: mientras un hilo pregunta, los demás
     * se llevan la guardada (o null) sin esperar.
     */
    private fun template(): String? {
        val now = System.currentTimeMillis()
        val file = File(File(app.filesDir, folder), "tilejson_backup")
        synchronized(this) {
            if (!templateRead) {
                templateRead = true
                template = file.takeIf { it.exists() }?.readText()?.takeIf { it.isNotBlank() }
                templateAt = file.lastModified()
            }
            val saved = template
            if (saved != null && now - templateAt < TEMPLATE_MS) return saved
            if (templateFetching || now - templateFailedAt < TEMPLATE_RETRY_MS) return saved
            templateFetching = true
        }
        try {
            val fresh = runCatching {
                httpGet(app, TILEJSON, userAgent) { c, code ->
                    if (code == 200) JSONObject(c.inputStream.bufferedReader().readText()).getJSONArray("tiles").getString(0) else null
                }
            }.getOrNull()
            synchronized(this) {
                if (fresh == null) {
                    templateFailedAt = now
                    return template
                }
                file.parentFile?.mkdirs()
                file.writeText(fresh)
                template = fresh
                templateAt = now
                return fresh
            }
        } finally {
            synchronized(this) { templateFetching = false }
        }
    }

    private companion object {
        /** Las calles de servicio (estacionamientos, privadas) desde este zoom. */
        const val SERVICE_ZOOM = 15
        const val BUILDING_ZOOM = 15
        /** Los tipos de calle en el orden de dibujo (de las chicas a las grandes), con y sin las de servicio. */
        val TIERS_ALL = RoadTier.entries.reversed()
        val TIERS_NO_SERVICE = TIERS_ALL.filter { it != RoadTier.SERVICE }
        const val NAMES_KEPT = 48
        const val TEMPLATE_MS = 7 * 86_400_000L
        const val TEMPLATE_RETRY_MS = 10 * 60_000L
        // OpenFreeMap documents this mirror for networks that block the primary /planet path.
        const val TILEJSON = "https://tiles.openfreemap.org/backup_planet"
        /** Grosor de cada tipo de calle en el zoom 16 (dp), en el orden de [RoadTier]. */
        val ROAD_WIDTH = floatArrayOf(7f, 5.5f, 4.5f, 2.8f, 1.6f)
        /** A escala real, cada tipo de calle contra el ancho que se pide (tu auto): una normal es más ancha que el auto. */
        val REAL_RATIO = floatArrayOf(3.2f, 2.6f, 2.1f, 1.7f, 1.2f)
        /** El borde que separa la calle del fondo (dp de más a cada calle). */
        const val CASING = 1.5f
        /** La banqueta a escala real: esta fracción del ancho de la calle, repartida a los dos lados. */
        const val SIDEWALK = 0.35f
        /** A escala real (ARGB): banqueta, orilla, asfalto, raya amarilla y raya blanca; de noche y de día. */
        val REAL_DARK = intArrayOf(0xFF20252D.toInt(), 0xFF8A919C.toInt(), 0xFF101318.toInt(), 0xFFE9B93C.toInt(), 0xFFB9C0CA.toInt())
        val REAL_LIGHT = intArrayOf(0xFFD9DDE3.toInt(), 0xFF8E96A3.toInt(), 0xFF6B717B.toInt(), 0xFFF2C230.toInt(), 0xFFF4F6F8.toInt())
    }
}

/** La tesela que hay que leer para dibujar [key]: la misma hasta el zoom de los datos; más cerca, la del 14 que la contiene. */
internal fun dataOrigin(key: Long): Long {
    val z = keyZ(key)
    if (z <= DATA_ZOOM) return key
    val shift = z - DATA_ZOOM
    return tileKey(DATA_ZOOM, keyX(key) shr shift, keyY(key) shr shift)
}

/** Qué pedazo de [origin] es [key]: columna y fila dentro de ella (de 0 a 2^(zoom − zoom de origin) − 1). */
internal fun pieceX(key: Long, origin: Long) = keyX(key) - (keyX(origin) shl (keyZ(key) - keyZ(origin)))
internal fun pieceY(key: Long, origin: Long) = keyY(key) - (keyY(origin) shl (keyZ(key) - keyZ(origin)))

/**
 * Arbolado decorativo de parques: no representa posiciones OSM exactas; aporta volumen visual sin inventar
 * puntos de interés ni modificar las rutas. Se dibuja solo cerca y dentro de polígonos de parque.
 */
private fun drawParkCanopies(
    canvas: Canvas, parks: List<Shape>, left: Float, top: Float, right: Float, bottom: Float,
    scale: Float, density: Float,
) {
    val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x55303A32; style = Paint.Style.FILL }
    val trunk = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF594B35.toInt(); style = Paint.Style.STROKE; strokeWidth = 1.1f * density / scale }
    val canopy = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF236B45.toInt(); style = Paint.Style.FILL }
    val highlight = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF55A65E.toInt(); style = Paint.Style.FILL }
    val radius = 3.2f * density / scale
    val offsets = arrayOf(
        0.28f to 0.30f, 0.66f to 0.24f, 0.48f to 0.55f, 0.23f to 0.72f, 0.74f to 0.70f,
    )
    for (shape in parks) {
        if (!shape.touches(left, top, right, bottom)) continue
        val width = shape.right - shape.left
        val height = shape.bottom - shape.top
        if (width <= radius * 8f || height <= radius * 8f) continue
        for ((ox, oy) in offsets) {
            val x = shape.left + width * ox
            val y = shape.top + height * oy
            if (!insideShapeRingSet(shape, x, y)) continue
            canvas.drawCircle(x + radius * 0.35f, y + radius * 0.75f, radius * 1.15f, shadow)
            canvas.drawLine(x, y + radius * 0.35f, x, y + radius * 1.15f, trunk)
            canvas.drawCircle(x, y, radius, canopy)
            canvas.drawCircle(x - radius * 0.28f, y - radius * 0.3f, radius * 0.48f, highlight)
        }
    }
}

/** Par-impar entre anillos; respeta huecos de polígonos multiparte. */
private fun insideShapeRingSet(shape: Shape, x: Float, y: Float): Boolean {
    var inside = false
    for (part in shape.parts.indices) {
        val start = shape.parts[part]
        val end = if (part + 1 < shape.parts.size) shape.parts[part + 1] else shape.points.size / 2
        if (end - start < 3) continue
        var j = end - 1
        for (i in start until end) {
            val xi = shape.points[i * 2]
            val yi = shape.points[i * 2 + 1]
            val xj = shape.points[j * 2]
            val yj = shape.points[j * 2 + 1]
            if ((yi > y) != (yj > y) && x < (xj - xi) * (y - yi) / (yj - yi) + xi) inside = !inside
            j = i
        }
    }
    return inside
}

/** Dibuja fachadas extruidas con sombreado direccional según la orientación de cada pared. */
private fun drawBuildingSides(canvas: Canvas, shape: Shape, dx: Float, dy: Float, paint: Paint) {
    val points = shape.points
    val parts = shape.parts
    val face = Path()
    val base = paint.color
    val red = base ushr 16 and 0xFF
    val green = base ushr 8 and 0xFF
    val blue = base and 0xFF
    for (part in parts.indices) {
        val start = parts[part]
        val end = if (part + 1 < parts.size) parts[part + 1] else points.size / 2
        if (end - start < 3) continue
        for (i in start until end) {
            val next = if (i + 1 < end) i + 1 else start
            val x1 = points[i * 2]
            val y1 = points[i * 2 + 1]
            val x2 = points[next * 2]
            val y2 = points[next * 2 + 1]
            // Edges running mostly east-west receive the brighter facade; perpendicular walls stay darker.
            val horizontal = kotlin.math.abs(x2 - x1) >= kotlin.math.abs(y2 - y1)
            val shade = if (horizontal) 0.88f else 0.68f
            paint.color = (base and 0xFF000000.toInt()) or
                ((red * shade).toInt().coerceIn(0, 255) shl 16) or
                ((green * shade).toInt().coerceIn(0, 255) shl 8) or
                (blue * shade).toInt().coerceIn(0, 255)
            face.rewind()
            face.moveTo(x1, y1)
            face.lineTo(x2, y2)
            face.lineTo(x2 + dx, y2 + dy)
            face.lineTo(x1 + dx, y1 + dy)
            face.close()
            canvas.drawPath(face, paint)
        }
    }
    paint.color = base
}

private fun Shape.toPath(path: Path, close: Boolean): Path {
    path.rewind()
    for (p in parts.indices) {
        val start = parts[p]
        val end = if (p + 1 < parts.size) parts[p + 1] else points.size / 2
        path.moveTo(points[start * 2], points[start * 2 + 1])
        for (i in start + 1 until end) path.lineTo(points[i * 2], points[i * 2 + 1])
        if (close) path.close()
    }
    return path
}

/** Lo bajado comprimido (gzip) a los datos; si no venía comprimido, tal cual. */
private fun unzip(data: ByteArray): ByteArray =
    if (data.size > 2 && data[0] == 0x1F.toByte() && data[1] == 0x8B.toByte()) GZIPInputStream(data.inputStream()).use { it.readBytes() } else data
