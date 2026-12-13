package com.phoclaw.chat.data

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * 备份包读写（[BundleIo]）的独立验证程序。
 *
 * 为什么值得单独测：这段代码的失败方式是**静默的**。包写坏、少写了目录、
 * 把 `../../` 当成正常文件名 —— 导出时一切正常，用户要到换手机、
 * 卸载重装之后才发现数据打不开，那时现场早就没了。
 *
 * 另一类失败更隐蔽：磁盘写满时 `ZipOutputStream` 不抛异常，只留下一个
 * 前半截完好的包。所以这里专门构造「截断包」，确认 [BundleIo.verify]
 * 能认出来。
 *
 * 断言全部是手算的期望值，不跑一遍看输出对不对。
 */
object BundleIoTest {

    private var passed = 0
    private var failed = 0

    @JvmStatic
    fun main(args: Array<String>) {
        val tmp = File(System.getProperty("java.io.tmpdir"), "phoclaw-bundle-${System.nanoTime()}")
        tmp.mkdirs()

        // ---------------- 正常往返

        val nested = File(tmp, "src/data/conversations").apply { mkdirs() }
        val conversation = File(nested, "abc.json").apply {
            writeText("""{"title":"测试会话","messages":[]}""")
        }
        val memory = File(tmp, "src/MEMORY.md").apply {
            writeText("- 用户喜欢 Kotlin\n- 在做 PhoClaw\n")
        }

        val texts = listOf(
            BundleIo.MANIFEST to """{"app":"PhoClaw","format":1}""",
            BundleIo.PREFS to """{"keep_recent":6}""",
        )
        val files = listOf(
            "data/conversations/abc.json" to conversation,
            "data/MEMORY.md" to memory,
        )

        val buffer = ByteArrayOutputStream()
        val written = BundleIo.write(buffer, texts, files)
        val expectedBytes = texts.sumOf { it.second.toByteArray(Charsets.UTF_8).size.toLong() } +
                conversation.length() + memory.length()
        expect("write 返回压缩前字节数", expectedBytes, written)

        val raw = buffer.toByteArray()
        expectTrue("verify 正常包", BundleIo.verify(ByteArrayInputStream(raw)))

        val out = File(tmp, "out").apply { mkdirs() }
        val count = BundleIo.extract(ByteArrayInputStream(raw), out)
        expect("extract 条目数（2 文本 + 2 文件 + 哨兵）", 5, count)
        expect("会话内容一致", conversation.readText(), File(out, "data/conversations/abc.json").readText())
        expect("记忆内容一致", memory.readText(), File(out, "data/MEMORY.md").readText())
        expect("清单内容一致", texts[0].second, File(out, "manifest.json").readText())
        expect("设置内容一致", texts[1].second, File(out, "prefs.json").readText())
        expectTrue("哨兵条目落地", File(out, BundleIo.SENTINEL).isFile)

        // ---------------- 截断包
        // 截到 30%：连哨兵都写不全，必须判为不完整

        val truncated = raw.copyOf(raw.size * 3 / 10)
        expectTrue("verify 拒绝截断包", !BundleIo.verify(ByteArrayInputStream(truncated)))
        expectTrue("verify 拒绝空输入", !BundleIo.verify(ByteArrayInputStream(ByteArray(0))))

        // ---------------- 路径穿越
        // 备份文件是用户可以编辑的，构造一个 ../ 条目就能往应用目录外写文件

        fun zipOf(vararg entries: Pair<String, String>): ByteArray {
            val bo = ByteArrayOutputStream()
            ZipOutputStream(bo).use { zip ->
                entries.forEach { (name, body) ->
                    zip.putNextEntry(ZipEntry(name))
                    zip.write(body.toByteArray(Charsets.UTF_8))
                    zip.closeEntry()
                }
            }
            return bo.toByteArray()
        }

        fun expectReject(label: String, zip: ByteArray) {
            val target = File(tmp, "t-${System.nanoTime()}").apply { mkdirs() }
            val rejected = runCatching {
                BundleIo.extract(ByteArrayInputStream(zip), target)
            }.isFailure
            expectTrue("拒绝 $label", rejected)
            expectTrue("未越界写文件（$label）", !File(target.parentFile, "evil.txt").exists())
        }

        expectReject("../evil.txt", zipOf("../evil.txt" to "pwn"))
        expectReject("data/../../evil.txt", zipOf("data/../../evil.txt" to "pwn"))
        expectReject("/abs/evil.txt", zipOf("/abs/evil.txt" to "pwn"))
        expectReject("根目录散文件", zipOf("evil.txt" to "pwn"))
        expectReject("盘符路径", zipOf("C:/evil.txt" to "pwn"))

        // ---------------- 白名单边界

        expectTrue("允许 manifest.json", BundleIo.isSafeEntry("manifest.json"))
        expectTrue("允许 prefs.json", BundleIo.isSafeEntry("prefs.json"))
        expectTrue("允许 data/ 下嵌套", BundleIo.isSafeEntry("data/attachments/2026/a.jpg"))
        expectTrue("拒绝 datax/ 伪装", !BundleIo.isSafeEntry("datax/a.json"))
        expectTrue("拒绝空名", !BundleIo.isSafeEntry(""))
        expectTrue("拒绝反斜杠开头", !BundleIo.isSafeEntry("\\evil"))

        // ---------------- 解压上限

        val bomb = zipOf("data/big.bin" to "x".repeat(100_000))
        val bombTarget = File(tmp, "bomb").apply { mkdirs() }
        val stopped = runCatching {
            BundleIo.extract(ByteArrayInputStream(bomb), bombTarget, maxBytes = 10_000)
        }.isFailure
        expectTrue("超过 maxBytes 中止", stopped)

        // ---------------- 空包

        val empty = ByteArrayOutputStream()
        BundleIo.write(empty, emptyList(), emptyList())
        expectTrue("只有哨兵的包不算有效", !BundleIo.verify(ByteArrayInputStream(empty.toByteArray())))

        // ---------------- 中文与空格路径

        val zh = File(tmp, "中文 文件.md").apply { writeText("你好") }
        val zhBuffer = ByteArrayOutputStream()
        BundleIo.write(zhBuffer, texts, listOf("data/技能/中文 文件.md" to zh))
        val zhOut = File(tmp, "zh").apply { mkdirs() }
        BundleIo.extract(ByteArrayInputStream(zhBuffer.toByteArray()), zhOut)
        expect("中文路径往返", "你好", File(zhOut, "data/技能/中文 文件.md").readText())

        tmp.deleteRecursively()

        println()
        println("通过 $passed / ${passed + failed}")
        if (failed > 0) kotlin.system.exitProcess(1)
    }

    private fun expectTrue(name: String, cond: Boolean) {
        if (cond) passed++ else {
            failed++
            println("FAIL  $name")
        }
    }

    private fun expect(name: String, expected: Any?, actual: Any?) {
        if (expected == actual) passed++ else {
            failed++
            println("FAIL  $name  expected=$expected actual=$actual")
        }
    }
}
