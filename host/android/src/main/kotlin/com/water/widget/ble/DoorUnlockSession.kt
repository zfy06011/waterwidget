package com.water.widget.ble

/**
 * 把「一次开锁」拆成可独立验证的协议步骤。
 *
 * 不持有连接、不碰 Android API：输入是上一步收到的原始包，输出是下一步该发的原始包。
 * 这样整个握手流程可以在 JVM 单测里用真机向量逐字节回归。
 *
 * ## 流程
 *
 * ```
 * ① → 加密首包   key=authKey[0..16]   iv=0        pt=authKey(32B) ‖ rand16(16B)
 * ② → 加密次包   key=①密文末16B        iv=rand16   pt=Cmd0 空载荷
 * ③ ← 设备握手   在 [onDeviceInfo] 里解包，取出 srand，并据此重算 ④⑤
 * ④ → 身份认证   key=派生自 authKey+srand        pt Cmd=1 Data=identity ‖ 0x00*6 ‖ 0xFF*22
 * ⑤ → 开锁       key=派生自 loginKey+srand       pt Cmd=2 Data=45000d…
 * ```
 *
 * 关键点：④⑤ 的密钥在 [onDeviceInfo] 成功后才存在。若握手没走通，
 * 后续 [identityPacket] / [unlockPacket] 会明确抛出异常，不会用旧值蒙混。
 */
