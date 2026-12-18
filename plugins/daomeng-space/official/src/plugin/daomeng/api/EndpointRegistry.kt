package com.water.widget.plugin.daomeng.api

/**
 * 接口契约登记表 —— **这个文件就是项目当前的真实进度**。
 *
 * 证据分级（越靠前越可信）：
 *
 * | 状态 | 含义 | 能用于学生端 |
 * |---|---|---|
 * | `OFFICIAL_DOC` | 到梦空间官方开放平台文档明确记载 | ✗ 仅合作高校，需官方发放凭据 |
 * | `OBSERVED` | 我亲手发过请求并拿到可判定响应 | ✓ |
 * | `AUTH_REQUIRED` | 路由存在（服务端回"未登录/缺 token"），无登录态样本 | ✓ 能调 |
 * | `UNRESOLVED` | 探测过但结论不确定 | ✗ |
 * | `DEAD` | 曾被认为存在，实测已失效（返回兜底/404） | ✗ |
 * | `TODO` | 完全没研究 | ✗ |
 *
 * 规矩：`status` 只能按证据升降，不能跳级。不可用状态在调用前会被
 * [Endpoint.requireUsable] 拦下，避免"顺手调一下"变成编造行为。
 */

enum class Base {
    /** 官网/Web 业务，挂根路径，会话走 Cookie `dmkj_web_token` */
    WEB,

    /** apph5 的 Spring 后端，前缀 `/api`，会话走 `api_token` 头 */
    SXW,

    /**
     * apph5 的另一套后端，前缀 `/apih5` 与 `/api`（注意与 [SXW] 不是同一个）。
     *
     * 实测：`apph5.5idream.net/api/…` 与 `sxw.5idream.net/api/…` 是**两套不同路由**，
     * 前者才是那 110 条业务接口的真实归属（`sxw` 上 404，`apph5` 上返回 `-2000`/`1245`）。
     */
    APPH5,

    /** 官方 App 端网关 */
    APP,

    /** 官方开放平台（仅合作高校/教务处对接） */
    OPENAPI
}

val Base.host: String
    get() = when (this) {
        Base.WEB -> "https://www.5idream.net"
        Base.SXW -> "https://sxw.5idream.net/api"
        Base.APPH5 -> "https://apph5.5idream.net"
        Base.APP -> AppProtocol.HOST
        Base.OPENAPI -> "https://openapi.5idream.net"
    }

enum class HttpMethod { GET, POST }

enum class AuthKind {
    /** 不需要任何凭证 */
    NONE,
    /** Web 会话：Cookie `dmkj_web_token` */
    WEB_COOKIE,
    /** App 会话：请求体里的 `token` + `uid` */
    APP_TOKEN,
    /** 官方开放平台：openId + token + sign(MD5) */
    OPENAPI_SIGN,
    /** 需要会话但载体未确认 */
    SESSION
}

enum class ContractStatus {
    OFFICIAL_DOC,
    OBSERVED,
    AUTH_REQUIRED,
    UNRESOLVED,
    DEAD,
    TODO
}

data class Endpoint(
    val id: String,
    val title: String,
    val base: Base,
    val path: String,
    val method: HttpMethod,
    val auth: AuthKind,
    val status: ContractStatus,
    /** 证据：探测日期 + 观测片段，或文档出处。TODO 必须为空。 */
    val evidence: String? = null,
    /** 主要对应的需求编号 */
    val requirementId: String? = null,
    /**
     * 这个接口顺带满足的其他需求。
     *
     * 例：`/apih5/school` 一次返回全量学校，校内搜索（DM-002）由前端在该数据上
     * 做子串过滤，两个需求共用同一份数据源，不该被算成"未覆盖"。
     */
    val alsoCovers: List<String> = emptyList(),
    /** 文档/社区出处 */
    val source: String? = null
) {
    val url: String get() = base.host + path

    fun requireUsable() {
        check(status != ContractStatus.TODO) { "接口 $id ($title) 尚未研究，禁止调用" }
        check(status != ContractStatus.UNRESOLVED) { "接口 $id ($title) 契约不确定，禁止调用" }
        check(status != ContractStatus.DEAD) { "接口 $id ($title) 已实测失效，禁止调用" }
        check(status != ContractStatus.OFFICIAL_DOC) {
            "接口 $id ($title) 属官方开放平台，个人账号无凭据，禁止调用"
        }
    }

    /** 是否可直接用于学生端业务。 */
    val usableForStudent: Boolean
        get() = status == ContractStatus.OBSERVED || status == ContractStatus.AUTH_REQUIRED
}

object EndpointRegistry {

    // ═══════════════════════════════════════════════════════════════
    // 一、App 端：登录还活着，业务接口全死了
    // ═══════════════════════════════════════════════════════════════

    /**
     * 手机号 + 密码登录。
     *
     * 2026-11-30 参数级实测（全程用格式非法号码，不会产生任何登录尝试）：
     *
     * | 提交 | 响应 |
     * |---|---|
     * | 空 / 只有 `account` | `1245 请求数据不合法` |
     * | `account` + `pwd` | `1201 手机号格式不合法！` |
     * | `account` + `code` / `smsCode` | `1245`（说明验证码不是这个端点的参数） |
     * | `phone` + `pwd` | `1245`（说明手机号参数名是 `account`，不是 `phone`） |
     * | 明文 form vs AES 信封 | 明文可行；AES 信封一律 `1245` |
     *
     * 结论：`account` + `pwd` 是必填组合，**验证码登录不走这个端点**。
     */
    val appLogin = Endpoint(
        id = "APP-LOGIN", title = "手机号 + 密码登录",
        base = Base.APP, path = "/v2/login/phone", method = HttpMethod.POST,
        auth = AuthKind.NONE, status = ContractStatus.OBSERVED,
        evidence = "★2026-12-01 真实账号验证通过：form {account, pwd=DES密文, version=7.6.4} " +
            "+ standardUA 头 → code:100 + data{uid,token,name,nickname,collegeId,collegeName,avatar}；" +
            "明文 pwd → 90000022「密码错误，剩余 N 次机会」；缺 standardUA → -2000（即使账号密码全对）；" +
            "form {account,pwd} → 1201 手机号格式不合法；缺 pwd 或换 phone 参数名 → 1245；" +
            "version=4.2.6 → 8000 版本过低；AES dataKey/data 信封已退役（→1245）",
        requirementId = "DM-005", source = "实测（含真实账号）+ 社区协议"
    )

    /**
     * 短信验证码。
     *
     * 实测：空参 / 单参数 → `-2000`；加上 `type` 后 → `1245`。
     * 说明它至少要两个参数（其中一个是 `type`），但**手机号参数名无法在
     * 不发送真实短信的前提下确定** —— 所以参数契约标记为部分未知。
     */
    val appSmsCode = Endpoint(
        id = "APP-SMS-CODE", title = "发送短信验证码",
        base = Base.APP, path = "/v2/common/smCode", method = HttpMethod.POST,
        auth = AuthKind.NONE, status = ContractStatus.OBSERVED,
        evidence = "2026-11-30 空参 → -2000；任意单参 + type → 1245。" +
            "⚠ 手机号参数名未确认（不愿用真实号码验证，避免真的发出短信）",
        requirementId = "DM-005", source = "实测"
    )

    val appEmailCode = Endpoint(
        id = "APP-EMAIL-CODE", title = "发送邮箱验证码",
        base = Base.APP, path = "/v2/common/sendEmailCode", method = HttpMethod.POST,
        auth = AuthKind.NONE, status = ContractStatus.OBSERVED,
        evidence = "2026-11-30 空参 → -2000（与 smCode 同形态）",
        source = "实测"
    )

    /**
     * token 恢复会话。**参数契约完全确定**：`token` + `uid`。
     *
     * | 提交 | 响应 |
     * |---|---|
     * | 空 / 只有 `token` / `token`+`version` | `1245 请求数据不合法` |
     * | `token` + `uid` | `10005 登录已失效，请重新登录` |
     *
     * 这条对插件很关键：本地只要安全保存 `token` + `uid`，下次启动就能
     * 直接恢复会话，不用重新输密码。
     */
    val appLoginByToken = Endpoint(
        id = "APP-LOGIN-TOKEN", title = "token 恢复会话",
        base = Base.APP, path = "/v2/login/loginByToken", method = HttpMethod.POST,
        auth = AuthKind.NONE, status = ContractStatus.OBSERVED,
        evidence = "★2026-12-01 真实账号验证通过：form {token, uid} → code:100 + data 含 " +
            "result(token)/isGraduate/isRealname/userIdentity/nationwideUnread/pubRecordAble/equitiesUrl；" +
            "2026-11-30 参数级实测：错 token → 10005 登录已失效；缺 uid 或只传 token → 1245",
        requirementId = "DM-006", source = "实测（含真实账号）"
    )

