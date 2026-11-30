package space.galaxyone.sessioncam.car

import android.content.Intent
import androidx.car.app.Screen
import androidx.car.app.Session

class SessionCamCarSession : Session() {
    val connection by lazy { CarConnection(carContext, this) }

    override fun onCreateScreen(intent: Intent): Screen = MainCarScreen(carContext, connection)
}
