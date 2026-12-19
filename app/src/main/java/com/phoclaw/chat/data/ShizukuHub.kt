package com.phoclaw.chat.data

import android.content.Context
import android.content.pm.PackageManager
import android.os.ParcelFileDescriptor
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import moe.shizuku.server.IShizukuService
import rikka.shizuku.Shizuku
import java.io.InputStream
import java.util.concurrent.TimeUnit

/**
 * Shizuku 集成：让 `shell` 指令以 ADB（shell，uid 2000）权限执行。
 *
 * ## 为什么需要它
 *
 * 普通应用执行的命令跑在自己的 UID 下：看不到 `/sdcard`，更不能用 `pm` `am`
 * `settings` 这些系统命令。Shizuku 的做法是：用户通过 ADB 或无线调试启动一个
 * 中间人进程，应用把命令交给它，由它代跑 —— 那个进程是 shell 身份，权限跟
 * `adb shell` 一样。
 *
 * ## 状态从哪来
 *
 * 服务什么时候起、什么时候死都是异步的（用户可能先去开 Shizuku 再回来），
 * 所以状态用 [StateFlow] 往外发，UI 订阅它。所有对 Shizuku 静态方法的调用
 * 都用 runCatching 包着：没装、没起、被拒绝，都不该让应用崩。
 */
object ShizukuHub {

    enum class State {
        /** 没装 Shizuku 应用。 */
        NOT_INSTALLED,
        /** 装了但服务没在跑（用户没启动，或者被系统杀了）。 */
        NOT_RUNNING,
        /** 服务在跑，但还没给这个应用授权。 */
        DENIED,
        /** 已授权，可以用了。 */
        GRANTED
    }

    private const val REQUEST_CODE = 4213
    private const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"

    private val _state = MutableStateFlow(State.NOT_INSTALLED)
    val state: StateFlow<State> = _state

    @Volatile
    private var started = false

    private var appContext: Context? = null

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener { refresh() }
    private val binderDeadListener = Shizuku.OnBinderDeadListener { refresh() }
    private val permissionResultListener =
        Shizuku.OnRequestPermissionResultListener { _, _ -> refresh() }

    /**
     * 在 Application.onCreate 里调一次。注册监听并刷新一次状态。
     * 重复调用没有副作用。
     */
    fun init(context: Context) {
        appContext = context.applicationContext
        if (started) return
        started = true
        runCatching {
            Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
            Shizuku.addBinderDeadListener(binderDeadListener)
            Shizuku.addRequestPermissionResultListener(permissionResultListener)
        }
        refresh()
    }

    fun refresh() {
        _state.value = computeState()
    }

    private fun computeState(): State {
        val running = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        if (!running) return if (isInstalled()) State.NOT_RUNNING else State.NOT_INSTALLED
        val granted = runCatching {
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
        return if (granted) State.GRANTED else State.DENIED
    }

    @Suppress("DEPRECATION")
    private fun isInstalled(): Boolean {
        val ctx = appContext ?: return true
        return runCatching {
            ctx.packageManager.getPackageInfo(SHIZUKU_PACKAGE, 0)
            true
        }.getOrDefault(false)
    }

    /** 当前是否可以直接用（在跑 + 已授权）。给执行侧同步判断用。 */
    fun isReady(): Boolean = runCatching {
        Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

    /**
     * 弹出 Shizuku 的授权确认框。
     * 只有「在跑但没授权」时才有效，其余状态返回 false。
     */
    fun requestPermission(): Boolean {
        refresh()
        if (_state.value != State.DENIED) return false
        return runCatching {
            Shizuku.requestPermission(REQUEST_CODE)
            true
        }.getOrDefault(false)
    }

    // ------------------------------------------------------------------ 执行

    data class ExecResult(
        val output: String,
        val exitCode: Int,
        val timedOut: Boolean
    )

    /**
     * 经 Shizuku 以 shell 身份执行一条命令。
     *
     * 用 `IShizukuService.newProcess`：13.x 的公开 API 把 `Shizuku.newProcess`
     * 从类里拿掉了（官方改推「用户服务」），但服务端接口和 AIDL 都还在，
     * 直接走 binder 的效果和 12.x 的 `Shizuku.newProcess` 一样。
     *
     * 失败一律抛异常，由调用方决定怎么兜底。
     */
    fun exec(command: String, dir: String, timeoutMs: Long, maxChars: Int): ExecResult {
        val binder = Shizuku.getBinder() ?: throw IllegalStateException("Shizuku 未运行")
        val service = IShizukuService.Stub.asInterface(binder)
        // env 传 null：沿用服务端（shell）的环境变量，PATH 等都在里面
        val remote = service.newProcess(arrayOf("/system/bin/sh", "-c", command), null, dir)

        val buffer = StringBuilder()
        val lock = Any()
        val streams: List<InputStream?> = listOf(
            ParcelFileDescriptor.AutoCloseInputStream(remote.inputStream),
            ParcelFileDescriptor.AutoCloseInputStream(remote.errorStream)
        )
        val readers = streams.filterNotNull().map { stream ->
            Thread {
                runCatching {
                    stream.bufferedReader().use { br ->
                        val chunk = CharArray(4096)
                        while (true) {
                            val n = br.read(chunk)
                            if (n < 0) break
                            synchronized(lock) {
                                if (buffer.length < maxChars) buffer.append(chunk, 0, n)
                            }
                        }
                    }
                }
            }.apply {
                isDaemon = true
                start()
            }
        }

        val finished = runCatching {
            remote.waitForTimeout(
                timeoutMs.coerceIn(1_000, 180_000),
                TimeUnit.MILLISECONDS.toString()
            )
        }.getOrDefault(false)

        if (!finished) {
            runCatching { remote.destroy() }
            readers.forEach { it.join(1_000) }
            return ExecResult(
                output = synchronized(lock) { buffer.toString() }.trim(),
                exitCode = -1,
                timedOut = true
            )
        }

        readers.forEach { it.join(2_000) }
        val exit = runCatching { remote.exitValue() }.getOrDefault(-1)
        return ExecResult(
            output = synchronized(lock) { buffer.toString() }.trim(),
            exitCode = exit,
            timedOut = false
        )
    }
}