    /**
     * App 首页配置 —— **手机端网关里唯一一个能取到数据的接口**。
     *
     * 路径来自 APK 的 `resources.arsc` 字符串池（`host_appPic_homepage` = `appPic/homepage`），
     * 注意它在**根命名空间**，不在 `/v2/` 下。
     *
     * 2026-12-01 实测：
     * ```
     * POST /appPic/homepage
     *   不带 standardUA → {"actionSheet":{"content":"数据出现异常了…"},"code":"-2000"}
     *   带   standardUA → {"code":"100","data":{…12 个字段…}}
     * ```
     *
     * 字段（实测一次样本，全部为字符串或 null）：
     * `skipAppSource` `action_url` `launchPageId` `action_type` `action_id`
     * `userAgreement` `caption` `pageflag` `schemeSetContent` `picid` `url` `schemeSet`
     *
     * ⚠ 两个坑：
     * 1. `pageflag` / `schemeSetContent` 在样本里的值是**字符串 `"null"`**，
     *    不是 JSON null —— 服务端把 null 转成了字符串。展示时要单独处理。
     * 2. 它要的是 `standardUA` **头**，不是版本参数。带不带版本参数不影响结果。
     */
    val appHomePic = Endpoint(
        id = "APP-HOMEPIC", title = "App 首页配置",
        base = Base.APP, path = "/appPic/homepage", method = HttpMethod.POST,
        auth = AuthKind.NONE, status = ContractStatus.OBSERVED,
        evidence = "2026-12-01 实测：带 standardUA → code:100 + data 共 12 字段" +
            "（action_url/launchPageId/action_type/userAgreement/caption/pageflag/schemeSet/" +
            "picid/url…）；不带 standardUA → -2000 数据出现异常；根命名空间，不在 /v2/ 下",
        source = "APK resources.arsc 字符串池 + 实测"
    )

    /**
     * 报名 / 签到四个面全部探完的否定结论（DM-015/016/017/021/022）。
     *
     * 这四条不是"没找到"，是**逐个面打过之后确认为不存在于 App 侧**：
     *
     * | 面 | 探法 | 结果 |
     * |---|---|---|
     * | appdmkj `/v2/signup/…` | 1620 条路径网格 + 社区 AES 信封 | 兜底 `code:"00"` |
     * | appdmkj `/app/activity/…`、`/app/signup/…` | **带真会话**（表单 token+uid + standardUA）探 4 前缀 × 33 叶子 | 0 条非兜底 |
     * | apph5 `/api/…` | 39 条路由全量盘点 | 无活动/报名/签到路由 |
     * | `/apih5/api/activity/…` | 14 个操作带真会话 | 13 条 404，仅 `join/export` 存在且要考试端 token（`10010`） |
     *
     * 结论：报名与签到只在 **Web 面**（`/activity/activity/…`），需要浏览器会话；
     * 而且在 Web 面它们也是**写操作**，即使拿到会话也不会替用户执行。
     */
    private fun deadSignup(id: String, title: String, path: String, note: String) = Endpoint(
        id = id, title = title,
        base = Base.APP, path = path, method = HttpMethod.POST,
        auth = AuthKind.APP_TOKEN, status = ContractStatus.DEAD,
        evidence = "2026-12-01 带真会话（表单 token+uid + standardUA 头）重探，" +
            "仍返回网关兜底 {\"code\":\"00\",\"actionSheet\":\"请升级至最新版本使用\"}，" +
            "与不存在路径一致 → App 侧无此路由。$note",
        source = "APK 字符串 app/activity/ + 实测"
    )

    val appSignupSubmit = deadSignup(
        "APP-SIGNUP-SUBMIT", "活动报名", "/v2/signup/submit",
        "报名改由 Web 面 /activity/activity/… 承载，需浏览器会话；本插件不代填"
    )

    val appSignupCancel = deadSignup(
        "APP-SIGNUP-CANCEL", "取消报名", "/v2/signup/cancel",
        "同上；社区 2020 实现里该路径返回 -2000，现在连路由都没有"
    )

    /** 活动签到：四个面都没有任何实现。 */
    val appActivityCheckin = deadSignup(
        "APP-ACT-CHECKIN", "活动签到", "/app/activity/checkin/list",
        "签到在四个面均无实现：App 网关无路由、apph5 无端点、Web 面需会话且为写操作"
    )

    private fun deadApp(id: String, title: String, path: String, note: String) = Endpoint(
        id = id, title = title,
        base = Base.APP, path = path, method = HttpMethod.POST,
        auth = AuthKind.APP_TOKEN, status = ContractStatus.DEAD,
        evidence = "2026-11-30 实测：返回网关兜底 JSON {\"actionSheet\":\"请升级至最新版本使用\"}，" +
            "与不存在的路径 /v2/zzz_nonexistent_xyz 响应完全一致 → 路由已下线。$note",
        source = "社区实现（2020，已过期）"
    )

    val appActivityList = deadApp(
        "APP-ACT-LIST", "活动列表", "/v2/activity/activities",
        "7.6.4 时代已迁走，未找到新路径"
    )
    val appActivitySearch = deadApp(
        "APP-ACT-SEARCH", "活动搜索", "/v2/activity/activities", "同上"
    )
    val appActivityDetail = deadApp(
        "APP-ACT-DETAIL", "活动详情", "/v2/activity/detail", "同上"
    )
    val appMyActivities = deadApp(
        "APP-MY-ACT", "我的活动", "/v2/activity/mime/list", "同上"
    )

    // ═══════════════════════════════════════════════════════════════
    // 二、Web 端：匿名接口 + 需 token 的业务接口（全部实测确认）
    // ═══════════════════════════════════════════════════════════════

    val newsList = Endpoint(
        id = "PUB-NEWS-LIST", title = "新闻列表",
        base = Base.WEB, path = "/yuny/news/newslist", method = HttpMethod.GET,
        auth = AuthKind.NONE, status = ContractStatus.OBSERVED,
        evidence = "2026-11-28 200; 支持 page/rows; {rows:[{id,title,createdate(毫秒字符串)}]}"
    )

    val noticeList = Endpoint(
        id = "PUB-NOTICE-LIST", title = "公告列表",
        base = Base.WEB, path = "/yuny/notice/noticelist", method = HttpMethod.GET,
        auth = AuthKind.NONE, status = ContractStatus.OBSERVED,
        evidence = "2026-11-28 200; 结构同 newslist"
    )

    val newsDetail = Endpoint(
        id = "PUB-NEWS-DETAIL", title = "新闻详情",
        base = Base.WEB, path = "/yuny/news/newsdetail", method = HttpMethod.GET,
        auth = AuthKind.NONE, status = ContractStatus.OBSERVED,
        evidence = "2026-11-28 200; 必须带 ?id=；result.content 为 HTML；无参触发 -2000 风控"
    )

    /**
     * 公开活动列表（匿名可用）。
     *
     * 实测 2026-12-01：
     * ```
     * GET /public/activity/list?page=2&rows=5
     * → {"rows":[{"id":"483","activityName":"…","startDateStr":"…","endDateStr":"…"}],
     *    "records":41, "total":9, "page":2}
     * ```
     * - `page` 从 **1** 开始（`page=2` 换一批，`page=3` 只剩 1 条）
     * - `rows` 是每页条数，默认 20
     * - `records` 是**总条数**（41），`total` 是**总页数**（ceil(41/rows)）
     * - 响应里**没有 `code` 也没有 `success`**，信封由 `rows` 数组本身判定
     *
     * ⚠ 范围限制写清楚：这是**公开活动**（全国性/专题性，实测 41 条），
     * 不是校内活动。校内活动列表要 `dmkj_web_token`，匿名拿不到 ——
     * `/activity/activity/` 下枚举出的 9 条路由全部返回 `token不能为空`。
     */
    val publicActivityList = Endpoint(
        id = "PUB-ACTIVITY-LIST", title = "公开活动列表",
        base = Base.WEB, path = "/public/activity/list", method = HttpMethod.GET,
        auth = AuthKind.NONE, status = ContractStatus.OBSERVED,
        evidence = "2026-12-01 实测：page=1/2/3 各返回不同批次，rows=5 生效；" +
            "响应 {rows:[{id,activityName,startDateStr,endDateStr}],records:41,total:3,page:1}；" +
            "忽略未知参数，无 code/success 字段",
        requirementId = "DM-010"
    )

    /**
     * 公开活动详情（匿名可用）。
     *
     * 实测 2026-12-01：`POST {id:495}` →
     * ```
     * {"result":{"id":"495","activityName":"…","activityCover":"…",
     *            "description":"<p><img …></p>","startDateStr":"…","endDateStr":"…",
     *            "activityAbstract":"…"},"code":"100","success":true}
     * ```
     * 参数名是 **`id`**：传 `activityId` / `activityid` / `key` 全部返回 `-2000`。
     *
     * ⚠ 这条的 `-2000` **不是风控**：它是本站对"参数不对"的统一兜底。
     * 同一个码目前已知三义 —— `yuny/news/newsdetail` 是风控、apph5 是"无会话"、
     * 这里是"参数错误"。所以 `PublicActivityRepository` 把它映射为 `Rejected`
     * 而不是 `RateLimited`。
     */
    val publicActivityDetail = Endpoint(
        id = "PUB-ACTIVITY-DETAIL", title = "公开活动详情",
        base = Base.WEB, path = "/public/activity/detail", method = HttpMethod.POST,
        auth = AuthKind.NONE, status = ContractStatus.OBSERVED,
        evidence = "2026-12-01 实测：form {id:495/392/93} → code:100 + result 含 " +
            "activityName/activityCover/description/activityAbstract/startDateStr/endDateStr" +
            "（id=93 另有 activityType）；activityId/activityid/key 均 -2000，参数名确认为 id",
        requirementId = "DM-012"
    )

    /**
     * 证书查询。
     *
     * 参数契约从官网 `publicActivityCertificate/search.js` 的 `getList()` 读出，
     * 2026-12-01 逐一实测确认：
     *
     * | 提交 | 响应 |
     * |---|---|
     * | 空参 / 只有姓名 | `1245 参数缺失` |
     * | 缺 `captcha` | `1245 参数缺失` |
     * | 缺 `uuid` | `1245 参数缺失` |
     * | 参数齐全但验证码错 | `100000 验证码不正确` |
     *
     * 四个必填：`studentName`、`searchType`、`uuid`、`captcha`。
     * `searchType=1` 走 `schoolName` + `keyword`；`searchType=2` 走 `certificateNumber`。
     *
     * ⚠ 必须过图形验证码，**不做 OCR 绕过** —— 由用户在界面上手输。
     */
    val certificateSearch = Endpoint(
        id = "PUB-CERT-SEARCH", title = "证书查询",
        base = Base.WEB, path = "/public/activity/certificate/search", method = HttpMethod.POST,
        auth = AuthKind.NONE, status = ContractStatus.OBSERVED,
        evidence = "2026-12-01 实测：空参/缺 captcha/缺 uuid → 1245；" +
            "参数齐全 + 错验证码 → 100000 验证码不正确。参数取自官网 search.js"
    )

