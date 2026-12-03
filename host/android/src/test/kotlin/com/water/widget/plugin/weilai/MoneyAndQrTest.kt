package com.water.widget.plugin.weilai

import com.water.widget.plugin.weilai.model.DeviceType
import com.water.widget.plugin.weilai.model.WeilaiDeviceCatalog
import com.water.widget.plugin.weilai.util.Money
import com.water.widget.plugin.weilai.util.QrParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 金额换算与二维码解析的行为测试。
 *
 * 这两块是最容易出静默错误的地方：金额错会让账单差钱，
 * 二维码解析错会让用户点到别的设备。
 */
class MoneyAndQrTest {

    // ---- 金额 ----

    @Test
    fun `整数元换算成分`() {
        assertEquals(100L, Money.yuanToMinor(1))
        assertEquals(490L, Money.yuanToMinor(4.9))
        assertEquals(57L, Money.yuanToMinor(0.57))
    }

    @Test
    fun `浮点误差不会进入结果`() {
        // 0.57 的 double 实际是 0.56999999999999995，直接乘 100 会得到 56。
        assertEquals(57L, Money.yuanToMinor(0.57))
        assertEquals(290L, Money.yuanToMinor(2.9))
        assertEquals(10L, Money.yuanToMinor(0.1))
    }

    @Test
    fun `字符串金额与数字金额等价`() {
        assertEquals(Money.yuanToMinor(4.9), Money.yuanToMinor("4.9"))
        assertEquals(Money.yuanToMinor(0.57), Money.yuanToMinor(" 0.57 "))
    }

    @Test
    fun `无法解析返回 null 而不是零`() {
        // 关键区分：金额未知与金额为零是两件事。
        assertNull(Money.yuanToMinor(null))
        assertNull(Money.yuanToMinor(""))
        assertNull(Money.yuanToMinor("null"))
        assertNull(Money.yuanToMinor("abc"))
    }

    @Test
    fun `零元是有效金额`() {
        assertEquals(0L, Money.yuanToMinor(0))
        assertEquals(0L, Money.yuanToMinor("0.00"))
    }

    @Test
    fun `格式化回元`() {
        assertEquals("4.90", Money.minorToYuanText(490))
        assertEquals("0.57", Money.minorToYuanText(57))
        assertEquals("0.00", Money.minorToYuanText(0))
        assertEquals("—", Money.minorToYuanText(null))
    }

    @Test
    fun `多笔累加不丢分`() {
        val amounts = listOf(0.57, 1.0, 4.9, 2.9, 0.1)
        val totalMinor = amounts.sumOf { Money.yuanToMinor(it) ?: 0L }
        // 0.57+1+4.9+2.9+0.1 = 9.47
        assertEquals(947L, totalMinor)
        assertEquals("9.47", Money.minorToYuanText(totalMinor))
    }

    // ---- 二维码 ----

    @Test
    fun `裸设备编码直接识别`() {
        val parsed = QrParser.parse("DEMO1001")
        assertTrue(parsed is QrParser.ParsedCode.DeviceCode)
        assertEquals("DEMO1001", (parsed as QrParser.ParsedCode.DeviceCode).code)
    }

    @Test
    fun `链接里取 deviceCode 参数`() {
        val parsed = QrParser.parse("https://weilaicampus.example/path?deviceCode=DEMO2002&x=1")
        assertTrue(parsed is QrParser.ParsedCode.DeviceCode)
        assertEquals("DEMO2002", (parsed as QrParser.ParsedCode.DeviceCode).code)
    }

    @Test
    fun `不跟随非 http 协议`() {
        // 关键安全断言：恶意二维码不能被当成可执行指令。
        val parsed = QrParser.parse("javascript:alert(1)")
        assertTrue(parsed is QrParser.ParsedCode.Unsupported)
        val custom = QrParser.parse("weilai://open?deviceCode=DEMO1001")
        assertTrue(custom is QrParser.ParsedCode.Unsupported)
    }

    @Test
    fun `链接路径段不被信任`() {
        // 路径里出现编码形态也不能采信，只认 query 参数。
        val parsed = QrParser.parse("https://evil.example/DEMO1001")
        assertTrue(parsed is QrParser.ParsedCode.Unsupported)
    }

    @Test
    fun `空内容与超长内容被拒`() {
        assertTrue(QrParser.parse(null) is QrParser.ParsedCode.Unsupported)
        assertTrue(QrParser.parse("") is QrParser.ParsedCode.Unsupported)
        assertTrue(QrParser.parse("A".repeat(600)) is QrParser.ParsedCode.Unsupported)
    }

    @Test
    fun `非法编码格式被拒`() {
        assertTrue(QrParser.parse("ab") is QrParser.ParsedCode.Unsupported)
        assertTrue(QrParser.parse("WLX-10015") is QrParser.ParsedCode.Unsupported)
        assertTrue(QrParser.parse("demo1001") is QrParser.ParsedCode.Unsupported)
    }

    // ---- 品类映射 ----

    @Test
    fun `实测品类编码映射正确`() {
        assertEquals(DeviceType.WASHER, WeilaiDeviceCatalog.typeOf("C0001"))
        assertEquals(DeviceType.DRYER, WeilaiDeviceCatalog.typeOf("C0002"))
        assertEquals(DeviceType.WATER_DISPENSER, WeilaiDeviceCatalog.typeOf("C0005"))
        assertEquals(DeviceType.WASHER, WeilaiDeviceCatalog.typeOf("C0006"))
    }

    @Test
    fun `未知品类归为 OTHER 并标记未验证`() {
        assertEquals(DeviceType.OTHER, WeilaiDeviceCatalog.typeOf("C9999"))
        assertEquals(DeviceType.OTHER, WeilaiDeviceCatalog.typeOf(null))
        assertFalse(WeilaiDeviceCatalog.isVerified("C9999"))
        assertTrue(WeilaiDeviceCatalog.isVerified("C0001"))
    }
}
