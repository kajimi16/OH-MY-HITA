package com.stupidtree.hita.desktop.host

import com.stupidtree.hita.desktop.api.DESKTOP_API_VERSION
import com.stupidtree.hita.desktop.api.DesktopPlugin
import com.stupidtree.hita.resolver.ManifestCodec
import com.stupidtree.hita.resolver.PluginManifestV2
import com.stupidtree.hita.resolver.PluginType
import java.io.File
import java.net.URLClassLoader
import java.security.MessageDigest
import java.util.jar.JarFile

/** 已加载但尚未安装的 JAR 插件。 */
data class LoadedJarPlugin(
    val plugin: DesktopPlugin,
    val manifest: PluginManifestV2,
    val jar: File,
    val classLoader: URLClassLoader,
    val sha256: String,
)

/**
 * 读取 `META-INF/plugin.json`，用父加载器暴露契约、子加载器加载插件类。
 *
 * 契约：
 * - JAR 清单必须是 schema 2、type=jar、带 entryClass；由 [ManifestCodec] 校验。
 * - 父加载器只暴露 desktop-api、core-api、Kotlin/Gson 等运行时；宿主内部类不可见。
 * - 任一校验失败都关闭 classloader，不把半加载对象交给宿主。
 * - [expectedSha256] 非空时必须与文件实际 SHA-256 一致。
 */
class JarPluginLoader(
    private val hostParent: ClassLoader = DesktopPluginHost::class.java.classLoader,
) {

    fun load(jar: File, expectedSha256: String? = null): LoadedJarPlugin {
        if (!jar.isFile) {
            throw DesktopPluginException(null, "插件 JAR 不存在：${jar.absolutePath}")
        }
        val actualSha = sha256(jar)
        if (expectedSha256 != null && !actualSha.equals(expectedSha256, ignoreCase = true)) {
            throw DesktopPluginException(
                null,
                "插件 SHA-256 不匹配：期望 $expectedSha256，实际 $actualSha",
            )
        }

        val manifestText = readManifest(jar)
        val manifest = when (val result = ManifestCodec().decode(manifestText, ManifestCodec.Channel.JAR)) {
            is ManifestCodec.Result.Failure -> throw DesktopPluginException(
                null,
                "插件清单非法：" + result.errors.joinToString("；") { it.message() },
            )
            is ManifestCodec.Result.Success -> result.decoded.manifest
        }
        if (manifest.type != PluginType.JAR) {
            throw DesktopPluginException(
                manifest.id.value,
                "JAR 插件清单 type 必须是 jar，实际为 ${manifest.type}",
            )
        }
        if (manifest.requiresApi > DESKTOP_API_VERSION) {
            throw DesktopPluginException(
                manifest.id.value,
                "requiresApi=${manifest.requiresApi}，宿主桌面 API=$DESKTOP_API_VERSION",
            )
        }
        val entryClass = manifest.entryClass?.takeIf { it.isNotBlank() }
            ?: throw DesktopPluginException(manifest.id.value, "JAR 清单缺少 entryClass")

        val parent = ContractParentClassLoader(hostParent)
        val loader = URLClassLoader(arrayOf(jar.toURI().toURL()), parent)
        try {
            val clazz = try {
                Class.forName(entryClass, false, loader)
            } catch (e: ClassNotFoundException) {
                throw DesktopPluginException(manifest.id.value, "找不到入口类：$entryClass", e)
            } catch (e: LinkageError) {
                throw DesktopPluginException(manifest.id.value, "入口类链接失败：$entryClass", e)
            }
            if (!DesktopPlugin::class.java.isAssignableFrom(clazz)) {
                throw DesktopPluginException(
                    manifest.id.value,
                    "入口类未实现 DesktopPlugin：$entryClass",
                )
            }
            val plugin = try {
                clazz.getDeclaredConstructor().newInstance() as DesktopPlugin
            } catch (e: ReflectiveOperationException) {
                throw DesktopPluginException(manifest.id.value, "入口类无法实例化：$entryClass", e)
            } catch (e: LinkageError) {
                throw DesktopPluginException(manifest.id.value, "入口类实例化失败：$entryClass", e)
            }
            if (plugin.id != manifest.id.value) {
                throw DesktopPluginException(
                    manifest.id.value,
                    "插件 id 与清单不一致：plugin=${plugin.id}，manifest=${manifest.id.value}",
                )
            }
            return LoadedJarPlugin(plugin, manifest, jar, loader, actualSha)
        } catch (t: Throwable) {
            runCatching { loader.close() }
            throw t
        }
    }

    private fun readManifest(jar: File): String {
        JarFile(jar).use { file ->
            val entry = file.getJarEntry(MANIFEST_PATH)
                ?: throw DesktopPluginException(null, "JAR 缺少 $MANIFEST_PATH")
            return file.getInputStream(entry).bufferedReader(Charsets.UTF_8).use { it.readText() }
        }
    }

    /**
     * 只放行契约与运行时包。插件不能看到 `desktop-host`、`plugin-resolver` 或宿主内部类。
     */
    private class ContractParentClassLoader(private val delegate: ClassLoader) : ClassLoader(null) {
        override fun loadClass(name: String, resolve: Boolean): Class<*> {
            if (!isExposed(name)) throw ClassNotFoundException(name)
            return delegate.loadClass(name)
        }

        private fun isExposed(name: String): Boolean =
            EXPOSED_PREFIXES.any { name.startsWith(it) }
    }

    companion object {
        const val MANIFEST_PATH = "META-INF/plugin.json"

        private val EXPOSED_PREFIXES = listOf(
            "com.stupidtree.hita.desktop.api.",
            "com.stupidtree.hita.api.",
            "com.google.gson.",
            "kotlin.",
            "java.",
            "javax.",
            "org.jetbrains.annotations.",
        )

        fun sha256(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    digest.update(buffer, 0, read)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