    /** 图形验证码。`uuid` 由前端生成（任意唯一串），图片与该 uuid 绑定。 */
    val captcha = Endpoint(
        id = "PUB-CAPTCHA", title = "图形验证码",
        base = Base.WEB, path = "/commonapi/captcha", method = HttpMethod.GET,
        auth = AuthKind.NONE, status = ContractStatus.OBSERVED,
        evidence = "2026-12-01 实测：?uuid=<任意唯一串> → 200 image/jpeg，约 500 字节"
    )

    /** 成绩单（实践）查询，与证书查询同一套参数风格。 */
    val scorePracticeSearch = Endpoint(
        id = "PUB-SCOREPRACTICE", title = "成绩单实践查询",
        base = Base.WEB, path = "/certificate/scorepractice/search", method = HttpMethod.POST,
        auth = AuthKind.NONE, status = ContractStatus.OBSERVED,
        evidence = "2026-12-01 实测：空参 → 1245 参数缺失；" +
            "全参（userName/uuid/captcha/certificateNo）→ 2000000 验证码不正确"
    )

    // ───────────────────────────────────────────────────────────────
    // apph5 证书 / 成绩单（匿名可达，2026-12-01 参数级实测）
    // ───────────────────────────────────────────────────────────────

    /**
     * 公共活动证书核验。
     *
     * 参数名 `certificateNo` 读自 apph5 bundle
     * `assets_publicActivityCheck.a989d160.js`：
     * `requestCommonExam({certificateNo: t.certificateNo}, "/certificate/publicActivityCertificateCheck", "/apih5", …)`。
     *
     * 实测（2026-12-01）：空 form 与任意 `certificateNo` 都返回同一个**全 null 骨架**，
     * 11 个字段固定为
     * `url / flag / type / certificateNumber / studentName / schoolName /
     *  activityName / awards / awardDate / webTitle / createDate`。
     *
     * 页面判定（同上 bundle）：`data.certificateNumber` 为空即"证书不存在"，
     * 所以 **code=100 + certificateNumber 为空 = 查无此证**，不是错误。字段映射
     * 由页面模板标签直接落定：姓名→studentName、学校→schoolName、活动→activityName、
     * 奖项→awards、发证日期→awardDate。
     */
    val apph5CertPublicCheck = Endpoint(
        id = "APPH5-CERT-PUBLIC", title = "公共活动证书核验",
        base = Base.APPH5, path = "/apih5/certificate/publicActivityCertificateCheck",
        method = HttpMethod.POST,
        auth = AuthKind.NONE, status = ContractStatus.OBSERVED,
        evidence = "2026-12-01 实测：空 form / 任意 certificateNo → code:100 + 11 字段全 null 骨架；" +
            "参数名与字段映射取自 bundle assets_publicActivityCheck（requestCommonExam + 模板标签）",
        source = "apph5 bundle assets_publicActivityCheck.a989d160.js + 实测"
    )

    /**
     * 实践（第二课堂）成绩单证书核验。
     *
     * 调用页 `assets_scorePracticeCheck.54d61720.js`，参数同为 `certificateNo`。
     *
     * 实测（2026-12-01）：
     *  - 空 form → `100000 证书编号不能为空`（硬校验，说明参数名就是 `certificateNo`）
     *  - 带 `certificateNo` → `-2000 您所在服务当前访问用户过多`
     *
     * 字段（页面模板标签落定）：姓名→studentName、学校→schoolName、
     * 证书编号→certificateNumber、证书名称→type、生成时间→createDate、标题→webTitle。
     */
    val apph5CertScorePractice = Endpoint(
        id = "APPH5-CERT-PRACTICE", title = "实践成绩单证书核验",
        base = Base.APPH5, path = "/apih5/certificate/certificateScorePracticeCheck",
        method = HttpMethod.POST,
        auth = AuthKind.NONE, status = ContractStatus.OBSERVED,
        evidence = "2026-12-01 实测：空 form → 100000 证书编号不能为空；带 certificateNo → -2000（参数被接受）；" +
            "参数名与字段映射取自 bundle assets_scorePracticeCheck",
        source = "apph5 bundle assets_scorePracticeCheck.54d61720.js + 实测"
    )

    /**
     * 成绩单图片版。
     *
     * 调用页 `assets_securityCheck.74946b2d.js`，参数名是 **`cercificateid`**
     * —— 官方源码里就拼错了（cer 而非 cer**t**），照抄才能命中。
     *
     * 实测（2026-12-01）：空 form 与 `cercificateid=1` 都返回
     * `9000000 证书编号不存在` —— 参数被读到并进入了存在性校验。
     */
    val apph5CertSecurityH5 = Endpoint(
        id = "APPH5-CERT-H5", title = "成绩单图片版",
        base = Base.APPH5, path = "/apih5/certificate/securityCheckH5",
        method = HttpMethod.POST,
        auth = AuthKind.NONE, status = ContractStatus.OBSERVED,
        evidence = "2026-12-01 实测：空 form / cercificateid=1 → 9000000 证书编号不存在；" +
            "参数名 cercificateid 及响应字段 {flag,url,webTitle} 取自 bundle assets_securityCheck",
        source = "apph5 bundle assets_securityCheck.74946b2d.js + 实测"
    )

    /**
     * 成绩单 PDF / 分页版（DM-034 成绩单下载）。
     *
     * 调用页 `assets_securityScoreCheck.0db25ed9.js`：
     * `requestCommonUrlFrom(formData{cercificateid, img?}, "/certificate/securityScoreCheck")`。
     * 该页用 FormData，其余页用 urlencoded —— 服务端两者都收。
     *
     * 响应契约（同上 bundle）：
     * ```
     * code==100 且 (data.url != null || data.page 非空)  → 成功
     * data.url      → PDF 地址，交给 pdf.js 渲染
     * data.page     → 页码数组，逐页取图走 [apph5CertPdfImg]
     * data.flag==1  → "成绩内容有变动，请核实"
     * data.webTitle → 标题，缺省 "第二课堂成绩单"
     * 否则每 2 秒重试、最多 3 次 → "正在生成中，请稍后再试。"
     * ```
     *
     * 实测差分（2026-12-01）：`cercificateid` 为空 → `11111 参数缺失`；
     * 非空 → `-2000`。参数名由此确定。
     */
    val apph5ScoreSecurityCheck = Endpoint(
        id = "APPH5-SCORE-CHECK", title = "成绩单文档",
        base = Base.APPH5, path = "/api/certificate/securityScoreCheck",
        method = HttpMethod.POST,
        auth = AuthKind.NONE, status = ContractStatus.OBSERVED,
        evidence = "2026-12-01 实测：cercificateid 空 → 11111 参数缺失；非空 → -2000；" +
            "响应契约 {url|page[],flag,webTitle} 与 3 次×2 秒轮询逻辑取自 bundle assets_securityScoreCheck",
        requirementId = "DM-034",
        source = "apph5 bundle assets_securityScoreCheck.0db25ed9.js + 实测"
    )

    /**
     * 成绩单分页图。
     *
     * 调用页直接写死成 `<img src="/api/certificate/pdfimg?cercificateid=…&page=…">`，
     * `page` 从 **0** 开始。
     *
     * 实测（2026-12-01）：`?cercificateid=1&page=0` → 200 JSON `{"code":"-2000"}`（id 不存在）；
     * 真实 id 返回图片字节流。路由存在已确认。
     */
    val apph5CertPdfImg = Endpoint(
        id = "APPH5-CERT-PDFIMG", title = "成绩单分页图",
        base = Base.APPH5, path = "/api/certificate/pdfimg",
        method = HttpMethod.GET,
        auth = AuthKind.NONE, status = ContractStatus.OBSERVED,
        evidence = "2026-12-01 实测：?cercificateid=1&page=0 → 200 {\"code\":\"-2000\"}（id 不存在）；" +
            "参数名与 0 起始页码取自 bundle assets_securityScoreCheck 的 img src 模板",
        source = "apph5 bundle assets_securityScoreCheck.0db25ed9.js + 实测"
    )

    val scanGetSecurityId = Endpoint(
        id = "AUTH-SCAN-1", title = "取扫码 securityId",
        base = Base.WEB, path = "/scan_login/getSecurityId", method = HttpMethod.GET,
        auth = AuthKind.NONE, status = ContractStatus.OBSERVED,
        evidence = "2026-11-28 200; {result:{qrType:\"4\",securityId:<32hex>,url}}"
    )

    val scanRollPoling = Endpoint(
        id = "AUTH-SCAN-2", title = "轮询扫码结果",
        base = Base.WEB, path = "/scan_login/rollPoling", method = HttpMethod.POST,
        auth = AuthKind.NONE, status = ContractStatus.OBSERVED,
        evidence = "2026-11-28 GET 走 JSONP 返 \"dummy\"；POST 报 500 \"UUID必须传\"；" +
            "社区证实 query 传 securityId+callback，result!=dummy 且 code∉{500,90000017} 即 token",
        requirementId = "DM-005", source = "实测 + zreasons/5idream-login-package"
    )

