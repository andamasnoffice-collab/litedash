#!/usr/bin/env bash
# Apply 3D car grounding fixes to Guide.kt (idempotent)
set -euo pipefail
F=app/src/main/java/com/irvingguerra/litedash/Guide.kt
test -f "$F"

# 1) Import MapTilt if missing
if ! grep -q 'import com.irvingguerra.litedash.feature.map.MapTilt' "$F"; then
  sed -i 's|import com.irvingguerra.litedash.feature.map.MapOrientation|import com.irvingguerra.litedash.feature.map.MapOrientation\nimport com.irvingguerra.litedash.feature.map.MapTilt|' "$F"
fi

# 2) Force STEEP tilt in CarView look
python3 - <<'PY2'
from pathlib import Path
p = Path("app/src/main/java/com/irvingguerra/litedash/Guide.kt")
t = p.read_text()
old = """    val look = remember(d.prefs.mapLook) {
        MapLook.parse(d.prefs.mapLook.orEmpty()).copy(zoom = MapZoom.AUTO, orientation = MapOrientation.HEADING)
    }"""
new = """    // Force STEEP tilt / 42° camera for true 3D car-on-road feel.
    val look = remember(d.prefs.mapLook) {
        MapLook.parse(d.prefs.mapLook.orEmpty()).copy(
            zoom = MapZoom.AUTO,
            orientation = MapOrientation.HEADING,
            tilt = MapTilt.STEEP,
            cameraAngle = 42,
        )
    }"""
if old in t:
    t = t.replace(old, new, 1)
    p.write_text(t)
    print("look: updated")
elif "MapTilt.STEEP" in t:
    print("look: already patched")
else:
    raise SystemExit("look block not found")
PY2

# 3) Fix GLB scale and anchor bias
python3 - <<'PY3'
from pathlib import Path
p = Path("app/src/main/java/com/irvingguerra/litedash/Guide.kt")
t = p.read_text()
old = """            val anchorY = mapFocus?.let { it.top + it.height * 0.82f } ?: 0.82f
            val modelWidth = (carDp * 1.7f).dp
            val modelHeight = modelWidth * 1.15f
            if (d.prefs.glbMapModel) Box(
                Modifier.offset(
                    x = (maxWidth - modelWidth) / 2,
                    y = maxHeight * anchorY - modelHeight / 2,
                ).size(modelWidth, modelHeight),
            ) {"""
new = """            // GPS focus on the tilted map sits at ~82% of the focus rect (ANCHOR_TILTED).
            // Size the GLB to the same road scale as the 2D marker (no arbitrary 1.7x).
            // Bias the box so the tyre contact plane lands on that focus point.
            val anchorY = mapFocus?.let { it.top + it.height * 0.82f } ?: 0.82f
            val modelWidth = carDp.dp
            val modelHeight = modelWidth * 1.2f
            if (d.prefs.glbMapModel) Box(
                Modifier.offset(
                    x = (maxWidth - modelWidth) / 2,
                    y = maxHeight * anchorY - modelHeight * 0.68f,
                ).size(modelWidth, modelHeight),
            ) {"""
if old in t:
    t = t.replace(old, new, 1)
    p.write_text(t)
    print("overlay: updated")
elif "0.68f" in t and "1.7f" not in t:
    print("overlay: already patched")
else:
    raise SystemExit("overlay block not found")
PY3

echo "Guide.kt 3D car grounding applied"
