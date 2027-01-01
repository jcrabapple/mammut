package org.joinmastodon.android.fragments.onboarding;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.joinmastodon.android.model.Instance;
import org.joinmastodon.android.model.InstanceV1;
import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/**
 * Unit tests for shared onboarding domain validation, normalization,
 * submission routing, and loading dialog preflight guards.
 */
public class InstanceCatalogDomainValidationTest{

	@Test
	public void rejectsEmptyWhitespaceAndDotlessDomains(){
		assertNull(InstanceCatalogFragment.validateAndNormalizeDomain(null, null));
		assertNull(InstanceCatalogFragment.validateAndNormalizeDomain("", null));
		assertNull(InstanceCatalogFragment.validateAndNormalizeDomain("   ", null));
		assertNull(InstanceCatalogFragment.validateAndNormalizeDomain("mastodon", null));
		assertNull(InstanceCatalogFragment.validateAndNormalizeDomain("myserver", null));
		assertNull(InstanceCatalogFragment.validateAndNormalizeDomain("  localhost  ", null));
		assertNull(InstanceCatalogFragment.validateAndNormalizeDomain("https://mastodon", null));
		assertNull(InstanceCatalogFragment.validateAndNormalizeDomain("https://mastodon/a.b", null));
	}

	@Test
	public void rejectsMalformedDotsAndInvalidUriSyntax(){
		assertNull(InstanceCatalogFragment.validateAndNormalizeDomain(".", null));
		assertNull(InstanceCatalogFragment.validateAndNormalizeDomain("..", null));
		assertNull(InstanceCatalogFragment.validateAndNormalizeDomain(".social", null));
		assertNull(InstanceCatalogFragment.validateAndNormalizeDomain("mastodon.", null));
		assertNull(InstanceCatalogFragment.validateAndNormalizeDomain("foo..bar", null));
		assertNull(InstanceCatalogFragment.validateAndNormalizeDomain("foo bar.com", null));
		assertNull(InstanceCatalogFragment.validateAndNormalizeDomain("https://", null));
		assertNull(InstanceCatalogFragment.validateAndNormalizeDomain("://", null));
		assertNull(InstanceCatalogFragment.validateAndNormalizeDomain("https://[invalid", null));
		assertNull(InstanceCatalogFragment.validateAndNormalizeDomain("mastodon.social/about", null));
		assertNull(InstanceCatalogFragment.validateAndNormalizeDomain("mastodon.social?foo=bar", null));
		assertNull(InstanceCatalogFragment.validateAndNormalizeDomain("mastodon.social#frag", null));
		assertNull(InstanceCatalogFragment.validateAndNormalizeDomain("user@mastodon.social", null));
		assertNull(InstanceCatalogFragment.validateAndNormalizeDomain("https://user@mastodon.social", null));
		assertNull(InstanceCatalogFragment.validateAndNormalizeDomain("mailto:user@mastodon.social", null));
	}

	@Test
	public void acceptsAndNormalizesValidDomainsUrlsAndIdns(){
		assertEquals("mastodon.social", InstanceCatalogFragment.validateAndNormalizeDomain("mastodon.social", null));
		assertEquals("mastodon.social", InstanceCatalogFragment.validateAndNormalizeDomain("  Mastodon.Social  ", null));
		assertEquals("mastodon.social", InstanceCatalogFragment.validateAndNormalizeDomain("https://Mastodon.Social", null));
		assertEquals("mastodon.social", InstanceCatalogFragment.validateAndNormalizeDomain("https://mastodon.social/", null));
		assertEquals("mastodon.social", InstanceCatalogFragment.validateAndNormalizeDomain("https://mastodon.social/invite/AbC123", null));
		assertEquals("mastodon.social:8443", InstanceCatalogFragment.validateAndNormalizeDomain("https://Mastodon.Social:8443/about", null));
		assertEquals("xn--bcher-kva.example", InstanceCatalogFragment.validateAndNormalizeDomain("bücher.example", null));
		assertEquals("xn--bcher-kva.example", InstanceCatalogFragment.validateAndNormalizeDomain("https://Bücher.Example/invite/x", null));
	}

	@Test
	public void appliesHostMetaRedirectMapping(){
		Map<String, String> redirects=Map.of("example.com", "mastodon.example.com");
		assertEquals("mastodon.example.com", InstanceCatalogFragment.validateAndNormalizeDomain("example.com", redirects));
		assertEquals("mastodon.example.com", InstanceCatalogFragment.validateAndNormalizeDomain("https://Example.Com", redirects));
	}

