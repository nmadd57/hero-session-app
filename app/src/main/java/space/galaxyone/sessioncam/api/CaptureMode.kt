package space.galaxyone.sessioncam.api

/** The ways the HERO4 Session can capture: a camera mode plus a sub mode. */
enum class CaptureMode(
    val label: String,
    val mode: Int,
    val subMode: Int,
    /** The setting that holds this mode's current sub mode. */
    val subModeSetting: Int,
    /** Where the camera lists this mode's settings. */
    val section: String,
) {
    VIDEO("Video", 0, 0, 68, "video"),
    LOOPING("Looping", 0, 3, 68, "video"),
    PHOTO("Photo", 1, 0, 69, "photo"),
    BURST("Burst", 2, 0, 70, "multi_shot"),
    TIME_LAPSE("Time lapse", 2, 1, 70, "multi_shot");

    companion object {
        fun from(status: GoProApi.Status): CaptureMode? = entries.firstOrNull {
            it.mode == status.mode && status.settings[it.subModeSetting] == it.subMode
        }
    }
}
