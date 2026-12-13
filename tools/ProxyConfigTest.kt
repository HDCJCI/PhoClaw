package com.phoclaw.chat.data

import java.net.Proxy
import java.net.URI

/**
 * [ProxyConfig] 的逻辑自检。
 *
 * 为什么单独测这一段：代理填错的后果是**全部网络请求失效**，而用户的感受是
 * 「软件坏了」。地址解析器本身很小，但它的边界（缺端口、端口越界、IPv6、
 * 大小写、未知协议）全是靠猜的 —— 猜错一次，用户就得对着一个空白对话框发呆。
 *
 * 不依赖 Android，只吃 java.net，所以能在 JVM 上直接跑。
 */
object ProxyConfigTest {

    private var passed = 0
    private var failed = 0

    private fun eq(name: String, expect: Any?, actual: Any?) {
        if (expect == actual) {
            passed++
        } else {
            failed++
            println("  FAIL  $name\n        期望 <$expect>\n        实际 <$actual>")
        }
    }

    private fun check(name: String, condition: Boolean) = eq(name, true, condition)

    @JvmStatic
    fun main(args: Array<String>) {
        println("== 地址解析：正常形态")

        ProxyConfig.parse("127.0.0.1:7890")?.let {
            eq("普通地址 → 协议", ProxyConfig.Protocol.HTTP, it.first)
            eq("普通地址 → 主机", "127.0.0.1", it.second)
            eq("普通地址 → 端口", 7890, it.third)
        } ?: eq("普通地址应能解析", "可解析", "null")

        ProxyConfig.parse("socks5://127.0.0.1:7891")?.let {
            eq("socks5 前缀 → 协议", ProxyConfig.Protocol.SOCKS, it.first)
            eq("socks5 前缀 → 端口", 7891, it.third)
        } ?: eq("socks5 应能解析", "可解析", "null")

        ProxyConfig.parse("http://proxy.lan:8080")?.let {
            eq("http 前缀 → 协议", ProxyConfig.Protocol.HTTP, it.first)
            eq("http 前缀 → 主机", "proxy.lan", it.second)
        } ?: eq("http 前缀应能解析", "可解析", "null")

        ProxyConfig.parse("[::1]:7890")?.let {
            eq("IPv6 → 主机去掉方括号", "::1", it.second)
            eq("IPv6 → 端口", 7890, it.third)
        } ?: eq("IPv6 应能解析", "可解析", "null")

        ProxyConfig.parse("  SOCKS5://10.0.0.2:1080  ")?.let {
            eq("大小写与首尾空格 → 协议", ProxyConfig.Protocol.SOCKS, it.first)
            eq("大小写与首尾空格 → 主机", "10.0.0.2", it.second)
        } ?: eq("大小写与空格应容忍", "可解析", "null")

        println("== 地址解析：该拒绝的")

        eq("只有主机没有端口", null, ProxyConfig.parse("127.0.0.1"))
        eq("空串", null, ProxyConfig.parse(""))
        eq("纯空白", null, ProxyConfig.parse("   "))
        eq("未知协议", null, ProxyConfig.parse("ftp://127.0.0.1:21"))
        eq("端口 0", null, ProxyConfig.parse("127.0.0.1:0"))
        eq("端口越界", null, ProxyConfig.parse("127.0.0.1:70000"))

        println("== 校验与转换")

        eq("跟随系统不需要地址", null, ProxyConfig(ProxyConfig.Mode.SYSTEM).validate())
        eq("直连不需要地址", null, ProxyConfig(ProxyConfig.Mode.DIRECT).validate())
        check("手动空地址要报错", ProxyConfig(ProxyConfig.Mode.MANUAL).validate() != null)
        eq(
            "手动填完不报错", null,
            ProxyConfig(ProxyConfig.Mode.MANUAL, ProxyConfig.Protocol.HTTP, "127.0.0.1", 7890)
                .validate()
        )

        val http = ProxyConfig(ProxyConfig.Mode.MANUAL, ProxyConfig.Protocol.HTTP, "127.0.0.1", 7890)
        eq("HTTP → Proxy.Type.HTTP", Proxy.Type.HTTP, http.toProxy()?.type())
        val socks = ProxyConfig(ProxyConfig.Mode.MANUAL, ProxyConfig.Protocol.SOCKS, "127.0.0.1", 7891)
        eq("SOCKS → Proxy.Type.SOCKS", Proxy.Type.SOCKS, socks.toProxy()?.type())
        eq("没填完不产生代理对象", null, ProxyConfig(ProxyConfig.Mode.MANUAL).toProxy())
        eq("系统模式不产生代理对象", null, ProxyConfig(ProxyConfig.Mode.SYSTEM).toProxy())

        println("== 选择器")

        val uri = URI("https://api.deepseek.com/v1/chat/completions")

        ProxyHub.update(ProxyConfig(ProxyConfig.Mode.DIRECT))
        eq("直连 → NO_PROXY", Proxy.NO_PROXY, ProxyHub.selector.select(uri).first())

        ProxyHub.update(http)
        ProxyHub.selector.select(uri).first().let {
            eq("手动 → 代理类型", Proxy.Type.HTTP, it.type())
            check("手动 → 带地址", it.address() != null)
        }

        ProxyHub.update(ProxyConfig(ProxyConfig.Mode.MANUAL, ProxyConfig.Protocol.HTTP, "", 0))
        check(
            "手动填坏时退回系统，而不是抛异常",
            ProxyHub.selector.select(uri).isNotEmpty()
        )

        ProxyHub.update(ProxyConfig(ProxyConfig.Mode.SYSTEM))
        check("跟随系统 → 能返回结果", ProxyHub.selector.select(uri).isNotEmpty())

        println("== 界面文案")

        eq("描述：跟随系统", "跟随系统", ProxyConfig(ProxyConfig.Mode.SYSTEM).describe())
        eq("描述：直连", "直连（不用系统代理）", ProxyConfig(ProxyConfig.Mode.DIRECT).describe())
        eq("描述：手动", "http 127.0.0.1:7890", http.describe())

        println()
        println("----")
        println("通过 $passed 项，失败 $failed 项")
        if (failed > 0) kotlin.system.exitProcess(1)
    }
}
