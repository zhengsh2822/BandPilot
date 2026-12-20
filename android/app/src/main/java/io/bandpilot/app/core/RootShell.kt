package io.bandpilot.app.core

import android.content.Context
import android.content.pm.PackageManager
import java.io.File
import java.lang.reflect.Method
import java.util.concurrent.TimeUnit
import rikka.shizuku.Shizuku

/**
 * Shizuku（ADB 调试授权）桥接：
 *  - Shizuku 运行在 adb shell(uid 2000) 或 root 下，把 binder 通过 ShizukuProvider 送进本应用；
 *  - 应用获得动态授权后，可让 Shizuku 以 shell 身份执行命令（newProcess 反射调用）；
 *  - 全程 runCatching 兜底：没装 Shizuku / 服务未启动 / 未授权都不会崩。
 */
object ShizukuBridge {
    private val newProcessMethod: Method? by lazy {
        runCatching {
            Shizuku::class.java.getDeclaredMethod(
                "newProcess",
                Array<String>::class.java,
                Array<String>::class.java,
                String::class.java,
            ).apply { isAccessible = true }
        }.getOrNull()
    }

    fun isInstalled(ctx: Context): Boolean = runCatching {
        ctx.packageManager.getPackageInfo("moe.shizuku.privileged.api", 0)
        true
    }.getOrDefault(false)

    fun isAlive(): Boolean = runCatching { Shizuku.pingBinder() }.getOrDefault(false)

    fun isGranted(): Boolean = runCatching {
        isAlive() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

    fun requestPermission(requestCode: Int) {
        runCatching { Shizuku.requestPermission(requestCode) }
    }

    fun addPermissionListener(listener: Shizuku.OnRequestPermissionResultListener) {
        runCatching { Shizuku.addRequestPermissionResultListener(listener) }
    }

    fun removePermissionListener(listener: Shizuku.OnRequestPermissionResultListener) {
        runCatching { Shizuku.removeRequestPermissionResultListener(listener) }
    }

    fun addBinderListener(listener: Shizuku.OnBinderReceivedListener) {
        runCatching { Shizuku.addBinderReceivedListenerSticky(listener) }
    }

    fun removeBinderListener(listener: Shizuku.OnBinderReceivedListener) {
        runCatching { Shizuku.removeBinderReceivedListener(listener) }
    }

    /**
     * 通过 Shizuku 服务启动远程 shell 进程并等待结束。
     * Shizuku API 13 把 newProcess 设为私有（过渡用），这里反射调用；失败返回 null。
     */
    fun exec(cmd: String, timeoutMs: Long): ShellResult? {
        if (!isGranted()) return null
        val m = newProcessMethod ?: return null
        return runCatching {
            val p = m.invoke(null, arrayOf("sh", "-c", cmd), null, null) as? Process ?: return@runCatching null
            val out = StringBuilder()
            val err = StringBuilder()
            val tOut = Thread { runCatching { p.inputStream.bufferedReader().use { out.append(it.readText()) } } }
            val tErr = Thread { runCatching { p.errorStream.bufferedReader().use { err.append(it.readText()) } } }
            tOut.isDaemon = true
            tErr.isDaemon = true
            tOut.start()
            tErr.start()
            val limit = timeoutMs.coerceIn(500L, 120_000L)
            val finished = runCatching { p.waitFor(limit, TimeUnit.MILLISECONDS) }.getOrDefault(false)
            if (!finished) {
                runCatching { p.destroy() }
                tOut.join(500)
                tErr.join(500)
                ShellResult(124, out.toString(), err.toString() + "\n[timeout ${limit}ms · Shizuku]")
            } else {
                tOut.join(800)
                tErr.join(800)
                ShellResult(p.exitValue(), out.toString(), err.toString())
            }
        }.getOrNull()
    }
}

/** 仅当 id 输出里出现独立的 uid=0（如 uid=0(root) 或 uid=0）才视为 root，避免 uid=1000 之类误判。 */
internal fun hasRootUid(text: String): Boolean =
    Regex("(?:^|\\s)uid=0(?:\\(|\\s|$)").containsMatchIn(text)

/**
 * 统一特权执行器：root（su）优先，其次 Shizuku（ADB 调试授权），都没有时退回失败返回。
 * 所有需要特权的动作（AT 通道、cmd phone、settings 写入、am start 工程模式）都过这里。
 */
object RootShell {

