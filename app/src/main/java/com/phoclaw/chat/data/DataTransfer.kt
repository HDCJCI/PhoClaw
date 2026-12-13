package com.phoclaw.chat.data

import android.content.Context
import android.net.Uri
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 全部用户数据的导出与导入。
 *
 * ## 为什么要有这个
 *
 * 2.1.0 之前，用户在应用里积累的所有东西 —— 会话、长期记忆、技能、定时任务、
 * 模型档案和 API Key —— 都只存在 `filesDir` 和加密偏好里，没有任何出口。
 * 换手机、清数据、或者签名变更导致必须卸载重装时，这些数据全部丢失。
 *
 * 包结构、路径校验、zip 读写都在 [BundleIo] 里（不依赖 Android，可单测）；
 * 这个类只负责「哪些目录算数据、清单里写什么、导入的搬家顺序」。
 *
 * ## 不做的事
 *
 * - **不导工作区**：工作区是用户自己的目录，可能几十 GB，而且本来就是用户的
 *   文件，不需要应用再复制一份。
 * - **不导 shell 沙箱**：那是 `shell` 指令的临时落脚点，没有保留价值。
 * - **不加密**：包里含明文 API Key。加密需要一个用户记得住的密码，而多数人
 *   记不住，最后会变成「备份打不开」。宁可把风险说清楚，让用户自己保管文件。
 */
class DataTransfer(private val context: Context) {

    /** 导出结果，用于界面回显。 */
    data class ExportResult(
        val bytes: Long,
        val conversations: Int,
        val attachments: Int,
        val skills: Int,
        val automations: Int,
        val memoryEntries: Int,
        val profiles: Int,
    )

    /** 导入结果。备份目录会告诉用户旧数据被挪到了哪里。 */
    data class ImportResult(
        val conversations: Int,
        val attachments: Int,
        val skills: Int,
        val automations: Int,
        val memoryEntries: Int,
        val profiles: Int,
        val backupPath: String,
    )

    /** 本机现有数据的条目数，给界面显示「你要导出的东西有多少」。 */
    data class LocalSummary(
        val conversations: Int,
        val attachments: Int,
        val skills: Int,
        val automations: Int,
        val memoryEntries: Int,
        val profiles: Int,
    )

    fun localSummary(): LocalSummary = LocalSummary(
        conversations = countJson(CONVERSATIONS),
        attachments = countFiles(ATTACHMENTS),
        skills = countJson(SKILLS),
        automations = countJson(AUTOMATIONS),
        memoryEntries = countMemoryEntries(),
        profiles = runCatching { CredentialStore(context).profiles.size }.getOrDefault(0),
    )

    // ------------------------------------------------------------------ 导出

    /**
     * 把全部数据写进 [uri] 指向的文件。
     *
     * 边读边写，不把整个包攒在内存里 —— 附件目录上限 200 MB，
     * 攒内存会直接把应用撑死。
     */
    fun export(uri: Uri): ExportResult {
        val summary = localSummary()
        val prefs = CredentialStore(context).exportSettings()

        val texts = listOf(
            BundleIo.MANIFEST to manifest(summary),
            BundleIo.PREFS to prefs.toString(2),
        )
        val files = mutableListOf<Pair<String, File>>()
        DATA_DIRS.forEach { dirName ->
            val dir = File(context.filesDir, dirName)
            if (!dir.isDirectory) return@forEach
            dir.walkTopDown().filter { it.isFile }.forEach { file ->
                val relative = file.relativeTo(dir).invariantSeparatorsPath
                files += "data/$dirName/$relative" to file
            }
        }
        File(context.filesDir, MEMORY).takeIf { it.isFile }?.let { files += "data/$MEMORY" to it }

        val output = context.contentResolver.openOutputStream(uri)
            ?: throw IOException("无法写入所选位置，请换一个目录再试")
        val bytes = output.use { BundleIo.write(it, texts, files) }

        // 写完后回读一次：存储空间不足时 ZipOutputStream 可能只写了一半，
        // 不抛出任何异常。用户要到换手机那天才会发现包是坏的，所以这里先拦
        val input = context.contentResolver.openInputStream(uri)
            ?: throw IOException("备份写入后无法读回，请检查存储权限")
        val complete = input.use { BundleIo.verify(it) }
        if (!complete) throw IOException("备份没有写完整，请换一个存储位置重试")

        return ExportResult(
            bytes = bytes,
            conversations = summary.conversations,
            attachments = summary.attachments,
            skills = summary.skills,
            automations = summary.automations,
            memoryEntries = summary.memoryEntries,
            profiles = summary.profiles,
        )
    }

    /** 建议的备份文件名，带时间戳，避免多次导出互相覆盖。 */
    fun suggestedFileName(): String {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
        return "PhoClaw-backup-$stamp.zip"
    }

    // ------------------------------------------------------------------ 导入

