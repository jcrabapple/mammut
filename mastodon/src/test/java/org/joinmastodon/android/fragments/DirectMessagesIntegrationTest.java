package org.joinmastodon.android.fragments;

import org.joinmastodon.android.model.Conversation;
import org.joinmastodon.android.model.StatusPrivacy;
import org.joinmastodon.android.ui.NavDestination;
import org.joinmastodon.android.ui.utils.UnreadConversationsStore;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class DirectMessagesIntegrationTest{
	@Test
	public void navDestinationIncludesDirectMessagesWithResources(){
		NavDestination dm=NavDestination.valueOf("DIRECT_MESSAGES");
		assertEquals(NavDestination.DIRECT_MESSAGES, dm);
		assertTrue(dm.getTitleRes()!=0);
		assertTrue(dm.getSubtitleRes()!=0);
		assertTrue(dm.getIconRes()!=0);
		assertTrue(dm.getContentDescriptionRes()!=0);
	}

	@Test
	public void composeExplicitDirectVisibilityIsNotOverriddenByAccountDefaults(){
		// Explicit DIRECT launch from Direct Messages must survive any account default,
		// including Akkoma LOCAL (which has a higher enum privacy value than DIRECT).
		assertEquals(StatusPrivacy.DIRECT, ComposeFragment.resolveVisibilityWithAccountDefault(
				StatusPrivacy.DIRECT, StatusPrivacy.PUBLIC, true, false, false));
		assertEquals(StatusPrivacy.DIRECT, ComposeFragment.resolveVisibilityWithAccountDefault(
				StatusPrivacy.DIRECT, StatusPrivacy.LOCAL, true, false, false));

		// Without explicit arg / draft / user change, more private account default still applies.
		assertEquals(StatusPrivacy.PRIVATE, ComposeFragment.resolveVisibilityWithAccountDefault(
				StatusPrivacy.PUBLIC, StatusPrivacy.PRIVATE, false, false, false));
		assertEquals(StatusPrivacy.PRIVATE, ComposeFragment.resolveVisibilityWithAccountDefault(
				StatusPrivacy.PRIVATE, StatusPrivacy.UNLISTED, false, false, false));
	}

	@Test
	public void unreadConversationsCountSummaryComputesCountAndMoreFlag(){
		Conversation unread1=new Conversation();
		unread1.id="1";
		unread1.unread=true;
		Conversation unread2=new Conversation();
		unread2.id="2";
		unread2.unread=true;
		Conversation read1=new Conversation();
		read1.id="3";
		read1.unread=false;

		UnreadConversationsStore.CountSummary mixed=UnreadConversationsStore.CountSummary.fromList(
				Arrays.asList(unread1, read1), true);
		assertEquals(1, mixed.count);
		assertFalse(mixed.more);

		UnreadConversationsStore.CountSummary allUnreadWithMore=UnreadConversationsStore.CountSummary.fromList(
				Arrays.asList(unread1, unread2), true);
		assertEquals(2, allUnreadWithMore.count);
		assertTrue(allUnreadWithMore.more);

		UnreadConversationsStore.CountSummary empty=UnreadConversationsStore.CountSummary.fromList(
				Collections.emptyList(), true);
		assertEquals(0, empty.count);
		assertFalse(empty.more);
	}
}
