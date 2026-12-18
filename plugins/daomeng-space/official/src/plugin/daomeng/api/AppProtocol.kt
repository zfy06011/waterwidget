package com.water.widget.plugin.daomeng.api

import org.json.JSONObject
import java.net.URLEncoder
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * 到梦空间协议层的加密工具。
 *
 * ## 现状（2026-11-30 实测修正）
 *
 * 社区实现（2020 年的 App 4.2.x）用 `dataKey=<常量>&data=AES(业务JSON)` 这套信封。
 * 但实测当前服务端**已不再接受这套信封**：
 *
 * ```
 * POST /v2/login/phone
 *   AES 信封 + version=7.6.4  → {"code":"1245","msg":"请求数据不合法"}
 *   明文 form + version=7.6.4 → {"code":"1201","msg":"手机号格式不合法！"}   ← 这才是对的
 * ```
 *
 * 因此 [buildFormBody] 与 [DATA_KEY] 只作为**历史协议参考**保留，
 * 新代码请用明文 form。
 *
 * ## 仍然有效的部分
 *
 * [aesEncrypt] / [aesDecrypt] 的算法参数与**官方开放平台**完全一致
 * （`/open/token/oauth` 的 `key` 参数、响应 `data` 字段解密都用这套 AES-128-CBC/PKCS5），
 * 所以这个类继续保留。
 *
 * ## 关于 standardUA（两件不同的事，别混）
 *
 * **它不能用来判断路由是否存在。** 带不带这个头，不存在的路径都返回同一句
 * `{"actionSheet":{"content":"请升级至最新版本使用"},"code":"00"}`，
 * 所以那句 JSON 是**未知路径的兜底**，不代表接口被反爬拦了。
 *
 * **但它确实是已映射接口的门槛。** 2026-12-01 实测 `/appPic/homepage`：
 *
 * ```
 * 不带 standardUA → {"code":"-2000","msg":"数据出现异常了，请重新操作。"}
 * 带   standardUA → {"code":"100","data":{…12 个字段…}}
 * ```
 *
 * 所以在 [ApiClient] 的 `Base.APP` 分支里必须带上这个头（见
 * [standardUaForDevice]）。以前没带，导致明明路径正确的接口也只会拿到 `-2000`。
 */
object AppProtocol {

    const val HOST = "https://appdmkj.5idream.net"

    /**
     * 客户端版本号。
     *
     * **必须用当前官方版本 7.6.4**：实测 `4.2.6` 会直接返回
     * `{"code":"8000","msg":"版本过低，请更新版本后使用"}`，服务端版本下限在
     * 4.2.6 与 5.0.0 之间。社区实现里的 4.2.6 已经过期。
     */
    const val CLIENT_VERSION = "7.6.4"

    /**
     * AES-128-CBC 的密钥与 IV。
     *
     * 这是**协议常量**，不是用户密钥 —— 公开源码通过构建环境注入、所有请求共用。
     * 社区两个独立项目给出同一组值，可信度高。
     */
    private val AES_KEY = com.water.widget.BuildConfig.DM_AES_KEY
    private val AES_IV = com.water.widget.BuildConfig.DM_AES_IV

    /** 密码加密用的 DES 密钥，同样是协议常量。 */
    private val DES_KEY = com.water.widget.BuildConfig.DM_DES_KEY

    /**
     * 所有 v2 请求都要带的固定 `dataKey` 参数（URL 编码前）。
     * 社区实现中它是常量，未随请求变化。
     */
    private val DATA_KEY = com.water.widget.BuildConfig.DM_DATA_KEY

    private const val TRANSFORM_AES = "AES/CBC/PKCS5Padding"
    private const val TRANSFORM_DES = "DES/ECB/PKCS5Padding"

