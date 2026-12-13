package pl.example.gpxgenerator.ui

import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import pl.example.gpxgenerator.GeneratorViewModel
import pl.example.gpxgenerator.location.currentLocation

@Composable
internal fun CurrentLocationButton(model: GeneratorViewModel) {
    val app = LocalContext.current.applicationContext
    fun granted(permission: String) = ContextCompat.checkSelfPermission(app, permission) == PackageManager.PERMISSION_GRANTED
    fun locate() {
        val precise = granted(ACCESS_FINE_LOCATION)
        if (precise || granted(ACCESS_COARSE_LOCATION)) {
            model.requestRouteChange {
                model.locateStart(precise) { currentLocation(app, precise) }
            }
        } else {
            model.startLocationHint.value = "Aby użyć swojej pozycji, zezwól na lokalizację w ustawieniach aplikacji lub wybierz start na mapie."
        }
    }
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { locate() }
    OutlinedButton(
        enabled = !model.isLoading.value && !model.isLocatingStart.value,
        onClick = {
            if (granted(ACCESS_COARSE_LOCATION) || granted(ACCESS_FINE_LOCATION)) locate()
            else permissions.launch(arrayOf(ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION))
        }
    ) {
        Text(if (model.isLocatingStart.value) "Ustalanie pozycji…" else "Użyj mojej lokalizacji")
    }
    model.startLocationHint.value?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
}