    @Volatile private var rootCached: Boolean? = null

    /** 最近一次 root 探测的简要结论，供运行日志定位「给了 root 但没识别」的原因。 */
    @Volatile var lastRootDiagnostic: String = ""
        private set

    /** 一些 root 管理器把 su 放在非常规路径；PATH 里的 su 不可用时再逐个尝试。 */
    private val EXTRA_SU_PATHS = listOf(
        "/system/bin/su", "/system/xbin/su", "/sbin/su", "/su/bin/su",
        "/debug_ramdisk/su", "/data/adb/ksu/bin/su", "/data/adb/ap/bin/su",
    )

    /**
     * 兼容 Magisk / KernelSU / APatch：
     *  - 首选 `su -c id`，给 root 授权弹窗留 8 秒确认时间；
     *  - 超时（多半是弹窗还挂着）或明确被拒绝时，不再重复弹一次；
     *  - 其他情况再尝试 `su 0 id` 与非常规路径的 su；
     *  - 结果写入 lastRootDiagnostic，失败原因可以在日志里直接看到。
     */
    fun isRoot(): Boolean {
        rootCached?.let { return it }
        val notes = ArrayList<String>()

        fun trySu(argv: List<String>, timeoutMs: Long, label: String): Boolean {
            val r = runCatching { exec(argv, timeoutMs) }.getOrElse { ShellResult(-1, "", it.message ?: "执行异常") }
            val text = (r.out + "\n" + r.err).trim()
            if (hasRootUid(text)) {
                lastRootDiagnostic = "uid=0 · $label"
                return true
            }
            val firstLine = text.lineSequence().firstOrNull { it.isNotBlank() }?.take(90) ?: "无输出"
            notes += "$label → code=${r.code} · $firstLine"
            return false
        }

        var ok = trySu(listOf("su", "-c", "id"), 8_000, "su -c id")
        if (!ok) {
            val last = notes.lastOrNull().orEmpty()
            val timedOut = last.contains("code=124")
            val denied = last.contains("denied", true) || last.contains("not allowed", true) || last.contains("拒绝")
            if (!timedOut && !denied) {
                ok = trySu(listOf("su", "0", "id"), 4_000, "su 0 id")
                if (!ok) {
                    for (path in EXTRA_SU_PATHS) {
                        if (!runCatching { File(path).exists() }.getOrDefault(false)) continue
                        if (trySu(listOf(path, "-c", "id"), 3_000, path)) {
                            ok = true
                            break
                        }
                    }
                }
            }
        }
        rootCached = ok
        if (ok) lastRootDiagnostic = "uid=0 · su 可用"
        else if (notes.isNotEmpty()) lastRootDiagnostic = notes.joinToString(" | ").take(400)
        return ok
    }

    fun isShizuku(): Boolean = runCatching { ShizukuBridge.isGranted() }.getOrDefault(false)

    /** root 或 Shizuku（ADB）任一可用即拥有特权 shell。 */
    fun canElevated(): Boolean = isRoot() || isShizuku()

    fun privilegeLabel(): String = when {
        isRoot() -> "root"
        isShizuku() -> "Shizuku ADB"
        else -> "无特权"
    }

    fun invalidate() {
        rootCached = null
    }

    /** 特权执行；无 root 时自动走 Shizuku（shell 身份），两者都没有返回明确错误。 */
    fun run(cmd: String, timeoutMs: Long = 10_000): ShellResult {
        if (isRoot()) return exec(listOf("su", "-c", cmd), timeoutMs)
        if (isShizuku()) {
            val r = ShizukuBridge.exec(cmd, timeoutMs)
            if (r != null) return r
            return ShellResult(-1, "", "Shizuku 执行失败（服务可能已停止）")
        }
        return ShellResult(126, "", "未获得 root 或 Shizuku 授权（仅应用权限）")
    }

