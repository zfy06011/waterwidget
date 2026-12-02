package com.water.widget.plugin.weilai.util

/**
 * 预览 Surface 供给的状态机。
 *
 * ## 为什么单独抽出来
 *
 * 真机上扫码黑屏的根因在 [com.water.widget.plugin.weilai.ScanActivity]：
 * 旧实现收到 `SurfaceRequest` 才去注册 `SurfaceHolder.Callback` 等
 * `surfaceCreated`，但 `SurfaceView` 往往**已经创建过** Surface，系统
 * 不会补发那个事件 —— `provideSurface` 永远不执行，CameraX 拿不到
 * Surface，画面纯黑。
 *
 * 这段逻辑全是「暂存 / 顶替 / 何时可以供给」的判断，不碰 Android 类型，
 * 所以抽到这里用单元测试把时序钉死。Activity 只负责把真实
 * `SurfaceRequest` 与 Surface 有效状态喂进来。
 *
 * ## 状态规则
 *
 * 1. 同时**最多只保留一个**待供给请求，新的顶掉旧的（旧的那一路画面已作废）；
 * 2. 只有「有请求 **且** Surface 有效」时才该供给；
 * 3. 供给后请求立即消费掉，不会重复供给；
 * 4. 被顶掉或丢弃的请求需要外部调用 `willNotProvideSurface()`，由 Activity 负责，
 *    这里只通过 [take] 把"该作废谁"告诉调用方。
 */
internal class SurfaceCoordinator {

    /** 当前待供给的请求标识；null 表示没有待处理请求。 */
    private var pending: Any? = null

    /** 是否已有待供给请求。 */
    val hasPending: Boolean get() = pending != null

    /**
     * 登记一个新的 SurfaceRequest。
     *
     * @param request 请求标识（Activity 传真实的 `SurfaceRequest`）。
     * @return 被顶掉的旧请求；没有旧请求时返回 null。调用方应把返回的
     *         旧请求标记为 `willNotProvideSurface()`。
     */
    fun offer(request: Any): Any? {
        val previous = pending
        pending = request
        return previous?.takeIf { it !== request }
    }

    /**
     * 当前是否应该把 Surface 供给出去。
     *
     * @param surfaceValid 底层 Surface 是否有效。
     */
    fun shouldProvide(surfaceValid: Boolean): Boolean =
        pending != null && surfaceValid

    /**
     * 取出待供给请求并清空。
     *
     * 返回非 null 表示调用方应立刻 `provideSurface`；返回 null 表示
     * 没有可供给的请求（可能已被消费，或从未登记）。
     */
    fun take(): Any? {
        val request = pending
        pending = null
        return request
    }

    /** 丢弃待处理请求（Activity 销毁时用），返回应作废的请求。 */
    fun discard(): Any? = take()
}
