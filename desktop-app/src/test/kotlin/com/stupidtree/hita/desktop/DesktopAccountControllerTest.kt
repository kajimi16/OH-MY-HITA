package com.stupidtree.hita.desktop

import androidx.compose.ui.ImageComposeScene
import com.stupidtree.hita.desktop.api.DesktopLogger
import com.stupidtree.hita.desktop.api.DesktopSharedSession
import com.stupidtree.hita.desktop.api.DesktopSharedSessionScopes
import com.stupidtree.hita.desktop.api.DesktopWebLoginRequest
import com.stupidtree.hita.desktop.api.DesktopWebLoginResult
import com.stupidtree.hita.desktop.api.DesktopWebLoginService
import com.stupidtree.hita.desktop.data.DesktopThemeMode
import com.stupidtree.hita.desktop.eas.hitsz.HitszEasClient
import com.stupidtree.hita.desktop.eas.hitsz.HitszEasEndpointMode
import com.sun.net.httpserver.HttpServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.File
import java.io.RandomAccessFile
import java.net.InetSocketAddress
import java.nio.file.Files
import java.security.KeyPairGenerator
import java.security.interfaces.RSAPublicKey
import java.time.ZoneId
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import javax.imageio.ImageIO

class DesktopAccountControllerTest {

    @get:Rule
    val temp = TemporaryFolder()

    private lateinit var directServer: HttpServer
    private lateinit var proxyServer: HttpServer
    private lateinit var mobileServer: HttpServer

    private val directHandler = AtomicReference<(String) -> Pair<Int, String>>()
    private val proxyHandler = AtomicReference<(String) -> Pair<Int, String>>()
    private val mobileAuthHandler = AtomicReference<(String) -> Pair<Int, String>>()

    private val rsaKeyPair = KeyPairGenerator.getInstance("RSA").apply { initialize(1024) }.generateKeyPair()

    @Before
    fun setUpServers() {
        directServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            executor = Executors.newCachedThreadPool()
            createContext(HitszEasClient.PATH_USER_INFO) { ex ->
                val cookie = ex.requestHeaders.getFirst("Cookie").orEmpty()
                val (code, body) = directHandler.get().invoke(cookie)
                val bytes = body.toByteArray(Charsets.UTF_8)
                ex.sendResponseHeaders(code, bytes.size.toLong())
                ex.responseBody.use { it.write(bytes) }
            }
            start()
        }

        proxyServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            executor = Executors.newCachedThreadPool()
            createContext(HitszEasClient.PATH_USER_INFO) { ex ->
                val cookie = ex.requestHeaders.getFirst("Cookie").orEmpty()
                val (code, body) = proxyHandler.get().invoke(cookie)
                val bytes = body.toByteArray(Charsets.UTF_8)
                ex.sendResponseHeaders(code, bytes.size.toLong())
                ex.responseBody.use { it.write(bytes) }
            }
            start()
        }

        mobileServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            executor = Executors.newCachedThreadPool()
            createContext(HitszEasClient.PATH_MOBILE_RSA_INIT) { ex ->
                val bytes = """{"code":200}""".toByteArray(Charsets.UTF_8)
                ex.sendResponseHeaders(200, bytes.size.toLong())
                ex.responseBody.use { it.write(bytes) }
            }
            createContext(HitszEasClient.PATH_MOBILE_RASKEY) { ex ->
                val pub = rsaKeyPair.public as RSAPublicKey
                val body = """
                    {
                      "CLIENT_RSA_MODULUS": "${pub.modulus.toString(16)}",
                      "CLIENT_RSA_EXPONENT": "${pub.publicExponent.toString(16)}"
                    }
                """.trimIndent().toByteArray(Charsets.UTF_8)
                ex.sendResponseHeaders(200, body.size.toLong())
                ex.responseBody.use { it.write(body) }
            }
            createContext(HitszEasClient.PATH_MOBILE_LDAP) { ex ->
                val reqBody = ex.requestBody.bufferedReader(Charsets.UTF_8).readText()
                val (code, body) = mobileAuthHandler.get().invoke(reqBody)
                val bytes = body.toByteArray(Charsets.UTF_8)
                ex.sendResponseHeaders(code, bytes.size.toLong())
                ex.responseBody.use { it.write(bytes) }
            }
            createContext(HitszEasClient.PATH_MOBILE_TERM_LIST) { ex ->
                val bytes = """[{"XN":"2026-2027","XQ":"1","XNXQMC":"2026-2027秋季学期","SFDQXQ":"1"}]"""
                    .toByteArray(Charsets.UTF_8)
                ex.sendResponseHeaders(200, bytes.size.toLong())
                ex.responseBody.use { it.write(bytes) }
            }
            start()
        }

        directHandler.set {
            200 to """{"xm":"演示同学","xh":"20990001","yxmc":"计算机学院","pylx":"1"}"""
        }
        proxyHandler.set {
            401 to """{"code":401,"msg":"unauthorized"}"""
        }
        mobileAuthHandler.set {
            401 to """{"msg":"invalid"}"""
        }
    }

    @After
    fun tearDownServers() {
        runCatching { directServer.stop(0) }
        runCatching { proxyServer.stop(0) }
        runCatching { mobileServer.stop(0) }
    }

    private fun directBaseUrl(): String = "http://127.0.0.1:${directServer.address.port}"
    private fun proxyBaseUrl(): String = "http://127.0.0.1:${proxyServer.address.port}"
    private fun mobileBaseUrl(): String = "http://127.0.0.1:${mobileServer.address.port}"

    private fun newAccountStore(
        name: String = "account",
        legacyPluginSessionPath: java.nio.file.Path? = null,
    ): DesktopAccountStore = DesktopAccountStore(
        temp.newFolder(name).toPath(),
        extraAllowedHosts = setOf("127.0.0.1"),
        legacyPluginSessionPath = legacyPluginSessionPath,
    )

    private fun newEasClient(clock: AtomicLong = AtomicLong(1_760_000_000_000L)): HitszEasClient =
        HitszEasClient(extraAllowedHosts = setOf("127.0.0.1"), clockMillis = { clock.get() })

    private fun newController(
        accountStore: DesktopAccountStore = newAccountStore(),
        sharedStore: HostDesktopSharedSessionStore = HostDesktopSharedSessionStore(),
        webLoginService: DesktopWebLoginService? = null,
        initialNickname: String = "",
        initialBio: String = "",
        initialAvatarVersion: Long = 0L,
        onProfileConfigChanged: (String, String, Long) -> Unit = { _, _, _ -> },
        clock: AtomicLong = AtomicLong(1_760_000_000_000L),
        logs: MutableList<String>? = null,
    ): DesktopAccountController {
        val logger = logs?.let { target ->
            object : DesktopLogger {
                override fun info(message: String) { target += message }
                override fun warn(message: String, error: Throwable?) { target += message }
                override fun error(message: String, error: Throwable?) { target += message }
            }
        }
        return DesktopAccountController(
            accountStore = accountStore,
            sharedSessionStore = sharedStore,
            webLoginService = webLoginService,
            initialNickname = initialNickname,
            initialBio = initialBio,
            initialAvatarVersion = initialAvatarVersion,
            onProfileConfigChanged = onProfileConfigChanged,
            easClient = newEasClient(clock),
            logger = logger,
            executor = DirectExecutorService(),
            clockMillis = { clock.getAndIncrement() },
            zone = ZoneId.of("Asia/Shanghai"),
            cookieBaseUrlCandidates = { _, mode ->
                if (mode == HitszEasEndpointMode.PROXY) {
                    listOf(proxyBaseUrl(), directBaseUrl())
                } else {
                    listOf(directBaseUrl(), proxyBaseUrl())
                }
            },
            mobileBaseUrl = mobileBaseUrl(),
        )
    }

    @Test
    fun accountStoreSessionRoundTripsSafelyHandlesCorruptAndRedactsToString() {
        val dir = temp.newFolder("store-session").toPath()
        val store = DesktopAccountStore(dir, extraAllowedHosts = setOf("127.0.0.1"))
        assertNull(store.loadSession())

        val sessionFile = dir.resolve(DesktopAccountStore.SESSION_FILE_NAME)
        Files.writeString(sessionFile, "{corrupt-json")
        assertNull(store.loadSession())

        Files.writeString(sessionFile, """{"baseUrl":"https://evil.example.com","cookies":{"JSESSIONID":"x"}}""") // pii-ok: synthetic fixture
        assertNull(store.loadSession())

        val secretCookie = "fixture-secret-jsessionid-abc" // pii-ok: synthetic fixture
        val stored = StoredHostEasSession(
            baseUrl = directBaseUrl(),
            cookies = mapOf("JSESSIONID" to secretCookie, "route" to "fixture-route-01"), // pii-ok: synthetic fixture
            endpointMode = "DIRECT",
            displayName = "演示同学",
            maskedStudentId = "20****01",
            department = "计算机学院",
            studentType = "本科生",
            verifiedAtMillis = 1_760_000_000_000L,
        )
        store.saveSession(stored)
        assertEquals(stored, store.loadSession())
        assertFalse(stored.toString().contains(secretCookie))

        val mobileSecret = "fixture-bearer-token-xyz" // pii-ok: synthetic fixture
        val mobileStored = StoredHostEasSession(
            baseUrl = mobileBaseUrl(),
            cookies = emptyMap(),
            accessToken = mobileSecret,
            endpointMode = "DIRECT",
            displayName = "移动同学",
            verifiedAtMillis = 1_760_000_000_500L,
        )
        store.saveSession(mobileStored)
        assertEquals(mobileStored, store.loadSession())
        assertFalse(mobileStored.toString().contains(mobileSecret))

        store.clearSession()
        assertNull(store.loadSession())
        assertFalse(Files.exists(sessionFile))
    }

    @Test
    fun accountStoreCropsSquareScalesTo256PngAndRejectsInvalidImages() {
        val store = newAccountStore("avatar-store")
        assertNull(store.loadAvatarBytes())

        // 400x200 image: left/right 100px strips are red, center 200x200 square is blue
        val wide = BufferedImage(400, 200, BufferedImage.TYPE_INT_ARGB)
        val g = wide.createGraphics()
        try {
            g.color = Color.RED
            g.fillRect(0, 0, 400, 200)
            g.color = Color.BLUE
            g.fillRect(100, 0, 200, 200)
        } finally {
            g.dispose()
        }
        val sourceFile = temp.newFile("wide.png")
        assertTrue(ImageIO.write(wide, "png", sourceFile))

        val pngBytes = store.saveAvatarFromFile(sourceFile)
        assertTrue(pngBytes.isNotEmpty())
        assertTrue(store.avatarFile().isFile)
        assertTrue(pngBytes.contentEquals(store.loadAvatarBytes()!!))

        val decoded = ImageIO.read(ByteArrayInputStream(pngBytes))
        assertNotNull(decoded)
        assertEquals(256, decoded.width)
        assertEquals(256, decoded.height)
        val cornerColor = Color(decoded.getRGB(4, 4), true)
        assertTrue("Expected center-cropped blue pixel, got $cornerColor", cornerColor.blue > 200 && cornerColor.red < 40)

        val missing = File(temp.root, "nonexistent.png")
        assertThrows(IllegalArgumentException::class.java) { store.saveAvatarFromFile(missing) }

        val emptyFile = temp.newFile("empty.png")
        assertThrows(IllegalArgumentException::class.java) { store.saveAvatarFromFile(emptyFile) }

        val badImage = temp.newFile("corrupt.png").apply { writeText("not-an-image") }
        assertThrows(IllegalArgumentException::class.java) { store.saveAvatarFromFile(badImage) }

        val oversized = temp.newFile("oversized.png")
        RandomAccessFile(oversized, "rw").use { it.setLength(DesktopAccountStore.MAX_AVATAR_SOURCE_BYTES + 1L) }
        assertThrows(IllegalArgumentException::class.java) { store.saveAvatarFromFile(oversized) }

        store.clearAvatar()
        assertNull(store.loadAvatarBytes())
        assertFalse(store.avatarFile().exists())
    }

    @Test
    fun startupRestoresSavedSessionAutoPublishesToSharedStoreAndRestoresProfile() {
        val dir = temp.newFolder("restore").toPath()
        val store = DesktopAccountStore(dir, extraAllowedHosts = setOf("127.0.0.1"))
        val sourceImg = BufferedImage(120, 240, BufferedImage.TYPE_INT_RGB).apply {
            createGraphics().apply {
                color = Color(0x2F, 0x6F, 0xEB)
                fillRect(0, 0, 120, 240)
                dispose()
            }
        }
        val rawFile = temp.newFile("tall.png")
        ImageIO.write(sourceImg, "png", rawFile)
        store.saveAvatarFromFile(rawFile)
        store.saveSession(
            StoredHostEasSession(
                baseUrl = directBaseUrl(),
                cookies = mapOf("JSESSIONID" to "fixture-restored-sid", "route" to "fixture-restored-route"), // pii-ok: synthetic fixture
                endpointMode = "DIRECT",
                displayName = "演示同学",
                maskedStudentId = "20****01",
                department = "计算机学院",
                studentType = "本科生",
                verifiedAtMillis = 1_760_000_000_000L,
            ),
        )

        val sharedStore = HostDesktopSharedSessionStore()
        val controller = newController(
            accountStore = store,
            sharedStore = sharedStore,
            initialNickname = "  自定义昵称  ",
            initialBio = "计科二班",
            initialAvatarVersion = 88L,
        )

        val state = controller.currentState()
        assertTrue(state.loggedIn)
        assertFalse(state.sessionExpired)
        assertEquals("演示同学", state.easDisplayName)
        assertEquals("自定义昵称", state.effectiveDisplayName())
        assertEquals("计科二班", state.effectiveSubtitle())
        assertNotNull(state.avatarData)
        assertEquals(88L, state.avatarData?.version)
        assertNotNull(state.verifiedAtText)

        val shared = sharedStore.get(DesktopSharedSessionScopes.HITSZ_EAS)
        assertNotNull(shared)
        assertEquals(DesktopAccountController.HOST_SOURCE_ID, shared!!.sourcePluginId)
        assertEquals("fixture-restored-sid", shared.cookies["JSESSIONID"])
        controller.close()
    }

    @Test
    fun cookieLoginSupportsFallbackRejectsInvalidCookiesAndNeverLogsSecrets() {
        proxyHandler.set { 401 to """{"code":401}""" }
        directHandler.set { cookie ->
            assertTrue(cookie.contains("JSESSIONID=fixture-cookie-fallback")) // pii-ok
            200 to """{"xm":"回退同学","xh":"20990002","yxmc":"电子学院","pylx":"2"}"""
        }

        val logs = mutableListOf<String>()
        val sharedStore = HostDesktopSharedSessionStore()
        val accountStore = newAccountStore("cookie-fallback")
        val controller = newController(accountStore = accountStore, sharedStore = sharedStore, logs = logs)

        controller.loginWithCookie("bad-cookie-without-session")
        assertFalse(controller.currentState().loggedIn)
        assertNotNull(controller.currentState().errorMessage)

        controller.loginWithCookie("JSESSIONID=bad\r\ninject")
        assertFalse(controller.currentState().loggedIn)
        assertNotNull(controller.currentState().errorMessage)

        // Select PROXY first; proxyServer returns 401 so controller falls back to directServer (200)
        controller.selectEndpointMode(HitszEasEndpointMode.PROXY)
        val secretCookie = "fixture-cookie-fallback" // pii-ok: synthetic fixture
        controller.loginWithCookie("JSESSIONID=$secretCookie; route=fixture-route-2")

        val state = controller.currentState()
        assertTrue(state.loggedIn)
        assertEquals("回退同学", state.easDisplayName)
        assertEquals("20****02", state.maskedStudentId)
        assertEquals("电子学院", state.department)
        assertEquals("研究生", state.studentType)
        assertFalse(state.usingMobileToken)
        assertNotNull(accountStore.loadSession())
        assertNotNull(sharedStore.get(DesktopSharedSessionScopes.HITSZ_EAS))
        assertTrue(logs.none { it.contains(secretCookie) })
        controller.close()
    }

    @Test
    fun credentialsLoginUsesMobileLdapAndDoesNotPersistPassword() {
        mobileAuthHandler.set { body ->
            assertTrue(body.contains("username=20990003"))
            200 to """
                {
                  "access_token": "fixture-mobile-access-token",
                  "data": {
                    "yhxm": "移动认证同学",
                    "bmmc": "机电学院",
                    "pylx": "01"
                  },
                  "info": {
                    "yhdm": "20990003"
                  }
                }
            """.trimIndent()
        }

        val dir = temp.newFolder("mobile-login").toPath()
        val accountStore = DesktopAccountStore(dir, extraAllowedHosts = setOf("127.0.0.1"))
        val sharedStore = HostDesktopSharedSessionStore()
        val controller = newController(accountStore = accountStore, sharedStore = sharedStore)

        controller.loginWithCredentials("", "")
        assertNotNull(controller.currentState().errorMessage)

        val secretPassword = "SuperSecretFixturePassword999!" // pii-ok: synthetic fixture
        controller.loginWithCredentials("20990003", secretPassword)

        val state = controller.currentState()
        assertTrue(state.loggedIn)
        assertTrue(state.usingMobileToken)
        assertEquals("移动认证同学", state.easDisplayName)
        assertEquals("20****03", state.maskedStudentId)
        assertEquals("机电学院", state.department)
        assertEquals("本科生", state.studentType)

        val sessionJson = Files.readString(dir.resolve(DesktopAccountStore.SESSION_FILE_NAME))
        assertFalse(sessionJson.contains(secretPassword))
        val shared = sharedStore.get(DesktopSharedSessionScopes.HITSZ_EAS)
        assertNotNull(shared)
        assertEquals("fixture-mobile-access-token", shared!!.accessToken)
        controller.close()
    }

    @Test
    fun webPopupLoginHandlesOutcomesAndVerifiesCookies() {
        val nextResult = AtomicReference<DesktopWebLoginResult>(DesktopWebLoginResult.Cancelled)
        var clearedProfileCount = 0
        val fakeWebService = object : DesktopWebLoginService {
            override val available: Boolean = true
            override val browserName: String = "Microsoft Edge"
            override val hasSharedProfile: Boolean = true
            override fun login(request: DesktopWebLoginRequest): DesktopWebLoginResult = nextResult.get()
            override fun clearSharedProfile() {
                clearedProfileCount++
            }
        }
        val sharedStore = HostDesktopSharedSessionStore()
        val controller = newController(sharedStore = sharedStore, webLoginService = fakeWebService)

        assertTrue(controller.currentState().webLoginAvailable)
        assertEquals("Microsoft Edge", controller.currentState().webLoginBrowserName)
        assertTrue(controller.currentState().hasSharedBrowserProfile)

        controller.loginWithWebPopup()
        assertFalse(controller.currentState().loggedIn)
        assertEquals("已取消独立窗口登录。", controller.currentState().infoMessage)

        nextResult.set(DesktopWebLoginResult.Failed("窗口加载超时"))
        controller.loginWithWebPopup()
        assertEquals("窗口加载超时", controller.currentState().errorMessage)

        nextResult.set(
            DesktopWebLoginResult.Completed(
                cookies = mapOf(
                    "JSESSIONID" to "fixture-popup-jsid", // pii-ok: synthetic fixture
                    "route" to "fixture-popup-route", // pii-ok: synthetic fixture
                ),
                finalUrl = "${directBaseUrl()}/authentication/main",
            ),
        )
        controller.loginWithWebPopup()
        assertTrue(controller.currentState().loggedIn)
        assertEquals("演示同学", controller.currentState().easDisplayName)
        assertNotNull(sharedStore.get(DesktopSharedSessionScopes.HITSZ_EAS))

        controller.logout(clearBrowserProfile = true)
        assertFalse(controller.currentState().loggedIn)
        assertEquals(1, clearedProfileCount)
        assertNull(sharedStore.get(DesktopSharedSessionScopes.HITSZ_EAS))
        controller.close()
    }

    @Test
    fun bidirectionalSharedSessionSyncAndRefreshAndProfileAvatarWork() {
        val accountStore = newAccountStore("sync")
        val sharedStore = HostDesktopSharedSessionStore()
        var lastConfigUpdate: Triple<String, String, Long>? = null
        val controller = newController(
            accountStore = accountStore,
            sharedStore = sharedStore,
            onProfileConfigChanged = { n, b, v -> lastConfigUpdate = Triple(n, b, v) },
        )

        // Default unauthenticated subtitles/displayName
        assertEquals("未登录校园账号", controller.currentState().effectiveDisplayName())
        assertEquals("登录深圳教务 · 全局插件自动复用", controller.currentState().effectiveSubtitle())

        // Plugin publishes a session -> host controller automatically verifies & syncs
        sharedStore.publish(
            DesktopSharedSession(
                scope = DesktopSharedSessionScopes.HITSZ_EAS,
                baseUrl = directBaseUrl(),
                cookies = mapOf("JSESSIONID" to "fixture-plugin-jsid", "route" to "fixture-plugin-route"), // pii-ok: synthetic fixture
                sourcePluginId = "com.stupidtree.hita.desktop.eas.hitsz",
            ),
        )
        assertTrue(controller.currentState().loggedIn)
        assertEquals("演示同学", controller.currentState().easDisplayName)
        assertEquals("20****01 · 计算机学院", controller.currentState().effectiveSubtitle())
        assertNotNull(accountStore.loadSession())

        // Refresh valid session
        controller.refreshSession()
        assertTrue(controller.currentState().loggedIn)
        assertFalse(controller.currentState().sessionExpired)

        // Profile update sanitizes & notifies callback
        controller.updateProfile("  阿哈\n\u0000  ", "  软件工程\t2024级  ")
        assertEquals("阿哈", controller.currentState().nickname)
        assertEquals("软件工程2024级", controller.currentState().bio)
        assertEquals("阿哈", controller.currentState().effectiveDisplayName())
        assertEquals("软件工程2024级", controller.currentState().effectiveSubtitle())
        assertEquals(Triple("阿哈", "软件工程2024级", 0L), lastConfigUpdate)

        // Upload avatar & verify AvatarImageData equality + callback
        val avatarImg = BufferedImage(100, 100, BufferedImage.TYPE_INT_RGB)
        val avatarFile = temp.newFile("avatar-src.png")
        ImageIO.write(avatarImg, "png", avatarFile)
        controller.uploadAvatar(avatarFile)
        val firstAvatar = controller.currentState().avatarData
        assertNotNull(firstAvatar)
        assertEquals(firstAvatar, AvatarImageData(firstAvatar!!.version, firstAvatar.bytes.copyOf()))
        assertNotEquals(firstAvatar, AvatarImageData(firstAvatar.version + 1L, firstAvatar.bytes))
        assertEquals(firstAvatar.version, lastConfigUpdate?.third)

        // Invalid avatar upload keeps previous avatar and sets errorMessage
        val badFile = temp.newFile("not-image.jpg").apply { writeText("corrupt") }
        controller.uploadAvatar(badFile)
        assertNotNull(controller.currentState().errorMessage)
        assertEquals(firstAvatar, controller.currentState().avatarData)

        // Reset avatar
        controller.resetAvatar()
        assertNull(controller.currentState().avatarData)
        assertEquals(0L, lastConfigUpdate?.third)

        // Refresh when server expires session -> marks sessionExpired
        directHandler.set { 401 to """{"code":401}""" }
        controller.refreshSession()
        assertTrue(controller.currentState().sessionExpired)
        assertNotNull(controller.currentState().errorMessage)

        // Plugin clears shared session -> host syncs logout while keeping profile
        sharedStore.clear(DesktopSharedSessionScopes.HITSZ_EAS)
        assertFalse(controller.currentState().loggedIn)
        assertNull(accountStore.loadSession())
        assertEquals("阿哈", controller.currentState().nickname)
        assertEquals("软件工程2024级", controller.currentState().bio)
        controller.close()
    }

    @Test
    fun accountStoreSupportsManualCropOffsetsZoomAndPreviewLoading() {
        val store = newAccountStore("manual-crop")
        val img = BufferedImage(400, 200, BufferedImage.TYPE_INT_ARGB)
        val g = img.createGraphics()
        try {
            // Left half red [0..200), right half green [200..400), plus 100x100 blue center inside left half [50..150, 50..150)
            g.color = Color.RED
            g.fillRect(0, 0, 200, 200)
            g.color = Color.GREEN
            g.fillRect(200, 0, 200, 200)
            g.color = Color.BLUE
            g.fillRect(50, 50, 100, 100)
        } finally {
            g.dispose()
        }
        val sourceFile = temp.newFile("quadrants.png")
        assertTrue(ImageIO.write(img, "png", sourceFile))

        val loaded = store.loadSourceImageForCrop(sourceFile)
        assertEquals(400, loaded.width)
        assertEquals(200, loaded.height)
        assertTrue(loaded.previewBytes.isNotEmpty())

        // Right square crop -> GREEN
        val rightBytes = store.saveAvatarFromFile(
            sourceFile,
            AvatarCropSpec(centerXRatio = 0.75f, centerYRatio = 0.5f, zoom = 1f),
        )
        val rightDecoded = ImageIO.read(ByteArrayInputStream(rightBytes))
        val rightPixel = Color(rightDecoded.getRGB(128, 128), true)
        assertTrue("Expected green pixel on right crop, got $rightPixel", rightPixel.green > 200 && rightPixel.red < 40)

        // Left square zoomed 2x crop -> side=100 centered at (100, 100) -> pure BLUE even at corners!
        val zoomedLeftBytes = store.saveAvatarFromFile(
            sourceFile,
            AvatarCropSpec(centerXRatio = 0.25f, centerYRatio = 0.5f, zoom = 2f),
        )
        val zoomedDecoded = ImageIO.read(ByteArrayInputStream(zoomedLeftBytes))
        val cornerPixel = Color(zoomedDecoded.getRGB(8, 8), true)
        assertTrue("Expected blue pixel on zoomed crop, got $cornerPixel", cornerPixel.blue > 200 && cornerPixel.red < 40)
    }

    @Test
    fun controllerHydratesRealProfileFromLegacyPluginSessionAndPreservesAcrossRefresh() {
        val legacyDir = temp.newFolder("legacy-eas-plugin").toPath()
        val legacyFile = legacyDir.resolve(DesktopAccountStore.SESSION_FILE_NAME)
        val matchingToken = "fixture-mobile-token-legacy-match" // pii-ok: synthetic fixture
        Files.writeString(
            legacyFile,
            """
            {
              "baseUrl": "${mobileBaseUrl()}",
              "cookies": {},
              "accessToken": "$matchingToken",
              "profile": {
                "displayName": "张真实",
                "maskedStudentId": "20****88",
                "school": "未来技术学院",
                "studentType": "本科生"
              }
            }
            """.trimIndent(),
        )

        val accountStore = newAccountStore("legacy-hydrate", legacyPluginSessionPath = legacyFile)
        val sharedStore = HostDesktopSharedSessionStore()
        val controller = newController(accountStore = accountStore, sharedStore = sharedStore)

        // 1) Mismatched token must NOT leak legacy profile AND must NOT show placeholder "已连接深圳教务" as student name
        sharedStore.publish(
            DesktopSharedSession(
                scope = DesktopSharedSessionScopes.HITSZ_EAS,
                baseUrl = mobileBaseUrl(),
                cookies = emptyMap(),
                accessToken = "fixture-other-token-no-profile", // pii-ok: synthetic fixture
                sourcePluginId = "com.stupidtree.hita.desktop.eas.hitsz",
            ),
        )
        assertTrue(controller.currentState().loggedIn)
        assertNull(controller.currentState().easDisplayName)
        assertNull(controller.currentState().maskedStudentId)

        // 2) Matching mobile session from plugin -> hydrates real student profile from legacy session
        sharedStore.publish(
            DesktopSharedSession(
                scope = DesktopSharedSessionScopes.HITSZ_EAS,
                baseUrl = mobileBaseUrl(),
                cookies = emptyMap(),
                accessToken = matchingToken,
                sourcePluginId = "com.stupidtree.hita.desktop.eas.hitsz",
            ),
        )
        val hydrated = controller.currentState()
        assertTrue(hydrated.loggedIn)
        assertTrue(hydrated.usingMobileToken)
        assertEquals("张真实", hydrated.easDisplayName)
        assertEquals("20****88", hydrated.maskedStudentId)
        assertEquals("未来技术学院", hydrated.department)
        assertEquals("本科生", hydrated.studentType)

        // 3) Refreshing mobile session must preserve hydrated real profile instead of overwriting with placeholder
        controller.refreshSession()
        val afterRefresh = controller.currentState()
        assertEquals("张真实", afterRefresh.easDisplayName)
        assertEquals("20****88", afterRefresh.maskedStudentId)
        assertEquals("未来技术学院", afterRefresh.department)
        assertEquals("本科生", afterRefresh.studentType)
        controller.close()
    }

    @Test
    fun avatarCropDialogRendersCleanlyInLightAndDarkThemes() {
        val store = newAccountStore("crop-dialog-render")
        val sourceImg = BufferedImage(320, 200, BufferedImage.TYPE_INT_ARGB)
        val srcFile = temp.newFile("render-crop.png")
        assertTrue(ImageIO.write(sourceImg, "png", srcFile))
        val loaded = store.loadSourceImageForCrop(srcFile)

        listOf(DesktopThemeMode.LIGHT, DesktopThemeMode.DARK).forEach { mode ->
            val scene = ImageComposeScene(width = 720, height = 560) {
                DesktopTheme(mode) {
                    AvatarCropDialog(
                        source = loaded,
                        onPickAnother = {},
                        onConfirm = {},
                        onDismiss = {},
                    )
                }
            }
            try {
                val rendered = scene.render()
                assertTrue(rendered.width > 0 && rendered.height > 0)
            } finally {
                scene.close()
            }
        }
    }

    private class DirectExecutorService : AbstractExecutorService() {
        private var terminated = false
        override fun shutdown() {
            terminated = true
        }

        override fun shutdownNow(): MutableList<Runnable> {
            terminated = true
            return mutableListOf()
        }

        override fun isShutdown(): Boolean = terminated
        override fun isTerminated(): Boolean = terminated
        override fun awaitTermination(timeout: Long, unit: TimeUnit): Boolean = true
        override fun execute(command: Runnable) {
            command.run()
        }
    }
}
