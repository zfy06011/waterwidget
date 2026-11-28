package com.water.widget;

/**
 * 独立的 BLAKE3 keyed-hash 实现（32 字节 key）。
 *
 * Android 自带 MessageDigest 没有 BLAKE3，官方客户端用的是 liboct.so，
 * 重制客户端只能自实现。实现按 BLAKE3 规范的可移植子集编写：
 * 单块/多块压缩、chunk 链、二叉树父节点归并、keyed mode + ROOT 标志。
 *
 * 已用官方测试向量与真实 blake3 库逐字节对齐（见 OctSignatureTest）。
 */
final class KeyedBlake3 {

    private static final int[] IV = {
            0x6a09e667, 0xbb67ae85, 0x3c6ef372, 0xa54ff53a,
            0x510e527f, 0x9b05688c, 0x1f83d9ab, 0x5be0cd19
    };

    private static final int[] PERMUTATION = {2, 6, 3, 10, 7, 0, 4, 13, 1, 11, 12, 5, 9, 14, 15, 8};

    private static final int CHUNK_START = 1;
    private static final int CHUNK_END = 2;
    private static final int PARENT = 4;
    private static final int ROOT = 8;
    private static final int KEYED_HASH = 16;

    private static final int BLOCK_LEN = 64;
    private static final int CHUNK_LEN = 1024;

    private KeyedBlake3() {}

    static byte[] keyedHash(byte[] key, byte[] input) {
        if (key == null || key.length != 32) {
            throw new IllegalArgumentException("BLAKE3 keyedHash 需要 32 字节 key");
        }
        byte[] data = input == null ? new byte[0] : input;
        int[] keyWords = new int[8];
        System.arraycopy(words(key, 0, key.length), 0, keyWords, 0, 8);
        int chunks = Math.max(1, (int) ((data.length + (long) CHUNK_LEN - 1) / CHUNK_LEN));
        return subtree(data, keyWords, 0, chunks).root();
    }

    /**
     * 计算 [first, first+count) 这段 chunk 的根输出。
     * 注意入参是 input（待摘要数据），key 只通过 keyWords 参与压缩——早期版本把 key 当
     * input 传进来，导致所有摘要都不对。
     */
    private static Output subtree(byte[] input, int[] keyWords, int first, int count) {
        if (count == 1) {
            int offset = first * CHUNK_LEN;
            int length = Math.min(CHUNK_LEN, input.length - offset);
            int blocks = Math.max(1, (length + BLOCK_LEN - 1) / BLOCK_LEN);
            int[] cv = keyWords;
            for (int index = 0; index < blocks; index++) {
                int blockLength = Math.min(BLOCK_LEN, length - index * BLOCK_LEN);
                int flags = KEYED_HASH
                        | (index == 0 ? CHUNK_START : 0)
                        | (index == blocks - 1 ? CHUNK_END : 0);
                Output output = new Output(cv, words(input, offset + index * BLOCK_LEN, blockLength),
                        first, blockLength, flags);
                if (index == blocks - 1) return output;
                cv = output.chaining();
            }
            throw new IllegalStateException("BLAKE3 chunk 未闭合");
        }
        int leftCount = Integer.highestOneBit(count - 1);
        int[] left = subtree(input, keyWords, first, leftCount).chaining();
        int[] right = subtree(input, keyWords, first + leftCount, count - leftCount).chaining();
        int[] combined = new int[16];
        System.arraycopy(left, 0, combined, 0, 8);
        System.arraycopy(right, 0, combined, 8, 8);
        return new Output(keyWords, combined, 0, BLOCK_LEN, KEYED_HASH | PARENT);
    }

    private static final class Output {
        private final int[] cv;
        private final int[] block;
        private final long counter;
        private final int blockLength;
        private final int flags;

        Output(int[] cv, int[] block, long counter, int blockLength, int flags) {
            this.cv = cv;
            this.block = block;
            this.counter = counter;
            this.blockLength = blockLength;
            this.flags = flags;
        }

        int[] chaining() {
            int[] full = compress(cv, block, counter, blockLength, flags);
            int[] out = new int[8];
            System.arraycopy(full, 0, out, 0, 8);
            return out;
        }

        byte[] root() {
            int[] words = compress(cv, block, 0, blockLength, flags | ROOT);
            byte[] out = new byte[32];
            for (int i = 0; i < 32; i++) out[i] = (byte) (words[i / 4] >>> (8 * (i % 4)));
            return out;
        }
    }

    private static int[] words(byte[] bytes, int offset, int length) {
        int[] result = new int[16];
        for (int i = 0; i < length; i++) {
            result[i / 4] |= (bytes[offset + i] & 0xff) << (8 * (i % 4));
        }
        return result;
    }

    private static int[] compress(int[] cv, int[] block, long counter, int length, int flags) {
        int[] state = new int[16];
        System.arraycopy(cv, 0, state, 0, 8);
        state[8] = IV[0];
        state[9] = IV[1];
        state[10] = IV[2];
        state[11] = IV[3];
        state[12] = (int) counter;
        state[13] = (int) (counter >>> 32);
        state[14] = length;
        state[15] = flags;
        int[] message = block.clone();
        for (int round = 0; round < 7; round++) {
            g(state, 0, 4, 8, 12, message[0], message[1]);
            g(state, 1, 5, 9, 13, message[2], message[3]);
            g(state, 2, 6, 10, 14, message[4], message[5]);
            g(state, 3, 7, 11, 15, message[6], message[7]);
            g(state, 0, 5, 10, 15, message[8], message[9]);
            g(state, 1, 6, 11, 12, message[10], message[11]);
            g(state, 2, 7, 8, 13, message[12], message[13]);
            g(state, 3, 4, 9, 14, message[14], message[15]);
            int[] permuted = new int[16];
            for (int i = 0; i < 16; i++) permuted[i] = message[PERMUTATION[i]];
            message = permuted;
        }
        int[] out = new int[16];
        for (int i = 0; i < 16; i++) {
            out[i] = (i < 8) ? (state[i] ^ state[i + 8]) : (state[i] ^ cv[i - 8]);
        }
        return out;
    }

    private static void g(int[] state, int a, int b, int c, int d, int x, int y) {
        state[a] = state[a] + state[b] + x;
        state[d] = Integer.rotateRight(state[d] ^ state[a], 16);
        state[c] = state[c] + state[d];
        state[b] = Integer.rotateRight(state[b] ^ state[c], 12);
        state[a] = state[a] + state[b] + y;
        state[d] = Integer.rotateRight(state[d] ^ state[a], 8);
        state[c] = state[c] + state[d];
        state[b] = Integer.rotateRight(state[b] ^ state[c], 7);
    }
}
