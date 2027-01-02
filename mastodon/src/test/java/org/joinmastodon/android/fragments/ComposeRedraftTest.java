package org.joinmastodon.android.fragments;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.joinmastodon.android.fragments.ComposeFragment.PublishKeys;
import org.joinmastodon.android.model.Status;
import org.joinmastodon.android.model.StatusPrivacy;
import org.junit.Test;

public class ComposeRedraftTest{

	@Test
	public void extractRedraftTextPrefersSourceTextOverContent(){
		Status status=new Status();
		status.text="Original plain text\nSecond line";
		status.content="<p>Different HTML content</p>";

		assertEquals("Original plain text\nSecond line", ComposeFragment.extractRedraftText(status));
	}

	@Test
	public void extractRedraftTextFallsBackToStrippedContentWhenTextMissing(){
		Status status=new Status();
		status.text=null;
		status.content="<p>Hello &amp; welcome<br>Line two</p><p>Visit <a href=\"https://example.com\"><span class=\"invisible\">https://</span><span>example.com</span></a></p>";

		assertEquals("Hello & welcome\nLine two\n\nVisit https://example.com", ComposeFragment.extractRedraftText(status));
	}

	@Test
	public void extractRedraftTextFallsBackWhenTextEmptyAndHandlesNullContent(){
		Status withEmptyText=new Status();
		withEmptyText.text="";
		withEmptyText.content="<p>Recovered body</p>";
		assertEquals("Recovered body", ComposeFragment.extractRedraftText(withEmptyText));

		Status empty=new Status();
		assertEquals("", ComposeFragment.extractRedraftText(empty));
		assertEquals("", ComposeFragment.extractRedraftText(null));
	}

	@Test
	public void redraftVisibilityWinsOverMorePrivateAccountDefault(){
		// Redraft sets restoredDraftVisibility=true so a PUBLIC post being redrafted
		// keeps PUBLIC even if the account's default posting visibility is PRIVATE or UNLISTED.
		assertEquals(
				StatusPrivacy.PUBLIC,
				ComposeFragment.resolveVisibilityWithAccountDefault(
						StatusPrivacy.PUBLIC,
						StatusPrivacy.PRIVATE,
						false,
						true,
						false));
		assertEquals(
				StatusPrivacy.UNLISTED,
				ComposeFragment.resolveVisibilityWithAccountDefault(
						StatusPrivacy.UNLISTED,
						StatusPrivacy.DIRECT,
						false,
						true,
						false));
	}

	@Test
	public void accountDefaultStillAppliesWhenVisibilityNotRestored(){
		assertEquals(
				StatusPrivacy.PRIVATE,
				ComposeFragment.resolveVisibilityWithAccountDefault(
						StatusPrivacy.PUBLIC,
						StatusPrivacy.PRIVATE,
						false,
						false,
						false));
	}

	@Test
	public void redraftReplyAnchorRestoresInReplyToId(){
		Status reply=new Status();
		reply.inReplyToId="109876543210";

		String restoredReplyAnchor=ComposeFragment.resolveRedraftReplyAnchorId(reply);
		assertEquals("109876543210", restoredReplyAnchor);
		assertEquals("109876543210", PublishKeys.anchorId(null, null, restoredReplyAnchor));
		// Once a thread segment has already published, the thread anchor still takes precedence.
		assertEquals("999999", PublishKeys.anchorId("999999", null, restoredReplyAnchor));
	}

	@Test
	public void redraftReplyAnchorIsNullForTopLevelPost(){
		Status topLevel=new Status();
		topLevel.inReplyToId="";
		assertNull(ComposeFragment.resolveRedraftReplyAnchorId(topLevel));

		Status nullReply=new Status();
		assertNull(ComposeFragment.resolveRedraftReplyAnchorId(nullReply));
	}
}
