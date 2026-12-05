package com.stupidtree.hita.desktop

import com.stupidtree.hita.desktop.api.DesktopLogger
import com.stupidtree.hita.desktop.data.DesktopOs
import com.stupidtree.hita.desktop.data.DesktopPaths
import java.security.KeyStore
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/**
 * 组合多个 [X509TrustManager]：严格保留完整证书链校验，仅当至少一个委托信任链条时放行；
 * 若所有委托均拒绝，则抛出最后一个 [CertificateException] 并附加其余异常作为 suppressed。
 */
internal class CompositeX509TrustManager(
    private val delegates: List<X509TrustManager>,
) : X509TrustManager {

    init {
        require(delegates.isNotEmpty()) { "CompositeX509TrustManager requires at least one delegate" }
    }

    override fun checkClientTrusted(chain: Array<X509Certificate>?, authType: String?) {
        verifyWithAnyDelegate { it.checkClientTrusted(chain, authType) }
    }

    override fun checkServerTrusted(chain: Array<X509Certificate>?, authType: String?) {
        verifyWithAnyDelegate { it.checkServerTrusted(chain, authType) }
    }

    override fun getAcceptedIssuers(): Array<X509Certificate> {
        val merged = LinkedHashSet<X509Certificate>()
        for (delegate in delegates) {
            delegate.acceptedIssuers?.let { merged.addAll(it) }
        }
        return merged.toTypedArray()
    }

    private inline fun verifyWithAnyDelegate(verify: (X509TrustManager) -> Unit) {
        var lastError: CertificateException? = null
        val previousErrors = mutableListOf<CertificateException>()
        for (delegate in delegates) {
            try {
                verify(delegate)
                return
            } catch (e: CertificateException) {
                if (lastError != null) {
                    previousErrors += lastError
                }
                lastError = e
            }
        }
        val finalError = lastError ?: CertificateException("No X509TrustManager delegates available")
        for (prev in previousErrors) {
            if (prev !== finalError) {
                finalError.addSuppressed(prev)
            }
        }
        throw finalError
    }
}

/**
 * 安装融合 JVM 默认 `cacerts` 与操作系统信任库（Windows `Windows-ROOT`、macOS `KeychainStore`）的默认 TLS 上下文，
 * 使桌面端在系统 HTTPS 代理或企业网络将根 CA 装入系统信任库时仍可正常校验并建立连接。
 */
internal object DesktopTlsTrust {

    fun install(
        logger: DesktopLogger? = null,
        os: DesktopOs = DesktopPaths.detectOs(),
    ): List<String> {
        val delegates = mutableListOf<X509TrustManager>()
        val loadedStores = mutableListOf<String>()

        runCatching { loadDefaultJvmTrustManagers() }
            .onSuccess { managers ->
                if (managers.isNotEmpty()) {
                    delegates += managers
                    loadedStores += "jvm-default"
                }
            }
            .onFailure { err ->
                logger?.warn("Skipping default JVM TLS trust store: ${err.message ?: err.javaClass.simpleName}")
            }

        for (storeType in osTrustStoreTypes(os)) {
            runCatching { loadKeyStoreTrustManagers(storeType) }
                .onSuccess { managers ->
                    if (managers.isNotEmpty()) {
                        delegates += managers
                        loadedStores += storeType
                    }
                }
                .onFailure { err ->
                    logger?.warn("Skipping OS TLS trust store $storeType: ${err.message ?: err.javaClass.simpleName}")
                }
        }

        if (delegates.isEmpty()) {
            logger?.warn("TLS trust stores installed: [] (no X509TrustManager delegates found)")
            return emptyList()
        }

        val composite = CompositeX509TrustManager(delegates)
        val sslContext = SSLContext.getInstance("TLS").apply {
            init(null, arrayOf<TrustManager>(composite), SecureRandom())
        }
        SSLContext.setDefault(sslContext)
        HttpsURLConnection.setDefaultSSLSocketFactory(sslContext.socketFactory)
        logger?.info("TLS trust stores installed: $loadedStores")
        return loadedStores.toList()
    }

    internal fun osTrustStoreTypes(os: DesktopOs): List<String> = when (os) {
        DesktopOs.WINDOWS -> listOf("Windows-ROOT")
        DesktopOs.MACOS -> listOf("KeychainStore")
        DesktopOs.LINUX -> emptyList()
    }

    private fun loadDefaultJvmTrustManagers(): List<X509TrustManager> {
        val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply {
            init(null as KeyStore?)
        }
        return tmf.trustManagers.filterIsInstance<X509TrustManager>()
    }

    private fun loadKeyStoreTrustManagers(storeType: String): List<X509TrustManager> {
        val keyStore = KeyStore.getInstance(storeType).apply {
            load(null, null)
        }
        if (!keyStore.aliases().hasMoreElements()) {
            return emptyList()
        }
        val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply {
            init(keyStore)
        }
        return tmf.trustManagers.filterIsInstance<X509TrustManager>()
    }
}
