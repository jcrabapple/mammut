package org.joinmastodon.android.fragments;

import org.joinmastodon.android.fragments.EditListFragment.EditListState;
import org.joinmastodon.android.model.FollowList;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class EditListStateTest{

	@Test
	public void blankOrWhitespaceTitleIsRejected(){
		assertFalse(EditListState.isTitleValid(EditListState.normalizeTitle(null)));
		assertFalse(EditListState.isTitleValid(EditListState.normalizeTitle("")));
		assertFalse(EditListState.isTitleValid(EditListState.normalizeTitle("   \t\n  ")));
		assertFalse(EditListState.shouldAllowSave(false, "   "));
	}

	@Test
	public void validTitleIsTrimmedAndAccepted(){
		assertEquals("Friends", EditListState.normalizeTitle("  Friends  "));
		assertTrue(EditListState.isTitleValid(EditListState.normalizeTitle("  Friends  ")));
		assertTrue(EditListState.shouldAllowSave(false, "  Friends  "));
	}

	@Test
	public void deletedListNeverAllowsSave(){
		assertFalse(EditListState.shouldAllowSave(true, "Friends"));
		assertFalse(EditListState.shouldAllowSave(true, "Renamed"));
	}

	@Test
	public void unchangedFieldsAreNotDirty(){
		assertFalse(EditListState.hasChanges(
				"Friends", FollowList.RepliesPolicy.LIST, false,
				"Friends", FollowList.RepliesPolicy.LIST, false
		));
	}

	@Test
	public void modifiedTitleRepliesPolicyOrExclusiveMarksDirty(){
		assertTrue(EditListState.hasChanges(
				"Friends", FollowList.RepliesPolicy.LIST, false,
				"Close Friends", FollowList.RepliesPolicy.LIST, false
		));
		assertTrue(EditListState.hasChanges(
				"Friends", FollowList.RepliesPolicy.LIST, false,
				"Friends", FollowList.RepliesPolicy.FOLLOWED, false
		));
		assertTrue(EditListState.hasChanges(
				"Friends", FollowList.RepliesPolicy.LIST, false,
				"Friends", FollowList.RepliesPolicy.LIST, true
		));
	}
}
