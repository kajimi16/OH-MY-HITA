@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.stupidtree.hita.desktop.campus

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Surface
import androidx.compose.material.darkColors
import androidx.compose.material.lightColors
import androidx.compose.runtime.Composable
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import com.stupidtree.hita.desktop.api.DesktopSharedSession
import com.stupidtree.hita.desktop.api.DesktopSharedSessionScopes
import com.stupidtree.hita.desktop.api.DesktopSharedSessionStore
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicBoolean

class CampusPanelInteractionTest {
    @Test fun usersCanFilterClassroomsRefreshLibraryAndInspectPodWindows() {
        val fixture = FixtureBackend()
        underScene({ CampusPanel(fixture, LocalDate.of(2030, 1, 24)) }) { scene ->
            scene.click("读取教学楼")
            scene.awaitText("示例·北教学楼")
            scene.click("查询空教室")
            scene.awaitText("找到 3 间教室")
            scene.click("至第 2 节")
            scene.click("第 4 节")
            scene.awaitText("找到 2 间教室")
            assertFalse(scene.texts.any { it == "B120" })
            val keyword = scene.nodes.single { it.config.getOrNull(SemanticsActions.SetText) != null }
            assertTrue(keyword.config[SemanticsActions.SetText].action!!.invoke(AnnotatedString("B108")))
            scene.awaitText("找到 1 间教室")
            scene.awaitText("B108")
            scene.evidence("classrooms")

            scene.click("图书馆")
            scene.click("刷新图书馆")
            scene.awaitText("当前 127 人 · 今日到馆 318 人次")
            scene.evidence("library")
            fixture.failLibrary.set(true)
            scene.click("刷新图书馆")
            scene.awaitText("刷新失败，显示上次结果", prefix = true)
            assertTrue(scene.texts.any { it.contains("当前 127 人") })

            scene.click("静音舱")
            scene.click("刷新静音舱")
            scene.awaitText("09:00-10:00　11:00-13:00　18:00-20:00")
            scene.awaitText("没有已确认的空闲时段")
            scene.evidence("pods")

            scene.click("空教室")
            scene.awaitText("找到 1 间教室")
        }
    }

    @Test fun usersCanInspectBorrowedAndOccupiedClassroomReasonsInLightAndDarkThemes() {
        val detailedBackend = DetailedFixtureBackend()
        underScene({ CampusPanel(detailedBackend, LocalDate.of(2030, 1, 24)) }) { scene ->
            scene.click("读取教学楼")
            scene.awaitText("示例·北教学楼")
            scene.click("查询空教室")
            scene.awaitText("找到 3 间教室")
            scene.awaitText("H301")
            scene.awaitText("单节排课/借用/考试")

            // 扩大到第 12 节后，仅 H301 全天空闲；再切换「被借用」，应能看到 H302 的借用/排课明细与座位/可借标记。
            scene.click("至第 2 节")
            scene.click("第 12 节")
            scene.awaitText("找到 1 间教室")
            scene.click("被借用")
            scene.awaitText("找到 1 间教室")
            scene.awaitText("H302")
            scene.awaitText("40 座")
            scene.awaitText("可借")
            scene.awaitText("借用 1 节")
            scene.awaitText("排课 2 节")
            assertFalse(scene.texts.any { it == "H408" })

            // 切换「全部教室」可同时查看空闲、借用、排课与考试教室。
            scene.click("全部教室")
            scene.awaitText("找到 3 间教室")
            scene.awaitText("H408")
            scene.awaitText("考试 1 节")
            scene.evidence("detailed-rooms")
        }

        // 深色主题离屏渲染验证
        val darkScene = ImageComposeScene(width = 1040, height = 760) {
            MaterialTheme(colors = darkColors()) {
                Surface(Modifier.fillMaxSize()) {
                    CampusPanel(detailedBackend, LocalDate.of(2030, 1, 24))
                }
            }
        }
        try {
            assertNotNull(darkScene.render(System.nanoTime()))
        } finally {
            darkScene.close()
        }
    }

    @Test fun usersCanInspectRoomBorrowerNamePhoneAndReasonInDetailDialog() {
        val detailedBackend = DetailedFixtureBackend()
        val sharedStore = FakeSharedSessionStore(
            DesktopSharedSession(
                scope = DesktopSharedSessionScopes.HITSZ_EAS,
                baseUrl = "https://$EAS_WEB_HOST",
                cookies = mapOf("SESSION" to "demo-web-fixture"), // pii-ok: synthetic fixture
                sourcePluginId = "com.stupidtree.hita.desktop.eas.hitsz",
                accessToken = "demo-mobile-token",
            ),
        )
        underScene({
            CampusPanel(
                backend = detailedBackend,
                today = LocalDate.of(2030, 1, 24),
                sharedSessions = sharedStore,
            )
        }) { scene ->
            scene.click("读取教学楼")
            scene.awaitText("示例·北教学楼")
            scene.click("查询空教室")
            scene.click("至第 2 节")
            scene.click("第 12 节")
            scene.click("被借用")
            scene.awaitText("H302")

            scene.click("H302")
            scene.awaitText("H302 借用与占用详情")
            scene.awaitText("借用人：示例借用人")
            scene.awaitText("联系电话：13800000000") // pii-ok: synthetic fixture
            scene.awaitText("借用原因：学院专题分享")
            scene.evidence("room-borrow-detail")

            scene.click("本学期全部")
            scene.awaitText("周一 · 第 3 节")
            scene.click("关闭")
        }

        // 未携带网页教务 Cookie 时，弹窗应引导一键登录或手动粘贴 Cookie。
        underScene({ CampusPanel(detailedBackend, LocalDate.of(2030, 1, 24)) }) { scene ->
            scene.click("读取教学楼")
            scene.click("查询空教室")
            scene.click("至第 2 节")
            scene.click("第 12 节")
            scene.click("被借用")
            scene.click("H302")
            scene.awaitText("H302 借用与占用详情")
            scene.awaitText("手动粘贴 Cookie")
        }
    }

