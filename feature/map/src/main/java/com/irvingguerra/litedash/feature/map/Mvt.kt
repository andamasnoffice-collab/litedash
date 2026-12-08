package com.irvingguerra.litedash.feature.map

/**
 * Datos cartográficos usados para dibujar teselas vectoriales OpenMapTiles: zonas de uso de suelo,
 * cobertura vegetal, edificios, agua, ríos, calles y nombres. Coordenadas en unidades de [extent].
 */
class VectorTile(
    val extent: Int,
    val water: List<Shape>,
    val parks: List<Shape>,
    val rivers: List<Shape>,
    /** Por [RoadTier.ordinal]. */
    val roads: List<List<Shape>>,
    val names: List<RoadName>,
    /** De un solo sentido, por [RoadTier.ordinal] y en el orden de [roads] (las de doble sentido llevan raya amarilla). */
    val oneway: List<BooleanArray> = roads.map { BooleanArray(it.size) },
    val landAreas: List<LandArea> = emptyList(),
    val buildings: List<Building> = emptyList(),
)

enum class LandAreaType { RESIDENTIAL, COMMERCIAL, INDUSTRIAL, FARMLAND, GRASS, WOOD, PARK, OTHER }

class LandArea(val type: LandAreaType, val shape: Shape)

/** Huella de edificio y altura real declarada en los datos vectoriales (metros). */
class Building(val shape: Shape, val heightMeters: Float)

/** Una calle con nombre (capa `transportation_name`): su trazo y su tipo. */
class RoadName(val name: String, val tier: RoadTier, val shape: Shape)

/** Una línea o un contorno: x, y, x, y… ([parts] = en qué punto empieza cada pedazo). */
class Shape(val points: FloatArray, val parts: IntArray) {
    // El rectángulo que lo encierra: al dibujar una parte de la tesela se saltan los que no la tocan.
    val left: Float
    val top: Float
    val right: Float
    val bottom: Float

    init {
        var l = Float.MAX_VALUE; var t = Float.MAX_VALUE; var r = -Float.MAX_VALUE; var b = -Float.MAX_VALUE
        for (i in points.indices step 2) {
            l = minOf(l, points[i]); r = maxOf(r, points[i]); t = minOf(t, points[i + 1]); b = maxOf(b, points[i + 1])
        }
        left = l; top = t; right = r; bottom = b
    }

    /** ¿Toca el rectángulo dado (en unidades de la tesela)? Sin puntos, nunca. */
    fun touches(l: Float, t: Float, r: Float, b: Float) = right >= l && left <= r && bottom >= t && top <= b
}

/** De la autopista a las de servicio; el orden es el de dibujo inverso (las grandes van encima). */
enum class RoadTier { MOTORWAY, PRIMARY, SECONDARY, MINOR, SERVICE }

/** El tipo de calle de OpenMapTiles (`class`) en su grupo; null = no se dibuja (veredas, vías del tren…). */
fun roadTier(osmClass: String?): RoadTier? = when (osmClass) {
    "motorway", "trunk" -> RoadTier.MOTORWAY
    "primary" -> RoadTier.PRIMARY
    "secondary", "tertiary" -> RoadTier.SECONDARY
    "minor" -> RoadTier.MINOR
    "service" -> RoadTier.SERVICE
    else -> null
}

/**
 * Lee lo que se usa de [data] (ya sin gzip). Una tesela dañada da lo que se alcanzó a leer; null si
 * traía algo pero ni una capa (no es una tesela: p. ej. la página de un portal cautivo). Vacía = no hay nada ahí.
 */
