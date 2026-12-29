package org.joinmastodon.android.ui.utils;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.joinmastodon.android.ui.utils.UiUtils.ScheduleDateFormatter;
import org.junit.Test;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Locale;

public class ScheduleDateFormatterTest{

	private static final ZoneId UTC=ZoneId.of("UTC");

	@Test
	public void skeletonSelectionMatchesYearAndClockSettings(){
		assertEquals(ScheduleDateFormatter.SKELETON_12H, ScheduleDateFormatter.skeletonFor(false, false));
		assertEquals(ScheduleDateFormatter.SKELETON_24H, ScheduleDateFormatter.skeletonFor(false, true));
		assertEquals(ScheduleDateFormatter.SKELETON_WITH_YEAR_12H, ScheduleDateFormatter.skeletonFor(true, false));
		assertEquals(ScheduleDateFormatter.SKELETON_WITH_YEAR_24H, ScheduleDateFormatter.skeletonFor(true, true));
	}

	@Test
	public void sameYear12HourIncludesWeekdayMonthDayAndAmPmWithoutYear(){
		ZonedDateTime dt=ZonedDateTime.of(2026, 1, 6, 9, 0, 0, 0, UTC);
		String formatted=ScheduleDateFormatter.format(dt, 2026, Locale.US, false);
		assertEquals("Tue, Jan 6, 9:00 AM", formatted);
		assertFalse(formatted.contains("2026"));
	}

	@Test
	public void sameYear24HourUses24HourClockWithoutAmPm(){
		ZonedDateTime dt=ZonedDateTime.of(2026, 1, 16, 14, 30, 0, 0, UTC);
		String formatted=ScheduleDateFormatter.format(dt, 2026, Locale.US, true);
		assertEquals("Fri, Jan 16, 14:30", formatted);
		assertFalse(formatted.contains("PM"));
		assertFalse(formatted.contains("2026"));
	}

	@Test
	public void nextYear12HourIncludesYearAnd12HourTime(){
		ZonedDateTime dt=ZonedDateTime.of(2027, 1, 1, 0, 0, 0, 0, UTC);
		String formatted=ScheduleDateFormatter.format(dt, 2026, Locale.US, false);
		assertEquals("Fri, Jan 1, 2027, 12:00 AM", formatted);
		assertTrue(formatted.contains("2027"));
	}

	@Test
	public void nextYear24HourIncludesYearAnd24HourTime(){
		ZonedDateTime dt=ZonedDateTime.of(2027, 3, 15, 21, 45, 0, 0, UTC);
		String formatted=ScheduleDateFormatter.format(dt, 2026, Locale.US, true);
		assertEquals("Mon, Mar 15, 2027, 21:45", formatted);
		assertTrue(formatted.contains("2027"));
		assertFalse(formatted.contains("PM"));
	}

	@Test
	public void usesCustomLocalizedPatternResolverAndLocaleSymbols(){
		ZonedDateTime dt=ZonedDateTime.of(2027, 5, 4, 18, 5, 0, 0, UTC);
		String formatted=ScheduleDateFormatter.format(dt, 2026, Locale.GERMANY, true, (locale, skeleton)->{
			assertEquals(Locale.GERMANY, locale);
			assertEquals(ScheduleDateFormatter.SKELETON_WITH_YEAR_24H, skeleton);
			return "EEE, d. MMM uuuu, HH:mm";
		});
		assertTrue(formatted.contains("2027"));
		assertTrue(formatted.contains("18:05"));
		assertTrue(formatted.contains("Mai"));
	}

	@Test
	public void fallsBackGracefullyWhenIcuPatternContainsUnsupportedLetter(){
		ZonedDateTime dt=ZonedDateTime.of(2026, 1, 6, 9, 0, 0, 0, UTC);
		// 'b' is an ICU flexible day-period letter rejected by java.time.DateTimeFormatter (JDK 17 & Android API 23-33).
		String formatted=ScheduleDateFormatter.format(dt, 2026, Locale.US, false,
				(locale, skeleton)->"EEE, d MMM, b h:mm");
		assertEquals("Tue, Jan 6, 9:00 AM", formatted);

		String blankFallback=ScheduleDateFormatter.format(dt, 2026, Locale.US, true,
				(locale, skeleton)->"   ");
		assertEquals("Tue, Jan 6, 09:00", blankFallback);
	}
}
