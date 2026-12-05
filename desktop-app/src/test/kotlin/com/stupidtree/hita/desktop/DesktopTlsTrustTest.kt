package com.stupidtree.hita.desktop

import com.stupidtree.hita.desktop.api.DesktopLogger
import com.stupidtree.hita.desktop.data.DesktopOs
import com.stupidtree.hita.desktop.data.DesktopPaths
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.security.KeyStore
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

class DesktopTlsTrustTest {

    @Test
    fun compositeAcceptsWhenSecondDelegateTrustsAfterFirstRejects() {
        val firstError = CertificateException("rejected by first")
        var secondCalled = false
        val first = stubTrustManager(
            onServer = { _, _ -> throw firstError },
            onClient = { _, _ -> throw firstError },
        )
        val second = stubTrustManager(
            onServer = { _, _ -> secondCalled = true },
            onClient = { _, _ -> secondCalled = true },
        )
        val composite = CompositeX509TrustManager(listOf(first, second))

        composite.checkServerTrusted(emptyArray(), "RSA")
        assertTrue(secondCalled)

        secondCalled = false
        composite.checkClientTrusted(emptyArray(), "RSA")
        assertTrue(secondCalled)
    }

    @Test
    fun compositeRejectsAndPreservesSuppressedErrorsWhenAllDelegatesReject() {
        val firstError = CertificateException("first failed")
        val secondError = CertificateException("second failed")
        val first = stubTrustManager(
            onServer = { _, _ -> throw firstError },
            onClient = { _, _ -> throw firstError },
        )
        val second = stubTrustManager(
            onServer = { _, _ -> throw secondError },
            onClient = { _, _ -> throw secondError },
        )
        val composite = CompositeX509TrustManager(listOf(first, second))

        try {
            composite.checkServerTrusted(emptyArray(), "ECDHE_RSA")
            fail("Expected CertificateException when all delegates reject")
        } catch (thrown: CertificateException) {
            assertSame(secondError, thrown)
            assertEquals(listOf(firstError), thrown.suppressed.toList())
        }

        val realIssuers = defaultJvmIssuers()
        val distinctRoots = realIssuers
            .filter { it.subjectX500Principal == it.issuerX500Principal }
            .distinctBy { it.subjectX500Principal }
        assertTrue("Expected at least 2 distinct root CAs in default JVM trust store", distinctRoots.size >= 2)
        val trustedRoot = distinctRoots[0]
        val untrustedRoot = distinctRoots[1]

        val singleCertStore = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
            load(null, null)
            setCertificateEntry("trusted-root", trustedRoot)
        }
        val realTmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply {
            init(singleCertStore)
        }
        val realTm = realTmf.trustManagers.filterIsInstance<X509TrustManager>().first()
        val rejectingComposite = CompositeX509TrustManager(listOf(realTm))
        try {
            rejectingComposite.checkServerTrusted(arrayOf(untrustedRoot), "RSA")
            fail("Expected trust manager without matching root CA to reject certificate chain")
        } catch (expected: CertificateException) {
            assertNotNull(expected)
        }
    }

    @Test
    fun compositeMergesDistinctAcceptedIssuersWithoutLosingIssuers() {
        val issuers = defaultJvmIssuers()
        assertTrue("Expected at least 3 default JVM issuers", issuers.size >= 3)
        val certA = issuers[0]
        val certB = issuers[1]
        val certC = issuers[2]

        val first = stubTrustManager(issuers = arrayOf(certA, certB))
        val second = stubTrustManager(issuers = arrayOf(certB, certC))
        val composite = CompositeX509TrustManager(listOf(first, second))

        val merged = composite.acceptedIssuers
        assertEquals(listOf(certA, certB, certC), merged.toList())
    }

    @Test(expected = IllegalArgumentException::class)
    fun compositeRejectsEmptyDelegates() {
        CompositeX509TrustManager(emptyList())
    }

    @Test
    fun installSucceedsCleanlyOnCurrentJvmAndLogsLoadedStores() {
        val previousContext = SSLContext.getDefault()
        val previousFactory = HttpsURLConnection.getDefaultSSLSocketFactory()
        val infos = mutableListOf<String>()
        val warnings = mutableListOf<String>()
        val logger = object : DesktopLogger {
            override fun info(message: String) {
                infos += message
            }

            override fun warn(message: String, error: Throwable?) {
                warnings += message
            }

            override fun error(message: String, error: Throwable?) {
                warnings += message
            }
        }

        try {
            val loaded = DesktopTlsTrust.install(logger)
            assertTrue("Expected jvm-default to be installed: $loaded", "jvm-default" in loaded)
            if (DesktopPaths.detectOs() == DesktopOs.WINDOWS) {
                assertTrue("Expected Windows-ROOT on Windows: $loaded", "Windows-ROOT" in loaded)
            }
            assertTrue(
                "Expected info log with TLS trust stores installed, got: $infos (warnings=$warnings)",
                infos.any { it.startsWith("TLS trust stores installed: ") && "jvm-default" in it },
            )
            assertNotNull(SSLContext.getDefault())
            assertNotNull(HttpsURLConnection.getDefaultSSLSocketFactory())
        } finally {
            SSLContext.setDefault(previousContext)
            HttpsURLConnection.setDefaultSSLSocketFactory(previousFactory)
        }
    }

    @Test
    fun osTrustStoreTypesMatchPlatformExpectations() {
        assertEquals(listOf("Windows-ROOT"), DesktopTlsTrust.osTrustStoreTypes(DesktopOs.WINDOWS))
        assertEquals(listOf("KeychainStore"), DesktopTlsTrust.osTrustStoreTypes(DesktopOs.MACOS))
        assertEquals(emptyList<String>(), DesktopTlsTrust.osTrustStoreTypes(DesktopOs.LINUX))
    }

    private fun defaultJvmIssuers(): Array<X509Certificate> {
        val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply {
            init(null as KeyStore?)
        }
        return tmf.trustManagers.filterIsInstance<X509TrustManager>().first().acceptedIssuers
    }

    private fun stubTrustManager(
        issuers: Array<X509Certificate> = emptyArray(),
        onClient: (Array<X509Certificate>?, String?) -> Unit = { _, _ -> },
        onServer: (Array<X509Certificate>?, String?) -> Unit = { _, _ -> },
    ): X509TrustManager = object : X509TrustManager {
        override fun checkClientTrusted(chain: Array<X509Certificate>?, authType: String?) {
            onClient(chain, authType)
        }

        override fun checkServerTrusted(chain: Array<X509Certificate>?, authType: String?) {
            onServer(chain, authType)
        }

        override fun getAcceptedIssuers(): Array<X509Certificate> = issuers
    }
}
