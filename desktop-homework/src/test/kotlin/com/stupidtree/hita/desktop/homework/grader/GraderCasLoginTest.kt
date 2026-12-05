package com.stupidtree.hita.desktop.homework.grader

import com.stupidtree.hita.desktop.homework.HomeworkController
import com.stupidtree.hita.desktop.homework.model.HomeworkErrorCode
import com.stupidtree.hita.desktop.homework.model.HomeworkException
import com.stupidtree.hita.desktop.homework.store.HomeworkCredentialStore
import com.sun.net.httpserver.HttpServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

class GraderCasLoginTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun encryptCasPasswordProducesValidPkcs7AesCbcCiphertext() {
        val salt = "VGf7RZg5w3qHeSxL" // pii-ok: synthetic fixture
        val rawPassword = "DemoPass!2026" // pii-ok: synthetic fixture
        val ciphertext = GraderCasLoginClient.encryptCasPassword(rawPassword, salt)
        val encryptedBytes = Base64.getDecoder().decode(ciphertext)
        assertTrue(encryptedBytes.size >= 80)

        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        val keySpec = SecretKeySpec(salt.toByteArray(StandardCharsets.UTF_8), "AES")
        val decrypted = ByteArray(encryptedBytes.size)
        assertTrue(decrypted.isNotEmpty())
        cipher.init(Cipher.DECRYPT_MODE, keySpec, IvParameterSpec(ByteArray(16)))
        val out = cipher.doFinal(encryptedBytes)
        // CBC first 16-byte block depends on random IV; remaining blocks (including our password) decrypt cleanly.
        val tail = String(out, 64, out.size - 64, StandardCharsets.UTF_8)
        assertEquals(rawPassword, tail)
    }

    @Test
    fun loginWithCasFollowsSsoFlowAndSyncsControllerWithoutPersistingPassword() {
        val salt = "jRZgLuXgqgfX6nYg" // pii-ok: synthetic fixture
        val expectedSid = "fixture-cas-grader-sid-123" // pii-ok: synthetic fixture
        val ssoState = "fixture-sso-state-abc" // pii-ok: synthetic fixture
        val rawPassword = "SyntheticCasPass#9" // pii-ok: synthetic fixture

        val graderServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val casServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val graderPort = graderServer.address.port
        val casPort = casServer.address.port

        graderServer.createContext("/api/login/sso") { ex ->
            ex.responseHeaders.add("Set-Cookie", "sso_state=$ssoState; HttpOnly; Path=/")
            ex.responseHeaders.add(
                "Location",
                "http://127.0.0.1:$casPort/authserver/oauth2.0/authorize?client_id=test&redirect_uri=http%3A%2F%2F127.0.0.1%3A$graderPort%2Fapi%2Fauth%2Fcallback&state=st1",
            )
            ex.sendResponseHeaders(303, -1)
            ex.close()
        }
        casServer.createContext("/authserver/oauth2.0/authorize") { ex ->
            ex.responseHeaders.add(
                "Location",
                "http://127.0.0.1:$casPort/authserver/login?service=http%3A%2F%2F127.0.0.1%3A$casPort%2Fcas-ok",
            )
            ex.sendResponseHeaders(302, -1)
            ex.close()
        }
        casServer.createContext("/authserver/login") { ex ->
            if (ex.requestMethod == "GET") {
                val html = """
                    <html><body>
                    <form id="pwdFromId" method="post" action="/authserver/login">
                      <div id="captchaDiv" class="captcha item hide"></div>
                      <input type="hidden" id="_eventId" name="_eventId" value="submit" />
                      <input type="hidden" id="cllt" name="cllt" value="userNameLogin" />
                      <input type="hidden" id="dllt" name="dllt" value="generalLogin" />
                      <input type="hidden" name="lt" id="lt" value="" />
                      <input type="hidden" id="pwdEncryptSalt" value="$salt" />
                      <input type="hidden" id="execution" name="execution" value="e1s1" />
                    </form>
                    </body></html>
                """.trimIndent().toByteArray(StandardCharsets.UTF_8)
                ex.responseHeaders.add("Set-Cookie", "JSESSIONID=cas-jsid-1; Path=/authserver") // pii-ok: synthetic fixture
                ex.sendResponseHeaders(200, html.size.toLong())
                ex.responseBody.use { it.write(html) }
            } else {
                val body = ex.requestBody.readBytes().toString(StandardCharsets.UTF_8)
                val params = body.split('&').associate { pair ->
                    val k = URLDecoder.decode(pair.substringBefore('='), StandardCharsets.UTF_8)
                    val v = URLDecoder.decode(pair.substringAfter('=', ""), StandardCharsets.UTF_8)
                    k to v
                }
                assertEquals("2024000001", params["username"])
                assertEquals("e1s1", params["execution"])
                val encPass = params["password"].orEmpty()
                assertTrue(encPass != rawPassword && encPass.isNotBlank())
                ex.responseHeaders.add(
                    "Location",
                    "http://127.0.0.1:$graderPort/api/auth/callback?code=authcode99&state=st1",
                )
                ex.sendResponseHeaders(302, -1)
                ex.close()
            }
        }
        graderServer.createContext("/api/auth/callback") { ex ->
            val cookie = ex.requestHeaders.getFirst("Cookie").orEmpty()
            assertTrue("expected sso_state cookie, got: $cookie", "sso_state=$ssoState" in cookie)
            ex.responseHeaders.add("Set-Cookie", "sessionid=$expectedSid; HttpOnly; Path=/")
            ex.responseHeaders.add("Location", "http://127.0.0.1:$graderPort/")
            ex.sendResponseHeaders(302, -1)
            ex.close()
        }
        graderServer.createContext("/api/auth/current_user/") { ex ->
            assertEquals("sessionid=$expectedSid", ex.requestHeaders.getFirst("Cookie"))
            val body = """{"id":9,"username":"2024000001","real_name":"王同学"}""".toByteArray()
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        graderServer.createContext("/api/courses/") { ex ->
            val body = """[{"id":22,"title":"操作系统"}]""".toByteArray()
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        graderServer.createContext("/api/assignments/") { ex ->
            val body = """[{"id":301,"title":"Lab 2","course":22,"published":true,"due_time":"2026-12-25T23:59:00+08:00"}]""".toByteArray()
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        graderServer.createContext("/api/submissions/") { ex ->
            val body = """[]""".toByteArray()
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }

        graderServer.start()
        casServer.start()
        try {
            val filesDir = temp.newFolder("grader-cas-files")
            val store = HomeworkCredentialStore(filesDir)
            val casLoginClient = GraderCasLoginClient(
                graderOrigin = "http://127.0.0.1:$graderPort",
                casOrigin = "http://127.0.0.1:$casPort",
            )
            val controller = HomeworkController(
                credentialStore = store,
                graderClient = GraderClient(baseOrigin = "http://127.0.0.1:$graderPort"),
                graderCasLoginClient = casLoginClient,
            )

            val snapshot = controller.loginGraderWithCasSync("2024000001", rawPassword)
            assertEquals("王同学", snapshot.account.name)
            assertEquals(1, snapshot.items.size)
            assertTrue(controller.currentState().graderConnected)

            val persistedFiles = filesDir.walkTopDown().filter { it.isFile }.toList()
            assertTrue(persistedFiles.isNotEmpty())
            persistedFiles.forEach { file ->
                assertFalse("password leaked to ${file.name}", rawPassword in file.readText())
            }
            controller.shutdown()
        } finally {
            graderServer.stop(0)
            casServer.stop(0)
        }
    }

    @Test
    fun loginWithCasReportsCaptchaAndErrorTipClearly() {
        val graderServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val casServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val casPort = casServer.address.port
        var mode = "errorTip"

        graderServer.createContext("/api/login/sso") { ex ->
            ex.responseHeaders.add("Location", "http://127.0.0.1:$casPort/authserver/login")
            ex.sendResponseHeaders(302, -1)
            ex.close()
        }
        casServer.createContext("/authserver/login") { ex ->
            if (ex.requestMethod == "GET") {
                val captchaClass = if (mode == "captcha") "captcha item" else "captcha item hide"
                val html = """
                    <html><body>
                    <form id="pwdFromId" method="post" action="/authserver/login">
                      <div id="captchaDiv" class="$captchaClass"></div>
                      <input type="hidden" id="pwdEncryptSalt" value="VGf7RZg5w3qHeSxL" />
                      <input type="hidden" id="execution" name="execution" value="e1s1" />
                    </form>
                    </body></html>
                """.trimIndent().toByteArray(StandardCharsets.UTF_8)
                ex.sendResponseHeaders(200, html.size.toLong())
                ex.responseBody.use { it.write(html) }
            } else {
                val html = """
                    <html><body>
                    <span id="showErrorTip">您提供的用户名或者密码有误</span>
                    </body></html>
                """.trimIndent().toByteArray(StandardCharsets.UTF_8)
                ex.sendResponseHeaders(200, html.size.toLong())
                ex.responseBody.use { it.write(html) }
            }
        }

        graderServer.start()
        casServer.start()
        try {
            val client = GraderCasLoginClient(
                graderOrigin = "http://127.0.0.1:${graderServer.address.port}",
                casOrigin = "http://127.0.0.1:$casPort",
            )

            val err1 = runCatching { client.loginWithCas("2024000001", "WrongPass1") }.exceptionOrNull() as HomeworkException
            assertEquals(HomeworkErrorCode.AUTH_EXPIRED, err1.code)
            assertTrue(err1.message.contains("您提供的用户名或者密码有误"))

            mode = "captcha"
            val err2 = runCatching { client.loginWithCas("2024000001", "Pass123") }.exceptionOrNull() as HomeworkException
            assertEquals(HomeworkErrorCode.AUTH_EXPIRED, err2.code)
            assertTrue(err2.message.contains("验证码"))
            assertTrue(err2.message.contains("一键弹窗登录"))
        } finally {
            graderServer.stop(0)
            casServer.stop(0)
        }
    }
}
