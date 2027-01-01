package org.joinmastodon.android.fragments.settings;

import org.joinmastodon.android.model.Filter;
import org.joinmastodon.android.model.FilterAction;
import org.joinmastodon.android.model.FilterContext;
import org.joinmastodon.android.model.FilterKeyword;
import org.joinmastodon.android.model.viewmodel.ListItem;
import org.junit.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class FilterEditorValidationTest{

	@Test
	public void titleNormalizationTrimsAndRejectsWhitespaceOnly(){
		assertEquals("", EditFilterFragment.normalizeTitle(null));
		assertEquals("", EditFilterFragment.normalizeTitle(""));
		assertEquals("", EditFilterFragment.normalizeTitle("   \t\n  "));
		assertEquals("Spoilers", EditFilterFragment.normalizeTitle("  Spoilers  "));
	}

	@Test
	public void expirationStatusAndDurationCalculationHandlePastPresentAndFuture(){
		Instant now=Instant.parse("2026-12-31T12:00:00Z");

		assertFalse(EditFilterFragment.isExpiredAt(null, now));
		assertEquals(0, EditFilterFragment.computeExpiresInSeconds(null, now));

		Instant past=now.minusSeconds(3600);
		assertTrue(EditFilterFragment.isExpiredAt(past, now));
		assertEquals(0, EditFilterFragment.computeExpiresInSeconds(past, now));

		assertTrue(EditFilterFragment.isExpiredAt(now, now));
		assertEquals(0, EditFilterFragment.computeExpiresInSeconds(now, now));

		Instant subSecondFuture=now.plusMillis(500);
		assertFalse(EditFilterFragment.isExpiredAt(subSecondFuture, now));
		assertEquals(1, EditFilterFragment.computeExpiresInSeconds(subSecondFuture, now));

		Instant future=now.plusSeconds(1800);
		assertFalse(EditFilterFragment.isExpiredAt(future, now));
		assertEquals(1800, EditFilterFragment.computeExpiresInSeconds(future, now));
	}

	@Test
	public void dirtyStateDetectsNewFilterTitleAndIgnoresWhitespaceOnlyTitle(){
		assertFalse(EditFilterFragment.isDirty(false, null, "", FilterAction.WARN));
		assertFalse(EditFilterFragment.isDirty(false, null, "   \t ", FilterAction.WARN));
		assertTrue(EditFilterFragment.isDirty(false, null, "Spoilers", FilterAction.WARN));
		assertTrue(EditFilterFragment.isDirty(false, null, "  Spoilers  ", FilterAction.WARN));
		assertTrue(EditFilterFragment.isDirty(false, null, "", FilterAction.HIDE));
		assertTrue(EditFilterFragment.isDirty(true, null, "", FilterAction.WARN));
	}

	@Test
	public void dirtyStateTracksExistingFilterEdits(){
		Filter existing=new Filter();
		existing.title="Spoilers";
		existing.filterAction=FilterAction.WARN;

		assertFalse(EditFilterFragment.isDirty(false, existing, "Spoilers", FilterAction.WARN));
		assertTrue(EditFilterFragment.isDirty(false, existing, "Movie spoilers", FilterAction.WARN));
		assertTrue(EditFilterFragment.isDirty(false, existing, "Spoilers", FilterAction.HIDE));
		assertTrue(EditFilterFragment.isDirty(true, existing, "Spoilers", FilterAction.WARN));
	}

	@Test
	public void contextValidationRejectsEmptyAndBlocksUncheckingFinalContext(){
		assertFalse(EditFilterFragment.hasValidContext(null));
		assertFalse(EditFilterFragment.hasValidContext(EnumSet.noneOf(FilterContext.class)));
		assertTrue(EditFilterFragment.hasValidContext(EnumSet.of(FilterContext.HOME)));

		assertFalse(FilterContextFragment.canToggleContext(true, 1));
		assertFalse(FilterContextFragment.canToggleContext(true, 0));
		assertTrue(FilterContextFragment.canToggleContext(true, 2));
		assertTrue(FilterContextFragment.canToggleContext(false, 0));
		assertTrue(FilterContextFragment.canToggleContext(false, 1));
	}

	@Test
	public void filterWordsTrimDuplicateCheckAndEditSyncPreserveWholeWord(){
		assertEquals("", FilterWordsFragment.normalizeKeyword(null));
		assertEquals("", FilterWordsFragment.normalizeKeyword("   \n\t "));
		assertEquals("spoiler", FilterWordsFragment.normalizeKeyword("  spoiler  "));

		FilterKeyword substringWord=new FilterKeyword();
		substringWord.id="1";
		substringWord.keyword="apple";
		substringWord.wholeWord=false;

		FilterKeyword wholeWord=new FilterKeyword();
		wholeWord.id="2";
		wholeWord.keyword="banana";
		wholeWord.wholeWord=true;

		List<ListItem<FilterKeyword>> items=new ArrayList<>();
		ListItem<FilterKeyword> item1=new ListItem<>(substringWord.keyword, null, null, substringWord);
		ListItem<FilterKeyword> item2=new ListItem<>(wholeWord.keyword, null, null, wholeWord);
		items.add(item1);
		items.add(item2);

		// Adding a duplicate is blocked, but editing the same word with different casing is allowed
		assertTrue(FilterWordsFragment.isDuplicateKeyword(items, null, "APPLE"));
		assertFalse(FilterWordsFragment.isDuplicateKeyword(items, substringWord, "APPLE"));
		assertTrue(FilterWordsFragment.isDuplicateKeyword(items, substringWord, "BANANA"));

		ListItem<FilterKeyword> updated=FilterWordsFragment.applyEditedKeyword(items, substringWord, "apricot");
		assertSame(item1, updated);
		assertEquals("apricot", substringWord.keyword);
		assertEquals("apricot", item1.title);
		assertFalse(substringWord.wholeWord);
	}
}