    /** 以当前应用 uid 执行，用于只读查询（getprop / settings get / dumpsys）。 */
    fun sh(cmd: String, timeoutMs: Long = 10_000): ShellResult = exec(listOf("sh", "-c", cmd), timeoutMs)

    private fun exec(argv: List<String>, timeoutMs: Long): ShellResult {
        var p: Process? = null
        return try {
            p = ProcessBuilder(argv).redirectErrorStream(false).start()
            val out = StringBuilder()
            val err = StringBuilder()
            val tOut = Thread { runCatching { p!!.inputStream.bufferedReader().use { out.append(it.readText()) } } }
            val tErr = Thread { runCatching { p!!.errorStream.bufferedReader().use { err.append(it.readText()) } } }
            tOut.isDaemon = true
            tErr.isDaemon = true
            tOut.start()
            tErr.start()
            val finished = p.waitFor(timeup(timeoutMs), TimeUnit.MILLISECONDS)
            if (!finished) {
                runCatching { p.destroyForcibly() }
                tOut.join(500)
                tErr.join(500)
                ShellResult(124, out.toString(), err.toString() + "\n[timeout ${timeoutMs}ms]")
            } else {
                tOut.join(800)
                tErr.join(800)
                ShellResult(p.exitValue(), out.toString(), err.toString())
            }
        } catch (e: Throwable) {
            ShellResult(-1, "", "${e.javaClass.simpleName}: ${e.message}")
        } finally {
            runCatching { p?.destroy() }
        }
    }

    private fun timeup(ms: Long) = ms.coerceIn(500L, 120_000L)

    /** 该路径是否存在（特权 shell；无特权时退回应用侧 File.exists）。 */
    fun exists(path: String): Boolean {
        if (canElevated()) {
            val r = run("test -e $path && echo YES", 4_000)
            if (r.out.contains("YES")) return true
        }
        return runCatching { File(path).exists() }.getOrDefault(false)
    }

    fun firstExisting(vararg paths: String): String? = paths.firstOrNull { exists(it) }

    fun which(bin: String): String? {
        if (!canElevated()) return null
        val r = run("command -v $bin", 4_000)
        val line = r.out.lineSequence().firstOrNull { it.isNotBlank() }
        return line?.takeIf { r.ok && !it.contains("not found") }
    }
}

/**
 * 设备画像：机型、SoC 型号、基带厂商、平台代号。
 * 只用只读手段（getprop / /proc/cpuinfo / Build），不改任何状态。
 */
class DeviceProfile(private val ctx: Context) {

    private val cache = HashMap<String, String>()

    /** 当前 APK 路径：root 下用 app_process 加载本 APK 内的 AtciBridge 时需要 CLASSPATH。 */
    val apkPath: String get() = runCatching { ctx.applicationInfo.sourceDir }.getOrDefault("")

    /** 将 APK assets 内的可执行辅助程序释放到应用私有目录并 chmod 755，返回绝对路径；失败返回 null。 */
    fun installAssetExecutable(assetName: String): String? = runCatching {
        val out = File(ctx.filesDir, assetName)
        // 与 APK 内资源逐字节比较：应用升级后辅助程序有更新时必须覆盖旧副本，否则会一直跑旧版本
        val upToDate = out.exists() && out.length() > 0L && runCatching {
            val fresh = ctx.assets.open(assetName).use { it.readBytes() }
            fresh.contentEquals(out.readBytes())
        }.getOrDefault(false)
        if (!upToDate) {
            ctx.assets.open(assetName).use { input -> out.outputStream().use { input.copyTo(it) } }
        }
        val path = out.absolutePath
        RootShell.run("chmod 755 '$path'", 4_000)
        path
    }.getOrNull()

    private val cpuInfo: String by lazy {
        runCatching { File("/proc/cpuinfo").readText() }.getOrDefault("")
    }

