package org.joinmastodon.android.fragments;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.joinmastodon.android.R;
import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

/**
 * Unit tests for composer schedule time validation, partial thread failure
 * message formatting, and poll validation layout resources.
 */
public class ComposeValidationAndRecoveryTest{
	private static final Instant NOW=Instant.parse("2026-12-28T12:00:00Z");

	@Test
	public void scheduleUnderFiveMinutesIsTooSoon(){
		Instant fourMinutes=NOW.plus(4, ChronoUnit.MINUTES).plusSeconds(59);
		assertEquals(R.string.schedule_too_soon, ComposeFragment.validateScheduleInstant(fourMinutes, NOW));
	}

	@Test
	public void scheduleAtExactFiveMinutesIsValid(){
		Instant fiveMinutes=NOW.plus(5, ChronoUnit.MINUTES);
		assertEquals(0, ComposeFragment.validateScheduleInstant(fiveMinutes, NOW));
	}

	@Test
	public void scheduleAtExactOneYearIsValid(){
		Instant oneYear=NOW.plus(365, ChronoUnit.DAYS);
		assertEquals(0, ComposeFragment.validateScheduleInstant(oneYear, NOW));
	}

	@Test
	public void scheduleOverOneYearIsTooFar(){
		Instant overYear=NOW.plus(365, ChronoUnit.DAYS).plusSeconds(1);
		assertEquals(R.string.schedule_too_far, ComposeFragment.validateScheduleInstant(overYear, NOW));
	}

	@Test
	public void partialPublishMessageAppendsServerError(){
		String summary="Posted the first one. Saved the rest as a draft.";
		assertEquals(
				summary+"\n\nRate limit exceeded",
				ComposeFragment.formatPartialPublishMessage(summary, "  Rate limit exceeded  ")
		);
	}

	@Test
	public void partialPublishMessageKeepsSummaryWhenServerErrorBlankOrNull(){
		String summary="Posted the first 2. Saved the rest as a draft.";
		assertEquals(summary, ComposeFragment.formatPartialPublishMessage(summary, null));
		assertEquals(summary, ComposeFragment.formatPartialPublishMessage(summary, "   "));
	}

	@Test
	public void pollOptionLayoutHasAccessibleRemoveButtonAndDragger() throws IOException{
		String xml=readResource("src/main/res/layout/compose_poll_option.xml");
		assertTrue(xml.contains("android:id=\"@+id/remove_poll_option\""));
		assertTrue(xml.contains("android:layout_width=\"48dp\""));
		assertTrue(xml.contains("android:contentDescription=\"@string/delete_poll_option\""));
		assertTrue(xml.contains("android:id=\"@+id/dragger_thingy\""));
	}

	@Test
	public void composeLayoutHasInlinePollErrorBelowPollOptions() throws IOException{
		String xml=readResource("src/main/res/layout/fragment_compose.xml");
		assertTrue(xml.contains("android:id=\"@+id/poll_error\""));
		assertTrue(xml.contains("android:layout_below=\"@id/poll_options\""));
		assertTrue(xml.contains("android:layout_below=\"@id/poll_error\""));
	}

	private static String readResource(String relative) throws IOException{
		Path direct=Paths.get(relative);
		Path resolved=Files.exists(direct) ? direct : Paths.get("mastodon", relative);
		return new String(Files.readAllBytes(resolved), StandardCharsets.UTF_8);
	}
}
