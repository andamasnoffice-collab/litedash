/**
 * Ancho del marcador del auto (dp): reducido para no tapar calles ni rutas en pantallas de auto.
 * Mantiene un tamaño legible, entre 16 y 34 dp, y nunca supera el 8 % del hueco.
 */
fun markerWidthDp(shortSideDp: Float): Float =
    (shortSideDp * MARKER_SHARE).coerceIn(MARKER_MIN_DP, MARKER_MAX_DP).coerceAtMost(shortSideDp * MARKER_MAX_SHARE)

private const val MARKER_SHARE = 0.032f
private const val MARKER_MAX_SHARE = 0.08f
private const val MARKER_MIN_DP = 16f
private const val MARKER_MAX_DP = 34f

/** Puntos seguidos fuera del alcance para dejar de revisar (la ruta ya se fue lejos). */
private const val ROUTE_OUT_POINTS = 1500

/** Tramos sueltos (x0, y0, x1, y1 cada uno) que se reusan cuadro a cuadro; [size] = cuántos números hay. */
private class Segments {
    var points = FloatArray(1024)