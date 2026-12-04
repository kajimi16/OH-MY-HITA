package com.stupidtree.hitax.reminder

import androidx.core.app.NotificationCompat
import org.junit.Assert.*
import org.junit.Test

class HostNotificationChannelsTest {
    @Test fun keepsStableDistinctIdsAndRecognizesKnownOwners() {
        assertEquals("course_reminder", HostNotice.COURSE.id)
        assertEquals("score_reminder", HostNotice.SCORE.id)
        assertEquals("todo_deadline", HostNotice.TODO.id)
        assertEquals(3, HostNotice.entries.map { it.id }.toSet().size)
        assertEquals(HostNotice.TODO, noticeForReminder("com.stupidtree.hita.plugin.todo"))
        assertEquals(HostNotice.SCORE, noticeForReminder("com.stupidtree.hita.ui.score"))
        assertEquals(HostNotice.COURSE, noticeForReminder("com.stupidtree.hitax.timetable"))
        assertNull(noticeForReminder("example.course.todo"))
        assertNull(noticeForReminder("example.plugin"))
    }

    @Test fun olderAndroidCanEnableEitherPreferenceIndependently() {
        assertEquals(0, NoticePreference(false, false).legacyDefaults())
        assertEquals(NotificationCompat.DEFAULT_SOUND, NoticePreference(true, false).legacyDefaults())
        assertEquals(NotificationCompat.DEFAULT_VIBRATE, NoticePreference(false, true).legacyDefaults())
        assertEquals(
            NotificationCompat.DEFAULT_SOUND or NotificationCompat.DEFAULT_VIBRATE,
            NoticePreference(true, true).legacyDefaults(),
        )
    }
}
