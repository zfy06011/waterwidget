package com.water.widget.plugin.xiqueer.model

/**
 * 学校。
 *
 * 来自学校列表接口（API-001），字段以实际返回为准。
 * [raw] 保留原始键值，供学校差异排查；解析时不得假设所有学校字段一致。
 */
data class School(
    /** 学校代码（xxdm），登录与后续所有请求都要带 */
    val id: String,
    val name: String,
    val displayName: String? = null,
    /** 该学校开放的功能 ID 集合，来自学校配置或登录响应的 grantmodule */
    val supportedFeatures: Set<String> = emptySet(),
    val configVersion: String? = null,
    /** 学校专属服务地址，登录响应里的 serviceurl 优先于此值 */
    val serviceUrl: String? = null,
    /** 拼音首字母，用于索引栏；服务端未提供时由本地推算 */
    val initial: Char? = null,
    val raw: Map<String, String> = emptyMap()
) {
    /** 用于列表展示的名称，displayName 优先 */
    val label: String get() = displayName?.takeIf { it.isNotBlank() } ?: name
}

/**
 * 登录方式。
 *
 * 不同学校支持的认证方式不同，不能统一写死。
 * 目前已知存在的是账号密码；其余为预留，未经验证不得启用。
 */
enum class AuthMethod {
    /** 学号 + 密码 */
    PASSWORD,

    /** 短信验证码（未验证是否为 2.6.455 的官方路径） */
    SMS,

    /** 学校统一身份认证跳转（未验证） */
    SSO
}

/**
 * 学校配置：登录方式与服务能力。
 */
data class SchoolConfig(
    val schoolId: String,
    val authMethods: Set<AuthMethod>,
    /** 默认服务地址；为空表示必须等登录响应下发 serviceurl */
    val serviceUrl: String? = null,
    val features: Set<String> = emptySet(),
    /** 是否要求先选学校再登录（几乎所有学校都是） */
    val requiresSchoolSelection: Boolean = true
)
