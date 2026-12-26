package com.brouken.player.tracker

import android.content.Context
import android.text.format.DateFormat
import com.brouken.player.R
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Dates as people say them: "Today", "Fri 9 Jan", "in 3 days", "2 weeks ago". */
object Dates {

    private val ISO = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT)

    fun parse(date: String?): Calendar? {
        if (date == null || date.length < 10) return null
        return try {
            Calendar.getInstance().apply {
                time = synchronized(ISO) { ISO.parse(date.substring(0, 10)) }!!
            }
        } catch (_: Exception) {
            null
        }
    }

    fun iso(calendar: Calendar): String = synchronized(ISO) { ISO.format(calendar.time) }

    /** Days from today to [date] (negative: past), or null. */
    fun daysFromToday(date: String?): Int? {
        val day = parse(date) ?: return null
        val today = parse(TrackerStore.today()) ?: return null
        return Math.round((day.timeInMillis - today.timeInMillis) / 86_400_000.0).toInt()
    }

    private fun pattern(skeleton: String) = DateFormat.getBestDateTimePattern(Locale.getDefault(), skeleton)

    /** "Fri 9 Jan" (with the year when it isn't this one). */
    fun day(date: String?): String {
        val day = parse(date) ?: return ""
        val thisYear = Calendar.getInstance().get(Calendar.YEAR) == day.get(Calendar.YEAR)
        return SimpleDateFormat(pattern(if (thisYear) "EEEdMMM" else "EEEdMMMyyyy"), Locale.getDefault()).format(day.time)
    }

    /** "9 Jan 2027". */
    fun date(date: String?): String {
        val day = parse(date) ?: return ""
        return SimpleDateFormat(pattern("dMMMyyyy"), Locale.getDefault()).format(day.time)
    }

    fun date(time: Long): String = SimpleDateFormat(pattern("dMMMyyyy"), Locale.getDefault()).format(Date(time))

    /** "December 2026". */
    fun month(calendar: Calendar): String =
        SimpleDateFormat(pattern("MMMMyyyy"), Locale.getDefault()).format(calendar.time).replaceFirstChar { it.titlecase(Locale.getDefault()) }

    /** "Today", "Tomorrow", "Yesterday", "in 5 days", "3 days ago", "in 2 weeks". */
    fun relative(context: Context, date: String?): String {
        val days = daysFromToday(date) ?: return ""
        val r = context.resources
        return when {
            days == 0 -> r.getString(R.string.tracker_today)
            days == 1 -> r.getString(R.string.tracker_tomorrow)
            days == -1 -> r.getString(R.string.tracker_yesterday)
            days in 2..13 -> r.getQuantityString(R.plurals.tracker_in_days, days, days)
            days >= 14 && days < 60 -> r.getQuantityString(R.plurals.tracker_in_weeks, days / 7, days / 7)
            days >= 60 -> r.getQuantityString(R.plurals.tracker_in_months, days / 30, days / 30)
            days in -13..-2 -> r.getQuantityString(R.plurals.tracker_days_ago, -days, -days)
            days > -60 -> r.getQuantityString(R.plurals.tracker_weeks_ago, -days / 7, -days / 7)
            else -> date(date)
        }
    }

    /** How long ago [time] was: "Today", "5 days ago", "3 weeks ago", "4 months ago". */
    fun ago(context: Context, time: Long): String {
        if (time <= 0) return ""
        val days = ((System.currentTimeMillis() - time) / 86_400_000L).toInt()
        val r = context.resources
        return when {
            days <= 0 -> r.getString(R.string.tracker_today)
            days == 1 -> r.getString(R.string.tracker_yesterday)
            days < 14 -> r.getQuantityString(R.plurals.tracker_days_ago, days, days)
            days < 60 -> r.getQuantityString(R.plurals.tracker_weeks_ago, days / 7, days / 7)
            days < 730 -> r.getQuantityString(R.plurals.tracker_months_ago, days / 30, days / 30)
            else -> r.getQuantityString(R.plurals.tracker_years_ago, days / 365, days / 365)
        }
    }

    /** "2h 10m", "45m". */
    fun duration(context: Context, minutes: Int): String {
        if (minutes <= 0) return ""
        val h = minutes / 60
        val m = minutes % 60
        return when {
            h == 0 -> context.getString(R.string.tracker_minutes, m)
            m == 0 -> context.getString(R.string.tracker_hours, h)
            else -> context.getString(R.string.tracker_hours_minutes, h, m)
        }
    }
}
