package space.galaxyone.sessioncam.car

import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.Header
import androidx.car.app.model.ItemList
import androidx.car.app.model.ListTemplate
import androidx.car.app.model.ParkedOnlyOnClickListener
import androidx.car.app.model.Row
import androidx.car.app.model.Template
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

class MainCarScreen(carContext: CarContext, private val connection: CarConnection) : Screen(carContext) {

    init {
        lifecycleScope.launch { connection.connected.collect { invalidate() } }
        lifecycleScope.launch { connection.status.collect { invalidate() } }
        lifecycleScope.launch { connection.log.collect { invalidate() } }
        lifecycleScope.launch { connection.locating.collect { invalidate() } }
    }

    override fun onGetTemplate(): Template {
        val connected = connection.connected.value
        val status = connection.status.value
        val recording = status?.recording == true
        val list = ItemList.Builder()

        if (!connected) {
            list.addItem(Row.Builder().setTitle(connection.log.value).build())
            list.addItem(
                Row.Builder().setTitle("Retry").setOnClickListener { connection.connect() }.build()
            )
        } else {
            list.addItem(
                Row.Builder().setTitle("Recording").addText(if (recording) "Yes" else "No").build()
            )
            list.addItem(
                Row.Builder().setTitle("Mode").addText(connection.currentMode?.label ?: "Unknown").build()
            )
            status?.batteryLevel?.let {
                list.addItem(Row.Builder().setTitle("Battery").addText("$it of 3 bars").build())
            }
            list.addItem(
                Row.Builder()
                    .setTitle(if (recording) "Stop recording" else "Record")
                    .setOnClickListener { connection.toggleRecord() }
                    .build()
            )
            list.addItem(
                Row.Builder()
                    .setTitle(if (connection.locating.value) "Stop locating" else "Locate: start beeping")
                    .setOnClickListener { connection.setLocate(!connection.locating.value) }
                    .build()
            )
            list.addItem(
                Row.Builder().setTitle("Tag this moment").setOnClickListener { connection.tagMoment() }.build()
            )
            list.addItem(
                Row.Builder()
                    .setTitle("Change mode and settings")
                    .setBrowsable(true)
                    .setOnClickListener { screenManager.push(ModeCarScreen(carContext, connection)) }
                    .build()
            )
            list.addItem(
                Row.Builder()
                    .setTitle("Framing still")
                    .addText("Only while parked")
                    .setBrowsable(true)
                    .setOnClickListener(
                        ParkedOnlyOnClickListener.create {
                            screenManager.push(FramingCarScreen(carContext, connection))
                        }
                    )
                    .build()
            )
        }

        return ListTemplate.Builder()
            .setHeader(Header.Builder().setTitle("SessionCam").setStartHeaderAction(Action.APP_ICON).build())
            .setSingleList(list.build())
            .build()
    }
}
