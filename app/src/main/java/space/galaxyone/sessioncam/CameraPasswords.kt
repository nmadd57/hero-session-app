package space.galaxyone.sessioncam

import java.util.Random

/*
 * How a saved camera's Wi-Fi passwords change over time. The aim throughout is never to drop a
 * password that might still be the camera's.
 */

/** The most spare passwords kept per camera. */
internal const val MAX_FALLBACKS = 4

/** A random 12-character password with at least one letter and one digit, avoiding look-alikes. */
internal fun generateWifiPassword(random: Random): String {
    val letters = "abcdefghijkmnpqrstuvwxyz"
    val digits = "23456789"
    val all = letters + digits
    while (true) {
        val password = String(CharArray(12) { all[random.nextInt(all.length)] })
        if (password.any { it in letters } && password.any { it in digits }) return password
    }
}

/** The passwords worth trying for this camera, most likely first. */
internal fun SavedCamera.passwordsToTry(): List<String> =
    (listOf(password) + fallbackPasswords).distinct().filter { it.isNotBlank() }

/** Records [new] as possibly in use, before it's sent to the camera. */
internal fun SavedCamera.withPendingPassword(new: String): SavedCamera =
    copy(fallbackPasswords = (listOf(new) + fallbackPasswords).distinct().take(MAX_FALLBACKS))

/** The camera accepted [new] (and possibly a new network name); the previous password is kept spare. */
internal fun SavedCamera.changedTo(new: String, newSsid: String = ssid): SavedCamera =
    copy(ssid = newSsid, password = new, passwordChanged = true, fallbackPasswords = listOf(password))

/**
 * Updates the saved details after the camera answered on a connection made with these values.
 * Whichever password just worked becomes the main one.
 */
internal fun SavedCamera.connectedWith(ssid: String, used: String, mac: String, bleAddress: String): SavedCamera =
    copy(
        ssid = ssid,
        password = used,
        fallbackPasswords = passwordsToTry().filter { it != used }.take(MAX_FALLBACKS),
        // A password sent earlier but never confirmed turned out to have been accepted.
        passwordChanged = passwordChanged || (password.isNotBlank() && used in fallbackPasswords),
        mac = mac.ifBlank { this.mac },
        bleAddress = bleAddress.ifBlank { this.bleAddress },
    )
