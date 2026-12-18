package com.water.widget.plugin.weilai

import com.sun.net.httpserver.HttpServer
import com.water.widget.plugin.weilai.api.WeilaiApi
import com.water.widget.plugin.weilai.api.WeilaiApiClient
import com.water.widget.plugin.weilai.api.WeilaiError
import com.water.widget.plugin.weilai.api.WeilaiResult
import com.water.widget.plugin.weilai.model.DeviceType
import com.water.widget.plugin.weilai.model.CampusDeviceFloors
import com.water.widget.plugin.weilai.repository.DeviceRepository
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.OutputStream
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicReference

class NearbyDevicesTest {
    @Test fun roomMetadataAndRawCodesSurviveDetailedAddressesAndMixedFloors() {
        val list = withBody("""{"code":"SUCCESS","data":{"roomDevices":[
            {"deviceList":[{"deviceCode":"000091","addressDetailed":"西侧机房","id":123},
                {"deviceCode":"null","machineCode":"WL-020","floorName":"十楼"},
                {"deviceCode":"X09","floorName":"2F","addressDetailed":"另一间"}],
                "floorName":"二层","buildingName":"东区3号楼","roomName":"房间A"},
            {"buildingName":"东区5号楼","deviceList":[{"deviceCode":"B02","floorName":"2楼"}]}
        ]}}""").valueOrNull()!!
        val pages = CampusDeviceFloors(list, 30)
        val rows = pages.pages.single()
        assertEquals(listOf("000091","X09","WL-020","B02"),rows.map { it.second.deviceCode })
        assertEquals("西侧机房",rows.first().second.location)
        assertEquals(listOf("2层","2层","10层","2层"),rows.map { it.first.label })
        assertEquals(3,rows.map { it.first }.distinct().size)
    }

    @Test fun addressFallbackDoesNotGuessFromRoomOrDeviceNumber() {
        val list = withBody("""{"code":"SUCCESS","data":{"noRoomDevices":[
            {"deviceCode":"0301","addressDetailed":"北区3号楼 · 302室"},
            {"deviceCode":"B03","addressDetailed":"北区3号楼 · 地下一层 · 洗衣房"},
            {"deviceCode":"9","addressDetailed":"北区3号楼 · 12楼 · 西侧"}
        ]}}""").valueOrNull()!!
        val rows = CampusDeviceFloors(list,30).pages.single()
        assertEquals(listOf("地下1层","12层","楼层未标注"),rows.map { it.first.label })
        assertEquals(setOf("北区3号楼"), rows.map { it.first.building }.toSet())
    }

    @Test fun groupingHappensBeforePagingWithoutDroppingLongFloors() {
        val template=withBody("""{"code":"SUCCESS","data":{"noRoomDevices":[{"deviceCode":"x"}]}}""").valueOrNull()!!.single()
        val list = List(59) { template.copy(deviceCode="WL$it", floorName=if(it%2==0)"1楼" else "二层") }
        val pages = CampusDeviceFloors(list,30).pages
        assertEquals(listOf(30,29),pages.map { it.size })
        assertTrue(pages.all { page -> page.map { it.first }.distinct().size == 1 })
        val large = CampusDeviceFloors(list.map { it.copy(floorName="5F") },30)
        assertEquals(list.map { it.deviceCode },large.pages.flatten().map { it.second.deviceCode })
        assertTrue(CampusDeviceFloors(emptyList(),30).pages.single().isEmpty())
    }

    @Test
    fun `73 MB response streams through the real repository with only display fields retained`() {
        val ignoredPayload = "x".repeat(24_000)
        val request = AtomicReference<JSONObject>()
        withServer { server ->
            server.createContext(WeilaiApi.LIST_WASH) { exchange ->
                exchange.use {
                    request.set(JSONObject(it.requestBody.bufferedReader().readText()))
                    it.sendResponseHeaders(200, 0)
                    it.responseBody.buffered().use { out ->
                        out.json("""{"data":{"roomDevices":[{"deviceList":[""")
                        repeat(3_200) { index ->
                            if (index > 0) out.json(",")
                            val category = if (index % 2 == 0) "C0001" else "C0002"
                            out.json("""{"deviceCode":"w-$index","catCode":"$category","diagnostics":"$ignoredPayload"}""")
                        }
                        out.json("""],"roomName":"一楼洗衣房"}],"noRoomDevices":[{"deviceCode":"hall","catCode":"C0001"},{"deviceCode":"w-0","catCode":"C0001"}]},"code":"SUCCESS"}""")
                    }
                }
            }
            val repo = repository(server)
            val list = runBlocking {
                repo.list(DeviceType.WASHER, schoolId = "school", buildingId = "building").valueOrNull()
            } ?: error("Expected a decoded device list")
            assertEquals("school", request.get().getString("schoolId"))
            assertEquals("building", request.get().getString("buildingId"))
            assertEquals("C0001", request.get().getString("categoryCode"))
            assertEquals(1_601, list.size)
            assertEquals("一楼洗衣房", list.first().location)
            assertEquals("hall", list.last().deviceCode)
        }
    }

    @Test
    fun `success without list is not reported as zero devices`() {
        val result = withBody("""{"code":"SUCCESS","data":{"unsupported":[]}}""")
        assertTrue(result is WeilaiResult.Err && result.error is WeilaiError.Parse)
    }

    @Test
    fun `empty arrays and expired sessions remain distinguishable`() {
        assertEquals(emptyList<Any>(), withBody("""{"code":"SUCCESS","data":{"roomDevices":null,"noRoomDevices":[]}}""").valueOrNull())
        val expired = withBody("""{"code":"101001","message":"token已过期"}""")
        assertTrue(expired is WeilaiResult.Err && expired.error is WeilaiError.AuthExpired)
    }

    private fun withBody(json: String) = withServer { server ->
        val request = AtomicReference<JSONObject>()
        server.createContext(WeilaiApi.LIST_WATER) { exchange ->
            exchange.use {
                request.set(JSONObject(it.requestBody.bufferedReader().readText()))
                it.sendResponseHeaders(200, 0)
                it.responseBody.json(json)
            }
        }
        val result = runBlocking { repository(server).list(DeviceType.WATER_DISPENSER, "school") }
        assertEquals("C0005", request.get().getString("categoryCode"))
        result
    }

    private fun repository(server: HttpServer): DeviceRepository =
        DeviceRepository(WeilaiApiClient("http://127.0.0.1:${server.address.port}", tokenProvider = { "test-only" }))

    private fun <T> withServer(block: (HttpServer) -> T): T {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.start()
        try {
            return block(server)
        } finally {
            server.stop(0)
        }
    }

    private fun OutputStream.json(text: String) = write(text.toByteArray(Charsets.UTF_8))
}