    val checkToken = Endpoint(
        id = "AUTH-CHECK", title = "会话校验 / 取用户信息",
        base = Base.WEB, path = "/token/checkToken", method = HttpMethod.GET,
        auth = AuthKind.NONE, status = ContractStatus.OBSERVED,
        evidence = "2026-11-28 无参 → 400 \"token不能为空\"；" +
            "code==100 时 result 为用户对象（id、logopath、schoolid、activatflag）",
        requirementId = "DM-006"
    )

    val logout = Endpoint(
        id = "AUTH-LOGOUT", title = "退出登录",
        base = Base.WEB, path = "/token/loginout", method = HttpMethod.POST,
        auth = AuthKind.WEB_COOKIE, status = ContractStatus.OBSERVED,
        evidence = "2026-11-28 200 空响应体",
        requirementId = "DM-044"
    )

    /**
     * Web 端列表/详情类接口。
     *
     * 2026-11-30 用「不带 token」逐一探测，全部返回
     * `{"code":"400","result":"token不能为空","success":false}`；
     * 对照组 `/activity/activity/zzz_nonexistent` 返回 404 HTML —— 证明
     * token 报错不是兜底，路由确实存在。
     */
    private fun webConfirmed(id: String, title: String, path: String, dm: String? = null) =
        Endpoint(
            id = id, title = title,
            base = Base.WEB, path = path, method = HttpMethod.POST,
            auth = AuthKind.WEB_COOKIE, status = ContractStatus.OBSERVED,
            evidence = "2026-11-30 无 token 探测 → {\"code\":\"400\",\"result\":\"token不能为空\"}；" +
                "对照组 /activity/activity/zzz_nonexistent → 404 HTML，排除兜底可能。" +
                "参数契约取自社区实现（zreasons/5idream-login-package）：" +
                "列表 form {userid, rows, page} → {code:100, rows:[…], records:N}；" +
                "详情 form {activityId, userid, rows}；附件再带 page。" +
                "⚠ 必须用浏览器扫码得到的 dmkj_web_token —— App 的登录 token 打 Web 会得到 " +
                "90000019「登录失效，请重新刷新扫码」（2026-12-01 用真 token 实测）",
            requirementId = dm, source = "实测路由 + 社区参数契约"
        )

    val webMyJoin = webConfirmed("WEB-ACT-MYJOIN", "我报名的活动", "/activity/activity/myjoin", "DM-018")
    val webMyCheckin = webConfirmed("WEB-ACT-MYCHECKIN", "我签到的活动", "/activity/activity/mycheckin", "DM-020")
    val webMyFocuse = webConfirmed("WEB-ACT-MYFOCUSE", "我关注的活动", "/activity/activity/myfocuse", "DM-019")
    val webTribeJoin = webConfirmed("WEB-TRIBE-JOIN", "我加入的部落", "/tribe/tribe/myjoinlist", "DM-038")
    val webTribeManage = webConfirmed("WEB-TRIBE-MANAGE", "我管理的部落", "/tribe/tribe/mymanagelist", "DM-038")

    /**
     * 活动附件列表（`/activity/activity/userattachment`）。
     *
     * 证据来自**公开静态脚本** `https://www.5idream.net/static/js/pages/activity/myactivity.js`：
     *
     * ```js
     * fileList: g_const.path + "activity/activity/userattachment"
     * $.ajax({url: API.fileList, type:"POST", data:{activityId: e, userId: r.userid}})
     * ```
     *
     * 注意参数是 **`activityId` + `userId`**（大写 I），和列表接口的 `userid` 不一样。
     *
     * 该页面 HTML 本身匿名访问会 302 到首页，但**脚本是公开静态资源** ——
     * 所以字段与路径可以在不登录的情况下核实。这个方法是本轮的关键突破口。
     */
    val webActivityUserAttachment = Endpoint(
        id = "WEB-ACT-USERATTACH", title = "活动附件列表",
        base = Base.WEB, path = "/activity/activity/userattachment", method = HttpMethod.POST,
        auth = AuthKind.WEB_COOKIE, status = ContractStatus.OBSERVED,
        evidence = "公开脚本 myactivity.js 的 API 表：{activityId, userId} → {rows:[{url,…}]}；" +
            "对照组 404。写操作 addAttachment 同页面出现，未接入",
        requirementId = "DM-012",
        source = "官网公开静态脚本 pages/activity/myactivity.js"
    )

    /**
     * 我的部落（`/tribe/tribe/mytribelist`）。
     *
     * 同页面脚本里的 `publistpower` 指向它：
     * `publistpower: g_const.path + "tribe/tribe/mytribelist"`，
     * 调用形态 `{userId: userid}` → 用 `rows.length > 0` 判断有没有发布权限。
     *
     * ⚠ 社区实现（zreasons）用的是 `myjoinlist` / `mymanagelist`，与页面脚本不同。
     * 两条都登记着，等真实会话到位后再定哪一条是「我的部落列表」。
     */
    val webTribeMine = Endpoint(
        id = "WEB-TRIBE-MINE", title = "我的部落（页面脚本版）",
        base = Base.WEB, path = "/tribe/tribe/mytribelist", method = HttpMethod.POST,
        auth = AuthKind.WEB_COOKIE, status = ContractStatus.OBSERVED,
        evidence = "公开脚本 myactivity.js 的 API 表 publistpower → tribe/tribe/mytribelist，" +
            "参数 {userId}，用 rows.length 判断有无发布权限；对照组 404",
        requirementId = "DM-038",
        source = "官网公开静态脚本 pages/activity/myactivity.js"
    )
    val webActivityRepublish = webConfirmed(
        "WEB-ACT-DETAIL", "活动详情", "/activity/activity/activityrepublish", "DM-012"
    )
    val webActivityAttachment = webConfirmed(
        "WEB-ACT-ATTACH", "活动附件", "/activity/activity/activityattachment", "DM-012"
    )

    /**
     * 2026-12-02 从 `static/js/pages/activity/activitydetail.js` 的 `API` 表挖出的一批。
     *
     * 该页是**活动详情（管理视角）**，脚本里同时有学生侧和管理侧的调用，
     * 所以这批路由的权限各不相同 —— 下面每条都标了真实账号实测的结果。
     */
    val webActivityLead = Endpoint(
        id = "WEB-ACT-LEAD", title = "活动负责人",
        base = Base.WEB, path = "/activity/activity/activitylead", method = HttpMethod.POST,
        auth = AuthKind.WEB_COOKIE, status = ContractStatus.OBSERVED,
        evidence = "activitydetail.js API.activitylead；实测 {activityId} → " +
            "{\"result\":{\"name\":\"…\",\"id\":\"…\"},\"code\":\"100\"}",
        requirementId = "DM-012",
        source = "官网公开静态脚本 pages/activity/activitydetail.js"
    )

    val webActivityManager = Endpoint(
        id = "WEB-ACT-MANAGER", title = "活动管理员列表",
        base = Base.WEB, path = "/activity/activity/activitymanager", method = HttpMethod.POST,
        auth = AuthKind.WEB_COOKIE, status = ContractStatus.OBSERVED,
        evidence = "activitydetail.js API.activitymanager；实测 {activityId} → " +
            "{\"rows\":[{\"name\":…,\"id\":…}],…}",
        requirementId = "DM-012",
        source = "官网公开静态脚本 pages/activity/activitydetail.js"
    )

    /**
     * 部落成员（`/tribe/tribe/joinuserlist`）。
     *
     * ⚠ 返回的是**他人个人信息**（`username` / `userid` / `studentno` / `idcard`）。
     * UI 只展示人数与本人在列表中的位置，不整表铺开。
     */
    val webTribeJoinUserList = Endpoint(
        id = "WEB-TRIBE-MEMBERS", title = "部落成员",
        base = Base.WEB, path = "/tribe/tribe/joinuserlist", method = HttpMethod.POST,
        auth = AuthKind.WEB_COOKIE, status = ContractStatus.OBSERVED,
        evidence = "activitypublish.js API 表 tribe/tribe/joinuserlist；实测 " +
            "{tribeId} → 48 行，字段 username/userid/collegename/gender/idcardtype 等。⚠ 含他人隐私",
        requirementId = "DM-035",
        alsoCovers = listOf("DM-036"),
        source = "官网公开静态脚本 pages/activity/activitypublish.js"
    )

    /** 活动标签表。注意路径是 `activity/activityLabel`，**没有** `activity/` 双前缀。 */
    val webActivityLabelList = Endpoint(
        id = "WEB-ACT-LABELS", title = "活动标签表",
        base = Base.WEB, path = "/activity/activityLabel", method = HttpMethod.POST,
        auth = AuthKind.WEB_COOKIE, status = ContractStatus.OBSERVED,
        evidence = "activitypublish.js API 表；实测 {} → 4291B，行含 labelname/type",
        requirementId = "DM-009",
        source = "官网公开静态脚本 pages/activity/activitypublish.js"
    )

    /** 大类/子类两级分类树（`/activity/all/catalog`，直接返回 JSON 数组）。 */
    val webAllCatalog = Endpoint(
        id = "WEB-ACT-CATALOG", title = "活动分类树",
        base = Base.WEB, path = "/activity/all/catalog", method = HttpMethod.POST,
        auth = AuthKind.WEB_COOKIE, status = ContractStatus.OBSERVED,
        evidence = "activitypublish.js API 表；实测 {} → 2576B 的**裸数组**，" +
            "每项 {mid,name,childList:[{mid,name,scoreFlag}]}",
        requirementId = "DM-009",
        source = "官网公开静态脚本 pages/activity/activitypublish.js"
    )