    private fun underScene(content: @Composable () -> Unit, block: (ImageComposeScene) -> Unit) {
        val scene = ImageComposeScene(width = 1040, height = 760) {
            MaterialTheme(colors = lightColors()) { Surface(Modifier.fillMaxSize()) { content() } }
        }
        try { block(scene) } finally { scene.close() }
    }

    private val ImageComposeScene.nodes: List<SemanticsNode>
        get() = semanticsOwners.flatMap { it.getAllSemanticsNodes(mergingEnabled = true) }
    private val SemanticsNode.labels: List<String>
        get() = config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
    private val ImageComposeScene.texts: List<String> get() = nodes.flatMap { it.labels }

    private fun ImageComposeScene.click(label: String) {
        awaitText(label)
        val callback = nodes.firstNotNullOfOrNull { node ->
            if (label in node.labels) node.config.getOrNull(SemanticsActions.OnClick)?.action else null
        }
        assertNotNull("Click action for $label", callback)
        assertTrue(callback!!.invoke())
        frame()
    }

    private fun ImageComposeScene.frame() { render(System.nanoTime()).close() }

    private fun ImageComposeScene.awaitText(label: String, prefix: Boolean = false) {
        repeat(250) {
            frame()
            if (texts.any { if (prefix) it.startsWith(label) else it == label }) return
            Thread.sleep(20)
        }
        fail("Expected $label, saw $texts")
    }

    private fun ImageComposeScene.evidence(name: String) {
        val dir = System.getProperty("campusEvidenceDir") ?: return
        val target = File(dir, "$name.png")
        target.parentFile.mkdirs()
        render(System.nanoTime()).use { snapshot ->
            snapshot.encodeToData()!!.use { target.writeBytes(it.bytes) }
        }
    }
}

private class FixtureBackend : CampusBackend {
    val failLibrary = AtomicBoolean(false)
    override fun buildings(access: QueryAccess) = CampusPayload.buildings(DEMO_BUILDINGS)
    override fun rooms(access: QueryAccess, date: LocalDate, building: Building) = CampusPayload.rooms(DEMO_ROOMS)
    override fun roomDetails(access: QueryAccess, date: LocalDate, room: Room) =
        RoomDetailResult(room = room, termLabel = "2029-2030 第2学期", week = 1, dayOfWeek = date.dayOfWeek.value, entries = emptyList())
    override fun library(access: QueryAccess): Library {
        if (failLibrary.get()) throw CampusQueryException(CampusFailure.NETWORK)
        return CampusPayload.library(DEMO_PEOPLE, DEMO_SEATS)
    }
    override fun pods(access: QueryAccess, date: LocalDate) = CampusPayload.pods(DEMO_PODS)
}

private class DetailedFixtureBackend : CampusBackend {
    override fun buildings(access: QueryAccess) = CampusPayload.buildings(DEMO_BUILDINGS)
    override fun rooms(access: QueryAccess, date: LocalDate, building: Building) =
        CampusPayload.detailedRooms(DEMO_LEFT_ZHOU, DEMO_RIGHT_ZHOU, dayOfWeek = 4)
    override fun roomDetails(access: QueryAccess, date: LocalDate, room: Room) = RoomDetailResult(
        room = room,
        termLabel = "2029-2030 第2学期",
        week = 14,
        dayOfWeek = 4,
        entries = listOf(
            RoomDetailEntry(
                roomCode = room.id,
                weekday = 4,
                period = 9,
                weeks = setOf(14),
                kind = RoomOccupancyKind.BORROW,
                title = "学院专题分享",
                borrower = "示例借用人",
                phone = "13800000000", // pii-ok: synthetic fixture
                reason = "学院专题分享",
                teacher = null,
                courseCode = null,
                rawText = "【借用】[14周]使用人：示例借用人 联系电话：13800000000 借用原因：学院专题分享", // pii-ok: synthetic fixture
            ),
            RoomDetailEntry(
                roomCode = room.id,
                weekday = 1,
                period = 3,
                weeks = setOf(1, 3, 5, 7, 9, 11, 13, 15),
                kind = RoomOccupancyKind.CLASS,
                title = "数据结构",
                borrower = null,
                phone = null,
                reason = null,
                teacher = "李老师",
                courseCode = "CS2001",
                rawText = "【本】数据结构[1-15单周][J3]",
            ),
        ),
    )
    override fun library(access: QueryAccess) = CampusPayload.library(DEMO_PEOPLE, DEMO_SEATS)
    override fun pods(access: QueryAccess, date: LocalDate) = CampusPayload.pods(DEMO_PODS)
}

private class FakeSharedSessionStore(
    private var current: DesktopSharedSession? = null,
) : DesktopSharedSessionStore {
    override fun get(scope: String): DesktopSharedSession? =
        current?.takeIf { it.scope == scope }
    override fun publish(session: DesktopSharedSession) {
        current = session
    }
    override fun clear(scope: String) {
        if (current?.scope == scope) current = null
    }
    override fun addListener(scope: String, listener: (DesktopSharedSession?) -> Unit): () -> Unit = {}
}
