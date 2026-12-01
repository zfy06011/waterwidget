package com.water.widget;

import android.content.Context;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.Random;

/**
 * 服务端 API 封装。
 *
 * 统一请求头：
 *   Content-Type: application/json
 *   ApplicationType: 1,5 或 1,1
 *   Authorization: <token>
 */
public class IlifeApi {
    static final String GATEWAY = BuildConfig.API_GATEWAY;
    static final String CID = BuildConfig.API_CID;
    private static final String SIGN_SALT = BuildConfig.SIGN_SALT;
    private static volatile long appServerTimeOffsetMillis;
    /**
     * 当前对齐的官方协议版本。官方 3.1.10 起把登录与设备命令的签名换成 keyed BLAKE3，
     * VersionCode 与 User-Agent 必须与该协议同组，否则服务端会以「请升级最新版应用」拒绝。
     */
    static final String PROTOCOL_VERSION = "3.1.10";
    static final String PROTOCOL_UA = "Android_ilife798_" + PROTOCOL_VERSION;

    /**
     * 支付宝小程序通道的版本号。官方小程序在**登录**与**业务**两个阶段用的是不同版本号，
     * 交叉搭配会被判验签失败：
     *   登录（acc/login、acc/login/code）→ 2.0.83
     *   业务（mission-lst / acc-score / score-send）→ 2.0.178
     */
    static final String MINI_LOGIN_VERSION = "2.0.83";
    static final String MINI_BIZ_VERSION = "2.0.178";
    private static final String UA = "WaterWidget/" + BuildConfig.VERSION_NAME + " (Android)";
    private static final String DEVICE_LOGIN_REJECTED_MESSAGE =
            "设备登录信息未被接受，请检查是否填反或重新完成设备登录";

    public interface ImgCallback {
        void onResult(byte[] bytes, String err);
    }

    public interface JsonCallback {
        void onResult(JSONObject json, String err);
    }

    public interface TextCallback {
        void onResult(String text, String err);
    }

    // ====== 签名 ======

    /**
     * 积分任务签名。
     * 实际算法通过 BuildConfig 注入的参数完成，源码中不含具体实现。
     * 本地构建时需在项目根目录创建 secrets.properties 并填入：
     *   API_GATEWAY=https://example.com/api/v1
     *   SIGN_SALT=your_salt_here
     *   API_CID=your_cid_here
     */
    public static String sign(String adId, String token, String uid) {
        if (SIGN_SALT == null || SIGN_SALT.isEmpty()) {
            return "";
        }
        return Signer.sign(adId, token, uid, SIGN_SALT);
    }

    // ====== 登录流程 ======

    public static String newCaptchaKey() {
        String chars = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789";
        StringBuilder sb = new StringBuilder();
        Random r = new Random();
        for (int i = 0; i < 10; i++) sb.append(chars.charAt(r.nextInt(chars.length())));
        return sb.toString();
    }

    public static void captcha(final String s, final ImgCallback cb) {
        new Thread(() -> {
            HttpURLConnection c = null;
            final byte[] result;
            try {
                String u = GATEWAY + "/captcha/?s=" + URLEncoder.encode(s, "UTF-8")
                        + "&r=" + System.currentTimeMillis();
                c = (HttpURLConnection) new URL(u).openConnection();
                c.setRequestMethod("GET");
                c.setRequestProperty("User-Agent", UA);
                c.setConnectTimeout(15000);
                c.setReadTimeout(15000);
                try (InputStream is = c.getInputStream()) {
                    ByteArrayOutputStream out = new ByteArrayOutputStream();
                    byte[] buf = new byte[4096];
                    int n;
                    while ((n = is.read(buf)) != -1) {
                        if (out.size() + n > 1024 * 1024) {
                            throw new java.io.IOException("Unexpected captcha length");
                        }
                        out.write(buf, 0, n);
                    }
                    result = out.toByteArray();
                }
            } catch (java.io.IOException e) {
                String message = e instanceof java.net.SocketTimeoutException
                        ? "获取图形验证码超时，请重试。"
                        : e instanceof java.net.UnknownHostException
                        ? "无法连接验证码服务，请检查网络后重试。"
                        : "获取图形验证码失败，请重试。";
                cb.onResult(null, message);
                return;
            } finally {
                if (c != null) c.disconnect();
            }
            cb.onResult(result, null);
        }).start();
    }

    public static void sendSms(final String phone, final String graphCode, final String s,
                               final boolean asApp, final JsonCallback cb) {
        JSONObject body = new JSONObject();
        try {
            body.put("un", phone);
            body.put("authCode", graphCode);
            body.put("s", s);
        } catch (JSONException e) {
            throw new IllegalStateException("无法创建短信请求", e);
        }
        if (asApp) requestApp("POST", "/acc/login/code", body, null, PROTOCOL_VERSION, cb);
        else requestMini("POST", "/acc/login/code", body, cb);
    }

    /** 1,5 小程序通道的请求（登录阶段版本号 2.0.83）。 */
    private static void requestMini(final String method, final String path,
                                    final JSONObject body, final JsonCallback cb) {
        new Thread(() -> {
            final JSONObject result;
            try {
                String response = httpRawApp(method, GATEWAY + path,
                        body != null ? body.toString() : null, null, "1,5", MINI_LOGIN_VERSION);
                result = new JSONObject(response);
            } catch (java.io.IOException | JSONException e) {
                cb.onResult(null, e.getMessage());
                return;
            }
            cb.onResult(result, null);
        }).start();
    }

