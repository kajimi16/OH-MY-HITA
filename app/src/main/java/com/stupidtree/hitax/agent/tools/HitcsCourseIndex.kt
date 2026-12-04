package com.stupidtree.hitax.agent.tools

import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** 只索引公开课程目录名。固定请求不包含查询词，不下载课程文件或执行仓库内容。 */
internal class HitcsCourseIndex(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .callTimeout(5, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build(),
) {
    private val mutex = Mutex()
    private var cached: List<Course>? = null
    private var cachedAt = 0L

    data class Course(val group: String, val title: String, val path: String)

    suspend fun search(keyword: String): List<Course> {
        val compactKeyword = normalize(keyword)
        if (compactKeyword.isEmpty()) return emptyList()
        val courses = mutex.withLock {
            cached?.takeIf { System.nanoTime() - cachedAt < CACHE_NANOS }
                ?: fetch().also {
                    cached = it
                    cachedAt = System.nanoTime()
                }
        }
        return courses.mapNotNull { course ->
            val title = normalize(course.title)
            val group = normalize(course.group)
            val rank = when {
                title == compactKeyword -> 0
                title.startsWith(compactKeyword) -> 1
                compactKeyword in title -> 2
                compactKeyword in group -> 3
                else -> return@mapNotNull null
            }
            course to rank
        }.sortedWith(compareBy({ it.second }, { it.first.title }, { it.first.group }))
            .take(10)
            .map { it.first }
    }

    private suspend fun fetch(): List<Course> = suspendCancellableCoroutine { continuation ->
        val call = client.newCall(Request.Builder().url(INDEX_URL).build())
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                continuation.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                val courses = try {
                    response.use {
                        if (!it.isSuccessful) throw IOException("HITCS index unavailable")
                        val body = it.body ?: throw IOException("Missing HITCS index")
                        val source = body.source()
                        if (body.contentLength() > MAX_INDEX_BYTES || source.request(MAX_INDEX_BYTES + 1)) {
                            throw IOException("HITCS index exceeds size limit")
                        }
                        JsonReader(body.charStream()).use(::readCourses)
                    }
                } catch (e: Exception) {
                    continuation.resumeWithException(e)
                    return
                }
                continuation.resume(courses)
            }
        })
    }

    private fun readCourses(reader: JsonReader): List<Course> {
        val courses = linkedMapOf<String, Course>()
        var complete = false
        var hasTree = false
        reader.beginObject()
        while (reader.hasNext()) {
            when (reader.nextName()) {
                "truncated" -> complete = !reader.nextBoolean()
                "tree" -> {
                    hasTree = true
                    reader.beginArray()
                    while (reader.hasNext()) {
                        var path: String? = null
                        var type: String? = null
                        reader.beginObject()
                        while (reader.hasNext()) {
                            when (reader.nextName()) {
                                "path" -> path = reader.nextString()
                                "type" -> type = reader.nextString()
                                else -> reader.skipValue()
                            }
                        }
                        reader.endObject()
                        if (type == "tree") path?.let(::courseFromPath)?.let { courses[it.path] = it }
                    }
                    reader.endArray()
                }
                else -> reader.skipValue()
            }
        }
        reader.endObject()
        if (!hasTree || !complete || reader.peek() != JsonToken.END_DOCUMENT) {
            throw IOException("Incomplete HITCS index")
        }
        return courses.values.toList()
    }

    companion object {
        const val SOURCE = "HITCS"
        private const val MAX_INDEX_BYTES = 4L * 1024 * 1024
        private val CACHE_NANOS = TimeUnit.HOURS.toNanos(1)
        private val INDEX_URL =
            "https://api.github.com/repos/radiant-abyss/HITCS/git/trees/main?recursive=1".toHttpUrl()
        private val COURSE_ROOT = "https://github.com/radiant-abyss/HITCS/tree/main".toHttpUrl()
        private val GROUPS = setOf(
            "公共课程", "其他课程习题资料（外学院，辅修等）", "计算机科学与技术", "软件工程", "人工智能",
            "信息安全", "网络空间安全", "数据科学与大数据技术", "未来技术非纯计算机课程", "研究生课程(学硕版)", "选修课程",
        )

        private fun courseFromPath(path: String): Course? {
            val segments = path.split('/', limit = 3)
            if (segments.size != 2 || segments[0] !in GROUPS) return null
            val title = segments[1]
            if (title.isBlank() || title.length > 100 || title == "." || title == ".." ||
                title.any { it.isISOControl() || it == '\\' || Character.getType(it) == Character.FORMAT.toInt() }
            ) return null
            return Course(segments[0], title, path)
        }

        fun courseUrl(path: String): HttpUrl? = courseFromPath(path)?.let {
            COURSE_ROOT.newBuilder().addPathSegment(it.group).addPathSegment(it.title).build()
        }

        private fun normalize(text: String): String =
            Normalizer.normalize(text, Normalizer.Form.NFKC).lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }
    }
}