    fun prop(key: String): String = cache.getOrPut(key) {
        runCatching {
            val p = ProcessBuilder("getprop", key).redirectErrorStream(true).start()
            val s = p.inputStream.bufferedReader().use { it.readText() }.trim()
            p.waitFor(2, TimeUnit.SECONDS)
            s
        }.getOrDefault("")
    }

    val manufacturer: String get() = prop("ro.product.manufacturer").ifBlank { android.os.Build.MANUFACTURER.orEmpty() }
    val brand: String get() = prop("ro.product.brand").ifBlank { android.os.Build.BRAND.orEmpty() }
    val model: String get() = prop("ro.product.model").ifBlank { android.os.Build.MODEL.orEmpty() }
    val device: String get() = prop("ro.product.device").ifBlank { android.os.Build.DEVICE.orEmpty() }
    val product: String get() = prop("ro.product.name").ifBlank { android.os.Build.PRODUCT.orEmpty() }

    /** 营销机型名（部分厂商写入 ro.product.marketname / ro.product.vendor.marketname）。 */
    val marketName: String
        get() = listOf(
            "ro.product.marketname", "ro.product.vendor.marketname", "ro.product.odm.marketname",
            "ro.product.system.marketname", "ro.product.oplus.marketname", "ro.oppo.marketname",
            "ro.vivo.market.name", "ro.vivo.product.marketname",
        ).asSequence().map { prop(it) }.firstOrNull { it.isNotBlank() }.orEmpty()

    val board: String get() = prop("ro.board.platform").ifBlank { prop("ro.hardware") }
    val hardware: String get() = prop("ro.hardware")
    val socRawProp: String get() = prop("ro.soc.model")
    val socManufacturerProp: String get() = prop("ro.soc.manufacturer")
    val socModel: String get() = socRawProp.ifBlank { prop("ro.chipname") }
    val buildId: String get() = prop("ro.build.display.id")
    val sdk: Int get() = android.os.Build.VERSION.SDK_INT
    val release: String get() = android.os.Build.VERSION.RELEASE

    /** 汇集所有可能携带芯片代号的来源，供目录匹配。 */
    val socBlob: String by lazy {
        buildString {
            append(prop("ro.soc.model")).append(' ')
            append(prop("ro.soc.manufacturer")).append(' ')
            append(prop("ro.board.platform")).append(' ')
            append(prop("ro.hardware")).append(' ')
            append(prop("ro.chipname")).append(' ')
            append(prop("ro.product.board")).append(' ')
            append(prop("ro.boot.hardware")).append(' ')
            append(prop("ro.mediatek.platform")).append(' ')
            append(prop("ro.hardware.chipname")).append(' ')
            append(prop("ro.board.platform.chipname")).append(' ')
            append(manufacturer).append(' ')
            append(board).append(' ')
            // /proc/cpuinfo 的 Hardware / model name 行（Android 10/11 没有 ro.soc.model 时靠它）
            cpuInfo.lineSequence().filter {
                it.startsWith("Hardware", true) || it.startsWith("model name", true) || it.startsWith("Processor", true)
            }.take(4).forEach { append(it).append(' ') }
        }.trim()
    }

    val socInfo: SocInfo? by lazy { SocCatalog.match(socBlob) }

    /** qualcomm / mediatek / exynos / kirin / unisoc / google / apple / unknown */
    val vendor: String by lazy {
        socInfo?.vendor ?: SocCatalog.vendorFromBlob(socBlob) ?: "unknown"
    }

    val socName: String get() = socInfo?.name ?: "未知芯片"

    val basebandVersion: String
        get() = listOf("gsm.version.baseband", "ro.boot.baseband", "ro.gsm.version.baseband", "gsm.version.baseband1")
            .asSequence().map { prop(it) }.firstOrNull { it.isNotBlank() }.orEmpty()

    val baseband: String get() = basebandVersion

    val basebandVendor: String by lazy {
        SocCatalog.vendorFromBaseband(basebandVersion) ?: socInfo?.basebandVendor
            ?: when (vendor) {
                "exynos" -> "samsung"
                "kirin" -> "balong"
                else -> vendor
            }
    }

    fun vendorLabel(): String = SocCatalog.vendorLabel(vendor)