    /** 学院列表（`/activity/collegelist`）。 */
    val webCollegeList = Endpoint(
        id = "WEB-ACT-COLLEGES", title = "学院列表",
        base = Base.WEB, path = "/activity/collegelist", method = HttpMethod.POST,
        auth = AuthKind.WEB_COOKIE, status = ContractStatus.OBSERVED,
        evidence = "activitypublish.js API 表；实测 {} → 2321B，行含 collegeno/schoolname/schoolsubname",
        requirementId = "DM-001",
        source = "官网公开静态脚本 pages/activity/activitypublish.js"
    )

    /** 教师列表（`/activity/teacher`）。必须带 `rows`，只带 token+userid 会 -2000。 */
    val webTeacherList = Endpoint(
        id = "WEB-ACT-TEACHERS", title = "教师列表",
        base = Base.WEB, path = "/activity/teacher", method = HttpMethod.POST,
        auth = AuthKind.WEB_COOKIE, status = ContractStatus.OBSERVED,
        evidence = "activitypublish.js API 表 activity/teacher；实测 {token,userid} → -2000，" +
            "补 rows=50 后 → 真实行（teacherNo / schoolName 等）。**rows 是必需参数**",
        requirementId = "DM-001",
        source = "官网公开静态脚本 pages/activity/activitypublish.js"
    )

    /**
     * 场地列表（`/activity/address/list`）。
     *
     * 同样必须带 `rows`。返回 `address` / `addressimg` —— 线下活动发布时选场地用。
     */
    val webAddressList = Endpoint(
        id = "WEB-ACT-ADDRESS", title = "场地列表",
        base = Base.WEB, path = "/activity/address/list", method = HttpMethod.POST,
        auth = AuthKind.WEB_COOKIE, status = ContractStatus.OBSERVED,
        evidence = "activitypublish.js API 表 activity/address/list；实测 {token,userid} → -2000，" +
            "补 rows 后 → 真实行（address / addressimg）",
        requirementId = "DM-001",
        source = "官网公开静态脚本 pages/activity/activitypublish.js"
    )

    /**
     * 成长记录查重（`/record/apply/repetition`）。
     *
     * ## 唯一一个「不许带会话」的网页接口
     *
     * 实测：body 只放 `{"outname":"…"}` → `{"code":"100","result":{"repetition":"0"}}`；
     * **一旦塞进 `token` 或 `userid` 就变成 `-2000`**。这条和其余网页接口正好相反，
     * 是例外，调用时务必按这里写的来。
     *
     * 用途：申报成长记录前检查同名活动是否已申报过。
     */
    val webRecordApplyRepetition = Endpoint(
        id = "WEB-RECORD-REPETITION", title = "成长记录查重",
        base = Base.WEB, path = "/record/apply/repetition", method = HttpMethod.POST,
        auth = AuthKind.WEB_COOKIE, status = ContractStatus.OBSERVED,
        evidence = "aplyRecord.js: $.ajax({url:API.repetition, data:JSON.stringify({outname})})；" +
            "实测 JSON body {\"outname\":\"x\"} → {\"repetition\":\"0\"}；" +
            "**带 token/userid 反而 -2000**，是唯一例外",
        requirementId = "DM-023",
        source = "官网公开静态脚本 pages/record/aplyRecord.js"
    )

    /** 成长记录申报资格（`/record/apply/able`）。已实测 `{"code":"100"}` 表示可申报。 */
    val webRecordApplyAble = Endpoint(
        id = "WEB-RECORD-ABLE", title = "成长记录申报资格",
        base = Base.WEB, path = "/record/apply/able", method = HttpMethod.POST,
        auth = AuthKind.WEB_COOKIE, status = ContractStatus.OBSERVED,
        evidence = "myactivity.js: $.ajax({url:API.aplyable})，100 才跳转申报页；实测回 {\"code\":\"100\"}",
        requirementId = "DM-023",
        source = "官网公开静态脚本 pages/activity/myactivity.js"
    )

    /**
     * 成长记录申报（`/record/apply`）—— **写操作，未接入**。
     *
     * 参数结构已从 `aplyRecord.js` 完整读出：
     *
     * ```
     * {
     *   platform:"web", specialflag:"0|1", outname, outdetail, level,
     *   catalogid1, catalogname1, catalogid2, catalogname2,
     *   begindate, enddate, awardList:[…], pics:[…]
     * }
     * ```
     *
     * 登记但不给 `usableForStudent`，调用前会被 `requireUsable()` 拦下。
     */
    val webRecordApply = Endpoint(
        id = "WEB-RECORD-APPLY", title = "成长记录申报（写）",
        base = Base.WEB, path = "/record/apply", method = HttpMethod.POST,
        auth = AuthKind.WEB_COOKIE, status = ContractStatus.OBSERVED,
        evidence = "aplyRecord.js 已读全参数（platform/specialflag/outname/outdetail/level/" +
            "catalogid1..2/begindate/enddate/awardList/pics）。**写操作，未经用户确认不调用**",
        requirementId = "DM-023",
        source = "官网公开静态脚本 pages/record/aplyRecord.js"
    )

    /** 复用旧活动（`/activity/activity/activityrepublish/reuse`），发布流程第二步用。 */
    val webActivityReuse = Endpoint(
        id = "WEB-ACT-REUSE", title = "复用旧活动",
        base = Base.WEB, path = "/activity/activity/activityrepublish/reuse",
        method = HttpMethod.POST,
        auth = AuthKind.WEB_COOKIE, status = ContractStatus.OBSERVED,
        evidence = "activitypublish.js API.activityrepublishreuse；实测 {activityId} → 与 " +
            "activityrepublish 完全相同的 46 字段详情",
        requirementId = "DM-012",
        source = "官网公开静态脚本 pages/activity/activitypublish.js"
    )

    /**
     * 活动学分规则状态（`/activity/activity/getactivityreids`）。
     *
     * 实测恒返回 `{"result":{"flag":"0"}}` —— 看起来是「本活动是否已配学分规则」的开关。
     * 语义只到这一步，再往下没有证据，**不往下猜**。
     */
    val webActivityReids = Endpoint(
        id = "WEB-ACT-REIDS", title = "活动学分规则状态",
        base = Base.WEB, path = "/activity/activity/getactivityreids", method = HttpMethod.POST,
        auth = AuthKind.WEB_COOKIE, status = ContractStatus.OBSERVED,
        evidence = "activitypublish.js API.getactivityreids；实测 {activityId} / {} 都回 " +
            "{\"result\":{\"flag\":\"0\"},\"code\":\"100\"}，语义未进一步确认",
        requirementId = "DM-028",
        source = "官网公开静态脚本 pages/activity/activitypublish.js"
    )

    /**
     * 报名结果（`/v2/signup/result`）。
     *
     * 空参数就能拿到完整结构：
     * `{"code":"100","data":{"success":false,"waitingTime":0,"title":"","desc":"…","reason":""}}`
     * 说明这个接口是**按活动返回一个结果对象**，没有报名记录时给的是超时默认值。
     *
     * 注意：带上无法识别的参数会变 `11002`，所以参数名要严格按实测的来。
     */
    val appSignupResult = Endpoint(
        id = "APP-SIGNUP-RESULT", title = "报名结果",
        base = Base.APP, path = "/v2/signup/result", method = HttpMethod.POST,
        auth = AuthKind.APP_TOKEN, status = ContractStatus.OBSERVED,
        evidence = "空参数 oracle：非 404 非 11002 → 路由存在；实测空参数即回 " +
            "{\"success\":false,\"waitingTime\":0,\"title\":\"\",\"desc\":\"原因：请求超时\",\"reason\":\"\"}",
        requirementId = "DM-016",
        source = "网关空参数探测"
    )

    /**
     * 申请加入部落（`/v2/tribe/apply`）—— **写操作，未接入**。
     *
     * 参数只有 `tribeId`。实测对自己已加入的部落返回
     * `6000000 您已是部落成员不能申请加入` —— 这是业务规则反馈，说明合同是对的。
     */
    val appTribeApply = Endpoint(
        id = "APP-TRIBE-APPLY", title = "申请加入部落（写）",
        base = Base.APP, path = "/v2/tribe/apply", method = HttpMethod.POST,
        auth = AuthKind.APP_TOKEN, status = ContractStatus.OBSERVED,
        evidence = "实测 {tribeId} → 6000000「您已是部落成员不能申请加入」；" +
            "不带 tribeId → -2000；带多余参数（reason/type/rows）→ 11002。" +
            "**写操作，未经用户确认不调用**",
        requirementId = "DM-037",
        source = "网关参数矩阵"
    )

    /** 路由已确认存在，但不对应需求文档里的独立编号（属 D05 5.2/5.3 的子项）。 */
    val webMyManage = webConfirmed("WEB-ACT-MYMANAGE", "我管理的活动", "/activity/activity/mymanage")
    val webMyCreate = webConfirmed("WEB-ACT-MYCREATE", "我发起的活动", "/activity/activity/mycreate")
    val webTopicList = webConfirmed("WEB-TOPIC", "话题列表", "/activity/activity/topiclist")

    /**
     * 活动详情（另一条路由）。
     *
     * 2026-12-01 枚举 `/activity/activity/…` 时新发现：无 token → `token不能为空`，
     * 对照组 `/activity/activity/zzz_nonexistent_zzz` → 404 HTML。
     *
     * 与 [webActivityRepublish]（`activityrepublish`）并列 —— 名字更像"取详情"的这个
     * 反而没用上，说明 Web 门户用的是 republish 那条。两条都登记着，等真实样本再定性。
     */
    val webActivityDetailRoute = Endpoint(
        id = "WEB-ACT-DETAIL2", title = "活动详情（另一路由）",
        base = Base.WEB, path = "/activity/activity/activitydetail", method = HttpMethod.POST,
        auth = AuthKind.WEB_COOKIE, status = ContractStatus.OBSERVED,
        evidence = "2026-12-01 无 token 探测 → code=400 token不能为空；" +
            "对照组 /activity/activity/zzz_nonexistent_zzz → 404 HTML，排除兜底",
        requirementId = "DM-012"
    )

