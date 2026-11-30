package com.stupidtree.hitax.data.model.resource

data class CourseResourceItem(
    var repoName: String = "",
    var courseCode: String = "",
    var courseName: String = "",
    var repoType: String = "normal",
    var teachers: List<String> = emptyList(),
    var aliases: List<String> = emptyList(),
)
