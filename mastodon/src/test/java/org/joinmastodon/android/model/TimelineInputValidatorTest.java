package org.joinmastodon.android.model;

import org.joinmastodon.android.model.TimelineInputValidator.DomainError;
import org.joinmastodon.android.model.TimelineInputValidator.DomainValidationResult;
import org.joinmastodon.android.model.TimelineInputValidator.HashtagValidationResult;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class TimelineInputValidatorTest{

	@Test
	public void normalizeDomain_acceptsValidBareDomainsAndNormalizesCaseAndWhitespace(){
		assertEquals("mastodon.social", TimelineInputValidator.normalizeDomain("mastodon.social"));
		assertEquals("mastodon.social", TimelineInputValidator.normalizeDomain("  Mastodon.Social  "));
		assertEquals("sub.domain.example.org", TimelineInputValidator.normalizeDomain("SUB.DOMAIN.EXAMPLE.ORG"));
		assertEquals("fosstodon.org", TimelineInputValidator.normalizeDomain("\t fosstodon.org \n"));
	}

	@Test
	public void normalizeDomain_stripsHttpSchemesAndPathsQueriesFragments(){
		assertEquals("mastodon.social", TimelineInputValidator.normalizeDomain("https://mastodon.social"));
		assertEquals("mastodon.social", TimelineInputValidator.normalizeDomain("HTTPS://Mastodon.Social/"));
		assertEquals("mastodon.social", TimelineInputValidator.normalizeDomain("http://mastodon.social/explore"));
		assertEquals("mastodon.social", TimelineInputValidator.normalizeDomain("https://mastodon.social/@user?tab=posts#top"));
		assertEquals("example.social", TimelineInputValidator.normalizeDomain("  example.social/public/local  "));
	}

	@Test
	public void normalizeDomain_rejectsBlankMalformedAndNonHttpSchemes(){
		assertNull(TimelineInputValidator.normalizeDomain(null));
		assertNull(TimelineInputValidator.normalizeDomain(""));
		assertNull(TimelineInputValidator.normalizeDomain("   \t\n  "));
		assertNull(TimelineInputValidator.normalizeDomain("https://"));
		assertNull(TimelineInputValidator.normalizeDomain("ftp://example.social"));
		assertNull(TimelineInputValidator.normalizeDomain("javascript:alert(1)"));
		assertNull(TimelineInputValidator.normalizeDomain("localhost"));
		assertNull(TimelineInputValidator.normalizeDomain("127.0.0.1"));
		assertNull(TimelineInputValidator.normalizeDomain("example .social"));
		assertNull(TimelineInputValidator.normalizeDomain(".example.social"));
		assertNull(TimelineInputValidator.normalizeDomain("example.social."));
		assertNull(TimelineInputValidator.normalizeDomain("example..social"));
		assertNull(TimelineInputValidator.normalizeDomain("-example.social"));
		assertNull(TimelineInputValidator.normalizeDomain("example-.social"));
		assertNull(TimelineInputValidator.normalizeDomain("user@example.social"));
		assertNull(TimelineInputValidator.normalizeDomain("example.social:8080"));
		assertNull(TimelineInputValidator.normalizeDomain("example.s"));
	}

	@Test
	public void validateCustomLocalDomain_reportsBlankInvalidDuplicateAndValid(){
		List<TimelineDefinition> existing=Arrays.asList(
				TimelineDefinition.HOME_TIMELINE.copy(),
				TimelineDefinition.ofCustomLocalTimeline("Mastodon.Social"),
				TimelineDefinition.ofCustomLocalTimeline(null)
		);

		DomainValidationResult blank=TimelineInputValidator.validateCustomLocalDomain("   ", existing);
		assertFalse(blank.isValid());
		assertEquals(DomainError.BLANK, blank.error);
		assertNull(blank.normalizedDomain);

		DomainValidationResult invalid=TimelineInputValidator.validateCustomLocalDomain("not a domain", existing);
		assertFalse(invalid.isValid());
		assertEquals(DomainError.INVALID, invalid.error);
		assertNull(invalid.normalizedDomain);

		DomainValidationResult duplicate=TimelineInputValidator.validateCustomLocalDomain("https://mastodon.social/local", existing);
		assertFalse(duplicate.isValid());
		assertEquals(DomainError.DUPLICATE, duplicate.error);
		assertNull(duplicate.normalizedDomain);

		DomainValidationResult valid=TimelineInputValidator.validateCustomLocalDomain("  https://Hachyderm.io/about ", existing);
		assertTrue(valid.isValid());
		assertEquals(DomainError.NONE, valid.error);
		assertEquals("hachyderm.io", valid.normalizedDomain);
	}

	@Test
	public void validateHashtagInput_rejectsBlankAndHashOnlyInputs(){
		assertFalse(TimelineInputValidator.validateHashtagInput(null, null).isValid());
		assertFalse(TimelineInputValidator.validateHashtagInput("", "").isValid());
		assertFalse(TimelineInputValidator.validateHashtagInput("   ", "   ").isValid());
		assertFalse(TimelineInputValidator.validateHashtagInput("#", "").isValid());
		assertFalse(TimelineInputValidator.validateHashtagInput("  ###  ", "").isValid());
		assertFalse(TimelineInputValidator.validateHashtagInput("Custom Title", "###").isValid());
	}

	@Test
	public void validateHashtagInput_fallsBackToTitleWhenMainHashtagIsEmpty(){
		HashtagValidationResult fromTitle=TimelineInputValidator.validateHashtagInput("  #AndroidDev  ", "");
		assertTrue(fromTitle.isValid());
		assertEquals("AndroidDev", fromTitle.mainHashtag);
		assertNull(fromTitle.customTitle);
	}

	@Test
	public void validateHashtagInput_preservesCustomTitleWhenMainHashtagIsProvided(){
		HashtagValidationResult withTitle=TimelineInputValidator.validateHashtagInput("  My Cats  ", "  #cats  ");
		assertTrue(withTitle.isValid());
		assertEquals("cats", withTitle.mainHashtag);
		assertEquals("My Cats", withTitle.customTitle);

		HashtagValidationResult withoutTitle=TimelineInputValidator.validateHashtagInput("   ", "photography");
		assertTrue(withoutTitle.isValid());
		assertEquals("photography", withoutTitle.mainHashtag);
		assertNull(withoutTitle.customTitle);
	}

	@Test
	public void sanitizeTimelines_dropsInvalidEntriesAndPreservesValidOnes(){
		List<TimelineDefinition> input=new ArrayList<>();
		input.add(null);
		input.add(new TimelineDefinition()); // null type
		input.add(TimelineDefinition.ofCustomLocalTimeline(null));
		input.add(TimelineDefinition.ofCustomLocalTimeline("   "));
		input.add(TimelineDefinition.ofCustomLocalTimeline("not a domain"));
		input.add(TimelineDefinition.ofHashtag((String) null));
		input.add(TimelineDefinition.ofHashtag("   "));
		input.add(TimelineDefinition.ofHashtag("###"));
		input.add(TimelineDefinition.ofList(" ", "Blank List", false));
		input.add(TimelineDefinition.LOCAL_TIMELINE.copy());
		input.add(TimelineDefinition.ofCustomLocalTimeline("  https://Mastodon.Social/  "));
		input.add(TimelineDefinition.ofHashtag("android"));
		input.add(TimelineDefinition.ofList("42", "Friends", false));

		ArrayList<TimelineDefinition> sanitized=TimelineInputValidator.sanitizeTimelines(input);
		assertEquals(4, sanitized.size());
		assertEquals(TimelineDefinition.TimelineType.LOCAL, sanitized.get(0).getType());
		assertEquals(TimelineDefinition.TimelineType.CUSTOM_LOCAL_TIMELINE, sanitized.get(1).getType());
		assertEquals("mastodon.social", sanitized.get(1).getDomain());
		assertEquals(TimelineDefinition.TimelineType.HASHTAG, sanitized.get(2).getType());
		assertEquals("android", sanitized.get(2).getHashtagName());
		assertEquals(TimelineDefinition.TimelineType.LIST, sanitized.get(3).getType());
		assertEquals("42", sanitized.get(3).getListId());
	}

	@Test
	public void sanitizeTimelines_defaultsToHomeWhenNullEmptyOrAllInvalid(){
		ArrayList<TimelineDefinition> fromNull=TimelineInputValidator.sanitizeTimelines(null);
		assertEquals(1, fromNull.size());
		assertEquals(TimelineDefinition.TimelineType.HOME, fromNull.get(0).getType());

		ArrayList<TimelineDefinition> fromEmpty=TimelineInputValidator.sanitizeTimelines(Collections.emptyList());
		assertEquals(1, fromEmpty.size());
		assertEquals(TimelineDefinition.TimelineType.HOME, fromEmpty.get(0).getType());

		ArrayList<TimelineDefinition> fromAllInvalid=TimelineInputValidator.sanitizeTimelines(Arrays.asList(
				TimelineDefinition.ofCustomLocalTimeline(""),
				TimelineDefinition.ofHashtag("   ")
		));
		assertEquals(1, fromAllInvalid.size());
		assertEquals(TimelineDefinition.TimelineType.HOME, fromAllInvalid.get(0).getType());
	}

	@Test
	public void timelineDefinitionEquals_isNullSafeForCustomLocalDomain(){
		TimelineDefinition nullDomainA=TimelineDefinition.ofCustomLocalTimeline(null);
		TimelineDefinition nullDomainB=TimelineDefinition.ofCustomLocalTimeline(null);
		TimelineDefinition validA=TimelineDefinition.ofCustomLocalTimeline("Mastodon.Social");
		TimelineDefinition validB=TimelineDefinition.ofCustomLocalTimeline("mastodon.social");

		assertEquals(nullDomainA, nullDomainB);
		assertNotEquals(nullDomainA, validA);
		assertNotEquals(validA, nullDomainA);
		assertEquals(validA, validB);
	}

	@Test
	public void timelineDefinitionCopy_preservesHashtagLocalOnlyAndSetTagOptionsWorksInPureJava(){
		TimelineDefinition tl=TimelineDefinition.ofHashtag("cats");
		tl.setTagOptions("cats", Arrays.asList(" kittens ", "", null), Arrays.asList("cute"), Arrays.asList("dogs"), true);

		TimelineDefinition copied=tl.copy();
		assertEquals("cats", copied.getHashtagName());
		assertEquals(Collections.singletonList("kittens"), copied.getHashtagAny());
		assertEquals(Collections.singletonList("cute"), copied.getHashtagAll());
		assertEquals(Collections.singletonList("dogs"), copied.getHashtagNone());
		assertTrue(copied.isHashtagLocalOnly());
	}
}