class DoorUnlockSession(
    private val binding: DoorLockBinding,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {

    private var sn = 1

    /** 握手完成后才有值。 */
    private var srand: ByteArray? = null
    private var authKey: ByteArray? = null
    private var sessionKey: ByteArray? = null

    val rand16: ByteArray get() = DoorKeyDerivation.hexToBytes(binding.rand16Hex)

    /** 握手是否已完成并成功派生出 ④⑤ 所需密钥。 */
    val isHandshakeComplete: Boolean
        get() = srand != null && authKey != null && sessionKey != null

    /**
     * 握手发起包。
     *
     * 线上格式 = `E()` 封装：`[ORDER=0][LEN][VER=0x30][FLAG][IV 16B]` + 每块 `[序号][最多19B密文]`。
     *
     * 依据真机日志 `17:04:56.189`：`00213001b4e5ee…d0448902`，共 37 字节，
     * 由小程序按 **20 字节固定分片**写入（`起始：0, 结束：20` → `继续发送：20/37` → `起始：20, 结束：17`）。
     *
     * 只有一个包：真机没有「用 authKey 加密的 65 字节首包」，多发会让设备不响应。
     * 该包 key = `T(rand16)` = 用 `authKey[:16]` 作 key、零 IV 加密 `authKey‖rand16` 后取末 16 字节。
     */
    fun handshakePackets(): List<ByteArray> {
        val rand = rand16

        // 推出本次传输密钥（不单独成帧发送）
        val seedKey = DoorKeyDerivation.firstPacketKey(binding.authKey)
        val seedPlain = binding.authKey.toByteArray(Charsets.US_ASCII) + rand
        val seedCipher = DoorCrypto.encrypt(key = seedKey, iv = ByteArray(16), plain = seedPlain)
        val transportKey = DoorKeyDerivation.secondPacketKey(seedCipher)

        // 唯一的握手请求：Cmd=0 空载荷
        val frame = DoorFrame.build(
            sn = 1,
            ack = 0,
            cmd = DoorFrame.CMD_DEVICE_INFO,
            payload = ByteArray(0)
        )
        val cipher = DoorCrypto.encrypt(transportKey, rand, frame)
        sn = 2
        return listOf(wrapFrames(rand, cipher))
    }

    /**
     * 按 `E()` 规则封装：`[00][LEN][30][FLAG][IV 16B]` + 每块 `[序号][最多 19 字节密文]`。
     *
     * `LEN = 密文长度 + 17`。
     */
    private fun wrapFrames(iv: ByteArray, cipher: ByteArray, flag: Int = F1): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        out.write(0x00)
        out.write((cipher.size + 17) and 0xFF)
        out.write(0x30)
        out.write(flag)
        out.write(iv, 0, iv.size)
        var index = 1
        var offset = 0
        while (offset < cipher.size) {
            out.write(index)
            val n = minOf(19, cipher.size - offset)
            out.write(cipher, offset, n)
            offset += n
            index++
        }
        return out.toByteArray()
    }

    /**
     * ③ 解设备握手响应，并派生 ④⑤ 所需密钥。
     *
     * @return 设备信息；解不开或字段缺失时返回 null
     */
    fun onDeviceInfo(packet: ByteArray): DoorDeviceInfo? {
        val (flag, iv, cipher) = splitPacket(packet) ?: run {
            android.util.Log.w("BleDoor", "握手包拆帧失败 size=${packet.size}")
            return null
        }
        if (flag != F4) {
            android.util.Log.w("BleDoor", "握手包 flag=$flag 非 $F4")
            return null
        }
        val plain = runCatching {
            DoorCrypto.decrypt(DoorKeyDerivation.handshakeKey(), iv, cipher)
        }.getOrElse {
            android.util.Log.w("BleDoor", "握手解密异常: ${it.message}")
            return null
        }
        val frame = DoorFrame.parse(plain) ?: run {
            android.util.Log.w("BleDoor", "握手 PDU 解析失败 明文=${DoorKeyDerivation.bytesToHex(plain)}")
            return null
        }
        if (frame.cmd != DoorFrame.CMD_DEVICE_INFO) {
            android.util.Log.w("BleDoor", "握手 cmd=${frame.cmd} 非 0")
            return null
        }

        val deviceInfo = DoorFrame.parseDeviceInfo(frame.payload) ?: return null

        // 设备回传的 authKey 与本地不一致，说明锁被重置或换了。不继续。
        val deviceAuthKey = deviceInfo.authKey
        if (deviceAuthKey.isNotBlank() && deviceAuthKey != binding.authKey) return null

        // 用设备返回的 srand 派生 ④⑤；取不到则整次握手作废
        val s = DoorKeyDerivation.extractSrand(frame.payload) ?: return null

        srand = s
        authKey = DoorKeyDerivation.authKey(binding.authKey, s)
        sessionKey = DoorKeyDerivation.sessionKey(s)
        return deviceInfo
    }

    /**
     * ④ 身份认证包。
     *
     * Data = identity 的 ASCII(16B) ‖ 0x00*6 ‖ 0xFF*22，共 44 字节。
     * 注意 ACK_SN 恒为 0 —— 真机记录里设备回包的 SN 是 1，但身份帧的 ACK 仍写 0，
     * 说明这个字段不是简单的「确认上一包」。
     */
    fun identityPacket(): ByteArray {
        val key = requireNotNull(authKey) {
            "握手尚未完成，无法生成身份认证包；请先成功调用 onDeviceInfo"
        }
        val identity = binding.identity.lowercase().toByteArray(Charsets.US_ASCII)
        require(identity.size == 16) { "identity 必须是 16 字节 ASCII，实际 ${identity.size}" }
        val payload = identity + ByteArray(6) + ByteArray(22) { 0xFF.toByte() }
        val frame = DoorFrame.build(sn = sn, ack = 0, cmd = DoorFrame.CMD_IDENTITY, payload = payload)
        val cipher = DoorCrypto.encrypt(key, rand16, frame)
        val packet = wrapFrames(rand16, cipher, F2)
        sn += 1
        return packet
    }

    /**
     * ⑤ 开锁包。
     *
     * Data = `0600020100`（5 字节）。真机日志 `17:04:58.521`：
     * `ab hex string is: 000000040000000000020005060002010068dc`
     * → SN=4 ACK=0 Cmd=2 Len=5 Data=`0600020100`。
     *
     * **注意**：早先用的 `45000d00000000000000000000000000` 是 `LOCKQUERY`
     * （查询电量/状态，Cmd 也是 2 但 Len=16），发它设备会回 `status=0` 表示查询成功，
     * 看起来像开锁成功，实际门不动。
     */
    fun unlockPacket(): ByteArray {
        val key = requireNotNull(sessionKey) {
            "握手尚未完成，无法生成开锁包；请先成功调用 onDeviceInfo"
        }
        val payload = DoorKeyDerivation.hexToBytes(UNLOCK_PAYLOAD_HEX)
        val frame = DoorFrame.build(sn = sn, ack = 0, cmd = DoorFrame.CMD_DATA, payload = payload)
        val cipher = DoorCrypto.encrypt(key, rand16, frame)
        val packet = wrapFrames(rand16, cipher, F5)
        sn += 1
        return packet
    }

    /**
     * 把设备回包拆成 (flag, iv, ciphertext)。
     *
     * 设备回包是 `E()` 封装：`[00][LEN][30][FLAG][IV 16B]` + 每块 `[序号][最多19B密文]`，
     * 真机日志 `蓝牙回馈：hexvalue:00713004b4e5ee…` 即此形态。同时容忍裸格式。
     */
    private fun splitPacket(packet: ByteArray): Triple<Int, ByteArray, ByteArray>? {
        if (packet.size >= 20 && (packet[0].toInt() and 0xFF) == 0x00 &&
            (packet[2].toInt() and 0xFF) == 0x30
        ) {
            val flag = packet[3].toInt() and 0xFF
            val iv = packet.copyOfRange(4, 20)
            val body = packet.copyOfRange(20, packet.size)
            val out = java.io.ByteArrayOutputStream()
            var src = 0
            while (src < body.size) {
                src++ // 跳过块号
                val n = minOf(19, body.size - src)
                if (n <= 0) break
                out.write(body, src, n)
                src += n
            }
            return Triple(flag, iv, out.toByteArray())
        }

        if (packet.size < 1 + 16 + 16) return null
        val flag = packet[0].toInt() and 0xFF
        return Triple(flag, packet.copyOfRange(1, 17), packet.copyOfRange(17, packet.size))
    }

    /**
     * 解析业务回包（状态上报、开锁记录）。返回 null 表示不是本会话能识别的包。
     */
    fun onBusinessPacket(packet: ByteArray): DoorFrameData? {
        val key = sessionKey ?: return null
        val (flag, iv, cipher) = splitPacket(packet) ?: return null
        if (flag != F5) return null
        val plain = runCatching { DoorCrypto.decrypt(key, iv, cipher) }.getOrNull() ?: return null
        return DoorFrame.parse(plain)
    }

    /**
     * 从状态上报里取电量百分比。
     *
     * 样例：`Cmd=0x8001` 的 Data = `08 02 04 00 00 00 1e`
     * → `Dp_id=0x08, Dp_type=0x02, Dp_len=0x04, Dp_data=00 00 00 1e`，电量 0x1e = 30%。
     */
    fun parseBattery(frame: DoorFrameData): Int? {
        if (frame.cmd != DoorFrame.CMD_STATUS) return null
        val p = frame.payload
        var i = 0
        while (i + 3 <= p.size) {
            val id = p[i].toInt() and 0xFF
            val type = p[i + 1].toInt() and 0xFF
            val len = p[i + 2].toInt() and 0xFF
            if (i + 3 + len > p.size) break
            if (id == 0x08 && type == 0x02 && len == 4) {
                return p[i + 6].toInt() and 0xFF
            }
            i += 3 + len
        }
        return null
    }

    /**
     * 从开锁记录里取时间戳。
     *
     * 样例：`Cmd=0x8003` 的 Data = `01 6b06a4bc 13 02 04 00000000`
     * → 首字节是记录类型标记，紧随其后的 4 字节是大端 Unix 秒。
     */
    fun parseUnlockTimestamp(frame: DoorFrameData): Long? {
        if (frame.cmd != DoorFrame.CMD_UNLOCK_RECORD) return null
        val p = frame.payload
        if (p.size < 5) return null
        val seconds = ((p[1].toInt() and 0xFF) shl 24) or
            ((p[2].toInt() and 0xFF) shl 16) or
            ((p[3].toInt() and 0xFF) shl 8) or
            (p[4].toInt() and 0xFF)
        return seconds.toLong() * 1000L
    }

    fun now(): Long = clock()

    companion object {
        /**
         * 开锁指令载荷（`LOCKEROPEN`）。
         *
         * 真机日志 `17:04:58.521` 的 PDU：`00000004 00000000 0002 0005 0600020100 68dc`。
         *
         * 不要改成 `45000d00000000000000000000000000` —— 那是 `LOCKQUERY`，
         * Cmd 同为 2 但 Len=16，设备回 status=0 表示查询成功，门不会开。
         */
        const val UNLOCK_PAYLOAD_HEX = "0600020100"

        /** 查询电量/状态用的载荷（`LOCKQUERY`），保留供诊断使用。 */
        const val QUERY_PAYLOAD_HEX = "45000d00000000000000000000000000"

        /** 加密方式：① ② 链式 */
        private const val F1 = 0x01

        /** 加密方式：④ 身份认证 */
        private const val F2 = 0x02

        /** 加密方式：③ 解握手响应 */
        private const val F4 = 0x04

        /** 加密方式：⑤ 会话 */
        private const val F5 = 0x05

        fun hexToBytes(hex: String): ByteArray = DoorKeyDerivation.hexToBytes(hex)

        fun bytesToHex(bytes: ByteArray): String = DoorKeyDerivation.bytesToHex(bytes)
    }
}