    public static void login(final String phone, final String smsCode, final JsonCallback cb) {
        login(phone, smsCode, false, cb);
    }

    /**
     * 登录。
     *
     * @param asApp true  = App 通道（`ApplicationType: 1,1` + 3.1.10 keyed BLAKE3 签名）
     *              false = 支付宝小程序通道（`ApplicationType: 1,5` + `VersionCode 2.0.83`）
     *
     * 两条通道都能用短信完成登录，但拿到的会话类型不同（响应 `al.stype`）：
     *   1,1 → stype 1，任务列表是 App 侧（玩赚 / 看资讯 / 视频 / 广告）
     *   1,5 → stype 5，任务列表是小程序侧（外卖红包 / 视频 / 猜一猜）
     * 两组任务**互补**，要跑满积分就得两个 token 都拿到，这也是原先
     * 「用水登录 + 积分登录」双入口的意义所在。
     *
     * 1,5 通道不要求 `openCode`：实测 body 只发 `{un, authCode}` 即可，
     * 服务端会正常进入业务校验。不要往 body 里塞 `cid`/`openCode`——
     * 那会被会话建立阶段拒绝并伪装成「请升级最新版应用」。
     */
    public static void login(final String phone, final String smsCode,
                             final boolean asApp, final JsonCallback cb) {
        new Thread(() -> {
            try {
                JSONObject body = new JSONObject();
                body.put("authCode", smsCode);
                body.put("un", phone);
                final String resp;
                if (asApp) {
                    long now = System.currentTimeMillis() + appServerTimeOffsetMillis;
                    String sign = Signer.signLogin31(phone, smsCode, now);
                    String url = GATEWAY + "/acc/login" + (sign == null ? "" : "?sign=" + sign);
                    resp = httpRawApp("POST", url, body.toString(), null, "1,1", PROTOCOL_VERSION);
                } else {
                    String sign = Signer.signLogin31Mini(phone, smsCode, BuildConfig.MINI_SIGN_SALT);
                    String url = GATEWAY + "/acc/login" + (sign == null ? "" : "?sign=" + sign);
                    resp = httpRawApp("POST", url, body.toString(), null, "1,5", MINI_LOGIN_VERSION);
                }
                cb.onResult(new JSONObject(resp), null);
            } catch (java.io.IOException | JSONException e) {
                cb.onResult(null, e.getMessage());
            }
        }).start();
    }

    // ====== 账户信息 ======

    /** 取账户信息，含 uid（id 字段）。用于补全 Account.uid。 */
    public static void viewInfo(Context ctx, final JsonCallback cb) {
        get(ctx, "/acc/view-info", cb);
    }

    // ====== 积分任务 ======

    public static void missionLst(Context ctx, final JsonCallback cb) {
        get(ctx, "/acc/score/mission-lst", cb);
    }

    /** 用指定 token 获取任务列表（用于双平台合并）。 */
    public static void missionLstWithToken(final String token, final JsonCallback cb) {
        missionLstWithToken(token, false, cb);
    }

    public static void missionLstWithToken(final String token, final boolean useApp, final JsonCallback cb) {
        new Thread(() -> {
            try {
                String body = httpRawApp("GET", GATEWAY + "/acc/score/mission-lst", null, token,
                        useApp ? "1,1" : "1,5", useApp ? PROTOCOL_VERSION : MINI_BIZ_VERSION);
                cb.onResult(new JSONObject(body), null);
            } catch (Exception e) {
                cb.onResult(null, e.getMessage());
            }
        }).start();
    }

    /** 执行任务前，使用独立积分接口更新完成次数及累计积分。 */
    public static void taskDataWithToken(final String token, final boolean useApp, final JsonCallback cb) {
        missionLstWithToken(token, useApp, (missions, err) -> {
            if (missions == null || missions.optInt("code", -999) != 0) {
                cb.onResult(missions, err);
                return;
            }
            JSONObject data = missions.optJSONObject("data");
            // 同一响应里的 accScoreRsp 与任务清单出自同一次读取，天然同刻一致。
            // acc-score 是积分账户汇总，其 daily/limits 段可能是上一次结算的快照
            // （跨天/跨周后仍返回旧值），用它覆盖同响应进度会让任务页把已完成次数读成满额，
            // 表现为「开始任务后立刻全部完成、0 分到账」。因此只在同响应缺失时才回落到 acc-score。
            if (data != null && data.optJSONObject("accScoreRsp") != null) {
                cb.onResult(missions, null);
                return;
            }
            accountScoreWithToken(token, useApp, (score, scoreErr) -> {
                if (score == null || score.optInt("code", -999) != 0) {
                    cb.onResult(score, scoreErr);
                    return;
                }
                try {
                    missions.getJSONObject("data").put("accScoreRsp", score.getJSONObject("data"));
                } catch (JSONException e) {
                    cb.onResult(null, e.getMessage());
                    return;
                }
                cb.onResult(missions, null);
            });
        });
    }

    /** 获取积分明细（用于校验任务是否已完成）。 */
    public static void scoreLst(final Context ctx, final JsonCallback cb) {
        get(ctx, "/acc/score/score-lst?page=0&size=200&hasCount=1", cb);
    }

