package com.water.widget.plugin

/** Host-mediated capabilities only. These do not describe Android permissions held by the plugin app. */
internal data class PluginCapabilityDefinition(
    val id: String,
    val title: String,
    val description: String,
    val risk: String,
    val grantable: Boolean
)

internal data class PluginCapabilityState(
    val id: String,
    val title: String,
    val description: String,
    val risk: String,
    val granted: Boolean,
    val grantable: Boolean
)

internal object PluginCapabilities {
    const val METADATA_KEY = "com.water.widget.plugin.CAPABILITIES"
    private const val MAX_DECLARATION_LENGTH = 1_024
    private const val MAX_CAPABILITIES = 12
    private val idPattern = Regex("^[a-z][a-z0-9._-]{1,63}$")

    private val definitions = listOf(
        PluginCapabilityDefinition(
            "host.network.request", "宿主网络请求",
            "通过 WaterWidget 提供的网络代理发起请求", "中", true
        ),
        PluginCapabilityDefinition(
            "host.storage.selected.read", "读取用户选择的文件",
            "仅访问用户明确选择并交给宿主的文件", "低", true
        ),
        PluginCapabilityDefinition(
            "host.notifications.local", "本地通知",
            "通过宿主通知接口发送本地通知", "低", true
        ),
        PluginCapabilityDefinition(
            "device.door.unlock", "门禁开锁",
            "涉及现实世界门锁操作，不能由普通插件自行申请授权", "极高", false
        ),
        PluginCapabilityDefinition(
            "account.credentials.read", "读取账户凭据",
            "不得向第三方插件开放账户密码、令牌或登录凭据", "极高", false
        ),
        PluginCapabilityDefinition(
            "payment.execute", "发起支付",
            "支付能力必须由宿主内置业务流程单独实现", "极高", false
        ),
        PluginCapabilityDefinition(
            "sms.send", "发送短信", "短信发送不属于普通插件能力", "高", false
        ),
        PluginCapabilityDefinition(
            "accessibility.control", "无障碍控制",
            "不得由普通插件通过宿主能力协议申请", "极高", false
        ),
        PluginCapabilityDefinition(
            "background.control", "后台操控设备",
            "不得向普通插件开放后台设备控制", "极高", false
        ),
        PluginCapabilityDefinition(
            "files.all.read", "读取全部文件",
            "只允许用户选择的文件，不允许全盘读取", "极高", false
        ),
        PluginCapabilityDefinition(
            "location.precise", "精确位置",
            "精确位置不在普通插件授权范围内", "高", false
        )
    )
    private val byId = definitions.associateBy { it.id }

    fun parse(raw: String?): List<String> {
        if (raw.isNullOrBlank() || raw.length > MAX_DECLARATION_LENGTH) return emptyList()
        return raw.split(',')
            .asSequence()
            .map(String::trim)
            .filter(idPattern::matches)
            .distinct()
            .take(MAX_CAPABILITIES)
            .toList()
    }

    fun definition(id: String): PluginCapabilityDefinition =
        byId[id] ?: PluginCapabilityDefinition(
            id = id.take(64),
            title = "未知能力",
            description = "宿主无法识别此能力，默认禁止授权",
            risk = "未知",
            grantable = false
        )

    fun states(requested: List<String>, granted: Set<String>): List<PluginCapabilityState> =
        requested.map { id ->
            val definition = definition(id)
            PluginCapabilityState(
                id = definition.id,
                title = definition.title,
                description = definition.description,
                risk = definition.risk,
                granted = definition.grantable && id in granted,
                grantable = definition.grantable
            )
        }

    fun signerIdentity(signers: Set<String>): String? {
        if (!PluginImporter.isValidSignerSet(signers)) return null
        val canonical = signers.sorted().joinToString("\n")
        return java.security.MessageDigest.getInstance("SHA-256")
            .digest(canonical.toByteArray(Charsets.UTF_8))
            .joinToString("") { byte -> "%02x".format(byte) }
    }
}