fun parseVectorTile(data: ByteArray): VectorTile? {
    val water = ArrayList<Shape>()
    val parks = ArrayList<Shape>()
    val landAreas = ArrayList<LandArea>()
    val buildings = ArrayList<Building>()
    val rivers = ArrayList<Shape>()
    val roads = List(RoadTier.entries.size) { ArrayList<Shape>() }
    val oneway = List(RoadTier.entries.size) { ArrayList<Boolean>() }
    val names = ArrayList<RoadName>()
    var extent = 4096
    var layers = 0
    val tile = Pbf(data)
    try {
        while (tile.more()) {
            val tag = tile.tag()
            if (tag != LAYER) {
                tile.skip(tag)
                continue
            }
            layers++
            val layer = readLayer(tile.message()) ?: continue
            extent = layer.extent
            val classKey = layer.keys.indexOf("class")
            when (layer.name) {
                "water" -> layer.features.forEach { f -> if (f.type == POLYGON && f.value(layer, classKey) != "swimming_pool") water += f.shape() }
                // Una sola pasada: clasifica cobertura del suelo y separa parques/bosques del resto.
                // La capa "park" no se pinta entera para evitar teñir zonas históricas completas.
                "landcover" -> {
                    val subclassKey = layer.keys.indexOf("subclass")
                    layer.features.forEach { f ->
                        if (f.type != POLYGON) return@forEach
                        val type = when (f.value(layer, subclassKey) ?: f.value(layer, classKey)) {
                            "park" -> LandAreaType.PARK
                            "wood", "forest" -> LandAreaType.WOOD
                            "grass", "grassland", "meadow" -> LandAreaType.GRASS
                            "farmland", "orchard", "vineyard" -> LandAreaType.FARMLAND
                            else -> LandAreaType.OTHER
                        }
                        val shape = f.shape()
                        if (type == LandAreaType.PARK || type == LandAreaType.WOOD) parks += shape
                        else if (type != LandAreaType.OTHER) landAreas += LandArea(type, shape)
                    }
                }
                "landuse" -> layer.features.forEach { f ->
                    if (f.type != POLYGON) return@forEach
                    val type = when (f.value(layer, classKey)) {
                        "residential" -> LandAreaType.RESIDENTIAL
                        "commercial", "retail", "education", "hospital" -> LandAreaType.COMMERCIAL
                        "industrial", "railway" -> LandAreaType.INDUSTRIAL
                        "farmland", "orchard", "vineyard" -> LandAreaType.FARMLAND
                        "grass", "meadow", "cemetery" -> LandAreaType.GRASS
                        "park" -> LandAreaType.PARK
                        "wood" -> LandAreaType.WOOD
                        else -> LandAreaType.OTHER
                    }
                    if (type != LandAreaType.OTHER) landAreas += LandArea(type, f.shape())
                }
                "building" -> {
                    val renderHeightKey = layer.keys.indexOf("render_height")
                    val heightKey = layer.keys.indexOf("height")
                    val levelsKey = layer.keys.indexOf("building:levels")
                    layer.features.forEach { f ->
                        if (f.type != POLYGON) return@forEach
                        val meters = parseBuildingHeight(
                            f.value(layer, renderHeightKey) ?: f.value(layer, heightKey),
                            f.value(layer, levelsKey),
                        )
                        buildings += Building(f.shape(), meters)
                    }
                }
                "waterway" -> layer.features.forEach { f -> if (f.type == LINE && f.value(layer, classKey) in RIVERS) rivers += f.shape() }
                "transportation" -> {
                    val onewayKey = layer.keys.indexOf("oneway")
                    layer.features.forEach { f ->
                        if (f.type != LINE) return@forEach
                        roadTier(f.value(layer, classKey))?.let {
                            // Primero todo lo que se lee (una tesela cortada truena aquí): la forma y su sentido van juntos.
                            // OpenMapTiles: 1 o -1 = un solo sentido; 0 o sin dato = doble.
                            val single = f.value(layer, onewayKey).let { v -> v != null && v != "0" }
                            val shape = f.shape()
                            roads[it.ordinal] += shape
                            oneway[it.ordinal] += single
                        }
                    }
                }
                "transportation_name" -> {
                    val nameKey = layer.keys.indexOf("name")
                    layer.features.forEach { f ->
                        if (f.type != LINE) return@forEach
                        val tier = roadTier(f.value(layer, classKey)) ?: return@forEach
                        val name = f.value(layer, nameKey)?.takeIf { it.isNotBlank() } ?: return@forEach
                        names += RoadName(name, tier, f.shape())
                    }
                }
            }
        }
    } catch (_: RuntimeException) {
        // Dañada o cortada (fuera de rango al leerla): lo que se alcanzó a leer.
    }
    if (layers == 0 && data.isNotEmpty()) return null
    // Painter order: distant/upper footprints first, foreground buildings last. This reduces roof/facade
    // overlap artifacts when adjacent polygons touch or overlap in the same vector tile.
    buildings.sortBy { it.shape.bottom }
    return VectorTile(
        extent, water, parks, rivers, roads, names, oneway.map { it.toBooleanArray() }, landAreas, buildings,
    )
}