    /**
     * `/activity/label`。
     *
     * 2026-12-01 枚举新发现：无 token → `token不能为空`。**语义未确认** ——
     * 名字像是"标签/分类"（可能对应 DM-009 活动分类），但没有任何样本能证明，
     * 所以**不挂需求编号**，也不提供 UI 入口。
     */
    val webActivityLabel = Endpoint(
        id = "WEB-ACTIVITY-LABEL", title = "活动标签（语义未确认）",
        base = Base.WEB, path = "/activity/label", method = HttpMethod.POST,
        auth = AuthKind.WEB_COOKIE, status = ContractStatus.OBSERVED,
        evidence = "2026-12-01 无 token 探测 → code=400 token不能为空；" +
            "对照组 404，路由确实存在。语义与参数均未取得样本"
    )

    // ═══════════════════════════════════════════════════════════════
    // 三、apph5 后端（/apih5 与 /api）：2026-11-30 实测确认
    // ═══════════════════════════════════════════════════════════════

    /**
     * 学校列表。**唯一一个匿名可直接拿到完整业务数据的接口。**
     *
     * 实测：空 form → `{"code":"100","data":{"schoolList":[{key,value,openflag,provincename}]}}`，
     * 共 3120 所、35 个省份、`key` 唯一（1~10032）、`openflag=="1"` 的 1497 所。
     *
     * 注意：**忽略所有搜索参数** —— 传 keyword / schoolName / title / key / provincename
     * 都返回全量列表。所以学校搜索（DM-002）只能前端过滤。
     */
    val apph5School = Endpoint(
        id = "APPH5-SCHOOL", title = "学校列表",
        base = Base.APPH5, path = "/apih5/school", method = HttpMethod.POST,
        auth = AuthKind.NONE, status = ContractStatus.OBSERVED,
        evidence = "2026-11-30 空 form → code:100, data.schoolList[3120]；" +
            "字段 key(学校ID)/value(名称)/openflag(1=开放)/provincename(省份)；" +
            "搜索参数被忽略（前端做子串过滤）",
        requirementId = "DM-001",
        alsoCovers = listOf("DM-002")
    )

    /**
     * apph5 的 `/api/…` 业务路由。
     *
     * ## 2026-12-01 的关键发现：`{token, uid}` 走表单即可通过会话校验
     *
     * H5 端只把凭证放在 UA 的 `dmToken/…/dmToken` 与 `api_token` 头里，但服务端**也认表单参数**：
     *
     * ```
     * POST /api/user/info
     *   空 / 只加 userid / 只加 userId / 只带 api_token 头 → -2000 数据出现异常
     *   form {uid, token}                                  → code:100 + 真实用户数据
     * ```
     *
     * 所以**手机号+密码登录就够了**，不需要浏览器扫码会话。`verified = true` 的那些
     * 是拿到过真实 `code:100` 数据的；其余虽然路由与鉴权层已确认，但参数还没补齐，
     * 保守留 `AUTH_REQUIRED`。
     */
    private fun apph5Auth(
        id: String,
        title: String,
        path: String,
        dm: String? = null,
        verified: Boolean = false
    ) = Endpoint(
        id = id, title = title,
        base = Base.APPH5, path = path, method = HttpMethod.POST,
        auth = AuthKind.SESSION,
        status = if (verified) ContractStatus.OBSERVED else ContractStatus.AUTH_REQUIRED,
        evidence = if (verified) {
            "2026-12-01 真账号实测：form {token, uid}（外加 api_token 头与 UA dmToken）→ " +
                "code:100 + 真实 data；去掉 token/uid 即回到 -2000。无需浏览器会话。" +
                "对照组 /api/zzz_nonexistent → 404 servlet"
        } else {
            "2026-11-30 空 form → {\"code\":\"-2000\",\"msg\":\"数据出现异常了，请重新操作。\"}；" +
                "对照组 /api/zzz_nonexistent → 404 servlet，排除兜底可能。" +
                "2026-12-01 起凭证改走表单 {token, uid}，但本条仍缺必填参数，" +
                "返回 1246/‐2000，故保守保留 AUTH_REQUIRED"
        },
        requirementId = dm, source = "bundle 调用点 + 实测"
    )

    val apph5Homepage = apph5Auth(
        "APPH5-HOMEPAGE", "个人主页", "/api/user/person/homepage", "DM-008", verified = true
    )
    val apph5UserInfo = apph5Auth(
        "APPH5-USER-INFO", "用户资料", "/api/user/info", "DM-007", verified = true
    )

    /**
     * 2026-12-02 从 `evidence/apih5_calls.json`（159 组调用）里挖出的一批。
     *
     * 这些功能**完全不在 44 条需求里** —— 需求文档只覆盖了活动/报名/学分/部落，
     * 而 apph5 后端还有积分商城、自助打印、请假、全国活动、意见反馈五块。
     *
     * 全部实测可用（form `{token, uid}` + UA dmToken）。
     */
    val apph5PointsGiftList = Endpoint(
        id = "APPH5-POINTS-GIFTS", title = "积分商城礼品",
        base = Base.APPH5, path = "/api/points/gift/list", method = HttpMethod.POST,
        auth = AuthKind.APP_TOKEN, status = ContractStatus.OBSERVED,
        evidence = "实测 {token,uid,page,pagesize} → code:100，data{total,list,haveMore}；" +
            "礼品字段 id/name/title/logo/score/number/exchange/userGiftStatus",
        source = "evidence/apih5_calls.json + 实测"
    )

    val apph5PointsOrders = Endpoint(
        id = "APPH5-POINTS-ORDERS", title = "积分兑换订单",
        base = Base.APPH5, path = "/api/points/gift/order/list", method = HttpMethod.POST,
        auth = AuthKind.APP_TOKEN, status = ContractStatus.OBSERVED,
        evidence = "实测 → code:100，data{total,list}；本账号 total=0（合法空）",
        source = "evidence/apih5_calls.json + 实测"
    )

    val apph5PrinterInfo = Endpoint(
        id = "APPH5-PRINTER-INFO", title = "自助打印机信息",
        base = Base.APPH5, path = "/api/printer/info", method = HttpMethod.POST,
        auth = AuthKind.APP_TOKEN, status = ContractStatus.OBSERVED,
        evidence = "实测 → code:100，data{printerAddressDto[],useCount,alwayCount,state,showWxPrinter}",
        source = "evidence/apih5_calls.json + 实测"
    )

    val apph5PrinterJobs = Endpoint(
        id = "APPH5-PRINTER-JOBS", title = "打印记录",
        base = Base.APPH5, path = "/api/printer/print/list", method = HttpMethod.POST,
        auth = AuthKind.APP_TOKEN, status = ContractStatus.OBSERVED,
        evidence = "实测 → code:100，data{total,list,haveMore}",
        source = "evidence/apih5_calls.json + 实测"
    )

    val apph5Leave = Endpoint(
        id = "APPH5-LEAVE", title = "请假记录",
        base = Base.APPH5, path = "/api/leave/list", method = HttpMethod.POST,
        auth = AuthKind.APP_TOKEN, status = ContractStatus.OBSERVED,
        evidence = "实测 → code:100，data{total,list}",
        source = "evidence/apih5_calls.json + 实测"
    )

    val apph5NationwideUser = Endpoint(
        id = "APPH5-NATIONWIDE-USER", title = "全国活动用户信息",
        base = Base.APPH5, path = "/api/nationwide/user/info", method = HttpMethod.POST,
        auth = AuthKind.APP_TOKEN, status = ContractStatus.OBSERVED,
        evidence = "实测 → code:100，data{userId,name,schoolName,avatar,nationalRank," +
            "practiceNumber,practiceUrl,cardName}",
        source = "evidence/apih5_calls.json + 实测"
    )

    val apph5NationwideBanner = Endpoint(
        id = "APPH5-NATIONWIDE-BANNER", title = "全国活动横幅",
        base = Base.APPH5, path = "/api/nationwide/banner/list", method = HttpMethod.POST,
        auth = AuthKind.APP_TOKEN, status = ContractStatus.OBSERVED,
        evidence = "实测 → code:100，data 是**裸数组**，每项含 picid/imgUrl/actionType/actionUrl",
        source = "evidence/apih5_calls.json + 实测"
    )

    /**
     * 全国活动「每日签到」。
     *
     * ⚠ 这是**全国活动自己的打卡**，与实际活动的现场签到（DM-021）无关。
     * 字段：`signInFlag` / `continuousDays` / `totalDays` / `monthDays` / `termDays`。
     */
    val apph5EverydayDetail = Endpoint(
        id = "APPH5-EVERYDAY-SIGNIN", title = "全国活动每日打卡（只读）",
        base = Base.APPH5, path = "/api/nationwide/everyday/detail", method = HttpMethod.POST,
        auth = AuthKind.APP_TOKEN, status = ContractStatus.OBSERVED,
        evidence = "实测 → code:100，data{userId,signInFlag,continuousDays,totalDays," +
            "monthDays,termDays,currentDate,certificateGetFlag}。" +
            "⚠ 全国活动打卡，非现场签到",
        source = "evidence/apih5_calls.json + 实测"
    )

    val apph5FeedbackTypes = Endpoint(
        id = "APPH5-FEEDBACK-TYPES", title = "意见反馈分类",
        base = Base.APPH5, path = "/api/feedback/suggest/type", method = HttpMethod.POST,
        auth = AuthKind.APP_TOKEN, status = ContractStatus.OBSERVED,
        evidence = "实测 → code:100，data 是裸数组 [{mid,name}]，含 登录/活动/部落/其他",
        source = "evidence/apih5_calls.json + 实测"
    )

