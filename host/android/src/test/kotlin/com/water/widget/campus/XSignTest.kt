package com.water.widget.campus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `x-sign` 签名的真机向量回归。
 *
 * 四个期望值全部来自真机抓包（2026-11-25），并与已跑通的 Python 参考实现
 * `frida/jingcai_sign.py selftest` 4/4 一致。Kotlin 侧必须逐字节相同，
 * 否则服务端会直接判签名错误 —— 这类问题在真机上只会表现成笼统的「请求失败」，
 * 所以必须在这里用固定向量锁死。
 */
class XSignTest {

    @Test
    fun `matches hardware captured vectors`() {
        val cases = listOf(
            Triple(
                "/maintenance-mode",
                "1795597355574",
                "25805e46313a0abe9abc389093d83b84"
            ),
            Triple(
                "/maintenance-mode",
                "1795597377699",
                "41976c0d8d6f21b5601947cc4997f1bb"
            ),
            Triple(
                "/api/resources/version/new-version?identify=com.toplion.jingcaixiaoyuan",
                "1795597377771",
                "71a3d8ca0683a90274ef7305ce9285bb"
            ),
            Triple(
                "/message/list-group?appId=com.toplion.jingcaixiaoyuan",
                "1795597377771",
                "2dc03b7f18b613924fe0f10227ad0d97"
            )
        )

        cases.forEach { (path, timestamp, expected) ->
            val result = XSign.sign(path, body = null, timestamp = timestamp)
            assertEquals("签名不一致：$path @ $timestamp\njoined=${result.joined}", expected, result.sign)
        }
    }

    @Test
    fun `matches cross checked python vectors`() {
        // 由 Python 参考实现（frida/jingcai_sign.py）现场生成，覆盖 query/body/编码边界。
        // 期望值是 `sign|joined` 原样，joined 不一致时能直接看出差在哪。
        val cases = listOf(
            "/sms/code/send" to (mapOf("mobile" to "13800000000") to
                ("1795597355574" to ("396a050e45d6176afda214177d03660f|" +
                    "/sms/code/send?mobile=13800000000&saltKey=caiwuziyou&timestamp=1795597355574&"))),
            "/sms/code/login" to (mapOf(
                "sessionId" to "abc123",
                "code" to "123456",
                "userType" to "CONSUMER"
            ) to ("1795597355575" to ("c902f6049d22d559cce36fe01828aa1d|" +
                "/sms/code/login?code=123456&saltKey=caiwuziyou&sessionId=abc123&" +
                "timestamp=1795597355575&userType=CONSUMER&"))),
            "/api/user/current?userType=Consumer" to (null to ("1795597355576" to
                ("ec5dc79902501582080c7343138d49e9|" +
                    "/api/user/current?saltKey=caiwuziyou&timestamp=1795597355576&userType=Consumer&"))),
            "/api/applets/device/detail/1000000000000000101/1000000000000000102" to (null to
                ("1795597355577" to ("2fd46357c155c89b36a25f123447596d|" +
                    "/api/applets/device/detail/1000000000000000101/1000000000000000102?" +
                    "saltKey=caiwuziyou&timestamp=1795597355577&"))),
            // 重复键取最后一个；query 值解码后再参与拼接
            "/x?a=1&a=2&b=%E4%B8%AD" to (null to ("1795597355578" to
                ("bc90ce6a050201207bcd223195ee93b8|" +
                    "/x?a=2&b=中&saltKey=caiwuziyou&timestamp=1795597355578&"))),
            // `+` 不被 unquote 转换，原样保留；`%25` 解码成 `%`
            "/y?k=a+b&z=100%25" to (null to ("1795597355579" to
                ("163701a0a089c64d85ee677bbfb7518b|" +
                    "/y?k=a+b&saltKey=caiwuziyou&timestamp=1795597355579&z=100%&"))),
        )

        cases.forEach { (path, spec) ->
            val (body, rest) = spec
            val (timestamp, expected) = rest
            val result = XSign.sign(path, body, timestamp)
            assertEquals(
                "joined 不一致：$path",
                expected.substringAfter('|'),
                result.joined
            )
            assertEquals("签名不一致：$path", expected.substringBefore('|'), result.sign)
        }
    }

