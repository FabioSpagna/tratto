package it.tratto.notes

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import dagger.hilt.android.AndroidEntryPoint
import it.tratto.notes.core.designsystem.theme.TrattoTheme
import it.tratto.notes.feature.settings.OnboardingGate
import it.tratto.notes.navigation.TrattoNavDisplay

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            TrattoTheme {
                OnboardingGate { TrattoNavDisplay() }
            }
        }
    }
}
