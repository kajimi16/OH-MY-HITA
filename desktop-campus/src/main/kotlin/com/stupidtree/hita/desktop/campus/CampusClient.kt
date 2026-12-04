package com.stupidtree.hita.desktop.campus

import com.stupidtree.hita.plugin.campus.source.LibrarySmartWallSigner
import com.stupidtree.hita.plugin.campus.source.SilentPodSigner
import java.io.IOException
import java.net.URI
import java.net.URLEncoder
import java.time.LocalDate
import java.util.UUID
import javax.net.ssl.HttpsURLConnection

internal class QueryAccess(
    val eas: String = "",
    val portal: String = "",
    val gateway: Boolean = false,
)

internal interface CampusBackend {
    fun buildings(access: QueryAccess): List<Building>
    fun rooms(access: QueryAccess, date: LocalDate, building: Building): List<Room>
    fun library(access: QueryAccess): Library
    fun pods(access: QueryAccess, date: LocalDate): List<Pod>
}

// Headers are passed to their original HTTPS service only. Do not log URLs, raw responses or headers.
internal class CampusRequest(
    val url: URI,
    val headers: Map<String, String> = emptyMap(),
    val form: Map<String, String>? = null,
)
internal fun interface CampusTransport { fun read(request: CampusRequest): String }

internal class LiveCampusBackend(private val transport: CampusTransport = HttpsCampusTransport) : CampusBackend {
    override fun buildings(access: QueryAccess): List<Building> = CampusPayload.buildings(
        eas("app/commapp/queryjxllist", access, emptyMap()),
    )

    override fun rooms(access: QueryAccess, date: LocalDate, building: Building): List<Room> = CampusPayload.rooms(
        eas("app/kbrcbyapp/querycdzyxx", access, mapOf("nyr" to date.toString(), "jxl" to building.id)),
    )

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

    private fun eas(path: String, access: QueryAccess, form: Map<String, String>): String {
        val raw = headerInput(access.eas)
        val token = raw.replace(Regex("^Bearer +", RegexOption.IGNORE_CASE), "")
        if (token.isBlank() || !token.matches(Regex("[A-Za-z0-9._~+/=-]+"))) {
            throw CampusQueryException(CampusFailure.SESSION)
        }
        return transport.read(CampusRequest(
            URI.create("https://$EAS_HOST/incoSpringBoot/$path"),
            mapOf("Authorization" to "Bearer $token", "rolecode" to "06", "_lang" to "cn"),
            form,
        ))
    }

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

internal const val EAS_HOST = "mjw.hitsz.edu.cn"
internal const val LIBRARY_HOST = "www.utszlib.edu.cn"
internal const val LIBRARY_GATEWAY = "www-utszlib-edu-cn-s.hitsz.edu.cn"
internal fun libraryOrigin(gateway: Boolean) = "https://${if (gateway) LIBRARY_GATEWAY else LIBRARY_HOST}"

private object HttpsCampusTransport : CampusTransport {
    private const val MAX_BODY = 2 * 1024 * 1024

    override fun read(request: CampusRequest): String {
        val uri = request.url
        require(uri.scheme == "https" && uri.host in setOf(EAS_HOST, LIBRARY_HOST, LIBRARY_GATEWAY) &&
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
            request.form?.let { params ->
                val bytes = params.entries.joinToString("&") { (key, value) ->
                    "${encode(key)}=${encode(value)}"
                }.toByteArray(Charsets.UTF_8)
                connection.requestMethod = "POST" // 教务的查询接口使用表单 POST，不执行写操作。
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                connection.setFixedLengthStreamingMode(bytes.size)
                connection.outputStream.use { it.write(bytes) }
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
