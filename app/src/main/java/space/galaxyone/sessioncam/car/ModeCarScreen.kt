package space.galaxyone.sessioncam.car

import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.Header
import androidx.car.app.model.ItemList
import androidx.car.app.model.ListTemplate
import androidx.car.app.model.Row
import androidx.car.app.model.Template
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import space.galaxyone.sessioncam.api.CaptureMode

/** Mode picker, plus the current mode's own settings — tapping a setting cycles to the next value. */
class ModeCarScreen(carContext: CarContext, private val connection: CarConnection) : Screen(carContext) {

    init {
        lifecycleScope.launch { connection.status.collect { invalidate() } }
        lifecycleScope.launch { connection.schema.collect { invalidate() } }
    }

    override fun onGetTemplate(): Template {
        val status = connection.status.value
        val schema = connection.schema.value
        val current = connection.currentMode
        val list = ItemList.Builder()

        CaptureMode.entries.forEach { mode ->
            list.addItem(
                Row.Builder()
                    .setTitle(mode.label)
                    .addText(if (mode == current) "Current mode" else "Switch to this mode")
                    .setOnClickListener { connection.setCaptureMode(mode) }
                    .build()
            )
        }

        if (schema != null && status != null && current != null) {
            schema.captureSettings(current.section).forEach { setting ->
                val options = schema.allowed(setting, status.settings)
                val currentOption = options.firstOrNull { it.value == status.settings[setting.id] }
                if (options.size > 1) {
                    list.addItem(
                        Row.Builder()
                            .setTitle(setting.name)
                            .addText(currentOption?.label ?: "Tap to change")
                            .setOnClickListener {
                                val index = options.indexOf(currentOption)
                                val next = options[(index + 1).mod(options.size)]
                                connection.applySetting(setting, next)
                            }
                            .build()
                    )
                }
            }
        }

        return ListTemplate.Builder()
            .setHeader(
                Header.Builder().setTitle("Mode and settings")
                    .setStartHeaderAction(Action.BACK)
                    .build()
            )
            .setSingleList(list.build())
            .build()
    }
}
