package online.bingzi.stars.shiro

import com.mikuac.shiro.properties.WebSocketClientProperties
import org.springframework.beans.factory.config.BeanPostProcessor
import org.springframework.stereotype.Component

/**
 * 配置绑定完成后关掉 Shiro 自带的正向连接。
 *
 * Shiro 在注册 WebSocket 时读的是 [WebSocketClientProperties.enable] 这个字段，
 * 不是环境里的原始值。只往 Environment 里压一层 false 会被后加载的配置盖掉，
 * 正向连接仍会在 refresh 期间由 `ShiroTaskPool-*` 发起。
 *
 * 用户开关仍然是 `SHIRO_CLIENT_ENABLE`。这里记住原始请求，再把字段改成 false。
 * 真正建连的是 [ShiroWebSocketClient]。
 */
@Component
class ShiroClientEnableSilencer : BeanPostProcessor {

    @Volatile
    var requested: Boolean = false

    override fun postProcessAfterInitialization(bean: Any, beanName: String): Any {
        if (bean is WebSocketClientProperties && bean.enable == true) {
            requested = true
            bean.enable = false
        }
        return bean
    }
}
