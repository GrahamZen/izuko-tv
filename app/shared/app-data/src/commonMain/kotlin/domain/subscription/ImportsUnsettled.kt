package me.him188.ani.app.domain.subscription

import me.him188.ani.app.domain.subscription.schedule.SelectionProgress

/**
 * N1 导入 (批量订阅) 的这一批里还没有首轮结论的作品: 「已查到版本」的通知等这一批都有了首轮结论才更新一次时刻.
 *
 * 算在里面的: 还在导入队列里 (还没写进订阅, 在取分集) 的; 已经订上、订它的那次选版本请求来自导入 ([SubscriptionOrigin.Import]) 而还没有首轮结论的.
 * 首轮结论: 挑定了版本、记了查完没有, 或协调器在这一次请求以后的一轮里看过它 ([SelectionProgress.looked]) 而它不在查、也不是排着等轮到 ——
 * 排成了延后再选 (J3.3, 再来时刻晚于那一轮)、或此刻不用选 (没开播、没有能查的集). 从导入队列写进订阅到协调器第一次看到它之间照第二种算在里面, 中间没有缝.
 */
internal fun importsUnsettledOf(state: SubscriptionsState, progress: SelectionProgress): Set<Int> {
    val unsettled = state.device.imports.mapTo(HashSet()) { it.subjectId }
    val selecting = progress.current.mapTo(HashSet()) { it.subjectId }
    val waiting = progress.queued.filter { it.retryAtMillis <= progress.atMillis }.mapTo(HashSet()) { it.subjectId }
    for ((id, subject) in state.subjects) {
        val selection = subject.selection
        val request = selection.request ?: continue
        if (request.origin != SubscriptionOrigin.Import) continue
        if (selection.version.auto != null || selection.version.miss != null) continue
        val seen = id in progress.looked && progress.atMillis >= request.requestedAtMillis
        if (!seen || id in selecting || id in waiting) unsettled += id
    }
    return unsettled
}
