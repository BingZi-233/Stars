package online.bingzi.stars.shiro

import com.mikuac.shiro.properties.WebSocketClientProperties
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ShiroClientEnableSilencerTest {

    private val silencer = ShiroClientEnableSilencer()

    @Test
    fun `turns off shiro client after the user requested it`() {
        val properties = WebSocketClientProperties()
        properties.enable = true
        properties.url = "ws://s1.mcstory.cc:49187"

        val result = silencer.postProcessAfterInitialization(properties, "webSocketClientProperties")

        assertTrue(result is WebSocketClientProperties)
        assertTrue(silencer.requested)
        assertEquals(false, properties.enable)
        assertEquals("ws://s1.mcstory.cc:49187", properties.url)
    }

    @Test
    fun `leaves a disabled client disabled`() {
        val properties = WebSocketClientProperties()
        properties.enable = false

        silencer.postProcessAfterInitialization(properties, "webSocketClientProperties")

        assertFalse(silencer.requested)
        assertEquals(false, properties.enable)
    }
}