    fun basebandLabel(): String = SocCatalog.basebandLabel(basebandVendor)

    /** 预热所有 getprop 子进程查询，必须在后台线程调用，避免首次进入页面时在 UI 线程卡顿。 */
    fun warmUp() {
        summary()
        marketingModel()
        platformLabel()
        vendorLabel()
        basebandLabel()
    }

    fun marketingModel(): String {
        val m = marketName
        val base = "$manufacturer $model".trim()
        return when {
            m.isBlank() || m == model || base.isBlank() -> base.ifBlank { m.ifBlank { "未知机型" } }
            else -> "$m（$model）"
        }
    }

    /** 平台描述：芯片营销名 + 平台代号。 */
    fun platformLabel(): String {
        val code = listOf(board, hardware).firstOrNull { it.isNotBlank() && !socName.contains(it, true) }
        return if (code != null) "$socName · $code" else socName
    }

    /** 常见 AT 串口候选：按芯片厂商命中概率排序。Apple 无 Android AT 通道。 */
    fun atCandidates(): List<String> {
        val vendorFirst = when (vendor) {
            "mediatek" -> listOf(
                "/dev/radio/pttycmd1", "/dev/radio/atci1", "/dev/radio/pttyeng", "/dev/radio/atci-serv-fw",
                "/dev/radio/atci2", "/dev/radio/ptty2cmd1", "/dev/ccci_uart1", "/dev/ccci_uart2",
                "/dev/ttyC0", "/dev/ttyC1", "/dev/ttyMT0", "/dev/ttyMT1", "/dev/ttyMT2",
                "/dev/ttyHS0", "/dev/ttyHS1", "/dev/ttyGS0", "/dev/at_mdm0",
            )
            "exynos" -> listOf("/dev/umts_at", "/dev/ttyGS0", "/dev/ttyGS1", "/dev/ttyHS0", "/dev/at_mdm0", "/dev/smd7")
            "kirin" -> listOf("/dev/ttyGS0", "/dev/ttyGS1", "/dev/ttyHS0", "/dev/ttyHS1", "/dev/ttyS1", "/dev/at_mdm0", "/dev/smd7")
            "unisoc" -> listOf("/dev/ttyGS0", "/dev/ttyGS1", "/dev/ttyHS0", "/dev/ttyHS1", "/dev/ttyS1", "/dev/at_mdm0")
            "qualcomm", "google" -> listOf("/dev/at_mdm0", "/dev/smd11", "/dev/smd7", "/dev/smd8", "/dev/ttyHS0", "/dev/ttyHS1", "/dev/ttyHS2", "/dev/ttyHS3", "/dev/ttyGS0", "/dev/radio_at")
            "apple" -> emptyList()
            else -> listOf("/dev/at_mdm0", "/dev/smd11", "/dev/smd7", "/dev/smd8", "/dev/ccci_uart1", "/dev/umts_at", "/dev/ttyHS0", "/dev/ttyGS0")
        }
        val common = listOf(
            "/dev/at_mdm0", "/dev/smd11", "/dev/smd7", "/dev/smd8", "/dev/ttyHS0", "/dev/ttyHS1",
            "/dev/ttyHS2", "/dev/ttyHS3", "/dev/ttyGS0", "/dev/ttyGS1", "/dev/ccci_uart1", "/dev/ttyC0",
            "/dev/ttyMT0", "/dev/ttyMT1", "/dev/umts_at", "/dev/radio_at",
            "/dev/radio/pttycmd1", "/dev/radio/atci1", "/dev/radio/pttyeng", "/dev/ttyS1",
        )
        return (vendorFirst + common).distinct()
    }

    fun summary(): String = buildString {
        append("$manufacturer $model\n")
        append("芯片 ").append(socName)
        if (board.isNotBlank()) append(" · 平台 ").append(board)
        append("\n基带 ").append(basebandLabel())
        if (basebandVersion.isNotBlank()) append(" · ").append(basebandVersion)
        append("\nAndroid ").append(release).append("（API ").append(sdk).append("）")
    }
}
