package com.water.widget.plugin.weilai.api

/**
 * 蔚来校园接口的固定事实。
 *
 * ## 来源
 *
 * 全部来自对 `com.a9second.weilaixi.wlx 5.2.6` 的反编译与真机验证，
 * **不是猜测**。反编译产物：`libapp.so`（Dart 3.9.2，snapshot
 * `97ff04a728735e6b6b098bdf983faaba`），其中 `package:wlxy/app/request/http.dart`
 * 的请求头构造是一段常量 map。
 *
 * ## 已确认的三件事
 *
 * 1. **请求头只有四个，没有任何签名。**
 *    `version`、`Server-Version`、`Content-Type`、`Authorization`。
 *    全局搜 `hmacSign` / `EncryptUtil` 只命中阿里云 OSS 库，业务接口无签名。
 * 2. **全部接口都是 POST**，包括查询类，body 用 JSON。
 * 3. **登录额外需要 `appId` 字段**，缺了服务端返回「appId不能为空」。
 */
object WeilaiApi {

    /** 生产基址。 */
    const val BASE_URL = "https://weilaicampus-api.iweilaixi.com/app"

    /** 服务端要求的 appId，来自 `libapp.so` 字符串池。 */
    const val APP_ID = "a0fde49577c93a043850b3264d2560f33"

    /** 固定请求头，实测确认，不含签名。 */
    val STATIC_HEADERS: Map<String, String> = mapOf(
        "version" to "1.0.0",
        "Server-Version" to "2.0.0",
        "Content-Type" to "application/json;charset=UTF-8",
    )

    /** 成功码。实测是字符串 `SUCCESS`。 */
    const val SUCCESS_CODE = "SUCCESS"

    /** token 失效码。实测返回 `101001` 与「token已过期，请重新登录」。 */
    const val TOKEN_EXPIRED_CODE = "101001"

    /** 验证码过期。实测返回 `U00034` 与「短信验证码已过期」。 */
    const val CODE_EXPIRED = "U00034"

    /** 验证码错误。实测返回 `U00035` 与「验证码错误」。 */
    const val CODE_WRONG = "U00035"

    // ---- 路径常量 ----
    // 只收录实测调用过的。清单里其余路径未经真机验证，不进常量，
    // 避免代码里出现"看起来已支持"但没人验证过的接口。

    /** W01 发短信验证码。body: {"phone": ...} */
    const val SEND_CODE = "/user/auth/sendVerificationCode"

    /** W01 短信登录。body: phone + verificationCode + verificationKey + appId */
    const val LOGIN = "/user/auth/loginByPhoneAndVerificationCode"

    /** W01 当前用户。实测返回 43 个字段。 */
    const val CURRENT_USER = "/user/user/getByToken"

    /** W01 学校列表。实测返回 274 条。 */
    const val SCHOOL_LIST = "/system/school/listBy"

    /**
     * W02 楼栋列表。
     *
     * **参数名是 `schoolId` + `categoryCode`**，不是 `catCode`。
     * 从反编译 `ReqListBuildForClientModel` 读出并实测：
     * 用 `catCode` 报「学校id和分类code不能为空」，改 `categoryCode` 后返回真实楼栋。
     */
    const val LIST_BUILD = "/shareDevice/area/listBuildForClient"

    /** W02 楼层列表。参数同上，另加 `buildingId`。 */
    const val LIST_FLOOR = "/shareDevice/area/listFloorForClient"

    /** W02 水机列表。 */
    const val LIST_WATER = "/shareDevice/device/listWaterDeviceForClient"

    /** W02 洗衣烘干机列表。 */
    const val LIST_WASH = "/shareDevice/device/listWashingAndDryingDeviceForClient"

    /** W02 吹风机列表。 */
    const val LIST_AIR = "/shareDevice/device/listAirBlowerDeviceForClient"

    /** W02 设备分组。需要 schoolId。 */
    const val LIST_LABEL = "/shareDevice/device/listLabelForClient"

    /** W03 按设备编码查设备。实测返回 44 个字段。 */
    const val GET_BY_DEVICE_CODE = "/shareDevice/device/getByDeviceCode"

    /** W06 计费模式。实测返回 `data.workModes[].workModeInfo`。 */
    const val WORK_MODES = "/shareDevice/workMode/selectWorkModeV2"

    /** W06 算价。需要 priceId 与 schoolId。 */
    const val COMPUTE_PRICE = "/shareDevice/workMode/computePrice"

    /**
     * W06 创建饮水/洗浴订单。
     *
     * **实测：最小必填字段只有 `deviceCode`。** 空 body 报「设备编码不能为空」；
     * 只传 `deviceCode` 就能进入业务层（返回「设备已被他人使用」，属业务校验）。
     * 这是会真实扣费的接口，调用前必须由用户确认。
     */
    const val CREATE_ORDER = "/shareDevice/deviceOrder/createDrinkBathOrder"

    /** W06 暂停或继续。 */
    const val PAUSE_ORDER = "/shareDevice/deviceOrder/pauseOrRestartDrinkBathOrder"

    /** W06 完成订单。 */
    const val COMPLETE_ORDER = "/shareDevice/deviceOrder/completeDrinkBathOrder"

    /** W06 取消订单。 */
    const val CANCEL_ORDER = "/shareDevice/deviceOrder/cancelOrder"

    /** W08 订单分页。body: pageNo + pageSize + orderStatus */
    const val ORDER_PAGE = "/shareDevice/deviceOrder/pageListForClient"