    /** 用指定 token 获取账户信息（uid/eid/手机号）。 */
    /**
     * 用指定 token 读取账户信息。只校验 Authorization，是判断登录态最稳的接口。
     *
     * @param useApp true 用 App 通道（1,1 + 3.1.10），false 用小程序通道（1,5 + 2.0.178）
     */
    public static void viewInfoWithToken(final String token, final boolean useApp, final JsonCallback cb) {
        new Thread(() -> {
            final JSONObject result;
            try {
                String body = httpRawApp("GET", GATEWAY + "/acc/view-info", null, token,
                        useApp ? "1,1" : "1,5", useApp ? PROTOCOL_VERSION : MINI_BIZ_VERSION);
                result = new JSONObject(body);
            } catch (java.io.IOException | JSONException e) {
                cb.onResult(null, e.getMessage());
                return;
            }
            cb.onResult(result, null);
        }).start();
    }

    /** 兼容旧调用点：默认按小程序通道读。 */
    public static void viewInfoWithToken(final String token, final JsonCallback cb) {
        viewInfoWithToken(token, false, cb);
    }

    /** 只读检查 App 会话；不轮换或覆盖本地登录信息。 */
    public static void accountStatWithToken(final String appToken, final String uid, final JsonCallback cb) {
        new Thread(() -> {
            try {
                String effectiveUid = uid;
                if (effectiveUid == null || effectiveUid.isEmpty()) {
                    JSONObject info = new JSONObject(httpRawApp("GET", GATEWAY + "/acc/view-info",
                            null, appToken, "1,1", PROTOCOL_VERSION));
                    if (info.optInt("code", -999) != 0) {
                        cb.onResult(info, null);
                        return;
                    }
                    JSONObject data = info.optJSONObject("data");
                    effectiveUid = data != null ? data.optString("id", "") : "";
                    if (effectiveUid.isEmpty()) {
                        cb.onResult(null, "账号信息未完整返回，请重试");
                        return;
                    }
                }
                // 3.1.10 起 acc/stat 的 sign 同样是 keyed BLAKE3：载荷为「时间档 + token 尾 8 + uid 尾 8」
                long statNow = System.currentTimeMillis() + appServerTimeOffsetMillis;
                long statBucket = OctSignature.bucketSeconds(statNow);
                String statPayload = statBucket + tail8OrEmpty(appToken) + tail8OrEmpty(effectiveUid);
                String statSign = OctSignature.sign(statPayload, appToken, "/acc/stat", statBucket);
                String response = httpRawApp("GET",
                        GATEWAY + "/acc/stat" + (statSign == null ? "" : "?sign=" + statSign),
                        null, appToken, "1,1", PROTOCOL_VERSION);
                cb.onResult(new JSONObject(response), null);
            } catch (java.io.IOException | JSONException e) {
                cb.onResult(null, e.getMessage());
            }
        }).start();
    }

    /**
     * 只读探测一条手动导入的登录信息。
     * 同时检查两种请求头下的账户信息、任务目录和设备首页，供本地判断登录平台。
     */
    public static void probeToken(final String token, final JsonCallback cb) {
        new Thread(() -> {
            JSONObject result = new JSONObject();
            String firstError = null;
            String[][] requests = new String[][] {
                    {"viewMain", "/acc/view-info", "1,5"},
                    {"viewApp", "/acc/view-info", "1,1"},
                    {"missionMain", "/acc/score/mission-lst", "1,5"},
                    {"masterApp", "/ui/app/master", "1,1"}
            };
            for (String[] request : requests) {
                try {
                    String body = httpRawApp("GET", GATEWAY + request[1], null, token, request[2]);
                    result.put(request[0], new JSONObject(body));
                } catch (java.io.IOException | JSONException e) {
                    if (firstError == null) firstError = e.getMessage();
                }
            }
            cb.onResult(result, firstError);
        }).start();
    }

    /** 用指定 token 获取积分明细。 */
    public static void scoreLstWithToken(final String token, final boolean useApp, final JsonCallback cb) {
        new Thread(() -> {
            final JSONObject result;
            try {
                String body = httpRawApp("GET", GATEWAY + "/acc/score/score-lst?page=0&size=200&hasCount=1",
                        null, token, useApp ? "1,1" : "1,5");
                result = new JSONObject(body);
            } catch (java.io.IOException | JSONException e) {
                cb.onResult(null, e.getMessage());
                return;
            }
            cb.onResult(result, null);
        }).start();
    }

    /** 用设备控制登录信息获取最近账单；type=91 为设备消费。 */
    public static void billListWithToken(final String token, final JsonCallback cb) {
        billListWithToken(token, 0, cb);
    }

    public static void billListWithToken(final String token, final int page, final JsonCallback cb) {
        requestApp("GET", "/bill/lst-owner?page=" + page + "&size=20", null, token, cb);
    }

    /** 使用设备控制登录信息获取账户钱包。 */
    public static void walletOwnerWithToken(final String appToken, final JsonCallback cb) {
        requestApp("GET", "/acc/wallet/owner", null, appToken, cb);
    }

    /** 使用设备登录信息读取可用积分。 */
    public static void accountScoreWithToken(final String appToken, final JsonCallback cb) {
        requestApp("GET", "/acc/score/acc-score", null, appToken, cb);
    }

