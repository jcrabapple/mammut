package org.joinmastodon.android.fragments;

import org.joinmastodon.android.R;
import org.joinmastodon.android.model.Account;
import org.joinmastodon.android.model.Hashtag;
import org.joinmastodon.android.model.Relationship;
import org.joinmastodon.android.model.SearchResult;
import org.joinmastodon.android.model.Status;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ProfileEndorsementsTest{

	@Test
	public void featureMenuHiddenWhenRelationshipIsNullOrNotFollowing(){
		assertFalse(ProfileFragment.shouldShowFeatureMenuItem(null));

		Relationship notFollowing=new Relationship();
		notFollowing.following=false;
		notFollowing.endorsed=false;
		assertFalse(ProfileFragment.shouldShowFeatureMenuItem(notFollowing));
	}

	@Test
	public void featureMenuVisibleAndTitledFromEndorsedStateWhenFollowing(){
		Relationship followingNotEndorsed=new Relationship();
		followingNotEndorsed.following=true;
		followingNotEndorsed.endorsed=false;
		assertTrue(ProfileFragment.shouldShowFeatureMenuItem(followingNotEndorsed));
		assertEquals(R.string.feature_user, ProfileFragment.getFeatureMenuTitleRes(followingNotEndorsed));

		Relationship followingEndorsed=new Relationship();
		followingEndorsed.following=true;
		followingEndorsed.endorsed=true;
		assertTrue(ProfileFragment.shouldShowFeatureMenuItem(followingEndorsed));
		assertEquals(R.string.unfeature_user, ProfileFragment.getFeatureMenuTitleRes(followingEndorsed));
	}

	@Test
	public void featuredResultsIncludeEndorsedAccountsWithSectionHeadersAndLimits(){
		List<Status> statuses=new ArrayList<>();
		for(int i=0;i<3;i++){
			Status s=new Status();
			s.id="s"+i;
			statuses.add(s);
		}
		List<Hashtag> tags=new ArrayList<>();
		for(int i=0;i<6;i++){
			Hashtag t=new Hashtag();
			t.name="tag"+i;
			tags.add(t);
		}
		List<Account> endorsed=new ArrayList<>();
		for(int i=0;i<6;i++){
			Account a=new Account();
			a.id="a"+i;
			endorsed.add(a);
		}

		List<SearchResult> results=ProfileFeaturedFragment.buildFeaturedResults(statuses, tags, endorsed);
		// 2 pinned statuses + 5 featured hashtags + 5 endorsed accounts = 12
		assertEquals(12, results.size());

		assertEquals(SearchResult.Type.STATUS, results.get(0).type);
		assertTrue(results.get(0).firstInSection);
		assertEquals(SearchResult.Type.STATUS, results.get(1).type);
		assertFalse(results.get(1).firstInSection);

		assertEquals(SearchResult.Type.HASHTAG, results.get(2).type);
		assertTrue(results.get(2).firstInSection);
		assertEquals(SearchResult.Type.HASHTAG, results.get(6).type);
		assertFalse(results.get(6).firstInSection);

		assertEquals(SearchResult.Type.ACCOUNT, results.get(7).type);
		assertTrue(results.get(7).firstInSection);
		assertEquals("a0", results.get(7).account.id);
		assertEquals(SearchResult.Type.ACCOUNT, results.get(11).type);
		assertFalse(results.get(11).firstInSection);
		assertEquals("a4", results.get(11).account.id);
	}

	@Test
	public void endorsementErrorFallsBackToEmptyListWithoutBlockingOtherSections(){
		List<Account> fallback=ProfileFeaturedFragment.fallbackEndorsedAccountsOnError();
		assertTrue(fallback.isEmpty());

		Status status=new Status();
		status.id="p1";
		Hashtag tag=new Hashtag();
		tag.name="android";

		List<SearchResult> results=ProfileFeaturedFragment.buildFeaturedResults(
				Collections.singletonList(status),
				Collections.singletonList(tag),
				fallback
		);
		assertEquals(2, results.size());
		assertEquals(SearchResult.Type.STATUS, results.get(0).type);
		assertTrue(results.get(0).firstInSection);
		assertEquals(SearchResult.Type.HASHTAG, results.get(1).type);
		assertTrue(results.get(1).firstInSection);
	}
}
