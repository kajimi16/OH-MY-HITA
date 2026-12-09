package com.stupidtree.hita.desktop.eas.advanced

import java.time.LocalDate

// ---- Feature 1: Exams & Seat Number + Agenda Sync ----

fun EasAdvancedController.refreshExams() {
    val snap = currentState()
    val term = snap.selectedTerm
    if (term == null) {
        updateState { it.copy(errorMessage = "请先连接教务以获取学期列表") }
        return
    }
    val activeWeb = webSession
    val activeMobile = mobileSession
    if (activeWeb == null && activeMobile == null) {
        updateState { it.copy(errorMessage = "请先登录 Web 教务或移动教务") }
        return
    }
    runAsync("正在查询 ${term.displayName} 考试安排与座位号…") {
        val collected = mutableListOf<EasExamItem>()
        if (activeWeb != null) {
            val res = client.fetchWebExams(activeWeb, term)
            webSession = res.session
            storage.saveWebSession(res.session)
            collected += res.value
        }
        if (collected.isEmpty() && activeMobile != null) {
            val res = client.fetchMobileExams(activeMobile, term)
            mobileSession = res.session
            storage.saveMobileSession(res.session)
            collected += res.value
        }
        updateState {
            it.copy(
                exams = collected,
                infoMessage = "已同步 ${collected.size} 场考试安排，并更新至宿主「今日日程」。",
                errorMessage = null,
            )
        }
        persistCache()
        onAgendaChanged()
    }
}

// ---- Feature 2: Credit Progress & Curriculum Plan ----

fun EasAdvancedController.refreshCreditProgress() {
    val activeWeb = webSession
    if (activeWeb == null) {
        updateState { it.copy(errorMessage = "学分进度审计需使用 Web 教务会话，请先完成 Web 登录。") }
        return
    }
    val cutoff = currentState().selectedTerm?.termKey.orEmpty()
    runAsync("正在审计培养方案学分进度…") {
        val res = client.fetchCreditProgress(activeWeb, cutoff)
        webSession = res.session
        storage.saveWebSession(res.session)
        val firstModId = res.value.modules.firstOrNull()?.moduleId
        val inlineList = firstModId?.let { res.value.moduleCourses[it] }.orEmpty()
        updateState {
            it.copy(
                profile = res.session.profile ?: it.profile,
                creditProgress = res.value,
                selectedModuleId = firstModId,
                selectedModuleCourses = inlineList,
                infoMessage = "学分审计完成：已完成 ${res.value.summary.completedCredits} / 要求 ${res.value.summary.requiredCredits} 学分。",
                errorMessage = null,
            )
        }
        persistCache()
    }
}

fun EasAdvancedController.selectCreditModule(module: CreditModuleNode) {
    val snap = currentState()
    val activeWeb = webSession
    val planCode = snap.creditProgress?.summary?.planCode.orEmpty()
    val cached = snap.creditProgress?.moduleCourses?.get(module.moduleId)
    if (!cached.isNullOrEmpty()) {
        updateState {
            it.copy(selectedModuleId = module.moduleId, selectedModuleCourses = cached, errorMessage = null)
        }
        return
    }
    if (activeWeb == null) return
    runAsync("正在加载「${module.moduleName}」下属课程明细…") {
        val res = client.fetchCreditModuleCourses(activeWeb, module.moduleId, module.moduleName, planCode)
        webSession = res.session
        storage.saveWebSession(res.session)
        updateState {
            it.copy(
                selectedModuleId = module.moduleId,
                selectedModuleCourses = res.value,
                infoMessage = "已加载模块「${module.moduleName}」共 ${res.value.size} 门课程。",
                errorMessage = null,
            )
        }
    }
}

fun EasAdvancedController.loadCurriculumPlans(isPostgraduate: Boolean, grade: String = "", version: String = "") {
    val activeWeb = webSession
    if (activeWeb == null) {
        updateState { it.copy(errorMessage = "查询培养方案需先登录 Web 教务。") }
        return
    }
    runAsync("正在查询${if (isPostgraduate) "研究生" else "本科"}培养方案目录…") {
        val res = client.fetchCurriculumPlans(activeWeb, isPostgraduate, grade, version)
        webSession = res.session
        storage.saveWebSession(res.session)
        updateState {
            it.copy(
                planPostgradMode = isPostgraduate,
                plans = res.value,
                selectedPlan = res.value.firstOrNull(),
                postgradGroups = emptyList(),
                planCourses = emptyList(),
                infoMessage = "已检索到 ${res.value.size} 份培养方案。",
                errorMessage = null,
            )
        }
    }
}

