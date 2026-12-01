package space.galaxyone.sessioncam.ui

import space.galaxyone.sessioncam.api.CaptureMode

/** Plain-language explanations shown behind the ⓘ buttons. */
object Help {
    private const val SPOT = "Sets the exposure from a small area in the middle of the frame instead of the " +
        "whole picture. Useful when filming from somewhere dark towards something bright."
    private const val MEGAPIXELS = "The size of each photo. 8MP Wide uses the full wide view. 5MP Med is " +
        "cropped to a narrower view and makes smaller files."

    /** Keyed by the camera's setting id. */
    private val settings = mapOf(
        2 to "The size and shape of the video. 1440 and 960 are taller (4:3). 1080 and 720 are widescreen " +
            "(16:9). SuperView fits a taller view into widescreen for a more immersive look. WVGA is the " +
            "smallest. Some frame rates are only offered at lower resolutions.",
        3 to "Pictures recorded each second. Higher rates look smoother and can be played back in slow " +
            "motion, but need more light. 24 to 30 is the usual choice for normal-speed video.",
        4 to "How much of the scene fits in. Wide shows the most and bends straight lines the most. Medium " +
            "and Narrow crop in, with less distortion.",
        5 to "The time between photos.",
        6 to "How much footage looping keeps. Once it's reached, the oldest video is recorded over. Max uses " +
            "all the free space on the card.",
        8 to "In dim light, Auto lets the camera slow the frame rate to get a brighter picture. It's only " +
            "offered at higher frame rates.",
        9 to SPOT, 20 to SPOT, 33 to SPOT,
        10 to "Keeps more picture detail for editing afterwards and unlocks the manual picture controls. " +
            "Files are larger and fewer resolutions are available.",
        11 to "Corrects the color of the light. Auto adjusts by itself. 3000K suits warm indoor light, 5500K " +
            "daylight, 6500K overcast sky. Native applies little correction, for color grading later.",
        12 to "GoPro Color gives vivid, ready-to-share color. Flat looks muted but leaves more room for " +
            "grading in an editor.",
        13 to "The most the camera may amplify the sensor. A higher limit gives brighter video in low light " +
            "with more grain. A lower limit is cleaner but darker.",
        14 to "Sharpening applied by the camera. Turn it off if you plan to sharpen while editing.",
        15 to "Makes the picture brighter (+) or darker (−) than the camera would choose.",
        17 to MEGAPIXELS, 28 to MEGAPIXELS,
        19 to "How long each photo is exposed. Longer times gather more light for night scenes, but anything " +
            "moving blurs, so hold the camera still. Auto chooses for you.",
        29 to "How many photos one press takes, and over how long.",
        30 to "The time between time lapse photos. Shorter intervals give smoother, longer clips and fill " +
            "the card faster.",
        52 to "Which way up the picture is. Use Down if the camera is mounted upside down. Auto lets the " +
            "camera work it out.",
        53 to "The capture mode the camera starts in.",
        55 to "Whether the camera's status lights blink. Turn off to avoid reflections or drawing attention.",
        56 to "The volume of the camera's beeps.",
        57 to "The TV standard, which decides the frame rates on offer. NTSC is used in North America and " +
            "Japan, PAL in Europe and much of the rest of the world. Matching your region reduces flicker " +
            "under indoor lights.",
        62 to "How much data the live preview uses. Higher looks better but needs a stronger Wi-Fi signal. " +
            "It doesn't change your recordings.",
        64 to "The picture size of the live preview. It doesn't change your recordings.",
    )

    fun setting(id: Int): String? = settings[id]

    private fun mode(mode: CaptureMode) = when (mode) {
        CaptureMode.VIDEO -> "Records one video from the moment you press Record until you press Stop."
        CaptureMode.LOOPING -> "Records continuously but keeps only the most recent footage, recording over " +
            "the oldest."
        CaptureMode.PHOTO -> "Takes a single photo each time you press Shoot."
        CaptureMode.BURST -> "Takes a quick series of photos with one press, for fast action."
        CaptureMode.TIME_LAPSE -> "Takes a photo at a fixed interval until you press Stop, to show slow " +
            "changes sped up."
    }

    val modes = CaptureMode.entries.joinToString("\n\n") { "${it.label}: ${mode(it)}" }

    const val ADD_CAMERA = "Finds the camera over Bluetooth, turns its Wi-Fi on, reads the network details " +
        "and joins.\n\nThe first time, start app pairing on the camera. When Android asks for the PIN, type 00 " +
        "followed by the camera's 4 digits.\n\nOnce a new camera answers, it's saved to the Cameras screen and " +
        "its Wi-Fi password is replaced with a random one."
    const val WIFI = "A backup if Bluetooth doesn't work: join the camera's network by hand. Turn the camera's " +
        "wireless on and choose App first. The network has no internet access, which is normal.\n\nCamera MAC " +
        "is optional and is read from the camera once it answers."
    const val PAIRING = "Needed once, before the camera will stream the live preview to this phone. Start app " +
        "pairing on the camera, then enter the 4-digit PIN it shows. The PIN isn't the Wi-Fi password, and " +
        "it expires after a few minutes."
    const val ACTIONS = "The camera stamps your files with its own clock. It's set to this phone's date and time " +
        "each time you connect, unless it's recording. Set clock does the same now."
    const val POWER = "Sleep is low power. Wake on the Connect tab may bring it back while its Wi-Fi is still up.\n\n" +
        "Shutdown is a hard power-off, the same as holding the shutter button down, not standby. The camera " +
        "needs its button pressed to come back, not Wake."
    const val MOMENTS = "Tags right now as a HiLight, the same as pressing the camera's own button during " +
        "recording. Use the playback version while watching something back on the camera."
    const val DANGER_ZONE = "Factory reset erases the camera's settings and its Wi-Fi name and password, back " +
        "to default. It does not delete photos or videos.\n\n" +
        "Delete all permanently erases every photo and video on the SD card. Neither can be undone."
    const val DEBUG_CONSOLE = "Sends a raw path straight to the camera and shows what it replies, for poking " +
        "at commands this app doesn't otherwise expose. Start with /gp/gpControl/status."
    const val ROTATE_PASSWORD = "Replaces the camera's Wi-Fi password with a new random one. Needs the " +
        "camera to be paired with this phone over Bluetooth, which is used to confirm the change."
    const val JOIN_NETWORK = "Asks the camera to join another Wi-Fi network, such as your home network. " +
        "Scanning works, but joining does not: it's a firmware bug (confirmed on HX1.01.02.00), not something " +
        "this app can fix. The camera zeroes part of the encryption key it uses to store a secured network's " +
        "password, so it can never read a correct password back. Kept here in case GoPro ever fixes it.\n\n" +
        "The password you enter is sent to the camera over its own Wi-Fi. The app doesn't save it."
    const val CHANGE_WIFI = "Gives the camera's network a new name and password. Afterwards, turn the camera's " +
        "wireless off and on and connect with the new details. A wireless reset on the camera brings the " +
        "password back to goprohero."
}