    public static void accountScoreWithToken(final String token, final boolean useApp, final JsonCallback cb) {
        new Thread(() -> {
            try {
                String body = httpRawApp("GET", GATEWAY + "/acc/score/acc-score", null, token,
                        useApp ? "1,1" : "1,5", useApp ? PROTOCOL_VERSION : MINI_BIZ_VERSION);
                cb.onResult(new JSONObject(body), null);
            } catch (java.io.IOException | org.json.JSONException e) {
                cb.onResult(null, e.getMessage());
            }
        }).start();
    }

    /** 兑换仅提交一次；网络结果不明确时由调用方核验，不自动重试。 */
    public static void exchangeScoreWithToken(final String appToken, final String endpointId,
                                              final int score, final JsonCallback cb) {
        requestApp("POST", "/acc/score/score-use",
                ScoreExchangeParser.INSTANCE.requestBody(endpointId, score), appToken, cb);
    }

    public static void exchangeBillWithToken(final String appToken, final String billId,
                                             final JsonCallback cb) {
        requestApp("GET", "/bill/view-full?id=" + enc(billId), null, appToken, cb);
    }

    /** 获取指定钱包端点的充值产品。 */
    public static void rechargeProductsWithToken(final String appToken,
                                                 final String endpointId,
                                                 final JsonCallback cb) {
        String path = "/prd/lst?eid=" + enc(endpointId)
                + "&type=1&status=1&all=false&did=&page=0&size=100&hasCount=false";
        requestApp("GET", path, null, appToken, cb);
    }

    /** 为指定钱包和充值产品创建订单。 */
    public static void createRechargeOrderWithToken(final String appToken,
                                                    final String endpointId,
                                                    final String ownerId,
                                                    final String productId,
                                                    final JsonCallback cb) {
        requestApp(
                "POST",
                "/bill/save",
                rechargeOrderBody(endpointId, ownerId, productId),
                appToken,
                cb
        );
    }

    /** 获取支付宝 SDK 所需的支付字符串。 */
    public static void prepayAlipayWithToken(final String appToken,
                                             final String orderId,
                                             final JsonCallback cb) {
        requestApp("GET", "/trans/prepay/21?id=" + enc(orderId), null, appToken, cb);
    }

    static JSONObject rechargeOrderBody(String endpointId, String ownerId, String productId) {
        try {
            return new JSONObject()
                    .put("cata", 1)
                    .put("contact", new JSONObject().put("id", ownerId))
                    .put("ep", new JSONObject().put("id", endpointId))
                    .put("note", "钱包充值")
                    .put("owner", new JSONObject().put("id", ownerId))
                    .put("prds", new org.json.JSONArray().put(
                            new JSONObject().put("id", productId).put("count", 1)
                    ));
        } catch (JSONException e) {
            throw new IllegalStateException("无法创建充值订单请求", e);
        }
    }

    /** 用指定 token 执行积分任务（用于双平台合并）。 */
    public static void scoreSendWithToken(final String token, final String uid,
                                          final String adId, final int score, final boolean useApp, final JsonCallback cb) {
        new Thread(() -> {
            try {
                String effectiveUid = uid;
                if (effectiveUid == null || effectiveUid.isEmpty()) {
                    effectiveUid = fetchUidSync(token);
                }
                JSONObject body = new JSONObject();
                body.put("adId", adId);
                body.put("type", 101);
                if (useApp) {
                    body.put("addScore", score);
                    body.put("addScoreType", "1705776998".equals(adId) ? 2 : 4);
                }
                String resp = postScore(token, effectiveUid, adId, body, useApp);
                cb.onResult(new JSONObject(resp), null);
            } catch (Exception e) {
                cb.onResult(null, e.getMessage());
            }
        }).start();
    }

    /** 每日签到。weekDay: 1=周一...7=周日, signAdId: 签到adId(通常为"DAILY_CHECK_IN")。 */
    public static void scoreSendSignIn(final String token, final String uid,
                                       final int weekDay, final String signAdId, final int score,
                                       final boolean useApp, final JsonCallback cb) {
        new Thread(() -> {
            try {
                String effectiveUid = uid;
                if (effectiveUid == null || effectiveUid.isEmpty()) {
                    effectiveUid = fetchUidSync(token);
                }
                JSONObject body = new JSONObject();
                body.put(useApp ? "weekday" : "weekDay", weekDay);
                if (useApp) {
                    body.put("addScore", score);
                    body.put("addScoreType", 1);
                }
                body.put("adId", signAdId);
                String resp = postScore(token, effectiveUid, signAdId, body, useApp);
                cb.onResult(new JSONObject(resp), null);
            } catch (Exception e) {
                cb.onResult(null, e.getMessage());
            }
        }).start();
    }

    /**
     * 完成任务（带签名）。
     * POST /acc/score/score-send?sign=<sign>&s=true  body={adId, type:101}
     */
    public static void scoreSend(final Context ctx, final String adId, final JsonCallback cb) {
        new Thread(() -> {
            Account acc = AccountStore.getCurrent(ctx);
            if (acc == null || !acc.hasToken()) {
                cb.onResult(null, "未登录");
                return;
            }
            // 确保 uid 存在
            String uid = acc.uid;
            if (uid == null || uid.isEmpty()) {
                // 同步取 uid
                uid = fetchUidSync(acc.token);
                if (uid != null && !uid.isEmpty()) {
                    final String resolvedUid = uid;
                    new android.os.Handler(android.os.Looper.getMainLooper()).post(
                            () -> AccountStore.updateUid(ctx, acc.phone, acc.token, resolvedUid));
                }
            }
            JSONObject body = new JSONObject();
            try {
                body.put("adId", adId);
                body.put("type", 101);
            } catch (Exception ignored) {}
            try {
                String resp = postScore(acc.token, uid, adId, body, false);
                cb.onResult(new JSONObject(resp), null);
            } catch (Exception e) {
                cb.onResult(null, e.getMessage());
            }
        }).start();
    }

