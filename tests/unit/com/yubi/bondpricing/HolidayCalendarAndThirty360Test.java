package com.yubi.bondpricing;

import com.yubi.bondpricing.convention.DayCountCalculator;
import com.yubi.bondpricing.model.BondTermSheet;
import com.yubi.bondpricing.model.BusinessDayConvention;
import com.yubi.bondpricing.model.CashFlow;
import com.yubi.bondpricing.model.DayCountBasis;
import com.yubi.bondpricing.model.HolidayCalendar;
import com.yubi.bondpricing.schedule.CashFlowScheduleGenerator;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import java.math.RoundingMode;

class HolidayCalendarAndThirty360Test {
        private static int days30(LocalDate start, LocalDate end) {
        return DayCountCalculator.yearFraction(start, end, DayCountBasis.THIRTY_360_US)
                .multiply(BigDecimal.valueOf(360))
                .setScale(0, RoundingMode.HALF_UP)
                .intValueExact();
    }

    @Test
    void thirty360UsHandlesFebruaryMonthEndsAndDay31() {
        assertEquals(360, days30(LocalDate.of(2023, 2, 28), LocalDate.of(2024, 2, 29)));
        assertEquals(360, days30(LocalDate.of(2024, 2, 29), LocalDate.of(2025, 2, 28)));
        assertEquals(180, days30(LocalDate.of(2023, 2, 28), LocalDate.of(2023, 8, 31)));
        assertEquals(28, days30(LocalDate.of(2023, 1, 31), LocalDate.of(2023, 2, 28)));
        assertEquals(63, days30(LocalDate.of(2024, 3, 28), LocalDate.of(2024, 5, 31)));
    }

    @Test
    void followingConventionSkipsConfiguredHolidayAfterWeekend() {
        BondTermSheet bond = new BondTermSheet("HOLIDAY", new BigDecimal("1000"), new BigDecimal("0.05"), 2,
                LocalDate.of(2024, 1, 6), LocalDate.of(2025, 1, 6), DayCountBasis.ACT_365_FIXED,
                BusinessDayConvention.FOLLOWING, (LocalDate) null);
        HolidayCalendar calendar = date -> date.equals(LocalDate.of(2024, 7, 8));
        CashFlowScheduleGenerator generator = new CashFlowScheduleGenerator();
        List<CashFlow> defaultCalendar = generator.generate(bond);
        List<CashFlow> customCalendar = generator.generate(bond, calendar);
        assertEquals(LocalDate.of(2024, 7, 8), defaultCalendar.get(0).paymentDate());
        assertEquals(LocalDate.of(2024, 7, 9), customCalendar.get(0).paymentDate());
        assertEquals(defaultCalendar.get(0).accrualEnd(), customCalendar.get(0).accrualEnd());
    }
}