    /**
     * AES-128-CBC 加密后 Base64。
     *
     * 用途：
     *  - v2 请求体里的 `data` 参数（业务 JSON）
     *  - 官方开放平台 token 接口的 `key` 参数（`{"key":..,"timestamp":..}`）
     */
    fun aesEncrypt(plain: String): String {
        val cipher = Cipher.getInstance(TRANSFORM_AES)
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(AES_KEY.toByteArray(Charsets.UTF_8), "AES"),
            IvParameterSpec(AES_IV.toByteArray(Charsets.UTF_8))
        )
        return java.util.Base64.getEncoder().encodeToString(cipher.doFinal(plain.toByteArray(Charsets.UTF_8)))
    }

    /** AES 解密，用于解官方开放平台返回的 `data` 字段。 */
    fun aesDecrypt(base64: String): String {
        val raw = java.util.Base64.getDecoder().decode(base64)
        val cipher = Cipher.getInstance(TRANSFORM_AES)
        cipher.init(
            Cipher.DECRYPT_MODE,
            SecretKeySpec(AES_KEY.toByteArray(Charsets.UTF_8), "AES"),
            IvParameterSpec(AES_IV.toByteArray(Charsets.UTF_8))
        )
        return String(cipher.doFinal(raw), Charsets.UTF_8)
    }

    /**
     * 密码加密：DES-ECB/PKCS5，输出**大写十六进制**。
     *
     * 长度不是固定的 32 位：DES 分组 8 字节，每块出 16 个 hex 字符，
     * 所以 8~15 字节的密码得到 32 位，更短的得到 16 位。服务端两种都收
     * （2026-12-01 真实账号验证：10 字节密码 → 32 位密文 → code 100）。
     *
     * 注意：这是**唯一**会接触明文密码的地方。调用方拿到结果后必须立刻丢弃明文，
     * 且本函数的入参不得进入日志（见 LogRedactor）。
     */
    fun pwdEncrypt(password: String): String {
        val cipher = Cipher.getInstance(TRANSFORM_DES)
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(DES_KEY.toByteArray(Charsets.UTF_8), "DES")
        )
        val bytes = cipher.doFinal(password.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02X".format(it) }
    }

    /**
     * signToken：JSON 串做 SHA-512，取十六进制结果的**奇数下标**字符拼成 64 位串。
     *
     * 社区两个项目的实现一致：digest 是 128 个 hex 字符，取 index 1,3,…,127。
     * 注意签名源串是"参数按 key 字典序排列、不含 signToken 本身"的 JSON，
     * 所以调用方必须先自行排好序再传入。
     */
    fun signToken(json: String): String {
        val digest = MessageDigest.getInstance("SHA-512")
            .digest(json.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        val sb = StringBuilder(64)
        var i = 1
        while (i < digest.length) {
            sb.append(digest[i])
            i += 2
        }
        return sb.toString()
    }

    /**
     * 拼 v2 请求体：`dataKey=<常量>&data=<AES(业务JSON)>`，两段都做 URL 编码。
     *
     * ⚠ **已实测失效**（2026-11-30）：当前服务端对该信封返回
     * `{"code":"1245","msg":"请求数据不合法"}`，应改用明文 form。
     * 保留此方法仅为复现历史协议与对照实验。
     */
    fun buildFormBody(businessJson: String): String {
        val key = URLEncoder.encode(DATA_KEY, "UTF-8")
        val data = URLEncoder.encode(aesEncrypt(businessJson), "UTF-8")
        return "dataKey=$key&data=$data"
    }

    /**
     * 构造 `standardUA` 头。
     *
     * 字段名与取值集合来自社区实现；`uuid` 用设备标识、`createTime`/`modifyTime`/`startTime`
     * 用当前时间派生。服务端是否校验这些值的一致性未被验证，所以**不做伪造增强**：
     * 只如实上报本机信息。
     */
    fun standardUa(
        deviceModel: String,
        manufacturerHardware: String = "qcom",
        androidRelease: String = "13",
        sdkInt: Int = 33,
        screenResolution: String,
        deviceId: String
    ): String {
        val now = System.currentTimeMillis()
        return JSONObject().apply {
            put("channelName", "dmkj_Android")
            put("countryCode", "CN")
            put("createTime", (now / 10))
            put("device", deviceModel)
            put("hardware", manufacturerHardware)
            put("modifyTime", (now / 10))
            put("operator", URLEncoder.encode("未知", "UTF-8"))
            put("screenResolution", screenResolution)
            put("startTime", (now / 10))
            put("sysVersion", "Android $sdkInt $androidRelease")
            put("system", "android")
            put("uuid", deviceId)
            put("version", CLIENT_VERSION)
        }.toString()
    }

    /**
     * 按本机信息构造 `standardUA`。
     *
     * ## 为什么必须发这个头（2026-12-01 实测）
     *
     * 网关 `appdmkj.5idream.net` 对**已映射**的业务 handler 会先校验这个头：
     *
     * ```
     * POST /appPic/homepage
     *   不带 standardUA → {"code":"-2000"}              数据出现异常
     *   带   standardUA → {"code":"100","data":{…}}     真实数据
     * ```
     *
     * 而未映射的路径两种情况下都返回兜底 `code:"00"`，所以这个头**不是**判断路由
     * 是否存在的依据 —— 它只决定已映射的接口能不能进去。
     *
     * ## 取值纪律
     *
     * 只上报本机真实信息；读不到的字段退化成固定值，不伪造机型/分辨率。
     * `uuid` 在拿不到设备标识时用进程内随机 UUID —— 它只用于串起同一次运行的请求，
     * 不作为身份标识。
     */
    fun standardUaForDevice(): String {
        val model = runCatching { android.os.Build.MODEL }.getOrNull().orEmpty().ifBlank { "android" }
        val manufacturer = runCatching { android.os.Build.MANUFACTURER }
            .getOrNull().orEmpty().ifBlank { "unknown" }
        val sdkInt = runCatching { android.os.Build.VERSION.SDK_INT }.getOrDefault(33)
        val release = runCatching { android.os.Build.VERSION.RELEASE }
            .getOrNull().orEmpty().ifBlank { "13" }
        val resolution = deviceResolution()
        return standardUa(
            deviceModel = model,
            manufacturerHardware = manufacturer.lowercase(),
            androidRelease = release,
            sdkInt = sdkInt,
            screenResolution = resolution,
            deviceId = installId()
        )
    }

    /** 屏幕分辨率：读不到就给一个常见值，并保持格式合法（宽*高）。 */
    private fun deviceResolution(): String = runCatching {
        val metrics = android.content.res.Resources.getSystem().displayMetrics
        "${metrics.widthPixels}*${metrics.heightPixels}"
    }.getOrNull() ?: "1080*2400"

    @Volatile
    private var cachedInstallId: String? = null

    /** 进程内稳定的随机标识（不读设备标识，避免额外权限与隐私问题）。 */
    private fun installId(): String {
        cachedInstallId?.let { return it }
        val generated = java.util.UUID.randomUUID().toString()
        cachedInstallId = generated
        return generated
    }
}
