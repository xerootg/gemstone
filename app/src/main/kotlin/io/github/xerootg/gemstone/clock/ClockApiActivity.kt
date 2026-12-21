package io.github.xerootg.gemstone.clock

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.provider.AlarmClock
import android.text.format.DateFormat
import android.widget.Toast
import io.github.xerootg.gemstone.GemApp
import java.util.Locale

/**
 * What another app asks of the clock through Android's alarm intents: SET_ALARM, SET_TIMER,
 * DISMISS_ALARM, SNOOZE_ALARM and DISMISS_TIMER (see [AlarmClock]). Each is done behind no
 * screen of its own, and the clock opens where it is wanted. In the manifest this activity asks
 * the caller for Android's SET_ALARM permission, so only an app Android allows can switch an
 * alarm on unseen.
 *
 * An alarm or a timer asked for with its UI skipped is set at once and said in a toast; one
 * asked for otherwise opens the clock's form with what was asked filled in. A dismiss or a
 * snooze acts on the alarm ringing; with none ringing, the alarms are shown, where one can be
 * switched off by hand.
 */
class ClockApiActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val clock = (application as GemApp).clock
        val asked = intent
        if (asked != null) {
            when (asked.action) {
                AlarmClock.ACTION_SET_ALARM -> setAlarm(clock, Requests.alarm(asked))
                AlarmClock.ACTION_SET_TIMER -> setTimer(clock, Requests.timer(asked))
                AlarmClock.ACTION_SNOOZE_ALARM -> answer(clock, Requests.snoozeMinutes(asked) ?: AlarmRules.SNOOZE_MINUTES)
                AlarmClock.ACTION_DISMISS_ALARM -> answer(clock, null)
                // With no timer named, every one that has run out is dismissed; a timer still running is left alone.
                AlarmClock.ACTION_DISMISS_TIMER -> clock.waiting.value?.takeIf { it.alarmId == null }?.let { clock.dismiss() }
            }
        }
        finish()
    }

    private fun setAlarm(clock: Clock, request: AlarmRequest) {
        val saved = clock.setAlarm(request)
        if (saved != null) {
            say("alarm set for ${AlarmRules.clock(saved.minuteOfDay, is24(), Locale.getDefault())}")
            return
        }
        // The clock's form, starting from what was asked; a time not asked for is the next half hour.
        val draft = clock.draft()
        clock.held = ClockPage.AlarmForm(
            start = draft.copy(
                minuteOfDay = request.minuteOfDay ?: draft.minuteOfDay,
                days = request.days,
                name = request.name,
                sound = request.sound,
                vibrate = request.vibrate,
            ),
        )
        open(null)
    }

    private fun setTimer(clock: Clock, request: TimerRequest) {
        val length = request.lengthMs
        if (length != null && clock.setTimer(request)) {
            say("timer set: ${ClockText.length(length)}")
            return
        }
        // The clock's timer, as long as was asked, waiting for its start.
        length?.let { clock.setTimerLength(it, request.name) }
        open(ClockSection.Timer)
    }

    /** Dismisses the alarm ringing, or snoozes it for [minutes] where minutes are given; with none ringing, the alarms are shown. */
    private fun answer(clock: Clock, minutes: Int?) {
        when {
            clock.waiting.value?.alarmId == null -> open(ClockSection.Alarms)
            minutes == null -> clock.dismiss()
            else -> clock.snooze(minutes)
        }
    }

    private fun say(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

    private fun is24() = DateFormat.is24HourFormat(this)

    /** Opens the clock on [section], or on the page kept for it where none is given. */
    private fun open(section: ClockSection?) {
        val intent = Intent(this, ClockActivity::class.java)
        if (section != null) intent.putExtra(ClockActivity.SECTION, section.ordinal) else intent.putExtra(ClockActivity.PAGE, true)
        startActivity(intent)
    }
}
