package com.stupidtree.hita.desktop.eas.advanced

import com.stupidtree.hita.desktop.api.DesktopTimetableImportMode
import com.stupidtree.hita.desktop.api.DesktopTimetableImportResult
import com.stupidtree.hita.desktop.eas.hitsz.HitszEasPolicy
import java.time.LocalDate

// ---- Feature 4: Lab LIMS Timetable & Merge to Desktop Timetable ----

fun EasAdvancedController.refreshLimsSchedule(termIdOverride: String? = null) {
    val activeLims = limsSession
    if (activeLims == null) {
        updateState { it.copy(errorMessage = "请先登录实验中心 LIMS (lab.hitsz.edu.cn)。") }
        return
    }
    runAsync("正在从实验中心拉取实验课表（LIMS 响应较慢，请稍候）…") {
        fetchAndStoreLims(activeLims, termIdOverride)
    }
}

internal fun EasAdvancedController.fetchAndStoreLims(candidate: LimsSession, termIdOverride: String? = null) {
    val res = client.fetchLimsSchedule(candidate, termIdOverride)
    limsSession = res.session
    storage.saveLimsSession(res.session)
    updateState {
        it.copy(
            limsLoggedIn = true,
            limsSessionExpired = false,
            limsTerm = res.termInfo,
            limsSessions = res.sessions,
            limsExcludedTheoryCount = res.excludedTheoryCount,
            limsExcludedExamCount = res.excludedExamCount,
            infoMessage = "实验课表已加载：${res.sessions.size} 条实验安排（已过滤理论课 ${res.excludedTheoryCount} 条、排考 ${res.excludedExamCount} 条，严格剥离第 [14] 列隐私学号）。",
            errorMessage = null,
        )
    }
    persistCache()
}

fun EasAdvancedController.importLimsToDesktopTimetable(
    mode: DesktopTimetableImportMode = currentState().limsImportMode,
    termStartDateText: String = currentState().limsTermStartDateInput,
): DesktopTimetableImportResult? {
    val snap = currentState()
    val sessions = snap.limsSessions
    if (sessions.isEmpty()) {
        updateState { it.copy(errorMessage = "暂无可导入的实验课表，请先刷新 LIMS 实验课表。") }
        return null
    }
    val importer = importerProvider()
    if (importer == null) {
        updateState { it.copy(errorMessage = "当前宿主未注册课表导入服务。") }
        return null
    }
    val startDate = runCatching { LocalDate.parse(termStartDateText.trim()) }.getOrElse {
        updateState { it.copy(errorMessage = "开学第一周日期格式无效，应为 YYYY-MM-DD。") }
        return null
    }
    val request = LimsTimetableMapper.toImportRequest(
        termInfo = snap.limsTerm,
        sessions = sessions,
        termStartDate = startDate,
        mode = mode,
        zone = zone,
        nowMillis = clockMillis(),
    )
    val result = importer.importTimetable(request)
    updateState {
        it.copy(
            lastLimsImportResult = result,
            infoMessage = "已合并实验课表「${result.timetableName}」（新增 ${result.addedEvents}、更新 ${result.updatedEvents}、跳过重复 ${result.skippedDuplicates}）。",
            errorMessage = null,
        )
    }
    return result
}

// ---- Feature 5: Gated Write Operations + Read Tools + Browser Fallback ----

fun EasAdvancedController.acceptWriteConsent() {
    val svc = writeConsent
    if (svc == null) {
        updateState { it.copy(writeConsentAccepted = true) }
        return
    }
    svc.accept()
    updateState {
        it.copy(
            writeConsentAccepted = svc.isAccepted(),
            writeConsentSummary = svc.consentSummary(),
            infoMessage = "已确认写操作风险协议，可自主发起单次教务操作。",
            errorMessage = null,
        )
    }
}

fun EasAdvancedController.revokeWriteConsent() {
    writeConsent?.revoke()
    updateState {
        it.copy(
            writeConsentAccepted = writeConsent?.isAccepted() ?: false,
            infoMessage = "已撤回写操作确认，所有内置写入按钮已锁定。",
        )
    }
}

