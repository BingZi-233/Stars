package online.bingzi.stars.shiro

import com.mikuac.shiro.adapter.WebSocketClientHandler
import com.mikuac.shiro.core.BotContainer
import com.mikuac.shiro.core.BotFactory
import com.mikuac.shiro.core.CoreEvent
import com.mikuac.shiro.handler.ActionHandler
import com.mikuac.shiro.handler.EventHandler
import com.mikuac.shiro.properties.WebSocketClientProperties
import com.mikuac.shiro.properties.WebSocketProperties
import com.mikuac.shiro.properties.WebSocketServerProperties
import com.mikuac.shiro.task.ShiroAsyncTask
import online.bingzi.stars.plugin.bridge.BotContainerInitializer
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.boot.context.event.ApplicationReadyEvent
import org.springframework.context.event.ContextClosedEvent
import org.springframework.context.event.EventListener
import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor
import org.springframework.stereotype.Component
import org.springframework.web.socket.WebSocketSession
import org.springframework.web.socket.WebSocketHttpHeaders
import org.springframework.web.socket.client.WebSocketConnectionManager
import org.springframework.web.socket.client.standard.StandardWebSocketClient
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * 在 Spring 完全就绪之后再建立 Shiro 正向 WebSocket。
 *
 * 插件先完成加载（[Order] 0），这里用最低优先级启动，保证第一条事件到达时
 * 上下文已经 active，`@Async` 可以取到 `shiroTaskExecutor`。
 */
@Component
class ShiroWebSocketClient(
    private val clientRequest: ShiroClientEnableSilencer,
    private val clientProperties: WebSocketClientProperties,
    private val wsProperties: WebSocketProperties,
    private val serverProperties: WebSocketServerProperties,
    private val initializer: BotContainerInitializer,
    private val eventHandler: EventHandler,
    private val botFactory: BotFactory,
    private val actionHandler: ActionHandler,
    private val shiroAsyncTask: ShiroAsyncTask,
    private val botContainer: BotContainer,
    private val coreEvent: CoreEvent,
    @Qualifier("shiroTaskExecutor") private val shiroTaskExecutor: ThreadPoolTaskExecutor,
) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val connection = AtomicReference<WebSocketConnectionManager?>(null)
    private val scheduler = AtomicReference<ScheduledExecutorService?>(null)

    @Order(Ordered.LOWEST_PRECEDENCE)
    @EventListener(ApplicationReadyEvent::class)
    fun start() {
        if (!clientRequest.requested) return
        if (serverProperties.enable == true) {
            log.error("SHIRO_SERVER_ENABLE 与 SHIRO_CLIENT_ENABLE 不能同时为 true，已跳过正向 WebSocket")
            return
        }
        val url = clientProperties.url?.trim().orEmpty()
        if (url.isEmpty()) {
            log.error("已开启正向 WebSocket，但 SHIRO_CLIENT_URL 为空")
            return
        }

        val handler = InjectingWebSocketClientHandler(
            eventHandler,
            botFactory,
            actionHandler,
            shiroAsyncTask,
            botContainer,
            coreEvent,
            wsProperties,
            shiroTaskExecutor,
            initializer,
        )
        val manager = WebSocketConnectionManager(StandardWebSocketClient(), handler, url)
        val token = wsProperties.accessToken
        if (!token.isNullOrEmpty()) {
            val headers = WebSocketHttpHeaders()
            headers.add("Authorization", token)
            manager.setHeaders(headers)
        }
        manager.setAutoStartup(false)

        val interval = (clientProperties.reconnectInterval ?: DEFAULT_RECONNECT_SECONDS).coerceAtLeast(1).toLong()
        val executor = Executors.newSingleThreadScheduledExecutor { runnable ->
            Thread(runnable, "stars-shiro-ws").apply { isDaemon = true }
        }
        connection.set(manager)
        scheduler.set(executor)
        executor.scheduleWithFixedDelay({
            runCatching {
                if (!manager.isConnected) manager.startInternal()
            }.onFailure { log.error("正向 WebSocket 连接失败: {}", url, it) }
        }, 0, interval, TimeUnit.SECONDS)
        log.info("应用已就绪，开始连接正向 WebSocket {}，重连间隔 {} 秒", url, interval)
    }

    @EventListener(ContextClosedEvent::class)
    fun stop() {
        scheduler.getAndSet(null)?.shutdownNow()
        connection.getAndSet(null)?.let { manager ->
            runCatching { manager.stop() }
                .onFailure { log.warn("关闭正向 WebSocket 失败", it) }
        }
    }

    private class InjectingWebSocketClientHandler(
        eventHandler: EventHandler,
        botFactory: BotFactory,
        actionHandler: ActionHandler,
        shiroAsyncTask: ShiroAsyncTask,
        botContainer: BotContainer,
        coreEvent: CoreEvent,
        wsProp: WebSocketProperties,
        shiroTaskExecutor: ThreadPoolTaskExecutor,
        private val initializer: BotContainerInitializer,
    ) : WebSocketClientHandler(
        eventHandler,
        botFactory,
        actionHandler,
        shiroAsyncTask,
        botContainer,
        coreEvent,
        wsProp,
        shiroTaskExecutor,
    ) {
        override fun afterConnectionEstablished(session: WebSocketSession) {
            super.afterConnectionEstablished(session)
            initializer.ensureAttached()
        }
    }

    companion object {
        private const val DEFAULT_RECONNECT_SECONDS = 5
    }
}
