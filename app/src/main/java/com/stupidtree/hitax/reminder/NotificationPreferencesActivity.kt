package com.stupidtree.hitax.reminder

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.appcompat.widget.Toolbar
import com.google.android.material.button.MaterialButton
import kotlin.math.roundToInt

/** Notification behavior settings, separate from switches that schedule reminders. */
class NotificationPreferencesActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        render()
    }

    override fun onResume() {
        super.onResume()
        render() // Read the platform changes after the user returns from a channel's screen.
    }

    private fun render() {
        val screen = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        screen.addView(Toolbar(this).apply {
            title = "通知渠道"
            setNavigationIcon(androidx.appcompat.R.drawable.abc_ic_ab_back_material)
            navigationContentDescription = "返回"
            setNavigationOnClickListener { finish() }
        })
        val dp = resources.displayMetrics.density
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val inset = (20 * dp).roundToInt()
            setPadding(inset, inset / 2, inset, inset)
        }
        screen.addView(ScrollView(this).apply { addView(body) })
        body.addView(TextView(this).apply {
            text = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                "声音和震动由 Android 按渠道保存。修改这里不会开启新的提醒任务。"
            } else {
                "按类型设置声音和震动。修改这里不会开启新的提醒任务。"
            }
        })
        HostNotice.entries.forEach { type ->
            HostNotificationChannels.ensure(this, type)
            body.addView(TextView(this).apply {
                text = type.title
                textSize = 18f
                setPadding(0, (18 * dp).roundToInt(), 0, 0)
            })
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                body.addView(TextView(this).apply { text = HostNotificationChannels.systemSummary(this@NotificationPreferencesActivity, type) })
                body.addView(MaterialButton(this).apply {
                    text = "系统设置 · ${type.title}"
                    setOnClickListener {
                        val target = HostNotificationChannels.settingsIntent(this@NotificationPreferencesActivity, type)
                        runCatching { startActivity(target) }.onFailure {
                            runCatching {
                                startActivity(Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                    .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, packageName))
                            }
                        }
                    }
                })
            } else {
                val current = HostNotificationChannels.legacy(this, type)
                fun save(sound: Boolean? = null, vibration: Boolean? = null) {
                    val latest = HostNotificationChannels.legacy(this, type)
                    HostNotificationChannels.saveLegacy(this, type, NoticePreference(
                        sound ?: latest.sound, vibration ?: latest.vibration,
                    ))
                }
                body.addView(SwitchCompat(this).apply {
                    text = "声音"
                    isChecked = current.sound
                    setOnCheckedChangeListener { _, value -> save(sound = value) }
                })
                body.addView(SwitchCompat(this).apply {
                    text = "震动"
                    isChecked = current.vibration
                    setOnCheckedChangeListener { _, value -> save(vibration = value) }
                })
            }
        }
        setContentView(screen)
    }
}
