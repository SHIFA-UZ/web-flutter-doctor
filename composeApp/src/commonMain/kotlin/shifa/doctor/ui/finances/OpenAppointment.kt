package shifa.doctor.ui.finances

import kotlinx.datetime.DatePeriod
import kotlinx.datetime.Instant
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import shifa.doctor.data.calendar.CalendarRepository
import shifa.doctor.data.calendar.DayKey
import shifa.doctor.data.model.CalendarEntry
import shifa.doctor.data.model.MyClinic
import shifa.doctor.ui.calendar.CalendarScope
import shifa.doctor.utils.PracticeClock

/**
 * A visit from Finances as its calendar row, to open the appointment panel. The calendar cuts its day in the target
 * doctor's zone: the signed-in doctor's own visit is looked for on its day in [ownZone], a colleague's in the clinic's
 * zone (the zone the app opens a colleague's calendar with). Cached first, then read again; not found, the day before
 * and the day after once each (a visit near midnight when the zone assumed is not the doctor's). A staff account
 * ([ownDoctorId] null) looks every visit up as a colleague's; a visit without a doctor then can't be found. Null when
 * not found (or without a start: no day to look on).
 */
suspend fun findAppointment(
    calendar: CalendarRepository,
    clinic: MyClinic,
    ownDoctorId: Long?,
    ownZone: String?,
    appointmentId: Long,
    start: Instant?,
    doctorId: Long?,
    doctorName: String?,
): Pair<CalendarEntry.Appointment, CalendarScope?>? {
    if (start == null) return null
    val own = ownDoctorId != null && (doctorId == null || doctorId == ownDoctorId)
    // The colleague's calendar (null: the signed-in doctor's own).
    val calendarOf = if (own) null else (doctorId ?: return null)
    val date = PracticeClock(if (own) ownZone else clinic.timeZone).local(start).date
    val scope = calendarOf?.let { CalendarScope(it, doctorName, clinic.timeZone, clinic.address, clinic.clinicId) }

    suspend fun find(
        key: DayKey,
        force: Boolean,
    ) = calendar
        .day(key, force)
        .getOrNull()
        ?.filterIsInstance<CalendarEntry.Appointment>()
        ?.firstOrNull { it.appointmentId == appointmentId }

    val day = DayKey(date, calendarOf)
    val found =
        find(day, force = false)
            ?: find(day, force = true)
            ?: find(DayKey(date.minus(DatePeriod(days = 1)), calendarOf), force = false)
            ?: find(DayKey(date.plus(DatePeriod(days = 1)), calendarOf), force = false)
    return found?.let { it to scope }
}