    private static String postScore(String token, String uid, String adId,
                                    JSONObject body, boolean useApp) throws Exception {
        if (useApp) {
            // 3.1.10 起 App 通道的 score-send 用 keyed BLAKE3，不再有静态盐
            long now = System.currentTimeMillis() + appServerTimeOffsetMillis;
            long bucket = OctSignature.bucketSeconds(now);
            String signature = Signer.signScoreSend31(adId, token, uid, bucket);
            String url = GATEWAY + "/acc/score/score-send?sign=" + signature + "&s=1";
            return httpRawApp("POST", url, body.toString(), token, "1,1", PROTOCOL_VERSION);
        }
        String signature = Signer.signMini(adId, token, uid, BuildConfig.MINI_SIGN_SALT,
                System.currentTimeMillis());
        return httpRawApp("POST", GATEWAY + "/acc/score/score-send?sign=" + signature,
                body.toString(), token, "1,5", MINI_BIZ_VERSION);
    }

    /** 同步获取 uid（从 view-info）。 */
    private static String fetchUidSync(String token) {
        try {
            String resp = httpRaw("GET", GATEWAY + "/acc/view-info", null, token);
            JSONObject json = new JSONObject(resp);
            if (json.optInt("code", -999) == 0) {
                JSONObject data = json.optJSONObject("data");
                if (data != null) return data.optString("id", "");
            }
        } catch (Exception ignored) {}
        return "";
    }

    // ====== 设备 ======

    public static void masterWithToken(final String token, final boolean useApp, final JsonCallback cb) {
        new Thread(() -> {
            String appType = useApp ? "1,1" : "1,5";
            final JSONObject result;
            try {
                String body = httpRawApp("GET", GATEWAY + "/ui/app/master", null, token, appType);
                result = new JSONObject(body);
            } catch (java.io.IOException | JSONException e) {
                cb.onResult(null, e.getMessage());
                return;
            }
            cb.onResult(result, null);
        }).start();
    }

    /**
     * 设备接口请求（同步），官方 3.1.10 协议。
     *
     * 3.1.10 的 `dev/start`、`dev/end` 都携带 `sign` 查询参数；摘要用 keyed BLAKE3，
     * key 由「token 中段 + 时间档 + 端点」现场派生，没有可轮换的静态盐。
     * 签名依赖 uid 与 token 各至少 8 位：缺任一项时无法生成摘要，此时退回无签名请求，
     * 由服务端按 Authorization 判权（3.1.9 的旧行为）。
     */
    private static JSONObject deviceRequest(String path,
                                            java.util.LinkedHashMap<String, String> params,
                                            String token, String appType, String version, String uid)
            throws java.io.IOException, JSONException {
        String sign = "1,1".equals(appType)
                ? Signer.signDeviceCommand(params, token, uid, path,
                System.currentTimeMillis() + appServerTimeOffsetMillis)
                : null;
        String url = sign == null
                ? plainQuery(path, params)
                : plainQuery(path, params) + "&sign=" + sign;
        JSONObject result = new JSONObject(httpRawApp("GET", url, null, token, appType, version));
        if (sign == null && isSignatureRejected(result)) {
            // 会话信息不全时服务端仍可能要求签名：补取 uid 再试一次
            String resolved = fetchUidSync(token);
            String retrySign = Signer.signDeviceCommand(params, token, resolved, path,
                    System.currentTimeMillis() + appServerTimeOffsetMillis);
            if (retrySign != null) {
                JSONObject retried = new JSONObject(httpRawApp("GET",
                        plainQuery(path, params) + "&sign=" + retrySign,
                        null, token, appType, version));
                if (retried.optInt("code", -999) == 0) return retried;
            }
        }
        return result;
    }

    /** 服务端对签名缺失/错误的提示，用于决定是否带签名重试。 */
    private static boolean isSignatureRejected(JSONObject json) {
        String msg = json.optString("msg", "");
        return msg.contains("验签失败") || msg.contains("签名") || msg.contains("请升级最新版");
    }

    // ====== 设备详情与状态（官方 ui/app/dev/*）======

    /**
     * 设备详情：`GET /ui/app/dev/home/1?did=&apply=6`。
     *
     * `apply=6` 是官方详情页固定值。这个接口才是设备信息的正源——
     * `ui/app/master` 只给收藏列表，缺 `bm.parts[].mode`（水温模式）、
     * `payItems`（可用支付方式）、`wallet`（该商户余额）、`prepay`，
     * 所以之前"温水选不了"、"余额看不到"都源自没接这个接口。
     */
    public static void deviceDetailWithToken(final String appToken, final String did,
                                             final JsonCallback cb) {
        new Thread(() -> {
            final JSONObject result;
            try {
                String url = GATEWAY + "/ui/app/dev/home/1?did=" + enc(did) + "&apply=6";
                result = new JSONObject(httpRawApp("GET", url, null, appToken, "1,1", PROTOCOL_VERSION));
            } catch (java.io.IOException | JSONException e) {
                cb.onResult(null, e.getMessage());
                return;
            }
            cb.onResult(result, null);
        }).start();
    }

