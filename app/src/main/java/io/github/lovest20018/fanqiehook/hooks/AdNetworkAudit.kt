package io.github.lovest20018.fanqiehook.hooks

import io.github.lovest20018.fanqiehook.ClassResolver
import io.github.lovest20018.fanqiehook.Flags
import io.github.lovest20018.fanqiehook.HookManager
import io.github.lovest20018.fanqiehook.ModuleConfig
import io.github.lovest20018.fanqiehook.ModuleLog
import java.io.File
import java.lang.reflect.Method

/** 只输出预定义的接口类别和次数，不保留主机、路径、标识或参数。 */
class AdNetworkAudit(
    private val hooks: HookManager,
    private val resolver: ClassResolver,
    private val log: ModuleLog,
    private val flags: Flags,
    private val hostDataDir: String?
) {

    private val outFile: File? by lazy {
        hostDataDir?.let { File("$it/cache/fanqiehook.net.jsonl") }
    }

    private val seen = java.util.concurrent.ConcurrentHashMap<String, Int>()

    fun installAll() {
        if (!flags.enabled(ModuleConfig.ADV_NET_AUDIT)) return
        installNovelNetInterceptor()
    }

    /**
     * 挂接稳定、非混淆的 Retrofit `NetInterceptor#intercept(Chain)` 观测网络 URL。
     * 原先硬编码 `m44.a`（跨版漂移）以及抽象接口 `INetworkApi`（无法直接 hook）
     * 会在每次启动产生 6 条 lost；改为挂具体拦截器实现类。
     */
    private fun installNovelNetInterceptor() {
        val m = pick("com.bytedance.novel.data.request.NetInterceptor", "intercept") ?: return
        log.info("net: NetInterceptor#intercept -> ${signatureOf(m)}")
        hooks.install(id = "net:novel-interceptor", method = m, deoptimize = false) { chain ->
            val req = chain.args.firstOrNull()?.let { c ->
                runCatching { c.javaClass.getMethod("request").invoke(c) }.getOrNull()
            }
            val url = req?.let { r ->
                runCatching { r.javaClass.getMethod("getUrl").invoke(r) as? String }.getOrNull()
            }
            if (url != null) record(url)
            chain.proceed()
        }
    }

    private fun record(url: String) {
        val category = RequestCategory.match(url) ?: return
        val n = seen.merge(category, 1, Int::plus) ?: 1
        if (n > 3 && n % 20 != 0) return
        log.info("net: $category count=$n")
        val f = outFile ?: return
        runCatching {
            f.parentFile?.mkdirs()
            f.appendText("{\"t\":${System.currentTimeMillis()},\"category\":\"$category\",\"count\":$n}\n")
        }
    }

    /** 重载多于一个时不猜（与 O4 一致），把候选签名打进日志。 */
    private fun pick(className: String, methodName: String): Method? {
        val cls = resolver.findClass(className) ?: return null
        val cands = runCatching {
            cls.declaredMethods.filter { it.name == methodName && !it.isSynthetic }
        }.getOrElse { emptyList() }
        if (cands.size > 1) {
            log.warn(
                "net: $className#$methodName ${cands.size} overloads, refusing to guess: " +
                    cands.joinToString("; ") { signatureOf(it) }
            )
            return null
        }
        return cands.firstOrNull()?.apply { isAccessible = true }
    }

    private fun signatureOf(m: Method): String =
        "${m.name}(${m.parameterTypes.joinToString(",") { it.simpleName }})->${m.returnType.simpleName}"
}
