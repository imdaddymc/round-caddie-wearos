package caddie.wear.glance

import androidx.concurrent.futures.CallbackToFutureAdapter
import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.ColorBuilders.argb
import androidx.wear.protolayout.DimensionBuilders.dp
import androidx.wear.protolayout.DimensionBuilders.expand
import androidx.wear.protolayout.DimensionBuilders.sp
import androidx.wear.protolayout.LayoutElementBuilders
import androidx.wear.protolayout.ModifiersBuilders
import androidx.wear.protolayout.ResourceBuilders
import androidx.wear.protolayout.TimelineBuilders
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import androidx.wear.tiles.TileService
import caddie.wear.CaddieApp
import caddie.wear.MainActivity
import caddie.wear.ui.label
import com.google.common.util.concurrent.ListenableFuture

/**
 * The Round Caddie tile: hole, par and the distance to the middle of the green, with
 * front and back below. One swipe from the watch face, and a tap opens the round.
 * It's a plain layout with no images, so it renders fast on any watch.
 */
class CaddieTileService : TileService() {

    override fun onTileRequest(requestParams: RequestBuilders.TileRequest): ListenableFuture<TileBuilders.Tile> {
        val g = (application as CaddieApp).controller.glance()
        val tile = TileBuilders.Tile.Builder()
            .setResourcesVersion(RESOURCES_VERSION)
            // During a round the app pushes updates; this is just a backstop.
            .setFreshnessIntervalMillis(if (g != null) 60_000 else 0)
            .setTileTimeline(TimelineBuilders.Timeline.fromLayoutElement(layout(g)))
            .build()
        return done(tile)
    }

    override fun onTileResourcesRequest(requestParams: RequestBuilders.ResourcesRequest): ListenableFuture<ResourceBuilders.Resources> =
        done(ResourceBuilders.Resources.Builder().setVersion(RESOURCES_VERSION).build())

    private fun layout(g: Glance?): LayoutElementBuilders.LayoutElement {
        val col = LayoutElementBuilders.Column.Builder()
            .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
        if (g == null) {
            col.addContent(text("Round Caddie", 18f, WHITE, bold = true))
            col.addContent(spacer(4f))
            col.addContent(text("Tap to start a round", 13f, MUTED))
        } else {
            val head = if (g.hole > 0) "HOLE ${g.hole}" + (if (g.par > 0) "  PAR ${g.par}" else "") else "NEAREST GREEN"
            col.addContent(text(head, 12f, MUTED, bold = true))
            col.addContent(spacer(2f))
            col.addContent(text(g.center?.toString() ?: "–", 54f, WHITE, bold = true))
            col.addContent(text(g.units.label(), 12f, MUTED))
            col.addContent(spacer(4f))
            col.addContent(text("F ${g.front ?: "–"}   B ${g.back ?: "–"}", 16f, GREEN, bold = true))
        }
        return LayoutElementBuilders.Box.Builder()
            .setWidth(expand())
            .setHeight(expand())
            .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
            .setVerticalAlignment(LayoutElementBuilders.VERTICAL_ALIGN_CENTER)
            .setModifiers(
                ModifiersBuilders.Modifiers.Builder()
                    .setClickable(
                        ModifiersBuilders.Clickable.Builder()
                            .setId("open")
                            .setOnClick(
                                ActionBuilders.LaunchAction.Builder()
                                    .setAndroidActivity(
                                        ActionBuilders.AndroidActivity.Builder()
                                            .setPackageName(packageName)
                                            .setClassName(MainActivity::class.java.name)
                                            .build()
                                    ).build()
                            ).build()
                    ).build()
            )
            .addContent(col.build())
            .build()
    }

    private fun text(s: String, size: Float, color: Int, bold: Boolean = false) =
        LayoutElementBuilders.Text.Builder()
            .setText(s)
            .setFontStyle(
                LayoutElementBuilders.FontStyle.Builder()
                    .setSize(sp(size))
                    .setColor(argb(color))
                    .setWeight(if (bold) LayoutElementBuilders.FONT_WEIGHT_BOLD else LayoutElementBuilders.FONT_WEIGHT_NORMAL)
                    .build()
            ).build()

    private fun spacer(h: Float) = LayoutElementBuilders.Spacer.Builder().setHeight(dp(h)).build()

    // CallbackToFutureAdapter is the public way to make a ready future (ResolvableFuture is library-internal).
    private fun <T : Any> done(v: T): ListenableFuture<T> = CallbackToFutureAdapter.getFuture { it.set(v); "tile" }

    private companion object {
        const val RESOURCES_VERSION = "1"
        const val WHITE = 0xFFFFFFFF.toInt()
        const val MUTED = 0xFFAAAAAA.toInt()
        const val GREEN = 0xFF7BD389.toInt()
    }
}