    /**
     * 设备状态轮询：`GET /ui/app/dev/status?did=&more=false`。
     *
     * 注意：返回的 `device` 是**残缺对象**，只有 `id/status/gene/subs/ext`，
     * 没有 `bm`（也就没有 dtype），`name` 也是空串。调用方必须先把它
     * merge 到已知设备上再判断状态，否则 `gene.status=1` 会被当成"在线"，
     * 把正在出水的会话误判为已结束。
     */
    public static void deviceStatusWithToken(final String appToken, final String did,
                                             final JsonCallback cb) {
        new Thread(() -> {
            final JSONObject result;
            try {
                String url = GATEWAY + "/ui/app/dev/status?did=" + enc(did) + "&more=false";
                result = new JSONObject(httpRawApp("GET", url, null, appToken, "1,1", PROTOCOL_VERSION));
            } catch (java.io.IOException | JSONException e) {
                cb.onResult(null, e.getMessage());
                return;
            }
            cb.onResult(result, null);
        }).start();
    }

    // ====== 支付渠道与确认（官方 bill/pay/channels、trans/confirm）======

    /**
     * 账单可用支付渠道：`GET /bill/pay/channels?id=`。
     *
     * 官方在这之后还会用白名单过滤一遍。本项目只实现支付宝（21）与钱包（91），
     * 其余渠道照原样返回，由上层决定是否展示。
     */
    public static void payChannelsWithToken(final String appToken, final String orderId,
                                            final JsonCallback cb) {
        new Thread(() -> {
            final JSONObject result;
            try {
                String url = GATEWAY + "/bill/pay/channels?id=" + enc(orderId);
                result = new JSONObject(httpRawApp("GET", url, null, appToken, "1,1", PROTOCOL_VERSION));
            } catch (java.io.IOException | JSONException e) {
                cb.onResult(null, e.getMessage());
                return;
            }
            cb.onResult(result, null);
        }).start();
    }

    /**
     * 支付确认：`GET /trans/confirm?id=`。
     *
     * 支付宝 SDK 回调成功**不等于**服务端已记账；必须再调这个接口让服务端
     * 去查支付结果并落账，否则账单会一直停在待支付。
     * 这是补齐支付闭环的关键一步（对比 Smartlife798 / life-lite 都有）。
     */
    public static void confirmPaymentWithToken(final String appToken, final String orderId,
                                               final JsonCallback cb) {
        new Thread(() -> {
            final JSONObject result;
            try {
                String url = GATEWAY + "/trans/confirm?id=" + enc(orderId);
                result = new JSONObject(httpRawApp("GET", url, null, appToken, "1,1", PROTOCOL_VERSION));
            } catch (java.io.IOException | JSONException e) {
                cb.onResult(null, e.getMessage());
                return;
            }
            cb.onResult(result, null);
        }).start();
    }

    public static void devStart(Context ctx, final String did, final TextCallback cb) {
        new Thread(() -> {
            Account acc = AccountStore.getCurrent(ctx);
            if (acc == null || (!acc.hasToken() && !acc.hasAppToken())) {
                cb.onResult(null, "未登录");
                return;
            }
            // 设备控制需要使用设备控制登录信息（ApplicationType=1,1）。
            // 账户服务登录信息（1,5）无法用于设备控制。
            boolean useApp = acc.hasAppToken();
            String token = useApp ? acc.appToken : acc.token;
            String appType = useApp ? "1,1" : "1,5";
            final JSONObject json;
            try {
                json = deviceRequest("/dev/start", deviceSignParams(did, true),
                        token, appType, useApp ? PROTOCOL_VERSION : MINI_LOGIN_VERSION, acc.uid);
            } catch (java.io.IOException | JSONException e) {
                cb.onResult(null, e.getMessage());
                return;
            }
            int code = json.optInt("code", -999);
            String msg = json.optString("msg", "");
            if (code == 0) {
                cb.onResult("成功 ✓", null);
            } else if (code == -99) {
                cb.onResult(null, "TOKEN_EXPIRED");
            } else if (code == -21) {
                cb.onResult(null, useApp ? DEVICE_LOGIN_REJECTED_MESSAGE : "需要设备控制登录信息，请先在账户中添加");
            } else if (code == -88) {
                cb.onResult(null, "未签约代扣协议，请在服务端完成签约后再使用");
            } else if (code == -87) {
                cb.onResult(null, "签约已过期，请重新签约");
            } else if (code == -52) {
                cb.onResult(null, "账户欠费，请充值后使用");
            } else if (code == -20) {
                cb.onResult(null, "未绑定一卡通账号，请先完成账户绑定");
            } else if (code == -19) {
                cb.onResult(null, "设备准备中，请稍后");
            } else if (code == -82) {
                cb.onResult(null, "需要支付");
            } else {
                cb.onResult(null, msg.isEmpty() ? "code=" + code : msg);
            }
        }).start();
    }