fun EasAdvancedController.refreshToolsData() {
    val snap = currentState()
    val activeWeb = webSession
    val activeMobile = mobileSession
    val term = snap.selectedTerm
    if (activeWeb == null && activeMobile == null) {
        updateState { it.copy(errorMessage = "请先登录 Web 或移动教务。") }
        return
    }
    runAsync("正在加载收藏入口、个人日程与选课状态…") {
        var favs = snap.favorites
        var menus = snap.menuNodes
        var cats = snap.scheduleCategories
        var schedules = snap.personalSchedules
        var enrolled = snap.mobileEnrolledCourses

        if (activeWeb != null) {
            var s: EasWebSession = activeWeb
            runCatching { client.fetchFavorites(s) }.getOrNull()?.let { s = it.session; favs = it.value }
            runCatching { client.fetchTopMenus(s) }.getOrNull()?.let { s = it.session; menus = it.value }
            runCatching { client.fetchScheduleCategories(s) }.getOrNull()?.let { s = it.session; cats = it.value }
            runCatching { client.fetchPersonalSchedules(s) }.getOrNull()?.let { s = it.session; schedules = it.value }
            webSession = s
            storage.saveWebSession(s)
        }
        if (activeMobile != null && term != null) {
            runCatching { client.fetchMobileEnrolledCourses(activeMobile, term) }.onSuccess {
                mobileSession = it.session
                storage.saveMobileSession(it.session)
                enrolled = it.value
            }
        }
        updateState {
            it.copy(
                favorites = favs,
                menuNodes = menus,
                scheduleCategories = cats,
                personalSchedules = schedules,
                mobileEnrolledCourses = enrolled,
                infoMessage = "已刷新收藏（${favs.size}）、日程（${schedules.size}）与已选课程（${enrolled.size}）。",
                errorMessage = null,
            )
        }
    }
}

fun EasAdvancedController.searchMobileSelectableCourses(keyword: String, selectionModeCode: String = "bx-b-b") {
    val activeMobile = mobileSession
    val term = currentState().selectedTerm
    if (activeMobile == null || term == null) {
        updateState { it.copy(errorMessage = "检索可选课程需先登录移动教务 (mjw) 并选择学期。") }
        return
    }
    runAsync("正在检索可选课程…") {
        val res = client.fetchMobileSelectableCourses(activeMobile, term, keyword = keyword, selectionModeCode = selectionModeCode)
        mobileSession = res.session
        storage.saveMobileSession(res.session)
        updateState {
            it.copy(
                mobileSelectableCourses = res.value,
                infoMessage = "已检索到 ${res.value.size} 门可选课程。",
                errorMessage = null,
            )
        }
    }
}

fun EasAdvancedController.pinFavorite(qxdm: String) {
    if (!requireWriteConsent()) return
    val activeWeb = webSession ?: run {
        updateState { it.copy(errorMessage = "修改首页收藏需先登录 Web 教务。") }
        return
    }
    if (qxdm.isBlank()) return
    runAsync("正在添加到首页收藏…") {
        val res = client.pinFavorite(activeWeb, qxdm.trim())
        val listRes = client.fetchFavorites(res.session)
        webSession = listRes.session
        storage.saveWebSession(listRes.session)
        updateState {
            it.copy(favorites = listRes.value, infoMessage = res.value, errorMessage = null)
        }
    }
}

fun EasAdvancedController.unpinFavorite(qxdm: String) {
    if (!requireWriteConsent()) return
    val activeWeb = webSession ?: run {
        updateState { it.copy(errorMessage = "移除首页收藏需先登录 Web 教务。") }
        return
    }
    if (qxdm.isBlank()) return
    runAsync("正在移除首页收藏…") {
        val res = client.unpinFavorite(activeWeb, qxdm.trim())
        val listRes = client.fetchFavorites(res.session)
        webSession = listRes.session
        storage.saveWebSession(listRes.session)
        updateState {
            it.copy(favorites = listRes.value, infoMessage = res.value, errorMessage = null)
        }
    }
}

