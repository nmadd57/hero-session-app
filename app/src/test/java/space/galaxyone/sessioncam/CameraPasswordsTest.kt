package space.galaxyone.sessioncam

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import space.galaxyone.sessioncam.api.GoProApi
import java.util.Random

class CameraPasswordsTest {
    private val camera = SavedCamera(id = "1", name = "Cam", ssid = "GPTEST0001", password = "original1")

    @Test
    fun generatedPasswordsAreAcceptableAndMixed() {
        val random = Random(1)
        repeat(2_000) {
            val password = generateWifiPassword(random)
            assertEquals(12, password.length)
            assertTrue(password, GoProApi.isValidWifiPassword(password))
            assertTrue(password, password.any { it.isLetter() } && password.any { it.isDigit() })
            assertTrue(password, password.none { it in "l1o0" })
        }
    }

    @Test
    fun pendingPasswordIsKeptBeforeItIsSent() {
        val pending = camera.withPendingPassword("newpass22")
        assertEquals("original1", pending.password)
        assertEquals(listOf("original1", "newpass22"), pending.passwordsToTry())
        assertFalse(pending.passwordChanged)
    }

    @Test
    fun confirmedChangeKeepsThePreviousPasswordSpare() {
        val changed = camera.withPendingPassword("newpass22").changedTo("newpass22")
        assertEquals("newpass22", changed.password)
        assertEquals(listOf("original1"), changed.fallbackPasswords)
        assertTrue(changed.passwordChanged)
    }

    @Test
    fun changeCanAlsoRenameTheNetwork() {
        assertEquals("NewName123", camera.changedTo("newpass22", "NewName123").ssid)
    }

    @Test
    fun connectingWithAnUnconfirmedPasswordShowsItWasAccepted() {
        val after = camera.withPendingPassword("newpass22").connectedWith("GPTEST0001", "newpass22", "", "")
        assertEquals("newpass22", after.password)
        assertEquals(listOf("original1"), after.fallbackPasswords)
        assertTrue(after.passwordChanged)
    }

    @Test
    fun connectingWithTheOldPasswordKeepsTheNewOne() {
        val changed = camera.withPendingPassword("newpass22").changedTo("newpass22")
        val after = changed.connectedWith("GPTEST0001", "original1", "", "")
        assertEquals("original1", after.password)
        assertTrue("newpass22" in after.passwordsToTry())
    }

    @Test
    fun sparePasswordsAreCappedAndNeverIncludeTheMainOne() {
        var current = camera
        for (i in 1..10) current = current.withPendingPassword("pending$i$i")
        assertEquals(MAX_FALLBACKS, current.fallbackPasswords.size)
        assertEquals("pending1010", current.fallbackPasswords.first())
        assertEquals("original1", current.passwordsToTry().first())
        val after = current.connectedWith("GPTEST0001", "original1", "", "")
        assertFalse("original1" in after.fallbackPasswords)
    }

    @Test
    fun blankValuesDoNotEraseKnownAddresses() {
        val known = camera.copy(mac = "AABBCCDDEEFF", bleAddress = "11:22:33:44:55:66")
        val after = known.connectedWith("GPTEST0001", "original1", "", "")
        assertEquals("AABBCCDDEEFF", after.mac)
        assertEquals("11:22:33:44:55:66", after.bleAddress)
    }
}
