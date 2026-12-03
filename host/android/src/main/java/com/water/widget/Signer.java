package com.water.widget;

import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * 签名工具类。
 *
 * 三套签名并存，各自对应服务端不同的校验点：
 *   1. {@link #signLogin31} — acc/login 的 3.1.10 登录签名（keyed BLAKE3）
 *   2. {@link #signApp}/{@link #signMini} — acc/score/score-send 的积分结算签名（旧 MD5 算法，服务端未强制）
 *   3. {@link #signDeviceCommand} — dev/start、dev/end 的设备命令签名（keyed BLAKE3）
 *
 * 盐值全部来自 BuildConfig（由 secrets.properties 注入），源码不含密钥。
 */
public class Signer {

    /**
     * 生成签名。
     * 当 salt 为空时返回空字符串，表示签名功能未配置。
     * 本地开发者请参考项目文档实现签名算法。
     */
    static String sign(String adId, String token, String uid, String salt) {
        if (salt == null || salt.isEmpty()) {
            return "";
        }
        try {
            long now = System.currentTimeMillis();
            long n = 10 * (now / 10000);
            String e = token.length() >= 8 ? token.substring(token.length() - 8) : token;
            String t = uid.length() >= 8 ? uid.substring(uid.length() - 8) : uid;
            String raw = adId + n + e + t + salt;
            return md5(raw);
        } catch (Exception ex) {
            return "";
        }
    }

    /** 小程序 2.0.178：30 秒时间桶；与旧 App 签名分开维护。 */
    static String signMini(String adId, String token, String uid, String salt, long nowMillis) {
        if (salt == null || salt.isEmpty()) {
            throw new IllegalStateException("MINI_SIGN_SALT 未配置");
        }
        long bucket = 30 * (nowMillis / 30000);
        String tokenTail = token.substring(Math.max(0, token.length() - 8));
        String uidTail = uid.substring(Math.max(0, uid.length() - 8));
        return md5(adId + bucket + tokenTail + uidTail + salt);
    }

    /** App 3.1.9：独立盐值，传入经服务端时间校准后的毫秒数。 */
    static String signApp(String adId, String token, String uid, String salt, long serverTimeMillis) {
        if (salt == null || salt.isEmpty()) {
            throw new IllegalStateException("APP_SIGN_SALT 未配置");
        }
        long bucket = 30 * (serverTimeMillis / 30000);
        String tokenTail = token.substring(Math.max(0, token.length() - 8));
        String uidTail = uid.substring(Math.max(0, uid.length() - 8));
        return md5(adId + bucket + tokenTail + uidTail + salt);
    }

    /** protobuf-lite 的登录签名已不适用；3.1.10 改为 keyed BLAKE3（见 {@link OctSignature}）。 */
    static String signAppLogin(String phone, String smsCode, String salt) {
        // 保留旧签名入口供对照测试，实际登录走 3.1.10 的 BLAKE3 摘要。
        if (salt == null || salt.isEmpty()) {
            throw new IllegalStateException("APP_SIGN_SALT 未配置");
        }
        return md5(objcEncode("authCode=" + smsCode + "&un=" + phone + salt));
    }

    /**
     * 1,5 小程序通道的短信登录签名。
     *
     * 这条通道不验签（实测：带正确 MINI 盐、带错误 sign、完全不带 sign 三种情况，
     * 服务端都会进入业务校验并返回同一句「短信验证码错误」），所以签名缺省也不影响。
     * 保留实现是为了与 ilife798 的做法一致，且服务端日后收紧时不用再改。
     */
    static String signLogin31Mini(String phone, String smsCode, String salt) {
        if (salt == null || salt.isEmpty()) return null;
        if (phone == null || smsCode == null) return null;
        return md5(objcEncode("authCode=" + smsCode + "&un=" + phone + salt));
    }

    /**
     * 3.1.10 短信登录签名。
     *
     * {@code sign = keyedBLAKE3(key, "authCode=<码>&un=<手机号>")[0:16]}
     * key = {@code "Ys3yx=j7" + last8(bucket) + 手机号中段 8 位 + "acclogin"}。
     * 手机号既是 key 片段来源，也是载荷里的 un；验证码保留前导零。
     */
    static String signLogin31(String phone, String smsCode, long nowMillis) {
        if (phone == null || phone.length() < 8 || smsCode == null || smsCode.isEmpty()) return null;
        return OctSignature.sign("authCode=" + smsCode + "&un=" + phone, phone,
                "/api/v1/acc/login", OctSignature.bucketSeconds(nowMillis));
    }

    /** 3.1.10 设备命令签名（dev/start、dev/end）。 */
    static String signDeviceCommand(java.util.Map<String, String> params, String token,
                                    String uid, String endpoint, long serverTimeMillis) {
        if (serverTimeMillis <= 0L) return null;
        if (token == null || token.length() < 8) return null;
        if (uid == null || uid.length() < 8) return null;
        long bucket = OctSignature.bucketSeconds(serverTimeMillis);
        // 官方 OctUtil 按键排序；args 为空时不参与摘要，非空先做 UTF-8 表单编码
        java.util.TreeMap<String, String> sorted = new java.util.TreeMap<>(params);
        StringBuilder payload = new StringBuilder();
        for (java.util.Map.Entry<String, String> entry : sorted.entrySet()) {
            String key = entry.getKey();
            String value = entry.getValue();
            if ("args".equals(key)) {
                if (value == null || value.isEmpty()) continue;
                if (payload.length() > 0) payload.append('&');
                payload.append("args=").append(enc(value));
                continue;
            }
            if (value == null) continue;
            if (payload.length() > 0) payload.append('&');
            payload.append(key).append('=').append(value);
        }
        payload.append(bucket);
        payload.append(tail8(token));
        payload.append(tail8(uid));
        return OctSignature.sign(payload.toString(), token, endpoint, bucket);
    }

    /**
     * 3.1.10 积分结算（score-send）签名。
     *
     * 与 3.1.9 的差异只有两点：分桶方式相同（30 秒），但摘要换成 keyed BLAKE3，
     * 且 key 由 token 现场派生——没有静态盐。载荷里 adId 可能是 `k=v&k=v` 形式，
     * 官方按 `=` 前的键名排序后重新拼接。
     *
     * @param adId   任务标识；含 `&` 时按官方规则排序
     * @param bucket 已算好的 30 秒时间档（秒）
     */
    static String signScoreSend31(String adId, String token, String uid, long bucketSeconds) {
        if (adId == null || adId.isEmpty()) return null;
        if (token == null || token.length() < 8) return null;
        if (uid == null || uid.length() < 8) return null;
        String normalized = normalizeScoreIdentity(adId);
        String payload = normalized + bucketSeconds + tail8(token) + tail8(uid);
        return OctSignature.sign(payload, token, "/api/v1/acc/score/score-send", bucketSeconds);
    }

    /** 官方 OctUtil 按 `=` 前的键名排序；同键保持原顺序。 */
    private static String normalizeScoreIdentity(String adId) {
        String[] parts = adId.split("&");
        if (parts.length <= 1) return adId;
        String[] sorted = parts.clone();
        java.util.Arrays.sort(sorted, new java.util.Comparator<String>() {
            @Override
            public int compare(String left, String right) {
                return keyOf(left).compareTo(keyOf(right));
            }
        });
        return String.join("&", sorted);
    }

    private static String keyOf(String pair) {
        int index = pair.indexOf('=');
        return index < 0 ? pair : pair.substring(0, index);
    }

    private static String enc(String value) {
        try {
            return java.net.URLEncoder.encode(value, "UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            return value;
        }
    }

    /** 后 8 个字符；不足 8 位返回空串（官方降级行为）。 */
    private static String tail8(String value) {
        if (value == null || value.length() < 8) return "";
        return value.substring(value.length() - 8);
    }


    /**
     * 官方 ObjC 的百分号编码：放行字母数字与 `- . _ ~ ! $ & ' ( ) * + ; = ? @ /`，
     * 其余按 UTF-8 字节编码为 %XX（大写十六进制）。签名因此不会把 `=`、`&` 转义。
     */
    static String objcEncode(String input) {
        if (input == null) return "";
        StringBuilder sb = new StringBuilder(input.length() + 16);
        byte[] bytes;
        try {
            bytes = input.getBytes("UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            return input;
        }
        for (byte b : bytes) {
            int value = b & 0xff;
            if (isUnreserved(value)) {
                sb.append((char) value);
            } else {
                sb.append('%').append(String.format("%02X", value));
            }
        }
        return sb.toString();
    }

    private static boolean isUnreserved(int c) {
        boolean alnum = (c >= '0' && c <= '9') || (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z');
        if (alnum) return true;
        switch (c) {
            case '-': case '.': case '_': case '~': case '!': case '$': case '&': case '\'':
            case '(': case ')': case '*': case '+': case ';': case '=': case '?': case '@':
            case '/':
                return true;
            default:
                return false;
        }
    }

    private static String md5(String s) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            byte[] d = md.digest(s.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format("%02x", b & 0xff));
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }
}
