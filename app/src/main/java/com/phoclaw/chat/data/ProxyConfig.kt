package com.phoclaw.chat.data

import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI

/**
 * 出站请求走哪条路。
 *
 * Android 会自动读「系统代理」，但那个代理只包含两样东西：Wi-Fi 设置里手填的
 * 那一项，以及 VPN 通过 `VpnService` 主动注册的那一项。Clash、v2rayNG 这类工具
 * 在手机上多数只开 TUN 模式 —— 所有流量由虚拟网卡接管，并不注册 HTTP 代理。
 * 于是应用拿到的答案是「没有代理」，直连出去，再由 TUN 的路由规则决定去哪。
 *
 * 这就是「开了 VPN 反而连不上」的典型成因：分流规则把请求送到了一个连不通的
 * 节点，而应用这一侧没有任何旋钮可以干预。给用户一个手动指定代理的地方，
 * 等于把这条路的控制权还回去。
 */
data class ProxyConfig(
    val mode: Mode = Mode.SYSTEM,
    val protocol: Protocol = Protocol.HTTP,
    val host: String = "",
    val port: Int = 0,
) {
    enum class Mode {
        /** 用系统给的代理（默认，和没加这个功能前完全一致）。 */
        SYSTEM,

        /** 无视系统代理，直接连。挂 VPN 但不想让它插手时用。 */
        DIRECT,

        /** 手动指定 HTTP / SOCKS5 代理。 */
        MANUAL,
    }

    enum class Protocol { HTTP, SOCKS }

    /** 手动模式下配置是否完整。 */
    val isReady: Boolean
        get() = mode == Mode.MANUAL && host.isNotBlank() && port in 1..65535

    fun describe(): String = when (mode) {
        Mode.SYSTEM -> "跟随系统"
        Mode.DIRECT -> "直连（不用系统代理）"
        Mode.MANUAL -> if (isReady) "${protocol.name.lowercase()} ${host.trim()}:$port" else "手动（还没填完）"
    }

    /** 返回给用户看的错误，null 表示可用。 */
    fun validate(): String? = when {
        mode != Mode.MANUAL -> null
        host.isBlank() -> "请填代理地址，例如 127.0.0.1:7890"
        port !in 1..65535 -> "端口要在 1-65535 之间"
        else -> null
    }

    /**
     * 转成 OkHttp 认的 [Proxy]。
     *
     * 地址用 `createUnresolved`：SOCKS5 下域名交给代理解析，本地 DNS 被 VPN
     * 的 fake-ip 污染时仍然能连对；HTTP 代理下 OkHttp 自己会解析，没有坏处。
     */
    fun toProxy(): Proxy? {
        if (!isReady) return null
        val type = if (protocol == Protocol.SOCKS) Proxy.Type.SOCKS else Proxy.Type.HTTP
        return Proxy(type, InetSocketAddress.createUnresolved(host.trim(), port))
    }

    companion object {
        /** 主机:端口。IPv6 写成 `[::1]:7890`。 */
        private val HOST_PORT = Regex("""^(.+):(\d{1,5})$""")

        /**
         * 解析输入框里的文本。
         *
         * 接受 `127.0.0.1:7890`、`http://127.0.0.1:7890`、`socks5://127.0.0.1:7891`、
         * `[::1]:7890`。
         *
         * 不接受「只写主机不写端口」—— 猜一个默认端口比让用户补一次更糟，
         * 猜错了的表现是「连上了，但没有流量」，比直接报错难查得多。
         *
         * @return 解析成功返回 (协议, 主机, 端口)，失败返回 null
         */
        fun parse(input: String): Triple<Protocol, String, Int>? {
            var text = input.trim()
            if (text.isEmpty()) return null

            var protocol = Protocol.HTTP
            when {
                text.startsWith("socks5://", ignoreCase = true) ||
                        text.startsWith("socks://", ignoreCase = true) -> {
                    protocol = Protocol.SOCKS
                    text = text.substringAfter("://")
                }

                text.startsWith("http://", ignoreCase = true) -> {
                    text = text.substringAfter("://")
                }

                text.contains("://") -> return null
            }

            text = text.trimEnd('/')
            val match = HOST_PORT.matchEntire(text) ?: return null
            val host = match.groupValues[1].trim().removeSurrounding("[", "]")
            val port = match.groupValues[2].toIntOrNull() ?: return null
            if (host.isBlank() || port !in 1..65535) return null
            return Triple(protocol, host, port)
        }
    }
}

/**
 * 全进程共享的代理策略。
 *
 * 六个网络客户端各自持有一个构建好的 `OkHttpClient`，但代理是运行期会变的东西，
 * 重建客户端既费事又容易漏。这里挂一个动态 [ProxySelector]：每次请求时读一次
 * 当前配置，配置改了立刻生效，不需要动任何客户端。
 */
object ProxyHub {

    @Volatile
    private var config: ProxyConfig = ProxyConfig()

    fun update(next: ProxyConfig) {
        config = next
    }

    fun snapshot(): ProxyConfig = config

    val selector: ProxySelector = object : ProxySelector() {

        override fun select(uri: URI): List<Proxy> {
            val current = config
            return when (current.mode) {
                ProxyConfig.Mode.DIRECT -> listOf(Proxy.NO_PROXY)

                ProxyConfig.Mode.MANUAL ->
                    // 手动模式填坏了就退回系统，而不是抛异常 —— 用户正在改设置，
                    // 这一刻的请求失败应该是「按旧规则走」，不是「整个应用不能用」。
                    current.toProxy()?.let { listOf(it) } ?: systemProxies(uri)

                ProxyConfig.Mode.SYSTEM -> systemProxies(uri)
            }
        }

        override fun connectFailed(uri: URI?, sa: SocketAddress?, ioe: IOException?) {
            // OkHttp 会自己换下一个路由重试，这里不需要额外记录
        }

        /** 委托给系统选择器；它可能返回 null（某些定制 ROM）或空列表。 */
        private fun systemProxies(uri: URI): List<Proxy> {
            val defaults = runCatching { ProxySelector.getDefault()?.select(uri) }.getOrNull()
            return if (defaults.isNullOrEmpty()) listOf(Proxy.NO_PROXY) else defaults
        }
    }
}
