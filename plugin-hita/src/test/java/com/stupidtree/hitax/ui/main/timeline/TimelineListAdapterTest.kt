package com.stupidtree.hitax.ui.main.timeline

import android.content.Context
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider
import com.stupidtree.hita.plugin.timetable.R
import com.stupidtree.hitax.data.model.timetable.EventItem
import java.sql.Timestamp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], manifest = Config.NONE)
class TimelineListAdapterTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun invokeBindHolder(
        adapter: TimelineListAdapter,
        holder: RecyclerView.ViewHolder,
        data: EventItem?,
        position: Int,
    ) {
        val method = TimelineListAdapter::class.java.getDeclaredMethod(
            "bindHolder",
            RecyclerView.ViewHolder::class.java,
            EventItem::class.java,
            Int::class.javaPrimitiveType,
        )
        method.isAccessible = true
        method.invoke(adapter, holder, data, position)
    }

    @Test
    fun bindHolder_bindsEmptyAndOutOfBoundsSafelyWithoutThrowing() {
        val adapter = TimelineListAdapter(context, mutableListOf())
        val emptyHolder = TimelineListAdapter.emptyHolder(View(context))
        val hintHolder = createHintHolder()
        val itemHolder = createTimelineHolder()

        invokeBindHolder(adapter, emptyHolder, null, 1)
        invokeBindHolder(adapter, hintHolder, null, 0)
        invokeBindHolder(adapter, itemHolder, null, 99)
        adapter.onBindViewHolder(emptyHolder, 1)
        adapter.onBindViewHolder(hintHolder, 0)
        adapter.onBindViewHolder(itemHolder, 99)

        assertEquals("", hintHolder.hint.text.toString())
        assertEquals("", itemHolder.tv_name.text.toString())
    }

    @Test
    fun bindHolder_bindsHintAndTimelineItemsWithHeaderOffset() {
        val now = System.currentTimeMillis()
        val hintEvent = EventItem().apply {
            id = "hint-1"
            timetableId = "tt-1"
            name = "点击确认课表提示"
            place = ""
            teacher = ""
            from = Timestamp(now)
            to = Timestamp(now + 1_000L)
            fromNumber = 1
            lastNumber = 1
            type = EventItem.TYPE.TAG
            subjectId = ""
        }
        val classEvent = EventItem().apply {
            id = "class-1"
            timetableId = "tt-1"
            name = "高等数学"
            place = "T2301"
            teacher = "张老师"
            from = Timestamp(now + 60_000L)
            to = Timestamp(now + 3_660_000L)
            fromNumber = 1
            lastNumber = 2
            type = EventItem.TYPE.CLASS
            subjectId = "sub-1"
        }
        val adapter = TimelineListAdapter(context, mutableListOf(hintEvent, classEvent))
        var confirmedPosition = -1
        var confirmedHint: EventItem? = null
        adapter.setOnHintConfirmedListener(object : TimelineListAdapter.OnHintConfirmedListener {
            override fun onConfirmed(v: View?, position: Int, hint: EventItem?) {
                confirmedPosition = position
                confirmedHint = hint
            }
        })

        val hintHolder = createHintHolder()
        invokeBindHolder(adapter, hintHolder, hintEvent, 1)
        assertEquals("点击确认课表提示", hintHolder.hint.text.toString())
        hintHolder.button.performClick()
        assertEquals(1, confirmedPosition)
        assertSame(hintEvent, confirmedHint)

        val itemHolder = createTimelineHolder()
        var clickedItem: EventItem? = null
        var clickedPosition = -1
        adapter.setOnItemClickListener(object : com.stupidtree.style.base.BaseListAdapter.OnItemClickListener<EventItem> {
            override fun onItemClick(data: EventItem?, card: View?, position: Int) {
                clickedItem = data
                clickedPosition = position
            }
        })
        invokeBindHolder(adapter, itemHolder, classEvent, 2)
        assertEquals("高等数学", itemHolder.tv_name.text.toString())
        assertEquals("T2301", itemHolder.tv_place?.text.toString())
        itemHolder.itemCard.performClick()
        assertSame(classEvent, clickedItem)
        assertEquals(1, clickedPosition)
    }

    private fun createHintHolder(): TimelineListAdapter.HintHolder {
        val root = FrameLayout(context).apply {
            addView(Button(context).apply { id = R.id.button })
            addView(TextView(context).apply { id = R.id.title })
        }
        return TimelineListAdapter.HintHolder(root)
    }

    private fun createTimelineHolder(): TimelineListAdapter.timelineHolder {
        val root = FrameLayout(context).apply {
            addView(TextView(context).apply { id = R.id.tl_tv_name })
            addView(TextView(context).apply { id = R.id.tl_tv_duration })
            addView(View(context).apply { id = R.id.tl_card })
            addView(TextView(context).apply { id = R.id.tl_tv_place })
        }
        return TimelineListAdapter.timelineHolder(root, 0)
    }
}
