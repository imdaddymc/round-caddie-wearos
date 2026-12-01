package caddie.wear

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.wear.ambient.AmbientLifecycleObserver
import caddie.wear.ui.CaddieApp as CaddieUi
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val controller get() = (application as CaddieApp).controller

    private val ambientObserver = AmbientLifecycleObserver(
        this,
        object : AmbientLifecycleObserver.AmbientLifecycleCallback {
            override fun onEnterAmbient(ambientDetails: AmbientLifecycleObserver.AmbientDetails) = controller.setAmbient(true)
            override fun onExitAmbient() = controller.setAmbient(false)
            override fun onUpdateAmbient() {}
        },
    )

    private val askPermissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        controller.onPermission(hasLocation())
        controller.onWorkoutPermission()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Keeps distances on screen, dimmed, when the wrist drops (always-on display).
        lifecycle.addObserver(ambientObserver)

        controller.onPermission(hasLocation())
        if (!hasLocation()) requestPermissions()

        // While the app is open and a round is in play, keep a foreground service running so
        // GPS and auto-advance continue with the screen off.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                controller.setVisible(true)
                try {
                    controller.state.map { it.roundActive }.distinctUntilChanged().collect { active ->
                        if (active && hasLocation()) RoundService.start(this@MainActivity)
                    }
                } finally {
                    controller.setVisible(false)
                }
            }
        }

        setContent { CaddieUi(controller, onRequestPermission = ::requestPermissions) }
    }

    private fun requestPermissions() {
        val perms = mutableListOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        if (Build.VERSION.SDK_INT >= 33) perms.add(Manifest.permission.POST_NOTIFICATIONS)
        if (controller.state.value.trackWorkout) {
            perms.add(Manifest.permission.BODY_SENSORS)
            perms.add(Manifest.permission.ACTIVITY_RECOGNITION)
        }
        askPermissions.launch(perms.toTypedArray())
    }

    private fun hasLocation() =
        ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
}
