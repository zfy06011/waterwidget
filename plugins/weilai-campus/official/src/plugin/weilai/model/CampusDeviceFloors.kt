package com.water.widget.plugin.weilai.model

/** Group the cached list once, retaining device order inside each floor. */
internal class CampusDeviceFloors(devices: List<Device>, pageSize: Int) {
    data class Floor(val building: String, val label: String, val number: Int?)
    val count = devices.size
    val pages: List<List<Pair<Floor, Device>>>

    init {
        require(pageSize > 0)
        val groups = devices.groupBy(::floorOf)
        val ordered = groups.keys.sortedWith(compareBy<Floor>(
            { it.building.isEmpty() }, { it.building }, { it.number ?: Int.MAX_VALUE },
            { it.label == UNKNOWN }, { it.label }
        ))
        val result = mutableListOf<List<Pair<Floor, Device>>>()
        var page = mutableListOf<Pair<Floor, Device>>()
        for (floor in ordered) {
            val members = groups.getValue(floor)
            // Start a new page when a whole floor would otherwise be split.
            if (page.isNotEmpty() && page.size + members.size > pageSize) {
                result.add(page)
                page = mutableListOf()
            }
            for (device in members) {
                if (page.size == pageSize) {
                    result.add(page)
                    page = mutableListOf()
                }
                page.add(floor to device)
            }
        }
        if (page.isNotEmpty() || result.isEmpty()) result.add(page)
        pages = result
    }

    companion object {
        private const val UNKNOWN = "楼层未标注"
        private const val NUM = "[0-9]{1,3}|[零〇一二三四五六七八九十两]{1,3}"
        private val explicit = Regex("""(?i)(?:地下|负|B|-)?\s*(?:第\s*)?(?:$NUM)\s*(?:层|楼(?!栋)|F(?![a-z0-9]))|(?<![a-z0-9])(?:B|F)\d{1,3}(?![a-z0-9])""")
        private val simple = Regex("""(?i)^(地下|负|B|-)?\s*(?:第|F)?\s*($NUM)\s*(?:层|楼|F)?$""")
        private val buildingPrefix = Regex("""^([^·/，]*?(?:号楼|栋|幢)|[^·/，]*?(?:公寓|宿舍楼|教学楼))""")
        private fun parseNumber(text: String): Int? {
            text.toIntOrNull()?.let { return it }
            val value = text.replace('两', '二').replace('〇', '零')
            fun digit(s: String) = if (s.length != 1) null else "零一二三四五六七八九".indexOf(s[0]).takeIf { it >= 0 }
            if ('十' !in value) return digit(value)
            val tens = value.substringBefore('十')
            val ones = value.substringAfter('十')
            val high = if (tens.isEmpty()) 1 else digit(tens) ?: return null
            val low = if (ones.isEmpty()) 0 else digit(ones) ?: return null
            return high * 10 + low
        }

        fun floorOf(device: Device): Floor {
            val location = device.location.orEmpty().trim()
            val building = device.buildingName ?: buildingPrefix.find(location)?.value.orEmpty()
            val rest = location.removePrefix(building).trimStart(' ', '·', '-', '/', '，')
            val hit = explicit.find(rest)
            val prefix = if (building.isBlank() && hit != null) rest.take(hit.range.first).trim(' ', '·', '-', '/', '，') else building
            val raw = device.floorName ?: hit?.value?.trim() ?: return Floor(prefix, UNKNOWN, null)
            val from = if (prefix.isNotBlank() && prefix.last().isLetter()) raw.removePrefix(prefix).trimStart(' ', '·', '/') else raw
            val match = simple.matchEntire(from) ?: explicit.find(from)?.let { simple.matchEntire(it.value.trim()) }
            val number = match?.let { m ->
                parseNumber(m.groupValues[2])?.let { if (m.groupValues[1].isBlank()) it else -it }
            }
            val label = when {
                number == null -> raw
                number < 0 -> "地下${-number}层"
                else -> "${number}层"
            }
            return Floor(prefix, label, number)
        }
    }
}
