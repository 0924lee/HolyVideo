package com.holyvideo.app.cms

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * 列表可见卡片的详情预热。脚本通道每源最多 [PluginScriptLanes.SOURCE_LIMIT] 路，
 * 可见预取只占其中 [LIMIT] 路，留给用户点进详情和其它调用。
 * 卡片滑出 composition 会取消等待或进行中的预取，不会在队列里堆太久。
 */
internal object CmsDetailPrefetch {
    const val LIMIT = 2

    private val gate = Semaphore(LIMIT)

    suspend fun <T> runVisible(block: suspend () -> T): T {
        return gate.withPermit {
            currentCoroutineContext().ensureActive()
            block()
        }
    }
}
