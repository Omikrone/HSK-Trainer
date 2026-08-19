package fr.hanzicoach

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import fr.hanzicoach.ui.HanziCoachRoot

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        // Depuis Android 15, une application qui vise le SDK 35 ou plus dessine sous les barres
        // système, qu'elle l'ait demandé ou non. Autant le déclarer : l'appel rend les barres
        // transparentes et, surtout, garantit que les encarts sont bien transmis à Compose, qui
        // les applique ensuite au contenu (voir HanziCoachRoot).
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent { HanziCoachRoot() }
    }
}
