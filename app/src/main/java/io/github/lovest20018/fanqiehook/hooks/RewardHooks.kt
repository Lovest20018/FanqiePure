package io.github.lovest20018.fanqiehook.hooks

import io.github.lovest20018.fanqiehook.ClassResolver
import io.github.lovest20018.fanqiehook.Flags
import io.github.lovest20018.fanqiehook.HookManager
import io.github.lovest20018.fanqiehook.ModuleConfig
import io.github.lovest20018.fanqiehook.ModuleLog
import java.io.File
import java.lang.reflect.Method
import org.json.JSONObject

/** 仅记录激励事件和数字指标。禁止将任务标识、回调正文和错误消息写入日志。 */
class RewardHooks(
    private val hooks: HookManager,
    private val resolver: ClassResolver,
    private val log: ModuleLog,
    private val flags: Flags,
    private val hostDataDir: String?
) {

    private val depend = "com.dragon.read.ad.exciting.video.inspire.impl.NovelRewardAdDependImpl"
    private val dependCallback = "$depend\$b"
    private val params = "com.ss.android.excitingvideo.IRewardCompleteListener\$RewardCompleteParams"

    private val outFile: File? by lazy {
        hostDataDir?.let { File("$it/cache/fanqiehook.reward.jsonl") }
    }

    fun installAll() {
        if (!flags.enabled(ModuleConfig.ADV_REWARD_TRACE)) return
        installGetReward()
        installRewardCallback()
        installLuckyCatDispatch()
        installWatchTime()
        installCompleteListener()
    }

    //
    // 参数里的第三个是混淆接口 `ls1.e`（回调），签名不能硬写，所以按
    // 「名字 = getReward 且参数个数 = 3」定位；该类只有这一个 getReward。
    private fun installGetReward() {
        val m = methodByNameAndArity(depend, "getReward", 3)
        hooks.install(id = "reward:getReward", method = m, deoptimize = true) { chain ->
            record("getReward")
            chain.proceed()
        }
    }

    // ── 3/4/5. 回调：服务端到底给了什么 ────────────────────────────────────
    private fun installRewardCallback() {
        val cls = resolver.findClass(dependCallback)
        if (cls == null) {
            log.warn("reward: $dependCallback not found; callback result will be invisible")
            return
        }
        val onSuccess = runCatching {
            cls.getDeclaredMethod("onSuccess", JSONObject::class.java).apply { isAccessible = true }
        }.getOrNull()
        hooks.install(id = "reward:onSuccess", method = onSuccess, deoptimize = true) { chain ->
            record("onSuccess")
            chain.proceed()
        }
        val onFailed = runCatching {
            cls.getDeclaredMethod(
                "onFailed", java.lang.Integer.TYPE, java.lang.String::class.java
            ).apply { isAccessible = true }
        }.getOrNull()
        hooks.install(id = "reward:onFailed", method = onFailed, deoptimize = true) { chain ->
            record("onFailed", code = chain.args.getOrNull(0) as? Int)
            chain.proceed()
        }
    }

    // ── LuckyCat 分发表：确认转发目标与参数一致 ────────────────────────────
    private fun installLuckyCatDispatch() {
        // LuckyCat 实现类名每次发版都变（74532 上是 s72.b），按接口反查，不写死。
        val cls = resolver
            .findClassImplementingInterface(
                "com.bytedance.ug.sdk.luckyhost.api.api.ILuckyCatService",
                "getReward"
            )
            .firstOrNull()
        if (cls == null) {
            log.info("reward: no ILuckyCatService impl resolved; skipping dispatch hook")
            return
        }
        val m = methodByNameAndArity(cls.name, "getReward", 3)
        hooks.install(id = "reward:luckycat", method = m, deoptimize = true) { chain ->
            record("dispatch")
            chain.proceed()
        }
    }

    // ── watchTime / inspireTime：SDK 判「看够」的依据 ─────────────────────
    private fun installWatchTime() {
        val cls = resolver.findClass(params) ?: return
        for (name in listOf("getWatchTime", "getInspireTime", "getShowTimes")) {
            val m = runCatching {
                cls.getDeclaredMethod(name).apply { isAccessible = true }
            }.getOrNull() ?: continue
            hooks.install(id = "reward:$name", method = m, deoptimize = false) { chain ->
                val v = chain.proceed()
                if (v is Number) log.info("reward params: $name=$v")
                v
            }
        }
    }

    // ── 1. SDK 的完成回调 ────────────────────────────────────────────────
    private fun installCompleteListener() {
        val iface = "com.ss.android.excitingvideo.IRewardCompleteListener"
        val impls = resolver.findClassImplementingInterface(iface, "onRewardComplete")
        if (impls.isEmpty()) {
            log.info("reward: no IRewardCompleteListener impl resolved via DexKit")
            return
        }
        for (cls in impls) {
            val m = runCatching {
                cls.getDeclaredMethod(
                    "onRewardComplete",
                    java.lang.Integer.TYPE,
                    Class.forName(params, false, cls.classLoader)
                ).apply { isAccessible = true }
            }.getOrNull() ?: continue
            hooks.install(id = "reward:complete:${cls.name}", method = m, deoptimize = true) { chain ->
                val p = chain.args.getOrNull(1)
                val wt = runCatching {
                    p?.javaClass?.getDeclaredMethod("getWatchTime")?.apply { isAccessible = true }?.invoke(p)
                }.getOrNull()
                val it2 = runCatching {
                    p?.javaClass?.getDeclaredMethod("getInspireTime")?.apply { isAccessible = true }?.invoke(p)
                }.getOrNull()
                record("complete", watch = wt as? Number, inspire = it2 as? Number)
                chain.proceed()
            }
        }
    }

    private fun methodByNameAndArity(className: String, name: String, arity: Int): Method? {
        val cls = resolver.findClass(className) ?: return null
        val cands = runCatching {
            cls.declaredMethods.filter { it.name == name && it.parameterCount == arity && !it.isSynthetic }
        }.getOrElse { emptyList() }
        if (cands.size != 1) {
            log.warn("reward: $className#$name/$arity candidates=${cands.size}, skipping")
            return null
        }
        return cands[0].apply { isAccessible = true }
    }

    private fun record(kind: String, code: Int? = null, watch: Number? = null, inspire: Number? = null) {
        log.info("reward event=$kind code=$code")
        val f = outFile ?: return
        runCatching {
            val event = JSONObject().put("t", System.currentTimeMillis()).put("kind", kind)
            if (code != null) event.put("code", code)
            if (watch != null) event.put("watch", watch.toLong())
            if (inspire != null) event.put("inspire", inspire.toLong())
            f.parentFile?.mkdirs()
            f.appendText(event.toString() + "\n")
        }.onFailure { log.warn("reward dump write failed") }
    }
}
