package com.irvingguerra.litedash.feature.map

import org.junit.Assert.assertEquals
import org.junit.Test

class MapLookTest {
    @Test
    fun defaultsAreNotWritten() {
        assertEquals(MapTilt.FLAT, MapLook().tilt)
        assertEquals("", MapLook().encode())
        assertEquals(MapLook(), MapLook.parse(""))
        // Lo desconocido (de una versión futura) se ignora.
        assertEquals(MapLook(), MapLook.parse("view=globe;other=1"))
    }

    @Test
    fun roundTrip() {
        val look = MapLook(orientation = MapOrientation.HEADING, zoom = MapZoom.MID, style = MapStyle.DARK, tilt = MapTilt.MEDIUM)
        assertEquals(look, MapLook.parse(look.encode()))
        assertEquals(16, MapZoom.MID.level)
        assertEquals(MapTilt.MEDIUM, MapLook.parse("tilt=medium").tilt)
        assertEquals(MapLook(), MapLook.parse("tilt=unknown"))
        // La antigua clave de vista inclinada se ignora; ahora la perspectiva se guarda en tilt.
        assertEquals(MapLook(), MapLook.parse("view=tilted"))
        assertEquals(true, MapLook(style = MapStyle.THEME).dark(themeDark = true))
        assertEquals(false, MapLook(style = MapStyle.LIGHT).dark(themeDark = true))
        // El mapa «Completo» ya no existe (después de la 1.5.15): lo guardado con él se lee como el minimalista, con lo demás igual.
        assertEquals(MapLook(), MapLook.parse("detail=minimal"))
        assertEquals(MapLook(zoom = MapZoom.FAR), MapLook.parse("detail=full;zoom=far"))
    }

    @Test
    fun paletteRoundTrip() {
        val look = MapLook(palette = MapPalettes.CUSTOM, custom = 0x1F4FD8, flow = false)
        assertEquals("palette=custom;color=1f4fd8;flow=off", look.encode())
        assertEquals(look, MapLook.parse(look.encode()))
        val tilted = MapLook(tilt = MapTilt.GENTLE, zoom = MapZoom.NEAR)
        assertEquals("zoom=near;tilt=25", tilted.encode())
        assertEquals(tilted, MapLook.parse(tilted.encode()))
        // Los grados personalizados se conservan y el preset más cercano se usa solo como compatibilidad.
        val customAngle = MapLook(cameraAngle = 42)
        val parsedAngle = MapLook.parse(customAngle.encode())
        assertEquals(42, parsedAngle.cameraAngle)
        assertEquals(MapTilt.MEDIUM, parsedAngle.tilt)
        // También se siguen leyendo los valores con nombre guardados por versiones anteriores.
        assertEquals(25, MapLook.parse("tilt=gentle").cameraAngle)
        // De fábrica: la paleta nueva, sin color y con la ruta animada.
        assertEquals(MapPalette.NIGHT, MapLook().colors(themeDark = true, interfaceColor = 0x7A3FE0))
        assertEquals(MapPalette.DAY, MapLook(style = MapStyle.LIGHT).colors(themeDark = true, interfaceColor = null))
        // Propio sin color guardado (no debería pasar): la de fábrica. Un color raro se ignora.
        assertEquals(MapPalette.DAY, MapLook(palette = MapPalettes.CUSTOM).colors(themeDark = false, interfaceColor = null))
        assertEquals(null, MapLook.parse("palette=custom;color=zz").custom)
    }
}