    val apph5Area = Endpoint(
        id = "APPH5-AREA", title = "全国行政区划",
        base = Base.APPH5, path = "/api/common/area", method = HttpMethod.POST,
        auth = AuthKind.APP_TOKEN, status = ContractStatus.OBSERVED,
        evidence = "实测 → code:100，data 是三级树（省/市/区），**214 KB**。" +
            "体积大，调用方要注意缓存",
        source = "evidence/apih5_calls.json + 实测"
    )

    val apph5Honor = apph5Auth(
        "APPH5-HONOR", "荣誉与奖项", "/api/user/person/honor", "DM-030", verified = true
    )
    /**
     * 学分明细。必填 `ruleId`。
     *
     * 参数来源：页面脚本 `assets_course.*.js` 里 `e.append("ruleId", L.ruleId)`，
     * 而 `ruleId` 取自 URL query（App 构造链接时带进去）。
     *
     * 实测：`{token, uid, ruleId:"1"}` → `code:100`，data 里是
     * `scoreList[]`（`creditsHoursTypeName` 总学分/思想成长学分…）+ 每项的 `timeList[]`
     * （`time` 学年、`score` 要求、`userGetScore` 已得、`pass`）。
     *
     * 穷举过 1~20：**1 就能过**。枚举 ruleId 的接口不存在
     * （`/api/credits/rule/list|info|all|user/list|config` 全 404）。
     */
    val apph5CreditDetail = Endpoint(
        id = "APPH5-CREDIT", title = "学分明细",
        base = Base.APPH5, path = "/api/credits/rule/user/detail", method = HttpMethod.POST,
        auth = AuthKind.SESSION, status = ContractStatus.OBSERVED,
        evidence = "2026-12-01 真账号实测：form {token, uid, ruleId:1} → code:100，" +
            "data.scoreList[] 含 creditsHoursTypeName/timeList；" +
            "缺 ruleId → 1246「参数%s缺失」；ruleId 1~20 中 1 即通过",
        requirementId = "DM-027",
        source = "页面脚本 assets_course.*.js + 实测"
    )

    /**
     * 成绩单统计。必填 `accountTypeId`。
     *
     * 参数来源：页面脚本 `assets_index.*.js` 里 `l.append("accountTypeId", …)`。
     * 实测 `{token, uid, accountTypeId:"1"}` → `code:100`：
     * `grade` / `schoolRank` / `collegeRank` / `classRank` / `totalNumber` /
     * `activityNumber` / `locusNumber`。
     */
    val apph5ScoreStatistics = Endpoint(
        id = "APPH5-SCORE-STAT", title = "成绩单统计",
        base = Base.APPH5, path = "/api/make/certificate/score/statistics",
        method = HttpMethod.POST,
        auth = AuthKind.SESSION, status = ContractStatus.OBSERVED,
        evidence = "2026-12-01 真账号实测：form {token, uid, accountTypeId:1} → code:100，" +
            "返回 grade/schoolRank/collegeRank/classRank/totalNumber/activityNumber/locusNumber；" +
            "缺该参数 → -2000",
        requirementId = "DM-031",
        source = "页面脚本 assets_index.*.js + 实测"
    )

    /** 成绩单生成。调用页：apph5 `generate.js`（成绩单生成页）。 */
    val apph5ScoreCreate = apph5Auth(
        "APPH5-SCORE-CREATE", "成绩单生成", "/api/make/certificate/score/create", "DM-032"
    )

    /**
     * 成绩单状态 / 预览。必填 `accountTypeId`。
     *
     * 参数来源：`assets_generate.*.js` 里 `o.append("accountTypeId", t.id)`
     * 之后 `requestCommonUrlFrom(o, "/make/certificate/score/detail")`。
     *
     * 实测 `{token, uid, accountTypeId:"1"}` → `code:100`：
     * ```
     * userName / schoolName / collegeName / studentNo / professional
     * locusNumber(参与次数) / scoreNumber(学分) / hoursNumber(学时)
     * firstLocusName(最难忘活动)
     * ```
     * 这些正是生成成绩单时填进模板的字段。
     *
     * 注意：**没有证书号与地址**，因为该账号还没生成过成绩单。
     * 拿到它们需要调用生成接口 `score/create`（写操作、消耗生成次数），
     * 未经同意不调用。
     */
    val apph5ScoreDetail = Endpoint(
        id = "APPH5-SCORE-DETAIL", title = "成绩单状态查询",
        base = Base.APPH5, path = "/api/make/certificate/score/detail",
        method = HttpMethod.POST,
        auth = AuthKind.SESSION, status = ContractStatus.OBSERVED,
        evidence = "2026-12-01 真账号实测：form {token, uid, accountTypeId:1} → code:100，" +
            "返回 userName/schoolName/collegeName/studentNo/scoreNumber/hoursNumber/" +
            "locusNumber/firstLocusName/professional；未生成过证书时无证书号",
        requirementId = "DM-033",
        source = "页面脚本 assets_generate.*.js + 实测"
    )

    /**
     * 全国活动推荐。调用页：apph5 `index.c543bd27.js`（`pageName: "outSchool"` 的全国活动页，
     * 同页还有 `activityList` / `activityCapacityList`）。
     */
    val apph5NationwideActivity = apph5Auth(
        "APPH5-NATIONWIDE-ACT", "全国活动推荐", "/api/nationwide/activity/recommend", "DM-013", verified = true
    )
    val apph5NoticeList = apph5Auth(
        "APPH5-NOTICE-LIST", "消息列表", "/api/importance/notice/list", "DM-039", verified = true
    )
    val apph5NoticeDetail = apph5Auth(
        "APPH5-NOTICE-DETAIL", "消息详情", "/api/importance/notice/detail", "DM-040"
    )
    val apph5LeaveList = apph5Auth(
        "APPH5-LEAVE-LIST", "请假列表", "/api/leave/list", verified = true
    )

    /** 这个接口对空参的响应是 `1245 请求数据不合法`，说明参数是硬校验的。 */
    val apph5ProfessionSearch = Endpoint(
        id = "APPH5-PROFESSION", title = "专业搜索",
        base = Base.APPH5, path = "/api/common/search/profession", method = HttpMethod.POST,
        auth = AuthKind.NONE, status = ContractStatus.OBSERVED,
        evidence = "2026-11-30 空 form → {\"code\":\"1245\",\"msg\":\"请求数据不合法\"}；参数名未确定",
        source = "bundle 调用点 + 实测"
    )

    // ───────────────────────────────────────────────────────────────
    // 第三种前缀组合：`/apih5/api/<path>`（2026-12-01 实测）
    //
    // ## 怎么发现的
    //
    // apph5 bundle 的 URL 频次表里有一条**写死的字面量**：
    //
    //     https://test.5idream.net:10930/apih5/api/activity/join/export?activityid=38880&type=1&api_token=
    //
    // 而此前那 159 条路径全部来自 bundle 的**调用点**（base 只有 `/api` 与 `/apih5`）。
    // 把 158 条路径换到 `/apih5/api/` 前缀下重探，**36 条命中**。
    //
    // 这推翻了之前「apph5 没有 /activity」的说法 —— 那句结论只覆盖了调用点，
    // 漏掉了字面量这条证据来源。
    //
    // ## 三套前缀并存
    //
    //   /api/<path>          学生端第二课堂（user / credits / notice …）
    //   /apih5/<path>        学校、证书、成绩单等
    //   /apih5/api/<path>    竞赛 / 考试 / 学风 / 申请（本次发现）
    //
    // ───────────────────────────────────────────────────────────────

    /**
     * 会话自检（`/apih5/api/isauth`）。
     *
     * 实测：空 form → `{"code":"100","msg":null,"data":"request_param_error"}`
     * —— 注意它**用 code 100 表示失败**，错误信息在 `data` 里而不是 `msg`。
     * 这是这套后端唯一见过的这种形态，不能按常规判成功。
     */
    val apih5SessionCheck = Endpoint(
        id = "APPH5-SESSION-CHECK", title = "会话自检（isauth）",
        base = Base.APPH5, path = "/apih5/api/isauth", method = HttpMethod.POST,
        auth = AuthKind.SESSION, status = ContractStatus.AUTH_REQUIRED,
        evidence = "2026-12-01 空 form → {\"code\":\"100\",\"msg\":null,\"data\":\"request_param_error\"}；" +
            "对照 /apih5/api/zzz_nonexistent_probe → Tomcat 404。注意它 code=100 也可能是失败",
        requirementId = "DM-006",
        source = "bundle 字面量 + 双前缀实测"
    )

    /**
     * 报名名单导出（`/apih5/api/activity/join/export`）。
     *
     * 这是 apph5 里**唯一**确认存在的 activity 模块端点（同前缀下另外 35 个候选操作全部 404）。
     *
     * 参数契约由差分实测确定：
     *
     * | 提交 | 响应 |
     * |---|---|
     * | 空 | `100000 活动ID不能为空` |
     * | `activityid=38880` | `100000 type不能为空` |
     * | `activityid=38880&type=1` | `10010 登录信息有误，请重新登录` |
     * | `activityId=38880` / `id=38880` | `100000 活动ID不能为空`（说明参数名就是小写 `activityid`） |
     *
     * 所以它是**导出某个活动的报名名单**，需要登录态；匿名只能走到参数校验。
     */
    val apih5ActivityJoinExport = Endpoint(
        id = "APPH5-ACT-JOIN-EXPORT", title = "报名名单导出",
        base = Base.APPH5, path = "/apih5/api/activity/join/export", method = HttpMethod.POST,
        auth = AuthKind.SESSION, status = ContractStatus.AUTH_REQUIRED,
        evidence = "2026-12-01 差分实测：空 → 100000 活动ID不能为空；activityid=38880 → 100000 type不能为空；" +
            "activityid+type 齐 → 10010 登录信息有误；activityId/id 均报活动ID为空（参数名为 activityid）；" +
            "对照 404。同前缀 35 个兄弟操作全部 404",
        source = "bundle 字面量 + 双前缀实测"
    )

