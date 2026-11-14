package it.tratto.notes

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.AndroidEntryPoint
import it.tratto.notes.core.data.AppSettings
import it.tratto.notes.core.data.PaperTheme
import it.tratto.notes.core.designsystem.theme.TrattoTheme
import it.tratto.notes.navigation.TrattoNavDisplay
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject lateinit var settings: AppSettings

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            val paper by settings.paperTheme.collectAsStateWithLifecycle()
            val dark = when (paper) {
                PaperTheme.SYSTEM -> isSystemInDarkTheme()
                PaperTheme.LIGHT -> false
                PaperTheme.DARK -> true
            }
            TrattoTheme(darkTheme = dark) {
                TrattoNavDisplay()
            }
        }
    }
}
