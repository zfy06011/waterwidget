package com.water.widget.plugin.weilai.repository

import com.google.gson.Strictness
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import com.water.widget.plugin.weilai.api.WeilaiApi
import com.water.widget.plugin.weilai.model.Device
import com.water.widget.plugin.weilai.model.DeviceType
import org.json.JSONObject
import java.io.Reader

/** Reads the two device arrays while skipping fields that never reach the UI. */
internal object NearbyDeviceResponse {
    private const val MAX_DEVICES = 15_000
    private val fields = setOf(
        "deviceCode", "machineCode", "id", "schoolId", "catCode", "buildingName",
        "floorName", "addressDetailed", "isOnline", "isWorking", "isAlarm",
        "deactivated", "updateTime",
    )

    fun read(
        source: Reader,
        expected: DeviceType,
        mixedCategories: Boolean,
        parseDevice: (JSONObject, String?, DeviceType?) -> Device?,
    ): Pair<JSONObject, List<Device>> {
        val json = JsonReader(source).apply { strictness = Strictness.STRICT }
        val envelope = JSONObject()
        val devices = LinkedHashMap<String, Device>()
        var seen = 0
        var hasDeviceArrays = false
        fun add(raw: JSONObject, room: String?) {
            val device = parseDevice(raw, room, expected) ?: return
            if (mixedCategories && device.type != expected) return
            val code = device.deviceCode ?: return
            devices.putIfAbsent(code, device)
        }
        fun readDevices(accept: (JSONObject) -> Unit) {
            json.objects {
                check(++seen <= MAX_DEVICES) { "设备数量过多，请按楼栋筛选" }
                val raw = JSONObject()
                json.members { name ->
                    if (name in fields) json.scalar()?.let { raw.put(name, it) } else json.skipValue()
                }
                accept(raw)
            }
        }

        json.members { field ->
            when (field) {
                "code", "message" -> json.scalar()?.let { envelope.put(field, it) }
                "data" -> if (json.peek() == JsonToken.BEGIN_OBJECT) json.members { group ->
                    when (group) {
                        "noRoomDevices" -> {
                            hasDeviceArrays = true
                            readDevices { add(it, null) }
                        }
                        "roomDevices" -> {
                            hasDeviceArrays = true
                            json.objects {
                                var name: String? = null
                                val area = mutableMapOf<String, String>()
                                val room = ArrayList<JSONObject>()
                                json.members { property ->
                                    when (property) {
                                        "roomName" -> name = json.scalar()?.takeUnless { it == "null" }
                                        "buildingName", "floorName" -> json.scalar()?.takeIf { it.isNotBlank() && it != "null" }
                                            ?.let { area[property] = it }
                                        "deviceList" -> readDevices { room.add(it) }
                                        else -> json.skipValue()
                                    }
                                }
                                for (device in room) {
                                    for ((key, value) in area) {
                                        val existing = device.optString(key)
                                        if (existing.isBlank() || existing == "null") device.put(key, value)
                                    }
                                    add(device, name)
                                }
                            }
                        }
                        else -> json.skipValue()
                    }
                } else json.skipValue()
                else -> json.skipValue()
            }
        }
        check(json.peek() == JsonToken.END_DOCUMENT) { "设备响应包含多余内容" }
        check(envelope.optString("code") != WeilaiApi.SUCCESS_CODE || hasDeviceArrays) {
            "服务未返回设备列表"
        }
        return envelope to devices.values.toList()
    }

    private inline fun JsonReader.members(read: (String) -> Unit) {
        beginObject()
        while (hasNext()) read(nextName())
        endObject()
    }

    private inline fun JsonReader.objects(read: () -> Unit) {
        if (peek() == JsonToken.NULL) {
            nextNull()
            return
        }
        beginArray()
        while (hasNext()) {
            if (peek() == JsonToken.BEGIN_OBJECT) read() else skipValue()
        }
        endArray()
    }

    private fun JsonReader.scalar(): String? = when (peek()) {
        JsonToken.STRING, JsonToken.NUMBER -> nextString()
        JsonToken.BOOLEAN -> nextBoolean().toString()
        else -> {
            skipValue()
            null
        }
    }
}
