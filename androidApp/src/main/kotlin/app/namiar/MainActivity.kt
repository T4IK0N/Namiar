package app.namiar

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import app.namiar.ui.MainViewModel
import app.namiar.ui.NamiarScreen
import app.namiar.ui.NamiarTheme

// single activity, all UI is Jetpack Compose
class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge() // the map draws under the system bars
        setContent { NamiarTheme { NamiarScreen(vm) } } // Compose entry point
    }

    // the live connection exists only while the screen is visible,
    // so the server knows when somebody is actually watching
    override fun onStart() { super.onStart(); vm.onForeground() }
    override fun onStop() { vm.onBackground(); super.onStop() }
}