    /**
     * 从备份包恢复数据。
     *
     * 步骤刻意做成「先搬家、再入住」：
     *
     * 1. 解压到 `cacheDir` 的临时目录，全程不碰现有数据；
     * 2. 校验清单，不是本应用的包直接拒绝；
     * 3. 把现有数据目录**改名**挪进 `filesDir/backup/import-时间戳/`，
     *    改名是同一分区内的原子操作，比复制 200 MB 附件快得多；
     * 4. 把临时目录里的数据搬进 `filesDir`；
     * 5. 任何一步抛异常，就把旧目录改名回去。
     *
     * 旧数据不会删，留在 backup 目录里等用户自己清理 —— 导入错了还能救。
     */
    fun import(uri: Uri): ImportResult {
        val stage = File(context.cacheDir, "import-${System.currentTimeMillis()}")
        stage.mkdirs()
        var backup: File? = null
        try {
            val input = context.contentResolver.openInputStream(uri)
                ?: throw IOException("无法读取所选文件")
            input.use { BundleIo.extract(it, stage) }

            val manifestFile = File(stage, BundleIo.MANIFEST)
            if (!manifestFile.isFile) throw BadBundleException("这不是 PhoClaw 的备份包：缺少 manifest.json")
            val manifest = runCatching { JSONObject(manifestFile.readText()) }
                .getOrElse { throw BadBundleException("备份包的清单损坏，无法读取") }
            if (manifest.optString("app") != BundleIo.APP_TAG) {
                throw BadBundleException("这不是 PhoClaw 的备份包")
            }
            if (manifest.optInt("format", 0) > BundleIo.FORMAT) {
                throw BadBundleException("备份包来自更新的版本，请先升级应用再导入")
            }

            val backupDir = File(context.filesDir, "backup/import-${System.currentTimeMillis()}")
                .apply { mkdirs() }
            backup = backupDir

            // 旧数据让位（改名，不是删除）
            (DATA_DIRS + MEMORY).forEach { name ->
                val current = File(context.filesDir, name)
                if (current.exists()) {
                    // 改名失败必须中止：否则下面会把新数据覆盖到旧数据上，
                    // 变成「一半旧一半新」，而且再也回不去
                    if (!current.renameTo(File(backupDir, name))) {
                        throw IOException("无法腾出 ${current.name}，可能是存储空间不足")
                    }
                }
                val incoming = File(stage, "data/$name")
                if (incoming.exists()) {
                    incoming.copyRecursively(File(context.filesDir, name), overwrite = true)
                }
            }

            // 设置最后写：万一前面失败，旧设置还是对的
            val prefsFile = File(stage, BundleIo.PREFS)
            if (prefsFile.isFile) {
                val json = runCatching { JSONObject(prefsFile.readText()) }
                    .getOrElse { throw BadBundleException("备份包里的设置文件损坏") }
                CredentialStore(context).importSettings(json)
            }

            return ImportResult(
                conversations = countJson(CONVERSATIONS),
                attachments = countFiles(ATTACHMENTS),
                skills = countJson(SKILLS),
                automations = countJson(AUTOMATIONS),
                memoryEntries = countMemoryEntries(),
                profiles = runCatching { CredentialStore(context).profiles.size }.getOrDefault(0),
                backupPath = backupDir.absolutePath,
            )
        } catch (e: Exception) {
            // 回滚：把刚才搬走的目录原样挪回来。
            // 只认这次自己建的目录 —— 不能按时间戳猜，否则可能把上一次的
            // 旧备份当成「本次现场」盖回当前数据
            runCatching { rollback(backup) }
            throw e
        } finally {
            stage.deleteRecursively()
        }
    }

    // ------------------------------------------------------------------ 内部

    /** 包不对（不是本应用、格式太新、清单损坏）。 */
    class BadBundleException(message: String) : IOException(message)

    private fun rollback(backup: File?) {
        if (backup == null || !backup.isDirectory) return
        backup.listFiles()?.forEach { old ->
            val target = File(context.filesDir, old.name)
            target.deleteRecursively()
            old.renameTo(target)
        }
    }

    private fun manifest(summary: LocalSummary): String {
        val packageName = context.packageName
        val versionName = runCatching {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(packageName, 0).versionName
        }.getOrNull().orEmpty()
        val versionCode = runCatching {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(packageName, 0).longVersionCode
        }.getOrDefault(0L)

        return JSONObject().apply {
            put("app", BundleIo.APP_TAG)
            put("format", BundleIo.FORMAT)
            put("versionName", versionName)
            put("versionCode", versionCode)
            put("exportedAt", SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.US).format(Date()))
            put(
                "counts", JSONObject().apply {
                    put("conversations", summary.conversations)
                    put("attachments", summary.attachments)
                    put("skills", summary.skills)
                    put("automations", summary.automations)
                    put("memoryEntries", summary.memoryEntries)
                    put("profiles", summary.profiles)
                }
            )
        }.toString(2)
    }

    private fun countJson(dirName: String): Int {
        val dir = File(context.filesDir, dirName)
        if (!dir.isDirectory) return 0
        return dir.listFiles()?.count { it.isFile && it.extension == "json" && it.name != "index.json" } ?: 0
    }

    private fun countFiles(dirName: String): Int {
        val dir = File(context.filesDir, dirName)
        if (!dir.isDirectory) return 0
        return dir.walkTopDown().count { it.isFile }
    }

    private fun countMemoryEntries(): Int {
        val file = File(context.filesDir, MEMORY)
        if (!file.isFile) return 0
        return runCatching { file.readLines().count { it.trimStart().startsWith("- ") } }.getOrDefault(0)
    }

    private companion object {
        const val CONVERSATIONS = "conversations"
        const val ATTACHMENTS = "attachments"
        const val SKILLS = "skills"
        const val AUTOMATIONS = "automations"
        const val MEMORY = "MEMORY.md"

        /** 参与备份的数据目录（不含 `backup` 自己，也不含 shell 沙箱）。 */
        val DATA_DIRS = listOf(CONVERSATIONS, ATTACHMENTS, SKILLS, AUTOMATIONS)
    }
}
