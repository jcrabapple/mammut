package org.joinmastodon.android.ui;

import android.view.Gravity;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class SnackbarCompactLayoutTest{

	@Test
	public void compactToastIsBottomCenteredAndClearsFabOnEitherSide(){
		float density=3f;
		int screenWidthPx=Math.round(412*density);
		Snackbar.CompactLayout layout=Snackbar.CompactLayout.compute(true, screenWidthPx, density);

		assertEquals(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL, layout.gravity);
		assertEquals(Math.round(Snackbar.CompactLayout.MAX_COMPACT_WIDTH_DP*density), layout.maxWidthPx);

		int snackbarLeftEdgePx=(screenWidthPx-layout.maxWidthPx)/2;
		int snackbarRightEdgePx=(screenWidthPx+layout.maxWidthPx)/2;
		int leftFabRightEdgePx=Math.round((Snackbar.CompactLayout.OUTER_MARGIN_DP+Snackbar.CompactLayout.FAB_SIZE_DP)*density);
		int rightFabLeftEdgePx=screenWidthPx-leftFabRightEdgePx;

		assertTrue("Centered compact toast must clear a left-side FAB", snackbarLeftEdgePx>=leftFabRightEdgePx+Math.round(Snackbar.CompactLayout.FAB_GAP_DP*density));
		assertTrue("Centered compact toast must clear a right-side FAB", snackbarRightEdgePx<=rightFabLeftEdgePx-Math.round(Snackbar.CompactLayout.FAB_GAP_DP*density));
	}

	@Test
	public void compactToastClampsWidthSymmetricallyOnNarrowScreens(){
		float density=2f;
		int screenWidthPx=Math.round(360*density);
		Snackbar.CompactLayout layout=Snackbar.CompactLayout.compute(true, screenWidthPx, density);

		int expectedMaxWidthPx=Math.round((360-Snackbar.CompactLayout.FAB_RESERVE_DP*2)*density);
		assertEquals(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL, layout.gravity);
		assertEquals(expectedMaxWidthPx, layout.maxWidthPx);
		assertTrue(layout.maxWidthPx>0);
	}

	@Test
	public void standardToastIsBottomCenteredAndCappedCleanly(){
		float density=3f;
		int phoneWidthPx=Math.round(412*density);
		Snackbar.CompactLayout phoneLayout=Snackbar.CompactLayout.compute(false, phoneWidthPx, density);
		assertEquals(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL, phoneLayout.gravity);
		assertEquals(Math.round((412-Snackbar.CompactLayout.OUTER_MARGIN_DP*2)*density), phoneLayout.maxWidthPx);

		int tabletWidthPx=Math.round(800*density);
		Snackbar.CompactLayout tabletLayout=Snackbar.CompactLayout.compute(false, tabletWidthPx, density);
		assertEquals(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL, tabletLayout.gravity);
		assertEquals(Math.round(Snackbar.CompactLayout.MAX_STANDARD_WIDTH_DP*density), tabletLayout.maxWidthPx);
	}
}
