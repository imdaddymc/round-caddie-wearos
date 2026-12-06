package caddie.wear.glance

import android.app.PendingIntent
import android.content.Intent
import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.LongTextComplicationData
import androidx.wear.watchface.complications.data.PlainComplicationText
import androidx.wear.watchface.complications.data.ShortTextComplicationData
import androidx.wear.watchface.complications.datasource.ComplicationRequest
import androidx.wear.watchface.complications.datasource.SuspendingComplicationDataSourceService
import caddie.core.Units
import caddie.wear.CaddieApp
import caddie.wear.MainActivity
import caddie.wear.ui.label

/**
 * Watch-face complication: the distance to the middle of the green, with the hole as
 * its title ("152" over "H7"). The long version adds front and back. Tapping it opens
 * the round. The app pushes new values; the watch face never polls.
 */
class DistanceComplicationService : SuspendingComplicationDataSourceService() {

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData? =
        build(request.complicationType, (application as CaddieApp).controller.glance())

    override fun getPreviewData(type: ComplicationType): ComplicationData? =
        build(type, Glance(hole = 7, par = 4, units = Units.YARDS, front = 142, center = 156, back = 171), preview = true)

    private fun build(type: ComplicationType, g: Glance?, preview: Boolean = false): ComplicationData? {
        val center = g?.center?.toString() ?: "–"
        val title = when {
            g == null -> "Golf"
            g.hole > 0 -> "H${g.hole}"
            else -> "Green"
        }
        val desc = PlainComplicationText.Builder(
            if (g == null) "Round Caddie: no round in play" else "$center ${g.units.label()} to the middle of the green"
        ).build()
        val tap = if (preview) null else PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        return when (type) {
            ComplicationType.SHORT_TEXT ->
                ShortTextComplicationData.Builder(PlainComplicationText.Builder(center).build(), desc)
                    .setTitle(PlainComplicationText.Builder(title).build())
                    .setTapAction(tap)
                    .build()
            ComplicationType.LONG_TEXT -> {
                val text = if (g == null) "No round in play" else "$center ${g.units.label()}  F ${g.front ?: "–"}  B ${g.back ?: "–"}"
                LongTextComplicationData.Builder(PlainComplicationText.Builder(text).build(), desc)
                    .setTitle(PlainComplicationText.Builder(if (g == null) "Round Caddie" else "Hole ${g.hole}").build())
                    .setTapAction(tap)
                    .build()
            }
            else -> null
        }
    }
}