    /** W08 欠费单。 */
    const val ORDER_OWE = "/shareDevice/deviceOrder/queryOweOrder"

    /** W09 余额流水。 */
    const val BALANCE_LEDGER = "/user/wallet/pageListBalanceLedger"

    /** W12 消息列表。 */
    const val MESSAGES = "/message/client/searchMessagesForClient"

    /** W12 未读数。实测 `data` 是数组，每项 `{message, msgType, unReadCount}`。 */
    const val MESSAGE_COUNT = "/message/client/searchCountForClient"

    /** W12 标记单条已读。body: `{id}` */
    const val MESSAGE_READ = "/message/client/read"

    /** W12 全部标记已读。body: `{}` */
    const val MESSAGE_READ_ALL = "/message/client/readAllByUserId"

    /** W11 常见问题。实测 32 条。服务端**没有**报修提交接口。 */
    const val FAQ = "/shareDevice/faq/listFaqForClient"

    // ---- 以下路径来自 blutter 反编译，未在真机上逐条验证 ----
    // 来源：`wlxy/app/api/recharge/recharge.dart`、`wlxy/app/api/user/WalletApi.dart`、
    // `wlxy/app/api/shareDevice/bizServiceTime.dart`。参数名同样从反编译的
    // `toJson()` 里读出，不是猜测。真机验证留给用户。

    /**
     * W09 学校充值档位。
     *
     * 来源 `rechargeApi.getSchoolRechargeConfig`，body 只有一个 `id` 字段，
     * 传的是 `schoolId`（反编译 `getRecharge()` 里取 `userController.user.schoolId`）。
     * 返回 `RechargeModel`：`schoolId`、`isEnableRecharge`、`hasActivity`、
     * `rechargeConfigs[]`、`activity`。
     */
    const val RECHARGE_CONFIG = "/shareDevice/rechargeConfig/getSchoolRechargeConfig"

    /**
     * W09 创建充值单。
     *
     * 来源 `rechargeApi.getRechargeCreate`，body 四个字段：
     * `configType`、`originalUserId`、`rechargeConfigId`、`schoolId`。
     * 返回 `orderNo`，随后原 App 跳 `/payment-center` 收银台完成支付。
     * 本插件自带收银台（见下方 PAY_* 常量），不再依赖官方 App。
     */
    const val RECHARGE_CREATE = "/shareDevice/rechargeOrder/create"

    // ---- W09 收银台（支付链路） ----
    // 全部来自 `wlxy/app/api/shareDevice/payCenter.dart` 与
    // `wlxy/app/pages/paymentCenter/controllers/payment_center_controller.dart`
    // 的反编译，字段名与参数名逐字对齐，不是猜测。

    /**
     * 按订单号查支付信息，也是轮询支付结果的接口。
     *
     * body: `{orderNo, useScene}`。
     * 返回 `DeviceOrderModel`，三个子对象各带 `orderStatus`：
     * `deviceOrderDto` / `rechargeOrderDto` / `discountPackageOrderDto`。
     */
    const val PAY_ORDER_INFO = "/shareDevice/payCenter/getByOrderNo"

    /**
     * 查该学校在该场景下可用的支付方式。
     *
     * body: `{schoolId, useScene, orderNo}`。
     * 返回 `List<SchoolPaymentConfigModel>`，每项含 `payFn`（支付函数名）、
     * `name`、`icon`、`isMask`、`maskMsg`、`yktBalance`、`sortNum`。
     */
    const val PAY_CONFIGS = "/shareDevice/payCenter/listPaymentConfigForClient"

    /**
     * 发起支付。**这一步会真实扣款或拉起支付渠道。**
     *
     * body: `{orderNo, payMode, payScene}`。`payMode` 即配置里的 `payFn`，
     * `payScene` 即 useScene。
     *
     * 返回对象关键字段：
     * - `pay == "SUCCESS"`：余额支付已成功；
     * - `body`：支付宝订单串（`alipays://` 或 orderInfo）；
     * - `paymentURL` / `counter_url` / `payInfo`：H5 收银台地址；
     * - `option` + `payFn`：微信小程序支付参数；
     * - `isDialog` / `dialogMsg`：服务端要求弹提示时用。
     */
    const val ROUTING_PAY = "/shareDevice/payCenter/routingPay"

    /**
     * W10 余额流水（元）。
     *
     * 来源 `WalletApi.pageListBalanceLedger`，body：`pageNo`、`pageSize`、`direction`。
     * 返回 `WalletModel`：`records[]`（`LedgerModel`）、`total`、`current`、`pages`。
     */
    const val BALANCE_LEDGER_PAGE = "/user/wallet/pageListBalanceLedger"

    /**
     * W05 服务时间（按楼栋）。
     *
     * 来源 `ServiceTimeApi.getSrviceTimeForClientSecondMenu`，body：`catCode`、`schoolId`。
     * 返回 `List<BizServiceTimeModel>`：`buildingId`、`buildingName`、`serviceTimes[]`。
     * 注意服务端路径里 `Srvice` 是拼错的，照抄原样，不要"纠正"。
     */
    const val SERVICE_TIME_MENU = "/shareDevice/bizServiceTime/getSrviceTimeForClientSecondMenu"

    /**
     * W05 单台设备是否在服务时间内。
     *
     * 来源 `ServiceTimeApi.checkServiceTimeForClient`，body 只有 `deviceCode`，
     * 返回 `bool`。
     */
    const val CHECK_SERVICE_TIME = "/shareDevice/bizServiceTime/checkServiceTimeForClient"
}
