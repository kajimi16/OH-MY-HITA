package com.stupidtree.hita.desktop.homework.model

/** 课程文档目录节点类型。 */
enum class CourseDocNodeKind {
    DOC,
    CATEGORY,
}

/** 课程文档导航树节点。 */
data class CourseDocNavNode(
    val id: String,
    val kind: CourseDocNodeKind,
    val title: String,
    val docId: String? = null,
    val slug: String? = null,
    val includedInSearch: Boolean = true,
    val children: List<CourseDocNavNode> = emptyList(),
) {
    fun firstDocId(): String? {
        if (!docId.isNullOrBlank()) return docId
        for (child in children) {
            val found = child.firstDocId()
            if (!found.isNullOrBlank()) return found
        }
        return null
    }

    fun countDocs(): Int = collectDocIds(LinkedHashSet()).size

    private fun collectDocIds(out: MutableSet<String>): Set<String> {
        if (!docId.isNullOrBlank()) out += docId
        for (child in children) {
            child.collectDocIds(out)
        }
        return out
    }

    fun findBreadcrumbPath(targetDocId: String): List<String>? {
        if (docId == targetDocId) return listOf(title)
        for (child in children) {
            val childPath = child.findBreadcrumbPath(targetDocId)
            if (childPath != null) return listOf(title) + childPath
        }
        return null
    }
}

/** 课程文档目录树。 */
data class CourseDocNavigation(
    val courseId: String,
    val navigationVersion: Int,
    val items: List<CourseDocNavNode>,
) {
    fun firstDocId(): String? {
        for (node in items) {
            val found = node.firstDocId()
            if (!found.isNullOrBlank()) return found
        }
        return null
    }

    fun totalDocCount(): Int {
        val ids = LinkedHashSet<String>()
        fun collect(nodes: List<CourseDocNavNode>) {
            for (node in nodes) {
                if (!node.docId.isNullOrBlank()) ids += node.docId
                collect(node.children)
            }
        }
        collect(items)
        return ids.size
    }

    fun breadcrumbFor(docId: String): List<String> {
        for (node in items) {
            val path = node.findBreadcrumbPath(docId)
            if (path != null) return path
        }
        return emptyList()
    }
}

data class DocInlineLink(
    val label: String,
    val href: String,
)

data class DocTaskItem(
    val checked: Boolean,
    val text: String,
)

/** 已发布课程文档的结构化正文块。 */
sealed class CourseDocBlock {
    data class Heading(val level: Int, val text: String) : CourseDocBlock()
    data class Paragraph(val text: String, val links: List<DocInlineLink> = emptyList()) : CourseDocBlock()
    data class BulletList(val items: List<String>) : CourseDocBlock()
    data class OrderedList(val start: Int = 1, val items: List<String>) : CourseDocBlock()
    data class TaskList(val items: List<DocTaskItem>) : CourseDocBlock()
    data class CodeBlock(val language: String?, val code: String) : CourseDocBlock()
    data class Blockquote(val text: String) : CourseDocBlock()
    data class Callout(val kind: String, val title: String?, val text: String) : CourseDocBlock()
    data class Formula(val latex: String) : CourseDocBlock()
    data class Table(val headers: List<String>, val rows: List<List<String>>) : CourseDocBlock()
    data class AttachmentCard(val attachment: HomeworkAttachment) : CourseDocBlock()
    data class ImageNote(val alt: String?, val attachment: HomeworkAttachment?) : CourseDocBlock()
    object HorizontalRule : CourseDocBlock()
}

/** 已发布课程文档完整详情。 */
data class CourseDocDetail(
    val courseId: String,
    val courseTitle: String,
    val docId: String,
    val title: String,
    val revisionNumber: Int,
    val slug: String?,
    val blocks: List<CourseDocBlock>,
    val plainText: String,
    val attachments: List<HomeworkAttachment>,
    val images: List<HomeworkAttachment>,
    val webUrl: String,
)

/** 课程文档全文检索命中项。 */
data class CourseDocSearchHit(
    val docId: String,
    val title: String,
    val path: List<String>,
    val snippets: List<String>,
)
