package com.stupidtree.hita.desktop

import com.stupidtree.hita.desktop.api.DesktopLogger
import com.stupidtree.hita.desktop.api.DesktopWebLoginRequest
import com.stupidtree.hita.desktop.api.DesktopWebLoginResult
import com.stupidtree.hita.desktop.api.DesktopWebLoginService
import com.stupidtree.hita.desktop.data.DesktopPaths
import com.stupidtree.hita.desktop.kit.SafeLog
import kotlinx.coroutines.CancellationException
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 基于系统已安装 Edge/Chrome/Chromium `--app` 独立小窗 + 本地环回 CDP 的宿主登录服务。
 *
 * 特点：
 * - 使用属主私密权限隔离的持久 `--user-data-dir`（默认 `<dataDir>/web-login-profile`），绝不读取日常浏览器数据；
 * - 当本地已有共享 CAS 会话且请求允许 `preferSilentCasReuse` 时，先尝试无弹窗 `--headless=new` 静默换票；
 *   若静默命中 CAS 登录页或超时则干净收尾并回退至可见 `--app` 弹窗完成交互登录，保留 `CASTGC` 供后续子系统免登；
 * - 本地 DevTools 连接强制直连 `127.0.0.1` (`Proxy.NO_PROXY`)，绕开系统 HTTP 代理避免握手失败；
 * - 只提取请求白名单域下的必需 Cookie、指定 `localStorage` 键及 URL/Hash Query 参数，绝不泄露第三方凭据。
 */
