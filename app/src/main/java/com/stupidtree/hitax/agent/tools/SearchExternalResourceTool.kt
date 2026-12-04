package com.stupidtree.hitax.agent.tools

import androidx.lifecycle.LiveData
import androidx.lifecycle.Observer
import com.google.gson.JsonObject
import com.stupidtree.component.data.DataState
import com.stupidtree.hita.api.ResourceDataService
import com.stupidtree.hitax.HApplication
import com.stupidtree.hitax.agent.model.AgentResourceCard
import com.stupidtree.hitax.data.model.resource.CourseResourceItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/** 从独立资料源获取结果；单一来源失败不会清空其他来源的卡片。 */
class SearchExternalResourceTool internal constructor(
    private val hitcs: HitcsCourseIndex,
) : SuspendingReActTool {
    constructor() : this(sharedHitcs)

    override suspend fun execute(input: ReActToolInput): String =
        search(
            extractKeyword(input.arguments)
                ?: input.actionInput.trim().removeSurrounding("{", "}").trim('"'),
            input.onResourceCards,
        ) { keyword -> lookupHoaCourses(input, keyword) }

    internal suspend fun search(
        query: String,
        onCards: (List<AgentResourceCard>) -> Unit,
        lookupHoa: suspend (String) -> List<CourseResourceItem>?,
    ): String = coroutineScope {
        val keyword = query.trim()
        if (keyword.isBlank() || keyword.length > 120 || keyword.any { it.isISOControl() }) {
            return@coroutineScope "资料搜索失败：请输入 1–120 字的课程关键词。"
        }

        val hoa = async {
            sourceCards {
                lookupHoa(keyword)?.take(10)?.map { it.toCard(keyword) }
            }
        }
        val hit = async {
            sourceCards {
                hitcs.search(keyword).map { course ->
                    AgentResourceCard(
                        title = course.title,
                        subtitle = course.group,
                        sourceTag = HitcsCourseIndex.SOURCE,
                        source = HitcsCourseIndex.SOURCE,
                        path = course.path,
                    )
                }
            }
        }
        val hoaCards = hoa.await()
        val hitcsCards = hit.await()
        val lists = listOf(hoaCards.orEmpty(), hitcsCards.orEmpty())
        // 每个来源有相同展示机会；只有 HOA 有结果时保留原来的前十项及顺序。
        val results = (0 until 10).flatMap { index ->
            lists.mapNotNull { cards -> cards.getOrNull(index) }
        }.distinctBy { Triple(it.source, it.path, it.courseCode.ifBlank { it.title }) }.take(10)
        if (results.isNotEmpty()) onCards(results)
        val bySource = listOf("HOA" to hoaCards, HitcsCourseIndex.SOURCE to hitcsCards)
        buildString {
            append(bySource.joinToString("；") { (source, cards) ->
                when {
                    cards == null -> "$source 暂不可用"
                    cards.isEmpty() -> "$source 未找到匹配资料"
                    else -> "$source 找到匹配资料"
                }
            })
            if (results.isNotEmpty()) {
                append("。结果见可点击资料卡片。")
                results.forEachIndexed { index, card ->
                    append("\n${index + 1}. [${card.source}] ${card.title.take(80)}")
                    if (card.subtitle.isNotBlank()) append(" · ${card.subtitle.take(60)}")
                }
            }
        }
    }

    private suspend fun sourceCards(
        block: suspend () -> List<AgentResourceCard>?,
    ): List<AgentResourceCard>? = try {
        withTimeoutOrNull(7_000) { block() }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    internal fun extractKeyword(arguments: JsonObject): String? =
        arguments.stringArg("query", "keyword", "course_name", "param")

    private fun CourseResourceItem.toCard(keyword: String) = AgentResourceCard(
        title = courseName.ifBlank { courseCode.ifBlank { repoName } },
        subtitle = listOf(courseCode, teachers.take(2).joinToString(" / ")).filter { it.isNotBlank() }.joinToString(" · "),
        sourceTag = "HOA",
        source = "HOA",
        path = repoName,
        query = keyword,
        repoName = repoName,
        courseCode = courseCode,
        repoType = repoType.ifBlank { "normal" },
    )

    private companion object {
        val sharedHitcs = HitcsCourseIndex()

        suspend fun lookupHoaCourses(
            input: ReActToolInput,
            keyword: String,
        ): List<CourseResourceItem>? = withContext(Dispatchers.Main.immediate) {
            val service = (input.application as? HApplication)?.pluginHost?.service(ResourceDataService.KEY)
                ?: return@withContext null
            val state = service.searchCourses(keyword).await()
            if (state.state == DataState.STATE.SUCCESS) state.data.orEmpty() else null
        }

        suspend fun <T> LiveData<T>.await(): T {
            var observer: Observer<T>? = null
            try {
                return suspendCancellableCoroutine { cont ->
                    observer = Observer { value -> if (cont.isActive) cont.resume(value) }
                    observeForever(requireNotNull(observer))
                }
            } finally {
                // 此处始终在 Main，即使是来源超时或用户停止对话。
                observer?.let(::removeObserver)
            }
        }
    }
}
