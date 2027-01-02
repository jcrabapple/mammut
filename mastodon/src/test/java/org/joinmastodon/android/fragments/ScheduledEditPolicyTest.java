package org.joinmastodon.android.fragments;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.joinmastodon.android.fragments.ScheduledEditPolicy.PollSnapshot;
import org.joinmastodon.android.fragments.ScheduledEditPolicy.SaveAction;
import org.joinmastodon.android.fragments.ScheduledEditPolicy.Snapshot;
import org.joinmastodon.android.model.Attachment;
import org.joinmastodon.android.model.ScheduledStatus;
import org.joinmastodon.android.model.StatusPrivacy;
import org.junit.Test;

import java.time.Instant;
import java.util.List;

/**
 * JVM unit tests for {@link ScheduledEditPolicy}: content vs time-only diffing,
 * save action routing, and {@link ScheduledStatus} snapshot extraction.
 */
public class ScheduledEditPolicyTest{
	private static final Instant ORIGINAL_TIME=Instant.parse("2027-01-03T18:00:00Z");
	private static final Instant LATER_TIME=Instant.parse("2027-01-04T18:00:00Z");

	private static ScheduledStatus sampleScheduledStatus(){
		ScheduledStatus status=new ScheduledStatus();
		status.id="sched-1";
		status.scheduledAt=ORIGINAL_TIME;
		status.params=new ScheduledStatus.Params();
		status.params.text="Launching our winter photo walk!";
		status.params.spoilerText="Photo walk";
		status.params.sensitive=true;
		status.params.visibility=StatusPrivacy.PUBLIC;
		status.params.language="en";
		Attachment a=new Attachment();
		a.id="att-1";
		status.mediaAttachments=List.of(a);
		return status;
	}

	@Test
	public void identicalStateReturnsNoOp(){
		Snapshot orig=ScheduledEditPolicy.fromScheduledStatus(sampleScheduledStatus());
		Snapshot cur=new Snapshot(
				"Launching our winter photo walk!",
				"Photo walk",
				false,
				StatusPrivacy.PUBLIC,
				"EN",
				List.of("att-1"),
				false,
				null,
				ORIGINAL_TIME
		);
		assertFalse(ScheduledEditPolicy.hasChanges(orig, cur));
		assertEquals(SaveAction.NO_OP, ScheduledEditPolicy.decideSaveAction(orig, cur));
	}

	@Test
	public void timeOnlyChangeRoutesToInPlaceUpdate(){
		Snapshot orig=ScheduledEditPolicy.fromScheduledStatus(sampleScheduledStatus());
		Snapshot cur=new Snapshot(
				"Launching our winter photo walk!",
				"Photo walk",
				true,
				StatusPrivacy.PUBLIC,
				"en",
				List.of("att-1"),
				false,
				null,
				LATER_TIME
		);
		assertTrue(ScheduledEditPolicy.hasChanges(orig, cur));
		assertFalse(ScheduledEditPolicy.hasContentChanges(orig, cur));
		assertEquals(SaveAction.UPDATE_TIME_ONLY, ScheduledEditPolicy.decideSaveAction(orig, cur));
	}

	@Test
	public void textChangeRoutesToReplaceContent(){
		Snapshot orig=ScheduledEditPolicy.fromScheduledStatus(sampleScheduledStatus());
		Snapshot cur=new Snapshot(
				"Launching our winter photo walk! Updated text.",
				"Photo walk",
				true,
				StatusPrivacy.PUBLIC,
				"en",
				List.of("att-1"),
				false,
				null,
				ORIGINAL_TIME
		);
		assertTrue(ScheduledEditPolicy.hasContentChanges(orig, cur));
		assertEquals(SaveAction.REPLACE_CONTENT, ScheduledEditPolicy.decideSaveAction(orig, cur));
	}

	@Test
	public void contentWarningChangeOrRemovalRoutesToReplaceContent(){
		Snapshot orig=ScheduledEditPolicy.fromScheduledStatus(sampleScheduledStatus());
		Snapshot removedCw=new Snapshot(
				"Launching our winter photo walk!",
				"",
				false,
				StatusPrivacy.PUBLIC,
				"en",
				List.of("att-1"),
				false,
				null,
				ORIGINAL_TIME
		);
		assertEquals(SaveAction.REPLACE_CONTENT, ScheduledEditPolicy.decideSaveAction(orig, removedCw));
	}

	@Test
	public void visibilityChangeRoutesToReplaceContent(){
		Snapshot orig=ScheduledEditPolicy.fromScheduledStatus(sampleScheduledStatus());
		Snapshot unlisted=new Snapshot(
				"Launching our winter photo walk!",
				"Photo walk",
				true,
				StatusPrivacy.UNLISTED,
				"en",
				List.of("att-1"),
				false,
				null,
				ORIGINAL_TIME
		);
		assertEquals(SaveAction.REPLACE_CONTENT, ScheduledEditPolicy.decideSaveAction(orig, unlisted));
	}