/** Altura declarada en metros; si falta, estima 3 m por nivel o usa 9 m para no perder volumen. */
private fun parseBuildingHeight(height: String?, levels: String?): Float {
    val parsed = height?.trim()?.removeSuffix("m")?.trim()?.toFloatOrNull()
    if (parsed != null && parsed.isFinite() && parsed > 0f) return parsed.coerceIn(3f, 120f)
    val count = levels?.trim()?.toFloatOrNull()
    if (count != null && count.isFinite() && count > 0f) return (count * 3f).coerceIn(3f, 120f)
    return 9f
}

private val USED_LAYERS = setOf("water", "landcover", "landuse", "building", "waterway", "transportation", "transportation_name")
private val RIVERS = setOf("river", "canal")

private class Layer(val name: String, val extent: Int, val keys: List<String>, val values: List<String?>, val features: List<Feature>)

private class Feature(val type: Int, val tags: Pbf?, val geometry: Pbf?) {
    /** El valor de texto de la etiqueta con índice [k] en las claves de [layer] (-1 = la capa no la trae). */
    fun value(layer: Layer, k: Int): String? {
        if (k < 0) return null
        val t = tags?.copy() ?: return null
        while (t.more()) {
            val ki = t.varint().toInt()
            val vi = t.varint().toInt()
            if (ki == k) return layer.values.getOrNull(vi)
        }
        return null
    }

    /** Los comandos de la geometría (MoveTo, LineTo, ClosePath) a puntos absolutos. */
    fun shape(): Shape {
        val g = geometry?.copy() ?: return Shape(FloatArray(0), IntArray(0))
        var points = FloatArray(64)
        var n = 0
        val parts = ArrayList<Int>()
        var x = 0
        var y = 0
        while (g.more()) {
            val command = g.varint().toInt()
            val id = command and 7
            val count = command ushr 3
            if (id == CLOSE) continue
            repeat(count) {
                x += zigzag(g.varint())
                y += zigzag(g.varint())
                if (id == MOVE_TO) parts += n / 2
                if (n + 2 > points.size) points = points.copyOf(points.size * 2)
                points[n++] = x.toFloat()
                points[n++] = y.toFloat()
            }
        }
        return Shape(points.copyOf(n), parts.toIntArray())
    }
}

/** La capa de [p]; null si no se usa: se deja sin leer sus elementos. */
private fun readLayer(p: Pbf): Layer? {
    var name = ""
    var extent = 4096
    val keys = ArrayList<String>()
    val values = ArrayList<String?>()
    val features = ArrayList<Pbf>()
    while (p.more()) {
        when (val tag = p.tag()) {
            NAME -> name = p.string()
            FEATURE -> features += p.message()
            KEY -> keys += p.string()
            VALUE -> values += readValue(p.message())
            EXTENT -> extent = p.varint().toInt()
            else -> p.skip(tag)
        }
        // Las capas que no se usan no se leen (edificios, negocios, números de casa, límites…).
        if (name.isNotEmpty() && name !in USED_LAYERS) return null
    }
    return Layer(name, extent, keys, values, features.map(::readFeature))
}

