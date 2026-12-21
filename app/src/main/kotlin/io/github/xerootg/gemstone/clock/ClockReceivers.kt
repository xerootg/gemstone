package io.github.xerootg.gemstone.clock

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.github.xerootg.gemstone.GemApp

/** Gets what the clock asked Android to send back when a time comes, and what its notice's buttons send; see [Fired]. Only this app sends either. */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val clock = (context.applicationContext as? GemApp)?.clock ?: return
        when (intent.action) {
            Fired.ALARM -> clock.alarmFired(intent.getStringExtra(Fired.ID).orEmpty(), intent.getLongExtra(Fired.WHEN, 0L))
            Fired.SNOOZE -> clock.snoozeFired(intent.getStringExtra(Fired.ID))
            Fired.TIMER -> clock.timerFired()
            Fired.SLEEP -> clock.snooze(intent.getIntExtra(Fired.MINUTES, AlarmRules.SNOOZE_MINUTES))
            Fired.WAKE -> clock.dismiss()
        }
    }
}

/**
 * What Android sends that moves the alarms on. A restart loses what the clock asked it to ring
 * (see [Clock.caughtUp]); the phone's clock, its date or its zone changing moves what "7:30" is;
 * and the permission to ring at the very minute coming back is another chance to ask for exactly
 * that. Each is asked for again. The system alone sends any of them.
 */
class ClockEvents : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val clock = (context.applicationContext as? GemApp)?.clock ?: return
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) clock.caughtUp() else clock.plan()
    }
}
