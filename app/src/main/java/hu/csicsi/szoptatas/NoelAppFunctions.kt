package hu.csicsi.szoptatas

import androidx.annotation.RequiresApi
import androidx.appfunctions.AppFunctionDeclaration
import androidx.appfunctions.AppFunctionInvalidArgumentException
import androidx.appfunctions.AppFunctionService
import androidx.appfunctions.AppFunctionServiceEntryPoint
import androidx.appfunctions.AppFunctionStringValueConstraint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Gemini test (AppFunctions, Android 16+): lets an assistant log feeds, nappies and
 * bottles. Writes the same calendar entries as the buttons. To remove: revert this
 * commit (the service and app_metadata.xml) — the rest of the app doesn't use it.
 */
@RequiresApi(36)
@AppFunctionServiceEntryPoint(
    serviceName = "NoelAppFunctionService",
    appFunctionXmlFileName = "noel_app_function_service",
)
abstract class BaseNoelAppFunctionService : AppFunctionService() {

    /**
     * Starts timing a breastfeeding session on one breast. Hungarian: "szopi", "bal" = left, "jobb" = right.
     * Starting the other side ends the running session first.
     *
     * @param side "LEFT", "RIGHT", or "SWITCH" to change to the breast not used last.
     * @return A short Hungarian confirmation to read back to the user.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun startBreastfeeding(
        @AppFunctionStringValueConstraint(enumValues = ["LEFT", "RIGHT", "SWITCH"])
        side: String,
    ): String = io {
        val s = when (side) {
            "LEFT" -> Side.LEFT
            "RIGHT" -> Side.RIGHT
            "SWITCH" -> Feeding.running(this)?.side?.other() ?: Feeding.lastFeed(this)?.side?.other() ?: Side.LEFT
            else -> throw AppFunctionInvalidArgumentException("side must be LEFT, RIGHT or SWITCH")
        }
        Feeding.start(this, s)
        changed("Szopi ${s.label.lowercase()} elindítva ${hhmm(System.currentTimeMillis())}")
    }

    /**
     * Stops the running breastfeeding session and saves it with its start and end time.
     *
     * @return A short Hungarian confirmation, or a note that nothing was running.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun stopBreastfeeding(): String = io {
        val running = Feeding.running(this) ?: return@io "Nincs futó szopi."
        Feeding.stop(this)
        val minutes = (System.currentTimeMillis() - running.start) / 60_000
        changed("Szopi ${running.side.label.lowercase()} leállítva, $minutes perc")
    }

    /**
     * Logs a nappy (diaper) change for the baby. Hungarian: "pelus"; "pisis" = wet, "kakis" = dirty.
     *
     * @param kind "WET", "DIRTY", or "BOTH" (wet and dirty).
     * @return A short Hungarian confirmation, or that the same entry was already logged in the last 2 minutes.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun logNappy(
        @AppFunctionStringValueConstraint(enumValues = ["WET", "DIRTY", "BOTH"])
        kind: String,
    ): String = io {
        val title = when (kind) {
            "WET" -> "Pisis pelus"
            "DIRTY" -> "Kakis pelus"
            "BOTH" -> "Kakis pisis pelus"
            else -> throw AppFunctionInvalidArgumentException("kind must be WET, DIRTY or BOTH")
        }
        changed(QuickLog.message(title, QuickLog.log(this, title)))
    }

    /**
     * Logs a bottle feed. Hungarian: "tápszer" = formula, "anyatej" = expressed breast milk.
     *
     * @param kind "FORMULA" or "BREAST_MILK".
     * @param ml Amount the baby drank, in millilitres (1 to 300). Ask the user if not given.
     * @return A short Hungarian confirmation.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun logBottle(
        @AppFunctionStringValueConstraint(enumValues = ["FORMULA", "BREAST_MILK"])
        kind: String,
        ml: Int,
    ): String = io {
        if (ml !in 1..300) throw AppFunctionInvalidArgumentException("ml must be between 1 and 300")
        val name = when (kind) {
            "FORMULA" -> "Tápszer"
            "BREAST_MILK" -> "Anyatej"
            else -> throw AppFunctionInvalidArgumentException("kind must be FORMULA or BREAST_MILK")
        }
        val title = "$name $ml ml"
        changed(QuickLog.message(title, QuickLog.log(this, title)))
    }

    /**
     * Tells the baby's current state: whether a breastfeed is running, when and on which side
     * the baby last fed, and today's totals (feeds, nappies, bottles).
     *
     * @return A short Hungarian summary.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun getStatus(): String = io {
        val ctx = this@BaseNoelAppFunctionService
        val parts = mutableListOf<String>()
        val running = Feeding.running(ctx)
        if (running != null) {
            parts += "Most szopik: ${running.side.label.lowercase()}, ${hhmm(running.start)} óta"
        } else {
            Feeding.lastFeed(ctx)?.let { parts += "Utolsó szopi vége ${hhmm(it.end)}" + (it.side?.let { s -> " (${s.label.lowercase()})" } ?: "") }
        }
        Feeding.lastBottle(ctx)?.let { parts += "Utolsó üveg: ${it.label}, ${hhmm(it.time)}" }
        val sum = Summary.load(ctx)
        parts += "Ma: ${sum.feeds} szopi (${sum.feedMinutes} perc), ${sum.wet} pisis és ${sum.dirty} kakis pelus" +
            (if (sum.formulaMl > 0) ", ${sum.formulaMl} ml tápszer" else "") +
            (if (sum.breastMilkMl > 0) ", ${sum.breastMilkMl} ml anyatej" else "")
        parts.joinToString(". ") + "."
    }

    /** Same follow-ups as a watch tap: alarms, widget and watch tile. */
    private fun changed(message: String): String {
        FeedAlert.schedule(this)
        Reminder.schedule(this)
        Meds.schedule(this)
        FeedWidget.refreshAll(this)
        WearSync.publish(this, message)
        return message
    }

    private suspend fun <T> io(block: suspend () -> T): T = withContext(Dispatchers.IO) { block() }

    private fun hhmm(t: Long) = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(t))
}
