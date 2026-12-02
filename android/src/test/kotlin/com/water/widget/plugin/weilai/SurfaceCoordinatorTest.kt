package com.water.widget.plugin.weilai

import com.water.widget.plugin.weilai.util.SurfaceCoordinator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 扫码预览的 Surface 供给时序测试。
 *
 * ## 背景
 *
 * 真机截图显示扫码页**整屏黑**，底部按钮正常。根因是旧实现收到
 * `SurfaceRequest` 后才去注册 `SurfaceHolder.Callback` 等 `surfaceCreated`；
 * 而 `startCamera()` 在 `onCreate` 就跑，此时 `SurfaceView` 早已创建完毕，
 * 系统**不会补发** `surfaceCreated`，于是 `provideSurface` 永不执行。
 *
 * 这些断言把这个时序钉死：只要「有请求 + Surface 有效」就必须能供给，
 * 不再依赖某个可能已经错过的回调。
 */
class SurfaceCoordinatorTest {

    /** 模拟 SurfaceRequest 的占位对象。 */
    private class FakeRequest(val name: String) {
        override fun toString(): String = name
    }

    @Test
    fun `Surface 已有效时立刻可以供给`() {
        val c = SurfaceCoordinator()
        val request = FakeRequest("r1")
        c.offer(request)

        // 关键：不需要等任何"创建"事件，只要 Surface 有效就该给。
        assertTrue("有请求且 Surface 有效时必须可供给", c.shouldProvide(surfaceValid = true))
        assertSame(request, c.take())
    }

    @Test
    fun `Surface 未有效时不能供给`() {
        val c = SurfaceCoordinator()
        c.offer(FakeRequest("r1"))
        assertFalse(c.shouldProvide(surfaceValid = false))
        // 但请求要留着，等 Surface 就绪后还能用。
        assertTrue(c.hasPending)
    }

    @Test
    fun `没有请求时不能供给`() {
        val c = SurfaceCoordinator()
        assertFalse(c.shouldProvide(surfaceValid = true))
        assertNull(c.take())
    }

    @Test
    fun `供给一次后即消费，不会重复供给`() {
        val c = SurfaceCoordinator()
        c.offer(FakeRequest("r1"))
        assertSame("r1", (c.take() as FakeRequest).name)

        // 第二次不应再拿到同一个请求 —— 重复 provideSurface 会让 CameraX 报错。
        assertFalse(c.shouldProvide(surfaceValid = true))
        assertNull(c.take())
        assertFalse(c.hasPending)
    }

    @Test
    fun `新请求顶掉旧请求并返回旧的供作废`() {
        val c = SurfaceCoordinator()
        val first = FakeRequest("r1")
        val second = FakeRequest("r2")

        assertNull("第一个请求没有前驱", c.offer(first))
        val displaced = c.offer(second)

        assertSame("被顶掉的应是第一个", first, displaced)
        assertSame("留下的是新请求", second, c.take())
    }

    @Test
    fun `重复 offer 同一个请求不返回自身`() {
        val c = SurfaceCoordinator()
        val request = FakeRequest("r1")
        c.offer(request)
        // 同一个对象再登记一次，不该把自己当成"被顶掉的"去作废。
        assertNull(c.offer(request))
        assertSame(request, c.take())
    }

    @Test
    fun `销毁时 discard 返回待作废请求`() {
        val c = SurfaceCoordinator()
        val request = FakeRequest("r1")
        c.offer(request)
        assertSame(request, c.discard())
        assertFalse(c.hasPending)
        // 再 discard 一次应为空，Activity 的 onDestroy 可能重复调用。
        assertNull(c.discard())
    }

    @Test
    fun `连续多轮请求都能各取所需`() {
        // 模拟换绑：上一轮已 take() 消费掉，所以新一轮没有"被顶掉的"。
        val c = SurfaceCoordinator()
        repeat(3) { round ->
            val request = FakeRequest("r$round")
            assertNull("上一轮已消费，不该再顶掉谁", c.offer(request))
            assertTrue(c.shouldProvide(surfaceValid = true))
            assertEquals("r$round", (c.take() as FakeRequest).name)
        }
    }

    @Test
    fun `未消费的旧请求会被新一轮顶掉`() {
        // 这才是真实的换绑场景：上一轮的 Surface 还没等到有效就来了新请求。
        val c = SurfaceCoordinator()
        val stale = FakeRequest("stale")
        c.offer(stale)
        // 不等 Surface 有效，直接来新请求。
        val fresh = FakeRequest("fresh")
        assertSame("旧请求必须被交回以便作废", stale, c.offer(fresh))
        assertEquals("fresh", (c.take() as FakeRequest).name)
    }
}
