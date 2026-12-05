package com.stupidtree.hitax.market

import android.content.Context
import com.google.gson.Gson
import com.stupidtree.hitax.BuildConfig

/**
 * 一个插件源：name 用于展示，url 为空表示使用构建期内置索引。
 *
 * 默认官方源始终启用（`sourcePriority = 0`）；自定义源可单独启用/停用（`sourcePriority = 1..N`）。
 */
data class MarketSource(
    val name: String,
    val url: String,
    val enabled: Boolean = true,
)

/**
 * 插件源与安装来源的持久化。
 *
 * 多源聚合：默认官方源始终启用（优先级 0），自定义源可逐个开关（优先级 1..N）；
 * 安装时记录来源（远端索引 URL 或 [LOCAL_INSTALL_SOURCE]），[PluginMarketViewModel.updateAll]
 * 会优先回到该来源解析新版本并跳过本地侧载插件。
 */
object MarketSources {
    const val LOCAL_INSTALL_SOURCE = "local"

    private const val SP = "market_sources"
    private const val KEY_CUSTOM = "custom"
    private const val KEY_ACTIVE = "active"
    private const val KEY_INSTALL = "installed_from"
    private val gson = Gson()

    /** Gson 反序列化旧版本 JSON（缺 enabled 字段）时避免 primitive Boolean 退化成 false。 */
    private data class StoredCustomSource(
        val name: String? = null,
        val url: String? = null,
        val enabled: Boolean? = null,
    )

    fun defaultSource(): MarketSource = MarketSource(
        name = if (BuildConfig.PLUGIN_INDEX_URL.isBlank()) "内置官方源" else "默认官方源",
        url = BuildConfig.PLUGIN_INDEX_URL,
        enabled = true,
    )

    fun isDefault(source: MarketSource): Boolean = source.url == defaultSource().url

    fun isCustomSourceUrl(url: String?): Boolean {
        val trimmed = url?.trim().orEmpty()
        if (trimmed.isEmpty() || trimmed == LOCAL_INSTALL_SOURCE) return false
        return trimmed != defaultSource().url
    }

    fun all(context: Context): List<MarketSource> {
        val custom = loadCustom(context)
        return listOf(defaultSource()) + custom
    }

    /** 所有启用中的插件源，按优先级排序：0 = 默认官方源（始终启用），1..N = 已启用的自定义源。 */
    fun enabledSources(context: Context): List<MarketSource> {
        val custom = loadCustom(context).filter { it.enabled }
        return listOf(defaultSource()) + custom
    }

    /** 兼容旧调用方（如启动恢复）：返回默认源或当前选中源。 */
    fun active(context: Context): MarketSource {
        val all = all(context)
        val index = prefs(context).getInt(KEY_ACTIVE, 0)
        return all.getOrElse(index) { all.first() }
    }

    fun setActive(context: Context, source: MarketSource) {
        val index = all(context).indexOfFirst { it.url == source.url && it.name == source.name }
        if (index >= 0) prefs(context).edit().putInt(KEY_ACTIVE, index).apply()
    }

    /** @return 出错时返回错误信息，成功返回 null。新添加的自定义源默认启用。 */
    fun add(context: Context, name: String, url: String): String? {
        val trimmed = url.trim()
        if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) {
            return "索引地址必须以 http(s):// 开头"
        }
        val defaultUrl = defaultSource().url
        if (defaultUrl.isNotBlank() && trimmed == defaultUrl) {
            return "该地址已是默认官方源"
        }
        val custom = loadCustom(context)
        if (custom.any { it.url == trimmed }) return "该插件源已存在"
        val next = custom + MarketSource(
            name = name.trim().ifBlank { hostOf(trimmed) },
            url = trimmed,
            enabled = true,
        )
        saveCustom(context, next)
        return null
    }

    /** 启用或停用自定义源；默认官方源始终启用不可关闭。 */
    fun setEnabled(context: Context, source: MarketSource, enabled: Boolean) {
        if (isDefault(source)) return
        val next = loadCustom(context).map { item ->
            if (item.url == source.url) item.copy(enabled = enabled) else item
        }
        saveCustom(context, next)
    }

    fun remove(context: Context, source: MarketSource) {
        if (isDefault(source)) return
        val custom = loadCustom(context).filterNot { it.url == source.url }
        saveCustom(context, custom)
        prefs(context).edit().putInt(KEY_ACTIVE, 0).apply()
    }

    fun recordInstall(context: Context, pluginId: String, sourceUrl: String) {
        val map = installMap(context).toMutableMap()
        map[pluginId] = sourceUrl
        prefs(context).edit()
            .putString(KEY_INSTALL, gson.toJson(map))
            .apply()
    }

    fun installSource(context: Context, pluginId: String): String? =
        installMap(context)[pluginId]

    fun isLocalInstall(context: Context, pluginId: String): Boolean =
        installSource(context, pluginId) == LOCAL_INSTALL_SOURCE

    fun localInstalledIds(context: Context): Set<String> =
        installMap(context)
            .filterValues { it == LOCAL_INSTALL_SOURCE }
            .keys

    internal fun filterCustomSources(
        sources: List<MarketSource>,
        defaultUrl: String = defaultSource().url,
    ): List<MarketSource> {
        val trimmedDefault = defaultUrl.trim()
        if (trimmedDefault.isEmpty()) return sources
        return sources.filterNot { it.url == trimmedDefault }
    }

    private fun loadCustom(context: Context): List<MarketSource> = runCatching {
        val raw = prefs(context).getString(KEY_CUSTOM, null) ?: return emptyList()
        val stored = gson.fromJson<List<StoredCustomSource>>(
            raw,
            object : com.google.gson.reflect.TypeToken<List<StoredCustomSource>>() {}.type,
        ).orEmpty()
        val parsed = stored.mapNotNull { item ->
            val url = item.url?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            MarketSource(
                name = item.name?.trim()?.takeIf { it.isNotEmpty() } ?: hostOf(url),
                url = url,
                enabled = item.enabled != false,
            )
        }
        filterCustomSources(parsed)
    }.getOrDefault(emptyList())

    private fun saveCustom(context: Context, custom: List<MarketSource>) {
        prefs(context).edit()
            .putString(KEY_CUSTOM, gson.toJson(custom))
            .apply()
    }

    private fun installMap(context: Context): Map<String, String> = runCatching {
        gson.fromJson<Map<String, String>>(
            prefs(context).getString(KEY_INSTALL, null),
            object : com.google.gson.reflect.TypeToken<Map<String, String>>() {}.type,
        )
    }.getOrNull().orEmpty()

    private fun prefs(context: Context) =
        context.getSharedPreferences(SP, Context.MODE_PRIVATE)

    private fun hostOf(url: String): String =
        runCatching { java.net.URI(url).host }.getOrNull() ?: "自定义源"
}