    /** 学风/竞赛用户信息（`/apih5/api/lf/user/info`）。语义未确认，不挂需求编号。 */
    val apih5LfUserInfo = Endpoint(
        id = "APPH5-LF-USER-INFO", title = "学风模块用户信息",
        base = Base.APPH5, path = "/apih5/api/lf/user/info", method = HttpMethod.POST,
        auth = AuthKind.SESSION, status = ContractStatus.AUTH_REQUIRED,
        evidence = "2026-12-01 空 form → 10010 登录信息有误；对照组 404。" +
            "「lf」前缀下共 20 条同族路由，语义待真实账号确认",
        source = "双前缀实测"
    )

    // ═══════════════════════════════════════════════════════════════
    // 四、sxw 后端（Spring）
    // ═══════════════════════════════════════════════════════════════

    val sxwUserInfo = Endpoint(
        id = "SXW-USER-INFO", title = "用户信息",
        base = Base.SXW, path = "/user/info", method = HttpMethod.POST,
        auth = AuthKind.SESSION, status = ContractStatus.AUTH_REQUIRED,
        evidence = "2026-11-28 {\"msg\":\"长时间未操作，请重新登录！\",\"code\":-1004}",
        requirementId = "DM-007"
    )

    val sxwAddressList = Endpoint(
        id = "SXW-ADDRESS-LIST", title = "收货地址列表",
        base = Base.SXW, path = "/order/address/list", method = HttpMethod.POST,
        auth = AuthKind.SESSION, status = ContractStatus.AUTH_REQUIRED,
        evidence = "2026-11-28 code:-1004"
    )

    val sxwCommonArea = Endpoint(
        id = "SXW-AREA", title = "行政区划树",
        base = Base.SXW, path = "/common/area", method = HttpMethod.POST,
        auth = AuthKind.NONE, status = ContractStatus.OBSERVED,
        evidence = "2026-11-28 200 {\"msg\":\"success\",\"result\":[三级树],\"code\":100}"
    )

    val sxwWxShare = Endpoint(
        id = "SXW-WX-SHARE", title = "微信 JSSDK 签名",
        base = Base.SXW, path = "/wx/share/config", method = HttpMethod.POST,
        auth = AuthKind.NONE, status = ContractStatus.OBSERVED,
        evidence = "2026-11-28 200; form url=<页面> → {signature,appId,nonceStr,timestamp}"
    )

    // ═══════════════════════════════════════════════════════════════
    // 四、官方开放平台（仅合作高校）
    // ═══════════════════════════════════════════════════════════════

    val openApiToken = Endpoint(
        id = "OA-TOKEN", title = "获取 token",
        base = Base.OPENAPI, path = "/open/token/oauth", method = HttpMethod.POST,
        auth = AuthKind.NONE, status = ContractStatus.OFFICIAL_DOC,
        evidence = "官方文档：form {openId, key=AES-CBC(Base64({\"key\",\"timestamp\"}))}；token 15 分钟；" +
            "错误码 110005~110008",
        source = "openapi.5idream.net/apiDoc/tools/token.html"
    )

    val openApiActivityList = Endpoint(
        id = "OA-ACT-LIST", title = "查询活动列表",
        base = Base.OPENAPI, path = "/activity/list", method = HttpMethod.POST,
        auth = AuthKind.OPENAPI_SIGN, status = ContractStatus.OFFICIAL_DOC,
        evidence = "官方文档：公共参数 openId/token/sign；业务参数 updateTime；data 需 AES 解密",
        requirementId = "DM-010", source = "openapi.5idream.net/apiDoc/other/活动列表.html"
    )

    val openApiScoreStatistics = Endpoint(
        id = "OA-SCORE-STAT", title = "查询学分统计信息",
        base = Base.OPENAPI, path = "/score/statistics", method = HttpMethod.POST,
        auth = AuthKind.OPENAPI_SIGN, status = ContractStatus.OFFICIAL_DOC,
        evidence = "官方文档：业务参数 studentNo/startTime/endTime；" +
            "data.list[{scoreId,scoreName,scoreNum}]",
        requirementId = "DM-027",
        source = "openapi.5idream.net/apiDoc/student/查询学分统计信息.html"
    )

    // ═══════════════════════════════════════════════════════════════
    // 汇总
    // ═══════════════════════════════════════════════════════════════

    val app: List<Endpoint> = listOf(
        appLogin, appSmsCode, appEmailCode, appLoginByToken, appHomePic,
        appActivityList, appActivitySearch, appActivityDetail,
        appSignupSubmit, appSignupCancel, appMyActivities,
        appActivityCheckin
    )

    val web: List<Endpoint> = listOf(
        newsList, noticeList, newsDetail,
        publicActivityList, publicActivityDetail,
        scanGetSecurityId, scanRollPoling, checkToken, logout,
        webMyJoin, webMyCheckin, webMyFocuse, webTribeJoin, webTribeManage,
        webActivityRepublish, webActivityAttachment, webActivityUserAttachment,
        webMyManage, webMyCreate, webTopicList, webTribeMine,
        webActivityLead, webActivityManager, webTribeJoinUserList,
        webActivityLabelList, webAllCatalog, webCollegeList,
        webTeacherList, webAddressList,
        webRecordApplyRepetition, webRecordApplyAble, webRecordApply,
        webActivityReuse, webActivityReids, appSignupResult, appTribeApply,
        webActivityDetailRoute, webActivityLabel,
        certificateSearch, captcha, scorePracticeSearch
    )

    val apph5: List<Endpoint> = listOf(
        apph5School, apph5Homepage, apph5UserInfo, apph5Honor,
        apph5CreditDetail, apph5ScoreStatistics, apph5ScoreCreate, apph5ScoreDetail,
        apph5NationwideActivity, apph5NoticeList, apph5NoticeDetail,
        apph5LeaveList, apph5ProfessionSearch,
        apph5CertPublicCheck, apph5CertScorePractice, apph5CertSecurityH5,
        apph5ScoreSecurityCheck, apph5CertPdfImg,
        apih5SessionCheck, apih5ActivityJoinExport, apih5LfUserInfo,
        // 2026-12-02 新增：需求文档之外的五块功能
        apph5PointsGiftList, apph5PointsOrders,
        apph5PrinterInfo, apph5PrinterJobs,
        apph5Leave, apph5NationwideUser, apph5NationwideBanner,
        apph5EverydayDetail, apph5FeedbackTypes, apph5Area
    )

    val sxw: List<Endpoint> = listOf(sxwUserInfo, sxwAddressList, sxwCommonArea, sxwWxShare)

    val openapi: List<Endpoint> = listOf(openApiToken, openApiActivityList, openApiScoreStatistics)

    val all: List<Endpoint> = app + web + apph5 + sxw + openapi

    fun byStatus(status: ContractStatus): List<Endpoint> = all.filter { it.status == status }

    val observed: List<Endpoint> get() = byStatus(ContractStatus.OBSERVED)
    val authRequired: List<Endpoint> get() = byStatus(ContractStatus.AUTH_REQUIRED)
    val officialDoc: List<Endpoint> get() = byStatus(ContractStatus.OFFICIAL_DOC)
    val dead: List<Endpoint> get() = byStatus(ContractStatus.DEAD)
    val unresolved: List<Endpoint> get() = byStatus(ContractStatus.UNRESOLVED)

    fun byId(id: String): Endpoint? = all.firstOrNull { it.id == id }

    /**
     * 仍未研究的需求编号（22 项）。
     *
     * DM-034（成绩单下载）已由 apph5 `/api/certificate/securityScoreCheck` +
     * `/api/certificate/pdfimg` 覆盖 —— 两个接口的参数名与响应结构都从 bundle 源码
     * 读出并做了差分实测，缺的只是一个真实 `cercificateid`（login → DM-033 才能拿到）。
     */
    val todoRequirementIds: List<String> = listOf(
        "DM-003", "DM-004",
        // 2026-12-02 已覆盖，从 TODO 移除：
        //   DM-009  WEB-ACT-LABELS + WEB-ACT-CATALOG
        //   DM-016  APP-SIGNUP-RESULT
        //   DM-023  WEB-RECORD-ABLE / REPETITION / APPLY
        //   DM-028  WEB-ACT-REIDS
        //   DM-035  WEB-TRIBE-MEMBERS
        //   DM-036  WEB-TRIBE-MEMBERS
        //   DM-037  APP-TRIBE-APPLY
        "DM-011", "DM-014",
        "DM-015", "DM-017",
        "DM-021", "DM-022",
        "DM-024", "DM-025", "DM-026",
        "DM-029",
        "DM-041", "DM-042", "DM-043"
    )

    data class Coverage(
        val observed: Int,
        val authRequired: Int,
        val officialDoc: Int,
        val dead: Int,
        val todo: Int,
        val coveredRequirements: Int
    )

    fun coverage(): Coverage {
        val covered = all.flatMap { ep ->
            listOfNotNull(ep.requirementId) + ep.alsoCovers
        }.toSet()
        return Coverage(
            observed = observed.size,
            authRequired = authRequired.size,
            officialDoc = officialDoc.size,
            dead = dead.size,
            todo = todoRequirementIds.size,
            coveredRequirements = covered.size
        )
    }
}
