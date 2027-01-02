package org.joinmastodon.android.api.requests.accounts;

import org.joinmastodon.android.api.MastodonAPIRequest;
import org.joinmastodon.android.api.requests.HeaderPaginationRequest;
import org.junit.Test;

import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class AccountEndorsementsRequestTest{

	@Test
	public void getAccountEndorsementsHasExpectedHierarchyAndConstructor() throws Exception{
		assertTrue(HeaderPaginationRequest.class.isAssignableFrom(GetAccountEndorsements.class));
		assertNotNull(GetAccountEndorsements.class.getConstructor(String.class, String.class, int.class));
	}

	@Test
	public void getAccountEndorsementsBuildsExpectedPathAndQueryParameters(){
		assertEquals("/accounts/42/endorsements", GetAccountEndorsements.buildPath("42"));

		Map<String, String> withBoth=GetAccountEndorsements.buildQueryParameters("99", 5);
		assertEquals("99", withBoth.get("max_id"));
		assertEquals("5", withBoth.get("limit"));
		assertEquals(2, withBoth.size());

		Map<String, String> withLimitOnly=GetAccountEndorsements.buildQueryParameters(null, 20);
		assertFalse(withLimitOnly.containsKey("max_id"));
		assertEquals("20", withLimitOnly.get("limit"));
		assertEquals(1, withLimitOnly.size());

		Map<String, String> withMaxIdOnly=GetAccountEndorsements.buildQueryParameters("100", 0);
		assertEquals("100", withMaxIdOnly.get("max_id"));
		assertFalse(withMaxIdOnly.containsKey("limit"));
		assertEquals(1, withMaxIdOnly.size());

		Map<String, String> withNeither=GetAccountEndorsements.buildQueryParameters(null, -1);
		assertTrue(withNeither.isEmpty());
	}

	@Test
	public void setAccountEndorsedHasExpectedHierarchyAndConstructor() throws Exception{
		assertTrue(MastodonAPIRequest.class.isAssignableFrom(SetAccountEndorsed.class));
		assertNotNull(SetAccountEndorsed.class.getConstructor(String.class, boolean.class));
	}

	@Test
	public void setAccountEndorsedBuildsPinAndUnpinPaths(){
		assertEquals("/accounts/42/pin", SetAccountEndorsed.buildPath("42", true));
		assertEquals("/accounts/42/unpin", SetAccountEndorsed.buildPath("42", false));
	}
}
