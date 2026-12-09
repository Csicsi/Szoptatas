package hu.csicsi.szoptatas

import android.content.Context
import android.content.Intent
import android.speech.RecognizerIntent

/**
 * Hungarian voice commands (test feature, can be switched off in the menu).
 * Uses the system speech dialog (RecognizerIntent): no microphone permission,
 * works on any phone with Google speech services.
 */
object Voice {
    private const val KEY_ON = "voice_enabled"

    /** Intent action of the launcher shortcut that opens straight into listening. */
    const val ACTION = "hu.csicsi.szoptatas.VOICE"

    fun enabled(ctx: Context) = ctx.getSharedPreferences("feeding", Context.MODE_PRIVATE).getBoolean(KEY_ON, true)

    fun setEnabled(ctx: Context, on: Boolean) {
        ctx.getSharedPreferences("feeding", Context.MODE_PRIVATE).edit().putBoolean(KEY_ON, on).apply()
    }

    fun listenIntent(prompt: String) = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hu-HU")
        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
        putExtra(RecognizerIntent.EXTRA_PROMPT, prompt)
    }

    sealed class Command {
        data class Start(val side: Side) : Command()
        object Switch : Command()
        object Stop : Command()
        data class Log(val title: String) : Command()
        /** Bottle without an amount: open the ml dialog. */
        data class AskMl(val kind: String) : Command()
    }

    private val NUMBER = Regex("""\d{1,4}""")

    /** First of the recognizer's guesses that is a known command, else null. */
    fun parse(guesses: List<String>): Command? = guesses.firstNotNullOfOrNull { parse(it) }

    fun parse(text: String): Command? {
        val words = text.lowercase().split(Regex("""[^\p{L}\d]+""")).filter { it.isNotEmpty() }
        fun has(vararg prefixes: String) = words.any { w -> prefixes.any { w.startsWith(it) } }

        // bottle: "tápszer 60", "anyatej 40 milli"
        val bottle = when {
            has("táp") -> "Tápszer"
            has("anyatej", "tej") -> "Anyatej"
            else -> null
        }
        if (bottle != null) {
            val ml = NUMBER.find(text)?.value ?: return Command.AskMl(bottle)
            return Command.Log("$bottle $ml ml")
        }

        // nappy: "pisis", "kakis pelus", "kakis pisis"
        val pee = has("pisi", "pisis", "pis")
        val poo = has("kaki", "kakis", "kaká")
        if (pee && poo) return Command.Log("Kakis pisis pelus")
        if (pee) return Command.Log("Pisis pelus")
        if (poo) return Command.Log("Kakis pelus")

        if (has("stop", "állj", "vége", "leáll", "befejez", "kész", "megáll", "abbahagy")) return Command.Stop
        if (has("csere", "cseré", "másik", "vált")) return Command.Switch

        val left = words.any { it == "bal" || it.startsWith("balra") || it.startsWith("baloldal") || it == "balos" }
        val right = words.any { it == "jobb" || it.startsWith("jobbra") || it.startsWith("jobboldal") || it == "jobbos" }
        if (left != right) return Command.Start(if (left) Side.LEFT else Side.RIGHT)
        return null
    }
}
