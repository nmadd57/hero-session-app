package space.galaxyone.sessioncam.car

import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.CarIcon
import androidx.car.app.model.Header
import androidx.car.app.model.Pane
import androidx.car.app.model.PaneTemplate
import androidx.car.app.model.ParkedOnlyOnClickListener
import androidx.car.app.model.Row
import androidx.car.app.model.Template
import androidx.core.graphics.drawable.IconCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

/**
 * Not a live stream — the Car App Library gives IOT-category apps no video surface at all,
 * even parked. This is the closest real equivalent: a manually-refreshed single frame,
 * decoded headlessly (see FrameGrabber), for checking framing before you drive off.
 */
class FramingCarScreen(carContext: CarContext, private val connection: CarConnection) : Screen(carContext) {

    init {
        lifecycleScope.launch { connection.lastFrame.collect { invalidate() } }
        lifecycleScope.launch { connection.capturingFrame.collect { invalidate() } }
        if (connection.lastFrame.value == null) connection.captureFrame()
    }

    override fun onGetTemplate(): Template {
        val frame = connection.lastFrame.value
        val capturing = connection.capturingFrame.value

        val pane = Pane.Builder()
        if (frame != null) {
            pane.setImage(CarIcon.Builder(IconCompat.createWithBitmap(frame)).build())
            pane.addRow(Row.Builder().setTitle("Framing still").addText("For composing the shot, not live").build())
        } else {
            pane.addRow(Row.Builder().setTitle(if (capturing) "Grabbing a frame…" else "No frame yet").build())
        }
        pane.addAction(
            Action.Builder()
                .setTitle("Refresh")
                .setOnClickListener(ParkedOnlyOnClickListener.create { connection.captureFrame() })
                .build()
        )
        pane.setLoading(capturing && frame == null)

        return PaneTemplate.Builder(pane.build())
            .setHeader(Header.Builder().setTitle("Framing").setStartHeaderAction(Action.BACK).build())
            .build()
    }
}
