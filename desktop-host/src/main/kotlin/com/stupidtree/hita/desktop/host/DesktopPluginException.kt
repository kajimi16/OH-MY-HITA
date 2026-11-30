package com.stupidtree.hita.desktop.host

/** 插件装载或安装失败的统一异常；[pluginId] 未知时为 null。 */
class DesktopPluginException(
    val pluginId: String?,
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)
