package pl.kiedydojade.driver

import android.Manifest
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.maplibre.android.MapLibre
import pl.kiedydojade.driver.ui.ChooseScreen
import pl.kiedydojade.driver.ui.DriveScreen
import pl.kiedydojade.driver.ui.DriverTheme

class MainActivity : ComponentActivity() {
    private val model: DriverViewModel by viewModels()
    private val askLocation =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { model.onVisible() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        MapLibre.getInstance(this)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent {
            DriverTheme {
                val drive by model.drive.collectAsStateWithLifecycle()
                val choose by model.choose.collectAsStateWithLifecycle()
                val d = drive
                if (d == null) ChooseScreen(choose, model) else DriveScreen(d, model, ::requestLocation)
            }
        }
    }

    private fun requestLocation() = askLocation.launch(
        arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
    )

    override fun onStart() {
        super.onStart()
        model.onVisible()
    }

    override fun onStop() {
        model.onHidden()
        super.onStop()
    }
}
