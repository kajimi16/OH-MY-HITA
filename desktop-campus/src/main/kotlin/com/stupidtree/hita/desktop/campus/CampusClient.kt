package com.stupidtree.hita.desktop.campus

import com.stupidtree.hita.desktop.eas.hitsz.HitszEasPolicy
import com.stupidtree.hita.plugin.campus.source.LibrarySmartWallSigner
import com.stupidtree.hita.plugin.campus.source.SilentPodSigner
import java.io.IOException
import java.net.URI
import java.net.URLEncoder
import java.security.MessageDigest
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.UUID
import javax.net.ssl.HttpsURLConnection

internal class QueryAccess(
    val eas: String = "",
    val portal: String = "",
    val gateway: Boolean = false,
    val easWebCookie: String = "",
    val easWebProxy: Boolean = false,
)

internal interface CampusBackend {
    fun buildings(access: QueryAccess): List<Building>
    fun rooms(access: QueryAccess, date: LocalDate, building: Building): List<Room>
    fun roomDetails(access: QueryAccess, date: LocalDate, room: Room): RoomDetailResult
    fun library(access: QueryAccess): Library
    fun pods(access: QueryAccess, date: LocalDate): List<Pod>
}

// Headers are passed to their original HTTPS service only. Do not log URLs, raw responses or headers.
internal class CampusRequest(
    val url: URI,
    val headers: Map<String, String> = emptyMap(),
    val form: Map<String, String>? = null,
    val jsonBody: String? = null,
)
internal fun interface CampusTransport { fun read(request: CampusRequest): String }

internal class LiveCampusBackend(private val transport: CampusTransport = HttpsCampusTransport) : CampusBackend {
    @Volatile
    private var calendarCache: Pair<String, TermCalendar>? = null

    override fun buildings(access: QueryAccess): List<Building> = CampusPayload.buildings(
        eas("app/commapp/queryjxllist", access, emptyMap()),
    )

    override fun rooms(access: QueryAccess, date: LocalDate, building: Building): List<Room> {
        val tokenHash = tokenDigest(easToken(access))
        try {
            val slot = resolveTermWeek(access, tokenHash, date)
            if (slot != null) {
                val zc = CharArray(48) { '0' }.apply { this[slot.week] = '1' }.concatToString()
                val form = mapOf(
                    "qsjsz" to slot.week.toString(),
                    "pxn" to slot.xn,
                    "pxq" to slot.xq,
                    "jxl" to building.id,
                    "zc" to zc,
                    "pageSize" to "200",
                    "pageNum" to "1",
                )
                val left = eas("cdkb/querycdzyleftzhou", access, form)
                val right = eas("cdkb/querycdzyrightzhou", access, form)
                return CampusPayload.detailedRooms(left, right, slot.dayOfWeek)
            }
        } catch (failure: CampusQueryException) {
            if (failure.kind == CampusFailure.SESSION) throw failure
        }
        return CampusPayload.rooms(
            eas("app/kbrcbyapp/querycdzyxx", access, mapOf("nyr" to date.toString(), "jxl" to building.id)),
        )
    }

    override fun roomDetails(access: QueryAccess, date: LocalDate, room: Room): RoomDetailResult {
        val webHeaders = portalHeader(access.easWebCookie)
        if (webHeaders.isEmpty()) throw CampusQueryException(CampusFailure.SESSION)
        val origin = easWebOrigin(access.easWebProxy)
        val slot = if (access.eas.isNotBlank()) {
            runCatching {
                resolveTermWeek(access, tokenDigest(easToken(access)), date)
            }.getOrNull()
        } else null
        val (xn, xq) = if (slot != null) {
            slot.xn to slot.xq
        } else {
            val termBody = runCatching {
                postWeb(origin, "component/queryxnxqdata", webHeaders, emptyMap(), refererPath = "/cdkb/querycdkb")
            }.recoverCatching { err ->
                if (err is CampusQueryException && err.kind == CampusFailure.SESSION) throw err
                postWeb(origin, "component/queryXnxq", webHeaders, emptyMap(), refererPath = "/cdkb/querycdkb")
            }.getOrThrow()
            CampusPayload.webCurrentTerm(termBody) ?: throw CampusQueryException(CampusFailure.RESPONSE)
        }
        val body = postWeb(
            origin = origin,
            path = "cdkb/querycdkbList",
            cookieHeaders = webHeaders,
            form = mapOf("cddm" to room.id, "xn" to xn, "xq" to xq),
            refererPath = "/cdkb/querycdkb",
        )
        val entries = CampusPayload.roomScheduleDetails(body, room.id)
        return RoomDetailResult(
            room = room,
            termLabel = "$xn 第${xq}学期",
            week = slot?.week,
            dayOfWeek = date.dayOfWeek.value,
            entries = entries,
        )
    }

