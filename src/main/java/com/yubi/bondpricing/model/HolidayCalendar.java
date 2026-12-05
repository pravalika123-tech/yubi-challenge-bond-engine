package com.yubi.bondpricing.model;

import java.time.DayOfWeek;
import java.time.LocalDate;

/** Business-day calendar used for payment-date adjustments. */
public interface HolidayCalendar {
    boolean isHoliday(LocalDate date);

    default boolean isBusinessDay(LocalDate date) {
        DayOfWeek dow = date.getDayOfWeek();
        return dow != DayOfWeek.SATURDAY && dow != DayOfWeek.SUNDAY && !isHoliday(date);
    }

    static HolidayCalendar weekendOnly() {
        return date -> false;
    }
}
