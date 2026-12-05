package com.stupidtree.hita.desktop.campusnet

import java.util.Locale

data class SrunOnlineStatus(
    val online: Boolean,
    val statusText: String,
    val onlineIp: String? = null,
    val userMac: String? = null,
    val sumBytes: Long = 0L,
    val allBytes: Long = 0L,
    val sumSeconds: Long = 0L,
    val userBalance: Double? = null,
    val walletBalance: Double? = null,
    val productName: String? = null,
    val billingName: String? = null,
) {
    val usedTrafficText: String get() = formatBytes(sumBytes)
    val totalTrafficText: String get() = if (allBytes > 0L) formatBytes(allBytes) else "不限/按策略"
    val durationText: String get() = formatDuration(sumSeconds)

    companion object {
        fun formatBytes(bytes: Long): String {
            if (bytes <= 0L) return "0 B"
            val gb = bytes / (1024.0 * 1024.0 * 1024.0)
            if (gb >= 1.0) return String.format(Locale.US, "%.2f GB", gb)
            val mb = bytes / (1024.0 * 1024.0)
            if (mb >= 1.0) return String.format(Locale.US, "%.1f MB", mb)
            val kb = bytes / 1024.0
            return if (kb >= 1.0) String.format(Locale.US, "%.0f KB", kb) else "$bytes B"
        }

        fun formatDuration(seconds: Long): String {
            if (seconds <= 0L) return "0 分钟"
            val h = seconds / 3600
            val m = (seconds % 3600) / 60
            return if (h > 0) "${h} 小时 ${m} 分钟" else "${m} 分钟"
        }
    }
}

data class SrunOnlineDevice(
    val ip: String,
    val loginTime: String,
    val duration: String,
    val productName: String,
    val mac: String,
    val onlineId: String? = null,
)

data class SrunBillingProduct(
    val productName: String,
    val billingStrategy: String,
    val usedTraffic: String,
    val usedDuration: String,
    val consumption: String,
    val balance: String,
    val checkoutDate: String,
)

data class Srun8800Snapshot(
    val csrfToken: String,
    val devices: List<SrunOnlineDevice>,
    val products: List<SrunBillingProduct>,
) {
    override fun toString(): String =
        "Srun8800Snapshot(devices=${devices.size}, products=${products.size}, hasCsrf=${csrfToken.isNotBlank()})"
}

data class Srun8800Session(
    val baseUrl: String,
    val cookies: Map<String, String>,
    val verifiedAtMillis: Long = 0L,
) {
    override fun toString(): String =
        "Srun8800Session(baseUrl=$baseUrl, cookieKeys=${cookies.keys.sorted()}, verifiedAtMillis=$verifiedAtMillis)"
}

data class CampusNetUiState(
    val srunStatus: SrunOnlineStatus? = null,
    val srunError: String? = null,
    val loggedIn8800: Boolean = false,
    val sessionExpired8800: Boolean = false,
    val snapshot8800: Srun8800Snapshot? = null,
    val verifiedAtText: String? = null,
    val busy: Boolean = false,
    val busyMessage: String? = null,
    val infoMessage: String? = null,
    val errorMessage: String? = null,
)
