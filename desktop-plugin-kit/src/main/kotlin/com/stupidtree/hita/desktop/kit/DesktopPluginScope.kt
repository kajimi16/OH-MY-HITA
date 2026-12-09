package com.stupidtree.hita.desktop.kit

import com.stupidtree.hita.desktop.api.DesktopLogger
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import java.io.Closeable
import kotlin.coroutines.CoroutineContext

/**
 * 绑定插件生命周期的受管协程作用域（`SupervisorJob` + 未捕获异常处理器）。
 *
 * 插件应在 `install` 时创建并在 `uninstall` 时调用 [close]，避免泄漏后台协程。
 */
class DesktopPluginScope(
    name: String = "desktop-plugin",
    dispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val logger: DesktopLogger? = null,
    private val onUncaughtError: ((Throwable) -> Unit)? = null,
) : CoroutineScope, AutoCloseable, Closeable {

    private val job = SupervisorJob()

    private val exceptionHandler = CoroutineExceptionHandler { _, throwable ->
        SafeLog.error(
            logger,
            "uncaught coroutine failure in $name: ${throwable.javaClass.simpleName}: ${throwable.message.orEmpty()}",
            throwable,
        )
        onUncaughtError?.invoke(throwable)
    }

    override val coroutineContext: CoroutineContext =
        job + dispatcher + CoroutineName(name) + exceptionHandler

    val active: Boolean get() = coroutineContext.isActive

    override fun close() {
        coroutineContext.cancel()
    }
}