private fun readFeature(p: Pbf): Feature {
    var type = 0
    var tags: Pbf? = null
    var geometry: Pbf? = null
    while (p.more()) {
        when (val tag = p.tag()) {
            TAGS -> tags = p.message()
            TYPE -> type = p.varint().toInt()
            GEOMETRY -> geometry = p.message()
            else -> p.skip(tag)
        }
    }
    return Feature(type, tags, geometry)
}

/** El valor de una etiqueta como texto: los números (el sentido) también, escritos en decimal. */
private fun readValue(p: Pbf): String? {
    while (p.more()) {
        when (val tag = p.tag()) {
            STRING_VALUE -> return p.string()
            FLOAT_VALUE -> return java.lang.Float.intBitsToFloat(p.fixed32()).toString()
            DOUBLE_VALUE -> return java.lang.Double.longBitsToDouble(p.fixed64()).toString()
            INT_VALUE, UINT_VALUE, BOOL_VALUE -> return p.varint().toString()
            SINT_VALUE -> return zigzag(p.varint()).toString()
            else -> p.skip(tag)
        }
    }
    return null
}

private fun zigzag(n: Long): Int = ((n ushr 1) xor -(n and 1)).toInt()

/** Lector mínimo de protobuf sobre una parte de [b]. */
internal class Pbf(private val b: ByteArray, private var pos: Int = 0, private val end: Int = b.size) {
    fun more() = pos < end
    fun copy() = Pbf(b, pos, end)

    fun varint(): Long {
        var result = 0L
        var shift = 0
        while (true) {
            val x = b[pos++].toInt()
            result = result or ((x and 0x7F).toLong() shl shift)
            if (x and 0x80 == 0) return result
            shift += 7
        }
    }

    fun tag(): Int = varint().toInt()

    fun fixed32(): Int {
        var v = 0
        for (i in 0 until 4) v = v or ((b[pos++].toInt() and 0xFF) shl (8 * i))
        return v
    }

    fun fixed64(): Long {
        var v = 0L
        for (i in 0 until 8) v = v or ((b[pos++].toLong() and 0xFF) shl (8 * i))
        return v
    }

    fun message(): Pbf {
        val length = varint().toInt()
        return Pbf(b, pos, pos + length).also { pos += length }
    }

    fun string(): String {
        val length = varint().toInt()
        return String(b, pos, length, Charsets.UTF_8).also { pos += length }
    }

    fun skip(tag: Int) {
        when (tag and 7) {
            0 -> varint()
            1 -> pos += 8
            2 -> pos += varint().toInt()
            5 -> pos += 4
            else -> pos = end // desconocido: lo que queda no se puede leer
        }
    }
}

// Campos del formato (número de campo << 3 | tipo de dato).
private const val LAYER = 3 shl 3 or 2
private const val NAME = 1 shl 3 or 2
private const val FEATURE = 2 shl 3 or 2
private const val KEY = 3 shl 3 or 2
private const val VALUE = 4 shl 3 or 2
private const val EXTENT = 5 shl 3 or 0
private const val TAGS = 2 shl 3 or 2
private const val TYPE = 3 shl 3 or 0
private const val GEOMETRY = 4 shl 3 or 2
private const val STRING_VALUE = 1 shl 3 or 2
private const val FLOAT_VALUE = 2 shl 3 or 5
private const val DOUBLE_VALUE = 3 shl 3 or 1
private const val INT_VALUE = 4 shl 3 or 0
private const val UINT_VALUE = 5 shl 3 or 0
private const val SINT_VALUE = 6 shl 3 or 0
private const val BOOL_VALUE = 7 shl 3 or 0

private const val LINE = 2
private const val POLYGON = 3
private const val MOVE_TO = 1
private const val CLOSE = 7
