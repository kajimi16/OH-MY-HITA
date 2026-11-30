package com.stupidtree.hita.desktop.data

/** 课表数据库内容损坏或不可读；消息包含具体表/课表 id。 */
class TimetableStoreException(message: String, cause: Throwable? = null) :
    IllegalStateException(message, cause)