    private fun postWeb(
        origin: String,
        path: String,
        cookieHeaders: Map<String, String>,
        form: Map<String, String>,
        refererPath: String,
    ): String = transport.read(
        CampusRequest(
            url = URI.create("${origin.trimEnd('/')}/${path.trimStart('/')}"),
            headers = cookieHeaders + mapOf(
                "RoleCode" to "01",
                "Origin" to origin,
                "Referer" to "$origin$refererPath",
            ),
            form = form,
        ),
    )

    private fun resolveTermWeek(access: QueryAccess, tokenHash: String, date: LocalDate): TermWeekSlot? {
        val cached = calendarCache
        val calendar = if (cached != null && cached.first == tokenHash) {
            cached.second
        } else {
            val (xn, xq) = CampusPayload.currentTerm(eas("app/commapp/queryxnxqlist", access, emptyMap()))
                ?: return null
            val week1Json = easJson("app/Kbcx/query", access, """{"xn":"$xn","xq":"$xq","zc":"1","type":"json"}""")
            val monday = CampusPayload.weekOneMonday(week1Json) ?: return null
            TermCalendar(xn, xq, monday).also { calendarCache = tokenHash to it }
        }
        val days = ChronoUnit.DAYS.between(calendar.week1Monday, date)
        if (days < 0L) return null
        val week = (days / 7L).toInt() + 1
        if (week !in 1..47) return null
        return TermWeekSlot(calendar.xn, calendar.xq, week, date.dayOfWeek.value)
    }

    override fun library(access: QueryAccess): Library {
        val base = "${libraryOrigin(access.gateway)}/smart-wall_api"
        fun query(path: String) = get(
            LibrarySmartWallSigner.signedUrl(base, path, UUID.randomUUID().toString()),
            portalHeader(access.portal),
        )
        val peoples = query("smart-walls/peoples")
        return CampusPayload.library(peoples, query("smart-walls/room-nums"))
    }

    override fun pods(access: QueryAccess, date: LocalDate): List<Pod> {
        val headers = portalHeader(access.portal)
        if (headers.isEmpty()) throw CampusQueryException(CampusFailure.SESSION)
        val base = "${libraryOrigin(access.gateway)}/space-reservation-fg/x-space-reservation-api"
        return CampusPayload.pods(get(SilentPodSigner.signedUrl(
            baseUrl = base,
            path = "web/spaces",
            query = listOf("selectedDate" to date.toString(), "ruleIsNull" to "false", "page" to "1", "limit" to "1000"),
        ), headers))
    }

    private fun easToken(access: QueryAccess): String {
        val raw = headerInput(access.eas)
        val token = raw.replace(Regex("^Bearer +", RegexOption.IGNORE_CASE), "")
        if (token.isBlank() || !token.matches(Regex("[A-Za-z0-9._~+/=-]+"))) {
            throw CampusQueryException(CampusFailure.SESSION)
        }
        return token
    }

    private fun eas(path: String, access: QueryAccess, form: Map<String, String>): String {
        val token = easToken(access)
        return transport.read(CampusRequest(
            URI.create("https://$EAS_HOST/incoSpringBoot/$path"),
            mapOf("Authorization" to "Bearer $token", "rolecode" to "06", "_lang" to "cn"),
            form = form,
        ))
    }

    private fun easJson(path: String, access: QueryAccess, jsonBody: String): String {
        val token = easToken(access)
        return transport.read(CampusRequest(
            URI.create("https://$EAS_HOST/incoSpringBoot/$path"),
            mapOf("Authorization" to "Bearer $token", "rolecode" to "06", "_lang" to "cn"),
            jsonBody = jsonBody,
        ))
    }

