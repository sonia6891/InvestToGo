package com.sonia.etftogo

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.sonia.etftogo.ui.shell.LaunchGate

/** One activity; everything is Compose. The launch arguments come in the Intent's "args" extra ([LaunchArgs]). */
class MainActivity : ComponentActivity() {
    private val store: AppStore by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        store.start(LaunchArgs.from(intent))
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) = store.returnedToFront()
            override fun onStop(owner: LifecycleOwner) = store.leftFront()
        })
        setContent { LaunchGate(store) }
    }
}
