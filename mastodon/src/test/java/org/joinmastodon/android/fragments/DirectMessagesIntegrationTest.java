package org.joinmastodon.android.fragments;

import org.joinmastodon.android.events.StatusCreatedEvent;
import org.joinmastodon.android.model.Conversation;
import org.joinmastodon.android.model.Status;
import org.joinmastodon.android.model.StatusPrivacy;
import org.joinmastodon.android.ui.NavDestination;
import org.joinmastodon.android.ui.displayitems.DeletedConversationStatusDisplayItem;
import org.joinmastodon.android.ui.displayitems.StatusDisplayItem;
import org.joinmastodon.android.ui.utils.UnreadConversationsStore;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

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

	@Test
	public void onShownRefreshesWhenLoadedAndWithinFirstPage(){
		ConversationsListFragment.RefreshCoordinator rc=new ConversationsListFragment.RefreshCoordinator();
		// Before first load completes, onShown must not trigger a duplicate refresh.
		assertFalse(rc.onShown(false, true, true));
		assertFalse(rc.isRefreshAfterLoadingQueued());

		// Returning while loaded and within the first page triggers a silent refresh.
		assertTrue(rc.onShown(true, false, true));
		assertTrue(rc.isShown());
	}

	@Test
	public void onShownSkipsRefreshWhenScrolledPastFirstPageUnlessDirty(){
		ConversationsListFragment.RefreshCoordinator rc=new ConversationsListFragment.RefreshCoordinator();
		assertFalse(rc.onShown(true, false, false));

		// A newly sent DM while hidden marks the inbox dirty and overrides the scroll guard on return.
		rc.onHidden();
		assertFalse(rc.onDirectMessageCreated(true, false));
		assertTrue(rc.isDirectMessageDirty());

		assertTrue(rc.onShown(true, false, false));
		int gen=rc.getDirtyGeneration();
		rc.onFirstPageNetworkSucceeded(gen);
		assertFalse(rc.isDirectMessageDirty());
	}

	@Test
	public void onShownQueuesDeferredRefreshWhileLoadingAndRunsOnSuccess(){
		ConversationsListFragment.RefreshCoordinator rc=new ConversationsListFragment.RefreshCoordinator();
		assertFalse(rc.onShown(true, true, true));
		assertTrue(rc.isRefreshAfterLoadingQueued());

		// Active request finishes successfully while still shown -> run deferred refresh.
		assertTrue(rc.onNetworkLoadFinished(true));
		assertFalse(rc.isRefreshAfterLoadingQueued());

		// Active request fails -> clear queue without looping.
		assertFalse(rc.onShown(true, true, true));
		assertFalse(rc.onNetworkLoadFinished(false));
		assertFalse(rc.isRefreshAfterLoadingQueued());
	}

	@Test
	public void directMessageCreatedWhileVisibleRefreshesImmediatelyOrQueuesWhenBusy(){
		ConversationsListFragment.RefreshCoordinator rc=new ConversationsListFragment.RefreshCoordinator();
		rc.onShown(true, false, true);

		// Idle and visible -> refresh immediately.
		assertTrue(rc.onDirectMessageCreated(true, false));
		assertTrue(rc.isDirectMessageDirty());
		int firstGen=rc.getDirtyGeneration();

		// Another DM arrives while that refresh is still in flight -> queue deferred refresh.
		assertFalse(rc.onDirectMessageCreated(true, true));
		assertTrue(rc.isRefreshAfterLoadingQueued());

		// First refresh completes: dirty flag must remain set because a newer DM arrived mid-flight.
		rc.onFirstPageNetworkSucceeded(firstGen);
		assertTrue(rc.isDirectMessageDirty());
		assertTrue(rc.onNetworkLoadFinished(true));

		// Deferred refresh completes -> dirty flag clears.
		rc.onFirstPageNetworkSucceeded(rc.getDirtyGeneration());
		assertFalse(rc.isDirectMessageDirty());
	}

	@Test
	public void initialLoadSatisfyingDirtyGenerationDoesNotTriggerDuplicateRefresh(){
		ConversationsListFragment.RefreshCoordinator rc=new ConversationsListFragment.RefreshCoordinator();
		// DM sent before ConversationsListFragment has loaded for the first time.
		assertFalse(rc.onDirectMessageCreated(false, false));
		assertTrue(rc.isDirectMessageDirty());
		int initialGen=rc.getDirtyGeneration();
		assertEquals(1, initialGen);

		// First-page load is already in flight when the user opens DMs.
		assertFalse(rc.onShown(false, true, true));

		// That initial first-page load completes with generation 1 -> clears both dirty and queued refresh.
		rc.onFirstPageNetworkSucceeded(initialGen);
		assertFalse(rc.isDirectMessageDirty());
		assertFalse(rc.onNetworkLoadFinished(true));
		assertFalse(rc.isRefreshAfterLoadingQueued());
	}

	@Test
	public void statusCreatedEventFilterMatchesOnlyDirectForActiveAccount(){
		Status direct=new Status();
		direct.visibility=StatusPrivacy.DIRECT;
		Status pub=new Status();
		pub.visibility=StatusPrivacy.PUBLIC;
		Status unlisted=new Status();
		unlisted.visibility=StatusPrivacy.UNLISTED;
		Status priv=new Status();
		priv.visibility=StatusPrivacy.PRIVATE;
		Status local=new Status();
		local.visibility=StatusPrivacy.LOCAL;

		assertTrue(ConversationsListFragment.RefreshCoordinator.isDirectMessageForAccount(
				new StatusCreatedEvent(direct, "acc1"), "acc1"));
		assertFalse(ConversationsListFragment.RefreshCoordinator.isDirectMessageForAccount(
				new StatusCreatedEvent(direct, "acc2"), "acc1"));
		assertFalse(ConversationsListFragment.RefreshCoordinator.isDirectMessageForAccount(
				new StatusCreatedEvent(pub, "acc1"), "acc1"));
		assertFalse(ConversationsListFragment.RefreshCoordinator.isDirectMessageForAccount(
				new StatusCreatedEvent(unlisted, "acc1"), "acc1"));
		assertFalse(ConversationsListFragment.RefreshCoordinator.isDirectMessageForAccount(
				new StatusCreatedEvent(priv, "acc1"), "acc1"));
		assertFalse(ConversationsListFragment.RefreshCoordinator.isDirectMessageForAccount(
				new StatusCreatedEvent(local, "acc1"), "acc1"));
		assertFalse(ConversationsListFragment.RefreshCoordinator.isDirectMessageForAccount(null, "acc1"));
	}

	@Test
	public void withinFirstPageRespectsPageBoundary(){
		List<Conversation> convs=new ArrayList<>();
		for(int i=0;i<25;i++){
			Conversation c=new Conversation();
			c.id="c"+i;
			convs.add(c);
		}
		assertTrue(ConversationsListFragment.RefreshCoordinator.isWithinFirstPage(convs, "c0", 20));
		assertTrue(ConversationsListFragment.RefreshCoordinator.isWithinFirstPage(convs, "c19", 20));
		assertFalse(ConversationsListFragment.RefreshCoordinator.isWithinFirstPage(convs, "c20", 20));
		assertFalse(ConversationsListFragment.RefreshCoordinator.isWithinFirstPage(convs, "c24", 20));
		assertTrue(ConversationsListFragment.RefreshCoordinator.isWithinFirstPage(convs.subList(0, 20), "c19", 20));
		assertTrue(ConversationsListFragment.RefreshCoordinator.isWithinFirstPage(convs, "unknown", 20));
	}

	@Test
	public void deletedConversationDisplayItemExposesTypeAndDeleteAction(){
		AtomicBoolean deleted=new AtomicBoolean(false);
		DeletedConversationStatusDisplayItem item=new DeletedConversationStatusDisplayItem(
				"conv-42", null, null, ()->deleted.set(true));
		assertEquals(StatusDisplayItem.Type.DELETED_CONVERSATION, item.getType());
		assertEquals("conv-42", item.parentID);
		item.deleteAction.run();
		assertTrue(deleted.get());
	}

	@Test
	public void cacheLoadSkipsNetworkRefreshOnlyWhenCachedRowsExistAndStoreIsFresh(){
		// Cached rows + fresh store + not pull-to-refresh -> skip duplicate GetConversations call.
		assertFalse(ConversationsListFragment.shouldRefreshNetworkAfterCacheLoad(true, false, true));

		// Pull-to-refresh always fetches from network even when cache is fresh.
		assertTrue(ConversationsListFragment.shouldRefreshNetworkAfterCacheLoad(true, true, true));

		// Empty cache always fetches from network even when store is fresh.
		assertTrue(ConversationsListFragment.shouldRefreshNetworkAfterCacheLoad(false, false, true));

		// Stale store fetches from network after rendering cached rows.
		assertTrue(ConversationsListFragment.shouldRefreshNetworkAfterCacheLoad(true, false, false));
	}
}
