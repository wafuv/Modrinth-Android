package com.wafuv.modrinth

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.wafuv.modrinth.data.AppSettings
import com.wafuv.modrinth.ui.AppNavigation
import com.wafuv.modrinth.ui.ClientTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow

@AndroidEntryPoint
class MainActivity : AppCompatActivity() {
    @Inject lateinit var settings: AppSettings
    private val incoming = MutableStateFlow<Uri?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        incoming.value = if (savedInstanceState == null) intent.data
        else savedInstanceState.getString("pendingLink")?.let(Uri::parse)
        val theme = settings.observe("theme", "dark")
        setContent {
            val mode by theme.collectAsStateWithLifecycle("dark")
            val uri by incoming.collectAsStateWithLifecycle()
            ClientTheme(mode) { AppNavigation(uri, consumeUri = { incoming.value = null }) }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("pendingLink", incoming.value?.toString())
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        incoming.value = intent.data
    }
}
