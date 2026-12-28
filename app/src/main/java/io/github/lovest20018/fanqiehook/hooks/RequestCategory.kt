package io.github.lovest20018.fanqiehook.hooks

import java.net.URI

internal object RequestCategory {
    private val hosts = setOf("zijieapi", "snssdk", "fqnovel", "fanqiesdk", "ulpay")
    private val categories = listOf(
        "ad/", "incentive", "task/done", "tasks/", "reward", "coin", "vip/info",
        "privilege", "read_card", "query_user_right", "growth_task",
    )

    fun match(url: String): String? {
        val uri = runCatching { URI(url) }.getOrNull() ?: return null
        if (uri.scheme != "https" && uri.scheme != "http") return null
        val host = uri.host ?: return null
        if (host.split('.').none { it in hosts }) return null
        val path = uri.path ?: return null
        return categories.firstOrNull { path.contains(it) }
    }
}