    /**
     * 使用调用时冻结的设备控制 Token 启动设备，避免异步请求期间切换当前账户后串用凭据。
     */
    public static void devStartWithToken(
            final String appToken,
            final String did,
            final TextCallback cb
    ) {
        devStartWithToken(appToken, did, "", cb);
    }

    /**
     * 使用调用时冻结的设备控制 Token 启动设备，避免异步请求期间切换当前账户后串用凭据。
     * uid 用于设备长签名的账号尾 8 位，缺失时由本方法同步补取。
     */
    public static void devStartWithToken(
            final String appToken,
            final String did,
            final String uid,
            final TextCallback cb
    ) {
        new Thread(() -> {
            if (appToken == null || appToken.isEmpty()) {
                cb.onResult(null, "需要设备控制登录信息，请先在账户中添加");
                return;
            }
            final JSONObject json;
            try {
                json = deviceRequest("/dev/start", deviceSignParams(did, true),
                        appToken, "1,1", PROTOCOL_VERSION, uid);
            } catch (java.io.IOException | JSONException e) {
                cb.onResult(null, e.getMessage());
                return;
            }
            int code = json.optInt("code", -999);
            String msg = json.optString("msg", "");
            if (code == 0) {
                cb.onResult("成功 ✓", null);
            } else if (code == -99) {
                cb.onResult(null, "TOKEN_EXPIRED");
            } else if (code == -21) {
                cb.onResult(null, DEVICE_LOGIN_REJECTED_MESSAGE);
            } else if (code == -88) {
                cb.onResult(null, "未签约代扣协议，请在服务端完成签约后再使用");
            } else if (code == -87) {
                cb.onResult(null, "签约已过期，请重新签约");
            } else if (code == -52) {
                cb.onResult(null, "账户欠费，请充值后使用");
            } else if (code == -20) {
                cb.onResult(null, "未绑定一卡通账号，请先完成账户绑定");
            } else if (code == -19) {
                cb.onResult(null, "设备准备中，请稍后");
            } else if (code == -82) {
                cb.onResult(null, "需要支付");
            } else {
                cb.onResult(null, msg.isEmpty() ? "code=" + code : msg);
            }
        }).start();
    }

    public static void devEnd(Context ctx, final String did, final TextCallback cb) {
        Account account = AccountStore.getCurrent(ctx);
        if (account == null || !account.hasAppToken()) {
            cb.onResult(null, "请先完成设备登录");
            return;
        }
        devEndWithToken(account.appToken, account.uid, did, cb);
    }

    /** 使用调用时冻结的设备登录信息结束使用，不自动重试。 */
    public static void devEndWithToken(final String appToken, final String did, final TextCallback cb) {
        devEndWithToken(appToken, "", did, cb);
    }

    /** 带 uid 的设备结束请求；验签被拒时自动带长签名重试一次。 */
    public static void devEndWithToken(final String appToken, final String uid, final String did,
                                       final TextCallback cb) {
        new Thread(() -> {
            final JSONObject json;
            try {
                json = deviceRequest("/dev/end", deviceSignParams(did, false),
                        appToken, "1,1", PROTOCOL_VERSION, uid);
            } catch (java.io.IOException | JSONException e) {
                cb.onResult(null, "未能确认停止结果，请检查设备状态后再操作");
                return;
            }
            int code = json.optInt("code", -999);
            if (code == 0) {
                cb.onResult("停止请求已发送，请等待设备结束与账单结算", null);
            } else if (code == -99) {
                cb.onResult(null, TokenValidity.Companion.expiredMessage(json, true));
            } else {
                cb.onResult(null, json.optString("msg", "停止失败（" + code + "）"));
            }
        }).start();
    }

    /** 添加或移除账户收藏设备。remove=true 表示移除。 */
    public static void deviceFavorite(Context ctx, final String did, final boolean remove,
                                      final TextCallback cb) {
        Account acc = AccountStore.getCurrent(ctx);
        new Thread(() -> {
            if (acc == null || (!acc.hasToken() && !acc.hasAppToken())) {
                cb.onResult(null, "未登录");
                return;
            }
            boolean useApp = acc.hasAppToken();
            String token = useApp ? acc.appToken : acc.token;
            String appType = useApp ? "1,1" : "1,5";
            final JSONObject json;
            try {
                json = deviceRequest("/dev/favo", deviceFavoriteParams(did, remove),
                        token, appType, useApp ? PROTOCOL_VERSION : MINI_LOGIN_VERSION, acc.uid);
            } catch (java.io.IOException | JSONException e) {
                cb.onResult(null, e.getMessage());
                return;
            }
            int code = json.optInt("code", -999);
            if (code == 0) {
                cb.onResult(remove ? "已移除" : "已添加", null);
            } else if (code == -99) {
                cb.onResult(null, "TOKEN_EXPIRED");
            } else {
                String msg = json.optString("msg", "");
                cb.onResult(null, msg.isEmpty() ? "code=" + code : msg);
            }
        }).start();
    }

    // ====== 通用请求 ======

    /** 后 8 个字符；不足 8 位返回空串（与签名侧的降级行为一致）。 */
    private static String tail8OrEmpty(String value) {
        if (value == null || value.length() < 8) return "";
        return value.substring(value.length() - 8);
    }

