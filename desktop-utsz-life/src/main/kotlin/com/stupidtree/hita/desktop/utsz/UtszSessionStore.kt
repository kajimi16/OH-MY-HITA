package com.stupidtree.hita.desktop.utsz

import com.stupidtree.hita.desktop.kit.AtomicJsonFileStore
import java.io.File

/**
 * 大学城水电与体育插件本地隔离持久化存储（`utsz-session.json` 与 `utsz-room-pref.json`）。
 *
 * 安全约束：
 * - 文件仅落盘于宿主分配的插件目录 [filesDir]；
 * - 通过 [AtomicJsonFileStore] 原子写盘并收敛权限，清除会话时先零字节覆写再删除。
 */
class UtszSessionStore(
    private val filesDir: File,
    private val extraAllowedHosts: Set<String> = emptySet(),
) {
    private val sessionFile: File = File(filesDir, SESSION_FILE_NAME)
    private val roomPrefFile: File = File(filesDir, ROOM_PREF_FILE_NAME)

    private data class StoredSession(
        val schema: Int = 1,
        val yktdtBaseUrl: String? = null,
        val yktwttBaseUrl: String? = null,
        val synjonesToken: String? = null,
        val yktwttCookies: Map<String, String>? = null,
        val consoleAppId: String? = null,
        val verifiedAtMillis: Long = 0L,
        val sportsVerifiedAtMillis: Long = 0L,
        val userName: String? = null,
        val studentId: String? = null,
    )

    private data class StoredRoomPref(
        val schema: Int = 1,
        val feeitemid: Int = UtszUtilityFeeItem.LIYUAN_6_10.feeItemId,
        val campus: String = "",
        val campusName: String = "",
        val building: String = "",
        val buildingName: String = "",
        val floor: String = "",
        val floorName: String = "",
        val room: String = "",
        val roomName: String = "",
    )

    private val sessionStore = AtomicJsonFileStore.create(
        path = sessionFile.toPath(),
        defaultValue = { StoredSession() },
    )

    private val roomPrefStore = AtomicJsonFileStore.create(
        path = roomPrefFile.toPath(),
        defaultValue = { StoredRoomPref() },
    )

    fun saveSession(session: UtszSession) {
        val cleanYktdt = UtszLifeClient.validateAllowedBaseUrl(
            url = session.yktdtBaseUrl,
            defaultHost = UtszLifeClient.YKTDT_HOST,
            extraAllowedHosts = extraAllowedHosts,
        )
        val cleanYktwtt = UtszLifeClient.validateAllowedBaseUrl(
            url = session.yktwttBaseUrl,
            defaultHost = UtszLifeClient.YKTWTT_HOST,
            extraAllowedHosts = extraAllowedHosts,
        )
        val cleanToken = session.synjonesToken?.takeIf { it.isNotBlank() }?.let {
            UtszLifeClient.normalizeSynjonesToken(it)
        }
        val cleanCookies = if (session.yktwttCookies.isNotEmpty()) {
            UtszLifeClient.sanitizeCookieMap(session.yktwttCookies)
        } else {
            emptyMap()
        }
        sessionStore.save(
            StoredSession(
                schema = 1,
                yktdtBaseUrl = cleanYktdt,
                yktwttBaseUrl = cleanYktwtt,
                synjonesToken = cleanToken,
                yktwttCookies = cleanCookies,
                consoleAppId = session.consoleAppId.ifBlank { UtszLifeClient.DEFAULT_CONSOLE_APP_ID },
                verifiedAtMillis = session.verifiedAtMillis,
                sportsVerifiedAtMillis = session.sportsVerifiedAtMillis,
                userName = session.userName,
                studentId = session.studentId,
            ),
        )
    }

    fun loadSession(): UtszSession? {
        val stored = sessionStore.load()

        val yktdt = stored.yktdtBaseUrl?.let { raw ->
            runCatching {
                UtszLifeClient.validateAllowedBaseUrl(raw, UtszLifeClient.YKTDT_HOST, extraAllowedHosts)
            }.getOrNull()
        } ?: UtszLifeClient.DEFAULT_YKTDT_BASE_URL

        val yktwtt = stored.yktwttBaseUrl?.let { raw ->
            runCatching {
                UtszLifeClient.validateAllowedBaseUrl(raw, UtszLifeClient.YKTWTT_HOST, extraAllowedHosts)
            }.getOrNull()
        } ?: UtszLifeClient.DEFAULT_YKTWTT_BASE_URL

        val token = stored.synjonesToken?.let { raw ->
            runCatching { UtszLifeClient.normalizeSynjonesToken(raw) }.getOrNull()
        }
        val cookies = stored.yktwttCookies?.let { raw ->
            runCatching { UtszLifeClient.sanitizeCookieMap(raw) }.getOrNull()
        }.orEmpty()

        if (token == null && cookies.isEmpty()) return null

        return UtszSession(
            yktdtBaseUrl = yktdt,
            yktwttBaseUrl = yktwtt,
            synjonesToken = token,
            yktwttCookies = cookies,
            consoleAppId = stored.consoleAppId?.takeIf { it.isNotBlank() } ?: UtszLifeClient.DEFAULT_CONSOLE_APP_ID,
            verifiedAtMillis = stored.verifiedAtMillis,
            sportsVerifiedAtMillis = stored.sportsVerifiedAtMillis,
            userName = stored.userName,
            studentId = stored.studentId,
        )
    }

    fun clearSession(): Boolean = sessionStore.delete()

    fun saveRoomPreference(pref: UtszRoomPreference) {
        val validFeeItemId = if (UtszUtilityFeeItem.fromId(pref.feeitemid) != null) {
            pref.feeitemid
        } else {
            UtszUtilityFeeItem.LIYUAN_6_10.feeItemId
        }
        roomPrefStore.save(
            StoredRoomPref(
                schema = 1,
                feeitemid = validFeeItemId,
                campus = pref.campus.trim(),
                campusName = pref.campusName.trim(),
                building = pref.building.trim(),
                buildingName = pref.buildingName.trim(),
                floor = pref.floor.trim(),
                floorName = pref.floorName.trim(),
                room = pref.room.trim(),
                roomName = pref.roomName.trim(),
            ),
        )
    }

    fun loadRoomPreference(): UtszRoomPreference {
        val stored = roomPrefStore.load()
        val validFeeItemId = if (UtszUtilityFeeItem.fromId(stored.feeitemid) != null) {
            stored.feeitemid
        } else {
            UtszUtilityFeeItem.LIYUAN_6_10.feeItemId
        }
        return UtszRoomPreference(
            feeitemid = validFeeItemId,
            campus = stored.campus,
            campusName = stored.campusName,
            building = stored.building,
            buildingName = stored.buildingName,
            floor = stored.floor,
            floorName = stored.floorName,
            room = stored.room,
            roomName = stored.roomName,
        )
    }

    fun clearRoomPreference(): Boolean = roomPrefStore.delete()

    fun sessionFilePath(): File = sessionFile

    fun roomPrefFilePath(): File = roomPrefFile

    companion object {
        const val SESSION_FILE_NAME = "utsz-session.json"
        const val ROOM_PREF_FILE_NAME = "utsz-room-pref.json"
    }
}