	@Test
	public void submissionActionRejectsInvalidDomainBeforeOpeningProgressDialog(){
		Map<String, Instance> cache=new HashMap<>();
		cache.put("mastodon.social", new InstanceV1());

		String invalid=InstanceCatalogFragment.validateAndNormalizeDomain("myserver", null);
		assertEquals(
				InstanceCatalogFragment.SubmissionAction.SHOW_INVALID_DOMAIN_ERROR,
				InstanceCatalogFragment.resolveSubmissionAction(invalid, cache, null)
		);
	}

	@Test
	public void submissionActionUsesNormalizedCacheHitForCasedOrSchemedDomain(){
		Map<String, Instance> cache=new HashMap<>();
		cache.put("mastodon.social", new InstanceV1());

		String normalized=InstanceCatalogFragment.validateAndNormalizeDomain("https://Mastodon.Social", null);
		assertEquals("mastodon.social", normalized);
		assertEquals(
				InstanceCatalogFragment.SubmissionAction.PROCEED_CACHED,
				InstanceCatalogFragment.resolveSubmissionAction(normalized, cache, null)
		);
	}

	@Test
	public void submissionActionWaitsWhenAlreadyLoadingOrStartsLoadWhenUncached(){
		Map<String, Instance> cache=Collections.emptyMap();
		String normalized=InstanceCatalogFragment.validateAndNormalizeDomain("https://Mastodon.Social", null);

		assertEquals(
				InstanceCatalogFragment.SubmissionAction.SHOW_PROGRESS_AND_WAIT,
				InstanceCatalogFragment.resolveSubmissionAction(normalized, cache, "mastodon.social")
		);
		assertEquals(
				InstanceCatalogFragment.SubmissionAction.SHOW_PROGRESS_AND_LOAD,
				InstanceCatalogFragment.resolveSubmissionAction(normalized, cache, "other.social")
		);
		assertEquals(
				InstanceCatalogFragment.SubmissionAction.SHOW_PROGRESS_AND_LOAD,
				InstanceCatalogFragment.resolveSubmissionAction(normalized, cache, null)
		);
	}

	@Test
	public void loadPreflightActionGuardsInvalidAndCachedExitsForWaitingSubmissions(){
		Map<String, Instance> cache=new HashMap<>();
		cache.put("mastodon.social", new InstanceV1());

		// Background debounced typing on invalid domain stays silent
		assertEquals(
				InstanceCatalogFragment.LoadPreflightAction.INVALID_SILENT,
				InstanceCatalogFragment.resolveLoadPreflightAction(null, cache, null, false)
		);
		// Explicit submission / waiting progress dialog on invalid domain reports error & dismisses
		assertEquals(
				InstanceCatalogFragment.LoadPreflightAction.INVALID_REPORT_ERROR,
				InstanceCatalogFragment.resolveLoadPreflightAction(null, cache, null, true)
		);

		// Background debounced typing on cached domain updates list silently
		assertEquals(
				InstanceCatalogFragment.LoadPreflightAction.CACHE_HIT_SILENT,
				InstanceCatalogFragment.resolveLoadPreflightAction("mastodon.social", cache, null, false)
		);
		// Waiting submission on cached domain dismisses dialog & proceeds
		assertEquals(
				InstanceCatalogFragment.LoadPreflightAction.CACHE_HIT_PROCEED,
				InstanceCatalogFragment.resolveLoadPreflightAction("mastodon.social", cache, null, true)
		);

		// Already loading same domain vs starting new load
		assertEquals(
				InstanceCatalogFragment.LoadPreflightAction.ALREADY_LOADING,
				InstanceCatalogFragment.resolveLoadPreflightAction("other.social", cache, "other.social", true)
		);
		assertEquals(
				InstanceCatalogFragment.LoadPreflightAction.START_LOAD,
				InstanceCatalogFragment.resolveLoadPreflightAction("other.social", cache, "stale.social", true)
		);
	}

	@Test
	public void stringsXmlDefinesPlainLanguageInvalidServerDomainMessage() throws IOException{
		String xml=readResource("src/main/res/values/strings.xml");
		assertTrue(xml.contains("name=\"invalid_server_domain\""));
		assertTrue(xml.contains("mastodon.social"));
	}

	private static String readResource(String relative) throws IOException{
		Path direct=Paths.get(relative);
		Path resolved=Files.exists(direct) ? direct : Paths.get("mastodon", relative);
		return new String(Files.readAllBytes(resolved), StandardCharsets.UTF_8);
	}
}