    /**
     * 设备接口的业务参数表。官方对 dev/start、dev/end 的摘要覆盖这些参数本身
     * （不含 sign）。args 为空时不进摘要，与官方 OctUtil 一致。
     */
    private static java.util.LinkedHashMap<String, String> deviceSignParams(
            String did, boolean start) {
        java.util.LinkedHashMap<String, String> params = new java.util.LinkedHashMap<>();
        params.put("did", did == null ? "" : did);
        if (start) {
            params.put("upgrade", "true");
            params.put("ptype", "91");
            params.put("rcp", "false");
            params.put("cnt", "1");
        } else {
            params.put("rcp", "false");
        }
        return params;
    }

    /** 把参数表拼成不带签名的查询串（小程序通道保持官方原样）。 */
    private static String plainQuery(String path, java.util.LinkedHashMap<String, String> params) {
        StringBuilder sb = new StringBuilder(GATEWAY).append(path).append('?');
        boolean first = true;
        for (java.util.Map.Entry<String, String> entry : params.entrySet()) {
            if (!first) sb.append('&');
            first = false;
            sb.append(entry.getKey()).append('=').append(enc(entry.getValue()));
        }
        return sb.toString();
    }

    /** dev/favo 的签名参数表。 */
    private static java.util.LinkedHashMap<String, String> deviceFavoriteParams(String did, boolean remove) {
        java.util.LinkedHashMap<String, String> params = new java.util.LinkedHashMap<>();
        params.put("did", did == null ? "" : did);
        params.put("remove", remove ? "true" : "false");
        return params;
    }

    private static void get(Context ctx, final String path, final JsonCallback cb) {
        new Thread(() -> {
            Account acc = AccountStore.getCurrent(ctx);
            String token = acc != null ? acc.token : "";
            final JSONObject result;
            try {
                String body = httpRaw("GET", GATEWAY + path, null, token);
                result = new JSONObject(body);
            } catch (java.io.IOException | JSONException e) {
                cb.onResult(null, e.getMessage());
                return;
            }
            cb.onResult(result, null);
        }).start();
    }

    private static void post(final String path, final JSONObject body, final String token,
                             final JsonCallback cb) {
        new Thread(() -> {
            final JSONObject result;
            try {
                String resp = httpRaw("POST", GATEWAY + path,
                        body != null ? body.toString() : null, token);
                result = new JSONObject(resp);
            } catch (java.io.IOException | JSONException e) {
                cb.onResult(null, e.getMessage());
                return;
            }
            cb.onResult(result, null);
        }).start();
    }

    private static void requestApp(final String method, final String path,
                                   final JSONObject body, final String appToken,
                                   final JsonCallback cb) {
        requestApp(method, path, body, appToken, PROTOCOL_VERSION, cb);
    }

    private static void requestApp(final String method, final String path,
                                   final JSONObject body, final String appToken,
                                   final String version, final JsonCallback cb) {
        new Thread(() -> {
            final JSONObject result;
            try {
                String response = httpRawApp(
                        method,
                        GATEWAY + path,
                        body != null ? body.toString() : null,
                        appToken,
                        "1,1",
                        version
                );
                result = new JSONObject(response);
            } catch (java.io.IOException | JSONException e) {
                cb.onResult(null, e.getMessage());
                return;
            }
            cb.onResult(result, null);
        }).start();
    }

    private static String httpRaw(String method, String urlStr, String body, String token)
            throws java.io.IOException {
        return httpRawApp(method, urlStr, body, token, "1,5");
    }

    /** 同 httpRaw，但可指定 ApplicationType。 */
    private static String httpRawApp(String method, String urlStr, String body,
                                     String token, String appType) throws java.io.IOException {
        return httpRawApp(method, urlStr, body, token, appType,
                "1,1".equals(appType) ? PROTOCOL_VERSION : MINI_LOGIN_VERSION);
    }

    private static String httpRawApp(String method, String urlStr, String body,
                                     String token, String appType, String version) throws java.io.IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(urlStr).openConnection();
        try {
            c.setRequestMethod(method);
            c.setConnectTimeout(15000);
            c.setReadTimeout(15000);
            c.setRequestProperty("User-Agent", "1,1".equals(appType) && PROTOCOL_VERSION.equals(version)
                    ? PROTOCOL_UA : UA);
            c.setRequestProperty("Content-Type", "application/json");
            c.setRequestProperty("ApplicationType", appType);
            // 服务端 API 版本，与本应用版本独立；与项目青龙脚本保持一致。
            c.setRequestProperty("VersionCode", version);
            c.setRequestProperty("Accept-Language", "zh-Hans-CN;q=1");
            if (token != null && !token.isEmpty()) {
                c.setRequestProperty("Authorization", token);
            }
            if (body != null) {
                c.setDoOutput(true);
                OutputStream os = c.getOutputStream();
                os.write(body.getBytes("UTF-8"));
                os.flush();
                os.close();
            }
            int http = c.getResponseCode();
            if ("1,1".equals(appType) && PROTOCOL_VERSION.equals(version) && c.getDate() > 0L) {
                appServerTimeOffsetMillis = c.getDate() - System.currentTimeMillis();
            }
            BufferedReader rd = new BufferedReader(new InputStreamReader(
                    http >= 400 ? c.getErrorStream() : c.getInputStream(), "UTF-8"));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = rd.readLine()) != null) sb.append(line);
            rd.close();
            return sb.toString();
        } finally {
            c.disconnect();
        }
    }

    private static String enc(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8");
        } catch (Exception e) {
            return s;
        }
    }
}
