// Ajustes → Tu auto: el auto elegido, sus modelos descargados y el catálogo.
package com.irvingguerra.litedash

import com.irvingguerra.litedash.core.ui.Radius
import android.content.Intent
import android.text.format.Formatter
import java.io.IOException
import org.json.JSONException
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.irvingguerra.litedash.core.ui.Button
import com.irvingguerra.litedash.core.ui.Icon
import com.irvingguerra.litedash.core.ui.Icons
import com.irvingguerra.litedash.core.ui.Label
import com.irvingguerra.litedash.core.ui.LocalColors
import com.irvingguerra.litedash.core.ui.raised
import com.irvingguerra.litedash.core.ui.TextInput
import com.irvingguerra.litedash.core.ui.Typography
import com.irvingguerra.litedash.feature.apps.normalize
import com.irvingguerra.litedash.feature.car.CAR_ASPECT
import com.irvingguerra.litedash.feature.car.CarDrawing
import com.irvingguerra.litedash.feature.car.CarPackage
import com.irvingguerra.litedash.feature.car.CarRepository
import com.irvingguerra.litedash.feature.car.CarStill
import com.irvingguerra.litedash.feature.car.CarTurntable
import com.irvingguerra.litedash.feature.car.CatalogEntry
import com.irvingguerra.litedash.feature.car.PaintFinish
import com.irvingguerra.litedash.feature.map.GlbVehiclePreview

/** Dónde se recuerda la pestaña de Tu auto. */
private const val CAR_TABS = "car"

/** Ajustes → Tu auto abre en Modelos («Ver el catálogo» de la bienvenida). */
internal fun openCarModels() = selectTab(CAR_TABS, 1)

/**
 * Ajustes → Tu auto, en tarjetas: el auto (nombre y color), las opciones del modelo
 * elegido justo debajo (sin bajar toda la lista), los modelos descargados a la vista
 * y el catálogo con buscador y filtro por marca. Las descargas viven en el
 * repositorio: siguen aunque se cierre Ajustes.
 */
@Composable
internal fun CarSettings(d: Dependencies) {
    val prefs = d.prefs
    val cars = d.cars
    val c = LocalColors.current
    val pkg = cars.pkg(prefs.carModel)
    val installed = cars.installed
    var catalog by remember { mutableStateOf<List<CatalogEntry>?>(null) }
    var unreachable by remember { mutableStateOf(false) }
    // Cada «Reintentar» lo sube y vuelve a pedir el catálogo.
    var attempt by remember { mutableIntStateOf(0) }
    // La falla de una descarga de otra vez no se queda pegada al volver a entrar.
    LaunchedEffect(Unit) { cars.forgetFailure() }
    LaunchedEffect(cars.hasCatalog, attempt) {
        if (!cars.hasCatalog) return@LaunchedEffect
        unreachable = false
        // Sin red, un 4xx (también IOException) o un catálogo que no es JSON: se avisa abajo con «Reintentar».
        try {
            catalog = cars.catalog()
        } catch (e: IOException) {
            unreachable = true
        } catch (e: JSONException) {
            unreachable = true
        }
    }
    val tab = tabs(listOf(R.string.tab_my_car, R.string.tab_models), CAR_TABS)
    val entry = pkg?.let { p -> catalog?.firstOrNull { it.id == p.id } }

    if (tab == 0) SettingsCard {
        Box(Modifier.fillMaxWidth().widthIn(max = 520.dp).aspectRatio(1.8f)) {
            if (pkg != null) {
                // Arriba el auto; abajo queda lugar para su sombra y su reflejo en el piso.
                CarTurntable(cars, pkg, prefs.carPaint, Modifier.fillMaxWidth().fillMaxHeight(0.72f), prefs.carAngle, { prefs.carAngle = it })
            } else {
                CarDrawing(prefs.carColor, Modifier.fillMaxWidth().align(Alignment.Center))
            }
        }
        Label(stringResource(R.string.car_home_help), Typography.small, c.textMuted)
        Label(stringResource(R.string.name), Typography.label, c.textMuted)
        CarNameField(prefs, pkg?.name ?: stringResource(R.string.my_car))
        Label(stringResource(R.string.color), Typography.label, c.textMuted)
        CarColorPicker(prefs)
        if (pkg != null) FinishPicker(prefs, cars, pkg, entry)
    }
    // GLB yang dibundel di APK: preview Filament sungguhan, bukan sprite/bitmap putaran lama.
    if (tab == 0) SettingsCard("Model kendaraan 3D (GLB)") {
        Box(Modifier.fillMaxWidth().height(240.dp).clip(RoundedCornerShape(12.dp))) {
            GlbVehiclePreview(Modifier.fillMaxSize())
        }
        Label("Model 3D minivan dari assets/models/minivan.glb", Typography.small, c.textMuted)
    }
    if (tab == 0 && pkg != null) {
        SettingsCard("${pkg.make} ${pkg.name} ${entry?.years ?: pkg.year}") {
            ModelOptions(cars, pkg, entry, onDelete = { prefs.carModel = null; cars.delete(pkg) })
        }
    }
    if (tab == 1 && (cars.hasCatalog || installed.isNotEmpty() || cars.unreadable.isNotEmpty())) {
        SettingsCard(stringResource(R.string.your_models)) { DownloadedModels(prefs, cars, catalog) }
    }
    if (tab == 1) {
        if (cars.hasCatalog) {
            SettingsCard(stringResource(R.string.catalog)) {
                val list = catalog
                if (list != null) {
                    CatalogSearch(prefs, cars, list)
                } else if (unreachable) {
                    // Falló la lista: el error y con qué intentarlo otra vez (nada de «Buscando…»).
                    Label(downloadError(R.string.catalog_error), Typography.small, c.danger)
                    Button(stringResource(R.string.retry), { attempt++ })
                } else {
                    Label(stringResource(R.string.checking), Typography.small, c.textMuted)
                }
            }
        } else if (installed.isEmpty() && cars.unreadable.isEmpty()) {
            SettingsCard { Label(stringResource(R.string.car_coming_soon), Typography.small, c.textMuted) }
        }
    }
    if (tab == 0) GpsSpeedCorrectionSettings(d.prefs)
}