    @Test
    fun `float body value keeps python repr`() {
        // Python 对 1.0 输出 "1.0" 而不是 "1"：float 的 repr 保留小数点。
        val result = XSign.sign(
            "/t",
            body = mapOf("n" to 1, "f" to 1.0, "t" to true, "nil" to null),
            timestamp = "1795597355580"
        )
        assertEquals(
            "/t?f=1.0&n=1&nil=None&saltKey=caiwuziyou&t=True&timestamp=1795597355580&",
            result.joined
        )
        assertEquals("cb273bb5a4e6c647da04f4258010da46", result.sign)
    }

    @Test
    fun `matches python edge case vectors`() {
        // 第二轮交叉向量：空 query、无值参数、空键、中文、body 覆盖 query 等边界。
        val cases = listOf(
            Triple("/a", null, "1700000000000" to
                ("762b4d6932e59c249b0f9372b56b8679|/a?saltKey=caiwuziyou&timestamp=1700000000000&")),
            // 结尾单个 `?`：base 仍是 `/a`，query 为空
            Triple("/a?", null, "1700000000001" to
                ("3b570b7b150df0cbecf403b5b567b774|/a?saltKey=caiwuziyou&timestamp=1700000000001&")),
            // `b` 没有 `=`，整个参数被忽略
            Triple("/a?b&c=1", null, "1700000000002" to
                ("72eb1d1028e0897b42c93ea068f597e9|/a?c=1&saltKey=caiwuziyou&timestamp=1700000000002&")),
            // 空键 `=v` 要保留，排序时空键排最前
            Triple("/a?=v&k=1", null, "1700000000003" to
                ("473f24a8ffed4f418ceb78d3e1670ac4|/a?=v&k=1&saltKey=caiwuziyou&timestamp=1700000000003&")),
            // 中文与 `%2F` 解码后原样参与拼接
            Triple("/a?x=%E4%B8%AD%E6%96%87&y=a%2Fb", null, "1700000000004" to
                ("4f42266a4419b6af052e3db79cd2bac4|/a?saltKey=caiwuziyou&timestamp=1700000000004&x=中文&y=a/b&")),
        )

        cases.forEach { (path, body, rest) ->
            val (timestamp, expected) = rest
            val result = XSign.sign(path, body, timestamp)
            assertEquals("joined 不一致：$path", expected.substringAfter('|'), result.joined)
            assertEquals("签名不一致：$path", expected.substringBefore('|'), result.sign)
        }
    }

    @Test
    fun `body values override query values and empty string is kept`() {
        val withEmpty = XSign.sign(
            "/a",
            body = mapOf("z" to 0, "a" to "", "neg" to -5),
            timestamp = "1700000000005"
        )
        assertEquals(
            "/a?a=&neg=-5&saltKey=caiwuziyou&timestamp=1700000000005&z=0&",
            withEmpty.joined
        )
        assertEquals("7c8df0e0b565e81d257119fba085943b", withEmpty.sign)

        // body 里的同名键覆盖 query
        val overridden = XSign.sign("/a?k=1", body = mapOf("k" to "2"), timestamp = "1700000000007")
        assertEquals("/a?k=2&saltKey=caiwuziyou&timestamp=1700000000007&", overridden.joined)
        assertEquals("c184c1db870b2310a09d60a2cad0947f", overridden.sign)
    }

    @Test
    fun `large integer and space only value`() {
        val big = XSign.sign("/a", body = mapOf("big" to 1234567890123L), timestamp = "1700000000006")
        assertEquals(
            "/a?big=1234567890123&saltKey=caiwuziyou&timestamp=1700000000006&",
            big.joined
        )
        assertEquals("b9008b79bb0ee39bb6a8bd22b51ccf9d", big.sign)

        val space = XSign.sign("/a?k=%20", body = null, timestamp = "1700000000009")
        assertEquals("/a?k= &saltKey=caiwuziyou&timestamp=1700000000009&", space.joined)
        assertEquals("5abfbdd45bf477af094ccb51edc174ea", space.sign)
    }

    @Test
    fun `joined string keeps trailing ampersand and sorted keys`() {
        val result = XSign.sign("/maintenance-mode", body = null, timestamp = "1795597355574")
        assertEquals("/maintenance-mode?saltKey=caiwuziyou&timestamp=1795597355574&", result.joined)
        assertTrue("末尾必须带 &", result.joined.endsWith("&"))
    }

