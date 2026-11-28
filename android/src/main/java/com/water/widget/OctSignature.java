package com.water.widget;

import java.util.Locale;

/**
 * 官方 3.1.10 协议的 keyed BLAKE3 摘要格式。
 *
 * 与旧版 3.1.9 的 MD5+硬编码盐完全不同：盐不是常量，而是由
 * 「固定前缀 + 30 秒时间档 + 账号中段 8 字符 + 端点末 8 位」现场拼出的 32 字节 key，
 * 再用 keyed BLAKE3 对 payload 求摘要并取前 16 字节的小写十六进制。
 *
 * 因此这套签名不会因为官方换盐而失效——它没有任何可轮换的静态盐。
 */
final class OctSignature {

    /** 固定前缀，官方 OctUtil 内置。 */
    private static final String KEY_PREFIX = "Ys3yx=j7";

    /** key 长度固定 32 字节：8 + 8 + 8 + 8。 */
    private static final int KEY_LENGTH = 32;

    private OctSignature() {}

    /**
     * @param payload        参与摘要的载荷
     * @param keySource      middle 片段来源：登录用手机号，设备命令用 token
     * @param endpoint       完整端点路径，如 /api/v1/acc/login
     * @param bucketSeconds  30 秒时间档的整数值
     * @return 32 位小写十六进制；无法计算时返回 null
     */
    static String sign(String payload, String keySource, String endpoint, long bucketSeconds) {
        if (payload == null || keySource == null || endpoint == null) return null;
        if (keySource.length() < 8) return null;
        int middleStart = (keySource.length() - 8) / 2;
        String middle = keySource.substring(middleStart, middleStart + 8);
        String key = KEY_PREFIX + last8Padded(Long.toString(bucketSeconds))
                + middle + endpointFragment(endpoint);
        if (key.length() != KEY_LENGTH) return null;
        byte[] digest = KeyedBlake3.keyedHash(
                key.getBytes(java.nio.charset.StandardCharsets.UTF_8),
                payload.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder(32);
        for (int i = 0; i < 16; i++) sb.append(String.format(Locale.ROOT, "%02x", digest[i] & 0xff));
        return sb.toString();
    }

    /** 端点转小写、去掉非 ASCII 字母数字，左补 0 到 8 位后取末 8 位。 */
    static String endpointFragment(String endpoint) {
        StringBuilder sb = new StringBuilder();
        for (char c : endpoint.toLowerCase(Locale.ROOT).toCharArray()) {
            if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')) sb.append(c);
        }
        return last8Padded(sb.toString());
    }

    private static String last8Padded(String value) {
        String s = value;
        while (s.length() < 8) s = "0" + s;
        return s.substring(s.length() - 8);
    }

    /** 30 秒时间档。 */
    static long bucketSeconds(long timeMillis) {
        return (timeMillis / 30_000L) * 30L;
    }
}