internal class HostDesktopWebLoginService(
    private val logger: DesktopLogger,
    private val browserProvider: () -> DetectedBrowser? = { ChromiumBrowserLocator.locate() },
    private val extraLaunchArgs: List<String> = emptyList(),
    private val sharedProfileDir: Path = DesktopPaths.resolveDataDir().resolve("web-login-profile"),
    private val headlessTimeoutMillis: Long = DEFAULT_HEADLESS_TIMEOUT_MILLIS,
) : DesktopWebLoginService {

    private sealed interface AttemptOutcome {
        data class Success(val result: DesktopWebLoginResult.Completed) : AttemptOutcome
        data object Cancelled : AttemptOutcome
        data class FallbackToVisible(val reason: String) : AttemptOutcome
        data class Failed(val result: DesktopWebLoginResult.Failed) : AttemptOutcome
    }

    private val cdpBridge = DesktopWebLoginCdpBridge(logger)
    private val closed = AtomicBoolean(false)
    private val activeLock = Any()
    private var activeProcess: Process? = null
    private var activeCancelled = AtomicBoolean(false)
    internal val launchModeHistory = CopyOnWriteArrayList<String>()

    override val available: Boolean
        get() = !closed.get() && browserProvider() != null

    override val browserName: String?
        get() = browserProvider()?.name

    override val hasSharedProfile: Boolean
        get() = WebLoginProfileFs.hasPersistedProfileData(sharedProfileDir)

    override fun login(request: DesktopWebLoginRequest): DesktopWebLoginResult {
        if (closed.get()) {
            return DesktopWebLoginResult.Unavailable("宿主登录服务已关闭")
        }
        val validationError = DesktopWebLoginPolicy.validateRequest(request)
        if (validationError != null) {
            return DesktopWebLoginResult.Failed(validationError)
        }
        val browser = browserProvider()
            ?: return DesktopWebLoginResult.Unavailable("未检测到系统 Microsoft Edge 或 Google Chrome，请改用系统浏览器手动登录。")

        val shouldTrySilentHeadless = request.preferSilentCasReuse && hasSharedProfile
        if (!WebLoginProfileFs.ensureOwnerRestrictedProfileDir(sharedProfileDir, logger)) {
            return DesktopWebLoginResult.Failed("无法创建隔离登录配置目录")
        }

        val visibleTimeoutMillis = request.timeoutSeconds.coerceIn(10, 900) * 1000L
        if (shouldTrySilentHeadless) {
            val quickTimeoutMillis = minOf(headlessTimeoutMillis.coerceAtLeast(1_000L), visibleTimeoutMillis)
            logger.info("attempting silent CAS reuse in headless mode (browser=${browser.name}, hosts=${request.targetHosts.sorted()})")
            when (
                val headlessOutcome = runBrowserAttempt(
                    browser = browser,
                    request = request,
                    profileDir = sharedProfileDir,
                    headless = true,
                    timeoutMillis = quickTimeoutMillis,
                )
            ) {
                is AttemptOutcome.Success -> return headlessOutcome.result
                is AttemptOutcome.Cancelled -> return DesktopWebLoginResult.Cancelled
                is AttemptOutcome.FallbackToVisible -> {
                    logger.info("silent CAS headless fallback to interactive window (${headlessOutcome.reason})")
                }
                is AttemptOutcome.Failed -> {
                    logger.info("silent CAS headless fallback to interactive window (${headlessOutcome.result.reason})")
                }
            }
        }

        return when (
            val visibleOutcome = runBrowserAttempt(
                browser = browser,
                request = request,
                profileDir = sharedProfileDir,
                headless = false,
                timeoutMillis = visibleTimeoutMillis,
            )
        ) {
            is AttemptOutcome.Success -> visibleOutcome.result
            is AttemptOutcome.Cancelled -> DesktopWebLoginResult.Cancelled
            is AttemptOutcome.Failed -> visibleOutcome.result
            is AttemptOutcome.FallbackToVisible ->
                DesktopWebLoginResult.Failed("独立登录窗执行失败，请改用系统浏览器手动登录。")
        }
    }

    private fun runBrowserAttempt(
        browser: DetectedBrowser,
        request: DesktopWebLoginRequest,
        profileDir: Path,
        headless: Boolean,
        timeoutMillis: Long,
    ): AttemptOutcome {
        val cancelledFlag = AtomicBoolean(false)
        var process: Process? = null
        var browserWsPath: String? = null
        var debugPort: Int? = null
        try {
            WebLoginProfileFs.waitForProfileUnlock(profileDir)
            try {
                Files.deleteIfExists(profileDir.resolve("DevToolsActivePort"))
            } catch (_: Exception) {
                // 忽略旧端口文件残留清理失败
            }
            val command = WebLoginProfileFs.buildLaunchCommand(
                browser = browser,
                request = request,
                profileDir = profileDir,
                headless = headless,
                extraLaunchArgs = extraLaunchArgs,
            )
            launchModeHistory += if (headless) "headless" else "visible"
            val started = ProcessBuilder(command)
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .start()
            process = started

            synchronized(activeLock) {
                if (closed.get()) {
                    WebLoginProfileFs.destroyProcessTree(started)
                    return AttemptOutcome.Cancelled
                }
                activeProcess?.let { WebLoginProfileFs.destroyProcessTree(it) }
                activeProcess = started
                activeCancelled = cancelledFlag
            }

            if (!headless) {
                logger.info("opened isolated web login window (browser=${browser.name}, hosts=${request.targetHosts.sorted()})")
            }

            val devToolsEndpoint = cdpBridge.waitForDevToolsActivePort(
                profileDir = profileDir,
                process = started,
                shouldAbort = { cancelledFlag.get() || closed.get() },
                timeoutMillis = 15_000L,
            ) ?: return when {
                cancelledFlag.get() || closed.get() -> AttemptOutcome.Cancelled
                headless -> AttemptOutcome.FallbackToVisible("devtools_unavailable")
                else -> AttemptOutcome.Failed(
                    DesktopWebLoginResult.Failed("未能建立浏览器本地调试端口连接，请改用系统浏览器登录。"),
                )
            }

            debugPort = devToolsEndpoint.first
            browserWsPath = devToolsEndpoint.second

            return pollForCapturedSession(
                debugPort = debugPort,
                browserWsPath = browserWsPath,
                process = started,
                request = request,
                headless = headless,
                timeoutMillis = timeoutMillis,
                cancelledFlag = cancelledFlag,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            return AttemptOutcome.Cancelled
        } catch (err: Exception) {
            SafeLog.warn(logger, "web login window failed: ${err.javaClass.simpleName}", err)
            return if (headless) {
                AttemptOutcome.FallbackToVisible("headless_error")
            } else {
                AttemptOutcome.Failed(
                    DesktopWebLoginResult.Failed("独立登录窗执行失败，请改用系统浏览器手动登录。"),
                )
            }
        } finally {
            if (debugPort != null && browserWsPath != null && process?.isAlive == true) {
                cdpBridge.closeBrowserGracefully(debugPort, browserWsPath, process)
            }
            process?.let { proc ->
                synchronized(activeLock) {
                    if (activeProcess === proc) {
                        activeProcess = null
                    }
                }
                WebLoginProfileFs.destroyProcessTree(proc)
            }
        }
    }

    private fun pollForCapturedSession(
        debugPort: Int,
        browserWsPath: String,
        process: Process,
        request: DesktopWebLoginRequest,
        headless: Boolean,
        timeoutMillis: Long,
        cancelledFlag: AtomicBoolean,
    ): AttemptOutcome {
        val deadlineNanos = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMillis)
        var sawPageTarget = false
        var emptyPageStreak = 0
        var lastLoggedPageLocation: String? = null
        var lastLoggedCookieKeys: String? = null

        while (System.nanoTime() < deadlineNanos) {
            if (cancelledFlag.get() || closed.get()) {
                return AttemptOutcome.Cancelled
            }

            val targets = cdpBridge.queryPageTargets(debugPort)
            if (targets == null) {
                if (!process.isAlive) {
                    return when {
                        cancelledFlag.get() || closed.get() -> AttemptOutcome.Cancelled
                        headless -> AttemptOutcome.FallbackToVisible("headless_exited")
                        sawPageTarget -> AttemptOutcome.Cancelled
                        else -> AttemptOutcome.Failed(
                            DesktopWebLoginResult.Failed("登录窗口提前关闭，未获取会话。"),
                        )
                    }
                }
                if (sawPageTarget) {
                    emptyPageStreak++
                    if (emptyPageStreak >= 5) {
                        return if (headless) {
                            AttemptOutcome.FallbackToVisible("headless_pages_closed")
                        } else {
                            AttemptOutcome.Cancelled
                        }
                    }
                }
                Thread.sleep(POLL_INTERVAL_MILLIS)
                continue
            }

            val pageTargets = targets.filter { it.type == "page" }
            if (pageTargets.isNotEmpty()) {
                sawPageTarget = true
                emptyPageStreak = 0
            } else if (sawPageTarget) {
                emptyPageStreak++
                if (emptyPageStreak >= 4) {
                    return if (headless) {
                        AttemptOutcome.FallbackToVisible("headless_pages_closed")
                    } else {
                        AttemptOutcome.Cancelled
                    }
                }
            }

            for (target in pageTargets) {
                val safeLoc = DesktopWebLoginPolicy.safeHostAndPath(target.url)
                if (safeLoc != null && safeLoc != lastLoggedPageLocation) {
                    lastLoggedPageLocation = safeLoc
                    logger.info("web login navigated ($safeLoc)")
                }
                if (headless && cdpBridge.isInteractiveCasLoginRendered(target)) {
                    cdpBridge.closeBrowserGracefully(debugPort, browserWsPath, process)
                    return AttemptOutcome.FallbackToVisible("cas_login_required")
                }
                if (!DesktopWebLoginPolicy.isMatchingTargetUrl(target.url, request)) continue

                val queryParams = DesktopWebLoginPolicy.extractQueryParams(target.url, request.captureQueryParams)
                    ?: continue
                val rawCookies = cdpBridge.fetchCookiesForTarget(
                    port = debugPort,
                    target = target,
                    browserWsPath = browserWsPath,
                ) ?: continue
                val validCookies = DesktopWebLoginPolicy.extractValidCookies(rawCookies, request)
                if (validCookies == null) {
                    val seenKeys = rawCookies.map { "${it.domain}:${it.name}" }.sorted().distinct().joinToString(",")
                    if (seenKeys != lastLoggedCookieKeys) {
                        lastLoggedCookieKeys = seenKeys
                        logger.info("web login target matched ($safeLoc), waiting for session cookies; seenKeys=[$seenKeys]")
                    }
                    continue
                }

                val localStorage = if (request.captureLocalStorageKeys.any { it.isNotBlank() }) {
                    cdpBridge.fetchLocalStorageForTarget(target, request) ?: continue
                } else {
                    emptyMap()
                }

                logger.info(
                    "captured web login session (cookieKeys=${validCookies.keys.sorted()}, " +
                        "localStorageKeys=${localStorage.keys.sorted()}, queryParamKeys=${queryParams.keys.sorted()}, " +
                        "host=${DesktopWebLoginPolicy.safeHost(target.url)}, silentHeadless=$headless)",
                )
                cdpBridge.closeBrowserGracefully(debugPort, browserWsPath, process)
                return AttemptOutcome.Success(
                    DesktopWebLoginResult.Completed(
                        cookies = validCookies,
                        finalUrl = target.url,
                        localStorage = localStorage,
                        queryParams = queryParams,
                    ),
                )
            }

            if (!process.isAlive && sawPageTarget) {
                return if (headless) {
                    AttemptOutcome.FallbackToVisible("headless_exited")
                } else {
                    AttemptOutcome.Cancelled
                }
            }
            Thread.sleep(POLL_INTERVAL_MILLIS)
        }

        return if (headless) {
            AttemptOutcome.FallbackToVisible("headless_timeout")
        } else {
            AttemptOutcome.Failed(
                DesktopWebLoginResult.Failed("登录超时，请重新点击一键登录或在系统浏览器完成后重试。"),
            )
        }
    }

    override fun cancelActive() {
        val toDestroy: Process?
        synchronized(activeLock) {
            activeCancelled.set(true)
            toDestroy = activeProcess
            activeProcess = null
        }
        if (toDestroy != null) {
            WebLoginProfileFs.destroyProcessTree(toDestroy)
        }
    }

    override fun clearSharedProfile() {
        cancelActive()
        WebLoginProfileFs.deleteDirectoryWithRetry(sharedProfileDir)
    }

    override fun close() {
        if (closed.compareAndSet(false, true)) {
            cancelActive()
        }
    }

    private companion object {
        private const val POLL_INTERVAL_MILLIS = 300L
        private const val DEFAULT_HEADLESS_TIMEOUT_MILLIS = 10_000L
    }
}
