package org.joinmastodon.android.ui.utils;

import org.joinmastodon.android.GlobalUserPreferences.AlternatingPostTintTone;
import org.joinmastodon.android.GlobalUserPreferences.PostDividerStyle;
import org.joinmastodon.android.GlobalUserPreferences.PostSpacing;
import org.joinmastodon.android.ui.utils.PostSeparationPolicy.AlternatingPostParityTracker;
import org.joinmastodon.android.ui.utils.PostSeparationPolicy.PostBlockCache;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class PostSeparationPolicyTest{
	@Test
	public void extraSpacingDpMatchesEnum(){
		assertEquals(0, PostSeparationPolicy.extraSpacingDp(PostSpacing.DEFAULT));
		assertEquals(8, PostSeparationPolicy.extraSpacingDp(PostSpacing.COMFORTABLE));
		assertEquals(16, PostSeparationPolicy.extraSpacingDp(PostSpacing.SPACIOUS));
		assertEquals(0, PostSeparationPolicy.extraSpacingDp(null));
	}

	@Test
	public void bandHeightDpOnlyPositiveForBand(){
		assertEquals(0, PostSeparationPolicy.bandHeightDp(PostDividerStyle.NONE));
		assertEquals(0, PostSeparationPolicy.bandHeightDp(PostDividerStyle.SUBTLE));
		assertEquals(0, PostSeparationPolicy.bandHeightDp(PostDividerStyle.HIGH_CONTRAST));
		assertEquals(6, PostSeparationPolicy.bandHeightDp(PostDividerStyle.BAND));
		assertEquals(0, PostSeparationPolicy.bandHeightDp(null));
	}

	@Test
	public void dividerStrokeDpMatchesStyle(){
		assertEquals(0f, PostSeparationPolicy.dividerStrokeDp(PostDividerStyle.NONE, 0.75f), 0.001f);
		assertEquals(0.75f, PostSeparationPolicy.dividerStrokeDp(PostDividerStyle.SUBTLE, 0.75f), 0.001f);
		assertEquals(2f, PostSeparationPolicy.dividerStrokeDp(PostDividerStyle.HIGH_CONTRAST, 0.75f), 0.001f);
		assertEquals(6f, PostSeparationPolicy.dividerStrokeDp(PostDividerStyle.BAND, 0.75f), 0.001f);
		assertEquals(0f, PostSeparationPolicy.dividerStrokeDp(null, 0.75f), 0.001f);
	}

	@Test
	public void boundaryBottomOffsetCombinesSpacingAndBand(){
		assertEquals(0, PostSeparationPolicy.boundaryBottomOffsetDp(PostDividerStyle.NONE, PostSpacing.DEFAULT));
		assertEquals(8, PostSeparationPolicy.boundaryBottomOffsetDp(PostDividerStyle.SUBTLE, PostSpacing.COMFORTABLE));
		assertEquals(16, PostSeparationPolicy.boundaryBottomOffsetDp(PostDividerStyle.HIGH_CONTRAST, PostSpacing.SPACIOUS));
		assertEquals(6, PostSeparationPolicy.boundaryBottomOffsetDp(PostDividerStyle.BAND, PostSpacing.DEFAULT));
		assertEquals(14, PostSeparationPolicy.boundaryBottomOffsetDp(PostDividerStyle.BAND, PostSpacing.COMFORTABLE));
		assertEquals(22, PostSeparationPolicy.boundaryBottomOffsetDp(PostDividerStyle.BAND, PostSpacing.SPACIOUS));
	}

	@Test
	public void normalizeAlternatingTintOpacityClampsAndDefaults(){
		assertEquals(6, PostSeparationPolicy.normalizeAlternatingTintOpacity(0));
		assertEquals(6, PostSeparationPolicy.normalizeAlternatingTintOpacity(-5));
		assertEquals(1, PostSeparationPolicy.normalizeAlternatingTintOpacity(1));
		assertEquals(5, PostSeparationPolicy.normalizeAlternatingTintOpacity(5));
		assertEquals(15, PostSeparationPolicy.normalizeAlternatingTintOpacity(15));
		assertEquals(15, PostSeparationPolicy.normalizeAlternatingTintOpacity(25));
	}

	@Test
	public void alternatingTintAlphaMapsPercentMonotonically(){
		assertEquals(3, PostSeparationPolicy.alternatingTintAlpha(1));
		assertEquals(13, PostSeparationPolicy.alternatingTintAlpha(5));
		assertEquals(15, PostSeparationPolicy.alternatingTintAlpha(6));
		assertEquals(38, PostSeparationPolicy.alternatingTintAlpha(15));
		assertEquals(15, PostSeparationPolicy.alternatingTintAlpha(0));
		assertEquals(38, PostSeparationPolicy.alternatingTintAlpha(99));

		int prev=0;
		for(int percent=PostSeparationPolicy.MIN_ALTERNATING_TINT_OPACITY_PERCENT;
				percent<=PostSeparationPolicy.MAX_ALTERNATING_TINT_OPACITY_PERCENT;
				percent++){
			int alpha=PostSeparationPolicy.alternatingTintAlpha(percent);
			assertTrue("Expected alpha to strictly increase at "+percent+"%", alpha>prev);
			prev=alpha;
		}
	}

	@Test
	public void resolveAlternatingTintColorMapsAllTonesAndNull(){
		int onSurface=0xFF112233;
		int primary=0xFFAA1122;
		int secondary=0xFF11AA22;
		int tertiary=0xFF1122AA;

		assertEquals(onSurface, PostSeparationPolicy.resolveAlternatingTintColor(null, onSurface, primary, secondary, tertiary));
		assertEquals(onSurface, PostSeparationPolicy.resolveAlternatingTintColor(AlternatingPostTintTone.NEUTRAL, onSurface, primary, secondary, tertiary));
		assertEquals(primary, PostSeparationPolicy.resolveAlternatingTintColor(AlternatingPostTintTone.ACCENT, onSurface, primary, secondary, tertiary));
		assertEquals(secondary, PostSeparationPolicy.resolveAlternatingTintColor(AlternatingPostTintTone.SECONDARY, onSurface, primary, secondary, tertiary));
		assertEquals(tertiary, PostSeparationPolicy.resolveAlternatingTintColor(AlternatingPostTintTone.TERTIARY, onSurface, primary, secondary, tertiary));
	}

	@Test
	public void availableAlternatingTintTonesDeduplicatesAndPreservesCurrent(){
		int onSurface=0xFF151723;
		int primary=0xFFA2140C;
		int secondary=0xFF05607B;
		int tertiary=0xFF0B6838;

		assertEquals(
				List.of(
						AlternatingPostTintTone.NEUTRAL,
						AlternatingPostTintTone.ACCENT,
						AlternatingPostTintTone.SECONDARY,
						AlternatingPostTintTone.TERTIARY
				),
				PostSeparationPolicy.availableAlternatingTintTones(onSurface, primary, secondary, tertiary, AlternatingPostTintTone.NEUTRAL)
		);

		assertEquals(
				List.of(AlternatingPostTintTone.NEUTRAL, AlternatingPostTintTone.ACCENT),
				PostSeparationPolicy.availableAlternatingTintTones(onSurface, primary, primary, primary, AlternatingPostTintTone.NEUTRAL)
		);

		// Preserve previously selected secondary/tertiary tone when switching to a single-accent palette.
		assertEquals(
				List.of(AlternatingPostTintTone.NEUTRAL, AlternatingPostTintTone.ACCENT, AlternatingPostTintTone.SECONDARY),
				PostSeparationPolicy.availableAlternatingTintTones(onSurface, primary, primary, primary, AlternatingPostTintTone.SECONDARY)
		);
		assertEquals(
				List.of(AlternatingPostTintTone.NEUTRAL, AlternatingPostTintTone.ACCENT, AlternatingPostTintTone.TERTIARY),
				PostSeparationPolicy.availableAlternatingTintTones(onSurface, primary, primary, primary, AlternatingPostTintTone.TERTIARY)
		);
	}

	@Test
	public void withAlphaClampsAndPreservesRgb(){
		assertEquals(0x00123456, PostSeparationPolicy.withAlpha(0xFF123456, -10));
		assertEquals(0x0F123456, PostSeparationPolicy.withAlpha(0xAA123456, 15));
		assertEquals(0xFF123456, PostSeparationPolicy.withAlpha(0x00123456, 300));
	}

	@Test
	public void parityTrackerInitialLoadAlternatesStartingUntinted(){
		AlternatingPostParityTracker tracker=new AlternatingPostParityTracker();
		tracker.syncBlockOrder(List.of("p1", "p2", "p3", "p4"));

		assertFalse(tracker.isTinted("p1"));
		assertTrue(tracker.isTinted("p2"));
		assertFalse(tracker.isTinted("p3"));
		assertTrue(tracker.isTinted("p4"));
	}

	@Test
	public void parityTrackerAppendContinuesAlternatingWithoutFlippingExisting(){
		AlternatingPostParityTracker tracker=new AlternatingPostParityTracker();
		tracker.syncBlockOrder(List.of("p1", "p2", "p3"));

		tracker.syncBlockOrder(List.of("p1", "p2", "p3", "p4", "p5"));

		assertFalse(tracker.isTinted("p1"));
		assertTrue(tracker.isTinted("p2"));
		assertFalse(tracker.isTinted("p3"));
		assertTrue(tracker.isTinted("p4"));
		assertFalse(tracker.isTinted("p5"));
	}

	@Test
	public void parityTrackerPrependSingleItemPreservesExistingParity(){
		AlternatingPostParityTracker tracker=new AlternatingPostParityTracker();
		tracker.syncBlockOrder(List.of("p1", "p2", "p3"));

		tracker.syncBlockOrder(List.of("p0", "p1", "p2", "p3"));

		assertTrue(tracker.isTinted("p0"));
		assertFalse(tracker.isTinted("p1"));
		assertTrue(tracker.isTinted("p2"));
		assertFalse(tracker.isTinted("p3"));
	}

	@Test
	public void parityTrackerPrependMultipleItemsWalksBackwards(){
		AlternatingPostParityTracker tracker=new AlternatingPostParityTracker();
		tracker.syncBlockOrder(List.of("p1", "p2"));

		tracker.syncBlockOrder(List.of("p-2", "p-1", "p0", "p1", "p2"));

		// p1 stays false -> p0=true, p-1=false, p-2=true
		assertTrue(tracker.isTinted("p-2"));
		assertFalse(tracker.isTinted("p-1"));
		assertTrue(tracker.isTinted("p0"));
		assertFalse(tracker.isTinted("p1"));
		assertTrue(tracker.isTinted("p2"));
	}

	@Test
	public void parityTrackerHandlesEmptyNullAndClear(){
		AlternatingPostParityTracker tracker=new AlternatingPostParityTracker();
		tracker.syncBlockOrder(null);
		tracker.syncBlockOrder(Collections.emptyList());
		assertFalse(tracker.isTinted(null));
		assertFalse(tracker.isTinted("missing"));

		tracker.syncBlockOrder(Arrays.asList("a", null, "b"));
		assertFalse(tracker.isTinted("a"));
		assertTrue(tracker.isTinted("b"));

		tracker.clear();
		assertFalse(tracker.isTinted("b"));

		tracker.syncBlockOrder(List.of("b", "a"));
		assertFalse(tracker.isTinted("b"));
		assertTrue(tracker.isTinted("a"));
	}

	private static final class FakeDisplayItem{
		final String parentID;
		final boolean separable;

		FakeDisplayItem(String parentID, boolean separable){
			this.parentID=parentID;
			this.separable=separable;
		}
	}

	@Test
	public void postBlockCacheSkipsSteadyStateScrollFramesUntilMarkedDirty(){
		PostBlockCache cache=new PostBlockCache();
		AlternatingPostParityTracker tracker=new AlternatingPostParityTracker();
		List<FakeDisplayItem> items=List.of(
				new FakeDisplayItem("p1", true),
				new FakeDisplayItem("p1", true),
				new FakeDisplayItem("p2", true),
				new FakeDisplayItem("gap", false),
				new FakeDisplayItem("p3", true)
		);
		AtomicInteger separableChecks=new AtomicInteger();
		AtomicInteger separationChecks=new AtomicInteger();

		assertTrue("Cache should start dirty", cache.isDirty());
		assertTrue("Initial draw must sync", cache.syncIfDirty(
				items,
				true,
				item->{
					separableChecks.incrementAndGet();
					return item.separable;
				},
				(prev, next)->{
					separationChecks.incrementAndGet();
					return !Objects.equals(prev.parentID, next.parentID);
				},
				item->item.parentID,
				tracker
		));
		assertFalse("Cache should be clean after initial sync", cache.isDirty());
		assertEquals(5, separableChecks.get());
		assertEquals("p1", cache.getBlockKey(0));
		assertEquals("p1", cache.getBlockKey(1));
		assertEquals("p2", cache.getBlockKey(2));
		assertNull(cache.getBlockKey(3));
		assertEquals("p3", cache.getBlockKey(4));

		// Steady-state scroll frames must do zero scans and zero predicate calls
		separableChecks.set(0);
		separationChecks.set(0);
		for(int frame=0;frame<60;frame++){
			assertFalse(cache.syncIfDirty(
					items,
					true,
					item->{
						separableChecks.incrementAndGet();
						return item.separable;
					},
					(prev, next)->{
						separationChecks.incrementAndGet();
						return !Objects.equals(prev.parentID, next.parentID);
					},
					item->item.parentID,
					tracker
			));
		}
		assertEquals(0, separableChecks.get());
		assertEquals(0, separationChecks.get());

		// Marking dirty triggers exactly one resync on the next draw
		cache.markDirty();
		assertTrue(cache.isDirty());
		assertTrue(cache.syncIfDirty(
				items,
				true,
				item->{
					separableChecks.incrementAndGet();
					return item.separable;
				},
				(prev, next)->!Objects.equals(prev.parentID, next.parentID),
				item->item.parentID,
				tracker
		));
		assertFalse(cache.isDirty());
		assertEquals(5, separableChecks.get());
	}

	@Test
	public void postBlockCacheMutationsMatchUnconditionalResyncParity(){
		PostBlockCache dirtyFlagCache=new PostBlockCache();
		AlternatingPostParityTracker dirtyFlagTracker=new AlternatingPostParityTracker();

		PostBlockCache baselineCache=new PostBlockCache();
		AlternatingPostParityTracker baselineTracker=new AlternatingPostParityTracker();

		List<FakeDisplayItem> items=new ArrayList<>(List.of(
				new FakeDisplayItem("p1", true),
				new FakeDisplayItem("p1", true),
				new FakeDisplayItem("gap", false),
				new FakeDisplayItem("p2", true),
				new FakeDisplayItem("p3", true)
		));

		Runnable assertIdentical=()->{
			dirtyFlagCache.markDirty();
			assertTrue(dirtyFlagCache.syncIfDirty(items, true, i->i.separable, (a, b)->!Objects.equals(a.parentID, b.parentID), i->i.parentID, dirtyFlagTracker));
			baselineCache.markDirty();
			assertTrue(baselineCache.syncIfDirty(items, true, i->i.separable, (a, b)->!Objects.equals(a.parentID, b.parentID), i->i.parentID, baselineTracker));

			assertEquals(baselineCache.size(), dirtyFlagCache.size());
			for(int i=0;i<items.size();i++){
				String expectedKey=baselineCache.getBlockKey(i);
				String actualKey=dirtyFlagCache.getBlockKey(i);
				assertEquals(expectedKey, actualKey);
				assertEquals(baselineTracker.isTinted(expectedKey), dirtyFlagTracker.isTinted(actualKey));
			}
		};

		// Initial load
		assertIdentical.run();
		boolean p1Parity=dirtyFlagTracker.isTinted("p1");
		boolean p2Parity=dirtyFlagTracker.isTinted("p2");
		boolean p3Parity=dirtyFlagTracker.isTinted("p3");

		// Prepend new post
		items.add(0, new FakeDisplayItem("p0", true));
		assertIdentical.run();
		assertEquals(p1Parity, dirtyFlagTracker.isTinted("p1"));
		assertEquals(p2Parity, dirtyFlagTracker.isTinted("p2"));

		// Append paginated post
		items.add(new FakeDisplayItem("p4", true));
		assertIdentical.run();
		assertEquals(p3Parity, dirtyFlagTracker.isTinted("p3"));

		// Fill gap (replace gap with two posts)
		items.remove(3); // gap
		items.add(3, new FakeDisplayItem("p1b", true));
		items.add(4, new FakeDisplayItem("p1c", true));
		assertIdentical.run();
		assertEquals(p1Parity, dirtyFlagTracker.isTinted("p1"));
		assertEquals(p2Parity, dirtyFlagTracker.isTinted("p2"));

		// Remove a status
		items.remove(items.size()-1);
		assertIdentical.run();

		// Clear items
		items.clear();
		dirtyFlagTracker.clear();
		baselineTracker.clear();
		assertIdentical.run();
		assertTrue(dirtyFlagCache.isEmpty());
	}
}
