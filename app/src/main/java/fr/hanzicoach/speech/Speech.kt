package fr.hanzicoach.speech

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.widget.Toast
import java.util.Locale

/**
 * La voix du téléphone (synthèse vocale d'Android), pour entendre un caractère, un mot ou une
 * phrase en chinois.
 *
 * Le moteur ne démarre qu'à l'apparition du premier haut-parleur (voir [prepare]) : l'option
 * « Son » coupée, aucun haut-parleur ne paraît et il ne démarre jamais. Trois messages, brefs :
 * pas de moteur de synthèse sur le téléphone, pas de voix chinoise, ou une lecture qui échoue.
 * La langue est vérifiée à chaque lecture : une voix chinoise installée en cours de route sert
 * sans relancer l'application.
 *
 * Tout se passe sur le fil principal : les appuis, et la réponse du moteur, renvoyée sur lui.
 */
class Speech(context: Context) {
    private enum class State { IDLE, STARTING, READY, NO_ENGINE }

    private val appContext = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private var engine: TextToSpeech? = null
    private var state = State.IDLE

    /** Texte demandé pendant que le moteur démarrait : il est lu dès que le moteur est prêt. */
    private var pending: String? = null

    /** Démarre le moteur s'il ne l'est pas : le premier appui n'a pas à l'attendre. */
    fun prepare() {
        if (state != State.IDLE) return
        state = State.STARTING
        // La réponse repasse par le fil principal : sans moteur, le constructeur peut l'appeler
        // avant d'avoir rendu la main, quand `engine` n'est pas encore affecté.
        engine = TextToSpeech(appContext) { status -> main.post { onInit(status) } }
    }

    /** Lit [text] en chinois, en coupant ce qui se lisait encore. */
    fun speak(text: String) {
        if (text.isBlank()) return
        when (state) {
            State.IDLE -> {
                pending = text
                prepare()
            }
            State.STARTING -> pending = text
            State.READY -> say(text)
            State.NO_ENGINE -> {
                toast("Pas de voix ici")
                // Un moteur installé depuis servira au prochain appui.
                release()
            }
        }
    }

    private fun onInit(status: Int) {
        state = if (status == TextToSpeech.SUCCESS && engine != null) State.READY else State.NO_ENGINE
        val text = pending ?: return
        pending = null
        speak(text)
    }

    private fun say(text: String) {
        val tts = engine ?: return
        val language = tts.setLanguage(Locale.SIMPLIFIED_CHINESE)
        if (language == TextToSpeech.LANG_MISSING_DATA || language == TextToSpeech.LANG_NOT_SUPPORTED) {
            toast("Pas de voix chinoise ici")
            return
        }
        tts.setSpeechRate(0.8f)
        if (tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, UTTERANCE) == TextToSpeech.ERROR) {
            toast("Lecture impossible")
        }
    }

    private fun release() {
        engine?.shutdown()
        engine = null
        state = State.IDLE
    }

    private fun toast(message: String) {
        Toast.makeText(appContext, message, Toast.LENGTH_SHORT).show()
    }

    private companion object {
        const val UTTERANCE = "hanzi"
    }
}
