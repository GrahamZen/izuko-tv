/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.feedback

import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.io.readLine
import me.him188.ani.utils.io.SystemPath
import me.him188.ani.utils.io.bufferedSource
import me.him188.ani.utils.io.inSystem
import me.him188.ani.utils.io.isRegularFile
import me.him188.ani.utils.io.list
import me.him188.ani.utils.io.name

/**
 * 故障工单的附件: 附上的性能诊断报告原文 (调用方给的 preface) 加上几段时间里的应用日志, 前面几行设备与版本信息, gzip 压缩.
 *
 * - 日志在 logsDir 下, 每个进程一份 (见 `AndroidLoggingConfigurator`): 主进程 `app`, 安卓上 BT 服务进程 `app-torrent`; 每份是按天滚动的
 *   `<名字>.<yyyy-MM-dd>.log` (保留几天), 安卓上当天的写在 `<名字>.log`. 每行以本地时间 `yyyy-MM-dd HH:mm:ss` 开头, 堆栈之类不带时间的续行
 *   跟着上一行走 (上一行在时间段里它就在).
 * - 几个进程的按时间合成一份; 同一秒里的先放主进程的.
 * - 时间段可以有好几段 (复现录制、各份性能报告各一段), 重叠的合并; 只按时间截, 不扫也不改内容 (日志本身已去掉 Cookie 之类).
 * - 截出来超过 [MAX_BYTES] 时丢前面的、留后面的: 离出问题的那一刻最近的最有用.
 */
object ReproLogBundle {
    /** [gzip] 压缩后的日志; [lines] 截到的行数; [truncated] = 太长丢了前面一部分. */
    class Bundle(val gzip: ByteArray, val lines: Int, val truncated: Boolean)

    /** 截出来最多多少字节 (压缩前); 压缩后一般不到十分之一. */
    const val MAX_BYTES = 16 * 1024 * 1024

    /** 主进程的日志名; 别的进程是 `app-<进程>` */
    private const val MAIN = "app"

    /** 一份日志文件: 名字 (组 1) 与滚动的日期 (组 2, 当天的那份没有) */
    private val LOG_FILE = Regex("""(app(?:-[\w-]+)?)(?:\.(\d{4}-\d{2}-\d{2}))?\.log""")

    /** 一条日志: 带时间的一行加后面的续行. */
    private class Entry(val time: LocalDateTime, val lines: List<String>)

    /** 截 [from]..[to] 一段, 见另一个 [build]. */
    fun build(
        logsDir: SystemPath?,
        from: LocalDateTime,
        to: LocalDateTime,
        header: List<Pair<String, String>>,
        maxBytes: Int = MAX_BYTES,
        preface: String? = null,
    ): Bundle = build(logsDir, listOf(from to to), header, maxBytes, preface)

    /**
     * 截 [windows] 里各段 (本地时间, 两头都含; 重叠的合并) 的日志. [header] 是放在最前面的几行 (`# 键: 值`), 如版本号、设备型号、用户的描述;
     * [preface] 原样放在表头之后、日志之前 (如性能诊断报告的原文). 没有时间段或没有日志目录 ([logsDir] 为 null) 时只有表头与 [preface].
     */
    fun build(
        logsDir: SystemPath?,
        windows: List<Pair<LocalDateTime, LocalDateTime>>,
        header: List<Pair<String, String>>,
        maxBytes: Int = MAX_BYTES,
        preface: String? = null,
    ): Bundle {
        val merged = merge(windows)
        val kept = ArrayDeque<String>()
        var size = 0L
        var truncated = false
        if (logsDir != null && merged.isNotEmpty()) {
            val inWindow = { time: LocalDateTime -> merged.any { (from, to) -> time >= from && time <= to } }
            val processes = filesCovering(logsDir, merged.first().first.date, merged.last().second.date)
            for (entry in mergeByTime(processes.map { files -> entriesOf(files, inWindow) })) {
                for (line in entry.lines) {
                    kept.addLast(line)
                    size += line.length + 1
                    while (size > maxBytes && kept.isNotEmpty()) {
                        size -= kept.removeFirst().length + 1
                        truncated = true
                    }
                }
            }
        }
        val text = buildString {
            for ((key, value) in header) append("# ").append(key).append(": ").append(value.replace('\n', ' ')).append('\n')
            if (preface != null) append(preface).append('\n')
            for ((from, to) in merged) append("# window: ").append(format(from)).append(" .. ").append(format(to)).append('\n')
            if (truncated) append("# truncated, earliest lines dropped\n")
            for (line in kept) append(line).append('\n')
        }
        return Bundle(gzip(text.encodeToByteArray()), kept.size, truncated)
    }

