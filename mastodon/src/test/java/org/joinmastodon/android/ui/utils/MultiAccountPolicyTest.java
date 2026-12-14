package org.joinmastodon.android.ui.utils;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class MultiAccountPolicyTest {

	@Test
	public void sameInstanceDifferentAccountIdsMatch() {
		assertTrue(UiUtils.MultiAccountPolicy.isSameInstanceAccount("dmv.community_109234", "dmv.community_998877"));
	}

	@Test
	public void sameInstanceIsCaseInsensitive() {
		assertTrue(UiUtils.MultiAccountPolicy.isSameInstanceAccount("DMV.Community_1", "dmv.community_2"));
	}

	@Test
	public void domainPrefixDoesNotFalseMatchDifferentInstance() {
		assertFalse(UiUtils.MultiAccountPolicy.isSameInstanceAccount("social.example_1", "social.example.org_2"));
		assertFalse(UiUtils.MultiAccountPolicy.isSameInstanceAccount("social.example.org_1", "social.example_2"));
	}

	@Test
	public void differentInstancesDoNotMatch() {
		assertFalse(UiUtils.MultiAccountPolicy.isSameInstanceAccount("mastodon.social_1", "hachyderm.io_1"));
	}

	@Test
	public void malformedOrNullAccountIdsDoNotThrow() {
		assertFalse(UiUtils.MultiAccountPolicy.isSameInstanceAccount(null, "mastodon.social_1"));
		assertFalse(UiUtils.MultiAccountPolicy.isSameInstanceAccount("mastodon.social_1", null));
		assertFalse(UiUtils.MultiAccountPolicy.isSameInstanceAccount("nounderscore", "nounderscore"));
		assertFalse(UiUtils.MultiAccountPolicy.isSameInstanceAccount("_123", "_456"));
	}
}
