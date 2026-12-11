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
}