    /** 按开始排好, 重叠或相接的合成一段. */
    private fun merge(windows: List<Pair<LocalDateTime, LocalDateTime>>): List<Pair<LocalDateTime, LocalDateTime>> {
        val result = mutableListOf<Pair<LocalDateTime, LocalDateTime>>()
        for ((from, to) in windows.filter { it.first <= it.second }.sortedBy { it.first }) {
            val last = result.lastOrNull()
            if (last != null && from <= last.second) {
                if (to > last.second) result[result.lastIndex] = last.first to to
            } else {
                result += from to to
            }
        }
        return result
    }

    /** 主进程还留着的滚动日志里最早的一天; 只有安卓当天的 `app.log` 时为 `null`. 早于这一天的时间段已经截不到了. */
    fun earliestRolledDay(logsDir: SystemPath): LocalDate? =
        logFiles(logsDir).filter { it.name == MAIN }.mapNotNull { it.day }.minOrNull()

    /**
     * 时间段涉及的日志文件, 每个进程一组 (主进程在前), 组里按时间先后: 日期落在 [fromDay]..[toDay] 的滚动文件, 最后是安卓当天的那份.
     */
    private fun filesCovering(dir: SystemPath, fromDay: LocalDate, toDay: LocalDate): List<List<SystemPath>> =
        logFiles(dir)
            .filter { it.day == null || it.day in fromDay..toDay }
            .groupBy { it.name }
            .entries.sortedWith(compareBy<Map.Entry<String, List<LogFile>>>({ it.key != MAIN }, { it.key }))
            // 当天的那份 (没有日期) 排在最后
            .map { (_, files) -> files.sortedWith(compareBy<LogFile>({ it.day == null }, { it.day })).map { it.path } }

    private class LogFile(val name: String, val day: LocalDate?, val path: SystemPath)

    /** 目录里的日志文件; 日期认不出的滚动文件不算. */
    private fun logFiles(dir: SystemPath): List<LogFile> =
        runCatching { dir.list() }.getOrDefault(emptyList()).mapNotNull { p ->
            val file = p.inSystem
            if (!runCatching { file.isRegularFile() }.getOrDefault(false)) return@mapNotNull null
            val match = LOG_FILE.matchEntire(file.name) ?: return@mapNotNull null
            val dayText = match.groupValues[2]
            val day = if (dayText.isEmpty()) null else runCatching { LocalDate.parse(dayText) }.getOrNull() ?: return@mapNotNull null
            LogFile(match.groupValues[1], day, file)
        }

    /** 一个进程的日志文件 [files] (按时间先后) 里时间合 [keep] 的各条. 文件开头接着上一份的续行算上一份最后那条的. */
    private fun entriesOf(files: List<SystemPath>, keep: (LocalDateTime) -> Boolean): Sequence<Entry> = sequence {
        var time: LocalDateTime? = null
        var lines: MutableList<String>? = null
        for (file in files) {
            val text = runCatching { readLines(file) }.getOrDefault(emptyList())
            for (line in text) {
                val lineTime = timeOf(line)
                if (lineTime == null) {
                    lines?.add(line)
                    continue
                }
                lines?.let { yield(Entry(time!!, it)) }
                time = lineTime
                lines = if (keep(lineTime)) mutableListOf(line) else null
            }
        }
        lines?.let { yield(Entry(time!!, it)) }
    }

    private fun readLines(file: SystemPath): List<String> = file.bufferedSource().use { source ->
        buildList {
            while (true) add(source.readLine() ?: break)
        }
    }

    /** 几个进程的日志按时间合成一串: 各自本来就按时间排着, 每次取最早的那条; 同一秒的取排在前面的进程. */
    private fun mergeByTime(processes: List<Sequence<Entry>>): Sequence<Entry> = sequence {
        val iterators = processes.map { it.iterator() }
        val heads = iterators.map { if (it.hasNext()) it.next() else null }.toMutableList()
        while (true) {
            var next = -1
            for (i in heads.indices) {
                val head = heads[i] ?: continue
                if (next < 0 || head.time < heads[next]!!.time) next = i
            }
            if (next < 0) break
            yield(heads[next]!!)
            heads[next] = iterators[next].let { if (it.hasNext()) it.next() else null }
        }
    }

    private fun timeOf(line: String): LocalDateTime? {
        if (line.length < 19 || line[4] != '-' || line[13] != ':') return null
        return runCatching { LocalDateTime.parse(line.substring(0, 10) + "T" + line.substring(11, 19)) }.getOrNull()
    }

    private fun format(t: LocalDateTime): String {
        fun Int.pad() = toString().padStart(2, '0')
        return "${t.date} ${t.hour.pad()}:${t.minute.pad()}:${t.second.pad()}"
    }
}
