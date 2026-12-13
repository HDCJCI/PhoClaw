package com.phoclaw.chat.data

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * 备份包的读写原语。
 *
 * 刻意做成**不依赖 Android** 的纯 Kotlin，只吃 `InputStream` / `OutputStream` / `File`。
 * 原因很简单：这是「用户全部数据」的出口，写坏了就是数据丢失，但真机测试很贵 ——
 * 现在可以用 JVM 直接跑断言，把路径穿越、截断包、超限解压这些情况都测一遍。
 *
 * 包结构固定：
 * ```
 * manifest.json           清单（应用标识、格式版本、条目数）
 * prefs.json              设置与凭据
 * data/<目录>/<文件名>     会话、附件、技能、定时任务、MEMORY.md
 * ```
 */
internal object BundleIo {

    const val APP_TAG = "PhoClaw"

    /** 包格式版本。加字段不用动；改结构（比如挪目录）才加一。 */
    const val FORMAT = 1

    const val MANIFEST = "manifest.json"
    const val PREFS = "prefs.json"

    /**
     * 末尾哨兵。写完所有条目后追加，回读时必须见到它。
     *
     * 光靠「条目数 ≥ 2」判断不了截断 —— 清单和设置是最先写的两个小文件，
     * 包被写了一半时它们早就完整了。哨兵放在最后，任何中途截断都会丢掉它。
     */
    const val SENTINEL = "data/.complete"

    /** 解压上限。备份理论上不会超，但压缩炸弹必须先拦住。 */
    const val MAX_UNZIPPED = 2L * 1024 * 1024 * 1024

    /** 包不对（不是本应用、格式太新、zip 损坏、路径非法）。 */
    class BadBundle(message: String) : IOException(message)

    /**
     * 条目名白名单 + 路径校验。
     *
     * 只允许清单、设置和 `data/` 前缀；`..` 与绝对路径一律拒绝 ——
     * 备份文件是可以被任何人编辑的，不校验就能用它往应用目录之外写文件。
     */
    fun isSafeEntry(name: String): Boolean {
        if (name.startsWith("/") || name.startsWith("\\")) return false
        if (name.contains("..")) return false
        if (name.contains(':')) return false
        return name == MANIFEST || name == PREFS || name.startsWith("data/")
    }

    /**
     * 写包。文本条目先写（清单、设置），文件条目随后。
     *
     * 返回写入的原始字节数（压缩前），用来在界面上告诉用户「导出了多大」。
     */
    fun write(
        out: OutputStream,
        texts: List<Pair<String, String>>,
        files: List<Pair<String, File>>,
    ): Long {
        var bytes = 0L
        ZipOutputStream(BufferedOutputStream(out, 64 * 1024)).use { zip ->
            texts.forEach { (name, text) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
                bytes += text.toByteArray(Charsets.UTF_8).size
            }
            files.forEach { (name, file) ->
                zip.putNextEntry(ZipEntry(name))
                file.inputStream().use { it.copyTo(zip, 64 * 1024) }
                zip.closeEntry()
                bytes += file.length()
            }
            zip.putNextEntry(ZipEntry(SENTINEL))
            zip.write(ByteArray(0))
            zip.closeEntry()
        }
        return bytes
    }

    /**
     * 解压到 [target]，返回写出的文件数。
     *
     * 边读边写，不把包攒在内存里 —— 附件目录上限 200 MB。
     */
    fun extract(input: InputStream, target: File, maxBytes: Long = MAX_UNZIPPED): Int {
        var count = 0
        var total = 0L
        ZipInputStream(BufferedInputStream(input, 64 * 1024)).use { zip ->
            var entry: ZipEntry? = zip.nextEntry
            val buffer = ByteArray(64 * 1024)
            while (entry != null) {
                val name = entry.name
                if (!entry.isDirectory) {
                    if (!isSafeEntry(name)) throw BadBundle("备份包含非法路径：$name")
                    val out = File(target, name)
                    out.parentFile?.mkdirs()
                    BufferedOutputStream(out.outputStream(), 64 * 1024).use { os ->
                        while (true) {
                            val read = zip.read(buffer)
                            if (read <= 0) break
                            total += read
                            if (total > maxBytes) throw BadBundle("备份解压后超过上限，已中止")
                            os.write(buffer, 0, read)
                        }
                    }
                    count++
                }
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }
        return count
    }

    /**
     * 回读校验：至少两个文件条目，且清单可读、非空。
     *
     * 存储写满时 `ZipOutputStream` 不会抛异常，只会留下半截文件。用户要到
     * 换手机那天才会发现包是坏的 —— 所以写完必须立刻读一遍。
     */
    fun verify(input: InputStream): Boolean = try {
        var entries = 0
        var manifestOk = false
        var sentinelSeen = false
        ZipInputStream(BufferedInputStream(input)).use { zip ->
            var entry: ZipEntry? = zip.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    entries++
                    if (entry.name == MANIFEST) {
                        manifestOk = zip.readBytes().isNotEmpty()
                    }
                    if (entry.name == SENTINEL) sentinelSeen = true
                }
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }
        manifestOk && sentinelSeen && entries >= 3
    } catch (e: Exception) {
        // 截断包在读条目时会直接抛 EOFException / ZipException。
        // 对调用方来说这只是一种「包不完整」，不该把异常类型泄露出去
        false
    }
}
