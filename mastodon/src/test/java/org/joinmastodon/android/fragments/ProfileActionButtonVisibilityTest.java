package org.joinmastodon.android.fragments;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ProfileActionButtonVisibilityTest{

	@Test
	public void ownProfileAlwaysShowsActionButton(){
		assertTrue(ProfileFragment.shouldShowActionButton(true, false));
		assertTrue(ProfileFragment.shouldShowActionButton(true, true));
	}

	@Test
	public void otherProfileShowsActionButtonWheneverRelationshipIsLoaded(){
		assertFalse(ProfileFragment.shouldShowActionButton(false, false));
		assertTrue(ProfileFragment.shouldShowActionButton(false, true));
	}

	@Test
	public void ownProfileAlwaysShowsActionButtonAcrossRelationshipLoadStates(){
		assertTrue(ProfileFragment.shouldShowActionButton(true, ProfileFragment.RelationshipLoadState.LOADING));
		assertTrue(ProfileFragment.shouldShowActionButton(true, ProfileFragment.RelationshipLoadState.LOADED));
		assertTrue(ProfileFragment.shouldShowActionButton(true, ProfileFragment.RelationshipLoadState.FAILED));
	}

	@Test
	public void otherProfileActionButtonVisibilityMatchesRelationshipLoadState(){
		assertFalse(ProfileFragment.shouldShowActionButton(false, ProfileFragment.RelationshipLoadState.LOADING));
		assertTrue(ProfileFragment.shouldShowActionButton(false, ProfileFragment.RelationshipLoadState.LOADED));
		assertTrue(ProfileFragment.shouldShowActionButton(false, ProfileFragment.RelationshipLoadState.FAILED));
	}
}
