package space.galaxyone.sessioncam.api

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CameraSchemaTest {
    // A cut-down /gp/gpControl description in the camera's format.
    private val schema = CameraSchema.parse(
        JSONObject(
            """{"modes":[
              {"path_segment":"video","settings":[
                {"id":68,"display_name":"Video Sub Mode","options":[{"value":0,"display_name":"Video"}]},
                {"id":2,"display_name":"Resolution","options":[{"value":7,"display_name":"1440"},{"value":9,"display_name":"1080"}]},
                {"id":3,"display_name":"Frames Per Second","options":[{"value":5,"display_name":"60"},{"value":8,"display_name":"30"}]}]},
              {"path_segment":"setup","settings":[
                {"id":56,"display_name":"Beeps","options":[{"value":2,"display_name":"OFF"}]}]}],
              "filters":[{"activated_by":[{"setting_id":2,"setting_value":7},{"setting_id":68,"setting_value":0}],
                          "blacklist":{"setting_id":3,"values":[5]}}]}"""
        )
    )
    private val fps get() = schema.captureSettings("video").first { it.id == 3 }

    private fun status(json: String) = GoProApi.Status(false, null, null, JSONObject(json))

    @Test
    fun subModeSettingsAreLeftToTheModePicker() {
        assertEquals(listOf(2, 3), schema.captureSettings("video").map { it.id })
    }

    @Test
    fun picksNamedSettingsFromASection() {
        assertEquals(listOf("Beeps"), schema.settings("setup", listOf(99, 56)).map { it.name })
    }

    @Test
    fun aRuleBlocksOptionsOnlyWhenAllItsConditionsHold() {
        assertEquals(listOf(8), schema.allowed(fps, mapOf(2 to 7, 68 to 0)).map { it.value })
        assertEquals(listOf(5, 8), schema.allowed(fps, mapOf(2 to 9, 68 to 0)).map { it.value })
        assertEquals(listOf(5, 8), schema.allowed(fps, mapOf(2 to 7)).map { it.value })
    }

    @Test
    fun captureModeComesFromModeAndSubMode() {
        assertEquals(CaptureMode.LOOPING, CaptureMode.from(status("""{"status":{"43":0},"settings":{"68":3}}""")))
        assertEquals(CaptureMode.TIME_LAPSE, CaptureMode.from(status("""{"status":{"43":2},"settings":{"70":1}}""")))
        assertNull(CaptureMode.from(status("""{"status":{"43":5},"settings":{}}""")))
    }
}
