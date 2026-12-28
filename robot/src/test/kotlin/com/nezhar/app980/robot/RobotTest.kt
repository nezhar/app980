package com.nezhar.app980.robot

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.EOFException

class RobotTest {
    private fun json(text: String) = Json.parseToJsonElement(text) as JsonObject

    @Test
    fun `publish survives a round trip with a multi byte length`() {
        val payload = ByteArray(300) { it.toByte() }
        val packet = Mqtt.read(ByteArrayInputStream(Mqtt.publish("cmd", payload)))
        val message = Mqtt.parsePublish(packet)
        assertEquals("cmd", message.topic)
        assertNull(message.packetId)
        assertArrayEquals(payload, message.payload)
    }

    @Test
    fun `qos 1 publish exposes its packet id`() {
        val packet = Mqtt.Packet(Mqtt.PUBLISH, 0x02, byteArrayOf(0, 1, 'a'.code.toByte(), 1, 2, 9))
        val message = Mqtt.parsePublish(packet)
        assertEquals(258, message.packetId)
        assertArrayEquals(byteArrayOf(9), message.payload)
    }

    @Test(expected = EOFException::class)
    fun `truncated packet fails`() {
        Mqtt.read(ByteArrayInputStream(byteArrayOf(0x30, 5, 1)))
    }

    @Test
    fun `state merges partial reports`() {
        val state = RobotState()
            .merge(json("""{"name":"Rosie","batPct":50}"""))
            .merge(json("""{"batPct":51,"cleanMissionStatus":{"cycle":"clean","phase":"stop"}}"""))
        assertEquals("Rosie", state.name)
        assertEquals(51, state.battery)
        assertEquals(Activity.PAUSED, state.activity)
        assertFalse(state.binFull)
    }

    @Test
    fun `room payload keeps only cleaning arguments and uses the current map`() {
        val payload = RoomPayload.from(
            json("""{"command":"start","time":1,"pmap_id":"M","user_pmapv_id":"OLD","regions":[{"region_id":"5","type":"rid"}]}"""),
        )!!
        val state = RobotState(json("""{"pmaps":[{"M":"NEW"},{"X":"Y"}]}"""))
        assertEquals(
            json("""{"pmap_id":"M","user_pmapv_id":"NEW","regions":[{"region_id":"5","type":"rid"}]}"""),
            payload.withCurrentMap(state).json,
        )
        assertEquals("OLD", payload.withCurrentMap(RobotState()).json.string("user_pmapv_id"))
    }

    @Test
    fun `whole home clean is not a room payload`() {
        assertNull(RoomPayload.from(json("""{"command":"start"}""")))
        assertNull(RoomPayload.from(json("""{"pmap_id":"M","regions":[]}""")))
    }

    @Test
    fun `rooms on the same map combine into one ordered run`() {
        fun room(map: String, id: String) =
            RoomPayload.from(json("""{"pmap_id":"$map","regions":[{"region_id":"$id","type":"rid"}]}"""))!!
        assertEquals(
            json("""{"pmap_id":"M","ordered":1,"regions":[{"region_id":"2","type":"rid"},{"region_id":"1","type":"rid"}]}"""),
            RoomPayload.combine(listOf(room("M", "2"), room("M", "1"), room("M", "2")))!!.json,
        )
        assertNull(RoomPayload.combine(listOf(room("M", "1"), room("N", "1"))))
        assertNull(RoomPayload.combine(emptyList()))
    }

    @Test
    fun `settings need both a value and the capability`() {
        val values = """"noAutoPasses":true,"twoPass":true,"openOnly":false,"carpetBoost":true,"vacHigh":false,"binPause":true"""
        val none = RobotState(json("{$values}"))
        assertNull(none.passes)
        val some = RobotState(json("""{$values,"cap":{"multiPass":2,"edge":0,"binFullDetect":1}}"""))
        assertEquals(Passes.TWO, some.passes)
        assertEquals(FullBin.PAUSE, some.fullBin)
        assertNull(some.edgeClean)
        assertNull(some.carpetBoost)
    }

    @Test
    fun `every setting reads back as the value that was sent`() {
        val cap = json("""{"cap":{"multiPass":1,"edge":1,"binFullDetect":1,"carpetBoost":1}}""")
        fun after(setting: Setting) = RobotState(cap).merge(setting.wire)
        Passes.entries.forEach { assertEquals(it, after(it).passes) }
        CarpetBoost.entries.forEach { assertEquals(it, after(it).carpetBoost) }
        EdgeClean.entries.forEach { assertEquals(it, after(it).edgeClean) }
        FullBin.entries.forEach { assertEquals(it, after(it).fullBin) }
    }

    @Test
    fun `discovery ignores other devices`() {
        assertEquals(
            FoundRobot("192.168.1.5", "ABC123", "Rosie"),
            Pairing.parseAnswer("""{"hostname":"iRobot-ABC123","robotname":"Rosie","ip":"192.168.1.5"}"""),
        )
        assertNull(Pairing.parseAnswer("""{"hostname":"printer-1","ip":"192.168.1.9"}"""))
        assertNull(Pairing.parseAnswer("irobotmcs"))
    }
}
