package org.joinmastodon.android.utils;

import org.joinmastodon.android.model.Account;
import org.joinmastodon.android.model.Hashtag;
import org.joinmastodon.android.model.Relationship;
import org.joinmastodon.android.model.Status;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class TimelineReasonResolverTest{

	private static Status makeStatus(String authorID, String... tagNames){
		Status s=new Status();
		s.id="status-1";
		Account a=new Account();
		a.id=authorID;
		s.account=a;
		s.tags=new java.util.ArrayList<>();
		for(String name:tagNames){
			Hashtag h=new Hashtag();
			h.name=name;
			s.tags.add(h);
		}
		return s;
	}

	private static Relationship makeRelationship(String accountID, boolean following){
		Relationship r=new Relationship();
		r.id=accountID;
		r.following=following;
		return r;
	}

	@Test
	public void matchesFollowedHashtagForUnfollowedAuthorAndPreservesPostCasing(){
		Status status=makeStatus("author-2", "Mastodon", "Photography", "Travel");
		List<String> matched=TimelineReasonResolver.findFollowedHashtagsForHomePost(
				status,
				"self-1",
				makeRelationship("author-2", false),
				Set.of("photography"));

		assertEquals(List.of("Photography"), matched);
		assertEquals("#Photography", TimelineReasonResolver.formatFollowedHashtagsSummary(matched));
	}

	@Test
	public void doesNotShowIndicatorWhenAuthorIsFollowed(){
		Status status=makeStatus("author-2", "Photography");
		List<String> matched=TimelineReasonResolver.findFollowedHashtagsForHomePost(
				status,
				"self-1",
				makeRelationship("author-2", true),
				Set.of("photography"));

		assertTrue(matched.isEmpty());
	}

	@Test
	public void doesNotShowIndicatorBeforeRelationshipIsLoaded(){
		Status status=makeStatus("author-2", "Photography");
		List<String> matched=TimelineReasonResolver.findFollowedHashtagsForHomePost(
				status,
				"self-1",
				null,
				Set.of("photography"));

		assertTrue(matched.isEmpty());
	}

	@Test
	public void doesNotShowIndicatorForOwnPosts(){
		Status status=makeStatus("self-1", "Photography");
		List<String> matched=TimelineReasonResolver.findFollowedHashtagsForHomePost(
				status,
				"self-1",
				makeRelationship("self-1", false),
				Set.of("photography"));

		assertTrue(matched.isEmpty());
	}

	@Test
	public void doesNotShowIndicatorForBoosts(){
		Status boosted=makeStatus("author-2", "Photography");
		Status wrapper=makeStatus("booster-3");
		wrapper.reblog=boosted;

		List<String> matched=TimelineReasonResolver.findFollowedHashtagsForHomePost(
				wrapper,
				"self-1",
				makeRelationship("booster-3", false),
				Set.of("photography"));

		assertTrue(matched.isEmpty());
	}

	@Test
	public void deduplicatesCaseInsensitiveMatchesAndFormatsMultipleTagsCompactly(){
		Status status=makeStatus("author-2", "Photography", "photography", "Linux", "Android", "FediTips");
		List<String> matched=TimelineReasonResolver.findFollowedHashtagsForHomePost(
				status,
				"self-1",
				makeRelationship("author-2", false),
				Set.of("photography", "linux", "android", "feditips"));

		assertEquals(Arrays.asList("Photography", "Linux", "Android", "FediTips"), matched);
		assertEquals("#Photography, #Linux +2", TimelineReasonResolver.formatFollowedHashtagsSummary(matched));
		assertEquals("#Photography, #Linux", TimelineReasonResolver.formatFollowedHashtagsSummary(List.of("Photography", "Linux")));
		assertEquals("", TimelineReasonResolver.formatFollowedHashtagsSummary(Collections.emptyList()));
	}

	@Test
	public void normalizesRawTagNamesSafely(){
		assertEquals("photography", TimelineReasonResolver.normalizeTagName("  #Photography "));
		assertEquals("fediverse", TimelineReasonResolver.normalizeTagName("##FediVerse"));
		assertNull(TimelineReasonResolver.normalizeTagName("   "));
		assertNull(TimelineReasonResolver.normalizeTagName("###"));
		assertNull(TimelineReasonResolver.normalizeTagName(null));
	}
}