    private fun tokenDigest(token: String): String =
        MessageDigest.getInstance("SHA-256").digest(token.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private fun get(url: String, headers: Map<String, String>): String =
        transport.read(CampusRequest(URI.create(url), headers))

    private fun portalHeader(value: String): Map<String, String> {
        val raw = headerInput(value).replace(Regex("^Cookie: *", RegexOption.IGNORE_CASE), "")
        if (raw.isEmpty()) return emptyMap()
        if (raw.split(';').any { part ->
            !part.trim().matches(Regex("[!#$%&'*+.^_`|~0-9A-Za-z-]+=[!-:<-~]+"))
        }) throw CampusQueryException(CampusFailure.SESSION)
        return mapOf("Cookie" to raw)
    }

    private fun headerInput(value: String): String {
        if (value.length > 4096 || value.any { it.code !in 32..126 }) {
            throw CampusQueryException(CampusFailure.SESSION)
        }
        return value.trim()
    }
}

internal const val EAS_HOST = HitszEasPolicy.MOBILE_HOST
internal const val EAS_WEB_HOST = HitszEasPolicy.DIRECT_HOST
internal const val EAS_WEB_PROXY_HOST = HitszEasPolicy.PROXY_HOST
internal const val LIBRARY_HOST = "www.utszlib.edu.cn"
internal const val LIBRARY_GATEWAY = "www-utszlib-edu-cn-s.hitsz.edu.cn"
internal fun easWebOrigin(proxy: Boolean) = if (proxy) HitszEasPolicy.PROXY_BASE_URL else HitszEasPolicy.DIRECT_BASE_URL
internal fun libraryOrigin(gateway: Boolean) = "https://${if (gateway) LIBRARY_GATEWAY else LIBRARY_HOST}"

private object HttpsCampusTransport : CampusTransport {
    private const val MAX_BODY = 2 * 1024 * 1024

    override fun read(request: CampusRequest): String {
        val uri = request.url
        require(uri.scheme == "https" && uri.host in setOf(EAS_HOST, EAS_WEB_HOST, EAS_WEB_PROXY_HOST, LIBRARY_HOST, LIBRARY_GATEWAY) &&
            uri.rawUserInfo == null && uri.port == -1)
        val connection = uri.toURL().openConnection() as HttpsURLConnection
        connection.instanceFollowRedirects = false
        connection.connectTimeout = 8_000
        connection.readTimeout = 12_000
        connection.useCaches = false
        connection.setRequestProperty("Accept", "application/json")
        connection.setRequestProperty("X-Requested-With", "XMLHttpRequest")
        request.headers.forEach { (key, value) -> connection.setRequestProperty(key, value) }
        try {
            val jsonBytes = request.jsonBody?.toByteArray(Charsets.UTF_8)
            val formBytes = if (jsonBytes == null) {
                request.form?.entries?.joinToString("&") { (key, value) ->
                    "${encode(key)}=${encode(value)}"
                }?.toByteArray(Charsets.UTF_8)
            } else null
            val bodyBytes = jsonBytes ?: formBytes
            if (bodyBytes != null) {
                connection.requestMethod = "POST" // 教务的查询接口使用 POST 查询，不执行写操作。
                connection.doOutput = true
                connection.setRequestProperty(
                    "Content-Type",
                    if (jsonBytes != null) "application/json; charset=UTF-8"
                    else "application/x-www-form-urlencoded; charset=UTF-8",
                )
                connection.setFixedLengthStreamingMode(bodyBytes.size)
                connection.outputStream.use { it.write(bodyBytes) }
            }
            val code = connection.responseCode
            if (code == 401 || code == 403 || code in 300..399) throw CampusQueryException(CampusFailure.SESSION)
            if (code >= 500) throw CampusQueryException(CampusFailure.NETWORK)
            if (code !in 200..299) throw CampusQueryException(CampusFailure.RESPONSE)
            val bytes = connection.inputStream.use { it.readNBytes(MAX_BODY + 1) }
            if (bytes.size > MAX_BODY) throw CampusQueryException(CampusFailure.RESPONSE)
            val body = bytes.toString(Charsets.UTF_8).trimStart()
            if (body.startsWith("<")) {
                val gatewayError = "应用服务器连接建立失败" in body || "<title>aTrust</title>" in body
                throw CampusQueryException(if (gatewayError) CampusFailure.NETWORK else CampusFailure.SESSION)
            }
            return body
        } catch (_: IOException) {
            throw CampusQueryException(CampusFailure.NETWORK)
        } finally {
            connection.disconnect()
        }
    }

    private fun encode(s: String) = URLEncoder.encode(s, Charsets.UTF_8)
}