    @Test
    fun `query parameters join the signature input`() {
        val result = XSign.sign(
            "/message/list-group?appId=com.toplion.jingcaixiaoyuan",
            body = null,
            timestamp = "1795597377771"
        )
        assertEquals(
            "/message/list-group?appId=com.toplion.jingcaixiaoyuan&saltKey=caiwuziyou&timestamp=1795597377771&",
            result.joined
        )
    }

    @Test
    fun `body top level fields join the signature input`() {
        val result = XSign.sign(
            "/sms/code/send",
            body = mapOf("mobile" to "13800000000"),
            timestamp = "1795597355574"
        )
        assertEquals(
            "/sms/code/send?mobile=13800000000&saltKey=caiwuziyou&timestamp=1795597355574&",
            result.joined
        )
    }

    @Test
    fun `sign is lowercase hex of double hash`() {
        val result = XSign.sign("/maintenance-mode", body = null, timestamp = "1795597355574")
        assertEquals(32, result.sign.length)
        assertEquals(result.sign.lowercase(), result.sign)
        assertTrue(result.sign.all { it in "0123456789abcdef" })
    }

    @Test
    fun `changing timestamp changes the sign`() {
        val a = XSign.sign("/maintenance-mode", body = null, timestamp = "1795597355574")
        val b = XSign.sign("/maintenance-mode", body = null, timestamp = "1795597355575")
        assertTrue("时间戳必须参与签名", a.sign != b.sign)
    }

    @Test
    fun `changing body changes the sign`() {
        val a = XSign.sign("/sms/code/send", body = mapOf("mobile" to "1"), timestamp = "1795597355574")
        val b = XSign.sign("/sms/code/send", body = mapOf("mobile" to "2"), timestamp = "1795597355574")
        assertTrue("请求体字段必须参与签名", a.sign != b.sign)
    }

    @Test
    fun `salt is the protocol constant`() {
        assertEquals("caiwuziyou", XSign.SALT)
        assertEquals("com.toplion.jingcaixiaoyuan", XSign.APP_ID)
    }

    // -----------------------------------------------------------------
    // URL 解码
    // -----------------------------------------------------------------

    @Test
    fun `url decode handles percent escapes`() {
        assertEquals("a b", XSign.urlDecode("a%20b"))
        assertEquals("中文", XSign.urlDecode("%E4%B8%AD%E6%96%87"))
        assertEquals("a+b", XSign.urlDecode("a%2Bb"))
    }

    @Test
    fun `url decode keeps plus sign untouched`() {
        // Python 的 `unquote` 不把 `+` 转空格（那是 unquote_plus）。实测确认过。
        assertEquals("a+b", XSign.urlDecode("a+b"))
    }

    @Test
    fun `url decode leaves malformed escapes alone`() {
        assertEquals("100%", XSign.urlDecode("100%"))
        assertEquals("%zz", XSign.urlDecode("%zz"))
    }

    @Test
    fun `split path separates base and query`() {
        val (base, query) = XSign.splitPath("/a/b?x=1&y=2")
        assertEquals("/a/b", base)
        assertEquals(mapOf("x" to "1", "y" to "2"), query)

        val (noQueryBase, noQuery) = XSign.splitPath("/a/b")
        assertEquals("/a/b", noQueryBase)
        assertTrue(noQuery.isEmpty())
    }

    @Test
    fun `split path decodes query keys and values`() {
        val (_, query) = XSign.splitPath("/x?na%20me=%E4%B8%AD")
        assertEquals(mapOf("na me" to "中"), query)
    }

    // -----------------------------------------------------------------
    // 值转字符串：对齐 Python 的 f-string 行为
    // -----------------------------------------------------------------

    @Test
    fun `stringify follows python f-string conventions`() {
        assertEquals("1", XSign.stringify(1))
        // Python 的 float repr 保留小数点：1.0 不能压成 1
        assertEquals("1.0", XSign.stringify(1.0))
        assertEquals("1.5", XSign.stringify(1.5))
        assertEquals("True", XSign.stringify(true))
        assertEquals("False", XSign.stringify(false))
        assertEquals("None", XSign.stringify(null))
        assertEquals("abc", XSign.stringify("abc"))
    }
}
