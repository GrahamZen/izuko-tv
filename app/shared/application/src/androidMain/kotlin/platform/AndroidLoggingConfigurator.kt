package me.him188.ani.app.platform

import android.util.Log
import ch.qos.logback.classic.LoggerContext
import ch.qos.logback.classic.joran.JoranConfigurator
import ch.qos.logback.core.util.StatusPrinter
import org.intellij.lang.annotations.Language
import org.slf4j.LoggerFactory
import java.io.ByteArrayInputStream

/**
 * 配 logback: 写进日志目录里这个进程自己的文件 (按天滚动, 留 3 天), 也进 logcat.
 *
 * 每个进程一份文件 ([MAIN_LOG]、[TORRENT_SERVICE_LOG]): logback 的按天滚动是每个进程各算各的, 几个进程写同一份时过了半夜各滚一次,
 * 后滚的把先滚出来的前一天整份盖掉, 先滚的那个进程之后的日志写进改了名的旧文件. 附到反馈里时按时间合成一份 (见 ui-tv 的 `ReproLogBundle`).
 */
object AndroidLoggingConfigurator {
    /** 主进程的日志: `app.log`, 滚成 `app.<yyyy-MM-dd>.log` */
    const val MAIN_LOG = "app"

    /** BT 服务进程 (`:torrent_service`) 的日志: `app-torrent.log`, 滚成 `app-torrent.<yyyy-MM-dd>.log` */
    const val TORRENT_SERVICE_LOG = "app-torrent"

    @Language("xml")
    private fun getXML(logsDir: String, name: String) = """
<configuration>
    <!-- Add `debug='true'` to the appender to enable logback debug logs -->
    <appender name="ROLLING" class="ch.qos.logback.core.rolling.RollingFileAppender" debug='true'>
        <file>$logsDir/$name.log</file>
        <rollingPolicy class="ch.qos.logback.core.rolling.TimeBasedRollingPolicy">
            <fileNamePattern>$logsDir/$name.%d{yyyy-MM-dd}.log</fileNamePattern>
            <maxHistory>3</maxHistory>
        </rollingPolicy>

        <encoder>
            <pattern>%date{yyyy-MM-dd HH:mm:ss} %-5level %logger{10} [%file:%line] %msg%n%ex
            </pattern>
        </encoder>
    </appender>

    <appender name="LOGCAT" class="ch.qos.logback.classic.android.LogcatAppender">
        <encoder>
            <pattern>%msg%n%ex%n</pattern>
        </encoder>
    </appender>

    <logger name="io.ktor.client.plugins" level="OFF" />

    <root level="TRACE">
        <appender-ref ref="ROLLING" />
        <appender-ref ref="LOGCAT" />
    </root>

    <logger name="logcatDebug" level="DEBUG">
        <appender-ref ref="LOGCAT" />
    </logger>
</configuration>
"""

    /** 日志写进 [logsDir] 下的 `<[name]>.log`. */
    fun configure(logsDir: String, name: String) {
        Log.i("AndroidLoggingConfigurator", "Configuring logback, logsDir=$logsDir, name=$name")
        LoggerFactory.getILoggerFactory().also { factory ->
            factory as LoggerContext
            factory.stop()
            kotlin.runCatching {
                JoranConfigurator().apply {
                    context = factory
                    doConfigure(ByteArrayInputStream(getXML(logsDir, name).encodeToByteArray()))
                }
            }.onFailure {
                Log.e("AndroidLoggingConfigurator", "Failed to configure logback", it)
            }
            StatusPrinter.print(factory)
        }
    }
}