fun EasAdvancedController.selectCurriculumPlan(plan: CurriculumPlanSummary) {
    val activeWeb = webSession ?: return
    runAsync("正在加载培养方案「${plan.planName}」课程体系…") {
        if (plan.isPostgraduate) {
            val tree = client.fetchPostgradGroupTree(activeWeb, plan.fah, plan.bgid)
            webSession = tree.session
            storage.saveWebSession(tree.session)
            val firstGroup = tree.value.firstOrNull()
            val courses = if (firstGroup != null) {
                val c = client.fetchPostgradGroupCourses(tree.session, plan.fah, plan.bgid, firstGroup.kzid)
                webSession = c.session
                storage.saveWebSession(c.session)
                c.value
            } else {
                emptyList()
            }
            updateState {
                it.copy(
                    selectedPlan = plan,
                    postgradGroups = tree.value,
                    selectedPostgradGroupId = firstGroup?.kzid,
                    planCourses = courses,
                    infoMessage = "已加载研究生课组 ${tree.value.size} 个。",
                    errorMessage = null,
                )
            }
        } else {
            val res = client.fetchUndergradPlanCourses(activeWeb, plan.fah, plan.bgid)
            webSession = res.session
            storage.saveWebSession(res.session)
            updateState {
                it.copy(
                    selectedPlan = plan,
                    postgradGroups = emptyList(),
                    selectedPostgradGroupId = null,
                    planCourses = res.value,
                    infoMessage = "已加载本科培养方案共 ${res.value.size} 门课程。",
                    errorMessage = null,
                )
            }
        }
    }
}

fun EasAdvancedController.selectPostgradGroup(group: PostgradCourseGroup) {
    val activeWeb = webSession ?: return
    val plan = currentState().selectedPlan ?: return
    runAsync("正在加载课组「${group.groupName}」课程…") {
        val res = client.fetchPostgradGroupCourses(activeWeb, plan.fah, plan.bgid, group.kzid)
        webSession = res.session
        storage.saveWebSession(res.session)
        updateState {
            it.copy(
                selectedPostgradGroupId = group.kzid,
                planCourses = res.value,
                errorMessage = null,
            )
        }
    }
}

// ---- Feature 3: Academic Calendar & School-wide Search ----

fun EasAdvancedController.loadAcademicCalendar() {
    val activeWeb = webSession
    val term = currentState().selectedTerm
    if (activeWeb == null || term == null) {
        updateState { it.copy(errorMessage = "请先登录 Web 教务并选择学期。") }
        return
    }
    runAsync("正在获取 ${term.displayName} 校历…") {
        val res = client.fetchAcademicCalendar(activeWeb, term.yearCode, term.termCode)
        webSession = res.session
        storage.saveWebSession(res.session)
        updateState {
            it.copy(
                calendarMonths = res.value,
                infoMessage = "已加载校历共 ${res.value.size} 个月份。",
                errorMessage = null,
            )
        }
        persistCache()
    }
}

fun EasAdvancedController.searchCatalogCourses(keyword: String) {
    val activeWeb = webSession
    if (activeWeb == null) {
        updateState { it.copy(errorMessage = "检索全校课程库需先登录 Web 教务。") }
        return
    }
    runAsync("正在检索全校课程库…") {
        val res = client.searchCourseCatalog(activeWeb, keyword)
        webSession = res.session
        storage.saveWebSession(res.session)
        updateState {
            it.copy(
                catalogCourses = res.value,
                infoMessage = "全校课程库检索到 ${res.value.size} 条结果。",
                errorMessage = null,
            )
        }
    }
}

fun EasAdvancedController.searchSchoolTasks(keyword: String, level: String = "1") {
    val activeWeb = webSession
    val term = currentState().selectedTerm
    if (activeWeb == null || term == null) {
        updateState { it.copy(errorMessage = "检索全校课表任务需先登录 Web 教务并选择学期。") }
        return
    }
    runAsync("正在检索全校教学任务…") {
        val res = client.searchSchoolTasks(activeWeb, term, level = level, keyword = keyword)
        webSession = res.session
        storage.saveWebSession(res.session)
        updateState {
            it.copy(
                schoolTasks = res.value,
                infoMessage = "全校开课检索到 ${res.value.size} 项教学任务。",
                errorMessage = null,
            )
        }
    }
}

fun EasAdvancedController.loadLotteryResults() {
    val activeWeb = webSession
    val term = currentState().selectedTerm
    if (activeWeb == null || term == null) {
        updateState { it.copy(errorMessage = "查询选课抽签结果需先登录 Web 教务并选择学期。") }
        return
    }
    runAsync("正在查询 ${term.displayName} 选课抽签结果…") {
        val res = client.fetchLotteryResults(activeWeb, term)
        webSession = res.session
        storage.saveWebSession(res.session)
        updateState {
            it.copy(
                lotteryResults = res.value,
                infoMessage = "已加载 ${res.value.size} 条抽签结果。",
                errorMessage = null,
            )
        }
    }
}