fun EasAdvancedController.addPersonalSchedule(
    title: String,
    content: String,
    timeText: String,
    categoryCode: String = "04",
) {
    if (!requireWriteConsent()) return
    val activeWeb = webSession ?: run {
        updateState { it.copy(errorMessage = "新增个人日程需先登录 Web 教务。") }
        return
    }
    if (title.isBlank() || timeText.isBlank()) {
        updateState { it.copy(errorMessage = "请输入日程标题与时间（如 2026-12-06 14:00:00）。") }
        return
    }
    runAsync("正在提交个人日程…") {
        val res = client.addPersonalSchedule(activeWeb, title, content, timeText, categoryCode)
        val listRes = client.fetchPersonalSchedules(res.session)
        webSession = listRes.session
        storage.saveWebSession(listRes.session)
        updateState {
            it.copy(personalSchedules = listRes.value, infoMessage = res.value, errorMessage = null)
        }
    }
}

fun EasAdvancedController.deletePersonalSchedule(id: String) {
    if (!requireWriteConsent()) return
    val activeWeb = webSession ?: run {
        updateState { it.copy(errorMessage = "删除个人日程需先登录 Web 教务。") }
        return
    }
    if (id.isBlank()) return
    runAsync("正在删除个人日程…") {
        val res = client.deletePersonalSchedule(activeWeb, id)
        val listRes = client.fetchPersonalSchedules(res.session)
        webSession = listRes.session
        storage.saveWebSession(listRes.session)
        updateState {
            it.copy(personalSchedules = listRes.value, infoMessage = res.value, errorMessage = null)
        }
    }
}

fun EasAdvancedController.addMobileToSelectionCart(course: MobileSelectableCourse, selectionModeCode: String = "bx-b-b") {
    if (!requireWriteConsent()) return
    val activeMobile = mobileSession
    val term = currentState().selectedTerm
    if (activeMobile == null || term == null) {
        updateState { it.copy(errorMessage = "加入选课车需先登录移动教务 (mjw) 并选择学期。") }
        return
    }
    runAsync("正在提交「${course.courseName}」至选课车…") {
        val res = client.addMobileToSelectionCart(activeMobile, term, course.id, selectionModeCode)
        mobileSession = res.session
        storage.saveMobileSession(res.session)
        updateState {
            it.copy(infoMessage = "${course.courseName}：${res.value}", errorMessage = null)
        }
    }
}

private fun EasAdvancedController.requireWriteConsent(): Boolean {
    val accepted = writeConsent?.isAccepted() ?: currentState().writeConsentAccepted
    if (!accepted) {
        updateState {
            it.copy(
                writeConsentAccepted = false,
                errorMessage = "写操作未获风险协议确认：请先阅读并同意风险提示，或点击「打开原教务网页」直接办理。",
            )
        }
        return false
    }
    return true
}

fun EasAdvancedController.openOriginalEasWebPage() {
    openExternalUrl(currentState().endpointMode.loginPortalUrl, "教务原网页")
}

fun EasAdvancedController.openOriginalLimsWebPage() {
    openExternalUrl(HitszEasPolicy.LAB_LOGIN_URL, "实验中心原网页")
}

private fun EasAdvancedController.openExternalUrl(url: String, label: String) {
    if (!HitszEasPolicy.isAllowedLoginUrl(url)) {
        updateState { it.copy(errorMessage = "目标链接不在校园域名白名单内") }
        return
    }
    val res = browserOpener(url)
    if (res.isSuccess) {
        updateState { it.copy(infoMessage = "已在系统浏览器打开$label。", errorMessage = null) }
    } else {
        val copied = clipboardCopier(url).isSuccess
        val hint = if (copied) "已复制链接到剪贴板：$url" else "请手动访问：$url"
        updateState { it.copy(errorMessage = "无法自动打开浏览器，$hint") }
    }
}