	@Test
	public void languageChangeRoutesToReplaceContent(){
		Snapshot orig=ScheduledEditPolicy.fromScheduledStatus(sampleScheduledStatus());
		Snapshot french=new Snapshot(
				"Launching our winter photo walk!",
				"Photo walk",
				true,
				StatusPrivacy.PUBLIC,
				"fr",
				List.of("att-1"),
				false,
				null,
				ORIGINAL_TIME
		);
		assertEquals(SaveAction.REPLACE_CONTENT, ScheduledEditPolicy.decideSaveAction(orig, french));
	}

	@Test
	public void mediaOrderOrMetadataChangeRoutesToReplaceContent(){
		ScheduledStatus status=sampleScheduledStatus();
		Attachment a1=new Attachment();
		a1.id="att-1";
		Attachment a2=new Attachment();
		a2.id="att-2";
		status.mediaAttachments=List.of(a1, a2);
		Snapshot orig=ScheduledEditPolicy.fromScheduledStatus(status);

		Snapshot reordered=new Snapshot(
				status.params.text, status.params.spoilerText, true,
				StatusPrivacy.PUBLIC, "en", List.of("att-2", "att-1"), false, null, ORIGINAL_TIME
		);
		assertEquals(SaveAction.REPLACE_CONTENT, ScheduledEditPolicy.decideSaveAction(orig, reordered));

		Snapshot altEdited=new Snapshot(
				status.params.text, status.params.spoilerText, true,
				StatusPrivacy.PUBLIC, "en", List.of("att-1", "att-2"), true, null, ORIGINAL_TIME
		);
		assertEquals(SaveAction.REPLACE_CONTENT, ScheduledEditPolicy.decideSaveAction(orig, altEdited));
	}

	@Test
	public void pollChangesRouteToReplaceContent(){
		ScheduledStatus status=sampleScheduledStatus();
		status.mediaAttachments=List.of();
		status.params.poll=new ScheduledStatus.ScheduledPoll();
		status.params.poll.options=List.of("Morning", "Afternoon");
		status.params.poll.expiresIn="3600";
		status.params.poll.multiple=false;
		Snapshot orig=ScheduledEditPolicy.fromScheduledStatus(status);

		assertNotNull(orig.poll);
		assertEquals(3600, orig.poll.expiresIn);
		assertEquals(List.of("Morning", "Afternoon"), orig.poll.options);

		Snapshot samePollNewTime=new Snapshot(
				status.params.text, status.params.spoilerText, true,
				StatusPrivacy.PUBLIC, "en", List.of(), false,
				new PollSnapshot(List.of("Morning", "Afternoon"), 3600, false),
				LATER_TIME
		);
		assertEquals(SaveAction.UPDATE_TIME_ONLY, ScheduledEditPolicy.decideSaveAction(orig, samePollNewTime));

		Snapshot changedDuration=new Snapshot(
				status.params.text, status.params.spoilerText, true,
				StatusPrivacy.PUBLIC, "en", List.of(), false,
				new PollSnapshot(List.of("Morning", "Afternoon"), 86400, false),
				ORIGINAL_TIME
		);
		assertEquals(SaveAction.REPLACE_CONTENT, ScheduledEditPolicy.decideSaveAction(orig, changedDuration));

		Snapshot changedMultiple=new Snapshot(
				status.params.text, status.params.spoilerText, true,
				StatusPrivacy.PUBLIC, "en", List.of(), false,
				new PollSnapshot(List.of("Morning", "Afternoon"), 3600, true),
				ORIGINAL_TIME
		);
		assertEquals(SaveAction.REPLACE_CONTENT, ScheduledEditPolicy.decideSaveAction(orig, changedMultiple));
	}

	@Test
	public void invalidPollExpiresInFallsBackToOneDay(){
		assertEquals(86400, ScheduledEditPolicy.parsePollExpiresIn(null));
		assertEquals(86400, ScheduledEditPolicy.parsePollExpiresIn("not-a-number"));
		assertEquals(86400, ScheduledEditPolicy.parsePollExpiresIn("0"));
		assertEquals(300, ScheduledEditPolicy.parsePollExpiresIn("300"));
	}

	@Test
	public void resolvePickerInitialInstantUsesProvidedOrFallback(){
		assertEquals(ORIGINAL_TIME, ScheduledEditPolicy.resolvePickerInitialInstant(ORIGINAL_TIME, LATER_TIME));
		assertEquals(LATER_TIME, ScheduledEditPolicy.resolvePickerInitialInstant(null, LATER_TIME));
	}

	@Test
	public void fromScheduledStatusFallsBackToParamsMediaIds(){
		ScheduledStatus status=new ScheduledStatus();
		status.id="sched-2";
		status.scheduledAt=ORIGINAL_TIME;
		status.params=new ScheduledStatus.Params();
		status.params.text="Hi";
		status.params.mediaIds=List.of("m1", "m2");
		Snapshot snap=ScheduledEditPolicy.fromScheduledStatus(status);
		assertEquals(List.of("m1", "m2"), snap.mediaIds);
		assertEquals(StatusPrivacy.PUBLIC, snap.visibility);
		assertNull(snap.language);
	}
}
